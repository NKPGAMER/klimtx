package dev.apps.klimtx.xposed.camera;

import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.view.Surface;
import de.robv.android.xposed.XposedBridge;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Low-latency single-input dual-output GLES 2.0 Surface Proxy running at URGENT_DISPLAY priority.
 * Applies exact 3D SO(3) camera homography with per-row rolling-shutter un-skewing to both
 * preview (via uTexMatrix) and MediaRecorder input surface (raw landscape Y-flipped).
 */
public final class HorizonGlProxy {
    private static final int EGL_RECORDABLE_ANDROID = 0x3142;

    private static final String VERT_SHADER =
        "attribute vec4 aPos;\n" +
        "attribute vec2 aTex;\n" +
        "varying vec2 vTex;\n" +
        "void main() {\n" +
        "  gl_Position = aPos;\n" +
        "  vTex = aTex;\n" +
        "}\n";

    private static final String FRAG_SHADER =
        "#extension GL_OES_EGL_image_external : require\n" +
        "precision mediump float;\n" +
        "varying vec2 vTex;\n" +
        "uniform samplerExternalOES sTexture;\n" +
        "uniform mat4 uTexMatrix;\n" +
        "uniform int uUseTexMatrix;\n" +
        "uniform mat3 uHTop;\n" +
        "uniform mat3 uHBot;\n" +
        "uniform vec2 uTexelStep;\n" +
        "uniform float uSharpen;\n" +
        "void main() {\n" +
        "  // Convert target surface UV to canonical portrait [-0.5, 0.5]\n" +
        "  vec2 p;\n" +
        "  float rowT;\n" +
        "  if (uUseTexMatrix == 1) {\n" +
        "    p = vTex - vec2(0.5);\n" +
        "    rowT = clamp(1.0 - vTex.x, 0.0, 1.0);\n" +
        "  } else {\n" +
        "    // Exact inverse of rotation=-90 landscape record buffer -> portrait\n" +
        "    p = vec2(vTex.y - 0.5, 0.5 - vTex.x);\n" +
        "    rowT = clamp(1.0 - vTex.y, 0.0, 1.0);\n" +
        "  }\n" +
        "  vec3 h0 = uHTop * vec3(p, 1.0);\n" +
        "  vec3 h1 = uHBot * vec3(p, 1.0);\n" +
        "  vec3 h = mix(h0, h1, rowT);\n" +
        "  vec2 tc = clamp(h.xy / max(h.z, 0.001) + vec2(0.5), 0.0, 1.0);\n" +
        "  vec2 sampleUv = (uUseTexMatrix == 1)\n" +
        "      ? (uTexMatrix * vec4(tc, 0.0, 1.0)).xy\n" +
        "      : vec2(1.0 - tc.y, 1.0 - tc.x);\n" +
        "  vec3 c = texture2D(sTexture, sampleUv).rgb;\n" +
        "  if (uSharpen > 0.01) {\n" +
        "    // Fast AMD CAS-style 4-tap adaptive sharpening (restores acuity on 2.0-2.7x crop without halos)\n" +
        "    vec3 n = texture2D(sTexture, clamp(sampleUv + vec2(0.0, -uTexelStep.y), 0.0, 1.0)).rgb;\n" +
        "    vec3 s = texture2D(sTexture, clamp(sampleUv + vec2(0.0,  uTexelStep.y), 0.0, 1.0)).rgb;\n" +
        "    vec3 w = texture2D(sTexture, clamp(sampleUv + vec2(-uTexelStep.x, 0.0), 0.0, 1.0)).rgb;\n" +
        "    vec3 e = texture2D(sTexture, clamp(sampleUv + vec2( uTexelStep.x, 0.0), 0.0, 1.0)).rgb;\n" +
        "    vec3 mn = min(c, min(min(n, s), min(w, e)));\n" +
        "    vec3 mx = max(c, max(max(n, s), max(w, e)));\n" +
        "    vec3 amp = clamp(min(mn, vec3(1.0) - mx) / max(mx, vec3(0.001)), 0.0, 1.0);\n" +
        "    vec3 wt = -sqrt(amp) * (0.14 * uSharpen);\n" +
        "    c = clamp((c + (n + s + w + e) * wt) / (1.0 + 4.0 * wt), 0.0, 1.0);\n" +
        "  }\n" +
        "  gl_FragColor = vec4(c, 1.0);\n" +
        "}\n";

