package dev.apps.klimtx.core;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public final class KernelController {
    public static final String SYS_ROOT = "/sys/kernel/klimt_ctrl";
    public static final String CHG_DIR = SYS_ROOT + "/charging";
    public static final String PERF_DIR = SYS_ROOT + "/perf";

    public static final class CoreInfo {
        public final int id;
        public final boolean online;
        public final int freqKhz;
        public final String cluster; // little, mid, prime

        public CoreInfo(int id, boolean online, int freqKhz, String cluster) {
            this.id = id;
            this.online = online;
            this.freqKhz = freqKhz;
            this.cluster = cluster;
        }
    }

    public static final class TelemetrySnapshot {
        public int battCapacity;
        public String battStatus = "Unknown";
        public long battCurrentUa;
        public long battVoltageUv;
        public int battTempDeciC;

        public boolean usbOnline;
        public String usbType = "None";
        public int usbCurrentMa;
        public int usbVoltageMv;

        public int cpuTempMc;
        public int gpuTempMc;
        public int boardTempMc;

        public final CoreInfo[] cores = new CoreInfo[8];
        public final String[] coreNames = new String[8];
        public String gpuName = "GPU";
        public int c0MaxKhz = 2400000;
        public int c4MaxKhz = 3300000;
        public int c7MaxKhz = 3730000;
        public int gpuKhz;

        public String activeChargeMode = "stock";
        public int thermalTier;
        public int effMaxC0 = 2400000;
        public int effMaxC4 = 3300000;
        public int effMaxC7 = 3730000;
        public boolean unleashLive;
        public boolean bypassAutoLive;
        public int autoProfileLive;
        public String chgState = "";
        public String perfState = "";
        public boolean fromRoot;
    }

    private static volatile String[] sCachedCoreNames;
    private static volatile String sCachedGpuName;

    private KernelController() {}

    public static String[] getDecodedCoreNames() {
        if (sCachedCoreNames != null) return sCachedCoreNames;
        String[] names = new String[8];
        for (int i = 0; i < 8; i++) names[i] = "CPU" + i;
        java.io.BufferedReader br = null;
        try {
            br = new java.io.BufferedReader(new java.io.FileReader("/proc/cpuinfo"));
            String line;
            int curCpu = -1;
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.startsWith("processor")) {
                    int colon = line.indexOf(':');
                    if (colon > 0) curCpu = parseInt(line.substring(colon + 1).trim(), -1);
                } else if (line.startsWith("CPU part") && curCpu >= 0 && curCpu < 8) {
                    int colon = line.indexOf(':');
                    if (colon > 0) {
                        String part = line.substring(colon + 1).trim().toLowerCase(Locale.ROOT);
                        names[curCpu] = decodeArmPart(part, curCpu);
                    }
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (br != null) {
                try { br.close(); } catch (Throwable ignored) {}
            }
        }
        sCachedCoreNames = names;
        return names;
    }

    private static String decodeArmPart(String partHex, int idx) {
        switch (partHex) {
            case "0xd05": return "A55";
            case "0xd46": return "A510";
            case "0xd80": return "A520";
            case "0xd41": return "A78";
            case "0xd47": return "A710";
            case "0xd4d": return "A715";
            case "0xd81": return "A720";
            case "0xd87": return "A725";
            case "0xd44": return "X1";
            case "0xd48": return "X2";
            case "0xd4e": return "X3";
            case "0xd82": return "X4";
            case "0xd85": return "X925";
            default: return "CPU" + idx;
        }
    }

    public static String getDecodedGpuName(boolean hasRoot) {
        if (sCachedGpuName != null && !"GPU".equals(sCachedGpuName)) return sCachedGpuName;
        String raw = RootShell.readFileDirect("/sys/class/misc/mali0/device/gpuinfo", "");
        if (raw.isEmpty()) raw = RootShell.readFileDirect("/sys/devices/platform/soc/48000000.mali/gpuinfo", "");
        if (raw.isEmpty() && hasRoot) {
            RootShell.Result r = RootShell.exec("cat /sys/class/misc/mali0/device/gpuinfo /sys/devices/platform/soc/48000000.mali/gpuinfo 2>/dev/null | head -n 1", 2000L);
            raw = r.output;
        }
        String decoded = parseGpuModel(raw);
        if (!"GPU".equals(decoded)) sCachedGpuName = decoded;
        return decoded;
    }

    private static String parseGpuModel(String raw) {
        if (raw == null || raw.isEmpty()) return "GPU";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(G\\d{2,4})").matcher(raw);
        if (m.find()) return m.group(1);
        java.util.regex.Matcher a = java.util.regex.Pattern.compile("(Adreno\\s*\\d{3,4})", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(raw);
        if (a.find()) return a.group(1);
        return "GPU";
    }

    public static TelemetrySnapshot readSnapshot(Context ctx, CapabilityManager.Status cap) {
        TelemetrySnapshot snap = new TelemetrySnapshot();
        String[] cNames = getDecodedCoreNames();
        for (int i = 0; i < 8; i++) {
            String cl = i <= 3 ? "little" : (i <= 6 ? "mid" : "prime");
            snap.cores[i] = new CoreInfo(i, true, 0, cl);
            snap.coreNames[i] = cNames[i];
        }
        snap.gpuName = getDecodedGpuName(cap.hasRoot);

        // Always populate baseline battery info from Android sticky broadcast (works without root)
        Intent battIntent = null;
        try {
            battIntent = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        } catch (Throwable ignored) {}
        if (battIntent != null) {
            int level = battIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = battIntent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            if (level >= 0 && scale > 0) snap.battCapacity = Math.round(level * 100f / scale);
            int mv = battIntent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
            if (mv > 0) snap.battVoltageUv = mv * 1000L;
            snap.battTempDeciC = battIntent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
            int plugged = battIntent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            snap.usbOnline = plugged != 0;
            snap.usbType = plugged == BatteryManager.BATTERY_PLUGGED_AC ? "AC"
                : (plugged == BatteryManager.BATTERY_PLUGGED_USB ? "USB"
                : (plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS ? "Wireless" : "None"));
            int st = battIntent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN);
            snap.battStatus = statusName(st);
        }
        try {
            BatteryManager bm = (BatteryManager) ctx.getSystemService(Context.BATTERY_SERVICE);
            if (bm != null) {
                int ua = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
                if (ua != Integer.MIN_VALUE && ua != 0) {
                    // Android BatteryManager reports positive for charging on many devices, negative on others
                    snap.battCurrentUa = ua;
                }
            }
        } catch (Throwable ignored) {}

        if (cap.hasRoot) {
            readSnapshotViaRoot(snap, cap.aureumKernel);
        } else {
            readSnapshotDirectFallback(snap);
        }

        if (!cap.aureumKernel) {
            snap.activeChargeMode = "kernel_missing";
        }
        return snap;
    }

    private static void readSnapshotDirectFallback(TelemetrySnapshot snap) {
        for (int i = 0; i < 8; i++) {
            int on = parseInt(RootShell.readFileDirect("/sys/devices/system/cpu/cpu" + i + "/online", "1"), 1);
            int freq = on == 1 ? parseInt(RootShell.readFileDirect("/sys/devices/system/cpu/cpu" + i + "/cpufreq/scaling_cur_freq", "0"), 0) : 0;
            String cl = i <= 3 ? "little" : (i <= 6 ? "mid" : "prime");
            snap.cores[i] = new CoreInfo(i, on == 1, freq, cl);
        }
        snap.c0MaxKhz = parseInt(RootShell.readFileDirect("/sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq", "2400000"), 2400000);
        snap.c4MaxKhz = parseInt(RootShell.readFileDirect("/sys/devices/system/cpu/cpufreq/policy4/scaling_max_freq", "3300000"), 3300000);
        snap.c7MaxKhz = parseInt(RootShell.readFileDirect("/sys/devices/system/cpu/cpufreq/policy7/scaling_max_freq", "3730000"), 3730000);
        snap.effMaxC0 = snap.c0MaxKhz;
        snap.effMaxC4 = snap.c4MaxKhz;
        snap.effMaxC7 = snap.c7MaxKhz;
    }

    private static void readSnapshotViaRoot(TelemetrySnapshot snap, boolean aureum) {
        StringBuilder cmd = new StringBuilder();
        cmd.append("rv() { _v=\"\"; [ -r \"$1\" ] && IFS= read -r _v < \"$1\" 2>/dev/null; [ -z \"$_v\" ] && _v=\"$2\"; printf '%s\\n' \"$_v\"; }; ");
        cmd.append("echo \"BC=$(rv /sys/class/power_supply/battery/capacity 0)\"; ");
        cmd.append("echo \"BS=$(rv /sys/class/power_supply/battery/status Unknown)\"; ");
        cmd.append("echo \"BU=$(rv /sys/class/power_supply/battery/current_now 0)\"; ");
        cmd.append("echo \"BV=$(rv /sys/class/power_supply/battery/voltage_now 0)\"; ");
        cmd.append("echo \"BT=$(rv /sys/class/power_supply/battery/temp 0)\"; ");
        cmd.append("echo \"UO=$(rv /sys/class/power_supply/usb/online 0)\"; ");
        cmd.append("echo \"UT=$(rv /sys/class/power_supply/usb/real_type None)\"; ");
        cmd.append("echo \"UM=$(rv /sys/class/power_supply/usb/current_now 0)\"; ");
        cmd.append("echo \"UV=$(rv /sys/class/power_supply/usb/voltage_now 0)\"; ");
        cmd.append("echo \"T_CPU=$(rv /sys/class/thermal/thermal_zone9/temp 0)\"; ");
        cmd.append("echo \"T_GPU0=$(rv /sys/class/thermal/thermal_zone38/temp 0)\"; ");
        cmd.append("echo \"T_GPU1=$(rv /sys/class/thermal/thermal_zone39/temp 0)\"; ");
        cmd.append("echo \"T_TOP=$(rv /sys/class/thermal/thermal_zone26/temp 0)\"; ");
        cmd.append("echo \"T_BRD=$(rv /sys/class/thermal/thermal_zone48/temp 0)\"; ");
        cmd.append("for c in 0 1 2 3 4 5 6 7; do ");
        cmd.append("o=$(rv /sys/devices/system/cpu/cpu${c}/online 1); ");
        cmd.append("f=0; [ \"$o\" = \"1\" ] && f=$(rv /sys/devices/system/cpu/cpu${c}/cpufreq/scaling_cur_freq 0); ");
        cmd.append("echo \"C${c}=${o},${f}\"; done; ");
        cmd.append("echo \"M0=$(rv /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2400000)\"; ");
        cmd.append("echo \"M4=$(rv /sys/devices/system/cpu/cpufreq/policy4/scaling_max_freq 3300000)\"; ");
        cmd.append("echo \"M7=$(rv /sys/devices/system/cpu/cpufreq/policy7/scaling_max_freq 3730000)\"; ");
        cmd.append("echo \"GPU=$(rv /sys/kernel/ged/hal/current_freqency '0 0')\"; ");
        if (aureum) {
            cmd.append("echo \"CHG_S=$(rv " + CHG_DIR + "/state '')\"; ");
            cmd.append("echo \"PERF_S=$(rv " + PERF_DIR + "/state '')\"; ");
            cmd.append("echo \"UNL=$(rv " + PERF_DIR + "/unleash_mode 0)\"; ");
            cmd.append("echo \"BA=$(rv " + CHG_DIR + "/bypass_auto_active 0)\"; ");
            cmd.append("echo \"AP=$(rv " + PERF_DIR + "/auto_profile 0)\"; ");
        }
        // Fallback thermal scan only if thermal_zone9 missing
        cmd.append("if [ ! -r /sys/class/thermal/thermal_zone9/temp ]; then ");
        cmd.append("for z in /sys/class/thermal/thermal_zone*; do ");
        cmd.append("ty=$(rv \"$z/type\" ''); tp=$(rv \"$z/temp\" 0); ");
        cmd.append("case \"$ty\" in *cpu*|*soc*|*tsens*) echo \"FB_CPU=$tp\";; *gpu*|*mali*) echo \"FB_GPU=$tp\";; esac; done | head -n 6; fi");

        RootShell.Result res = RootShell.exec(cmd.toString(), 4000L);
        if (!res.ok() || res.output.isEmpty()) {
            readSnapshotDirectFallback(snap);
            return;
        }
        snap.fromRoot = true;
        int gpu0 = 0, gpu1 = 0, gpuTop = 0, fbCpu = 0, fbGpu = 0;

        String[] lines = res.output.split("\n");
        for (String line : lines) {
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            String k = line.substring(0, eq).trim();
            String v = line.substring(eq + 1).trim();
            switch (k) {
                case "BC": snap.battCapacity = parseInt(v, snap.battCapacity); break;
                case "BS": if (!v.isEmpty()) snap.battStatus = v; break;
                case "BU": snap.battCurrentUa = parseLong(v, snap.battCurrentUa); break;
                case "BV": snap.battVoltageUv = parseLong(v, snap.battVoltageUv); break;
                case "BT": snap.battTempDeciC = parseInt(v, snap.battTempDeciC); break;
                case "UO": snap.usbOnline = "1".equals(v); break;
                case "UT": if (!v.isEmpty()) snap.usbType = v; break;
                case "UM": snap.usbCurrentMa = parseInt(v, 0); break;
                case "UV": snap.usbVoltageMv = parseInt(v, 0); break;
                case "T_CPU": snap.cpuTempMc = parseInt(v, 0); break;
                case "T_GPU0": gpu0 = parseInt(v, 0); break;
                case "T_GPU1": gpu1 = parseInt(v, 0); break;
                case "T_TOP": gpuTop = parseInt(v, 0); break;
                case "T_BRD": snap.boardTempMc = parseInt(v, 0); break;
                case "FB_CPU": if (fbCpu == 0) fbCpu = parseInt(v, 0); break;
                case "FB_GPU": if (fbGpu == 0) fbGpu = parseInt(v, 0); break;
                case "M0": snap.c0MaxKhz = parseInt(v, 2400000); break;
                case "M4": snap.c4MaxKhz = parseInt(v, 3300000); break;
                case "M7": snap.c7MaxKhz = parseInt(v, 3730000); break;
                case "GPU": {
                    String[] parts = v.split("\\s+");
                    if (parts.length >= 2) snap.gpuKhz = parseInt(parts[1], 0);
                    else snap.gpuKhz = parseInt(parts[0], 0);
                    break;
                }
                case "CHG_S": snap.chgState = v; break;
                case "PERF_S": snap.perfState = v; break;
                case "UNL": snap.unleashLive = "1".equals(v); break;
                case "BA": snap.bypassAutoLive = "1".equals(v); break;
                case "AP": snap.autoProfileLive = parseInt(v, 0); break;
                default:
                    if (k.length() == 2 && k.charAt(0) == 'C') {
                        int idx = k.charAt(1) - '0';
                        if (idx >= 0 && idx < 8) {
                            String[] cv = v.split(",");
                            boolean on = cv.length > 0 && "1".equals(cv[0]);
                            int freq = cv.length > 1 ? parseInt(cv[1], 0) : 0;
                            String cl = idx <= 3 ? "little" : (idx <= 6 ? "mid" : "prime");
                            snap.cores[idx] = new CoreInfo(idx, on, freq, cl);
                        }
                    }
                    break;
            }
        }

        if (snap.cpuTempMc == 0 && fbCpu > 0) snap.cpuTempMc = fbCpu;
        if (gpu0 > 0 || gpu1 > 0) {
            snap.gpuTempMc = Math.max(gpu0, gpu1);
        } else if (gpuTop > 0) {
            snap.gpuTempMc = gpuTop;
        } else if (fbGpu > 0) {
            snap.gpuTempMc = fbGpu;
        }

        snap.effMaxC0 = parseKvInt(snap.perfState, "eff_max_c0", snap.c0MaxKhz);
        snap.effMaxC4 = parseKvInt(snap.perfState, "eff_max_c4", snap.c4MaxKhz);
        snap.effMaxC7 = parseKvInt(snap.perfState, "eff_max_c7", snap.c7MaxKhz);
        snap.thermalTier = parseKvInt(snap.perfState, "thermal_tier", 0);
        String am = parseKvStr(snap.chgState, "active_mode", "stock");
        snap.activeChargeMode = am.isEmpty() ? "stock" : am;
    }

    public static void applyCharging(KlimtConfig c) {
        StringBuilder sb = new StringBuilder();
        appendWrite(sb, CHG_DIR + "/charge_limit_level", c.chargeLimitLevel);
        appendWrite(sb, CHG_DIR + "/charge_limit_hysteresis", c.chargeLimitHysteresis);
        appendWrite(sb, CHG_DIR + "/charge_limit_enable", c.chargeLimitEnable);
        appendWrite(sb, CHG_DIR + "/bypass_low_soc_guard", c.bypassLowSocGuard);
        appendWrite(sb, CHG_DIR + "/bypass_enable", c.bypassEnable);
        appendWrite(sb, CHG_DIR + "/unlock_charger_target", c.unlockChargerTarget);
        appendWrite(sb, CHG_DIR + "/unlock_charger_max_temp", c.unlockChargerMaxTemp);
        appendWrite(sb, CHG_DIR + "/unlock_charger_enable", c.unlockChargerEnable);
        RootShell.execBatch(sb.toString());
    }

    public static void applyPerformance(KlimtConfig c) {
        StringBuilder sb = new StringBuilder();
        appendPerfSysfs(sb, c);
        appendVendorTuning(sb, c.perfProfile, c.gpuBoostLevel, c.uclampMinBoost);
        RootShell.execBatch(sb.toString());
    }

    private static void appendPerfSysfs(StringBuilder sb, KlimtConfig c) {
        appendWrite(sb, PERF_DIR + "/cluster0_max_khz", c.cluster0MaxKhz);
        appendWrite(sb, PERF_DIR + "/cluster4_max_khz", c.cluster4MaxKhz);
        appendWrite(sb, PERF_DIR + "/cluster7_max_khz", c.cluster7MaxKhz);
        appendWrite(sb, PERF_DIR + "/thermal_limit_c", c.thermalLimitC);
        appendWrite(sb, PERF_DIR + "/uclamp_min_boost", c.uclampMinBoost);
        appendWrite(sb, PERF_DIR + "/cpu_unlock_enable", c.cpuUnlockEnable);
        appendWrite(sb, PERF_DIR + "/profile", c.perfProfile);
    }

    private static void appendVendorTuning(StringBuilder sb, int prof, int gpuLvl, int uclampVal) {
        int uPct = uclampVal * 100 / 1024;
        if (uPct > 0) {
            appendWrite(sb, "/dev/cpuctl/top-app/cpu.uclamp.min", uPct + ".00");
            appendWrite(sb, "/dev/cpuctl/top-app/cpu.uclamp.latency_sensitive", 1);
        } else {
            appendWrite(sb, "/dev/cpuctl/top-app/cpu.uclamp.min", "0.00");
            appendWrite(sb, "/dev/cpuctl/top-app/cpu.uclamp.latency_sensitive", 0);
        }

        switch (prof) {
            case 0:
                appendWrite(sb, "/sys/kernel/ged/hal/gpu_boost_level", 0);
                appendWrite(sb, "/sys/module/ged/parameters/ged_smart_boost", 1);
                appendWrite(sb, "/sys/module/mtk_fpsgo/parameters/rescue_percent", 30);
                appendWrite(sb, "/sys/module/mtk_fpsgo/parameters/boost_affinity", 0);
                break;
            case 1:
                appendWrite(sb, "/sys/kernel/ged/hal/gpu_boost_level", 0);
                appendWrite(sb, "/sys/module/ged/parameters/ged_smart_boost", 0);
                appendWrite(sb, "/sys/module/mtk_fpsgo/parameters/rescue_percent", 15);
                appendWrite(sb, "/sys/module/mtk_fpsgo/parameters/boost_affinity", 0);
                break;
            case 2:
                appendWrite(sb, "/sys/kernel/ged/hal/gpu_boost_level", 1);
                appendWrite(sb, "/sys/module/ged/parameters/ged_smart_boost", 1);
                appendWrite(sb, "/sys/module/mtk_fpsgo/parameters/rescue_percent", 35);
                appendWrite(sb, "/sys/module/mtk_fpsgo/parameters/boost_affinity", 0);
                break;
            case 3:
                appendWrite(sb, "/sys/kernel/ged/hal/gpu_boost_level", 2);
                appendWrite(sb, "/sys/module/ged/parameters/ged_smart_boost", 1);
                appendWrite(sb, "/sys/module/mtk_fpsgo/parameters/perfmgr_enable", 1);
                appendWrite(sb, "/sys/module/mtk_fpsgo/parameters/rescue_percent", 60);
                appendWrite(sb, "/sys/module/mtk_fpsgo/parameters/boost_affinity", 1);
                appendWrite(sb, "/sys/kernel/fpsgo/common/fpsgo_enable", 1);
                break;
            case 4:
                appendWrite(sb, "/sys/kernel/ged/hal/gpu_boost_level", 3);
                appendWrite(sb, "/sys/module/ged/parameters/ged_smart_boost", 1);
                appendWrite(sb, "/sys/module/mtk_fpsgo/parameters/perfmgr_enable", 1);
                appendWrite(sb, "/sys/module/mtk_fpsgo/parameters/rescue_percent", 85);
                appendWrite(sb, "/sys/module/mtk_fpsgo/parameters/boost_affinity", 1);
                appendWrite(sb, "/sys/kernel/fpsgo/common/fpsgo_enable", 1);
                break;
            default: // custom (5)
                appendWrite(sb, "/sys/kernel/ged/hal/gpu_boost_level", gpuLvl);
                appendWrite(sb, "/sys/module/ged/parameters/ged_smart_boost", 1);
                appendWrite(sb, "/sys/module/mtk_fpsgo/parameters/perfmgr_enable", 1);
                if (gpuLvl >= 2) {
                    appendWrite(sb, "/sys/module/mtk_fpsgo/parameters/rescue_percent", 65);
                    appendWrite(sb, "/sys/module/mtk_fpsgo/parameters/boost_affinity", 1);
                } else {
                    appendWrite(sb, "/sys/module/mtk_fpsgo/parameters/rescue_percent", 35);
                    appendWrite(sb, "/sys/module/mtk_fpsgo/parameters/boost_affinity", 0);
                }
                break;
        }
    }

    public static void applyUnleashMode(Context ctx, KlimtConfig c, boolean enable) {
        SharedPreferences sp = KlimtConfig.prefs(ctx);
        StringBuilder sb = new StringBuilder();
        if (enable) {
            if (!sp.contains("unleash_saved_flag")) {
                RootShell.Result r = RootShell.exec(
                    "echo \"P=$(settings get system peak_refresh_rate 2>/dev/null)\"; "
                        + "echo \"M=$(settings get system min_refresh_rate 2>/dev/null)\"; "
                        + "echo \"U=$(settings get secure user_refresh_rate 2>/dev/null)\"; "
                        + "echo \"I=$(settings get secure miui_refresh_rate 2>/dev/null)\""
                );
                SharedPreferences.Editor ed = sp.edit().putBoolean("unleash_saved_flag", true);
                for (String ln : r.output.split("\n")) {
                    if (ln.startsWith("P=")) ed.putString("saved_peak_hz", ln.substring(2));
                    else if (ln.startsWith("M=")) ed.putString("saved_min_hz", ln.substring(2));
                    else if (ln.startsWith("U=")) ed.putString("saved_user_hz", ln.substring(2));
                    else if (ln.startsWith("I=")) ed.putString("saved_miui_hz", ln.substring(2));
                }
                ed.apply();
            }

            int tlim = Math.max(c.thermalLimitC, 54);
            appendWrite(sb, PERF_DIR + "/thermal_limit_c", tlim);
            appendWrite(sb, PERF_DIR + "/unleash_mode", 1);
            sb.append("settings put system POWER_PERFORMANCE_MODE_OPEN 1 >/dev/null 2>&1\n");
            sb.append("settings put system POWER_BALANCED_MODE_OPEN 0 >/dev/null 2>&1\n");
            appendWrite(sb, "/sys/kernel/thermal/max_ttj", "MAX_TTJ 103000 97000 95000");
            appendWrite(sb, "/sys/kernel/thermal/ttj", "TTJ 103000 97000 95000");
            appendWrite(sb, "/proc/ppb/peak_power_mode", "mode 2");
            appendWrite(sb, "/proc/ppb/ppb_stop", "stop 1");
            appendWrite(sb, "/sys/class/thermal/cooling_device2/cur_state", 0);
            appendWrite(sb, "/sys/class/thermal/cooling_device3/cur_state", 0);
            for (int i = 6; i <= 13; i++) {
                appendWrite(sb, "/sys/class/thermal/cooling_device" + i + "/cur_state", 0);
            }
            int[] lims = {2, 3, 4, 5, 7, 8, 9, 10};
            for (int lim : lims) {
                appendWrite(sb, "/proc/gpufreqv2/limit_table", "switch " + lim + " 0 1");
            }
            appendWrite(sb, "/proc/gpufreqv2/mfgsys_config", "gpm3 disable");
            appendWrite(sb, "/sys/kernel/thermal/sports_mode", 1);
            appendWrite(sb, "/sys/kernel/ged/hal/dcs_mode", 0);
            appendWrite(sb, "/sys/kernel/ged/hal/custom_upbound_gpu_freq", 0);
            appendWrite(sb, "/sys/kernel/ged/hal/gpu_boost_level", 3);
            appendWrite(sb, "/sys/module/ged/parameters/ged_smart_boost", 1);
            appendWrite(sb, "/sys/module/ged/parameters/boost_gpu_enable", 1);
            appendWrite(sb, "/sys/class/devfreq/48000000.mali/max_freq", 1612000000);
            appendWrite(sb, "/dev/cpuctl/top-app/cpu.uclamp.min", "100.00");
            appendWrite(sb, "/dev/cpuctl/top-app/cpu.uclamp.latency_sensitive", 1);
            appendWrite(sb, "/dev/cpuctl/foreground/cpu.uclamp.min", "100.00");
            appendWrite(sb, "/dev/cpuctl/foreground/cpu.uclamp.latency_sensitive", 1);
            for (int cpu : new int[]{0, 4, 7}) {
                appendWrite(sb, "/sys/devices/system/cpu/cpu" + cpu + "/core_ctl/enable", 0);
            }
            appendWrite(sb, "/sys/devices/system/cpu/cpu0/core_ctl/min_cpus", 4);
            appendWrite(sb, "/sys/devices/system/cpu/cpu4/core_ctl/min_cpus", 3);
            appendWrite(sb, "/sys/devices/system/cpu/cpu7/core_ctl/min_cpus", 1);
            for (int pol : new int[]{0, 4, 7}) {
                appendWrite(sb, "/sys/devices/system/cpu/cpufreq/policy" + pol + "/scaling_governor", "sugov_ext");
                appendWrite(sb, "/sys/devices/system/cpu/cpufreq/policy" + pol + "/sugov_ext/up_rate_limit_us", 0);
                appendWrite(sb, "/sys/devices/system/cpu/cpufreq/policy" + pol + "/sugov_ext/down_rate_limit_us", 40000);
            }
            appendWrite(sb, "/sys/class/devfreq/mtk-dvfsrc-devfreq/min_freq", 8528000000L);
            appendWrite(sb, "/sys/class/devfreq/16810000.ufshci/governor", "performance");
            appendWrite(sb, "/sys/devices/platform/soc/16810000.ufshci/clkscale_enable", 0);
            appendWrite(sb, "/sys/devices/platform/soc/16810000.ufshci/clkgate_enable", 0);
            appendWrite(sb, "/sys/devices/platform/soc/16810000.ufshci/auto_hibern8", 0);
            appendWrite(sb, "/sys/devices/platform/soc/16810000.ufshci/wb_on", 1);
            sb.append("settings put system peak_refresh_rate 144.0 >/dev/null 2>&1\n");
            sb.append("settings put system min_refresh_rate 144.0 >/dev/null 2>&1\n");
            sb.append("settings put secure user_refresh_rate 144 >/dev/null 2>&1\n");
            sb.append("settings put secure miui_refresh_rate 144 >/dev/null 2>&1\n");
            sb.append("cmd display set-user-preferred-display-mode 1280 2772 144.00002 0 >/dev/null 2>&1\n");
            sb.append("service call SurfaceFlinger 1035 i32 1 >/dev/null 2>&1\n");
        } else {
            appendWrite(sb, PERF_DIR + "/unleash_mode", 0);
            appendWrite(sb, PERF_DIR + "/thermal_limit_c", c.thermalLimitC);
            appendWrite(sb, "/sys/kernel/thermal/max_ttj", "MAX_TTJ 95000 95000 95000");
            appendWrite(sb, "/sys/kernel/thermal/ttj", "TTJ 777777777 666666666 666666666");
            for (int cpu = 0; cpu < 8; cpu++) {
                for (int st = 1; st <= 4; st++) {
                    appendWrite(sb, "/sys/devices/system/cpu/cpu" + cpu + "/cpuidle/state" + st + "/disable", 0);
                }
            }
            appendWrite(sb, "/sys/class/devfreq/mtk-dvfsrc-devfreq/min_freq", 754000000L);
            appendWrite(sb, "/sys/class/devfreq/16810000.ufshci/governor", "simple_ondemand");
            appendWrite(sb, "/sys/devices/platform/soc/16810000.ufshci/clkscale_enable", 1);
            appendWrite(sb, "/sys/devices/platform/soc/16810000.ufshci/clkgate_enable", 1);
            appendWrite(sb, "/sys/devices/platform/soc/16810000.ufshci/auto_hibern8", 1000);

            if (sp.contains("unleash_saved_flag")) {
                appendRestoreSetting(sb, "system", "peak_refresh_rate", sp.getString("saved_peak_hz", ""));
                appendRestoreSetting(sb, "system", "min_refresh_rate", sp.getString("saved_min_hz", ""));
                appendRestoreSetting(sb, "secure", "user_refresh_rate", sp.getString("saved_user_hz", ""));
                appendRestoreSetting(sb, "secure", "miui_refresh_rate", sp.getString("saved_miui_hz", ""));
                sp.edit().remove("unleash_saved_flag")
                    .remove("saved_peak_hz").remove("saved_min_hz")
                    .remove("saved_user_hz").remove("saved_miui_hz").apply();
            }
            sb.append("cmd display clear-user-preferred-display-mode 0 >/dev/null 2>&1\n");
            sb.append("service call SurfaceFlinger 1035 i32 -1 >/dev/null 2>&1\n");
            for (int pol : new int[]{0, 4, 7}) {
                appendWrite(sb, "/sys/devices/system/cpu/cpufreq/policy" + pol + "/scaling_governor", "sugov_ext");
                appendWrite(sb, "/sys/devices/system/cpu/cpufreq/policy" + pol + "/sugov_ext/up_rate_limit_us", 10);
                appendWrite(sb, "/sys/devices/system/cpu/cpufreq/policy" + pol + "/sugov_ext/down_rate_limit_us", 10);
            }
            appendWrite(sb, "/dev/cpuctl/top-app/cpu.uclamp.min", "0.00");
            appendWrite(sb, "/dev/cpuctl/top-app/cpu.uclamp.latency_sensitive", 0);
            appendWrite(sb, "/dev/cpuctl/foreground/cpu.uclamp.min", "0.00");
            appendWrite(sb, "/dev/cpuctl/foreground/cpu.uclamp.latency_sensitive", 0);
            appendWrite(sb, "/sys/devices/system/cpu/cpu0/core_ctl/min_cpus", 4);
            appendWrite(sb, "/sys/devices/system/cpu/cpu4/core_ctl/min_cpus", 3);
            appendWrite(sb, "/sys/devices/system/cpu/cpu7/core_ctl/min_cpus", 0);
            for (int cpu : new int[]{0, 4, 7}) {
                appendWrite(sb, "/sys/devices/system/cpu/cpu" + cpu + "/core_ctl/enable", 1);
            }
            appendWrite(sb, "/proc/gpufreqv2/mfgsys_config", "gpm3 enable");
            int[] lims = {2, 3, 4, 5, 7, 8, 9, 10};
            for (int lim : lims) {
                appendWrite(sb, "/proc/gpufreqv2/limit_table", "switch " + lim + " 1 1");
            }
            appendWrite(sb, "/sys/kernel/ged/hal/dcs_mode", 64);
            appendWrite(sb, "/sys/kernel/ged/hal/custom_boost_gpu_freq", 51);
            appendWrite(sb, "/sys/module/ged/parameters/boost_gpu_enable", 0);
            appendWrite(sb, "/sys/module/ged/parameters/gpu_bottom_freq", 338000);
            appendWrite(sb, "/sys/kernel/thermal/sports_mode", 0);
            appendWrite(sb, "/proc/ppb/ppb_stop", "stop 0");
            appendWrite(sb, "/proc/ppb/peak_power_mode", "mode 12");
            appendWrite(sb, "/sys/class/thermal/thermal_message/sconfig", 0);
            sb.append("settings put system POWER_PERFORMANCE_MODE_OPEN 0 >/dev/null 2>&1\n");
            sb.append("settings put system POWER_BALANCED_MODE_OPEN 1 >/dev/null 2>&1\n");
            appendPerfSysfs(sb, c);
            appendVendorTuning(sb, c.perfProfile, c.gpuBoostLevel, c.uclampMinBoost);
        }
        RootShell.execBatch(sb.toString(), 8000L);
    }

    // Returns null on success, or error key ("boot_cpu_protected", "min_cores_guard", "write_failed")
    public static String toggleCore(int core, boolean online) {
        if (core == 0) return "boot_cpu_protected";
        if (core < 1 || core > 7) return "invalid_core";
        if (!online) {
            RootShell.Result cntRes = RootShell.exec(
                "n=0; for c in 0 1 2 3 4 5 6 7; do [ \"$(cat /sys/devices/system/cpu/cpu${c}/online 2>/dev/null)\" = \"1\" ] && n=$((n+1)); done; echo $n",
                2500L
            );
            int onCount = parseInt(cntRes.output, 8);
            if (onCount <= 2) return "min_cores_guard";
        }
        int root = core >= 7 ? 7 : (core >= 4 ? 4 : 0);
        StringBuilder sb = new StringBuilder();
        appendWrite(sb, "/sys/devices/system/cpu/cpu" + root + "/core_ctl/enable", 0);
        appendWrite(sb, "/sys/devices/system/cpu/cpu" + core + "/online", online ? 1 : 0);
        RootShell.Result r = RootShell.execBatch(sb.toString(), 3000L);
        return r.ok() ? null : "write_failed";
    }

    public static void restoreAllCores() {
        StringBuilder sb = new StringBuilder();
        for (int c = 1; c < 8; c++) {
            appendWrite(sb, "/sys/devices/system/cpu/cpu" + c + "/online", 1);
        }
        appendWrite(sb, "/sys/devices/system/cpu/cpu0/core_ctl/max_cpus", 4);
        appendWrite(sb, "/sys/devices/system/cpu/cpu4/core_ctl/max_cpus", 3);
        appendWrite(sb, "/sys/devices/system/cpu/cpu7/core_ctl/max_cpus", 1);
        for (int r : new int[]{0, 4, 7}) {
            appendWrite(sb, "/sys/devices/system/cpu/cpu" + r + "/core_ctl/enable", 1);
        }
        RootShell.execBatch(sb.toString());
    }

    public static void applyGameProfile(KlimtConfig c, boolean enter) {
        StringBuilder sb = new StringBuilder();
        if (enter) {
            if (c.autoGameProfile == 5) {
                KlimtConfig.PerfProfile cp = c.findCustomProfile(c.autoGameCustomId);
                if (cp != null) {
                    appendWrite(sb, PERF_DIR + "/cluster0_max_khz", cp.c0Khz);
                    appendWrite(sb, PERF_DIR + "/cluster4_max_khz", cp.c4Khz);
                    appendWrite(sb, PERF_DIR + "/cluster7_max_khz", cp.c7Khz);
                    appendWrite(sb, PERF_DIR + "/thermal_limit_c", cp.thermalLimitC);
                    appendWrite(sb, PERF_DIR + "/uclamp_min_boost", cp.uclampMinBoost);
                    appendWrite(sb, PERF_DIR + "/cpu_unlock_enable", cp.cpuUnlock);
                    appendVendorTuning(sb, 5, cp.gpuBoostLevel, cp.uclampMinBoost);
                }
            } else if (c.autoGameProfile >= 1 && c.autoGameProfile <= 4) {
                int ug = c.autoGameProfile == 4 ? 256 : 128;
                appendVendorTuning(sb, c.autoGameProfile, c.gpuBoostLevel, ug);
            }
            appendWrite(sb, PERF_DIR + "/auto_profile", c.autoGameProfile);
        } else {
            appendWrite(sb, PERF_DIR + "/auto_profile", 0);
            appendPerfSysfs(sb, c);
            appendVendorTuning(sb, c.perfProfile, c.gpuBoostLevel, c.uclampMinBoost);
        }
        RootShell.execBatch(sb.toString());
    }

    public static void setBypassAutoActive(boolean active) {
        RootShell.writeNode(CHG_DIR + "/bypass_auto_active", active ? "1" : "0");
    }

    public static String collectDiagnostics(Context ctx) {
        CapabilityManager.Status st = CapabilityManager.getCached();
        KlimtConfig c = KlimtConfig.load(ctx);
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        StringBuilder sb = new StringBuilder();
        sb.append("=== KlimtX Diagnostics ===\n");
        sb.append("date: ").append(sdf.format(new Date())).append('\n');
        sb.append("device: ").append(st.deviceName).append('\n');
        sb.append("os: ").append(st.osInfo).append('\n');
        sb.append("kernel: ").append(st.kernelName).append('\n');
        sb.append("root: ").append(st.hasRoot).append('\n');
        sb.append("lsposed: ").append(st.lsposedActive).append('\n');
        sb.append("aureum_kernel: ").append(st.aureumKernel).append('\n');
        sb.append("lsposed_scopes: ").append(st.lsposedScopes).append('\n');
        sb.append("profile: ").append(c.perfProfile).append(" unleash=").append(c.unleashMode)
            .append(" bypass=").append(c.bypassEnable).append(" limit=").append(c.chargeLimitEnable)
            .append(" unlock=").append(c.unlockChargerEnable).append('\n');
        sb.append("games_count: ").append(c.gameList.size()).append('\n');
        if (st.hasRoot) {
            RootShell.Result r = RootShell.exec(
                "echo '--- chg/state ---'; cat " + CHG_DIR + "/state 2>/dev/null || echo '(missing)'; "
                    + "echo '--- perf/state ---'; cat " + PERF_DIR + "/state 2>/dev/null || echo '(missing)'; "
                    + "echo '--- dmesg klimt ---'; dmesg 2>/dev/null | grep -i klimt | tail -n 30 || echo '(unavailable)'",
                4000L
            );
            sb.append('\n').append(r.output);
        }
        return sb.toString();
    }

    private static void appendWrite(StringBuilder sb, String path, Object val) {
        String s = String.valueOf(val).replace("'", "'\\''");
        sb.append("[ -e '").append(path).append("' ] && printf '%s\\n' '").append(s).append("' > '").append(path).append("'\n");
    }

    private static void appendRestoreSetting(StringBuilder sb, String ns, String key, String val) {
        if (val != null && !val.isEmpty() && !"null".equals(val)) {
            sb.append("settings put ").append(ns).append(' ').append(key).append(' ').append(val).append(" >/dev/null 2>&1\n");
        } else {
            sb.append("settings delete ").append(ns).append(' ').append(key).append(" >/dev/null 2>&1\n");
        }
    }

    private static String statusName(int st) {
        switch (st) {
            case BatteryManager.BATTERY_STATUS_CHARGING: return "Charging";
            case BatteryManager.BATTERY_STATUS_DISCHARGING: return "Discharging";
            case BatteryManager.BATTERY_STATUS_FULL: return "Full";
            case BatteryManager.BATTERY_STATUS_NOT_CHARGING: return "Not charging";
            default: return "Unknown";
        }
    }

    public static int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Throwable t) {
            return def;
        }
    }

    public static long parseLong(String s, long def) {
        try {
            return Long.parseLong(s.trim());
        } catch (Throwable t) {
            return def;
        }
    }

    public static int parseKvInt(String kv, String key, int def) {
        String v = parseKvStr(kv, key, "");
        return v.isEmpty() ? def : parseInt(v, def);
    }

    public static String parseKvStr(String kv, String key, String def) {
        if (kv == null || kv.isEmpty()) return def;
        String needle = key + "=";
        String[] toks = kv.split("[\\s,;]+");
        for (String t : toks) {
            if (t.startsWith(needle)) return t.substring(needle.length());
        }
        return def;
    }
}
