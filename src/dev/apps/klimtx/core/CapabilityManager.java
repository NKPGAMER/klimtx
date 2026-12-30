package dev.apps.klimtx.core;

import android.os.Build;
import android.system.Os;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class CapabilityManager {
    public static final String SELF_PKG = "dev.apps.klimtx";
    public static final String SYS_KLIMT_ROOT = "/sys/kernel/klimt_ctrl";

    public enum RequirementTag {
        NONE,
        ROOT,
        LSPOSED,
        ALL
    }

    public static final class FeatureRequirement {
        public final RequirementTag tag;
        public final boolean requireAureumKernel;
        public final String[] requiredScopes;

        public FeatureRequirement(RequirementTag tag, boolean requireAureumKernel, String... requiredScopes) {
            this.tag = tag != null ? tag : RequirementTag.NONE;
            this.requireAureumKernel = requireAureumKernel;
            this.requiredScopes = requiredScopes != null ? requiredScopes : new String[0];
        }
    }

    public static final class EvalResult {
        public final boolean allowed;
        public final List<String> missingBadges;

        public EvalResult(boolean allowed, List<String> missingBadges) {
            this.allowed = allowed;
            this.missingBadges = missingBadges;
        }
    }

    public static final class Status {
        public final boolean hasRoot;
        public final boolean lsposedActive;
        public final boolean aureumKernel;
        public final boolean scopeDbReadable;
        public final Set<String> lsposedScopes;
        public final String deviceName;
        public final String kernelName;
        public final String osInfo;

        public Status(boolean hasRoot, boolean lsposedActive, boolean aureumKernel,
                      boolean scopeDbReadable, Set<String> lsposedScopes,
                      String deviceName, String kernelName, String osInfo) {
            this.hasRoot = hasRoot;
            this.lsposedActive = lsposedActive;
            this.aureumKernel = aureumKernel;
            this.scopeDbReadable = scopeDbReadable;
            this.lsposedScopes = lsposedScopes;
            this.deviceName = deviceName;
            this.kernelName = kernelName;
            this.osInfo = osInfo;
        }
    }

    private static volatile Status sCached;

    private CapabilityManager() {}

    // Replaced by dev.apps.klimtx.xposed.HookEntry when LSPosed is active on KlimtX.
    public static boolean isLsposedActive() {
        return false;
    }

    public static Status getCached() {
        Status s = sCached;
        if (s != null) return s;
        return new Status(
            false,
            isLsposedActive(),
            new File(SYS_KLIMT_ROOT).isDirectory(),
            false,
            Collections.<String>emptySet(),
            getDeviceName(),
            getKernelName(),
            getOsInfo()
        );
    }

    public static Status refresh() {
        boolean root = RootShell.hasRoot();
        boolean lsp = isLsposedActive();
        boolean aureum = new File(SYS_KLIMT_ROOT).isDirectory();
        if (!aureum && root) {
            RootShell.Result r = RootShell.exec("[ -d " + SYS_KLIMT_ROOT + " ] && echo 1 || echo 0", 2500L);
            aureum = "1".equals(r.output);
        }

        boolean scopeReadable = false;
        Set<String> scopes = new HashSet<String>();
        if (root) {
            String cmd = "DB=/data/adb/lspd/config/modules_config.db; "
                + "if [ -r \"$DB\" ] && command -v sqlite3 >/dev/null 2>&1; then "
                + "echo OK_DB; "
                + "sqlite3 \"$DB\" \"SELECT s.app_pkg_name FROM scope s JOIN modules m ON s.mid = m.mid WHERE m.module_pkg_name='" + SELF_PKG + "' AND m.enabled=1;\" 2>/dev/null; "
                + "fi";
            RootShell.Result sr = RootShell.exec(cmd, 3000L);
            if (sr.ok() && sr.output.startsWith("OK_DB")) {
                scopeReadable = true;
                String[] lines = sr.output.split("\n");
                for (int i = 1; i < lines.length; i++) {
                    String pkg = lines[i].trim();
                    if (!pkg.isEmpty()) scopes.add(pkg);
                }
            }
        }

        Status s = new Status(
            root,
            lsp,
            aureum,
            scopeReadable,
            Collections.unmodifiableSet(scopes),
            getDeviceName(),
            getKernelName(),
            getOsInfo()
        );
        sCached = s;
        return s;
    }

    public static EvalResult evaluate(FeatureRequirement req) {
        return evaluate(req, getCached());
    }

    public static EvalResult evaluate(FeatureRequirement req, Status s) {
        List<String> missing = new ArrayList<String>();
        if (req == null || req.tag == RequirementTag.NONE) {
            if (req != null && req.requireAureumKernel && !s.aureumKernel) {
                missing.add("AUREUM KERNEL");
            }
            return new EvalResult(missing.isEmpty(), missing);
        }

        boolean needRoot = (req.tag == RequirementTag.ROOT || req.tag == RequirementTag.ALL);
        boolean needLsp = (req.tag == RequirementTag.LSPOSED || req.tag == RequirementTag.ALL);

        if (needRoot && !s.hasRoot) {
            missing.add("ROOT");
        }
        if (needLsp && !s.lsposedActive) {
            missing.add("LSPOSED");
        }
        if (req.requireAureumKernel && !s.aureumKernel) {
            missing.add("AUREUM KERNEL");
        }
        if (needLsp && s.lsposedActive && s.scopeDbReadable && req.requiredScopes.length > 0) {
            for (String sc : req.requiredScopes) {
                if (sc != null && !sc.isEmpty() && !s.lsposedScopes.contains(sc)) {
                    missing.add("SCOPE: " + sc);
                }
            }
        }
        return new EvalResult(missing.isEmpty(), missing);
    }

    public static String getDeviceName() {
        String market = RootShell.getProp("ro.product.marketname", "");
        if (!market.isEmpty()) return market;
        String mkt2 = RootShell.getProp("ro.vendor.oplus.market.name", "");
        if (!mkt2.isEmpty()) return mkt2;
        String model = RootShell.getProp("ro.product.model", "");
        if (!model.isEmpty()) return model;
        return Build.MODEL != null ? Build.MODEL : "Android Device";
    }

    public static String getKernelName() {
        try {
            String rel = Os.uname().release;
            if (rel != null && !rel.trim().isEmpty()) return rel.trim();
        } catch (Throwable ignored) {}
        String proc = RootShell.readFileDirect("/proc/sys/kernel/osrelease", "");
        if (!proc.isEmpty()) return proc;
        return System.getProperty("os.version", "unknown");
    }

    public static String getOsInfo() {
        String miui = RootShell.getProp("ro.mi.os.version.name", "");
        if (!miui.isEmpty()) return "HyperOS " + miui;
        String colorOs = RootShell.getProp("ro.build.version.oplusrom.display", "");
        if (!colorOs.isEmpty()) return "ColorOS " + colorOs;
        String originOs = RootShell.getProp("ro.vivo.os.build.display.id", "");
        if (!originOs.isEmpty()) return originOs;
        return "Android " + Build.VERSION.RELEASE;
    }
}
