package dev.apps.klimtx.grip;

import android.util.Log;

/**
 * Thin JNI bridge to Rust libgrip_core.so (layered DSP, hard-state gates, TinyML MLP, JSON).
 */
public final class GripNativeEngine {
    private static final String TAG = "GripNative";
    private static boolean sLoaded;

    static {
        try {
            System.loadLibrary("grip_core");
            sLoaded = true;
            Log.i(TAG, "Loaded libgrip_core.so");
        } catch (Throwable t) {
            sLoaded = false;
            Log.e(TAG, "Failed to load libgrip_core.so: " + t.getMessage());
        }
    }

    // Must match rust/grip_core/src/pipeline.rs constants
    public static final int FLAG_LANDSCAPE = 1 << 0;
    public static final int FLAG_CAR_MODE = 1 << 1;
    public static final int FLAG_DOCK = 1 << 2;
    public static final int FLAG_PERIPHERAL = 1 << 3;
    public static final int FLAG_EXT_DISPLAY = 1 << 4;
    public static final int FLAG_MULTI_WINDOW = 1 << 5;
    public static final int FLAG_A11Y_EXPLORE = 1 << 6;
    public static final int FLAG_ONE_HAND_LEFT = 1 << 7;
    public static final int FLAG_ONE_HAND_RIGHT = 1 << 8;
    public static final int FLAG_SPEAKER_ACTIVE = 1 << 9;
    public static final int FLAG_MEDIA_ACTIVE = 1 << 10;
    public static final int FLAG_CALL_AUDIO_MODE = 1 << 11;
    public static final int FLAG_SELF_VIBRATING = 1 << 12;

    public static final int GATE_NONE = 0;
    public static final int GATE_LANDSCAPE = 1;
    public static final int GATE_CAR_MODE = 2;
    public static final int GATE_DOCK = 3;
    public static final int GATE_PERIPHERAL = 4;
    public static final int GATE_EXT_DISPLAY = 5;
    public static final int GATE_MULTI_WINDOW = 6;
    public static final int GATE_A11Y_EXPLORE = 7;
    public static final int GATE_ONE_HAND_L = 8;
    public static final int GATE_ONE_HAND_R = 9;
    public static final int GATE_POCKET = 10;
    public static final int GATE_DESK_FLAT = 11;
    public static final int GATE_STAND = 12;

    public static final int NOISE_VIB = 1 << 0;
    public static final int NOISE_SPK = 1 << 1;
    public static final int NOISE_SHAKE = 1 << 2;

    // Must match rust/grip_core/src/model.rs enums
    public static final int SRC_TRAIN = 0;
    public static final int SRC_CONFIRM = 1;
    public static final int SRC_ONE_HAND = 2;

    public static final int COND_STILL = 0;
    public static final int COND_VIB = 1;
    public static final int COND_SPK = 2;
    public static final int COND_PICKUP = 3;
    public static final int COND_SWIPE = 4;
    public static final int COND_TAP = 5;
    public static final int COND_WALK = 6;
    public static final int COND_DRIVE = 7;
    public static final int COND_RING_VIB = 8;

    public static final int NUM_FEATURES = 12;

    public static boolean isAvailable() {
        return sLoaded;
    }

    public static String gateName(int gate) {
        switch (gate) {
            case GATE_LANDSCAPE: return "LANDSCAPE";
            case GATE_CAR_MODE: return "CAR_MODE";
            case GATE_DOCK: return "DOCK";
            case GATE_PERIPHERAL: return "PERIPHERAL";
            case GATE_EXT_DISPLAY: return "EXT_DISP";
            case GATE_MULTI_WINDOW: return "SPLIT_WIN";
            case GATE_A11Y_EXPLORE: return "TALKBACK";
            case GATE_ONE_HAND_L: return "ONE_HAND_L";
            case GATE_ONE_HAND_R: return "ONE_HAND_R";
            case GATE_POCKET: return "POCKET";
            case GATE_DESK_FLAT: return "DESK_FLAT";
            case GATE_STAND: return "STAND";
            default: return "NONE";
        }
    }

    public static String noiseText(int flags) {
        if (flags == 0) return "";
        StringBuilder sb = new StringBuilder();
        if ((flags & NOISE_VIB) != 0) sb.append("VIB");
        if ((flags & NOISE_SPK) != 0) {
            if (sb.length() > 0) sb.append('+');
            sb.append("SPK");
        }
        if ((flags & NOISE_SHAKE) != 0) {
            if (sb.length() > 0) sb.append('+');
            sb.append("SHAKE");
        }
        return sb.toString();
    }

    public static native void nativeReset();
    public static native void nativeSetConfig(int debounceMs, boolean invertTilt, int overrideMode);
    public static native void nativeStep(long tsMs, int flags, float[] inp19, float[] outF24, int[] outI8);
    public static native void nativeFeedSwipeArc(float[] xyFlat, long tsMs, float[] outScoreConf2);
    public static native int nativeAddSample(int poseId, int srcId, int condId, long tsMs, float[] feat12);
    public static native boolean nativeRetrain();
    public static native void nativeClearModel();
    public static native int nativeClearSource(int srcId);
    public static native void nativeGetStats(int[] outStats10, float[] outMetrics2);
    public static native String nativeExportJson();
    public static native int nativeImportJson(String json, boolean merge);
    public static native int nativePredictPose(float[] feat12, float[] outProbs7);
}