    private static final float[] QUAD_POS = new float[]{
        -1f, -1f,
         1f, -1f,
        -1f,  1f,
         1f,  1f
    };

    private static final float[] QUAD_TEX = new float[]{
        0f, 0f,
        1f, 0f,
        0f, 1f,
        1f, 1f
    };

    private static final float[] IDENTITY_3X3 = new float[]{
        1f, 0f, 0f,
        0f, 1f, 0f,
        0f, 0f, 1f
    };

    private final HorizonConfig mConfig;
    private final HorizonSensorEngine mSensor;
    private final HandlerThread mThread;
    private final Handler mHandler;

    private EGLDisplay mDisplay = EGL14.EGL_NO_DISPLAY;
    private EGLContext mContext = EGL14.EGL_NO_CONTEXT;
    private EGLConfig mEglConfig;
    private EGLSurface mPbuffer = EGL14.EGL_NO_SURFACE;

    private int mProgram = 0;
    private int maPos = -1;
    private int maTex = -1;
    private int muTexMatrix = -1;
    private int muUseTexMatrix = -1;
    private int muHTop = -1;
    private int muHBot = -1;
    private int muTexelStep = -1;
    private int muSharpen = -1;
    private FloatBuffer mPosBuf;
    private FloatBuffer mTexBuf;

    // Pre-allocated matrix scratch arrays (zero per-frame allocations)
    private final float[] mHTopRow = new float[9];
    private final float[] mHBotRow = new float[9];
    private final float[] mHTopCol = new float[9];
    private final float[] mHBotCol = new float[9];
    private final float[] mHRecTopRow = new float[9];
    private final float[] mHRecBotRow = new float[9];
    private final float[] mHRecTopCol = new float[9];
    private final float[] mHRecBotCol = new float[9];

    private boolean mPreviewFlip180 = false;
    private float mPreviewFlipOffsetRad = 0f;
    private long mLastFrameWallNs = 0L;

    // Live performance telemetry
    private volatile long mLastDrawUs = 0L;
    private long mLastTelemetryLogMs = 0L;

    private Stream mPreviewStream;
    private Surface mRecordOutSurface;
    private int mRecordReqW = 1920;
    private int mRecordReqH = 1080;
    private int mRecordOutW = 1920;
    private int mRecordOutH = 1080;
    private EGLSurface mRecordEglSurface = EGL14.EGL_NO_SURFACE;
    private int mRecordAttachRetries = 0;
    private int mRecordFrameCount = 0;

    // Passive drain surface handed to Camera2 as args[1] so HAL never connects to realRecord
    private int mDummyTexId = 0;
    private SurfaceTexture mDummyRecordSt;
    private Surface mDummyRecordSurface;

    private volatile boolean mReleased = false;
    private int mFrameLogCount = 0;

    public long getLastDrawUs() {
        return mLastDrawUs;
    }

    private final class Stream implements SurfaceTexture.OnFrameAvailableListener {
        final String name;
        final Surface outSurface;
        final int width;
        final int height;
        int outW;
        int outH;
        final float[] texMatrix = new float[16];
        EGLSurface eglSurface = EGL14.EGL_NO_SURFACE;
        int texId = 0;
        SurfaceTexture surfaceTexture;
        Surface inputSurface;
        int attachRetries = 0;

        Stream(String name, Surface outSurface, int width, int height) {
            this.name = name;
            this.outSurface = outSurface;
            this.width = Math.max(1, width);
            this.height = Math.max(1, height);
            this.outW = this.width;
            this.outH = this.height;
        }

        void initOnGlThread() {
            makeCurrent(mPbuffer);

            int[] tex = new int[1];
            GLES20.glGenTextures(1, tex, 0);
            texId = tex[0];
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);

