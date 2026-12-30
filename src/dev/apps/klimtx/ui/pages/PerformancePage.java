package dev.apps.klimtx.ui.pages;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import dev.apps.klimtx.core.KernelController;
import dev.apps.klimtx.core.KlimtConfig;
import dev.apps.klimtx.ui.Strings;
import dev.apps.klimtx.ui.ThemeState;
import dev.apps.klimtx.ui.components.GlassCardView;
import dev.apps.klimtx.ui.components.UiKit;

public class PerformancePage extends LinearLayout {
    public interface Host {
        KlimtConfig getConfig();
        int getGameProfileActive();
        String getGameCustomIdActive();
        boolean isPendingProfileEdit();
        KernelController.TelemetrySnapshot getLastSnapshot();
        void onApplyProfile(KlimtConfig.PerfProfile p);
        void onUnleashChanged(boolean enabled);
        void onProfilesModified();
    }

    private final Host mHost;
    private TextView mEffCapPill;

    public PerformancePage(Context ctx, Host host) {
        super(ctx);
        mHost = host;
        setOrientation(LinearLayout.VERTICAL);
        build(ctx);
    }

    public void refresh(Context ctx) {
        build(ctx);
    }

    private void build(final Context ctx) {
        removeAllViews();
        final KlimtConfig cfg = mHost.getConfig();
        int gap = UiKit.dp(ctx, 12);

        // Unleash Mode v7 Card
        GlassCardView unleashCard = new GlassCardView(ctx);
        if (cfg.unleashMode == 1) unleashCard.setAccentTint(ThemeState.warn());
        unleashCard.addBodyView(UiKit.makeSwitchRow(ctx, Strings.unleashTitle(), Strings.unleashDesc(),
            cfg.unleashMode == 1, val -> {
                if (val) {
                    UiKit.showConfirm(ctx, Strings.unleashWarnTitle(), Strings.unleashWarnMsg(),
                        Strings.confirm(), () -> {
                            cfg.unleashMode = 1;
                            mHost.onUnleashChanged(true);
                            build(ctx);
                        });
                    build(ctx);
                } else {
                    cfg.unleashMode = 0;
                    mHost.onUnleashChanged(false);
                    build(ctx);
                }
            }));
        TextView warnTv = UiKit.makeDesc(ctx, Strings.unleashWarnBanner());
        warnTv.setTextColor(ThemeState.warn());
        unleashCard.addBodyView(warnTv, topLp(ctx, 8));
        addView(unleashCard, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Profiles Card
        GlassCardView profCard = new GlassCardView(ctx);
        LinearLayout pHead = UiKit.makeRow(ctx);
        pHead.addView(UiKit.makeTitle(ctx, Strings.profileTitle()),
            new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView addBtn = UiKit.makeChip(ctx, Strings.addProfile(), false, v -> showEditor(ctx, null));
        pHead.addView(addBtn);
        profCard.addBodyView(pHead);

        KernelController.TelemetrySnapshot snap = mHost.getLastSnapshot();
        int c0 = snap != null ? snap.effMaxC0 / 1000 : cfg.cluster0MaxKhz / 1000;
        int c4 = snap != null ? snap.effMaxC4 / 1000 : cfg.cluster4MaxKhz / 1000;
        int c7 = snap != null ? snap.effMaxC7 / 1000 : cfg.cluster7MaxKhz / 1000;
        mEffCapPill = UiKit.makePill(ctx, Strings.effCap(c0, c4, c7), ThemeState.info(), ThemeState.infoSoft());
        profCard.addBodyView(mEffCapPill, wrapTopLp(ctx, 8));

        int gameProf = mHost.getGameProfileActive();
        String gameCustomId = mHost.getGameCustomIdActive();
        boolean pendingProf = mHost.isPendingProfileEdit();

        for (final KlimtConfig.PerfProfile p : KlimtConfig.BUILTIN_PROFILES) {
            boolean isGameActive = gameProf > 0 && gameProf == p.builtinId;
            boolean isUserSelected = cfg.perfProfile == p.builtinId;
            boolean pendingGlow = gameProf > 0 && pendingProf && isUserSelected && !isGameActive;
            String badge = isGameActive ? Strings.badgeGame() : (pendingGlow ? Strings.badgeAfterGame() : null);
            profCard.addBodyView(makeProfileRow(ctx, Strings.profileName(p.builtinId),
                Strings.profileDesc(p.builtinId), gameProf > 0 ? isGameActive : isUserSelected,
                pendingGlow, badge, false,
                () -> {
                    mHost.onApplyProfile(p);
                    build(ctx);
                }, null, null), topLp(ctx, 8));
        }

        for (final KlimtConfig.PerfProfile cp : cfg.customProfiles) {
            boolean isGameActive = gameProf == 5 && cp.id.equals(gameCustomId);
            boolean isUserSelected = cfg.perfProfile == 5 && cp.id.equals(cfg.activeCustomId);
            boolean pendingGlow = gameProf > 0 && pendingProf && isUserSelected && !isGameActive;
            String badge = isGameActive ? Strings.badgeGame() : (pendingGlow ? Strings.badgeAfterGame() : null);
            String sub = (cp.c0Khz / 1000) + "/" + (cp.c4Khz / 1000) + "/" + (cp.c7Khz / 1000)
                + " MHz · " + cp.thermalLimitC + "°C";
            profCard.addBodyView(makeProfileRow(ctx, cp.name, sub,
                gameProf > 0 ? isGameActive : isUserSelected, pendingGlow, badge, true,
                () -> {
                    mHost.onApplyProfile(cp);
                    build(ctx);
                },
                () -> showEditor(ctx, cp),
                () -> {
                    cfg.customProfiles.remove(cp);
                    if (cp.id.equals(cfg.activeCustomId)) {
                        cfg.applyProfileSpec(KlimtConfig.BUILTIN_PROFILES[0]);
                    }
                    if (cp.id.equals(cfg.autoGameCustomId)) {
                        cfg.autoGameProfile = 0;
                        cfg.autoGameCustomId = "";
                    }
                    mHost.onProfilesModified();
                    build(ctx);
                }), topLp(ctx, 8));
        }

        addView(profCard, topLp(ctx, gap));
    }

    public void updateEffectiveCaps(KernelController.TelemetrySnapshot snap) {
        if (mEffCapPill != null && snap != null) {
            mEffCapPill.setText(Strings.effCap(snap.effMaxC0 / 1000, snap.effMaxC4 / 1000, snap.effMaxC7 / 1000));
        }
    }

    private LinearLayout makeProfileRow(Context ctx, String name, String desc, boolean active,
                                        boolean pendingGlow, String badgeText,
                                        boolean isCustom, Runnable onTap,
                                        Runnable onEdit, Runnable onDelete) {
        LinearLayout row = UiKit.makeRow(ctx);
        row.setPadding(UiKit.dp(ctx, 12), UiKit.dp(ctx, 10), UiKit.dp(ctx, 12), UiKit.dp(ctx, 10));
        if (pendingGlow) {
            row.setBackground(UiKit.makePendingGlowBg(ctx, 14f, true));
        } else {
            GradientDrawable gd = new GradientDrawable();
            gd.setCornerRadius(UiKit.dp(ctx, 14));
            gd.setColor(active ? ThemeState.accentSoft() : ThemeState.surfaceSubtle());
            gd.setStroke(UiKit.dp(ctx, 1), active ? ThemeState.accent() : ThemeState.borderSubtle());
            row.setBackground(gd);
        }

        LinearLayout left = new LinearLayout(ctx);
        left.setOrientation(LinearLayout.VERTICAL);
        LinearLayout titleLine = UiKit.makeRow(ctx);
        TextView t = new TextView(ctx);
        t.setText(name);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        t.setTextColor(pendingGlow ? ThemeState.info() : (active ? ThemeState.accent() : ThemeState.textPrimary()));
        titleLine.addView(t);
        if (badgeText != null && !badgeText.isEmpty()) {
            TextView b = UiKit.makePill(ctx, badgeText,
                pendingGlow ? ThemeState.info() : ThemeState.accent(),
                pendingGlow ? ThemeState.infoSoft() : ThemeState.accentSoft());
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            LayoutParams blp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.leftMargin = UiKit.dp(ctx, 6);
            titleLine.addView(b, blp);
        }
        TextView d = UiKit.makeDesc(ctx, desc);
        left.addView(titleLine);
        left.addView(d);
        row.addView(left, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (isCustom) {
            TextView ed = UiKit.makeChip(ctx, Strings.editProfile(), false, v -> {
                if (onEdit != null) onEdit.run();
            });
            LayoutParams elp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            elp.rightMargin = UiKit.dp(ctx, 6);
            row.addView(ed, elp);

            TextView del = UiKit.makeChip(ctx, Strings.deleteProfile(), false, v -> {
                if (onDelete != null) onDelete.run();
            });
            row.addView(del);
        }

        row.setOnClickListener(v -> {
            ThemeState.hapticTap(v);
            if (onTap != null) onTap.run();
        });
        return row;
    }

    private void showEditor(final Context ctx, final KlimtConfig.PerfProfile existing) {
        final KlimtConfig cfg = mHost.getConfig();
        final int[] vals = new int[]{
            existing != null ? existing.cpuUnlock : cfg.cpuUnlockEnable,
            existing != null ? existing.c0Khz / 1000 : cfg.cluster0MaxKhz / 1000,
            existing != null ? existing.c4Khz / 1000 : cfg.cluster4MaxKhz / 1000,
            existing != null ? existing.c7Khz / 1000 : cfg.cluster7MaxKhz / 1000,
            existing != null ? existing.thermalLimitC : cfg.thermalLimitC,
            existing != null ? existing.uclampMinBoost : cfg.uclampMinBoost,
            existing != null ? existing.gpuBoostLevel : cfg.gpuBoostLevel
        };

        ScrollView sv = new ScrollView(ctx);
        LinearLayout form = new LinearLayout(ctx);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(UiKit.dp(ctx, 18), UiKit.dp(ctx, 12), UiKit.dp(ctx, 18), UiKit.dp(ctx, 8));

        final EditText nameEt = new EditText(ctx);
        nameEt.setHint(Strings.profNameHint());
        nameEt.setText(existing != null ? existing.name : "");
        nameEt.setTextColor(ThemeState.textPrimary());
        form.addView(nameEt);

        form.addView(UiKit.makeSwitchRow(ctx, Strings.cpuUnlock(), null, vals[0] == 1,
            v -> vals[0] = v ? 1 : 0), topLp(ctx, 10));
        form.addView(UiKit.makeSlider(ctx, "Cluster 0 (Little)", 339, 2400, vals[1], " MHz",
            (v, c) -> vals[1] = v), topLp(ctx, 8));
        form.addView(UiKit.makeSlider(ctx, "Cluster 4 (Mid)", 622, 3300, vals[2], " MHz",
            (v, c) -> vals[2] = v), topLp(ctx, 8));
        form.addView(UiKit.makeSlider(ctx, "Cluster 7 (Prime)", 798, 3730, vals[3], " MHz",
            (v, c) -> vals[3] = v), topLp(ctx, 8));
        form.addView(UiKit.makeSlider(ctx, Strings.thermalLimit(), 38, 58, vals[4], "°C",
            (v, c) -> vals[4] = v), topLp(ctx, 8));
        form.addView(UiKit.makeSlider(ctx, Strings.uclampBoost(), 0, 1024, vals[5], "",
            (v, c) -> vals[5] = v), topLp(ctx, 8));
        form.addView(UiKit.makeSlider(ctx, Strings.gpuBoost(), 0, 3, vals[6], "",
            (v, c) -> vals[6] = v), topLp(ctx, 8));
        sv.addView(form);

        new AlertDialog.Builder(ctx,
            ThemeState.sIsLightTheme ? android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(existing != null ? Strings.editProfile() : Strings.addProfile())
            .setView(sv)
            .setNegativeButton(Strings.cancel(), null)
            .setPositiveButton(Strings.save(), (d, w) -> {
                String nm = nameEt.getText().toString().trim();
                if (nm.isEmpty()) nm = "Custom";
                String id = existing != null ? existing.id : ("p_" + System.currentTimeMillis());
                KlimtConfig.PerfProfile spec = new KlimtConfig.PerfProfile(
                    id, nm, -1, vals[0], vals[1] * 1000, vals[2] * 1000, vals[3] * 1000,
                    vals[4], vals[5], vals[6]
                );
                if (existing != null) {
                    int idx = cfg.customProfiles.indexOf(existing);
                    if (idx >= 0) cfg.customProfiles.set(idx, spec);
                } else {
                    cfg.customProfiles.add(spec);
                }
                mHost.onProfilesModified();
                mHost.onApplyProfile(spec);
                build(ctx);
            })
            .show();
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
