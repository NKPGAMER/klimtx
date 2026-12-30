package dev.apps.klimtx.grip;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Facade over Rust libgrip_core.so dataset & MLP storage (JSON schema v3).
 * Primary store: internal filesDir/grip_dataset_v3.json.
 * Import/Export: Download/KlimtX/ and Android SAF URIs.
 */
public final class GripProfile {
    private static final String TAG = "GripProfile";
    private static final String INTERNAL_FILE = "grip_dataset_v3.json";
    public static final String EXPORT_SUBDIR = "KlimtX";

    public enum Pose {
        UNKNOWN("U", 255),
        LEFT("L", 0),
        RIGHT("R", 1),
        DESK_FLAT("FLAT", 2),
        UPRIGHT("UP", 3),
        LANDSCAPE("LAND", 4);

        public final String code;
        public final int nativeId;

        Pose(String code, int nativeId) {
            this.code = code;
            this.nativeId = nativeId;
        }

        public static Pose fromNativeId(int id) {
            switch (id) {
                case 0: return LEFT;
                case 1: return RIGHT;
                case 2: return DESK_FLAT;
                case 3: return UPRIGHT;
                case 4: return LANDSCAPE;
                default: return UNKNOWN;
            }
        }
    }

    public static final Pose[] TRAIN_ORDER = new Pose[]{
        Pose.LEFT, Pose.RIGHT, Pose.DESK_FLAT, Pose.UPRIGHT, Pose.LANDSCAPE
    };

    public static final class Stats {
        public final int[] classCounts = new int[5];
        public int trainSourceCount;
        public int confirmSourceCount;
        public int oneHandSourceCount;
        public int trainedPoseCount;
        public boolean mlpTrained;
        public float lastLoss;
        public float lastAcc;

        public int totalSamples() {
            int n = 0;
            for (int c : classCounts) n += c;
            return n;
        }

        public int countFor(Pose p) {
            return (p != null && p.nativeId >= 0 && p.nativeId < 5) ? classCounts[p.nativeId] : 0;
        }

        public boolean hasHandModel() {
            return mlpTrained && classCounts[0] >= 8 && classCounts[1] >= 8;
        }
    }

    public static final class Prediction {
        public final Pose pose;
        public final float confidence;
        public final float lrMargin;
        public final float[] probs;
        public final boolean valid;

        public Prediction(Pose pose, float confidence, float lrMargin, float[] probs, boolean valid) {
            this.pose = pose;
            this.confidence = confidence;
            this.lrMargin = lrMargin;
            this.probs = probs;
            this.valid = valid;
        }
    }

    private GripProfile() {}

    private static File internalFile(Context ctx) {
        return new File(ctx.getApplicationContext().getFilesDir(), INTERNAL_FILE);
    }

    public static Stats getStats() {
        Stats st = new Stats();
        if (!GripNativeEngine.isAvailable()) return st;
        int[] si = new int[10];
        float[] mf = new float[2];
        GripNativeEngine.nativeGetStats(si, mf);
        System.arraycopy(si, 0, st.classCounts, 0, 5);
        st.trainSourceCount = si[5];
        st.confirmSourceCount = si[6];
        st.oneHandSourceCount = si[7];
        st.trainedPoseCount = si[8];
        st.mlpTrained = si[9] != 0;
        st.lastLoss = mf[0];
        st.lastAcc = mf[1];
        return st;
    }

    public static boolean loadIntoNative(Context ctx) {
        if (!GripNativeEngine.isAvailable()) return false;
        File f = internalFile(ctx);
        if (!f.exists() || f.length() == 0) return false;
        try (FileInputStream fis = new FileInputStream(f)) {
            String json = readAllUtf8(fis);
            int n = GripNativeEngine.nativeImportJson(json, false);
            Log.i(TAG, "Loaded dataset samples=" + n);
            return n >= 0;
        } catch (Throwable t) {
            Log.w(TAG, "Load failed: " + t.getMessage());
            return false;
        }
    }

