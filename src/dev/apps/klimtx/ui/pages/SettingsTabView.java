package dev.apps.klimtx.ui.pages;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import dev.apps.klimtx.R;
import dev.apps.klimtx.core.CapabilityManager;
import dev.apps.klimtx.core.KlimtConfig;
import dev.apps.klimtx.core.RootShell;
import java.io.File;
import java.security.MessageDigest;
import dev.apps.klimtx.ui.Strings;
import dev.apps.klimtx.ui.ThemeState;
import dev.apps.klimtx.ui.components.GlassCardView;
import dev.apps.klimtx.ui.components.UiKit;

public class SettingsTabView extends LinearLayout {
    public static final String SOURCE_URL = "https://github.com/KernelKlimt/OpenKlimt-Manager/";

    public interface Host {
        KlimtConfig getConfig();
        void onThemeChanged(int mode);
        void onAccentChanged(String accentMode);
        void onOpenLanguagePage();
        void onPollRateChanged(int ms);
        void onHapticsChanged(boolean enabled);
        void onRequestDiagnostics();
        void onResetDefaults();
    }

    public SettingsTabView(final Context ctx, final Host host) {
        super(ctx);
        setOrientation(LinearLayout.VERTICAL);
        KlimtConfig cfg = host.getConfig();
        int gap = UiKit.dp(ctx, 12);

        // 1. About Card (TOP)
        GlassCardView aboutCard = new GlassCardView(ctx);
        LinearLayout aHead = UiKit.makeRow(ctx);
        aHead.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(ctx);
        logo.setImageResource(R.drawable.ic_klimtx_logo);
        LayoutParams llp = new LayoutParams(UiKit.dp(ctx, 48), UiKit.dp(ctx, 48));
        llp.rightMargin = UiKit.dp(ctx, 12);
        aHead.addView(logo, llp);

        LinearLayout aMeta = new LinearLayout(ctx);
        aMeta.setOrientation(LinearLayout.VERTICAL);
        TextView appTitle = UiKit.makeTitle(ctx, "KlimtX v1.0.0");
        TextView pkgTv = UiKit.makeDesc(ctx, "dev.apps.klimtx");
        pkgTv.setTypeface(Typeface.MONOSPACE, Typeface.NORMAL);
        TextView maintTv = UiKit.makeDesc(ctx, "Maintainer: ZerionX");
        maintTv.setTextColor(ThemeState.accent());
        maintTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        aMeta.addView(appTitle);
        aMeta.addView(pkgTv);
        aMeta.addView(maintTv);
        aHead.addView(aMeta);
        aboutCard.addBodyView(aHead);

        aboutCard.addBodyView(UiKit.makeDesc(ctx, Strings.aboutDesc()), topLp(ctx, 10));
        CapabilityManager.Status cap = CapabilityManager.getCached();
        TextView env = UiKit.makeDesc(ctx, cap.deviceName + " · " + cap.osInfo + "\n" + cap.kernelName);
        env.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        env.setTypeface(Typeface.MONOSPACE, Typeface.NORMAL);
        aboutCard.addBodyView(env, topLp(ctx, 8));

        // Source (GitHub) link row
        LinearLayout srcRow = UiKit.makeRow(ctx);
        srcRow.setPadding(UiKit.dp(ctx, 12), UiKit.dp(ctx, 10), UiKit.dp(ctx, 12), UiKit.dp(ctx, 10));
        GradientDrawable sgd = new GradientDrawable();
        sgd.setCornerRadius(UiKit.dp(ctx, 12));
        sgd.setColor(ThemeState.surfaceSubtle());
        sgd.setStroke(UiKit.dp(ctx, 1), ThemeState.borderSubtle());
        srcRow.setBackground(sgd);
        LinearLayout srcLeft = new LinearLayout(ctx);
        srcLeft.setOrientation(LinearLayout.VERTICAL);
        TextView srcTitle = new TextView(ctx);
        srcTitle.setText(Strings.sourceLabel());
        srcTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        srcTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        srcTitle.setTextColor(ThemeState.accent());
        TextView srcUrl = UiKit.makeDesc(ctx, SOURCE_URL);
        srcUrl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        srcUrl.setTypeface(Typeface.MONOSPACE, Typeface.NORMAL);
        srcLeft.addView(srcTitle);
        srcLeft.addView(srcUrl);
        srcRow.addView(srcLeft, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView srcArrow = new TextView(ctx);
        srcArrow.setText("↗");
        srcArrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        srcArrow.setTextColor(ThemeState.accent());
        srcRow.addView(srcArrow);
        srcRow.setOnClickListener(v -> {
            ThemeState.hapticTap(v);
            try {
                ctx.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE_URL)));
            } catch (Throwable t) {
                copyToClipboard(ctx, "KlimtX Source", SOURCE_URL);
            }
        });
        aboutCard.addBodyView(srcRow, topLp(ctx, 10));
        addView(aboutCard, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 2. Appearance Card
        GlassCardView appCard = new GlassCardView(ctx);
        appCard.addBodyView(UiKit.makeTitle(ctx, Strings.setAppearance()));

        addLabel(ctx, appCard, Strings.setTheme(), UiKit.dp(ctx, 10));
        LinearLayout themeRow = UiKit.makeRow(ctx);
        addChip(ctx, themeRow, Strings.themeSystem(), cfg.themeMode == 0, v -> host.onThemeChanged(0));
        addChip(ctx, themeRow, Strings.themeDark(), cfg.themeMode == 1, v -> host.onThemeChanged(1));
        addChip(ctx, themeRow, Strings.themeLight(), cfg.themeMode == 2, v -> host.onThemeChanged(2));
        appCard.addBodyView(themeRow, topLp(ctx, 6));

        addLabel(ctx, appCard, Strings.setAccent(), UiKit.dp(ctx, 12));
        HorizontalScrollView accentScroll = new HorizontalScrollView(ctx);
        accentScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout accentRow = UiKit.makeRow(ctx);
        String curAccent = cfg.accentMode != null ? cfg.accentMode : "auto";
        addAccentChip(ctx, accentRow, "auto", Strings.accentAuto(),
            ThemeState.resolveAccentColor(ctx, "auto", ThemeState.sIsLightTheme),
            "auto".equals(curAccent), v -> host.onAccentChanged("auto"));
        addAccentChip(ctx, accentRow, "gold", Strings.accentGold(),
            ThemeState.resolveAccentColor(ctx, "gold", ThemeState.sIsLightTheme),
            "gold".equals(curAccent), v -> host.onAccentChanged("gold"));
        addAccentChip(ctx, accentRow, "prism", Strings.accentPrism(),
            ThemeState.resolveAccentColor(ctx, "prism", ThemeState.sIsLightTheme),
            "prism".equals(curAccent), v -> host.onAccentChanged("prism"));
        addAccentChip(ctx, accentRow, "aurora", Strings.accentAurora(),
            ThemeState.resolveAccentColor(ctx, "aurora", ThemeState.sIsLightTheme),
            "aurora".equals(curAccent), v -> host.onAccentChanged("aurora"));
        accentScroll.addView(accentRow);
        appCard.addBodyView(accentScroll, topLp(ctx, 6));

        // Change Language button -> opens LanguagePage
        LinearLayout langBtn = UiKit.makeRow(ctx);
        langBtn.setPadding(UiKit.dp(ctx, 12), UiKit.dp(ctx, 11), UiKit.dp(ctx, 12), UiKit.dp(ctx, 11));
        GradientDrawable lgd = new GradientDrawable();
        lgd.setCornerRadius(UiKit.dp(ctx, 12));
        lgd.setColor(ThemeState.surfaceSubtle());
        lgd.setStroke(UiKit.dp(ctx, 1), ThemeState.borderSubtle());
        langBtn.setBackground(lgd);
        TextView langTitle = new TextView(ctx);
        langTitle.setText(Strings.changeLanguage());
        langTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        langTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        langTitle.setTextColor(ThemeState.textPrimary());
        langBtn.addView(langTitle, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView langCur = UiKit.makePill(ctx, Strings.currentLangName(cfg.langMode),
            ThemeState.accent(), ThemeState.accentSoft());
        LayoutParams lclp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lclp.rightMargin = UiKit.dp(ctx, 8);
        langBtn.addView(langCur, lclp);
        TextView langChev = new TextView(ctx);
        langChev.setText(">");
        langChev.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        langChev.setTextColor(ThemeState.textMuted());
        langBtn.addView(langChev);
        langBtn.setOnClickListener(v -> {
            ThemeState.hapticTap(v);
            host.onOpenLanguagePage();
        });
        appCard.addBodyView(langBtn, topLp(ctx, 12));

        addLabel(ctx, appCard, Strings.setPollRate(), UiKit.dp(ctx, 12));
        LinearLayout pollRow = UiKit.makeRow(ctx);
        int[] rates = {1000, 2000, 3000, 5000};
        for (int r : rates) {
            final int ms = r;
            addChip(ctx, pollRow, (r / 1000) + "s", cfg.pollMs == r, v -> host.onPollRateChanged(ms));
        }
        appCard.addBodyView(pollRow, topLp(ctx, 6));

        appCard.addBodyView(UiKit.makeSwitchRow(ctx, Strings.setHaptics(), null, cfg.haptics,
            val -> host.onHapticsChanged(val)), topLp(ctx, 12));

        addView(appCard, topLp(ctx, gap));

        // 3. Tools Card
        GlassCardView toolsCard = new GlassCardView(ctx);
        toolsCard.addBodyView(UiKit.makeTitle(ctx, Strings.setTools()));
        LinearLayout toolRow = UiKit.makeRow(ctx);
        TextView diagBtn = UiKit.makeChip(ctx, Strings.exportDiag(), false, v -> host.onRequestDiagnostics());
        TextView resetBtn = UiKit.makeChip(ctx, Strings.resetDefaults(), false,
            v -> UiKit.showConfirm(ctx, Strings.resetDefaults(), Strings.resetConfirmMsg(),
                Strings.confirm(), host::onResetDefaults));
        LayoutParams b1 = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        b1.rightMargin = UiKit.dp(ctx, 8);
        toolRow.addView(diagBtn, b1);
        toolRow.addView(resetBtn);
        toolsCard.addBodyView(toolRow, topLp(ctx, 10));
        addView(toolsCard, topLp(ctx, gap));

        // 4. Auto-detected AirDrop Diagnostics Card (shown only when HyperZen AirDrop backend/app is present)
        if (isAirDropPresent(ctx)) {
            GlassCardView adCard = new GlassCardView(ctx);
            adCard.addBodyView(UiKit.makeTitle(ctx, "AirDrop Diagnostics"));
            adCard.addBodyView(UiKit.makeDesc(ctx, "Log mặc định tắt (kernel / Mosey / Sonar Share)."), topLp(ctx, 4));

            boolean kLog = "1".equals(RootShell.getProp("persist.hyperzen.log.kernel", "0"));
            boolean mLog = "1".equals(RootShell.getProp("persist.hyperzen.log.mosey", "0"));
            boolean sLog = "1".equals(RootShell.getProp("persist.hyperzen.log.share", "0"));

            adCard.addBodyView(UiKit.makeSwitchRow(ctx, "Kernel module log", "wondertap / wlan_drv", kLog,
                val -> new Thread(() -> {
                    String v = val ? "1" : "0";
                    RootShell.exec("setprop persist.hyperzen.log.kernel " + v
                        + "; [ -e /proc/net/wlan/wondertap/log ] && echo " + v + " > /proc/net/wlan/wondertap/log");
                }).start()), topLp(ctx, 8));
            adCard.addBodyView(UiKit.makeSwitchRow(ctx, "Mosey backend log", "com.google.android.mosey", mLog,
                val -> new Thread(() ->
                    RootShell.exec("setprop persist.hyperzen.log.mosey " + (val ? "1" : "0"))).start()), topLp(ctx, 6));
            adCard.addBodyView(UiKit.makeSwitchRow(ctx, "Sonar Share log", "dev.zxa.xenon", sLog,
                val -> new Thread(() ->
                    RootShell.exec("setprop persist.hyperzen.log.share " + (val ? "1" : "0"))).start()), topLp(ctx, 6));
            addView(adCard, topLp(ctx, gap));
        }
    }

    private static boolean hasAirDropKey(Context ctx, String pkg) {
        try {
            @SuppressWarnings("deprecation")
            Signature[] sigs = ctx.getPackageManager().getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures;
            if (sigs == null) return false;
            for (Signature s : sigs) {
                byte[] digest = MessageDigest.getInstance("SHA-256").digest(s.toByteArray());
                StringBuilder sb = new StringBuilder();
                for (byte b : digest) sb.append(String.format("%02x", b));
                String hex = sb.toString();
                if ("a9ef60ff336418bddfd55f4ead6e29ddeee65f9add171b466defe6bec78392f4".equals(hex)
                        || "03bead658562d89f47878f04ce29ff097a58d913efeb4a4d45a44a86a7017fc6".equals(hex)) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static boolean isAirDropPresent(Context ctx) {
        if (new File("/proc/net/wlan/wondertap/arbiter").exists()) return true;
        return hasAirDropKey(ctx, "com.google.android.mosey") || hasAirDropKey(ctx, "dev.zxa.xenon");
    }

    private void addAccentChip(Context ctx, LinearLayout row, String id, String label,
                               int dotColor, boolean active, View.OnClickListener onClick) {
        LinearLayout chip = UiKit.makeRow(ctx);
        chip.setPadding(UiKit.dp(ctx, 11), UiKit.dp(ctx, 7), UiKit.dp(ctx, 13), UiKit.dp(ctx, 7));
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(UiKit.dp(ctx, 99));
        gd.setColor(active ? ThemeState.accent() : ThemeState.surfaceChip());
        gd.setStroke(UiKit.dp(ctx, 1), active ? ThemeState.accent() : ThemeState.borderSubtle());
        chip.setBackground(gd);

        View dot = new View(ctx);
        GradientDrawable dg = new GradientDrawable();
        dg.setShape(GradientDrawable.OVAL);
        dg.setColor(active ? (ThemeState.sIsLightTheme ? Color.WHITE : Color.parseColor("#0F172A")) : dotColor);
        dot.setBackground(dg);
        LayoutParams dlp = new LayoutParams(UiKit.dp(ctx, 10), UiKit.dp(ctx, 10));
        dlp.rightMargin = UiKit.dp(ctx, 6);
        chip.addView(dot, dlp);

        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", active ? Typeface.BOLD : Typeface.NORMAL));
        tv.setTextColor(active ? (ThemeState.sIsLightTheme ? Color.WHITE : Color.parseColor("#0F172A")) : ThemeState.textSecondary());
        chip.addView(tv);

        chip.setOnClickListener(v -> {
            ThemeState.hapticTap(v);
            if (onClick != null) onClick.onClick(v);
        });
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = UiKit.dp(ctx, 8);
        row.addView(chip, lp);
    }

    public static void copyToClipboard(Context ctx, String label, String text) {
        try {
            ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText(label, text));
                Toast.makeText(ctx, Strings.copied(), Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable ignored) {}
    }

    private void addLabel(Context ctx, GlassCardView card, String text, int topMargin) {
        TextView tv = UiKit.makeDesc(ctx, text);
        tv.setTextColor(ThemeState.textSecondary());
        card.addBodyView(tv, topLp(ctx, topMargin));
    }

    private void addChip(Context ctx, LinearLayout row, String text, boolean active, View.OnClickListener l) {
        TextView chip = UiKit.makeChip(ctx, text, active, l);
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = UiKit.dp(ctx, 8);
        row.addView(chip, lp);
    }

    private LayoutParams topLp(Context ctx, int topDp) {
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = UiKit.dp(ctx, topDp);
        return lp;
    }
}
