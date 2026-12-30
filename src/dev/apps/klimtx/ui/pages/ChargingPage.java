package dev.apps.klimtx.ui.pages;

import android.content.Context;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import dev.apps.klimtx.core.KlimtConfig;
import dev.apps.klimtx.ui.Strings;
import dev.apps.klimtx.ui.ThemeState;
import dev.apps.klimtx.ui.components.GlassCardView;
import dev.apps.klimtx.ui.components.UiKit;

public class ChargingPage extends LinearLayout {
    public interface Host {
        KlimtConfig getConfig();
        boolean isGameBypassActive();
        boolean isPendingBypassEdit();
        void onChargingChanged();
        void onGameWatcherConfigChanged();
    }

    public ChargingPage(Context ctx, final Host host) {
        super(ctx);
        setOrientation(LinearLayout.VERTICAL);
        build(ctx, host);
    }

    public void refresh(Context ctx, Host host) {
        build(ctx, host);
    }

    private void build(final Context ctx, final Host host) {
        removeAllViews();
        final KlimtConfig cfg = host.getConfig();
        int gap = UiKit.dp(ctx, 12);

        // Bypass Charging Card
        boolean gameBp = host.isGameBypassActive();
        boolean pendingBp = host.isPendingBypassEdit();
        boolean effectiveBp = cfg.bypassEnable == 1 || gameBp;
        GlassCardView bypassCard = new GlassCardView(ctx);
        if (pendingBp) bypassCard.setAccentTint(ThemeState.info());
        else if (effectiveBp) bypassCard.setAccentTint(ThemeState.accent());
        bypassCard.addBodyView(UiKit.makeSwitchRow(ctx, Strings.bypassTitle(), Strings.bypassDesc(),
            effectiveBp, val -> {
                cfg.bypassEnable = val ? 1 : 0;
                host.onChargingChanged();
                build(ctx, host);
            }));
        if (pendingBp) {
            bypassCard.addBodyView(UiKit.makePill(ctx,
                (cfg.bypassEnable == 1 ? Strings.on() : Strings.off()) + " · " + Strings.badgeAfterGame(),
                ThemeState.info(), ThemeState.infoSoft()), wrapTopLp(ctx, 6));
        } else if (gameBp) {
            bypassCard.addBodyView(UiKit.makePill(ctx,
                Strings.on() + " · " + Strings.badgeGame(),
                ThemeState.accent(), ThemeState.accentSoft()), wrapTopLp(ctx, 6));
        }
        boolean bypassOn = effectiveBp;
        TextView tip = UiKit.makeDesc(ctx, Strings.bypassTip());
        tip.setTextColor(ThemeState.info());
        UiKit.setEnabledTree(tip, bypassOn);
        bypassCard.addBodyView(tip, topLp(ctx, 8));

        LinearLayout guardRow = UiKit.makeSwitchRow(ctx, Strings.bypassGuardTitle(), Strings.bypassGuardDesc(),
            cfg.bypassLowSocGuard == 1, val -> {
                cfg.bypassLowSocGuard = val ? 1 : 0;
                host.onChargingChanged();
            });
        UiKit.setEnabledTree(guardRow, bypassOn);
        bypassCard.addBodyView(guardRow, topLp(ctx, 10));

        LinearLayout autoRow = UiKit.makeSwitchRow(ctx, Strings.bypassAutoTitle(), Strings.bypassAutoDesc(),
            cfg.bypassAutoGame == 1, val -> {
                cfg.bypassAutoGame = val ? 1 : 0;
                host.onGameWatcherConfigChanged();
            });
        UiKit.setEnabledTree(autoRow, bypassOn);
        bypassCard.addBodyView(autoRow, topLp(ctx, 8));
        addView(bypassCard, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Charge Limit Card
        GlassCardView limitCard = new GlassCardView(ctx);
        limitCard.addBodyView(UiKit.makeSwitchRow(ctx, Strings.limitTitle(), Strings.limitDesc(),
            cfg.chargeLimitEnable == 1, val -> {
                cfg.chargeLimitEnable = val ? 1 : 0;
                host.onChargingChanged();
                build(ctx, host);
            }));
        if (cfg.bypassEnable == 1 && cfg.chargeLimitEnable == 1) {
            limitCard.addBodyView(UiKit.makePill(ctx, Strings.overriddenBy(Strings.modeBypass()),
                ThemeState.warn(), ThemeState.warnSoft()), wrapTopLp(ctx, 8));
        }
        boolean limitOn = cfg.chargeLimitEnable == 1;
        LinearLayout limitLevelSlider = UiKit.makeSlider(ctx, Strings.limitLevel(), 20, 90, cfg.chargeLimitLevel, "%",
            (v, commit) -> {
                cfg.chargeLimitLevel = v;
                if (commit) host.onChargingChanged();
            });
        UiKit.setEnabledTree(limitLevelSlider, limitOn);
        limitCard.addBodyView(limitLevelSlider, topLp(ctx, 12));
        LinearLayout limitHystSlider = UiKit.makeSlider(ctx, Strings.limitHyst(), 1, 10, cfg.chargeLimitHysteresis, "%",
            (v, commit) -> {
                cfg.chargeLimitHysteresis = v;
                if (commit) host.onChargingChanged();
            });
        UiKit.setEnabledTree(limitHystSlider, limitOn);
        limitCard.addBodyView(limitHystSlider, topLp(ctx, 10));
        addView(limitCard, topLp(ctx, gap));

        // Unlock Charger Card
        GlassCardView unlockCard = new GlassCardView(ctx);
        if (cfg.unlockChargerEnable == 1) unlockCard.setAccentTint(ThemeState.warn());
        unlockCard.addBodyView(UiKit.makeSwitchRow(ctx, Strings.unlockTitle(), Strings.unlockDesc(),
            cfg.unlockChargerEnable == 1, val -> {
                if (val) {
                    UiKit.showConfirm(ctx, Strings.unlockWarnTitle(),
                        Strings.unlockWarnMsg(cfg.unlockChargerTarget, cfg.unlockChargerMaxTemp),
                        Strings.confirm(), () -> {
                            cfg.unlockChargerEnable = 1;
                            host.onChargingChanged();
                            build(ctx, host);
                        });
                    build(ctx, host);
                } else {
                    cfg.unlockChargerEnable = 0;
                    host.onChargingChanged();
                    build(ctx, host);
                }
            }));
        if ((cfg.bypassEnable == 1 || cfg.chargeLimitEnable == 1) && cfg.unlockChargerEnable == 1) {
            String by = cfg.bypassEnable == 1 ? Strings.modeBypass() : Strings.modeLimit();
            unlockCard.addBodyView(UiKit.makePill(ctx, Strings.overriddenBy(by),
                ThemeState.warn(), ThemeState.warnSoft()), wrapTopLp(ctx, 8));
        }
        boolean unlockOn = cfg.unlockChargerEnable == 1;
        LinearLayout unlockTargetSlider = UiKit.makeSlider(ctx, Strings.unlockTarget(), 50, 100, cfg.unlockChargerTarget, "%",
            (v, commit) -> {
                cfg.unlockChargerTarget = v;
                if (commit) host.onChargingChanged();
            });
        UiKit.setEnabledTree(unlockTargetSlider, unlockOn);
        unlockCard.addBodyView(unlockTargetSlider, topLp(ctx, 12));
        LinearLayout unlockTempSlider = UiKit.makeSlider(ctx, Strings.unlockMaxTemp(), 42, 48, cfg.unlockChargerMaxTemp, "°C",
            (v, commit) -> {
                cfg.unlockChargerMaxTemp = v;
                if (commit) host.onChargingChanged();
            });
        UiKit.setEnabledTree(unlockTempSlider, unlockOn);
        unlockCard.addBodyView(unlockTempSlider, topLp(ctx, 10));
        addView(unlockCard, topLp(ctx, gap));
    }

    private LayoutParams topLp(Context ctx, int topDp) {
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = UiKit.dp(ctx, topDp);
        return lp;
    }

    private LayoutParams wrapTopLp(Context ctx, int topDp) {
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = UiKit.dp(ctx, topDp);
        return lp;
    }
}
