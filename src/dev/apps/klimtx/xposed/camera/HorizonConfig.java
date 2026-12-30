package dev.apps.klimtx.xposed.camera;

import de.robv.android.xposed.XSharedPreferences;

public final class HorizonConfig {
    public static final String SELF_PKG = "dev.apps.klimtx";
    public static final String PREF_NAME = "klimtx_camera_prefs";

    public static final int MODE_360 = 0;
    public static final int MODE_45 = 1;
    public static final int MODE_30 = 2;

    public static final int SHUTTER_OFF = 0;
    public static final int SHUTTER_AUTO = 1;
    public static final int SHUTTER_ACTION_120 = 2;

    public volatile boolean masterEnabled = false;
    public volatile int lockMode = MODE_360;
    public volatile int gyroOffsetMs = -26;
    public volatile int smoothing = 0;
    public volatile boolean disableStockEis = false;
    public volatile boolean showHud = true;
    public volatile boolean centerLock = true;
    public volatile boolean uprightPreview = false;
    public volatile int fastShutterMode = SHUTTER_AUTO;
    public volatile boolean rollingShutter = true;
    public volatile boolean dynamicZoom = false;
    public volatile int marginPct = 15;
    public volatile boolean transLock = true;

    private XSharedPreferences mPrefs;

    public HorizonConfig() {
        try {
            mPrefs = new XSharedPreferences(SELF_PKG, PREF_NAME);
            mPrefs.makeWorldReadable();
        } catch (Throwable ignored) {
            mPrefs = null;
        }
        reload();
    }

    public synchronized void reload() {
        try {
            if (mPrefs == null) {
                mPrefs = new XSharedPreferences(SELF_PKG, PREF_NAME);
                mPrefs.makeWorldReadable();
            } else {
                mPrefs.reload();
            }
            masterEnabled = mPrefs.getInt("horizon_master_enabled", 0) == 1;
            int mode = mPrefs.getInt("horizon_lock_mode", MODE_360);
            lockMode = (mode < 0 || mode > 2) ? MODE_360 : mode;
            boolean migratedV5 = mPrefs.getBoolean("horizon_cfg_v5", false);
            boolean migratedV9 = mPrefs.getBoolean("horizon_cfg_v9", false);
            int off = mPrefs.getInt("horizon_gyro_offset_ms", -26);
            gyroOffsetMs = Math.max(-60, Math.min(60, migratedV9 ? off : -26));
            int sm = mPrefs.getInt("horizon_smoothing", 0);
            smoothing = Math.max(0, Math.min(90, migratedV5 ? sm : 0));
            disableStockEis = migratedV5 ? mPrefs.getBoolean("horizon_disable_stock_eis", false) : false;
            showHud = mPrefs.getBoolean("horizon_show_hud", true);
            centerLock = mPrefs.getBoolean("horizon_center_lock", true);
            uprightPreview = migratedV5 ? mPrefs.getBoolean("horizon_upright_preview", false) : false;
            int fs = mPrefs.getInt("horizon_fast_shutter_mode", SHUTTER_AUTO);
            fastShutterMode = (fs < 0 || fs > 2) ? SHUTTER_AUTO : fs;
            rollingShutter = mPrefs.getBoolean("horizon_rolling_shutter", true);
            dynamicZoom = migratedV5 ? mPrefs.getBoolean("horizon_dynamic_zoom", false) : false;
            int mp = mPrefs.getInt("horizon_margin_pct", 15);
            marginPct = migratedV5 ? Math.max(0, Math.min(40, mp)) : 15;
            transLock = migratedV5 ? mPrefs.getBoolean("horizon_trans_lock", true) : true;
        } catch (Throwable ignored) {}
    }

    public String modeLabel() {
        switch (lockMode) {
            case MODE_45: return "±45°";
            case MODE_30: return "±30°";
            default: return "360°";
        }
    }
}
