package dev.apps.klimtx.core;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

public final class KlimtConfig {
    public static final String PREF_NAME = "klimtx_prefs";
    public static final String CAMERA_PREF_NAME = "klimtx_camera_prefs";

    public static final class PerfProfile {
        public final String id;
        public final String name;
        public final int builtinId; // 0..4 for builtins, -1 for custom
        public final int cpuUnlock;
        public final int c0Khz;
        public final int c4Khz;
        public final int c7Khz;
        public final int thermalLimitC;
        public final int uclampMinBoost;
        public final int gpuBoostLevel;

        public PerfProfile(String id, String name, int builtinId, int cpuUnlock,
                           int c0Khz, int c4Khz, int c7Khz, int thermalLimitC,
                           int uclampMinBoost, int gpuBoostLevel) {
            this.id = id;
            this.name = name;
            this.builtinId = builtinId;
            this.cpuUnlock = cpuUnlock;
            this.c0Khz = c0Khz;
            this.c4Khz = c4Khz;
            this.c7Khz = c7Khz;
            this.thermalLimitC = thermalLimitC;
            this.uclampMinBoost = uclampMinBoost;
            this.gpuBoostLevel = gpuBoostLevel;
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("id", id);
                o.put("name", name);
                o.put("cpu_unlock_enable", cpuUnlock);
                o.put("cluster0_max_khz", c0Khz);
                o.put("cluster4_max_khz", c4Khz);
                o.put("cluster7_max_khz", c7Khz);
                o.put("thermal_limit_c", thermalLimitC);
                o.put("uclamp_min_boost", uclampMinBoost);
                o.put("gpu_boost_level", gpuBoostLevel);
            } catch (Throwable ignored) {}
            return o;
        }

