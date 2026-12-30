package dev.apps.klimtx.grip;

import android.app.UiModeManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.display.DisplayManager;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;
import android.view.InputDevice;
import android.view.Surface;
import android.view.accessibility.AccessibilityManager;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Shared Android Sensor HAL collector (50-100 Hz) + Layer-1 device context reader.
 * Delegates DSP, hard-state gates, noise rejection, pick-up settling, swipe arc fusion,
 * and TinyML MLP inference/training to Rust libgrip_core.so.
 */
public class GripSensorEngine implements GripEngine, SensorEventListener {
    public static final String TAG = "GripAware";

    public static final int TYPE_IMU_HAND_DETECT = 33171120;
    public static final int TYPE_SAR_ALGO_1 = 33171059;
    public static final int TYPE_SAR_RAW = 33171015;
    public static final int TYPE_OFFHAND = 33171067;

    // 50-100 Hz sampling period (no HIGH_SAMPLING_RATE_SENSORS perm needed for <=200 Hz)
    public static final int PERIOD_100HZ_US = 10000;
    public static final int PERIOD_50HZ_US = 20000;

    private static final float GRAVITY_ALPHA = 0.25f;
    private static final long MIN_STEP_MS = 10L;   // cap fusion <= 100 Hz
    private static final long UI_THROTTLE_MS = 66L;
    private static final long CONTEXT_POLL_MS = 400L;
    private static final long GT_SAMPLE_MS = 250L;
    private static final int MAX_LOG_ROWS = 2500;

    private final Context mAppCtx;
    private final SensorManager mSm;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final Object mLock = new Object();
    private final Snapshot mSnap = new Snapshot();
    private final ArrayDeque<String> mCsvRows = new ArrayDeque<String>();

    // Reusable JNI buffers (avoid per-tick GC churn at 50-100 Hz)
    private final float[] mJniIn = new float[19];
    private final float[] mJniOutF = new float[24];
    private final int[] mJniOutI = new int[8];

    private Sensor mGravitySensor;
    private Sensor mLinAccSensor;
    private Sensor mAccSensor;
    private Sensor mGyroSensor;
    private Sensor mRotSensor;
    private Sensor mProxSensor;
    private Sensor mImuHandSensor;
    private Sensor mSarAlgoSensor;
    private Sensor mSarRawSensor;
    private Sensor mOffhandSensor;

    private boolean mHasGravity;
    private boolean mRunning;
    private volatile boolean mMultiWindow;
    private volatile boolean mSelfVibrating;
    private volatile int mCachedFlags;
    private long mLastContextMs;
    private long mLastStepMs;
    private long mLastUiPushMs;
    private long mLastGtLogMs;
    private long mLastOhSaveMs;
    private int mLastLoggedImuState = -999;

    private OverrideMode mOverride = OverrideMode.AUTO;
    private int mDebounceMs = 350;
    private boolean mInvertTilt = false;
    private Side mGroundTruth = Side.UNKNOWN;
    private Listener mListener;
    private RawSampleListener mRawListener;

    public interface RawSampleListener {
        void onFusionSample(Snapshot snap);
    }

