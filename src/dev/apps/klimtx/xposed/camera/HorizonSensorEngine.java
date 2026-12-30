package dev.apps.klimtx.xposed.camera;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import de.robv.android.xposed.XposedBridge;

/**
 * 400 Hz direct hardware IMU (lsm6dsvq_gyro + lsm6dsvq_acc) SO(3) complementary quaternion fusion
 * with high-G centrifugal rejection, online gyro bias estimation, SLERP ring buffer,
 * spin-aware 3D virtual gimbal target, and exact rolling-shutter 3x3 homography builder.
 */
public final class HorizonSensorEngine implements SensorEventListener {
    private static final int BUF_SIZE = 512; // ~1.28s at 400Hz
    private static final long MAX_TS_DIFF_NS = 2_000_000_000L;
    private static final long MAX_EXTRAP_NS = 25_000_000L;
    private static final float GRAVITY_NORM = 9.80665f;
    private static final float HALF_PI = (float) (Math.PI * 0.5);
    private static final float PI = (float) Math.PI;
    private static final float HYSTERESIS_RAD = (float) Math.toRadians(12.0);

    // Virtual gimbal adaptive time constants (seconds)
    private static final float SPIN_GYRO_THRESH = 0.50f;   // rad/s (~29 deg/s)
    private static final float SPIN_ROLL_THRESH = 0.18f;   // rad/s (~10 deg/s)
    private static final long SPIN_HOLD_NS = 1_200_000_000L; // hold hard lock 1.2s after spin/oscillation
    private static final float STEADY_ROLL_MAX = 0.14f;    // rad/s (~8 deg/s) for genuine steady pan
    private static final float TAU_STEADY_SEC = 1.0f;      // slow re-center only when truly still
    private static final float TAU_LEASH_SEC = 0.28f;      // smooth boundary leash (no snap!)
    private static final float OUT_SCALE_REL_TAU = 0.35f;  // smooth release for outScale (prevents 1.0->0.34->1.0 jerks)

    // Stable-Action inspired linear translation damping (400Hz dt-independent)
    // Equivalent to velocityDecay=0.82 (slightly boosted to 85ms) & positionDecay=0.992 (1.04s) at 120Hz
    private static final float TRANS_DEADZONE_MPS2 = 0.28f;
    private static final float TRANS_TAU_VEL_SEC = 0.065f;
    private static final float TRANS_TAU_POS_SEC = 0.35f;    // return cleanly within ~0.35s (never stay -10% off-center!)
    private static final float TRANS_SENS = 1.25f;           // gentle hand-shake damping without centrifugal yank
    private static final float TRANS_SPIN_GATE_RAD = 3.2f;   // (~183 deg/s) gate accel integration during extreme whips
    private static final float WRIST_LEVER_Y_M = 0.075f;   // ~7.5cm from wrist pivot (bottom grip) to lens

    // High-G accel gating (rejects centrifugal acceleration during whips/throws)
    private static final float ACC_GATE_MIN = 0.85f * GRAVITY_NORM;
    private static final float ACC_GATE_MAX = 1.15f * GRAVITY_NORM;
    private static final float ACC_GYRO_GATE_RAD = 2.5f;   // rad/s (~143 deg/s)
    private static final float KP_ACCEL = 0.65f;           // complementary gravity gain

    private final Context mAppContext;
    private final SensorManager mSm;
    private final Sensor mGyro;
    private final Sensor mAccel;
    private final Sensor mFallbackRot;
    private final boolean mUseDirectImu;

    private HandlerThread mThread;
    private Handler mHandler;
    private volatile boolean mRunning = false;

    // Ring buffer protected by mLock (all zero-allocation arrays)
    private final Object mLock = new Object();
    private final long[] mTsBuf = new long[BUF_SIZE];
    private final float[] mQxBuf = new float[BUF_SIZE];
    private final float[] mQyBuf = new float[BUF_SIZE];
    private final float[] mQzBuf = new float[BUF_SIZE];
    private final float[] mQwBuf = new float[BUF_SIZE];
    private final float[] mWxBuf = new float[BUF_SIZE];
    private final float[] mWyBuf = new float[BUF_SIZE];
    private final float[] mWzBuf = new float[BUF_SIZE];
    private int mHead = 0;
    private int mCount = 0;

    // Direct IMU complementary filter state (mLock)
    private boolean mQuatInit = false;
    private float mQx = 0f, mQy = 0f, mQz = 0f, mQw = 1f;
    private long mLastGyroTsNs = 0L;
    private float mAccX = 0f, mAccY = 0f, mAccZ = GRAVITY_NORM;
    private float mAccMag = GRAVITY_NORM;
    private boolean mHasAccel = false;
    private float mBiasX = 0f, mBiasY = 0f, mBiasZ = 0f;
    private float mLastRawRoll = 0f;
    private float mSmoothRollRate = 0f;
    private volatile float mSmoothGyroSpeed = 0f;
    private long mGyroSampleCount = 0L;
    private long mGyroRateWindowStartNs = 0L;
    private volatile int mMeasuredGyroHz = 0;

    // Virtual gimbal target forward direction in world frame (strictly horizon-locked)
    private boolean mTgtInit = false;
    private float mTgtFx = 0f, mTgtFy = 1f, mTgtFz = 0f;
    private float mLastFx = 0f, mLastFy = 1f, mLastFz = 0f;
    private long mLastMotionNs = 0L;
    private float mLastMaxConeRad = (float) Math.toRadians(5.0);
    private volatile boolean mBaseLocked = true;
    private volatile float mBaseRollRad = 0f; // Strictly portrait-locked (0 rad); never switches to landscape
    private volatile float mCurrentDeltaRad = 0f;
    private volatile float mErrYaw = 0f;
    private volatile float mErrPitch = 0f;
    private volatile float mSmoothSin = 0f;
    private volatile float mSmoothCos = 1f;
    private volatile boolean mSmoothInit = false;

    // Linear translation + wrist-pivot damping state (mLock)
    private float mTransVelX = 0f, mTransVelY = 0f;
    private float mTransOffX = 0f, mTransOffY = 0f;
    private volatile float mLastTransX = 0f, mLastTransY = 0f;
    private volatile float mLastOutScale = 0f;
    private float mSmoothOutScale = 1.0f;
    private long mLastOutScaleNs = 0L;
    private float mSpinLockFade = 1.0f;
    private volatile float mLastCropZoom = 1f;
    private volatile float mLastTsDiffMs = 0f;
    private volatile long mLastCam2TsNs = 0L;
    private volatile long mLastStTsNs = 0L;
    private volatile int mQueryMissCount = 0;
    private volatile float mLastBufSpanMs = 0f;
    private volatile float mLastAccRollDeg = 0f;
    private volatile float mLastUnclampedRollDeg = 0f;
    private volatile long mLastRecordSampleTsNs = 0L;

    // Gyroflow-style asymmetric Dynamic Zoom envelope
    private float mDynZoom = 1.0f;
    private long mLastDynZoomNs = 0L;

    // Live Camera2 metadata updated from TotalCaptureResult
    private volatile long mLastExposureNs = 16_666_667L;
    private volatile int mLastIso = 200;
    private volatile long mLastRollingShutterNs = 12_000_000L;
    private volatile float mLastFocalMm = 6.45f;
    private volatile float mLastSensorWidthMm = 9.8058f;
    private volatile float mLastZoomRatio = 1.0f;
    private volatile boolean mIsUltraWide = false;

