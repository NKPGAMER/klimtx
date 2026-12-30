package dev.apps.klimtx.xposed.camera;

public final class HorizonState {
    private static volatile boolean sInBackVideoMode = false;
    private static volatile boolean sUserEnabled = false;
    private static volatile boolean sRecording = false;
    private static volatile boolean sMasterEnabled = false;
    private static volatile boolean sDisableStockEis = false;

    private HorizonState() {}

    public static void setMasterEnabled(boolean v) { sMasterEnabled = v; }
    public static boolean isMasterEnabled() { return sMasterEnabled; }

    public static void setInBackVideoMode(boolean v) { sInBackVideoMode = v; }
    public static boolean isInBackVideoMode() { return sInBackVideoMode; }

    public static void setUserEnabled(boolean v) { sUserEnabled = v; }
    public static boolean isUserEnabled() { return sUserEnabled; }

    public static void setRecording(boolean v) { sRecording = v; }
    public static boolean isRecording() { return sRecording; }

    public static void setDisableStockEis(boolean v) { sDisableStockEis = v; }
    public static boolean isDisableStockEis() { return sDisableStockEis; }

    public static boolean isActive() {
        return sMasterEnabled && sInBackVideoMode && sUserEnabled;
    }

    public static boolean shouldSuppressStockEis() {
        return isActive() && sDisableStockEis;
    }
}