    public GripSensorEngine(Context ctx) {
        mAppCtx = ctx.getApplicationContext();
        GripProfile.loadIntoNative(mAppCtx);
        mSm = (SensorManager) mAppCtx.getSystemService(Context.SENSOR_SERVICE);
        if (mSm != null) {
            mGravitySensor = mSm.getDefaultSensor(Sensor.TYPE_GRAVITY);
            mLinAccSensor = mSm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION);
            mAccSensor = mSm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            mGyroSensor = mSm.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
            mRotSensor = mSm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
            if (mRotSensor == null) mRotSensor = mSm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
            mProxSensor = mSm.getDefaultSensor(Sensor.TYPE_PROXIMITY);
            mImuHandSensor = findSensorByType(mSm, TYPE_IMU_HAND_DETECT);
            mSarAlgoSensor = findSensorByType(mSm, TYPE_SAR_ALGO_1);
            mSarRawSensor = findSensorByType(mSm, TYPE_SAR_RAW);
            mOffhandSensor = findSensorByType(mSm, TYPE_OFFHAND);
        }
    }

    private static Sensor findSensorByType(SensorManager sm, int type) {
        Sensor direct = sm.getDefaultSensor(type);
        if (direct != null) return direct;
        List<Sensor> list = sm.getSensorList(Sensor.TYPE_ALL);
        for (Sensor s : list) {
            if (s.getType() == type) return s;
        }
        return null;
    }

    public boolean hasImuHand() { return mImuHandSensor != null; }
    public boolean hasSar() { return mSarAlgoSensor != null || mSarRawSensor != null; }
    public boolean hasMotion() { return mGravitySensor != null || mAccSensor != null; }
    public boolean hasLinearAcc() { return mLinAccSensor != null; }
    public boolean hasProximity() { return mProxSensor != null; }
    public boolean hasGravity() { synchronized (mLock) { return mHasGravity; } }

    public void setRawSampleListener(RawSampleListener listener) {
        mRawListener = listener;
    }

    @Override
    public void reloadProfile(Context ctx) {
        GripProfile.loadIntoNative(ctx != null ? ctx : mAppCtx);
        syncNativeConfig();
    }

    @Override
    public void setMultiWindow(boolean inMultiWindow) {
        mMultiWindow = inMultiWindow;
        mLastContextMs = 0L;
    }

    @Override
    public void setSelfVibrating(boolean vibrating) {
        mSelfVibrating = vibrating;
        mLastContextMs = 0L;
    }

    @Override
    public float[] feedSwipeArc(float[] normalizedXy) {
        float[] res = new float[2];
        if (!GripNativeEngine.isAvailable() || normalizedXy == null || normalizedXy.length < 8) return res;
        long now = SystemClock.uptimeMillis();
        GripNativeEngine.nativeFeedSwipeArc(normalizedXy, now, res);
        synchronized (mLock) {
            mSnap.arcScore = res[0];
            mSnap.arcConf = res[1];
        }
        if (res[1] > 0f) {
            Log.i(TAG, String.format(Locale.US, "EV=SWIPE arc=%.2f conf=%.2f pts=%d", res[0], res[1], normalizedXy.length / 2));
        }
        return res;
    }

    /**
     * Explicit user-confirmed sample learning (replaces unsafe blind passive learning).
     */
    @Override
    public void confirmLabel(GripProfile.Pose pose, int condId) {
        if (!GripNativeEngine.isAvailable() || pose == null || pose == GripProfile.Pose.UNKNOWN) return;
        float[] feat = new float[GripNativeEngine.NUM_FEATURES];
        Side side = pose == GripProfile.Pose.LEFT ? Side.LEFT : (pose == GripProfile.Pose.RIGHT ? Side.RIGHT : Side.UNKNOWN);
        synchronized (mLock) {
            if (!mHasGravity) return;
            System.arraycopy(mSnap.features, 0, feat, 0, GripNativeEngine.NUM_FEATURES);
        }
        long now = SystemClock.uptimeMillis();
        GripNativeEngine.nativeAddSample(pose.nativeId, GripNativeEngine.SRC_CONFIRM, condId, now, feat);
        GripNativeEngine.nativeRetrain();
        GripProfile.saveFromNative(mAppCtx);
        synchronized (mLock) {
            recordEventLocked("CONFIRM", mSnap.stableSide, side);
        }
    }

    @Override
    public String getSensorsSummary() {
        List<String> parts = new ArrayList<String>();
        if (mGravitySensor != null) parts.add("grav");
        if (mLinAccSensor != null) parts.add("linacc");
        if (mAccSensor != null) parts.add("acc");
        if (mGyroSensor != null) parts.add("gyro");
        if (mRotSensor != null) parts.add("rotv");
        if (mProxSensor != null) parts.add("prox");
        if (mImuHandSensor != null) parts.add("imu_hand");
        if (mSarAlgoSensor != null) parts.add("sar1");
        if (mSarRawSensor != null) parts.add("sx937x");
        if (mOffhandSensor != null) parts.add("offhand");
        if (parts.isEmpty()) return "none";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(parts.get(i));
        }
        return sb.toString();
    }

    @Override
    public void setListener(Listener listener) {
        mListener = listener;
    }

    @Override
    public void start() {
        if (mRunning || mSm == null) return;
        mRunning = true;
        mLastLoggedImuState = -999;
        mLastContextMs = 0L;
        mLastStepMs = 0L;
        syncNativeConfig();
        // 100 Hz request on HAL virtual sensors (Android typically delivers 50-100 Hz)
        reg(mGravitySensor, PERIOD_100HZ_US);
        reg(mLinAccSensor, PERIOD_100HZ_US);
        reg(mGyroSensor, PERIOD_100HZ_US);
        reg(mAccSensor, PERIOD_50HZ_US);
        reg(mRotSensor, PERIOD_50HZ_US);
        reg(mProxSensor, SensorManager.SENSOR_DELAY_NORMAL);
        reg(mImuHandSensor, SensorManager.SENSOR_DELAY_NORMAL);
        reg(mSarAlgoSensor, SensorManager.SENSOR_DELAY_NORMAL);
        reg(mSarRawSensor, SensorManager.SENSOR_DELAY_NORMAL);
        reg(mOffhandSensor, SensorManager.SENSOR_DELAY_NORMAL);

        GripProfile.Stats st = GripProfile.getStats();
        Log.i(TAG, "EV=START rust=" + (GripNativeEngine.isAvailable() ? 1 : 0)
            + " sensors=" + getSensorsSummary()
            + " debounce=" + mDebounceMs + "ms inv=" + (mInvertTilt ? 1 : 0)
            + " trained=" + st.trainedPoseCount + "/5 n=" + st.totalSamples());
    }

    private void reg(Sensor s, int periodUs) {
        if (s != null) {
            try {
                mSm.registerListener(this, s, periodUs);
            } catch (Throwable t) {
                Log.w(TAG, "REG_FAIL type=" + s.getType() + " err=" + t.getMessage());
            }
        }
    }

    @Override
    public void stop() {
        if (!mRunning) return;
        mRunning = false;
        if (mSm != null) {
            try { mSm.unregisterListener(this); } catch (Throwable ignored) {}
        }
        Log.i(TAG, "EV=STOP rows=" + getLogCount());
    }

    private void syncNativeConfig() {
        if (!GripNativeEngine.isAvailable()) return;
        int ov = mOverride == OverrideMode.FORCE_LEFT ? 1 : (mOverride == OverrideMode.FORCE_RIGHT ? 2 : 0);
        GripNativeEngine.nativeSetConfig(mDebounceMs, mInvertTilt, ov);
    }

    @Override
    public void setOverride(OverrideMode mode) {
        mOverride = mode != null ? mode : OverrideMode.AUTO;
        syncNativeConfig();
        long now = SystemClock.uptimeMillis();
        runFusionStep(now, true);
    }

    @Override
    public OverrideMode getOverride() {
        return mOverride;
    }

    @Override
    public void setDebounceMs(int ms) {
        mDebounceMs = Math.max(0, Math.min(2000, ms));
        syncNativeConfig();
    }

    @Override
    public void setInvertTilt(boolean invert) {
        mInvertTilt = invert;
        syncNativeConfig();
        runFusionStep(SystemClock.uptimeMillis(), true);
    }

    @Override
    public void setGroundTruth(Side gt) {
        mGroundTruth = gt != null ? gt : Side.UNKNOWN;
        long now = SystemClock.uptimeMillis();
        synchronized (mLock) {
            mSnap.groundTruth = mGroundTruth;
            mSnap.tsMs = now;
            recordEventLocked("GT", mSnap.stableSide, mSnap.stableSide);
        }
        pushSnapshot(now, true);
    }

    @Override
    public Side getGroundTruth() {
        return mGroundTruth;
    }

    @Override
    public int getLogCount() {
        synchronized (mCsvRows) { return mCsvRows.size(); }
    }

    @Override
    public void clearLogs() {
        synchronized (mCsvRows) { mCsvRows.clear(); }
        Log.i(TAG, "EV=CLEAR");
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (!mRunning || event == null || event.sensor == null || event.values == null) return;
        int type = event.sensor.getType();
        float[] v = event.values;
        long now = SystemClock.uptimeMillis();
        boolean triggerStep = false;

        synchronized (mLock) {
            mSnap.tsMs = now;
            if (type == Sensor.TYPE_GRAVITY && v.length >= 3) {
                mHasGravity = true;
                copySafe(v, mSnap.gravity, 3);
                triggerStep = true;
            } else if (type == Sensor.TYPE_LINEAR_ACCELERATION && v.length >= 3) {
                mSnap.hasLinAcc = true;
                copySafe(v, mSnap.linAcc, 3);
            } else if (type == Sensor.TYPE_ACCELEROMETER && v.length >= 3) {
                copySafe(v, mSnap.acc, 3);
                if (!mHasGravity) {
                    for (int i = 0; i < 3; i++) {
                        if (Float.isFinite(v[i])) {
                            mSnap.gravity[i] += GRAVITY_ALPHA * (v[i] - mSnap.gravity[i]);
                        }
                    }
                    triggerStep = true;
                }
            } else if (type == Sensor.TYPE_GYROSCOPE && v.length >= 3) {
                copySafe(v, mSnap.gyro, 3);
            } else if ((type == Sensor.TYPE_GAME_ROTATION_VECTOR || type == Sensor.TYPE_ROTATION_VECTOR)) {
                copySafe(v, mSnap.rotVec, Math.min(4, v.length));
            } else if (type == Sensor.TYPE_PROXIMITY && v.length >= 1) {
                float cm = Float.isFinite(v[0]) ? v[0] : 5f;
                float maxRange = event.sensor.getMaximumRange();
                mSnap.proxValid = true;
                mSnap.proxCm = cm;
                mSnap.proxNear = cm < Math.min(3.0f, Math.max(1.0f, maxRange * 0.5f));
            } else if (type == TYPE_IMU_HAND_DETECT) {
                mSnap.imuHandValid = true;
                copySafe(v, mSnap.imuHand, Math.min(6, v.length));
                int st = Math.round(mSnap.imuHand[0]);
                if (st != mLastLoggedImuState) {
                    mLastLoggedImuState = st;
                    recordEventLocked("IMU", mSnap.stableSide, mSnap.stableSide);
                } else {
                    appendCsvRowLocked("IMU", mSnap.stableSide, mSnap.stableSide);
                }
            } else if (type == TYPE_SAR_ALGO_1) {
                mSnap.sarAlgoValid = true;
                mSnap.sarAlgo = v.length > 0 && Float.isFinite(v[0]) ? v[0] : 0f;
                recordEventLocked("SAR", mSnap.stableSide, mSnap.stableSide);
            } else if (type == TYPE_SAR_RAW) {
                mSnap.sarRawValid = true;
                copySafe(v, mSnap.sarRaw, Math.min(3, v.length));
            } else if (type == TYPE_OFFHAND) {
                mSnap.offhandValid = true;
                mSnap.offhand = v.length > 0 && Float.isFinite(v[0]) ? v[0] : 0f;
            }
        }

        if (triggerStep) {
            runFusionStep(now, false);
        }
    }

    private static void copySafe(float[] src, float[] dst, int n) {
        for (int i = 0; i < n; i++) {
            float val = src[i];
            if (Float.isFinite(val)) dst[i] = val;
        }
    }

    private void runFusionStep(long now, boolean force) {
        if (!force && mLastStepMs > 0L && (now - mLastStepMs) < MIN_STEP_MS) {
            return;
        }
        long dt = mLastStepMs > 0L ? (now - mLastStepMs) : 0L;
        mLastStepMs = now;

        // Refresh Layer-1 Android settings flags ~2.5 Hz (zero per-event IPC)
        if (force || (now - mLastContextMs) >= CONTEXT_POLL_MS) {
            mLastContextMs = now;
            mCachedFlags = readDeviceFlags();
        }

        if (!GripNativeEngine.isAvailable()) return;

        Side prevSide;
        Side nextSide;
        boolean sideChanged;
        boolean ohCollected;
        Snapshot cbCopy = null;
        Snapshot rawCopy = null;

        synchronized (mLock) {
            if (dt > 0L && dt < 250L) {
                float instHz = 1000f / dt;
                mSnap.sampleHz = mSnap.sampleHz <= 0f ? instHz : (mSnap.sampleHz * 0.85f + instHz * 0.15f);
            }
            mJniIn[0] = mSnap.gravity[0];
            mJniIn[1] = mSnap.gravity[1];
            mJniIn[2] = mSnap.gravity[2];
            mJniIn[3] = mSnap.linAcc[0];
            mJniIn[4] = mSnap.linAcc[1];
            mJniIn[5] = mSnap.linAcc[2];
            mJniIn[6] = mSnap.hasLinAcc ? 1f : 0f;
            mJniIn[7] = mSnap.gyro[0];
            mJniIn[8] = mSnap.gyro[1];
            mJniIn[9] = mSnap.gyro[2];
            mJniIn[10] = mSnap.proxValid ? 1f : 0f;
            mJniIn[11] = mSnap.proxNear ? 1f : 0f;
            mJniIn[12] = mSnap.imuHandValid ? 1f : 0f;
            mJniIn[13] = mSnap.imuHand[0];
            mJniIn[14] = mSnap.imuHand[1];
            mJniIn[15] = mSnap.imuHand[2];
            mJniIn[16] = mSnap.sarRawValid ? 1f : 0f;
            mJniIn[17] = mSnap.sarRaw[0];
            mJniIn[18] = mSnap.sarRaw[1];

            GripNativeEngine.nativeStep(now, mCachedFlags, mJniIn, mJniOutF, mJniOutI);

            prevSide = mSnap.stableSide;
            mSnap.rawSide = sideFromInt(mJniOutI[0]);
            nextSide = sideFromInt(mJniOutI[1]);
            mSnap.stableSide = nextSide;
            sideChanged = mJniOutI[2] != 0;
            mSnap.pose = GripProfile.Pose.fromNativeId(mJniOutI[3]);
            mSnap.gate = mJniOutI[4];
            mSnap.noiseFlags = mJniOutI[5];
            mSnap.pickupActive = mJniOutI[6] != 0;
            ohCollected = mJniOutI[7] != 0;
            mSnap.oneHandCollected = ohCollected;

            mSnap.score = mJniOutF[0];
            mSnap.confidence = mJniOutF[1];
            mSnap.holdProgress = mJniOutF[2];
            mSnap.rollDeg = mJniOutF[3];
            mSnap.pitchDeg = mJniOutF[4];
            mSnap.linRms = mJniOutF[5];
            mSnap.linHpRms = mJniOutF[6];
            mSnap.gyroRms = mJniOutF[7];
            mSnap.arcScore = mJniOutF[8];
            mSnap.arcConf = mJniOutF[9];
            System.arraycopy(mJniOutF, 10, mSnap.features, 0, GripNativeEngine.NUM_FEATURES);
            mSnap.mlpLoss = mJniOutF[22];
            mSnap.mlpAcc = mJniOutF[23];
            mSnap.source = buildSourceLabel(mSnap);

            if (sideChanged || (force && mOverride != OverrideMode.AUTO)) {
                recordEventLocked("CHG", prevSide, nextSide);
                cbCopy = mSnap.copy();
            }
            if (ohCollected) {
                appendCsvRowLocked("OH_ADD", prevSide, nextSide);
            }
            if (mGroundTruth != Side.UNKNOWN && now - mLastGtLogMs >= GT_SAMPLE_MS) {
                mLastGtLogMs = now;
                appendCsvRowLocked("TICK", mSnap.stableSide, mSnap.stableSide);
            }
            if (mRawListener != null) {
                rawCopy = mSnap.copy();
            }
        }

        // Persist newly collected one-hand samples periodically (never on every tick)
        if (ohCollected && (now - mLastOhSaveMs) >= 10000L) {
            mLastOhSaveMs = now;
            GripProfile.saveFromNative(mAppCtx);
        }

        if (rawCopy != null && mRawListener != null) {
            mRawListener.onFusionSample(rawCopy);
        }
        if (cbCopy != null && mListener != null) {
            final Side p = prevSide, n = nextSide;
            final Snapshot finalCb = cbCopy;
            mMain.post(() -> {
                if (mListener != null) mListener.onSideChanged(p, n, finalCb);
            });
        }
        pushSnapshot(now, force);
    }

    private static Side sideFromInt(int code) {
        if (code == 1) return Side.LEFT;
        if (code == 2) return Side.RIGHT;
        return Side.UNKNOWN;
    }

    private String buildSourceLabel(Snapshot s) {
        if (mOverride != OverrideMode.AUTO) return "manual";
        if (s.gate != GripNativeEngine.GATE_NONE) return GripNativeEngine.gateName(s.gate);
        if (s.pickupActive) return "PICKUP";
        String base = s.mlpAcc > 0f ? "mlp+imu" : (s.imuHandValid ? "imu+tilt" : "tilt");
        if (s.arcConf > 0.1f) base += "+arc";
        String noise = GripNativeEngine.noiseText(s.noiseFlags);
        return noise.isEmpty() ? base : (base + "|" + noise);
    }

    private int readDeviceFlags() {
        int flags = 0;
        if (mMultiWindow) flags |= GripNativeEngine.FLAG_MULTI_WINDOW;
        if (mSelfVibrating) flags |= GripNativeEngine.FLAG_SELF_VIBRATING;

        try {
            DisplayManager dm = (DisplayManager) mAppCtx.getSystemService(Context.DISPLAY_SERVICE);
            if (dm != null) {
                Display[] displays = dm.getDisplays();
                if (displays != null && displays.length > 1) {
                    flags |= GripNativeEngine.FLAG_EXT_DISPLAY;
                }
                Display d0 = dm.getDisplay(Display.DEFAULT_DISPLAY);
                if (d0 != null) {
                    int rot = d0.getRotation();
                    if (rot == Surface.ROTATION_90 || rot == Surface.ROTATION_270) {
                        flags |= GripNativeEngine.FLAG_LANDSCAPE;
                    }
                }
            }
        } catch (Throwable ignored) {}

        try {
            UiModeManager um = (UiModeManager) mAppCtx.getSystemService(Context.UI_MODE_SERVICE);
            if (um != null && um.getCurrentModeType() == Configuration.UI_MODE_TYPE_CAR) {
                flags |= GripNativeEngine.FLAG_CAR_MODE;
            }
        } catch (Throwable ignored) {}

        try {
            Intent dock = mAppCtx.registerReceiver(null, new IntentFilter(Intent.ACTION_DOCK_EVENT));
            if (dock != null && dock.getIntExtra(Intent.EXTRA_DOCK_STATE, Intent.EXTRA_DOCK_STATE_UNDOCKED)
                    != Intent.EXTRA_DOCK_STATE_UNDOCKED) {
                flags |= GripNativeEngine.FLAG_DOCK;
            }
        } catch (Throwable ignored) {}

        try {
            int[] ids = InputDevice.getDeviceIds();
            for (int id : ids) {
                InputDevice dev = InputDevice.getDevice(id);
                if (dev == null || dev.isVirtual()) continue;
                int src = dev.getSources();
                boolean ext = dev.isExternal();
                if (ext && ((src & InputDevice.SOURCE_MOUSE) != 0
                        || (src & InputDevice.SOURCE_GAMEPAD) != 0
                        || (src & InputDevice.SOURCE_JOYSTICK) != 0
                        || (src & InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD)) {
                    flags |= GripNativeEngine.FLAG_PERIPHERAL;
                    break;
                }
            }
        } catch (Throwable ignored) {}

        try {
            AccessibilityManager am = (AccessibilityManager) mAppCtx.getSystemService(Context.ACCESSIBILITY_SERVICE);
            if (am != null && am.isTouchExplorationEnabled()) {
                flags |= GripNativeEngine.FLAG_A11Y_EXPLORE;
            }
        } catch (Throwable ignored) {}

        // One-handed mode: support both AOSP & HyperOS/MIUI setting keys
        flags |= readOneHandedFlag();

        // Audio / Speaker state for vibration-noise correlation
        try {
            AudioManager audio = (AudioManager) mAppCtx.getSystemService(Context.AUDIO_SERVICE);
            if (audio != null) {
                int mode = audio.getMode();
                if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION
                        || mode == AudioManager.MODE_RINGTONE) {
                    flags |= GripNativeEngine.FLAG_CALL_AUDIO_MODE;
                }
                if (audio.isMusicActive()) flags |= GripNativeEngine.FLAG_MEDIA_ACTIVE;
                if (audio.isSpeakerphoneOn()) {
                    flags |= GripNativeEngine.FLAG_SPEAKER_ACTIVE;
                } else {
                    AudioDeviceInfo[] outs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
                    for (AudioDeviceInfo info : outs) {
                        if (info.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
                            flags |= GripNativeEngine.FLAG_SPEAKER_ACTIVE;
                            break;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}

        return flags;
    }

    private int readOneHandedFlag() {
        try {
            // MIUI/HyperOS handy_mode_state: 0=off, 1=left, 2=right (verify exact key on klimt when adb online)
            int miui = Settings.System.getInt(mAppCtx.getContentResolver(), "handy_mode_state", -1);
            if (miui == 1) return GripNativeEngine.FLAG_ONE_HAND_LEFT;
            if (miui == 2) return GripNativeEngine.FLAG_ONE_HAND_RIGHT;
            int miuiG = Settings.Global.getInt(mAppCtx.getContentResolver(), "handy_mode_state", -1);
            if (miuiG == 1) return GripNativeEngine.FLAG_ONE_HAND_LEFT;
            if (miuiG == 2) return GripNativeEngine.FLAG_ONE_HAND_RIGHT;
            // AOSP fallback (only exposes activation, not side directly unless direction key exists)
            int aosp = Settings.Secure.getInt(mAppCtx.getContentResolver(), "one_handed_mode_activated", 0);
            if (aosp == 1) {
                int dir = Settings.Secure.getInt(mAppCtx.getContentResolver(), "one_handed_mode_direction", -1);
                if (dir == 0) return GripNativeEngine.FLAG_ONE_HAND_LEFT;
                if (dir == 1) return GripNativeEngine.FLAG_ONE_HAND_RIGHT;
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    private void pushSnapshot(long now, boolean force) {
        if (!force && now - mLastUiPushMs < UI_THROTTLE_MS) return;
        mLastUiPushMs = now;
        if (mListener != null) {
            final Snapshot copy;
            synchronized (mLock) { copy = mSnap.copy(); }
            mMain.post(() -> {
                if (mListener != null) mListener.onSnapshot(copy);
            });
        }
    }

    private void recordEventLocked(String ev, Side prev, Side next) {
        Log.i(TAG, formatLogLine(ev, prev, next, mSnap));
        appendCsvRowLocked(ev, prev, next);
    }

    public static String formatLogLine(String ev, Side prev, Side next, Snapshot s) {
        return String.format(Locale.US,
            "EV=%s side=%s->%s pose=%s gate=%s noise=%s pu=%d hz=%.0f conf=%.2f sc=%+.2f src=%s gt=%s "
                + "roll=%.1f pitch=%.1f linRms=%.2f hp=%.2f gyRms=%.2f prox=%s arc=%.2f/%.2f",
            ev, prev.code, next.code, s.pose.code, GripNativeEngine.gateName(s.gate),
            GripNativeEngine.noiseText(s.noiseFlags), s.pickupActive ? 1 : 0, s.sampleHz,
            s.confidence, s.score, s.source, s.groundTruth.code,
            s.rollDeg, s.pitchDeg, s.linRms, s.linHpRms, s.gyroRms,
            s.proxValid ? (s.proxNear ? "NEAR" : "FAR") : "-", s.arcScore, s.arcConf);
    }

    public static final String CSV_HEADER =
        "ts_ms,ev,prev,next,pose,gt,gate,noise,pickup,oh_col,hz,score,conf,src,roll_deg,pitch_deg,"
            + "gx,gy,gz,lax,lay,laz,lin_rms,lin_hp,ax,ay,az,gyx,gyy,gyz,gyro_rms,"
            + "rv0,rv1,rv2,rv3,prox_cm,prox_near,arc_sc,arc_cf,"
            + "imu0,imu1,imu2,imu3,imu4,imu5,sar1,sar_r0,sar_r1,sar_r2,offhand";

    private void appendCsvRowLocked(String ev, Side prev, Side next) {
        Snapshot s = mSnap;
        String row = String.format(Locale.US,
            "%d,%s,%s,%s,%s,%s,%s,%d,%d,%d,%.1f,%.3f,%.3f,%s,%.2f,%.2f,"
                + "%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,"
                + "%.3f,%.3f,%.3f,%.3f,%.2f,%d,%.3f,%.3f,"
                + "%.2f,%.2f,%.2f,%.2f,%.2f,%.2f,%.1f,%.2f,%.2f,%.2f,%.1f",
            s.tsMs, ev, prev.code, next.code, s.pose.code, s.groundTruth.code,
            GripNativeEngine.gateName(s.gate), s.noiseFlags, s.pickupActive ? 1 : 0,
            s.oneHandCollected ? 1 : 0, s.sampleHz, s.score, s.confidence, s.source,
            s.rollDeg, s.pitchDeg,
            s.gravity[0], s.gravity[1], s.gravity[2],
            s.linAcc[0], s.linAcc[1], s.linAcc[2], s.linRms, s.linHpRms,
            s.acc[0], s.acc[1], s.acc[2],
            s.gyro[0], s.gyro[1], s.gyro[2], s.gyroRms,
            s.rotVec[0], s.rotVec[1], s.rotVec[2], s.rotVec[3],
            s.proxCm, s.proxNear ? 1 : 0, s.arcScore, s.arcConf,
            s.imuHand[0], s.imuHand[1], s.imuHand[2], s.imuHand[3], s.imuHand[4], s.imuHand[5],
            s.sarAlgo, s.sarRaw[0], s.sarRaw[1], s.sarRaw[2], s.offhand);
        synchronized (mCsvRows) {
            if (mCsvRows.size() >= MAX_LOG_ROWS) mCsvRows.removeFirst();
            mCsvRows.addLast(row);
        }
    }

    @Override
    public String exportCsv(Context ctx) {
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        String name = "grip_log_" + stamp + ".csv";
        StringBuilder sb = new StringBuilder(CSV_HEADER).append('\n');
        int count;
        synchronized (mCsvRows) {
            count = mCsvRows.size();
            for (String r : mCsvRows) sb.append(r).append('\n');
        }
        byte[] data = sb.toString().getBytes(StandardCharsets.UTF_8);

        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Downloads.DISPLAY_NAME, name);
            cv.put(MediaStore.Downloads.MIME_TYPE, "text/csv");
            cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + GripProfile.EXPORT_SUBDIR);
            Uri uri = ctx.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) return null;
            try (OutputStream os = ctx.getContentResolver().openOutputStream(uri)) {
                if (os == null) return null;
                os.write(data);
                os.flush();
                Log.i(TAG, "EV=EXPORT path=Download/" + GripProfile.EXPORT_SUBDIR + "/" + name + " rows=" + count);
                return "Download/" + GripProfile.EXPORT_SUBDIR + "/" + name + " (" + count + ")";
            } catch (Throwable t) {
                Log.e(TAG, "EXPORT_FAIL " + t.getMessage());
                return null;
            }
        }
        return null;
    }
}