    // Scratch buffers for GL thread (single consumer, zero allocations)
    private final float[] mQImuTmp = new float[4];
    private final float[] mRImuTmp = new float[9];
    private final float[] mQMid = new float[4];
    private final float[] mQTop = new float[4];
    private final float[] mQBot = new float[4];
    private final float[] mQBase = new float[4];
    private final float[] mQTgt = new float[4];
    private final float[] mQDelta = new float[4];
    private final float[] mRFrame = new float[9];
    private final float[] mRTgt = new float[9];
    private final float[] mRCorr = new float[9];
    private final float[] mHTmp = new float[9];
    private final float[] mTgtDirTmp = new float[3];
    private final float[] mCurDirTmp = new float[3];
    private final float[] mRightTmp = new float[3];
    private final float[] mUpTmp = new float[3];

    public HorizonSensorEngine(Context ctx) {
        mAppContext = ctx.getApplicationContext();
        mSm = (SensorManager) mAppContext.getSystemService(Context.SENSOR_SERVICE);
        Sensor g = mSm != null ? mSm.getDefaultSensor(Sensor.TYPE_GYROSCOPE) : null;
        Sensor a = mSm != null ? mSm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) : null;
        mGyro = g;
        mAccel = a;
        mUseDirectImu = (g != null && a != null);
        Sensor fb = null;
        if (!mUseDirectImu && mSm != null) {
            fb = mSm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
            if (fb == null) fb = mSm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        }
        mFallbackRot = fb;
    }

    public boolean isAvailable() {
        return mSm != null && (mUseDirectImu || mFallbackRot != null);
    }

    public boolean isUsingDirectImu() {
        return mUseDirectImu;
    }

    public int getMeasuredGyroHz() {
        return mMeasuredGyroHz;
    }

    public float getAngularSpeedRadPerSec() {
        return mSmoothGyroSpeed;
    }

    public long getLastExposureNs() {
        return mLastExposureNs;
    }

    public int getLastIso() {
        return mLastIso;
    }

    public long getLastRollingShutterNs() {
        return mLastRollingShutterNs;
    }

    public float getLastFocalMm() {
        return mLastFocalMm;
    }

    public float getLastZoomRatio() {
        return mLastZoomRatio;
    }

    public float getLastOutScale() {
        return mLastOutScale;
    }

    public float getLastCropZoom() {
        return mLastCropZoom;
    }

    public float getLastTsDiffMs() {
        return mLastTsDiffMs;
    }

    public float getLastStMinusCam2Ms() {
        long st = mLastStTsNs;
        long c2 = mLastCam2TsNs;
        if (st <= 0L || c2 <= 0L) return 0f;
        return (st - c2) / 1e6f;
    }

    public int getQueryMissCount() {
        return mQueryMissCount;
    }

    public float getLastBufSpanMs() {
        return mLastBufSpanMs;
    }

    public float getLastAccRollDeg() {
        return mLastAccRollDeg;
    }

    public float getLastUnclampedRollDeg() {
        return mLastUnclampedRollDeg;
    }

    public float getRollDegAtOffsetMs(long frameTsNs, float offsetMs) {
        long t = frameTsNs + (long) (offsetMs * 1_000_000f);
        float[] q = new float[4];
        float[] r = new float[9];
        synchronized (mLock) {
            queryQuaternionLocked(t, q);
        }
        quatToMat(q, r);
        float gx = r[6], gy = r[7];
        if (Math.hypot(gx, gy) <= 0.15f) return Float.NaN;
        return (float) Math.toDegrees(Math.atan2(gx, gy));
    }

    public void updateCam2Timestamp(long sensorTsNs) {
        if (sensorTsNs > 0L) mLastCam2TsNs = sensorTsNs;
    }

    public float getLastTransX() {
        return mLastTransX;
    }

    public float getLastTransY() {
        return mLastTransY;
    }

    public float getErrYawDeg() {
        return (float) Math.toDegrees(mErrYaw);
    }

    public float getErrPitchDeg() {
        return (float) Math.toDegrees(mErrPitch);
    }

    public void updateCaptureMetadata(long exposureNs, int iso, long rollingShutterNs,
                                      float focalMm, float zoomRatio, float sensorWidthMm) {
        if (exposureNs > 0L) mLastExposureNs = exposureNs;
        if (iso > 0) mLastIso = iso;
        if (rollingShutterNs >= 0L && rollingShutterNs <= 40_000_000L) {
            mLastRollingShutterNs = rollingShutterNs;
        }
        if (focalMm > 0.5f) {
            if (Math.abs(focalMm - mLastFocalMm) > 0.35f) {
                // Lens switched (e.g. 0.6x <-> 1x <-> tele): reset target gimbal cleanly
                synchronized (mLock) {
                    mTgtFx = mLastFx;
                    mTgtFy = mLastFy;
                    mTgtFz = mLastFz;
                    mErrYaw = 0f;
                    mErrPitch = 0f;
                    mTransVelX = 0f; mTransVelY = 0f;
                    mTransOffX = 0f; mTransOffY = 0f;
                    mLastMotionNs = 0L;
                }
            }
            mLastFocalMm = focalMm;
            mIsUltraWide = focalMm < 3.5f;
        }
        if (sensorWidthMm > 1.0f) {
            mLastSensorWidthMm = sensorWidthMm;
        } else {
            mLastSensorWidthMm = mIsUltraWide ? 4.48f : 9.8058f;
        }
        if (zoomRatio >= 0.4f && zoomRatio <= 20f) {
            mLastZoomRatio = zoomRatio;
        }
    }

    public synchronized void start() {
        if (mRunning || mSm == null) return;
        mThread = new HandlerThread("KlimtX-HorizonSensor", Process.THREAD_PRIORITY_URGENT_DISPLAY);
        mThread.start();
        mHandler = new Handler(mThread.getLooper());
        synchronized (mLock) {
            mHead = 0;
            mCount = 0;
            mQuatInit = false;
            mLastGyroTsNs = 0L;
            mSmoothInit = false;
            mTgtInit = false;
            mGyroSampleCount = 0L;
            mGyroRateWindowStartNs = 0L;
            mSmoothGyroSpeed = 0f;
            mSmoothRollRate = 0f;
            mLastMotionNs = 0L;
            mTransVelX = 0f; mTransVelY = 0f;
            mTransOffX = 0f; mTransOffY = 0f;
            mLastTransX = 0f; mLastTransY = 0f;
            mLastOutScale = 0f;
            mSmoothOutScale = 1.0f;
            mLastOutScaleNs = 0L;
            mSpinLockFade = 1.0f;
        }
        if (mUseDirectImu) {
            mSm.registerListener(this, mAccel, SensorManager.SENSOR_DELAY_FASTEST, mHandler);
            mSm.registerListener(this, mGyro, SensorManager.SENSOR_DELAY_FASTEST, mHandler);
            XposedBridge.log("[KlimtX-HL] IMU started: direct 400Hz gyro+accel fusion");
        } else if (mFallbackRot != null) {
            mSm.registerListener(this, mFallbackRot, SensorManager.SENSOR_DELAY_FASTEST, mHandler);
            XposedBridge.log("[KlimtX-HL] IMU started: fallback rotation vector");
        }
        mRunning = true;
    }

    public synchronized void stop() {
        if (!mRunning) return;
        mRunning = false;
        try {
            mSm.unregisterListener(this);
        } catch (Throwable ignored) {}
        if (mThread != null) {
            mThread.quitSafely();
            mThread = null;
            mHandler = null;
        }
        mBaseLocked = true;
        mSmoothInit = false;
    }

    public void lockBaseOrientation() {
        synchronized (mLock) {
            mTgtFx = mLastFx;
            mTgtFy = mLastFy;
            mTgtFz = mLastFz;
            mTgtInit = true;
            mErrYaw = 0f;
            mErrPitch = 0f;
            mBaseRollRad = 0f; // Always strictly portrait lock
            mTransVelX = 0f; mTransVelY = 0f;
            mTransOffX = 0f; mTransOffY = 0f;
            mLastMotionNs = 0L;
        }
        mBaseLocked = true;
    }

    public void unlockBaseOrientation() {
        // Keep strictly portrait lock (never auto-snap to landscape)
        mBaseRollRad = 0f;
        mBaseLocked = true;
    }

    public float getCurrentRollDeg() {
        return (float) Math.toDegrees(mCurrentDeltaRad);
    }

    public void getStabilizedPan(float[] outYawPitch) {
        if (outYawPitch == null || outYawPitch.length < 2) return;
        outYawPitch[0] = mErrYaw;
        outYawPitch[1] = mErrPitch;
    }

    /**
     * Computes exact 3x3 portrait-canonical homographies (H_top, H_bot) mapping target UV [-0.5, 0.5]
     * into source frame UV [-0.5, 0.5] with rolling-shutter compensation and zero-black-edge safety.
     *
     * @param frameTsNs start-of-exposure timestamp (BOOTTIME ns, matches Camera2 REALTIME)
     * @param cfg current HorizonConfig
     * @param portraitW width of portrait frame (e.g. 1080)
     * @param portraitH height of portrait frame (e.g. 1920)
     * @param extraFlipRad optional smooth 180° flip offset for preview (0 for record!)
     * @param outHTop output 3x3 row-major matrix for top sensor row
     * @param outHBot output 3x3 row-major matrix for bottom sensor row
     * @return computed crop zoom (>= 1.0) applied
     */
    public float computeHomographies(long frameTsNs, HorizonConfig cfg,
                                     int portraitW, int portraitH,
                                     float extraFlipRad,
                                     float[] outHTop, float[] outHBot) {
        long expNs = mLastExposureNs;
        long rsNs = cfg.rollingShutter ? mLastRollingShutterNs : 0L;
        long offNs = cfg.gyroOffsetMs * 1_000_000L;

        // Measure live clock offset between latest IMU sample and camera frame timestamp
        long latestGyroTs;
        long oldestGyroTs;
        synchronized (mLock) {
            latestGyroTs = mCount > 0 ? mTsBuf[(mHead - 1 + BUF_SIZE) % BUF_SIZE] : 0L;
            oldestGyroTs = mCount > 0 ? mTsBuf[(mHead - mCount + BUF_SIZE) % BUF_SIZE] : 0L;
            mLastAccRollDeg = (float) Math.toDegrees(Math.atan2(mAccX, mAccY));
        }
        if (frameTsNs > 0L) mLastStTsNs = frameTsNs;
        if (frameTsNs > 0L && latestGyroTs > 0L) {
            mLastTsDiffMs = (latestGyroTs - frameTsNs) / 1e6f;
            mLastBufSpanMs = (latestGyroTs - oldestGyroTs) / 1e6f;
        }

        // Exact exposure midpoint for frame center + top/bottom readout row times
        long tMid = frameTsNs > 0L ? (frameTsNs + expNs / 2L + rsNs / 2L + offNs) : 0L;
        long tTop = frameTsNs > 0L ? (frameTsNs + expNs / 2L + offNs) : 0L;
        long tBot = frameTsNs > 0L ? (tTop + rsNs) : 0L;

        float tgtFx, tgtFy, tgtFz, baseRoll, transOffX, transOffY;
        synchronized (mLock) {
            queryQuaternionLocked(tMid, mQMid);
            queryQuaternionLocked(tTop, mQTop);
            queryQuaternionLocked(tBot, mQBot);
            tgtFx = mTgtFx;
            tgtFy = mTgtFy;
            tgtFz = mTgtFz;
            baseRoll = mBaseRollRad;
            transOffX = mTransOffX;
            transOffY = mTransOffY;
        }

        // Convert mid quaternion to current forward & roll
        quatToMat(mQMid, mRFrame);
        // Rear camera optical axis is -Z_dev -> column 2 negated
        float curFx = -mRFrame[2];
        float curFy = -mRFrame[5];
        float curFz = -mRFrame[8];
        // Gravity in device frame = R^T * (0,0,1) = row 2
        float gx = mRFrame[6];
        float gy = mRFrame[7];
        float hMag = (float) Math.hypot(gx, gy);
        float rawRoll = hMag > 0.15f ? (float) Math.atan2(gx, gy) : mLastRawRoll;

        // Always locked strictly to portrait (0 rad); never switches to landscape
        baseRoll = 0f;
        mBaseRollRad = 0f;

        float deltaRoll = wrapPi(rawRoll);
        mLastUnclampedRollDeg = (float) Math.toDegrees(deltaRoll);

        // Apply optional lock-angle clamp (±45° or ±30°)
        boolean clamped = false;
        float clampedRoll = deltaRoll;
        if (cfg.lockMode == HorizonConfig.MODE_45) {
            float lim = (float) Math.toRadians(45.0);
            if (deltaRoll > lim) { clampedRoll = lim; clamped = true; }
            else if (deltaRoll < -lim) { clampedRoll = -lim; clamped = true; }
        } else if (cfg.lockMode == HorizonConfig.MODE_30) {
            float lim = (float) Math.toRadians(30.0);
            if (deltaRoll > lim) { clampedRoll = lim; clamped = true; }
            else if (deltaRoll < -lim) { clampedRoll = -lim; clamped = true; }
        }

        // Optional micro-jitter smoothing (default 0% -> alpha=1.0, ZERO phase lag!)
        float rollOut = clampedRoll;
        if (cfg.smoothing > 0) {
            float alpha = 1.0f - (cfg.smoothing / 90.0f) * 0.65f;
            float ds = (float) Math.sin(clampedRoll);
            float dc = (float) Math.cos(clampedRoll);
            if (!mSmoothInit) {
                mSmoothSin = ds;
                mSmoothCos = dc;
                mSmoothInit = true;
            } else {
                mSmoothSin += alpha * (ds - mSmoothSin);
                mSmoothCos += alpha * (dc - mSmoothCos);
                float n = (float) Math.hypot(mSmoothSin, mSmoothCos);
                if (n > 1e-4f) {
                    mSmoothSin /= n;
                    mSmoothCos /= n;
                }
            }
            rollOut = (float) Math.atan2(mSmoothSin, mSmoothCos);
        } else {
            mSmoothInit = false;
        }
        mCurrentDeltaRad = rollOut;

        // Compute normalized focal lengths in portrait width/height units
        // When logical zoomRatio < 1.0 (e.g. 0.89 on 0.6x UW), sensor already runs at native 1.0x UW FOV
        float effZoom = mLastZoomRatio >= 1.0f ? mLastZoomRatio : 1.0f;
        float sensorLongMm = mLastSensorWidthMm;
        // Portrait width corresponds to the 16:9 SHORT edge (sensorLongMm * 9/16)
        float sensorShortMm = sensorLongMm * (9f / 16f);
        float fPortraitH = (mLastFocalMm * effZoom) / sensorLongMm;
        float fPortraitW = (mLastFocalMm * effZoom) / sensorShortMm;
        // Sanity clamp to avoid extreme warp on malformed metadata
        fPortraitW = Math.max(0.45f, Math.min(8.0f, fPortraitW));
        fPortraitH = Math.max(0.25f, Math.min(4.5f, fPortraitH));

        // Crop zoom: Dynamic Zoom (Gyroflow-style) or fixed Center-Lock headroom (ZERO breathing!)
        float aspectP = (float) portraitH / (float) Math.max(1, portraitW); // ~1.7778
        float baseModeZoom;
        switch (cfg.lockMode) {
            case HorizonConfig.MODE_45:
                baseModeZoom = (float) (aspectP * Math.sin(Math.toRadians(45.0)) + Math.cos(Math.toRadians(45.0)));
                break;
            case HorizonConfig.MODE_30:
                baseModeZoom = (float) (aspectP * Math.sin(Math.toRadians(30.0)) + Math.cos(Math.toRadians(30.0)));
                break;
            default:
                baseModeZoom = (float) Math.hypot(aspectP, 1.0);
                break;
        }
        float headroomMul = (cfg.centerLock && cfg.marginPct > 0) ? (1.0f + cfg.marginPct / 100.0f) : 1.0f;
        float maxModeZoom = baseModeZoom * headroomMul;
        float zoom;
        if (cfg.dynamicZoom) {
            // Exact minimum inscribed crop zoom for current roll angle (add small 3% RS safety margin when spinning)
            float absC = Math.abs((float) Math.cos(rollOut));
            float absS = Math.abs((float) Math.sin(rollOut));
            float needed = (absC + aspectP * absS) * headroomMul;
            if (rsNs > 0L && mSmoothGyroSpeed > 0.5f) {
                float rsPad = Math.min(0.18f, mSmoothGyroSpeed * (rsNs * 1e-9f) * 1.2f);
                needed += rsPad;
            }
            needed = Math.max(1.0f, Math.min(maxModeZoom, needed));

            long nowNs = System.nanoTime();
            float dtZ = 0.033f;
            if (mLastDynZoomNs > 0L && nowNs > mLastDynZoomNs) {
                dtZ = Math.max(0.004f, Math.min(0.1f, (nowNs - mLastDynZoomNs) * 1e-9f));
            }
            mLastDynZoomNs = nowNs;

            if (needed >= mDynZoom) {
                // Instant attack -> never expose black borders
                mDynZoom = needed;
            } else {
                // Smooth Gyroflow release back to full 1.0x lens FOV
                float rel = 1f - (float) Math.exp(-dtZ / 0.55f);
                mDynZoom += rel * (needed - mDynZoom);
            }
            zoom = mDynZoom;
        } else {
            mDynZoom = maxModeZoom;
            zoom = maxModeZoom;
        }
        float invZoom = 1f / Math.max(1f, zoom);
        mLastCropZoom = zoom;

        // Estimate guaranteed worst-case safe cone angle for the soft boundary leash
        float spareFrac = Math.max(0f, 0.5f * (1f - (baseModeZoom / Math.max(baseModeZoom, zoom))));
        mLastMaxConeRad = (float) Math.atan(spareFrac / Math.max(0.3f, fPortraitW));

        // Compute HUD yaw/pitch error (and blend factor s in [0, 1] for 3-Axis Center Lock)
        float panScale = (cfg.centerLock && !clamped) ? 1.0f : 0.0f;
        if (panScale > 0f && hMag > 0.15f) {
            // Compute world-horizon-locked virtual camera forward direction
            float rMag = (float) Math.hypot(tgtFy, tgtFx);
            if (rMag <= 0.15f) {
                panScale = 0f;
            }
        } else {
            panScale = 0f;
        }

        // Build target rotation R_tgt:
        // Blend target optical axis between curFwd (s=0, pure horizon roll lock) and tgtFwd (s=1, full 3D gimbal lock).
        // During fast 360° spins (w > 75°/s -> 180°/s), fade 3-axis center lock smoothly down to pure roll lock
        // so the frame never slams/jerks against the 4-corner boundary (e.g. sc=0.05 <-> 0.97)!
        long nowScaleNs = System.nanoTime();
        float dtScale = 0.016f;
        if (mLastOutScaleNs > 0L && nowScaleNs > mLastOutScaleNs) {
            dtScale = Math.max(0.004f, Math.min(0.1f, (nowScaleNs - mLastOutScaleNs) * 1e-9f));
        }
        mLastOutScaleNs = nowScaleNs;

        float targetFade = 1.0f;
        if (mSmoothGyroSpeed > 1.3f) { // >75°/s
            float u = Math.min(1.0f, (mSmoothGyroSpeed - 1.3f) / 1.85f); // 0 at 75°/s -> 1 at 180°/s
            targetFade = 1.0f - (u * u * (3.0f - 2.0f * u));
        }
        float fadeTau = targetFade < mSpinLockFade ? 0.08f : 0.45f;
        mSpinLockFade += (1f - (float) Math.exp(-dtScale / fadeTau)) * (targetFade - mSpinLockFade);

        float rawSafeScale = 0f;
        if (panScale > 0f && mSpinLockFade > 0.02f) {
            // Binary search largest s in [0, mSpinLockFade] keeping ALL 4 corners inside [0.004, 0.996]
            float lo = 0f, hi = mSpinLockFade;
            if (checkSafeCorners(mQTop, mQBot, curFx, curFy, curFz, tgtFx, tgtFy, tgtFz,
                hi, baseRoll, extraFlipRad, fPortraitW, fPortraitH, invZoom, 0f, 0f, outHTop, outHBot)) {
                rawSafeScale = hi;
            } else {
                for (int it = 0; it < 7; it++) {
                    float mid = 0.5f * (lo + hi);
                    if (checkSafeCorners(mQTop, mQBot, curFx, curFy, curFz, tgtFx, tgtFy, tgtFz,
                        mid, baseRoll, extraFlipRad, fPortraitW, fPortraitH, invZoom, 0f, 0f, outHTop, outHBot)) {
                        lo = mid;
                        rawSafeScale = mid;
                    } else {
                        hi = mid;
                    }
                }
            }
        }

        // Smooth outScale release so corner transitions never jerk in a single frame!
        float outScale;
        if (panScale <= 0f) {
            outScale = 0f;
            mSmoothOutScale = 0f;
        } else if (rawSafeScale < mSmoothOutScale) {
            mSmoothOutScale = rawSafeScale;
            outScale = rawSafeScale;
        } else {
            float rel = 1f - (float) Math.exp(-dtScale / OUT_SCALE_REL_TAU);
            mSmoothOutScale += rel * (rawSafeScale - mSmoothOutScale);
            outScale = mSmoothOutScale;
        }

        // Layer Stable-Action inspired linear translation compensation inside remaining spare margin
        float txUv = 0f, tyUv = 0f;
        if (cfg.centerLock && cfg.transLock && !clamped && spareFrac > 0.005f) {
            // Hard cap translation offset to <= 3% of frame so extreme whips never shove the subject off-center!
            float maxShiftUv = Math.min(0.032f, spareFrac * 0.45f * zoom);
            float candTx = Math.max(-maxShiftUv, Math.min(maxShiftUv, -transOffX * maxShiftUv));
            float candTy = Math.max(-maxShiftUv, Math.min(maxShiftUv, -transOffY * maxShiftUv));
            if (Math.abs(candTx) > 1e-4f || Math.abs(candTy) > 1e-4f) {
                float tScale = 0f;
                if (outScale > 0f) {
                    if (checkSafeCorners(mQTop, mQBot, curFx, curFy, curFz, tgtFx, tgtFy, tgtFz,
                        outScale, baseRoll, extraFlipRad, fPortraitW, fPortraitH, invZoom, candTx, candTy, outHTop, outHBot)) {
                        tScale = 1.0f;
                    } else {
                        float lo = 0f, hi = 1f;
                        for (int it = 0; it < 5; it++) {
                            float mid = 0.5f * (lo + hi);
                            if (checkSafeCorners(mQTop, mQBot, curFx, curFy, curFz, tgtFx, tgtFy, tgtFz,
                                outScale, baseRoll, extraFlipRad, fPortraitW, fPortraitH, invZoom,
                                candTx * mid, candTy * mid, outHTop, outHBot)) {
                                lo = mid;
                                tScale = mid;
                            } else {
                                hi = mid;
                            }
                        }
                    }
                }
                txUv = candTx * tScale;
                tyUv = candTy * tScale;
            }
        }
        mLastOutScale = outScale;
        mLastTransX = txUv;
        mLastTransY = tyUv;

        if (outScale == 0f) {
            // Pure roll lock + rolling-shutter un-skew (guaranteed safe by zoom)
            float rollErr = (rollOut - clampedRoll) + (clamped ? (clampedRoll - deltaRoll) : 0f);
            float baseEff = baseRoll + extraFlipRad - rollErr;
            if (rsNs > 0L) {
                buildRollOnlyHomography(mQTop, baseEff, fPortraitW, fPortraitH, invZoom, outHTop);
                buildRollOnlyHomography(mQBot, baseEff, fPortraitW, fPortraitH, invZoom, outHBot);
            } else {
                buildRollOnlyHomography(mQMid, baseEff, fPortraitW, fPortraitH, invZoom, outHTop);
                System.arraycopy(outHTop, 0, outHBot, 0, 9);
            }
        } else {
            buildFullHomography(mQTop, curFx, curFy, curFz, tgtFx, tgtFy, tgtFz,
                outScale, baseRoll, extraFlipRad, fPortraitW, fPortraitH, invZoom, txUv, tyUv, outHTop);
            buildFullHomography(mQBot, curFx, curFy, curFz, tgtFx, tgtFy, tgtFz,
                outScale, baseRoll, extraFlipRad, fPortraitW, fPortraitH, invZoom, txUv, tyUv, outHBot);
        }

        return zoom;
    }

    private boolean checkSafeCorners(float[] qTop, float[] qBot,
                                     float curFx, float curFy, float curFz,
                                     float tgtFx, float tgtFy, float tgtFz,
                                     float s, float baseRoll, float extraFlipRad,
                                     float fW, float fH, float invZoom,
                                     float txUv, float tyUv,
                                     float[] hTop, float[] hBot) {
        buildFullHomography(qTop, curFx, curFy, curFz, tgtFx, tgtFy, tgtFz,
            s, baseRoll, extraFlipRad, fW, fH, invZoom, txUv, tyUv, hTop);
        buildFullHomography(qBot, curFx, curFy, curFz, tgtFx, tgtFy, tgtFz,
            s, baseRoll, extraFlipRad, fW, fH, invZoom, txUv, tyUv, hBot);
        return cornersInside(hTop) && cornersInside(hBot);
    }

    private static boolean cornersInside(float[] h) {
        // Test the 4 corners of output portrait UV [-0.5, 0.5] x [-0.5, 0.5]
        final float margin = 0.496f;
        for (int i = 0; i < 4; i++) {
            float u = (i & 1) == 0 ? -0.5f : 0.5f;
            float v = (i & 2) == 0 ? -0.5f : 0.5f;
            float x = h[0] * u + h[1] * v + h[2];
            float y = h[3] * u + h[4] * v + h[5];
            float z = h[6] * u + h[7] * v + h[8];
            if (z <= 0.1f) return false;
            float sx = x / z;
            float sy = y / z;
            if (Math.abs(sx) > margin || Math.abs(sy) > margin) return false;
        }
        return true;
    }

    private void buildRollOnlyHomography(float[] qFrame, float baseEff,
                                         float fW, float fH, float invZoom,
                                         float[] outH) {
        quatToMat(qFrame, mRFrame);
        float gx = mRFrame[6];
        float gy = mRFrame[7];
        float hMag = (float) Math.hypot(gx, gy);
        float rawRoll = hMag > 0.15f ? (float) Math.atan2(gx, gy) : mLastRawRoll;
        float angle = -(rawRoll - baseEff);
        float c = (float) Math.cos(angle);
        float s = (float) Math.sin(angle);
        // Scale to isotropic units (aspect = fH/fW = W/H), rotate, scale back, multiply by invZoom
        float a = fW / fH; // portraitH / portraitW
        outH[0] = c * invZoom;
        outH[1] = -s * a * invZoom;
        outH[2] = 0f;
        outH[3] = (s / a) * invZoom;
        outH[4] = c * invZoom;
        outH[5] = 0f;
        outH[6] = 0f;
        outH[7] = 0f;
        outH[8] = 1f;
    }

    private void buildFullHomography(float[] qFrame,
                                     float curFx, float curFy, float curFz,
                                     float tgtFx, float tgtFy, float tgtFz,
                                     float s, float baseRoll, float extraFlipRad,
                                     float fW, float fH, float invZoom,
                                     float txUv, float tyUv,
                                     float[] outH) {
        // Interpolate forward vector between curF and tgtF
        float fx = curFx + s * (tgtFx - curFx);
        float fy = curFy + s * (tgtFy - curFy);
        float fz = curFz + s * (tgtFz - curFz);
        float fn = (float) Math.sqrt(fx * fx + fy * fy + fz * fz);
        if (fn > 1e-4f) { fx /= fn; fy /= fn; fz /= fn; }

        // Horizon-locked right vector = normalize(cross(fwd, worldUp=(0,0,1)))
        float rx = fy;
        float ry = -fx;
        float rn = (float) Math.hypot(rx, ry);
        if (rn < 0.12f) {
            buildRollOnlyHomography(qFrame, baseRoll + extraFlipRad, fW, fH, invZoom, outH);
            return;
        }
        rx /= rn;
        ry /= rn;
        // up = cross(right, fwd)
        float ux = ry * fz;
        float uy = -rx * fz;
        float uz = rx * fy - ry * fx;

        // Apply baseRoll + extraFlipRad around optical axis (-fwd) so landscape/portrait/flip stay exact
        float b = -(baseRoll + extraFlipRad);
        float cb = (float) Math.cos(b);
        float sb = (float) Math.sin(b);
        float rx2 = rx * cb + ux * sb;
        float ry2 = ry * cb + uy * sb;
        float rz2 = uz * sb;
        float ux2 = -rx * sb + ux * cb;
        float uy2 = -ry * sb + uy * cb;
        float uz2 = uz * cb;

        // R_tgt columns: [right2, up2, -fwd]
        mRTgt[0] = rx2;  mRTgt[1] = ux2;  mRTgt[2] = -fx;
        mRTgt[3] = ry2;  mRTgt[4] = uy2;  mRTgt[5] = -fy;
        mRTgt[6] = rz2;  mRTgt[7] = uz2;  mRTgt[8] = -fz;

        quatToMat(qFrame, mRFrame);
        // R_corr = R_frame^T * R_tgt
        mulAtB(mRFrame, mRTgt, mRCorr);

        // H = diag(fW, fH, -1) * R_corr * diag(invZoom/fW, invZoom/fH, -1)
        // Row 2 negated so depth = -ray_cur.z > 0 for rays in front of camera!
        float iw = invZoom / fW;
        float ih = invZoom / fH;
        float h00 = fW * mRCorr[0] * iw;
        float h01 = fW * mRCorr[1] * ih;
        float h02 = -fW * mRCorr[2];
        float h10 = fH * mRCorr[3] * iw;
        float h11 = fH * mRCorr[4] * ih;
        float h12 = -fH * mRCorr[5];
        float h20 = -mRCorr[6] * iw;
        float h21 = -mRCorr[7] * ih;
        float h22 = mRCorr[8];

        // Post-multiply by target-portrait translation T(txUv, tyUv) so translation stays horizon-locked
        outH[0] = h00;
        outH[1] = h01;
        outH[2] = h00 * txUv + h01 * tyUv + h02;
        outH[3] = h10;
        outH[4] = h11;
        outH[5] = h10 * txUv + h11 * tyUv + h12;
        outH[6] = h20;
        outH[7] = h21;
        outH[8] = h20 * txUv + h21 * tyUv + h22;
    }

    private void queryQuaternionLocked(long targetTsNs, float[] outQ) {
        if (mCount == 0) {
            outQ[0] = mQx; outQ[1] = mQy; outQ[2] = mQz; outQ[3] = mQw;
            return;
        }
        int latestIdx = (mHead - 1 + BUF_SIZE) % BUF_SIZE;
        long latestTs = mTsBuf[latestIdx];
        if (targetTsNs <= 0L || Math.abs(targetTsNs - latestTs) > MAX_TS_DIFF_NS) {
            outQ[0] = mQxBuf[latestIdx]; outQ[1] = mQyBuf[latestIdx];
            outQ[2] = mQzBuf[latestIdx]; outQ[3] = mQwBuf[latestIdx];
            return;
        }
        if (targetTsNs >= latestTs) {
            long extrapNs = Math.min(targetTsNs - latestTs, MAX_EXTRAP_NS);
            float dt = extrapNs * 1e-9f;
            outQ[0] = mQxBuf[latestIdx]; outQ[1] = mQyBuf[latestIdx];
            outQ[2] = mQzBuf[latestIdx]; outQ[3] = mQwBuf[latestIdx];
            if (dt > 0.0001f) {
                integrateQuat(outQ, mWxBuf[latestIdx], mWyBuf[latestIdx], mWzBuf[latestIdx], dt);
            }
            return;
        }
        int oldestIdx = (mHead - mCount + BUF_SIZE) % BUF_SIZE;
        if (targetTsNs <= mTsBuf[oldestIdx]) {
            mQueryMissCount++;
            outQ[0] = mQxBuf[oldestIdx]; outQ[1] = mQyBuf[oldestIdx];
            outQ[2] = mQzBuf[oldestIdx]; outQ[3] = mQwBuf[oldestIdx];
            return;
        }
        int idx = latestIdx;
        for (int i = 0; i < mCount - 1; i++) {
            int prevIdx = (idx - 1 + BUF_SIZE) % BUF_SIZE;
            long t0 = mTsBuf[prevIdx];
            long t1 = mTsBuf[idx];
            if (targetTsNs >= t0 && targetTsNs <= t1) {
                float span = (float) (t1 - t0);
                float f = span > 0f ? (float) (targetTsNs - t0) / span : 0f;
                slerp(
                    mQxBuf[prevIdx], mQyBuf[prevIdx], mQzBuf[prevIdx], mQwBuf[prevIdx],
                    mQxBuf[idx], mQyBuf[idx], mQzBuf[idx], mQwBuf[idx],
                    f, outQ
                );
                return;
            }
            idx = prevIdx;
        }
        mQueryMissCount++;
        outQ[0] = mQxBuf[latestIdx]; outQ[1] = mQyBuf[latestIdx];
        outQ[2] = mQzBuf[latestIdx]; outQ[3] = mQwBuf[latestIdx];
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event == null || event.values == null) return;
        int type = event.sensor.getType();
        if (type == Sensor.TYPE_ACCELEROMETER) {
            if (event.values.length < 3) return;
            synchronized (mLock) {
                mAccX = event.values[0];
                mAccY = event.values[1];
                mAccZ = event.values[2];
                mAccMag = (float) Math.sqrt(mAccX * mAccX + mAccY * mAccY + mAccZ * mAccZ);
                mHasAccel = true;
            }
            return;
        }

        if (type == Sensor.TYPE_GYROSCOPE) {
            if (event.values.length < 3) return;
            handleGyroSample(event.timestamp, event.values[0], event.values[1], event.values[2]);
            return;
        }

        // Fallback: TYPE_GAME_ROTATION_VECTOR / TYPE_ROTATION_VECTOR
        if (event.values.length < 3) return;
        float qx = event.values[0], qy = event.values[1], qz = event.values[2];
        float qw;
        if (event.values.length >= 4) {
            qw = event.values[3];
        } else {
            float t = 1f - qx * qx - qy * qy - qz * qz;
            qw = t > 0f ? (float) Math.sqrt(t) : 0f;
        }
        synchronized (mLock) {
            float dt = 0.005f;
            if (mLastGyroTsNs > 0L && event.timestamp > mLastGyroTsNs) {
                dt = Math.max(0.0005f, Math.min(0.05f, (event.timestamp - mLastGyroTsNs) * 1e-9f));
            }
            mLastGyroTsNs = event.timestamp;
            mQx = qx; mQy = qy; mQz = qz; mQw = qw;
            pushSampleAndUpdateGimbalLocked(event.timestamp, 0f, 0f, 0f, dt);
        }
    }

    private void handleGyroSample(long tsNs, float rawWx, float rawWy, float rawWz) {
        synchronized (mLock) {
            // Measure live gyro rate once per second
            if (mGyroRateWindowStartNs == 0L) {
                mGyroRateWindowStartNs = tsNs;
                mGyroSampleCount = 0L;
            } else {
                mGyroSampleCount++;
                long elapsed = tsNs - mGyroRateWindowStartNs;
                if (elapsed >= 1_000_000_000L) {
                    mMeasuredGyroHz = (int) Math.round(mGyroSampleCount * 1e9 / elapsed);
                    mGyroRateWindowStartNs = tsNs;
                    mGyroSampleCount = 0L;
                }
            }

            if (!mQuatInit) {
                if (!mHasAccel) return;
                initQuatFromAccelLocked(mAccX, mAccY, mAccZ);
                mLastGyroTsNs = tsNs;
                mQuatInit = true;
                return;
            }

            float dt = 0.0025f;
            if (mLastGyroTsNs > 0L && tsNs > mLastGyroTsNs) {
                dt = (tsNs - mLastGyroTsNs) * 1e-9f;
                if (dt < 0.0002f) dt = 0.0002f;
                else if (dt > 0.05f) dt = 0.05f;
            }
            mLastGyroTsNs = tsNs;

            float wx = rawWx - mBiasX;
            float wy = rawWy - mBiasY;
            float wz = rawWz - mBiasZ;
            float wMag = (float) Math.sqrt(wx * wx + wy * wy + wz * wz);
            mSmoothGyroSpeed += 0.25f * (wMag - mSmoothGyroSpeed);

            // Online gyro bias calibration when phone is truly still
            if (wMag < 0.06f && mAccMag > 9.3f && mAccMag < 10.3f) {
                mBiasX += 0.002f * (rawWx - mBiasX);
                mBiasY += 0.002f * (rawWy - mBiasY);
                mBiasZ += 0.002f * (rawWz - mBiasZ);
            }

            // High-G gated complementary accelerometer pitch/roll correction
            float corrWx = wx, corrWy = wy, corrWz = wz;
            if (mHasAccel && mAccMag > ACC_GATE_MIN && mAccMag < ACC_GATE_MAX && wMag < ACC_GYRO_GATE_RAD) {
                float ax = mAccX / mAccMag;
                float ay = mAccY / mAccMag;
                float az = mAccZ / mAccMag;
                // Predicted gravity (world +Z) in device frame = R(q)^T * (0,0,1)
                float gx = 2f * (mQx * mQz - mQw * mQy);
                float gy = 2f * (mQy * mQz + mQw * mQx);
                float gz = 1f - 2f * (mQx * mQx + mQy * mQy);
                // Error = cross(a_norm, g_pred)
                float ex = ay * gz - az * gy;
                float ey = az * gx - ax * gz;
                float ez = ax * gy - ay * gx;
                corrWx += KP_ACCEL * ex;
                corrWy += KP_ACCEL * ey;
                corrWz += KP_ACCEL * ez;
            }

            // Exact axis-angle quaternion integration: q <- q * exp(0.5 * w * dt)
            mQMid[0] = mQx; mQMid[1] = mQy; mQMid[2] = mQz; mQMid[3] = mQw;
            integrateQuat(mQMid, corrWx, corrWy, corrWz, dt);
            mQx = mQMid[0]; mQy = mQMid[1]; mQz = mQMid[2]; mQw = mQMid[3];

            pushSampleAndUpdateGimbalLocked(tsNs, wx, wy, wz, dt);
        }
    }

    private void initQuatFromAccelLocked(float ax, float ay, float az) {
        float mag = (float) Math.sqrt(ax * ax + ay * ay + az * az);
        if (mag < 1e-3f) {
            mQx = 0f; mQy = 0f; mQz = 0f; mQw = 1f;
            return;
        }
        ax /= mag; ay /= mag; az /= mag;
        // Shortest-arc quaternion mapping a_dev -> worldUp(0, 0, 1)
        float dot = az;
        if (dot < -0.999f) {
            mQx = 1f; mQy = 0f; mQz = 0f; mQw = 0f;
            return;
        }
        float cx = ay;
        float cy = -ax;
        float cz = 0f;
        float qw = 1f + dot;
        float norm = (float) Math.sqrt(cx * cx + cy * cy + cz * cz + qw * qw);
        mQx = cx / norm;
        mQy = cy / norm;
        mQz = cz / norm;
        mQw = qw / norm;
    }

    private void pushSampleAndUpdateGimbalLocked(long tsNs, float wx, float wy, float wz, float dt) {
        mTsBuf[mHead] = tsNs;
        mQxBuf[mHead] = mQx;
        mQyBuf[mHead] = mQy;
        mQzBuf[mHead] = mQz;
        mQwBuf[mHead] = mQw;
        mWxBuf[mHead] = wx;
        mWyBuf[mHead] = wy;
        mWzBuf[mHead] = wz;
        mHead = (mHead + 1) % BUF_SIZE;
        if (mCount < BUF_SIZE) mCount++;

        // Gravity & optical forward vector from current quaternion
        float gx = 2f * (mQx * mQz - mQw * mQy);
        float gy = 2f * (mQy * mQz + mQw * mQx);
        float hMag = (float) Math.hypot(gx, gy);

        float prevRoll = mLastRawRoll;
        float roll = prevRoll;
        if (hMag > 0.15f) {
            roll = (float) Math.atan2(gx, gy);
            mLastRawRoll = roll;
        }
        float instRate = Math.abs(wrapPi(roll - prevRoll)) / dt;
        mSmoothRollRate += 0.20f * (instRate - mSmoothRollRate);

        float fx = -(2f * (mQx * mQz + mQw * mQy));
        float fy = -(2f * (mQy * mQz - mQw * mQx));
        float fz = -(1f - 2f * (mQx * mQx + mQy * mQy));
        float fNorm = (float) Math.sqrt(fx * fx + fy * fy + fz * fz);
        if (fNorm > 1e-4f) { fx /= fNorm; fy /= fNorm; fz /= fNorm; }
        mLastFx = fx; mLastFy = fy; mLastFz = fz;

        if (!mTgtInit) {
            mTgtFx = fx; mTgtFy = fy; mTgtFz = fz;
            mTgtInit = true;
            mLastMotionNs = tsNs;
        } else {
            boolean activeSpin = mSmoothRollRate > SPIN_ROLL_THRESH || mSmoothGyroSpeed > SPIN_GYRO_THRESH;
            if (activeSpin) {
                mLastMotionNs = tsNs;
            }
            boolean inHold = (mLastMotionNs > 0L) && ((tsNs - mLastMotionNs) < SPIN_HOLD_NS);

            // Compute angle between current optical axis and locked target
            float dotT = Math.max(-1f, Math.min(1f, fx * mTgtFx + fy * mTgtFy + fz * mTgtFz));
            float angErr = (float) Math.acos(dotT);
            float leashStartRad = mLastMaxConeRad + (float) Math.toRadians(5.0);

            if (angErr > leashStartRad) {
                // Smooth boundary leash (no violent 3x yank when crossing edge during hard spins!)
                float excess = angErr - leashStartRad;
                float frac = Math.min(1f, (excess / Math.max(angErr, 1e-4f)) * (dt / (TAU_LEASH_SEC + dt)));
                mTgtFx += frac * (fx - mTgtFx);
                mTgtFy += frac * (fy - mTgtFy);
                mTgtFz += frac * (fz - mTgtFz);
                float tNorm = (float) Math.sqrt(mTgtFx * mTgtFx + mTgtFy * mTgtFy + mTgtFz * mTgtFz);
                if (tNorm > 1e-4f) { mTgtFx /= tNorm; mTgtFy /= tNorm; mTgtFz /= tNorm; }
            } else if (!inHold && mSmoothRollRate < STEADY_ROLL_MAX) {
                // Only gently relax when genuinely holding steady/upright after hold window expires
                float alpha = dt / (TAU_STEADY_SEC + dt);
                mTgtFx += alpha * (fx - mTgtFx);
                mTgtFy += alpha * (fy - mTgtFy);
                mTgtFz += alpha * (fz - mTgtFz);
                float tNorm = (float) Math.sqrt(mTgtFx * mTgtFx + mTgtFy * mTgtFy + mTgtFz * mTgtFz);
                if (tNorm > 1e-4f) { mTgtFx /= tNorm; mTgtFy /= tNorm; mTgtFz /= tNorm; }
            }
        }

        // Stable-Action inspired linear acceleration -> damped velocity -> damped offset
        // Removes gravity + wrist-pivot centrifugal acceleration, rotated into horizon-locked portrait frame!
        if (mHasAccel) {
            float gPredX = 2f * (mQx * mQz - mQw * mQy);
            float gPredY = 2f * (mQy * mQz + mQw * mQx);
            float gPredZ = 1f - 2f * (mQx * mQx + mQy * mQy);
            // Proper linear accel in device frame
            float alx = mAccX - GRAVITY_NORM * gPredX;
            float aly = mAccY - GRAVITY_NORM * gPredY;
            float alz = mAccZ - GRAVITY_NORM * gPredZ;

            // Subtract centripetal acceleration ω × (ω × r_arm) for r_arm = (0, WRIST_LEVER_Y_M, 0)
            // ω × r = (-wz * ry, 0, wx * ry)
            float crx = -wz * WRIST_LEVER_Y_M;
            float crz = wx * WRIST_LEVER_Y_M;
            // ω × (ω × r)
            float acx = wy * crz;
            float acy = wz * crx - wx * crz;
            float acz = -wy * crx;
            alx -= acx;
            aly -= acy;
            alz -= acz;

            // Rotate linear accel from device frame into world frame using mQ (zero-alloc)
            mQImuTmp[0] = mQx; mQImuTmp[1] = mQy; mQImuTmp[2] = mQz; mQImuTmp[3] = mQw;
            quatToMat(mQImuTmp, mRImuTmp);
            float awx = mRImuTmp[0] * alx + mRImuTmp[1] * aly + mRImuTmp[2] * alz;
            float awy = mRImuTmp[3] * alx + mRImuTmp[4] * aly + mRImuTmp[5] * alz;
            float awz = mRImuTmp[6] * alx + mRImuTmp[7] * aly + mRImuTmp[8] * alz;

            // Project onto horizon-locked portrait frame (right, up)
            float rNorm = (float) Math.hypot(mTgtFy, mTgtFx);
            if (rNorm > 0.15f) {
                float rxh = mTgtFy / rNorm;
                float ryh = -mTgtFx / rNorm;
                float uxh = ryh * mTgtFz;
                float uyh = -rxh * mTgtFz;
                float uzh = rxh * mTgtFy - ryh * mTgtFx;
                float ahx = awx * rxh + awy * ryh;
                float ahy = awx * uxh + awy * uyh + awz * uzh;

                if (Math.abs(ahx) < TRANS_DEADZONE_MPS2) ahx = 0f;
                if (Math.abs(ahy) < TRANS_DEADZONE_MPS2) ahy = 0f;
                // Clamp extreme impact spikes so a single knock doesn't peg offset
                ahx = Math.max(-18f, Math.min(18f, ahx));
                ahy = Math.max(-18f, Math.min(18f, ahy));

                float vDecay = (float) Math.exp(-dt / TRANS_TAU_VEL_SEC);
                float pDecay = (float) Math.exp(-dt / TRANS_TAU_POS_SEC);
                if (mSmoothGyroSpeed > TRANS_SPIN_GATE_RAD) {
                    // During extreme whips (>180°/s), unmodeled wrist centrifugal g-forces dominate -> bleed off smoothly
                    mTransVelX *= vDecay;
                    mTransVelY *= vDecay;
                    mTransOffX *= pDecay;
                    mTransOffY *= pDecay;
                } else {
                    mTransVelX = (mTransVelX + ahx * dt) * vDecay;
                    mTransVelY = (mTransVelY + ahy * dt) * vDecay;
                    mTransOffX = (mTransOffX + mTransVelX * TRANS_SENS * dt) * pDecay;
                    mTransOffY = (mTransOffY + mTransVelY * TRANS_SENS * dt) * pDecay;
                }
                if (mTransOffX > 1f) mTransOffX = 1f;
                else if (mTransOffX < -1f) mTransOffX = -1f;
                if (mTransOffY > 1f) mTransOffY = 1f;
                else if (mTransOffY < -1f) mTransOffY = -1f;
            }
        }

        // Update HUD aim dot errors
        float rMag = (float) Math.hypot(mTgtFy, mTgtFx);
        if (rMag > 0.15f) {
            float rx = mTgtFy / rMag;
            float ry = -mTgtFx / rMag;
            float ux = ry * mTgtFz;
            float uy = -rx * mTgtFz;
            float uz = rx * mTgtFy - ry * mTgtFx;
            float fwdDot = Math.max(0.2f, fx * mTgtFx + fy * mTgtFy + fz * mTgtFz);
            float rawYaw = (float) Math.atan2(fx * rx + fy * ry, fwdDot);
            float rawPitch = (float) Math.atan2(fx * ux + fy * uy + fz * uz, fwdDot);
            mErrYaw += 0.45f * (rawYaw - mErrYaw);
            mErrPitch += 0.45f * (rawPitch - mErrPitch);
        } else {
            mErrYaw *= 0.85f;
            mErrPitch *= 0.85f;
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    private static void integrateQuat(float[] q, float wx, float wy, float wz, float dt) {
        float wMag = (float) Math.sqrt(wx * wx + wy * wy + wz * wz);
        float halfAngle = 0.5f * wMag * dt;
        float dqx, dqy, dqz, dqw;
        if (wMag > 1e-5f) {
            float s = (float) Math.sin(halfAngle) / wMag;
            dqx = wx * s;
            dqy = wy * s;
            dqz = wz * s;
            dqw = (float) Math.cos(halfAngle);
        } else {
            dqx = 0.5f * wx * dt;
            dqy = 0.5f * wy * dt;
            dqz = 0.5f * wz * dt;
            dqw = 1f;
        }
        float x = q[3] * dqx + q[0] * dqw + q[1] * dqz - q[2] * dqy;
        float y = q[3] * dqy - q[0] * dqz + q[1] * dqw + q[2] * dqx;
        float z = q[3] * dqz + q[0] * dqy - q[1] * dqx + q[2] * dqw;
        float w = q[3] * dqw - q[0] * dqx - q[1] * dqy - q[2] * dqz;
        float norm = (float) Math.sqrt(x * x + y * y + z * z + w * w);
        if (norm > 1e-6f) {
            q[0] = x / norm;
            q[1] = y / norm;
            q[2] = z / norm;
            q[3] = w / norm;
        }
    }

    private static void slerp(float ax, float ay, float az, float aw,
                              float bx, float by, float bz, float bw,
                              float t, float[] out) {
        float dot = ax * bx + ay * by + az * bz + aw * bw;
        if (dot < 0f) {
            dot = -dot;
            bx = -bx; by = -by; bz = -bz; bw = -bw;
        }
        float k0, k1;
        if (dot > 0.9995f) {
            k0 = 1f - t;
            k1 = t;
        } else {
            double theta = Math.acos(Math.min(1.0, dot));
            double sinTheta = Math.sin(theta);
            k0 = (float) (Math.sin((1.0 - t) * theta) / sinTheta);
            k1 = (float) (Math.sin(t * theta) / sinTheta);
        }
        float x = k0 * ax + k1 * bx;
        float y = k0 * ay + k1 * by;
        float z = k0 * az + k1 * bz;
        float w = k0 * aw + k1 * bw;
        float norm = (float) Math.sqrt(x * x + y * y + z * z + w * w);
        if (norm > 1e-6f) {
            out[0] = x / norm; out[1] = y / norm; out[2] = z / norm; out[3] = w / norm;
        } else {
            out[0] = ax; out[1] = ay; out[2] = az; out[3] = aw;
        }
    }

    private static void quatToMat(float[] q, float[] m) {
        float x = q[0], y = q[1], z = q[2], w = q[3];
        float xx = x * x, yy = y * y, zz = z * z;
        float xy = x * y, xz = x * z, yz = y * z;
        float wx = w * x, wy = w * y, wz = w * z;
        m[0] = 1f - 2f * (yy + zz);
        m[1] = 2f * (xy - wz);
        m[2] = 2f * (xz + wy);
        m[3] = 2f * (xy + wz);
        m[4] = 1f - 2f * (xx + zz);
        m[5] = 2f * (yz - wx);
        m[6] = 2f * (xz - wy);
        m[7] = 2f * (yz + wx);
        m[8] = 1f - 2f * (xx + yy);
    }

    private static void mulAtB(float[] a, float[] b, float[] out) {
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 3; c++) {
                out[r * 3 + c] =
                    a[0 * 3 + r] * b[0 * 3 + c] +
                    a[1 * 3 + r] * b[1 * 3 + c] +
                    a[2 * 3 + r] * b[2 * 3 + c];
            }
        }
    }

    private static float wrapPi(float rad) {
        float r = rad;
        while (r > PI) r -= 2f * PI;
        while (r < -PI) r += 2f * PI;
        return r;
    }
}
