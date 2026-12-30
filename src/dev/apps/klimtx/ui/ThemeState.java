package dev.apps.klimtx.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Build;
import android.view.HapticFeedbackConstants;
import android.view.View;

public final class ThemeState {
    public static volatile boolean sIsLightTheme = false;
    public static volatile boolean sAppHaptics = true;
    private static volatile int sAccent = Color.parseColor("#22C55E");
    private static volatile int sAccentSoft = Color.parseColor("#2E22C55E");

    private ThemeState() {}

    public static void resolve(Context ctx, int themeMode, String accentMode) {
        if (themeMode == 1) {
            sIsLightTheme = false;
        } else if (themeMode == 2) {
            sIsLightTheme = true;
        } else {
            int mask = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            sIsLightTheme = (mask != Configuration.UI_MODE_NIGHT_YES);
        }
        int resolved = resolveAccentColor(ctx, accentMode, sIsLightTheme);
        sAccent = resolved;
        int alpha = sIsLightTheme ? 0x24 : 0x2E;
        sAccentSoft = Color.argb(alpha, Color.red(resolved), Color.green(resolved), Color.blue(resolved));
    }

    public static int resolveAccentColor(Context ctx, String accentMode, boolean light) {
        String mode = accentMode != null ? accentMode : "auto";
        if ("gold".equals(mode)) {
            return light ? Color.parseColor("#B45309") : Color.parseColor("#F59E0B");
        }
        if ("prism".equals(mode)) {
            return light ? Color.parseColor("#7E22CE") : Color.parseColor("#A855F7");
        }
        if ("aurora".equals(mode)) {
            return light ? Color.parseColor("#16A34A") : Color.parseColor("#22C55E");
        }
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                int resId = light ? android.R.color.system_accent1_600 : android.R.color.system_accent1_200;
                return ctx.getColor(resId);
            } catch (Throwable ignored) {}
        }
        return light ? Color.parseColor("#16A34A") : Color.parseColor("#22C55E");
    }

    public static void onButtonPullStart(View v) {
        if (v != null && sAppHaptics) {
            try {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            } catch (Throwable ignored) {}
        }
    }

    public static void onButtonPullEnd(View v) {
        // Subtle release hook used by GlassButton / PillButton
    }

    public static void hapticTap(View v) {
        if (v != null && sAppHaptics) {
            try {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            } catch (Throwable ignored) {}
        }
    }

    // Semantic palette (WCAG >= 4.5:1 on both dark and light glass surfaces)
    public static int bg() {
        return sIsLightTheme ? Color.parseColor("#EEF2F6") : Color.parseColor("#0B1120");
    }

    public static int textPrimary() {
        return sIsLightTheme ? Color.parseColor("#0F172A") : Color.parseColor("#F8FAFC");
    }

    public static int textSecondary() {
        return sIsLightTheme ? Color.parseColor("#334155") : Color.parseColor("#CBD5E1");
    }

    public static int textMuted() {
        return sIsLightTheme ? Color.parseColor("#475569") : Color.parseColor("#94A3B8");
    }

    public static int accent() {
        return sAccent;
    }

    public static int accentSoft() {
        return sAccentSoft;
    }

    public static int warn() {
        return sIsLightTheme ? Color.parseColor("#B45309") : Color.parseColor("#F59E0B");
    }

    public static int warnSoft() {
        return sIsLightTheme ? Color.parseColor("#22D97706") : Color.parseColor("#2BF59E0B");
    }

    public static int danger() {
        return sIsLightTheme ? Color.parseColor("#DC2626") : Color.parseColor("#EF4444");
    }

    public static int dangerSoft() {
        return sIsLightTheme ? Color.parseColor("#22DC2626") : Color.parseColor("#2BEF4444");
    }

    public static int info() {
        return sIsLightTheme ? Color.parseColor("#0369A1") : Color.parseColor("#38BDF8");
    }

    public static int infoSoft() {
        return sIsLightTheme ? Color.parseColor("#200284C7") : Color.parseColor("#2938BDF8");
    }

    public static int surfaceSubtle() {
        return sIsLightTheme ? Color.parseColor("#140F172A") : Color.parseColor("#18FFFFFF");
    }

    public static int surfaceChip() {
        return sIsLightTheme ? Color.parseColor("#1F0F172A") : Color.parseColor("#22FFFFFF");
    }

    public static int borderSubtle() {
        return sIsLightTheme ? Color.parseColor("#280F172A") : Color.parseColor("#2EFFFFFF");
    }

    public static int dialogBg() {
        return sIsLightTheme ? Color.parseColor("#F8FAFC") : Color.parseColor("#131C31");
    }
}