    public static boolean saveFromNative(Context ctx) {
        if (!GripNativeEngine.isAvailable()) return false;
        String json = GripNativeEngine.nativeExportJson();
        if (json == null || json.length() < 10) return false;
        File f = internalFile(ctx);
        File tmp = new File(f.getParentFile(), INTERNAL_FILE + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(json.getBytes(StandardCharsets.UTF_8));
            fos.flush();
            fos.getFD().sync();
        } catch (Throwable t) {
            Log.e(TAG, "Save failed: " + t.getMessage());
            return false;
        }
        return tmp.renameTo(f);
    }

    public static void clearAll(Context ctx) {
        if (GripNativeEngine.isAvailable()) {
            GripNativeEngine.nativeClearModel();
        }
        File f = internalFile(ctx);
        if (f.exists()) f.delete();
    }

    public static int clearOneHand(Context ctx) {
        if (!GripNativeEngine.isAvailable()) return 0;
        int n = GripNativeEngine.nativeClearSource(GripNativeEngine.SRC_ONE_HAND);
        if (n > 0) saveFromNative(ctx);
        return n;
    }

    public static Prediction predict(float[] feat12) {
        if (!GripNativeEngine.isAvailable() || feat12 == null || feat12.length < GripNativeEngine.NUM_FEATURES) {
            return new Prediction(Pose.UNKNOWN, 0f, 0f, new float[5], false);
        }
        float[] out = new float[7];
        int id = GripNativeEngine.nativePredictPose(feat12, out);
        float[] probs = new float[5];
        System.arraycopy(out, 0, probs, 0, 5);
        return new Prediction(Pose.fromNativeId(id), out[5], out[6], probs, id != 255);
    }

    public static String exportToDownloads(Context ctx) {
        if (!GripNativeEngine.isAvailable() || Build.VERSION.SDK_INT < 29) return null;
        String json = GripNativeEngine.nativeExportJson();
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        String name = "grip_model_" + stamp + ".json";
        ContentValues cv = new ContentValues();
        cv.put(MediaStore.Downloads.DISPLAY_NAME, name);
        cv.put(MediaStore.Downloads.MIME_TYPE, "application/json");
        cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/" + EXPORT_SUBDIR);
        Uri uri = ctx.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
        if (uri == null) return null;
        try (OutputStream os = ctx.getContentResolver().openOutputStream(uri)) {
            if (os == null) return null;
            os.write(json.getBytes(StandardCharsets.UTF_8));
            os.flush();
            return "Download/" + EXPORT_SUBDIR + "/" + name;
        } catch (Throwable t) {
            Log.e(TAG, "Export downloads failed: " + t.getMessage());
            return null;
        }
    }

    public static boolean exportToUri(Context ctx, Uri uri) {
        if (!GripNativeEngine.isAvailable() || uri == null) return false;
        String json = GripNativeEngine.nativeExportJson();
        try (OutputStream os = ctx.getContentResolver().openOutputStream(uri)) {
            if (os == null) return false;
            os.write(json.getBytes(StandardCharsets.UTF_8));
            os.flush();
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "Export URI failed: " + t.getMessage());
            return false;
        }
    }

    public static int importFromUri(Context ctx, Uri uri, boolean merge) {
        if (!GripNativeEngine.isAvailable() || uri == null) return -1;
        try (InputStream is = ctx.getContentResolver().openInputStream(uri)) {
            if (is == null) return -1;
            String json = readAllUtf8(is);
            int n = GripNativeEngine.nativeImportJson(json, merge);
            if (n >= 0) saveFromNative(ctx);
            return n;
        } catch (Throwable t) {
            Log.e(TAG, "Import URI failed: " + t.getMessage());
            return -1;
        }
    }

    private static String readAllUtf8(InputStream is) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int len;
        while ((len = is.read(buf)) != -1) {
            bos.write(buf, 0, len);
        }
        return bos.toString("UTF-8");
    }
}