        public static PerfProfile fromJson(JSONObject o) {
            return new PerfProfile(
                o.optString("id", "p_" + System.currentTimeMillis()),
                o.optString("name", "Custom"),
                -1,
                clamp(o.optInt("cpu_unlock_enable", 0), 0, 1),
                clamp(o.optInt("cluster0_max_khz", 2400000), 339000, 2400000),
                clamp(o.optInt("cluster4_max_khz", 3300000), 622000, 3300000),
                clamp(o.optInt("cluster7_max_khz", 3730000), 798000, 3730000),
                clamp(o.optInt("thermal_limit_c", 46), 38, 58),
                clamp(o.optInt("uclamp_min_boost", 0), 0, 1024),
                clamp(o.optInt("gpu_boost_level", 0), 0, 3)
            );
        }
    }

    public static final PerfProfile[] BUILTIN_PROFILES = new PerfProfile[]{
        new PerfProfile("builtin_0", "Stock",    0, 0, 2400000, 3300000, 3730000, 46,   0, 0),
        new PerfProfile("builtin_1", "Battery",  1, 0, 1800000, 2400000, 2600000, 42,   0, 0),
        new PerfProfile("builtin_2", "Balanced", 2, 0, 2200000, 3000000, 3300000, 45, 128, 1),
        new PerfProfile("builtin_3", "Gaming",   3, 1, 2400000, 3300000, 3730000, 46, 128, 2),
        new PerfProfile("builtin_4", "Extreme",  4, 1, 2400000, 3300000, 3730000, 48, 256, 3),
    };

    // Charging
    public int chargeLimitEnable;
    public int chargeLimitLevel;
    public int chargeLimitHysteresis;
    public int bypassEnable;
    public int bypassLowSocGuard;
    public int bypassAutoGame;
    public int unlockChargerEnable;
    public int unlockChargerTarget;
    public int unlockChargerMaxTemp;

    // Performance
    public int perfProfile;
    public int unleashMode;
    public int cpuUnlockEnable;
    public int cluster0MaxKhz;
    public int cluster4MaxKhz;
    public int cluster7MaxKhz;
    public int thermalLimitC;
    public int uclampMinBoost;
    public int gpuBoostLevel;
    public String activeCustomId;

    // Games
    public int autoGameProfile;
    public String autoGameCustomId;
    public int gameGraceSec;
    public Set<String> gameList;
    public List<PerfProfile> customProfiles;

    // App Settings
    public int themeMode; // 0=System, 1=Dark, 2=Light
    public String accentMode; // "auto", "gold", "prism", "aurora"
    public String langMode; // "sys", "vi", "en", "ru", "uk"
    public int pollMs;
    public boolean haptics;

    // Grip-Aware Interaction
    public int gripAwareEnabled;
    public float gripPillYRatio;
    public int gripDebounceMs;
    public boolean gripInvertTilt;

    // Camera — Horizon Lock (mirrored to XSharedPreferences CAMERA_PREF_NAME)
    public int horizonMasterEnabled;
    public int horizonLockMode; // 0=360°, 1=±45°, 2=±30°
    public int horizonGyroOffsetMs; // -60..60
    public int horizonSmoothing; // 0..90
    public boolean horizonDisableStockEis;
    public boolean horizonShowHud;
    public boolean horizonCenterLock;
    public boolean horizonUprightPreview;
    public int horizonFastShutterMode; // 0=Off, 1=Auto, 2=Action 1/120s
    public boolean horizonRollingShutter;
    public boolean horizonDynamicZoom;
    public int horizonMarginPct; // 0, 15, 25, 35
    public boolean horizonTransLock;

    public static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    public static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public static KlimtConfig load(Context ctx) {
        SharedPreferences sp = prefs(ctx);
        KlimtConfig c = new KlimtConfig();

        c.chargeLimitEnable = clamp(sp.getInt("charge_limit_enable", 0), 0, 1);
        c.chargeLimitLevel = clamp(sp.getInt("charge_limit_level", 80), 20, 90);
        c.chargeLimitHysteresis = clamp(sp.getInt("charge_limit_hysteresis", 2), 1, 10);
        c.bypassEnable = clamp(sp.getInt("bypass_enable", 0), 0, 1);
        c.bypassLowSocGuard = clamp(sp.getInt("bypass_low_soc_guard", 1), 0, 1);
        c.bypassAutoGame = clamp(sp.getInt("bypass_auto_game", 0), 0, 1);
        c.unlockChargerEnable = clamp(sp.getInt("unlock_charger_enable", 0), 0, 1);
        c.unlockChargerTarget = clamp(sp.getInt("unlock_charger_target", 90), 50, 100);
        c.unlockChargerMaxTemp = clamp(sp.getInt("unlock_charger_max_temp", 45), 42, 48);

        c.perfProfile = clamp(sp.getInt("perf_profile", 0), 0, 5);
        c.unleashMode = clamp(sp.getInt("unleash_mode", 0), 0, 1);
        c.cpuUnlockEnable = clamp(sp.getInt("cpu_unlock_enable", 0), 0, 1);
        c.cluster0MaxKhz = clamp(sp.getInt("cluster0_max_khz", 2400000), 339000, 2400000);
        c.cluster4MaxKhz = clamp(sp.getInt("cluster4_max_khz", 3300000), 622000, 3300000);
        c.cluster7MaxKhz = clamp(sp.getInt("cluster7_max_khz", 3730000), 798000, 3730000);
        c.thermalLimitC = clamp(sp.getInt("thermal_limit_c", 46), 38, 58);
        c.uclampMinBoost = clamp(sp.getInt("uclamp_min_boost", 0), 0, 1024);
        c.gpuBoostLevel = clamp(sp.getInt("gpu_boost_level", 0), 0, 3);
        c.activeCustomId = sp.getString("active_custom_id", "");

        c.autoGameProfile = clamp(sp.getInt("auto_game_profile", 0), 0, 5);
        c.autoGameCustomId = sp.getString("auto_game_custom_id", "");
        c.gameGraceSec = clamp(sp.getInt("game_grace_sec", 20), 15, 30);

        Set<String> savedGames = sp.getStringSet("game_list", null);
        c.gameList = savedGames != null ? new HashSet<String>(savedGames) : new HashSet<String>();

        c.customProfiles = new ArrayList<PerfProfile>();
        String rawProfs = sp.getString("custom_profiles_json", "[]");
        try {
            JSONArray arr = new JSONArray(rawProfs);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null) c.customProfiles.add(PerfProfile.fromJson(o));
            }
        } catch (Throwable ignored) {}

        c.themeMode = clamp(sp.getInt("theme_mode", 0), 0, 2);
        c.accentMode = sp.getString("accent_mode", "auto");
        c.langMode = sp.getString("lang_mode", "sys");
        int pm = sp.getInt("poll_ms", 2000);
        c.pollMs = (pm == 1000 || pm == 2000 || pm == 3000 || pm == 5000) ? pm : 2000;
        c.haptics = sp.getBoolean("haptics", true);
        c.gripAwareEnabled = clamp(sp.getInt("grip_aware_enabled", 0), 0, 1);
        c.gripPillYRatio = Math.max(0.24f, Math.min(0.82f, sp.getFloat("grip_pill_y_ratio", 0.58f)));
        c.gripDebounceMs = clamp(sp.getInt("grip_debounce_ms", 350), 0, 2000);
        c.gripInvertTilt = sp.getBoolean("grip_invert_tilt", false);

        c.horizonMasterEnabled = clamp(sp.getInt("horizon_master_enabled", 0), 0, 1);
        c.horizonLockMode = clamp(sp.getInt("horizon_lock_mode", 0), 0, 2);
        boolean migratedV5 = sp.getBoolean("horizon_cfg_v5", false);
        boolean migratedV9 = sp.getBoolean("horizon_cfg_v9", false);
        if (!migratedV5 || !migratedV9) {
            // v9: empirically calibrated MTK SCP gyro timestamp offset (-26ms measured via [HL-SYNC] on 4K60)
            c.horizonGyroOffsetMs = -26;
            c.horizonSmoothing = migratedV5 ? clamp(sp.getInt("horizon_smoothing", 0), 0, 90) : 0;
            c.horizonDisableStockEis = false;
            c.horizonShowHud = sp.getBoolean("horizon_show_hud", true);
            c.horizonCenterLock = migratedV5 ? sp.getBoolean("horizon_center_lock", true) : true;
            c.horizonUprightPreview = sp.getBoolean("horizon_upright_preview", false);
            c.horizonFastShutterMode = migratedV5 ? clamp(sp.getInt("horizon_fast_shutter_mode", 1), 0, 2) : 1;
            c.horizonRollingShutter = migratedV5 ? sp.getBoolean("horizon_rolling_shutter", true) : true;
            c.horizonDynamicZoom = migratedV5 ? sp.getBoolean("horizon_dynamic_zoom", false) : false;
            c.horizonMarginPct = migratedV5 ? clamp(sp.getInt("horizon_margin_pct", 15), 0, 40) : 15;
            c.horizonTransLock = migratedV5 ? sp.getBoolean("horizon_trans_lock", true) : true;
            sp.edit()
                .putBoolean("horizon_cfg_v9", true)
                .putBoolean("horizon_cfg_v8", true)
                .putBoolean("horizon_cfg_v7", true)
                .putBoolean("horizon_cfg_v5", true)
                .putBoolean("horizon_cfg_v4", true)
                .putBoolean("horizon_cfg_v3", true)
                .putBoolean("horizon_cfg_v2", true)
                .putInt("horizon_gyro_offset_ms", c.horizonGyroOffsetMs)
                .putInt("horizon_smoothing", c.horizonSmoothing)
                .putBoolean("horizon_disable_stock_eis", c.horizonDisableStockEis)
                .putBoolean("horizon_center_lock", c.horizonCenterLock)
                .putBoolean("horizon_upright_preview", c.horizonUprightPreview)
                .putInt("horizon_fast_shutter_mode", c.horizonFastShutterMode)
                .putBoolean("horizon_rolling_shutter", c.horizonRollingShutter)
                .putBoolean("horizon_dynamic_zoom", c.horizonDynamicZoom)
                .putInt("horizon_margin_pct", c.horizonMarginPct)
                .putBoolean("horizon_trans_lock", c.horizonTransLock)
                .apply();
            c.syncCameraXPrefs(ctx);
        } else {
            c.horizonGyroOffsetMs = clamp(sp.getInt("horizon_gyro_offset_ms", -26), -60, 60);
            c.horizonSmoothing = clamp(sp.getInt("horizon_smoothing", 0), 0, 90);
            c.horizonDisableStockEis = sp.getBoolean("horizon_disable_stock_eis", false);
            c.horizonShowHud = sp.getBoolean("horizon_show_hud", true);
            c.horizonCenterLock = sp.getBoolean("horizon_center_lock", true);
            c.horizonUprightPreview = sp.getBoolean("horizon_upright_preview", false);
            c.horizonFastShutterMode = clamp(sp.getInt("horizon_fast_shutter_mode", 1), 0, 2);
            c.horizonRollingShutter = sp.getBoolean("horizon_rolling_shutter", true);
            c.horizonDynamicZoom = sp.getBoolean("horizon_dynamic_zoom", false);
            c.horizonMarginPct = clamp(sp.getInt("horizon_margin_pct", 15), 0, 40);
            c.horizonTransLock = sp.getBoolean("horizon_trans_lock", true);
        }
        return c;
    }

    public void save(Context ctx) {
        JSONArray arr = new JSONArray();
        for (PerfProfile p : customProfiles) arr.put(p.toJson());

        prefs(ctx).edit()
            .putInt("charge_limit_enable", chargeLimitEnable)
            .putInt("charge_limit_level", chargeLimitLevel)
            .putInt("charge_limit_hysteresis", chargeLimitHysteresis)
            .putInt("bypass_enable", bypassEnable)
            .putInt("bypass_low_soc_guard", bypassLowSocGuard)
            .putInt("bypass_auto_game", bypassAutoGame)
            .putInt("unlock_charger_enable", unlockChargerEnable)
            .putInt("unlock_charger_target", unlockChargerTarget)
            .putInt("unlock_charger_max_temp", unlockChargerMaxTemp)
            .putInt("perf_profile", perfProfile)
            .putInt("unleash_mode", unleashMode)
            .putInt("cpu_unlock_enable", cpuUnlockEnable)
            .putInt("cluster0_max_khz", cluster0MaxKhz)
            .putInt("cluster4_max_khz", cluster4MaxKhz)
            .putInt("cluster7_max_khz", cluster7MaxKhz)
            .putInt("thermal_limit_c", thermalLimitC)
            .putInt("uclamp_min_boost", uclampMinBoost)
            .putInt("gpu_boost_level", gpuBoostLevel)
            .putString("active_custom_id", activeCustomId != null ? activeCustomId : "")
            .putInt("auto_game_profile", autoGameProfile)
            .putString("auto_game_custom_id", autoGameCustomId != null ? autoGameCustomId : "")
            .putInt("game_grace_sec", gameGraceSec)
            .putStringSet("game_list", new HashSet<String>(gameList))
            .putString("custom_profiles_json", arr.toString())
            .putInt("theme_mode", themeMode)
            .putString("accent_mode", accentMode != null ? accentMode : "auto")
            .putString("lang_mode", langMode != null ? langMode : "sys")
            .putInt("poll_ms", pollMs)
            .putBoolean("haptics", haptics)
            .putInt("grip_aware_enabled", gripAwareEnabled)
            .putFloat("grip_pill_y_ratio", gripPillYRatio)
            .putInt("grip_debounce_ms", gripDebounceMs)
            .putBoolean("grip_invert_tilt", gripInvertTilt)
            .putInt("horizon_master_enabled", horizonMasterEnabled)
            .putInt("horizon_lock_mode", horizonLockMode)
            .putInt("horizon_gyro_offset_ms", horizonGyroOffsetMs)
            .putInt("horizon_smoothing", horizonSmoothing)
            .putBoolean("horizon_disable_stock_eis", horizonDisableStockEis)
            .putBoolean("horizon_show_hud", horizonShowHud)
            .putBoolean("horizon_center_lock", horizonCenterLock)
            .putBoolean("horizon_upright_preview", horizonUprightPreview)
            .putInt("horizon_fast_shutter_mode", horizonFastShutterMode)
            .putBoolean("horizon_rolling_shutter", horizonRollingShutter)
            .putBoolean("horizon_dynamic_zoom", horizonDynamicZoom)
            .putInt("horizon_margin_pct", horizonMarginPct)
            .putBoolean("horizon_trans_lock", horizonTransLock)
            .putBoolean("horizon_cfg_v2", true)
            .putBoolean("horizon_cfg_v3", true)
            .putBoolean("horizon_cfg_v4", true)
            .putBoolean("horizon_cfg_v5", true)
            .putBoolean("horizon_cfg_v7", true)
            .putBoolean("horizon_cfg_v8", true)
            .putBoolean("horizon_cfg_v9", true)
            .commit();
        syncCameraXPrefs(ctx);
    }

    @SuppressWarnings("deprecation")
    public void syncCameraXPrefs(Context ctx) {
        SharedPreferences xp;
        try {
            xp = ctx.getApplicationContext().getSharedPreferences(CAMERA_PREF_NAME, Context.MODE_WORLD_READABLE);
        } catch (SecurityException ignored) {
            xp = ctx.getApplicationContext().getSharedPreferences(CAMERA_PREF_NAME, Context.MODE_PRIVATE);
        }
        xp.edit()
            .putInt("horizon_master_enabled", horizonMasterEnabled)
            .putInt("horizon_lock_mode", horizonLockMode)
            .putInt("horizon_gyro_offset_ms", horizonGyroOffsetMs)
            .putInt("horizon_smoothing", horizonSmoothing)
            .putBoolean("horizon_disable_stock_eis", horizonDisableStockEis)
            .putBoolean("horizon_show_hud", horizonShowHud)
            .putBoolean("horizon_center_lock", horizonCenterLock)
            .putBoolean("horizon_upright_preview", horizonUprightPreview)
            .putInt("horizon_fast_shutter_mode", horizonFastShutterMode)
            .putBoolean("horizon_rolling_shutter", horizonRollingShutter)
            .putBoolean("horizon_dynamic_zoom", horizonDynamicZoom)
            .putInt("horizon_margin_pct", horizonMarginPct)
            .putBoolean("horizon_trans_lock", horizonTransLock)
            .putBoolean("horizon_cfg_v2", true)
            .putBoolean("horizon_cfg_v3", true)
            .putBoolean("horizon_cfg_v4", true)
            .putBoolean("horizon_cfg_v5", true)
            .putBoolean("horizon_cfg_v7", true)
            .putBoolean("horizon_cfg_v8", true)
            .putBoolean("horizon_cfg_v9", true)
            .commit();
    }

    public static final String MODULE_DATA_DIR = "/data/adb/klimt_ctrl";
    public static final String MODULE_CFG_FILE = MODULE_DATA_DIR + "/config.env";
    public static final String MODULE_GAME_FILE = MODULE_DATA_DIR + "/gamelist.txt";
    public static final String MODULE_PROF_DIR = MODULE_DATA_DIR + "/profiles";

    public static boolean syncFromModuleStorage(Context ctx, KlimtConfig c) {
        String cmd = "echo '__CFG__'; cat " + MODULE_CFG_FILE + " 2>/dev/null; "
            + "echo '__GAMES__'; cat " + MODULE_GAME_FILE + " 2>/dev/null; "
            + "echo '__PROFS__'; for f in " + MODULE_PROF_DIR + "/*.env; do [ -f \"$f\" ] && { echo \"__PF__=$(basename \"$f\" .env)\"; cat \"$f\"; }; done";
        RootShell.Result r = RootShell.exec(cmd, 4000L);
        if (!r.ok() || r.output.isEmpty()) return false;

        int section = 0; // 1=cfg, 2=games, 3=profs
        boolean changed = false;
        String curPid = null;
        String curPname = null;
        int pUnlock = 0, pC0 = 2400000, pC4 = 3300000, pC7 = 3730000, pTlim = 46, pUclamp = 0, pGpu = 0;
        List<PerfProfile> moduleProfs = new ArrayList<PerfProfile>();

        String[] lines = r.output.split("\n");
        for (String raw : lines) {
            String ln = raw.trim();
            if ("__CFG__".equals(ln)) { section = 1; continue; }
            if ("__GAMES__".equals(ln)) { section = 2; continue; }
            if ("__PROFS__".equals(ln)) { section = 3; continue; }
            if (ln.isEmpty() || ln.startsWith("#")) continue;

            if (section == 1) {
                int eq = ln.indexOf('=');
                if (eq <= 0) continue;
                String k = ln.substring(0, eq).trim();
                String v = stripQuotes(ln.substring(eq + 1).trim());
                changed = true;
                switch (k) {
                    case "CHARGE_LIMIT_ENABLE": c.chargeLimitEnable = clamp(parseIntDef(v, c.chargeLimitEnable), 0, 1); break;
                    case "CHARGE_LIMIT_LEVEL": c.chargeLimitLevel = clamp(parseIntDef(v, c.chargeLimitLevel), 20, 90); break;
                    case "CHARGE_LIMIT_HYSTERESIS": c.chargeLimitHysteresis = clamp(parseIntDef(v, c.chargeLimitHysteresis), 1, 10); break;
                    case "BYPASS_ENABLE": c.bypassEnable = clamp(parseIntDef(v, c.bypassEnable), 0, 1); break;
                    case "BYPASS_LOW_SOC_GUARD": c.bypassLowSocGuard = clamp(parseIntDef(v, c.bypassLowSocGuard), 0, 1); break;
                    case "BYPASS_AUTO_GAME": c.bypassAutoGame = clamp(parseIntDef(v, c.bypassAutoGame), 0, 1); break;
                    case "UNLOCK_CHARGER_ENABLE": c.unlockChargerEnable = clamp(parseIntDef(v, c.unlockChargerEnable), 0, 1); break;
                    case "UNLOCK_CHARGER_TARGET": c.unlockChargerTarget = clamp(parseIntDef(v, c.unlockChargerTarget), 50, 100); break;
                    case "UNLOCK_CHARGER_MAX_TEMP": c.unlockChargerMaxTemp = clamp(parseIntDef(v, c.unlockChargerMaxTemp), 42, 48); break;
                    case "PERF_PROFILE": c.perfProfile = clamp(parseIntDef(v, c.perfProfile), 0, 5); break;
                    case "UNLEASH_MODE": c.unleashMode = clamp(parseIntDef(v, c.unleashMode), 0, 1); break;
                    case "CPU_UNLOCK_ENABLE": c.cpuUnlockEnable = clamp(parseIntDef(v, c.cpuUnlockEnable), 0, 1); break;
                    case "CLUSTER0_MAX_KHZ": c.cluster0MaxKhz = clamp(parseIntDef(v, c.cluster0MaxKhz), 339000, 2400000); break;
                    case "CLUSTER4_MAX_KHZ": c.cluster4MaxKhz = clamp(parseIntDef(v, c.cluster4MaxKhz), 622000, 3300000); break;
                    case "CLUSTER7_MAX_KHZ": c.cluster7MaxKhz = clamp(parseIntDef(v, c.cluster7MaxKhz), 798000, 3730000); break;
                    case "THERMAL_LIMIT_C": c.thermalLimitC = clamp(parseIntDef(v, c.thermalLimitC), 38, 58); break;
                    case "UCLAMP_MIN_BOOST": c.uclampMinBoost = clamp(parseIntDef(v, c.uclampMinBoost), 0, 1024); break;
                    case "AUTO_GAME_PROFILE": c.autoGameProfile = clamp(parseIntDef(v, c.autoGameProfile), 0, 5); break;
                    case "GAME_GRACE_SEC": c.gameGraceSec = clamp(parseIntDef(v, c.gameGraceSec), 15, 30); break;
                    case "GPU_BOOST_LEVEL": c.gpuBoostLevel = clamp(parseIntDef(v, c.gpuBoostLevel), 0, 3); break;
                    case "ACTIVE_CUSTOM_ID": c.activeCustomId = v; break;
                    case "AUTO_GAME_CUSTOM_ID": c.autoGameCustomId = v; break;
                }
            } else if (section == 2) {
                if (c.gameList.add(ln)) changed = true;
            } else if (section == 3) {
                if (ln.startsWith("__PF__=")) {
                    if (curPid != null) {
                        moduleProfs.add(new PerfProfile(curPid, curPname != null ? curPname : curPid, -1,
                            pUnlock, pC0, pC4, pC7, pTlim, pUclamp, pGpu));
                    }
                    curPid = ln.substring(7).trim();
                    curPname = curPid;
                    pUnlock = 0; pC0 = 2400000; pC4 = 3300000; pC7 = 3730000; pTlim = 46; pUclamp = 0; pGpu = 0;
                    continue;
                }
                int eq = ln.indexOf('=');
                if (eq <= 0 || curPid == null) continue;
                String k = ln.substring(0, eq).trim();
                String v = stripQuotes(ln.substring(eq + 1).trim());
                switch (k) {
                    case "PROF_NAME": curPname = v; break;
                    case "CPU_UNLOCK_ENABLE": pUnlock = clamp(parseIntDef(v, 0), 0, 1); break;
                    case "CLUSTER0_MAX_KHZ": pC0 = clamp(parseIntDef(v, 2400000), 339000, 2400000); break;
                    case "CLUSTER4_MAX_KHZ": pC4 = clamp(parseIntDef(v, 3300000), 622000, 3300000); break;
                    case "CLUSTER7_MAX_KHZ": pC7 = clamp(parseIntDef(v, 3730000), 798000, 3730000); break;
                    case "THERMAL_LIMIT_C": pTlim = clamp(parseIntDef(v, 46), 38, 58); break;
                    case "UCLAMP_MIN_BOOST": pUclamp = clamp(parseIntDef(v, 0), 0, 1024); break;
                    case "GPU_BOOST_LEVEL": pGpu = clamp(parseIntDef(v, 0), 0, 3); break;
                }
            }
        }
        if (curPid != null) {
            moduleProfs.add(new PerfProfile(curPid, curPname != null ? curPname : curPid, -1,
                pUnlock, pC0, pC4, pC7, pTlim, pUclamp, pGpu));
        }
        for (PerfProfile mp : moduleProfs) {
            if (c.findCustomProfile(mp.id) == null) {
                c.customProfiles.add(mp);
                changed = true;
            }
        }
        if (changed) c.save(ctx);
        return changed;
    }

    public static void syncToModuleStorage(KlimtConfig c) {
        StringBuilder sb = new StringBuilder();
        sb.append("mkdir -p '").append(MODULE_DATA_DIR).append("' '").append(MODULE_PROF_DIR).append("'\n");
        sb.append("cat > '").append(MODULE_CFG_FILE).append("' <<'KLIMTX_EOF'\n");
        sb.append("CHARGE_LIMIT_ENABLE=").append(c.chargeLimitEnable).append('\n');
        sb.append("CHARGE_LIMIT_LEVEL=").append(c.chargeLimitLevel).append('\n');
        sb.append("CHARGE_LIMIT_HYSTERESIS=").append(c.chargeLimitHysteresis).append('\n');
        sb.append("BYPASS_ENABLE=").append(c.bypassEnable).append('\n');
        sb.append("BYPASS_LOW_SOC_GUARD=").append(c.bypassLowSocGuard).append('\n');
        sb.append("BYPASS_AUTO_GAME=").append(c.bypassAutoGame).append('\n');
        sb.append("UNLOCK_CHARGER_ENABLE=").append(c.unlockChargerEnable).append('\n');
        sb.append("UNLOCK_CHARGER_TARGET=").append(c.unlockChargerTarget).append('\n');
        sb.append("UNLOCK_CHARGER_MAX_TEMP=").append(c.unlockChargerMaxTemp).append('\n');
        sb.append("PERF_PROFILE=").append(c.perfProfile).append('\n');
        sb.append("UNLEASH_MODE=").append(c.unleashMode).append('\n');
        sb.append("CPU_UNLOCK_ENABLE=").append(c.cpuUnlockEnable).append('\n');
        sb.append("CLUSTER0_MAX_KHZ=").append(c.cluster0MaxKhz).append('\n');
        sb.append("CLUSTER4_MAX_KHZ=").append(c.cluster4MaxKhz).append('\n');
        sb.append("CLUSTER7_MAX_KHZ=").append(c.cluster7MaxKhz).append('\n');
        sb.append("THERMAL_LIMIT_C=").append(c.thermalLimitC).append('\n');
        sb.append("UCLAMP_MIN_BOOST=").append(c.uclampMinBoost).append('\n');
        sb.append("AUTO_GAME_PROFILE=").append(c.autoGameProfile).append('\n');
        sb.append("GAME_GRACE_SEC=").append(c.gameGraceSec).append('\n');
        sb.append("GPU_BOOST_LEVEL=").append(c.gpuBoostLevel).append('\n');
        sb.append("ACTIVE_CUSTOM_ID='").append(sqEsc(c.activeCustomId)).append("'\n");
        sb.append("AUTO_GAME_CUSTOM_ID='").append(sqEsc(c.autoGameCustomId)).append("'\n");
        sb.append("KLIMTX_EOF\n");

        sb.append("cat > '").append(MODULE_GAME_FILE).append("' <<'KLIMTX_GAMES_EOF'\n");
        for (String pkg : c.gameList) {
            if (pkg != null && !pkg.trim().isEmpty()) {
                sb.append(pkg.trim()).append('\n');
            }
        }
        sb.append("KLIMTX_GAMES_EOF\n");

        sb.append("rm -f '").append(MODULE_PROF_DIR).append("'/*.env\n");
        for (PerfProfile p : c.customProfiles) {
            String safeId = p.id.replaceAll("[^A-Za-z0-9_-]", "");
            if (safeId.isEmpty()) continue;
            sb.append("cat > '").append(MODULE_PROF_DIR).append('/').append(safeId).append(".env' <<'KLIMTX_PF_EOF'\n");
            sb.append("PROF_NAME='").append(sqEsc(p.name)).append("'\n");
            sb.append("CPU_UNLOCK_ENABLE=").append(p.cpuUnlock).append('\n');
            sb.append("CLUSTER0_MAX_KHZ=").append(p.c0Khz).append('\n');
            sb.append("CLUSTER4_MAX_KHZ=").append(p.c4Khz).append('\n');
            sb.append("CLUSTER7_MAX_KHZ=").append(p.c7Khz).append('\n');
            sb.append("THERMAL_LIMIT_C=").append(p.thermalLimitC).append('\n');
            sb.append("UCLAMP_MIN_BOOST=").append(p.uclampMinBoost).append('\n');
            sb.append("GPU_BOOST_LEVEL=").append(p.gpuBoostLevel).append('\n');
            sb.append("KLIMTX_PF_EOF\n");
        }
        RootShell.execBatch(sb.toString(), 4000L);
    }

    private static String stripQuotes(String s) {
        if (s.length() >= 2 && ((s.startsWith("'") && s.endsWith("'")) || (s.startsWith("\"") && s.endsWith("\"")))) {
            return s.substring(1, s.length() - 1).replace("'\\''", "'");
        }
        return s;
    }

    private static String sqEsc(String s) {
        return s == null ? "" : s.replace("'", "'\\''");
    }

    private static int parseIntDef(String s, int def) {
        try { return Integer.parseInt(s.trim()); } catch (Throwable t) { return def; }
    }

    public static void resetDefaults(Context ctx) {
        KlimtConfig def = new KlimtConfig();
        def.chargeLimitEnable = 0;
        def.chargeLimitLevel = 80;
        def.chargeLimitHysteresis = 2;
        def.bypassEnable = 0;
        def.bypassLowSocGuard = 1;
        def.bypassAutoGame = 0;
        def.unlockChargerEnable = 0;
        def.unlockChargerTarget = 90;
        def.unlockChargerMaxTemp = 45;
        def.perfProfile = 0;
        def.unleashMode = 0;
        def.cpuUnlockEnable = 0;
        def.cluster0MaxKhz = 2400000;
        def.cluster4MaxKhz = 3300000;
        def.cluster7MaxKhz = 3730000;
        def.thermalLimitC = 46;
        def.uclampMinBoost = 0;
        def.gpuBoostLevel = 0;
        def.activeCustomId = "";
        def.autoGameProfile = 0;
        def.autoGameCustomId = "";
        def.gameGraceSec = 20;
        def.gameList = new HashSet<String>();
        def.customProfiles = new ArrayList<PerfProfile>();
        def.themeMode = 0;
        def.accentMode = "auto";
        def.langMode = "sys";
        def.pollMs = 2000;
        def.haptics = true;
        def.gripAwareEnabled = 0;
        def.gripPillYRatio = 0.58f;
        def.gripDebounceMs = 350;
        def.gripInvertTilt = false;
        def.horizonMasterEnabled = 0;
        def.horizonLockMode = 0;
        def.horizonGyroOffsetMs = 0;
        def.horizonSmoothing = 0;
        def.horizonDisableStockEis = false;
        def.horizonShowHud = true;
        def.horizonCenterLock = true;
        def.horizonUprightPreview = false;
        def.horizonFastShutterMode = 1;
        def.horizonRollingShutter = true;
        def.horizonDynamicZoom = false;
        def.horizonMarginPct = 15;
        def.horizonTransLock = true;
        def.save(ctx);
    }

    public PerfProfile findCustomProfile(String id) {
        if (id == null || id.isEmpty()) return null;
        for (PerfProfile p : customProfiles) {
            if (id.equals(p.id)) return p;
        }
        return null;
    }

    public void applyProfileSpec(PerfProfile p) {
        if (p == null) return;
        if (p.builtinId >= 0) {
            perfProfile = p.builtinId;
            activeCustomId = "";
        } else {
            perfProfile = 5;
            activeCustomId = p.id;
        }
        cpuUnlockEnable = p.cpuUnlock;
        cluster0MaxKhz = p.c0Khz;
        cluster4MaxKhz = p.c4Khz;
        cluster7MaxKhz = p.c7Khz;
        thermalLimitC = p.thermalLimitC;
        uclampMinBoost = p.uclampMinBoost;
        gpuBoostLevel = p.gpuBoostLevel;
    }

    public boolean needsGameWatcher() {
        return !gameList.isEmpty();
    }
}