            surfaceTexture = new SurfaceTexture(texId);
            surfaceTexture.setDefaultBufferSize(width, height);
            surfaceTexture.setOnFrameAvailableListener(this, mHandler);
            inputSurface = new Surface(surfaceTexture);
        }

        private boolean ensureEglSurface(SurfaceTexture st) {
            if (eglSurface != EGL14.EGL_NO_SURFACE) return true;
            if (outSurface == null || !outSurface.isValid()) {
                try { makeCurrent(mPbuffer); st.updateTexImage(); } catch (Throwable ignored) {}
                return false;
            }
            EGLSurface s = EGL14.eglCreateWindowSurface(
                mDisplay, mEglConfig, outSurface, new int[]{EGL14.EGL_NONE}, 0);
            if (s == null || s == EGL14.EGL_NO_SURFACE) {
                int err = EGL14.eglGetError();
                if (attachRetries == 0 || attachRetries == 10 || attachRetries == 30) {
                    XposedBridge.log("[KlimtX-HL] stream " + name + " attach retry #" + attachRetries
                        + " err=0x" + Integer.toHexString(err));
                }
                attachRetries++;
                try { makeCurrent(mPbuffer); st.updateTexImage(); } catch (Throwable ignored) {}
                return false;
            }
            eglSurface = s;
            int[] vp = new int[2];
            EGL14.eglQuerySurface(mDisplay, eglSurface, EGL14.EGL_WIDTH, vp, 0);
            EGL14.eglQuerySurface(mDisplay, eglSurface, EGL14.EGL_HEIGHT, vp, 1);
            outW = vp[0] > 0 ? vp[0] : width;
            outH = vp[1] > 0 ? vp[1] : height;
            XposedBridge.log("[KlimtX-HL] stream " + name + " attached eglSize=" + outW + "x" + outH
                + " (retries=" + attachRetries + ")");
            return true;
        }

