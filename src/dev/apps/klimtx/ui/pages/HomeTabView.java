package dev.apps.klimtx.ui.pages;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import dev.apps.klimtx.core.CapabilityManager;
import dev.apps.klimtx.core.KernelController;
import dev.apps.klimtx.core.KlimtConfig;
import dev.apps.klimtx.service.GameWatcherService;
import dev.apps.klimtx.ui.Strings;
import dev.apps.klimtx.ui.ThemeState;
import dev.apps.klimtx.ui.components.CoreGridView;
import dev.apps.klimtx.ui.components.GlassCardView;
import dev.apps.klimtx.ui.components.TempChartView;
import dev.apps.klimtx.ui.components.UiKit;
import java.util.Locale;

public class HomeTabView extends LinearLayout {
    public interface Host {
        KlimtConfig getConfig();
        boolean isGameBypassActive();
        int getGameProfileActive();
        String getGameCustomIdActive();
        boolean isPendingBypassEdit();
        boolean isPendingProfileEdit();
        void onToggleBypass();
        void onToggleUnlockCharger();
        void onSelectProfile(KlimtConfig.PerfProfile p);
        void onToggleCore(int coreId, boolean nextOnline);
        void onOpenCharging();
        void onOpenGames();
        void onShowStatusDetails();
    }

    private final Host mHost;
    private final TextView mDeviceTitle;
    private final TextView mKernelSub;
    private final LinearLayout mStatusRow;
    private final LinearLayout mQuickSection;
    private TextView mBypassTileState;
    private LinearLayout mBypassTile;
    private TextView mUnlockTileState;
    private LinearLayout mUnlockTile;
    private final LinearLayout mProfileStrip;

    private final TextView mChargeModePill;
    private final TextView[] mStatSoc = new TextView[1];
    private final TextView[] mStatPower = new TextView[1];
    private final TextView[] mStatCurr = new TextView[1];
    private final TextView[] mStatVolt = new TextView[1];
    private final TextView[] mStatBattTemp = new TextView[1];
    private final TextView[] mStatUsb = new TextView[1];

    private final TextView mTierPill;
    private final TempChartView mTempChart;

    private final TextView mClockSub;
    private final TextView mClockModePill;
    private final CoreGridView mCoreGrid;

    private final GlassCardView mGameBannerCard;
    private final TextView mGameBannerText;

