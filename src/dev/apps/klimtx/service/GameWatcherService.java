package dev.apps.klimtx.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.IBinder;
import dev.apps.klimtx.MainActivity;
import dev.apps.klimtx.R;
import dev.apps.klimtx.core.CapabilityManager;
import dev.apps.klimtx.core.KernelController;
import dev.apps.klimtx.core.KlimtConfig;
import dev.apps.klimtx.core.RootShell;
import dev.apps.klimtx.ui.Strings;

public class GameWatcherService extends Service {
    public static final String CHANNEL_POPUP_ID = "klimtx_game_popup";
    public static final String ACTION_STOP_SESSION = "dev.apps.klimtx.ACTION_STOP_GAME_SESSION";
    private static final int ALERT_NOTIF_ID = 1002;

    private static final String WATCHER_DIR = "/data/adb/klimt_ctrl";
    private static final String WATCHER_SCRIPT = WATCHER_DIR + "/klimtx_watcher.sh";
    private static final String WATCHER_PID = WATCHER_DIR + "/klimtx_watcher.pid";
    private static final String GAME_FILE = WATCHER_DIR + "/gamelist.txt";

    public static volatile boolean sGameActive = false;
    public static volatile String sGamePkg = "";
    public static volatile int sGameGraceLeft = 0;
    public static volatile boolean sGameBypassActive = false;
    public static volatile int sGameProfileActive = 0;
    public static volatile String sGameCustomIdActive = "";

    private static volatile String sSuppressedPkg = "";
    private static volatile boolean sLastBypassAuto = false;
    private static volatile boolean sLastProfApplied = false;

