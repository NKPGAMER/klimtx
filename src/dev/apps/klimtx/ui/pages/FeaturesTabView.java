package dev.apps.klimtx.ui.pages;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import dev.apps.klimtx.core.CapabilityManager;
import dev.apps.klimtx.ui.Strings;
import dev.apps.klimtx.ui.ThemeState;
import dev.apps.klimtx.ui.components.GlassCardView;
import dev.apps.klimtx.ui.components.UiKit;

public class FeaturesTabView extends LinearLayout {
    public interface Host {
        void onOpenCharging();
        void onOpenPerformance();
        void onOpenGames();
        void onOpenGripAware();
        void onOpenCamera();
    }

    private final GlassCardView mChargingCard;
    private final GlassCardView mPerfCard;
    private final GlassCardView mGamesCard;
    private final GlassCardView mGripCard;
    private final GlassCardView mCameraCard;

    private static final CapabilityManager.FeatureRequirement REQ_AUREUM =
        new CapabilityManager.FeatureRequirement(CapabilityManager.RequirementTag.ROOT, true);

    public FeaturesTabView(Context ctx, Host host) {
        super(ctx);
        setOrientation(LinearLayout.VERTICAL);

        mChargingCard = makeFeatureCard(ctx, Strings.featChargingTitle(), Strings.featChargingDesc(),
            v -> host.onOpenCharging(), 0);
        mPerfCard = makeFeatureCard(ctx, Strings.featPerfTitle(), Strings.featPerfDesc(),
            v -> host.onOpenPerformance(), UiKit.dp(ctx, 12));
        mGamesCard = makeFeatureCard(ctx, Strings.featGamesTitle(), Strings.featGamesDesc(),
            v -> host.onOpenGames(), UiKit.dp(ctx, 12));
        mGripCard = makeFeatureCard(ctx, Strings.featGripTitle(), Strings.featGripDesc(),
            v -> host.onOpenGripAware(), UiKit.dp(ctx, 12));
        mCameraCard = makeFeatureCard(ctx, Strings.featCameraTitle(), Strings.featCameraDesc(),
            v -> host.onOpenCamera(), UiKit.dp(ctx, 12));

        refreshRequirements(CapabilityManager.getCached());
    }

    private GlassCardView makeFeatureCard(Context ctx, String title, String desc,
                                          OnClickListener onClick, int topMargin) {
        GlassCardView card = new GlassCardView(ctx);
        LinearLayout row = UiKit.makeRow(ctx);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout left = new LinearLayout(ctx);
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(UiKit.makeTitle(ctx, title));
        TextView d = UiKit.makeDesc(ctx, desc);
        LayoutParams dlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = UiKit.dp(ctx, 4);
        left.addView(d, dlp);
        row.addView(left, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (onClick != null) {
            TextView chevron = new TextView(ctx);
            chevron.setText(">");
            chevron.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
            chevron.setTextColor(ThemeState.textMuted());
            LayoutParams clp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.leftMargin = UiKit.dp(ctx, 10);
            row.addView(chevron, clp);
            card.setOnClickListener(v -> {
                if (!card.isAllowed()) return;
                ThemeState.hapticTap(v);
                onClick.onClick(v);
            });
        }

        card.addBodyView(row);
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = topMargin;
        addView(card, lp);
        return card;
    }

    public void refreshRequirements(CapabilityManager.Status cap) {
        CapabilityManager.EvalResult rAureum = CapabilityManager.evaluate(REQ_AUREUM, cap);
        mChargingCard.applyRequirement(rAureum);
        mPerfCard.applyRequirement(rAureum);
        mGamesCard.applyRequirement(rAureum);
        CapabilityManager.EvalResult rNone = CapabilityManager.evaluate(
            new CapabilityManager.FeatureRequirement(CapabilityManager.RequirementTag.NONE, false), cap);
        mGripCard.applyRequirement(rNone);
        mCameraCard.applyRequirement(rNone);
    }
}
