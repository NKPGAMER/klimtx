package dev.apps.klimtx.ui.components;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import dev.apps.klimtx.core.CapabilityManager;
import dev.apps.klimtx.ui.ThemeState;
import dev.apps.klimtx.ui.glass.GlassBackgroundView;
import java.util.List;

public class GlassCardView extends FrameLayout {
    private final GlassBackgroundView mGlassBg;
    private final LinearLayout mContent;
    private final LinearLayout mBadgeRow;
    private final float mDensity;
    private boolean mAllowed = true;

    public GlassCardView(Context context) {
        this(context, 22f);
    }

    public GlassCardView(Context context, float cornerDp) {
        super(context);
        mDensity = context.getResources().getDisplayMetrics().density;

        mGlassBg = new GlassBackgroundView(context, !ThemeState.sIsLightTheme, cornerDp);
        addView(mGlassBg, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        mContent = new LinearLayout(context);
        mContent.setOrientation(LinearLayout.VERTICAL);
        int padH = dp(16);
        int padV = dp(14);
        mContent.setPadding(padH, padV, padH, padV);
        addView(mContent, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        mBadgeRow = new LinearLayout(context);
        mBadgeRow.setOrientation(LinearLayout.HORIZONTAL);
        mBadgeRow.setGravity(Gravity.CENTER_VERTICAL);
        mBadgeRow.setVisibility(View.GONE);
        LayoutParams badgeLp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mContent.addView(mBadgeRow, badgeLp);
    }

    public LinearLayout getContent() {
        return mContent;
    }

    public void addBodyView(View v) {
        mContent.addView(v);
    }

    public void addBodyView(View v, LinearLayout.LayoutParams lp) {
        mContent.addView(v, lp);
    }

    public void setAccentTint(int argb) {
        GradientDrawable ov = new GradientDrawable();
        ov.setCornerRadius(dp(22));
        ov.setColor(Color.TRANSPARENT);
        ov.setStroke(Math.max(1, dp(1.2f)), argb);
        setForeground(ov);
    }

    public void clearAccentTint() {
        setForeground(null);
    }

    public void applyRequirement(CapabilityManager.EvalResult eval) {
        boolean ok = eval == null || eval.allowed;
        mAllowed = ok;
        mContent.setAlpha(ok ? 1.0f : 0.48f);
        setEnabled(ok);
        setClickable(ok);
        mBadgeRow.removeAllViews();
        if (ok) {
            mBadgeRow.setVisibility(View.GONE);
        } else {
            List<String> badges = eval.missingBadges;
            if (badges != null && !badges.isEmpty()) {
                mBadgeRow.setVisibility(View.VISIBLE);
                for (int i = 0; i < badges.size(); i++) {
                    String b = badges.get(i);
                    TextView pill = UiKit.makePill(getContext(), b, ThemeState.danger(), ThemeState.dangerSoft());
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.rightMargin = dp(6);
                    lp.bottomMargin = dp(8);
                    mBadgeRow.addView(pill, lp);
                }
            }
        }
    }

    public void setRequirementTags(String... tags) {
        mBadgeRow.removeAllViews();
        if (tags == null || tags.length == 0) {
            mBadgeRow.setVisibility(View.GONE);
            return;
        }
        mBadgeRow.setVisibility(View.VISIBLE);
        for (String tag : tags) {
            TextView pill = UiKit.makePill(getContext(), tag, ThemeState.info(), ThemeState.infoSoft());
            pill.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(6);
            lp.bottomMargin = dp(6);
            mBadgeRow.addView(pill, lp);
        }
    }

    public boolean isAllowed() {
        return mAllowed;
    }

    private int dp(float v) {
        return Math.round(v * mDensity);
    }
}