    public HomeTabView(Context ctx, Host host) {
        super(ctx);
        mHost = host;
        setOrientation(LinearLayout.VERTICAL);

        int gap = UiKit.dp(ctx, 12);

        // Box 1: Device + Kernel + Root/LSPosed/Aureum Status + Quick Actions
        GlassCardView box1 = new GlassCardView(ctx);
        mDeviceTitle = new TextView(ctx);
        mDeviceTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        mDeviceTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        mDeviceTitle.setTextColor(ThemeState.textPrimary());
        box1.addBodyView(mDeviceTitle);

        mKernelSub = new TextView(ctx);
        mKernelSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        mKernelSub.setTypeface(Typeface.MONOSPACE, Typeface.NORMAL);
        mKernelSub.setTextColor(ThemeState.textMuted());
        LayoutParams kLp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        kLp.topMargin = UiKit.dp(ctx, 2);
        box1.addBodyView(mKernelSub, kLp);

        mStatusRow = new LinearLayout(ctx);
        mStatusRow.setOrientation(LinearLayout.HORIZONTAL);
        mStatusRow.setGravity(Gravity.CENTER_VERTICAL);
        mStatusRow.setOnClickListener(v -> {
            ThemeState.hapticTap(v);
            mHost.onShowStatusDetails();
        });
        LayoutParams srLp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srLp.topMargin = UiKit.dp(ctx, 10);
        box1.addBodyView(mStatusRow, srLp);

        // Conditional Quick Actions (shown only when Root + Aureum Kernel)
        mQuickSection = new LinearLayout(ctx);
        mQuickSection.setOrientation(LinearLayout.VERTICAL);
        mQuickSection.setVisibility(View.GONE);
        LayoutParams qsLp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qsLp.topMargin = UiKit.dp(ctx, 12);

        LinearLayout quickRow = UiKit.makeRow(ctx);
        mBypassTile = makeQuickTile(ctx, Strings.quickBypass(), Strings.off(), v -> mHost.onToggleBypass(), true);
        mUnlockTile = makeQuickTile(ctx, Strings.quickUnlock(), Strings.off(), v -> mHost.onToggleUnlockCharger(), false);
        LayoutParams q1 = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        q1.rightMargin = UiKit.dp(ctx, 8);
        quickRow.addView(mBypassTile, q1);
        quickRow.addView(mUnlockTile, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mQuickSection.addView(quickRow);

        HorizontalScrollView hsv = new HorizontalScrollView(ctx);
        hsv.setHorizontalScrollBarEnabled(false);
        mProfileStrip = new LinearLayout(ctx);
        mProfileStrip.setOrientation(LinearLayout.HORIZONTAL);
        hsv.addView(mProfileStrip);
        LayoutParams pslp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pslp.topMargin = UiKit.dp(ctx, 10);
        mQuickSection.addView(hsv, pslp);

        box1.addBodyView(mQuickSection, qsLp);
        addCard(box1, 0);

        // Box 2: Battery Info
        GlassCardView box2 = new GlassCardView(ctx);
        LinearLayout bHead = UiKit.makeRow(ctx);
        bHead.addView(UiKit.makeTitle(ctx, Strings.batteryTitle()),
            new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mChargeModePill = UiKit.makePill(ctx, Strings.modeStock(), ThemeState.textSecondary(), ThemeState.surfaceChip());
        mChargeModePill.setOnClickListener(v -> {
            ThemeState.hapticTap(v);
            mHost.onOpenCharging();
        });
        bHead.addView(mChargeModePill);
        box2.addBodyView(bHead);

        addStatRow(ctx, box2, Strings.statSoc(), "--%", mStatSoc, Strings.statPower(), "-- W", mStatPower, UiKit.dp(ctx, 10));
        addStatRow(ctx, box2, Strings.statCurrent(), "0 mA", mStatCurr, Strings.statVoltage(), "-- V", mStatVolt, UiKit.dp(ctx, 8));
        addStatRow(ctx, box2, Strings.statBattTemp(), "-- °C", mStatBattTemp, Strings.statUsb(), "--", mStatUsb, UiKit.dp(ctx, 8));
        addCard(box2, gap);

        // Box 3: Temperature Chart
        GlassCardView box3 = new GlassCardView(ctx);
        LinearLayout tHead = UiKit.makeRow(ctx);
        LinearLayout tLeft = new LinearLayout(ctx);
        tLeft.setOrientation(LinearLayout.VERTICAL);
        tLeft.addView(UiKit.makeTitle(ctx, Strings.tempTitle()));
        tLeft.addView(UiKit.makeDesc(ctx, Strings.tempSub(host.getConfig().pollMs / 1000)));
        tHead.addView(tLeft, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mTierPill = UiKit.makePill(ctx, Strings.tier(0), ThemeState.textSecondary(), ThemeState.surfaceChip());
        tHead.addView(mTierPill);
        box3.addBodyView(tHead);

        mTempChart = new TempChartView(ctx);
        LayoutParams tcLp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tcLp.topMargin = UiKit.dp(ctx, 8);
        box3.addBodyView(mTempChart, tcLp);
        addCard(box3, gap);

        // Box 4: CPU / GPU Clocks
        GlassCardView box4 = new GlassCardView(ctx);
        LinearLayout cHead = UiKit.makeRow(ctx);
        LinearLayout cLeft = new LinearLayout(ctx);
        cLeft.setOrientation(LinearLayout.VERTICAL);
        cLeft.addView(UiKit.makeTitle(ctx, Strings.clocksTitle()));
        mClockSub = UiKit.makeDesc(ctx, Strings.clocksSubReadOnly());
        cLeft.addView(mClockSub);
        cHead.addView(cLeft, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mClockModePill = UiKit.makePill(ctx, Strings.readOnly(), ThemeState.textMuted(), ThemeState.surfaceChip());
        cHead.addView(mClockModePill);
        box4.addBodyView(cHead);

        mCoreGrid = new CoreGridView(ctx);
        LayoutParams cgLp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cgLp.topMargin = UiKit.dp(ctx, 10);
        box4.addBodyView(mCoreGrid, cgLp);
        addCard(box4, gap);

        // Game Watcher compact banner
        mGameBannerCard = new GlassCardView(ctx, 18f);
        mGameBannerText = UiKit.makeDesc(ctx, Strings.gameBannerIdle());
        mGameBannerText.setTextColor(ThemeState.textSecondary());
        mGameBannerCard.addBodyView(mGameBannerText);
        mGameBannerCard.setOnClickListener(v -> {
            ThemeState.hapticTap(v);
            mHost.onOpenGames();
        });
        addCard(mGameBannerCard, gap);

        renderCapabilities(CapabilityManager.getCached());
    }

    private void addCard(View v, int topMargin) {
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = topMargin;
        addView(v, lp);
    }

    private void addStatRow(Context ctx, GlassCardView card,
                            String l1, String v1, TextView[] r1,
                            String l2, String v2, TextView[] r2, int topMargin) {
        LinearLayout row = UiKit.makeRow(ctx);
        LinearLayout b1 = UiKit.makeStatBox(ctx, l1, v1, r1);
        LinearLayout b2 = UiKit.makeStatBox(ctx, l2, v2, r2);
        LayoutParams lp1 = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp1.rightMargin = UiKit.dp(ctx, 8);
        row.addView(b1, lp1);
        row.addView(b2, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LayoutParams rlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = topMargin;
        card.addBodyView(row, rlp);
    }

    private LinearLayout makeQuickTile(Context ctx, String title, String stateText,
                                       OnClickListener click, boolean isBypass) {
        LinearLayout tile = new LinearLayout(ctx);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setPadding(UiKit.dp(ctx, 12), UiKit.dp(ctx, 10), UiKit.dp(ctx, 12), UiKit.dp(ctx, 10));
        tile.setBackground(quickTileBg(false, false));
        TextView t = new TextView(ctx);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        t.setTextColor(ThemeState.textPrimary());
        TextView s = new TextView(ctx);
        s.setText(stateText);
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        s.setTextColor(ThemeState.textMuted());
        LayoutParams slp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = UiKit.dp(ctx, 2);
        tile.addView(t);
        tile.addView(s, slp);
        tile.setOnClickListener(v -> {
            ThemeState.hapticTap(v);
            click.onClick(v);
        });
        if (isBypass) mBypassTileState = s;
        else mUnlockTileState = s;
        return tile;
    }

    private GradientDrawable quickTileBg(boolean active, boolean warn) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(UiKit.dp(getContext(), 14));
        if (active) {
            d.setColor(warn ? ThemeState.warnSoft() : ThemeState.accentSoft());
            d.setStroke(UiKit.dp(getContext(), 1), warn ? ThemeState.warn() : ThemeState.accent());
        } else {
            d.setColor(ThemeState.surfaceSubtle());
            d.setStroke(UiKit.dp(getContext(), 1), ThemeState.borderSubtle());
        }
        return d;
    }

    public void renderCapabilities(CapabilityManager.Status cap) {
        Context ctx = getContext();
        mDeviceTitle.setText(cap.deviceName);
        mKernelSub.setText(cap.kernelName);

        mStatusRow.removeAllViews();
        addStatusPill(ctx, cap.hasRoot ? Strings.statusRootOk() : Strings.statusRootNo(), cap.hasRoot);
        addStatusPill(ctx, cap.lsposedActive ? Strings.statusLspOk() : Strings.statusLspNo(), cap.lsposedActive);
        addStatusPill(ctx, cap.aureumKernel ? Strings.statusAureumOk() : Strings.statusAureumNo(), cap.aureumKernel);

        boolean fullCtrl = cap.hasRoot && cap.aureumKernel;
        mQuickSection.setVisibility(fullCtrl ? View.VISIBLE : View.GONE);
        if (fullCtrl) {
            renderQuickControls();
        }

        mCoreGrid.setInteractive(cap.hasRoot, (coreId, nextOnline) -> mHost.onToggleCore(coreId, nextOnline));
        mClockSub.setText(cap.hasRoot ? Strings.clocksSubRoot() : Strings.clocksSubReadOnly());
        mClockModePill.setVisibility(cap.hasRoot ? View.GONE : View.VISIBLE);
    }

    public void renderQuickControls() {
        KlimtConfig cfg = mHost.getConfig();
        boolean gameBp = mHost.isGameBypassActive();
        boolean pendingBp = mHost.isPendingBypassEdit();
        int gameProf = mHost.getGameProfileActive();
        String gameCustomId = mHost.getGameCustomIdActive();
        boolean pendingProf = mHost.isPendingProfileEdit();

        boolean bp = cfg.bypassEnable == 1 || gameBp;
        boolean ul = cfg.unlockChargerEnable == 1;

        if (pendingBp) {
            mBypassTile.setBackground(UiKit.makePendingGlowBg(getContext(), 14f, true));
            String nextTxt = (cfg.bypassEnable == 1 ? Strings.on() : Strings.off()) + " · " + Strings.badgeAfterGame();
            mBypassTileState.setText(nextTxt);
            mBypassTileState.setTextColor(ThemeState.info());
        } else {
            mBypassTile.setBackground(quickTileBg(bp, false));
            if (gameBp) {
                mBypassTileState.setText(Strings.on() + " · " + Strings.badgeGame());
                mBypassTileState.setTextColor(ThemeState.accent());
            } else {
                mBypassTileState.setText(bp ? Strings.on() : Strings.off());
                mBypassTileState.setTextColor(bp ? ThemeState.accent() : ThemeState.textMuted());
            }
        }

        mUnlockTile.setBackground(quickTileBg(ul, true));
        mUnlockTileState.setText(ul ? Strings.on() : Strings.off());
        mUnlockTileState.setTextColor(ul ? ThemeState.warn() : ThemeState.textMuted());

        Context ctx = getContext();
        mProfileStrip.removeAllViews();
        for (final KlimtConfig.PerfProfile p : KlimtConfig.BUILTIN_PROFILES) {
            boolean isGameActive = gameProf > 0 && gameProf == p.builtinId;
            boolean isUserSelected = cfg.perfProfile == p.builtinId;
            boolean showPendingGlow = gameProf > 0 && pendingProf && isUserSelected && !isGameActive;
            String label = Strings.profileName(p.builtinId) + (isGameActive ? " · " + Strings.badgeGame() : "");
            boolean solidActive = gameProf > 0 ? isGameActive : isUserSelected;
            TextView chip = UiKit.makeChip(ctx, label, solidActive, v -> mHost.onSelectProfile(p));
            if (showPendingGlow) {
                chip.setBackground(UiKit.makePendingGlowBg(ctx, 99f, true));
                chip.setTextColor(ThemeState.info());
            }
            LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = UiKit.dp(ctx, 6);
            mProfileStrip.addView(chip, lp);
        }
        for (final KlimtConfig.PerfProfile cp : cfg.customProfiles) {
            boolean isGameActive = gameProf == 5 && cp.id.equals(gameCustomId);
            boolean isUserSelected = cfg.perfProfile == 5 && cp.id.equals(cfg.activeCustomId);
            boolean showPendingGlow = gameProf > 0 && pendingProf && isUserSelected && !isGameActive;
            String label = cp.name + (isGameActive ? " · " + Strings.badgeGame() : "");
            boolean solidActive = gameProf > 0 ? isGameActive : isUserSelected;
            TextView chip = UiKit.makeChip(ctx, label, solidActive, v -> mHost.onSelectProfile(cp));
            if (showPendingGlow) {
                chip.setBackground(UiKit.makePendingGlowBg(ctx, 99f, true));
                chip.setTextColor(ThemeState.info());
            }
            LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = UiKit.dp(ctx, 6);
            mProfileStrip.addView(chip, lp);
        }
    }

    private void addStatusPill(Context ctx, String text, boolean ok) {
        TextView tv = UiKit.makePill(ctx, text,
            ok ? ThemeState.accent() : ThemeState.textMuted(),
            ok ? ThemeState.accentSoft() : ThemeState.surfaceChip());
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = UiKit.dp(ctx, 6);
        mStatusRow.addView(tv, lp);
    }

    public boolean isCoreBusy() {
        return mCoreGrid.isBusy();
    }

    public void setCoreBusy(int coreId) {
        mCoreGrid.setBusyCore(coreId);
    }

    public void clearCoreBusy() {
        mCoreGrid.clearBusyCore();
    }

    public void renderTelemetry(KernelController.TelemetrySnapshot s) {
        long currUa = s.battCurrentUa;
        float voltV = s.battVoltageUv / 1_000_000f;
        int chgMa = currUa < 0 ? Math.round(Math.abs(currUa) / 1000f) : 0;
        int disMa = currUa > 0 ? Math.round(currUa / 1000f) : 0;
        float battW = Math.abs((currUa / 1_000_000f) * voltV);
        boolean usbValid = s.usbOnline && s.usbVoltageMv >= 3000 && s.usbCurrentMa > 0;
        float usbW = usbValid ? (s.usbVoltageMv / 1000f) * (s.usbCurrentMa / 1000f) : 0f;
        float watt = Math.max(battW, usbW);

        mStatSoc[0].setText(s.battCapacity + "%");
        mStatPower[0].setText(String.format(Locale.US, "%.1f W", watt));
        if (chgMa > 0) {
            mStatCurr[0].setText("+" + chgMa + " mA");
            mStatCurr[0].setTextColor(ThemeState.accent());
        } else if (disMa > 0) {
            mStatCurr[0].setText("-" + disMa + " mA");
            mStatCurr[0].setTextColor(disMa > 50 ? ThemeState.warn() : ThemeState.textPrimary());
        } else {
            mStatCurr[0].setText("0 mA");
            mStatCurr[0].setTextColor(ThemeState.textPrimary());
        }
        float battC = s.battTempDeciC / 10f;
        mStatVolt[0].setText(String.format(Locale.US, "%.2f V", voltV));
        mStatBattTemp[0].setText(String.format(Locale.US, "%.1f °C", battC));
        mStatUsb[0].setText(s.usbOnline ? s.usbType : Strings.usbUnplugged());

        updateChargeModePill(s.activeChargeMode);

        float cpuC = (s.cpuTempMc > 0 ? s.cpuTempMc : s.boardTempMc) / 1000f;
        float gpuC = (s.gpuTempMc > 0 ? s.gpuTempMc : s.boardTempMc) / 1000f;
        mTempChart.pushSample(cpuC, gpuC, battC);

        int tier = s.thermalTier;
        mTierPill.setText(Strings.tier(tier));
        int tFg = tier >= 2 ? ThemeState.danger() : (tier == 1 ? ThemeState.warn() : ThemeState.textSecondary());
        int tBg = tier >= 2 ? ThemeState.dangerSoft() : (tier == 1 ? ThemeState.warnSoft() : ThemeState.surfaceChip());
        GradientDrawable tgd = new GradientDrawable();
        tgd.setCornerRadius(UiKit.dp(getContext(), 99));
        tgd.setColor(tBg);
        mTierPill.setBackground(tgd);
        mTierPill.setTextColor(tFg);

        mCoreGrid.update(s);

        if (GameWatcherService.sGameActive) {
            if (GameWatcherService.sGameGraceLeft > 0) {
                mGameBannerText.setText(Strings.gameBannerGrace(GameWatcherService.sGameGraceLeft, GameWatcherService.sGamePkg));
            } else {
                mGameBannerText.setText(Strings.gameBannerActive(GameWatcherService.sGamePkg));
            }
            mGameBannerCard.setAccentTint(ThemeState.accent());
        } else {
            mGameBannerText.setText(Strings.gameBannerIdle());
            mGameBannerCard.clearAccentTint();
        }
    }

    private void updateChargeModePill(String mode) {
        String label;
        int fg = ThemeState.textSecondary();
        int bg = ThemeState.surfaceChip();
        if ("bypass".equals(mode)) {
            label = Strings.modeBypass();
            fg = ThemeState.accent();
            bg = ThemeState.accentSoft();
        } else if ("bypass_low_soc_charge".equals(mode)) {
            label = Strings.modeBypassLow();
            fg = ThemeState.warn();
            bg = ThemeState.warnSoft();
        } else if ("charge_limit".equals(mode)) {
            label = Strings.modeLimit();
            fg = ThemeState.info();
            bg = ThemeState.infoSoft();
        } else if ("unlock".equals(mode)) {
            label = Strings.modeUnlock();
            fg = ThemeState.warn();
            bg = ThemeState.warnSoft();
        } else if ("kernel_missing".equals(mode)) {
            label = Strings.modeMissing();
            fg = ThemeState.danger();
            bg = ThemeState.dangerSoft();
        } else {
            label = Strings.modeStock();
        }
        mChargeModePill.setText(Strings.modePrefix() + label);
        mChargeModePill.setTextColor(fg);
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(UiKit.dp(getContext(), 99));
        gd.setColor(bg);
        mChargeModePill.setBackground(gd);
    }
}