    public static void syncState(final Context ctx) {
        final KlimtConfig cfg = KlimtConfig.load(ctx);
        final CapabilityManager.Status cap = CapabilityManager.getCached();
        if (!cap.hasRoot) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                KlimtConfig.syncToModuleStorage(cfg);
                if (cfg.gameList.isEmpty()) {
                    stopRootWatcher();
                } else {
                    ensureRootWatcher();
                }
            }
        }, "KlimtX-SyncWatcher").start();
    }

    private static void stopRootWatcher() {
        RootShell.exec(
            "if [ -r '" + WATCHER_PID + "' ]; then "
                + "p=$(cat '" + WATCHER_PID + "' 2>/dev/null); "
                + "[ -n \"$p\" ] && kill \"$p\" 2>/dev/null || true; "
                + "rm -f '" + WATCHER_PID + "'; fi",
            2500L
        );
    }

    private static void ensureRootWatcher() {
        String script = ""
            + "#!/system/bin/sh\n"
            + "GAME_FILE=\"" + GAME_FILE + "\"\n"
            + "PID_FILE=\"" + WATCHER_PID + "\"\n"
            + "echo $$ > \"$PID_FILE\"\n"
            + "cur_pkg=\"\"\n"
            + "detect() {\n"
            + "  [ ! -s \"$GAME_FILE\" ] && return 1\n"
            + "  vis=$(dumpsys activity activities 2>/dev/null | grep -E \"mResumedActivity|topResumedActivity|VisibleActivityProcess|Task\\{.*visible=true\" | head -n 40)\n"
            + "  [ -z \"$vis\" ] && vis=$(dumpsys window windows 2>/dev/null | grep -E \"mCurrentFocus|mFocusedApp\" | head -n 10)\n"
            + "  while IFS= read -r pkg; do\n"
            + "    pkg=$(printf '%s' \"$pkg\" | tr -d ' \\r\\t')\n"
            + "    [ -z \"$pkg\" ] && continue\n"
            + "    case \"$vis\" in\n"
            + "      *\"$pkg/\"*|*\" $pkg \"*|*\":$pkg \"*) printf '%s' \"$pkg\"; return 0;;\n"
            + "    esac\n"
            + "  done < \"$GAME_FILE\"\n"
            + "  return 1\n"
            + "}\n"
            + "while true; do\n"
            + "  if [ ! -s \"$GAME_FILE\" ]; then\n"
            + "    [ -n \"$cur_pkg\" ] && am startservice -n dev.apps.klimtx/.service.GameWatcherService --es cmd game_exit --es pkg \"$cur_pkg\" >/dev/null 2>&1 || true\n"
            + "    rm -f \"$PID_FILE\"; exit 0\n"
            + "  fi\n"
            + "  scr=$(cat /sys/class/thermal/thermal_message/screen_state 2>/dev/null || echo 1)\n"
            + "  if [ \"$scr\" = \"0\" ]; then\n"
            + "    if [ -n \"$cur_pkg\" ]; then\n"
            + "      am startservice -n dev.apps.klimtx/.service.GameWatcherService --es cmd game_exit --es pkg \"$cur_pkg\" >/dev/null 2>&1 || true\n"
            + "      cur_pkg=\"\"\n"
            + "    fi\n"
            + "    sleep 4; continue\n"
            + "  fi\n"
            + "  matched=$(detect)\n"
            + "  if [ -n \"$matched\" ] && [ \"$matched\" != \"$cur_pkg\" ]; then\n"
            + "    cur_pkg=\"$matched\"\n"
            + "    am start-foreground-service -n dev.apps.klimtx/.service.GameWatcherService --es cmd game_enter --es pkg \"$matched\" >/dev/null 2>&1 || true\n"
            + "  elif [ -z \"$matched\" ] && [ -n \"$cur_pkg\" ]; then\n"
            + "    old=\"$cur_pkg\"\n"
            + "    cur_pkg=\"\"\n"
            + "    am startservice -n dev.apps.klimtx/.service.GameWatcherService --es cmd game_exit --es pkg \"$old\" >/dev/null 2>&1 || true\n"
            + "  fi\n"
            + "  sleep 1.5\n"
            + "done\n";

        String cmd = "mkdir -p '" + WATCHER_DIR + "'\n"
            + "if [ -r '" + WATCHER_PID + "' ]; then\n"
            + "  old=$(cat '" + WATCHER_PID + "' 2>/dev/null)\n"
            + "  [ -n \"$old\" ] && kill -0 \"$old\" 2>/dev/null && exit 0\n"
            + "fi\n"
            + "cat > '" + WATCHER_SCRIPT + "' <<'KLIMTX_W_EOF'\n"
            + script
            + "KLIMTX_W_EOF\n"
            + "chmod 755 '" + WATCHER_SCRIPT + "'\n"
            + "nohup sh '" + WATCHER_SCRIPT + "' >/dev/null 2>&1 &\n";
        RootShell.execBatch(cmd, 4000L);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        ensureChannel();
        Strings.resolve(KlimtConfig.load(this).langMode);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        String cmd = intent.getStringExtra("cmd");
        final String pkg = intent.getStringExtra("pkg");
        final KlimtConfig cfg = KlimtConfig.load(this);
        Strings.resolve(cfg.langMode);

        if (ACTION_STOP_SESSION.equals(action)) {
            if (!sGamePkg.isEmpty()) sSuppressedPkg = sGamePkg;
            dismissNotification();
            new Thread(new Runnable() {
                @Override
                public void run() {
                    revertKernelModes(cfg);
                    sGameActive = false;
                    sGamePkg = "";
                    sGameGraceLeft = 0;
                    sGameBypassActive = false;
                    sGameProfileActive = 0;
                    sGameCustomIdActive = "";
                    stopSelf();
                }
            }, "KlimtX-StopSession").start();
            return START_NOT_STICKY;
        }

        if ("game_enter".equals(cmd) && pkg != null && !pkg.isEmpty()) {
            if (pkg.equals(sSuppressedPkg)) {
                dismissNotification();
                stopSelf();
                return START_NOT_STICKY;
            }
            sGameActive = true;
            sGamePkg = pkg;
            sGameGraceLeft = 0;

            boolean wantBypass = cfg.bypassAutoGame == 1;
            boolean wantProf = cfg.autoGameProfile > 0 && cfg.unleashMode == 0;
            sGameBypassActive = wantBypass;
            sGameProfileActive = wantProf ? cfg.autoGameProfile : 0;
            sGameCustomIdActive = (wantProf && cfg.autoGameProfile == 5) ? cfg.autoGameCustomId : "";
            String profLabel = resolveProfileLabel(cfg);
            String bypassLabel = wantBypass ? Strings.notifBypassOn() : Strings.notifBypassOff();
            String appName = resolveAppLabel(pkg);
            String body = "Profile: " + profLabel + " · Bypass: " + bypassLabel;

            Notification n = buildGameNotification("KlimtX · " + appName, body, resolveAppIconBitmap(pkg));
            startForeground(ALERT_NOTIF_ID, n);

            final boolean fBypass = wantBypass;
            final boolean fProf = wantProf;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    if (fBypass && !sLastBypassAuto) {
                        KernelController.setBypassAutoActive(true);
                        sLastBypassAuto = true;
                    }
                    if (fProf && !sLastProfApplied) {
                        KernelController.applyGameProfile(cfg, true);
                        sLastProfApplied = true;
                    }
                }
            }, "KlimtX-ApplyGame").start();
            return START_NOT_STICKY;
        }

        if ("game_exit".equals(cmd)) {
            sSuppressedPkg = "";
            sGameActive = false;
            sGamePkg = "";
            sGameGraceLeft = 0;
            sGameBypassActive = false;
            sGameProfileActive = 0;
            sGameCustomIdActive = "";
            dismissNotification();
            new Thread(new Runnable() {
                @Override
                public void run() {
                    revertKernelModes(cfg);
                    stopSelf();
                }
            }, "KlimtX-ExitGame").start();
            return START_NOT_STICKY;
        }

        dismissNotification();
        stopSelf();
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void revertKernelModes(KlimtConfig cfg) {
        if (sLastBypassAuto) {
            KernelController.setBypassAutoActive(false);
            sLastBypassAuto = false;
        }
        if (sLastProfApplied) {
            sLastProfApplied = false;
        }
        // Always apply saved user manual config on game exit so edits made during gameplay take effect
        KernelController.applyCharging(cfg);
        if (cfg.unleashMode == 0) {
            KernelController.applyPerformance(cfg);
        }
    }

    private void dismissNotification() {
        try {
            stopForeground(Service.STOP_FOREGROUND_REMOVE);
        } catch (Throwable ignored) {}
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(ALERT_NOTIF_ID);
        } catch (Throwable ignored) {}
    }

    private Notification buildGameNotification(String title, String text, Bitmap appIcon) {
        Intent open = new Intent(this, MainActivity.class);
        int piFlags = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        PendingIntent pi = PendingIntent.getActivity(this, 2, open, piFlags);

        Intent stopIntent = new Intent(this, GameWatcherService.class);
        stopIntent.setAction(ACTION_STOP_SESSION);
        PendingIntent stopPi = PendingIntent.getService(this, 3, stopIntent, piFlags | PendingIntent.FLAG_UPDATE_CURRENT);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(this, CHANNEL_POPUP_ID)
            : new Notification.Builder(this);
        b.setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(pi)
            .setOngoing(true)
            .setOnlyAlertOnce(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_STATUS)
            .setPriority(Notification.PRIORITY_HIGH)
            .addAction(new Notification.Action.Builder(null, Strings.notifStopAction(), stopPi).build());
        if (appIcon != null) {
            b.setLargeIcon(appIcon);
        }
        Notification n = b.build();
        n.flags |= Notification.FLAG_NO_CLEAR | Notification.FLAG_ONGOING_EVENT;
        return n;
    }

    private String resolveProfileLabel(KlimtConfig cfg) {
        if (cfg.autoGameProfile == 0) return Strings.profileNone();
        if (cfg.autoGameProfile == 5) {
            KlimtConfig.PerfProfile cp = cfg.findCustomProfile(cfg.autoGameCustomId);
            return cp != null ? cp.name : Strings.profileName(5);
        }
        return Strings.profileName(cfg.autoGameProfile);
    }

    private String resolveAppLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            CharSequence cs = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
            if (cs != null && cs.length() > 0) return cs.toString();
        } catch (Throwable ignored) {}
        return pkg;
    }

    private Bitmap resolveAppIconBitmap(String pkg) {
        try {
            Drawable d = getPackageManager().getApplicationIcon(pkg);
            int sz = 128;
            Bitmap bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            d.setBounds(0, 0, sz, sz);
            d.draw(c);
            return bmp;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                NotificationChannel ch = new NotificationChannel(
                    CHANNEL_POPUP_ID, "KlimtX Game Mode", NotificationManager.IMPORTANCE_HIGH);
                ch.setShowBadge(true);
                ch.enableVibration(true);
                ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
                nm.createNotificationChannel(ch);
            }
        }
    }
}