        @Override
        public void onFrameAvailable(SurfaceTexture st) {
            if (mReleased) return;
            long tStartNs = System.nanoTime();
            try {
                if (!ensureEglSurface(st)) return;
                if (!makeCurrent(eglSurface)) return;
                st.updateTexImage();
                st.getTransformMatrix(texMatrix);
                long tsNs = st.getTimestamp();

                float dtSec = 0.033f;
                if (mLastFrameWallNs > 0L && tStartNs > mLastFrameWallNs) {
                    dtSec = Math.max(0.004f, Math.min(0.1f, (tStartNs - mLastFrameWallNs) * 1e-9f));
                }
                mLastFrameWallNs = tStartNs;

                int pW = Math.min(outW, outH);
                int pH = Math.max(outW, outH);
                boolean active = HorizonState.isActive();

                if (active) {
                    if (mConfig.uprightPreview) {
                        float absDeg = Math.abs(mSensor.getCurrentRollDeg());
                        if (absDeg > 105f) mPreviewFlip180 = true;
                        else if (absDeg < 75f) mPreviewFlip180 = false;
                        float targetFlip = mPreviewFlip180 ? (float) Math.PI : 0f;
                        // Smooth dt-based exponential flip (no sudden snap/jerk)
                        float k = 1f - (float) Math.exp(-10.0 * dtSec);
                        mPreviewFlipOffsetRad += k * (targetFlip - mPreviewFlipOffsetRad);
                        if (Math.abs(targetFlip - mPreviewFlipOffsetRad) < 0.004f) {
                            mPreviewFlipOffsetRad = targetFlip;
                        }
                    } else {
                        mPreviewFlip180 = false;
                        mPreviewFlipOffsetRad = 0f;
                    }

                    // Always compute exact unflipped homography for record (and reuse if previewFlip==0!)
                    mSensor.computeHomographies(tsNs, mConfig, pW, pH, 0f, mHRecTopRow, mHRecBotRow);
                    toColMajor(mHRecTopRow, mHRecTopCol);
                    toColMajor(mHRecBotRow, mHRecBotCol);

                    if (Math.abs(mPreviewFlipOffsetRad) > 0.001f) {
                        mSensor.computeHomographies(tsNs, mConfig, pW, pH, mPreviewFlipOffsetRad, mHTopRow, mHBotRow);
                        toColMajor(mHTopRow, mHTopCol);
                        toColMajor(mHBotRow, mHBotCol);
                    } else {
                        System.arraycopy(mHRecTopCol, 0, mHTopCol, 0, 9);
                        System.arraycopy(mHRecBotCol, 0, mHBotCol, 0, 9);
                    }
                } else {
                    mPreviewFlip180 = false;
                    mPreviewFlipOffsetRad = 0f;
                    System.arraycopy(IDENTITY_3X3, 0, mHTopCol, 0, 9);
                    System.arraycopy(IDENTITY_3X3, 0, mHBotCol, 0, 9);
                    System.arraycopy(IDENTITY_3X3, 0, mHRecTopCol, 0, 9);
                    System.arraycopy(IDENTITY_3X3, 0, mHRecBotCol, 0, 9);
                }

                GLES20.glViewport(0, 0, outW, outH);
                GLES20.glUseProgram(mProgram);

                GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
                GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId);

                mPosBuf.position(0);
                GLES20.glEnableVertexAttribArray(maPos);
                GLES20.glVertexAttribPointer(maPos, 2, GLES20.GL_FLOAT, false, 0, mPosBuf);

                mTexBuf.position(0);
                GLES20.glEnableVertexAttribArray(maTex);
                GLES20.glVertexAttribPointer(maTex, 2, GLES20.GL_FLOAT, false, 0, mTexBuf);

                GLES20.glUniformMatrix4fv(muTexMatrix, 1, false, texMatrix, 0);
                GLES20.glUniform1i(muUseTexMatrix, 1);
                GLES20.glUniformMatrix3fv(muHTop, 1, false, mHTopCol, 0);
                GLES20.glUniformMatrix3fv(muHBot, 1, false, mHBotCol, 0);
                float cropZ = active ? mSensor.getLastCropZoom() : 1.0f;
                float sharpAmt = active ? Math.max(0f, Math.min(1.0f, (cropZ - 1.0f) * 0.75f)) : 0f;
                // Sample step in source texture space (~1.0px in 1920x1080 or 3840x2160)
                GLES20.glUniform2f(muTexelStep, 1.0f / Math.max(1f, width), 1.0f / Math.max(1f, height));
                GLES20.glUniform1f(muSharpen, sharpAmt);

                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

                if (tsNs > 0L) {
                    EGLExt.eglPresentationTimeANDROID(mDisplay, eglSurface, tsNs);
                }
                EGL14.eglSwapBuffers(mDisplay, eglSurface);

                if (mFrameLogCount == 0 || (active && mFrameLogCount == 1)) {
                    mFrameLogCount++;
                    XposedBridge.log("[KlimtX-HL] frame(" + name + ") " + outW + "x" + outH
                        + " active=" + active + " roll=" + String.format("%.1f", mSensor.getCurrentRollDeg())
                        + " imu=" + (mSensor.isUsingDirectImu() ? "400Hz-gyro" : "rotvec"));
                }

                // Single-input dual-output: render raw landscape Y-flipped homography to realRecord
                if (HorizonState.isRecording() && mRecordOutSurface != null && mRecordOutSurface.isValid()) {
                    renderToRecordOnGlThread(texId, texMatrix, mHRecTopCol, mHRecBotCol, tsNs, active);
                }

                mLastDrawUs = (System.nanoTime() - tStartNs) / 1000L;
                long nowMs = System.currentTimeMillis();
                if (active && (nowMs - mLastTelemetryLogMs >= 2000L)) {
                    mLastTelemetryLogMs = nowMs;
                    XposedBridge.log("[KlimtX-HL] perf drawUs=" + mLastDrawUs
                        + " gyroHz=" + mSensor.getMeasuredGyroHz()
                        + " w=" + String.format("%.0f", Math.toDegrees(mSensor.getAngularSpeedRadPerSec())) + "deg/s"
                        + " expMs=" + String.format("%.1f", mSensor.getLastExposureNs() / 1e6)
                        + " iso=" + mSensor.getLastIso()
                        + " rsMs=" + String.format("%.1f", mSensor.getLastRollingShutterNs() / 1e6)
                        + " f=" + String.format("%.2f", mSensor.getLastFocalMm())
                        + " z=" + String.format("%.2f", mSensor.getLastZoomRatio())
                        + " cz=" + String.format("%.2f", mSensor.getLastCropZoom())
                        + " sc=" + String.format("%.2f", mSensor.getLastOutScale())
                        + " err=(" + String.format("%+.1f,%+.1f", mSensor.getErrYawDeg(), mSensor.getErrPitchDeg()) + ")"
                        + " tr=(" + String.format("%+.3f,%+.3f", mSensor.getLastTransX(), mSensor.getLastTransY()) + ")"
                        + " td=" + String.format("%+.1fms", mSensor.getLastTsDiffMs())
                        + " sc2=" + String.format("%+.1fms", mSensor.getLastStMinusCam2Ms())
                        + " buf=" + String.format("%.0fms", mSensor.getLastBufSpanMs())
                        + " miss=" + mSensor.getQueryMissCount()
                        + " roll=" + String.format("%+.1f", mSensor.getCurrentRollDeg())
                        + " accR=" + String.format("%+.1f", mSensor.getLastAccRollDeg()));
                }
            } catch (Throwable t) {
                XposedBridge.log("[KlimtX-HL] frame error (" + name + "): " + t);
            }
        }

        void releaseOnGlThread() {
            if (surfaceTexture != null) {
                try { surfaceTexture.setOnFrameAvailableListener(null); } catch (Throwable ignored) {}
            }
            if (inputSurface != null) {
                try { inputSurface.release(); } catch (Throwable ignored) {}
                inputSurface = null;
            }
            if (surfaceTexture != null) {
                try { surfaceTexture.release(); } catch (Throwable ignored) {}
                surfaceTexture = null;
            }
            if (texId != 0) {
                try { GLES20.glDeleteTextures(1, new int[]{texId}, 0); } catch (Throwable ignored) {}
                texId = 0;
            }
            if (eglSurface != EGL14.EGL_NO_SURFACE && mDisplay != EGL14.EGL_NO_DISPLAY) {
                try {
                    EGL14.eglMakeCurrent(mDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                    EGL14.eglDestroySurface(mDisplay, eglSurface);
                } catch (Throwable ignored) {}
                eglSurface = EGL14.EGL_NO_SURFACE;
            }
        }
    }

    public HorizonGlProxy(final Surface realPreview, final Surface realRecord,
                          final int previewW, final int previewH,
                          final int videoW, final int videoH,
                          HorizonConfig config, HorizonSensorEngine sensor) {
        mConfig = config;
        mSensor = sensor;
        mRecordOutSurface = realRecord;
        mRecordReqW = Math.max(1, videoW);
        mRecordReqH = Math.max(1, videoH);
        mRecordOutW = mRecordReqW;
        mRecordOutH = mRecordReqH;
        mThread = new HandlerThread("KlimtX-HorizonGL", Process.THREAD_PRIORITY_URGENT_DISPLAY);
        mThread.start();
        mHandler = new Handler(mThread.getLooper());

        final Throwable[] initErr = new Throwable[1];
        final CountDownLatch latch = new CountDownLatch(1);
        mHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    initEgl();
                    mPreviewStream = new Stream("preview", realPreview, previewW, previewH);
                    mPreviewStream.initOnGlThread();
                    initDummyRecordSurfaceOnGlThread(mRecordReqW, mRecordReqH);
                    initProgram();
                } catch (Throwable t) {
                    initErr[0] = t;
                    cleanupOnGlThread();
                } finally {
                    latch.countDown();
                }
            }
        });

        try {
            if (!latch.await(3, TimeUnit.SECONDS)) {
                release();
                throw new RuntimeException("HorizonGlProxy init timed out");
            }
        } catch (InterruptedException e) {
            release();
            throw new RuntimeException("HorizonGlProxy init interrupted", e);
        }

        if (initErr[0] != null) {
            release();
            throw new RuntimeException("HorizonGlProxy init failed: " + initErr[0].getMessage(), initErr[0]);
        }

        XposedBridge.log("[KlimtX-HL] HorizonGlProxy created preview=" + previewW + "x" + previewH
            + " record=" + videoW + "x" + videoH + " (3D homography + RS)");
    }

    public Surface getPreviewInputSurface() {
        return mPreviewStream != null ? mPreviewStream.inputSurface : null;
    }

    public Surface getRecordInputSurface() {
        return mDummyRecordSurface;
    }

    public void onRecordingStopped() {
        if (mReleased) return;
        mHandler.post(new Runnable() {
            @Override
            public void run() {
                destroyRecordEglSurfaceOnGlThread();
            }
        });
    }

    private void initDummyRecordSurfaceOnGlThread(int w, int h) {
        makeCurrent(mPbuffer);
        int[] tex = new int[1];
        GLES20.glGenTextures(1, tex, 0);
        mDummyTexId = tex[0];
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, mDummyTexId);
        mDummyRecordSt = new SurfaceTexture(mDummyTexId);
        mDummyRecordSt.setDefaultBufferSize(w, h);
        mDummyRecordSt.setOnFrameAvailableListener(new SurfaceTexture.OnFrameAvailableListener() {
            @Override
            public void onFrameAvailable(SurfaceTexture st) {
                if (mReleased) return;
                try {
                    makeCurrent(mPbuffer);
                    st.updateTexImage();
                } catch (Throwable ignored) {}
            }
        }, mHandler);
        mDummyRecordSurface = new Surface(mDummyRecordSt);
    }

    private void renderToRecordOnGlThread(int texId, float[] texMatrix,
                                          float[] hTopCol, float[] hBotCol,
                                          long tsNs, boolean active) {
        if (mRecordEglSurface == EGL14.EGL_NO_SURFACE) {
            EGLSurface s = EGL14.eglCreateWindowSurface(
                mDisplay, mEglConfig, mRecordOutSurface, new int[]{EGL14.EGL_NONE}, 0);
            if (s == null || s == EGL14.EGL_NO_SURFACE) {
                int err = EGL14.eglGetError();
                if (mRecordAttachRetries == 0 || mRecordAttachRetries == 10) {
                    XposedBridge.log("[KlimtX-HL] record attach retry #" + mRecordAttachRetries
                        + " err=0x" + Integer.toHexString(err));
                }
                mRecordAttachRetries++;
                return;
            }
            mRecordEglSurface = s;
            int[] vp = new int[2];
            EGL14.eglQuerySurface(mDisplay, mRecordEglSurface, EGL14.EGL_WIDTH, vp, 0);
            EGL14.eglQuerySurface(mDisplay, mRecordEglSurface, EGL14.EGL_HEIGHT, vp, 1);
            mRecordOutW = vp[0] > 0 ? vp[0] : mRecordReqW;
            mRecordOutH = vp[1] > 0 ? vp[1] : mRecordReqH;
            XposedBridge.log("[KlimtX-HL] record surface attached " + mRecordOutW + "x" + mRecordOutH
                + " (retries=" + mRecordAttachRetries + ")");
        }

        if (!makeCurrent(mRecordEglSurface)) return;
        GLES20.glViewport(0, 0, mRecordOutW, mRecordOutH);
        GLES20.glUseProgram(mProgram);

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId);

        mPosBuf.position(0);
        GLES20.glEnableVertexAttribArray(maPos);
        GLES20.glVertexAttribPointer(maPos, 2, GLES20.GL_FLOAT, false, 0, mPosBuf);

        mTexBuf.position(0);
        GLES20.glEnableVertexAttribArray(maTex);
        GLES20.glVertexAttribPointer(maTex, 2, GLES20.GL_FLOAT, false, 0, mTexBuf);

        GLES20.glUniformMatrix4fv(muTexMatrix, 1, false, texMatrix, 0);
        GLES20.glUniform1i(muUseTexMatrix, 0);
        GLES20.glUniformMatrix3fv(muHTop, 1, false, hTopCol, 0);
        GLES20.glUniformMatrix3fv(muHBot, 1, false, hBotCol, 0);
        float cropZ = active ? mSensor.getLastCropZoom() : 1.0f;
        float sharpAmt = active ? Math.max(0f, Math.min(1.0f, (cropZ - 1.0f) * 0.75f)) : 0f;
        GLES20.glUniform2f(muTexelStep, 1.0f / Math.max(1f, mRecordReqW), 1.0f / Math.max(1f, mRecordReqH));
        GLES20.glUniform1f(muSharpen, sharpAmt);

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);

        long ptsNs = tsNs > 0L ? tsNs : System.nanoTime();
        EGLExt.eglPresentationTimeANDROID(mDisplay, mRecordEglSurface, ptsNs);
        EGL14.eglSwapBuffers(mDisplay, mRecordEglSurface);

        if (mRecordFrameCount == 0) {
            XposedBridge.log("[KlimtX-HL] record first frame " + mRecordOutW + "x" + mRecordOutH
                + " ts=" + ptsNs + " active=" + active);
        }
        mRecordFrameCount++;
    }

    private static void toColMajor(float[] row, float[] col) {
        col[0] = row[0]; col[1] = row[3]; col[2] = row[6];
        col[3] = row[1]; col[4] = row[4]; col[5] = row[7];
        col[6] = row[2]; col[7] = row[5]; col[8] = row[8];
    }

    private void destroyRecordEglSurfaceOnGlThread() {
        if (mRecordEglSurface != EGL14.EGL_NO_SURFACE && mDisplay != EGL14.EGL_NO_DISPLAY) {
            try {
                EGL14.eglMakeCurrent(mDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                EGL14.eglDestroySurface(mDisplay, mRecordEglSurface);
            } catch (Throwable ignored) {}
            mRecordEglSurface = EGL14.EGL_NO_SURFACE;
            XposedBridge.log("[KlimtX-HL] record surface detached frames=" + mRecordFrameCount);
        }
        mRecordAttachRetries = 0;
        mRecordFrameCount = 0;
    }

    public void release() {
        if (mReleased) return;
        mReleased = true;
        final CountDownLatch latch = new CountDownLatch(1);
        mHandler.post(new Runnable() {
            @Override
            public void run() {
                cleanupOnGlThread();
                latch.countDown();
            }
        });
        try {
            latch.await(2, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {}
        mThread.quitSafely();
        XposedBridge.log("[KlimtX-HL] HorizonGlProxy released");
    }

    private void initEgl() {
        mDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        if (mDisplay == EGL14.EGL_NO_DISPLAY) {
            throw new RuntimeException("eglGetDisplay failed");
        }
        int[] version = new int[2];
        if (!EGL14.eglInitialize(mDisplay, version, 0, version, 1)) {
            throw new RuntimeException("eglInitialize failed");
        }
        int[] attribs = new int[]{
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE
        };
        EGLConfig[] configs = new EGLConfig[1];
        int[] numConfigs = new int[1];
        if (!EGL14.eglChooseConfig(mDisplay, attribs, 0, configs, 0, configs.length, numConfigs, 0)
            || numConfigs[0] <= 0) {
            throw new RuntimeException("eglChooseConfig (recordable) failed");
        }
        mEglConfig = configs[0];

        int[] ctxAttribs = new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE};
        mContext = EGL14.eglCreateContext(mDisplay, mEglConfig, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0);
        if (mContext == null || mContext == EGL14.EGL_NO_CONTEXT) {
            throw new RuntimeException("eglCreateContext failed");
        }

        int[] pbAttribs = new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE};
        mPbuffer = EGL14.eglCreatePbufferSurface(mDisplay, mEglConfig, pbAttribs, 0);
        if (mPbuffer == null || mPbuffer == EGL14.EGL_NO_SURFACE) {
            throw new RuntimeException("eglCreatePbufferSurface failed");
        }
        makeCurrent(mPbuffer);
        // Disable vsync blocking so swaps return immediately with minimal latency
        EGL14.eglSwapInterval(mDisplay, 0);
    }

    private void initProgram() {
        int vs = compileShader(GLES20.GL_VERTEX_SHADER, VERT_SHADER);
        int fs = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAG_SHADER);
        mProgram = GLES20.glCreateProgram();
        GLES20.glAttachShader(mProgram, vs);
        GLES20.glAttachShader(mProgram, fs);
        GLES20.glLinkProgram(mProgram);
        int[] link = new int[1];
        GLES20.glGetProgramiv(mProgram, GLES20.GL_LINK_STATUS, link, 0);
        if (link[0] == 0) {
            String log = GLES20.glGetProgramInfoLog(mProgram);
            throw new RuntimeException("GLES link failed: " + log);
        }
        GLES20.glDeleteShader(vs);
        GLES20.glDeleteShader(fs);

        maPos = GLES20.glGetAttribLocation(mProgram, "aPos");
        maTex = GLES20.glGetAttribLocation(mProgram, "aTex");
        muTexMatrix = GLES20.glGetUniformLocation(mProgram, "uTexMatrix");
        muUseTexMatrix = GLES20.glGetUniformLocation(mProgram, "uUseTexMatrix");
        muHTop = GLES20.glGetUniformLocation(mProgram, "uHTop");
        muHBot = GLES20.glGetUniformLocation(mProgram, "uHBot");
        muTexelStep = GLES20.glGetUniformLocation(mProgram, "uTexelStep");
        muSharpen = GLES20.glGetUniformLocation(mProgram, "uSharpen");

        mPosBuf = ByteBuffer.allocateDirect(QUAD_POS.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        mPosBuf.put(QUAD_POS).position(0);
        mTexBuf = ByteBuffer.allocateDirect(QUAD_TEX.length * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        mTexBuf.put(QUAD_TEX).position(0);
    }

    private boolean makeCurrent(EGLSurface surf) {
        if (mDisplay == EGL14.EGL_NO_DISPLAY || mContext == EGL14.EGL_NO_CONTEXT || surf == EGL14.EGL_NO_SURFACE) {
            return false;
        }
        return EGL14.eglMakeCurrent(mDisplay, surf, surf, mContext);
    }

    private void cleanupOnGlThread() {
        if (mPreviewStream != null) {
            mPreviewStream.releaseOnGlThread();
            mPreviewStream = null;
        }
        destroyRecordEglSurfaceOnGlThread();
        if (mDummyRecordSt != null) {
            try { mDummyRecordSt.setOnFrameAvailableListener(null); } catch (Throwable ignored) {}
        }
        if (mDummyRecordSurface != null) {
            try { mDummyRecordSurface.release(); } catch (Throwable ignored) {}
            mDummyRecordSurface = null;
        }
        if (mDummyRecordSt != null) {
            try { mDummyRecordSt.release(); } catch (Throwable ignored) {}
            mDummyRecordSt = null;
        }
        if (mDummyTexId != 0) {
            try { GLES20.glDeleteTextures(1, new int[]{mDummyTexId}, 0); } catch (Throwable ignored) {}
            mDummyTexId = 0;
        }
        if (mProgram != 0) {
            try { GLES20.glDeleteProgram(mProgram); } catch (Throwable ignored) {}
            mProgram = 0;
        }
        if (mDisplay != EGL14.EGL_NO_DISPLAY) {
            try {
                EGL14.eglMakeCurrent(mDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                if (mPbuffer != EGL14.EGL_NO_SURFACE) {
                    EGL14.eglDestroySurface(mDisplay, mPbuffer);
                }
                if (mContext != EGL14.EGL_NO_CONTEXT) {
                    EGL14.eglDestroyContext(mDisplay, mContext);
                }
                EGL14.eglTerminate(mDisplay);
            } catch (Throwable ignored) {}
        }
        mPbuffer = EGL14.EGL_NO_SURFACE;
        mContext = EGL14.EGL_NO_CONTEXT;
        mDisplay = EGL14.EGL_NO_DISPLAY;
    }

    private static int compileShader(int type, String src) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, src);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) {
            String log = GLES20.glGetShaderInfoLog(s);
            GLES20.glDeleteShader(s);
            throw new RuntimeException("Shader compile failed: " + log);
        }
        return s;
    }
}
