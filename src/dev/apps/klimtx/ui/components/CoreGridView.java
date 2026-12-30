package dev.apps.klimtx.ui.components;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import dev.apps.klimtx.core.KernelController;
import dev.apps.klimtx.ui.Strings;
import dev.apps.klimtx.ui.ThemeState;

public class CoreGridView extends LinearLayout {
    public interface OnCoreToggleListener {
        void onToggleCore(int coreId, boolean nextOnline);
    }

    private final TextView[] mCoreLabel = new TextView[8];
    private final TextView[] mCoreFreq = new TextView[8];
    private final LinearLayout[] mCoreTile = new LinearLayout[8];
    private final View[] mCoreBar = new View[8];
    private final TextView mGpuTitle;
    private final TextView mGpuValue;
    private final float mDensity;
    private boolean mInteractive = false;
    private OnCoreToggleListener mListener;
    private final boolean[] mLastOnline = new boolean[8];

    private int mBusyCore = -1;
    private ValueAnimator mPulseAnim;

    public CoreGridView(Context context) {
        super(context);
        mDensity = context.getResources().getDisplayMetrics().density;
        setOrientation(LinearLayout.VERTICAL);

        for (int row = 0; row < 2; row++) {
            LinearLayout r = new LinearLayout(context);
            r.setOrientation(LinearLayout.HORIZONTAL);
            LayoutParams rlp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (row == 1) rlp.topMargin = dp(8);
            addView(r, rlp);

            for (int col = 0; col < 4; col++) {
                final int id = row * 4 + col;
                LinearLayout tile = new LinearLayout(context);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setPadding(dp(8), dp(8), dp(8), dp(8));
                tile.setBackground(makeTileBg(true, false));

                TextView lbl = new TextView(context);
                lbl.setText(id == 0 ? "CPU0 *" : (id == 7 ? "CPU7 P" : "CPU" + id));
                lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
                lbl.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                lbl.setTextColor(ThemeState.textMuted());

                TextView freq = new TextView(context);
                freq.setText("--");
                freq.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                freq.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
                freq.setTextColor(ThemeState.textPrimary());
                LayoutParams flp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                flp.topMargin = dp(2);

                View barTrack = new View(context);
                barTrack.setBackgroundColor(ThemeState.surfaceChip());
                LayoutParams blp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(3));
                blp.topMargin = dp(5);

                tile.addView(lbl);
                tile.addView(freq, flp);
                tile.addView(barTrack, blp);

                mCoreTile[id] = tile;
                mCoreLabel[id] = lbl;
                mCoreFreq[id] = freq;
                mCoreBar[id] = barTrack;
                mLastOnline[id] = true;

                tile.setOnClickListener(new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (!mInteractive || mListener == null || mBusyCore != -1) return;
                        ThemeState.hapticTap(v);
                        mListener.onToggleCore(id, !mLastOnline[id]);
                    }
                });

                LayoutParams tlp = new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (col < 3) tlp.rightMargin = dp(6);
                r.addView(tile, tlp);
            }
        }

        // GPU row
        LinearLayout gpuRow = new LinearLayout(context);
        gpuRow.setOrientation(LinearLayout.HORIZONTAL);
        gpuRow.setGravity(Gravity.CENTER_VERTICAL);
        gpuRow.setPadding(dp(12), dp(10), dp(12), dp(10));
        gpuRow.setBackground(makeTileBg(true, true));
        LayoutParams glp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = dp(10);

        TextView gpuTitle = new TextView(context);
        gpuTitle.setText("GPU");
        gpuTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        gpuTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        gpuTitle.setTextColor(ThemeState.textSecondary());
        mGpuTitle = gpuTitle;
        gpuRow.addView(gpuTitle, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        mGpuValue = new TextView(context);
        mGpuValue.setText("-- MHz");
        mGpuValue.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        mGpuValue.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        mGpuValue.setTextColor(ThemeState.info());
        gpuRow.addView(mGpuValue);

        addView(gpuRow, glp);
    }

    public boolean isBusy() {
        return mBusyCore != -1;
    }

    public void setBusyCore(final int coreId) {
        if (coreId < 0 || coreId >= 8) return;
        clearBusyCore();
        mBusyCore = coreId;
        mCoreFreq[coreId].setText("...");
        mCoreFreq[coreId].setTextColor(ThemeState.accent());
        mCoreBar[coreId].setBackgroundColor(ThemeState.accent());
        for (int i = 0; i < 8; i++) {
            mCoreTile[i].setClickable(false);
            if (i != coreId) mCoreTile[i].setAlpha(mLastOnline[i] ? 0.68f : 0.4f);
        }
        mPulseAnim = ValueAnimator.ofFloat(0.45f, 1.0f);
        mPulseAnim.setDuration(420L);
        mPulseAnim.setRepeatMode(ValueAnimator.REVERSE);
        mPulseAnim.setRepeatCount(ValueAnimator.INFINITE);
        mPulseAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                if (mBusyCore == coreId) {
                    mCoreTile[coreId].setAlpha((Float) animation.getAnimatedValue());
                }
            }
        });
        mPulseAnim.start();
    }

    public void clearBusyCore() {
        if (mPulseAnim != null) {
            mPulseAnim.cancel();
            mPulseAnim = null;
        }
        mBusyCore = -1;
        for (int i = 0; i < 8; i++) {
            mCoreTile[i].setAlpha(mLastOnline[i] ? 1.0f : 0.52f);
            mCoreTile[i].setClickable(mInteractive);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (mPulseAnim != null) {
            mPulseAnim.cancel();
            mPulseAnim = null;
        }
        super.onDetachedFromWindow();
    }

    public void setInteractive(boolean interactive, OnCoreToggleListener listener) {
        mInteractive = interactive;
        mListener = listener;
        for (int i = 0; i < 8; i++) {
            mCoreTile[i].setClickable(interactive && mBusyCore == -1);
        }
    }

    public void update(KernelController.TelemetrySnapshot snap) {
        for (int i = 0; i < 8; i++) {
            KernelController.CoreInfo ci = snap.cores[i];
            boolean on = ci != null && ci.online;
            mLastOnline[i] = on;
            String cname = (snap.coreNames[i] != null && !snap.coreNames[i].isEmpty())
                ? snap.coreNames[i] : ("CPU" + i);
            mCoreLabel[i].setText(i == 0 ? (cname + " *") : cname);
            if (i == mBusyCore) continue;

            int maxKhz = i <= 3 ? snap.effMaxC0 : (i <= 6 ? snap.effMaxC4 : snap.effMaxC7);
            int curKhz = (on && ci != null) ? ci.freqKhz : 0;

            mCoreTile[i].setBackground(makeTileBg(on, false));
            mCoreTile[i].setAlpha(mBusyCore != -1 ? (on ? 0.68f : 0.4f) : (on ? 1.0f : 0.52f));
            if (!on) {
                mCoreFreq[i].setText(Strings.coreOff());
                mCoreFreq[i].setTextColor(ThemeState.danger());
                mCoreBar[i].setBackgroundColor(ThemeState.dangerSoft());
            } else {
                int mhz = curKhz / 1000;
                mCoreFreq[i].setText(mhz > 0 ? mhz + "" : "--");
                mCoreFreq[i].setTextColor(ThemeState.textPrimary());
                float ratio = maxKhz > 0 ? Math.min(1f, curKhz / (float) maxKhz) : 0f;
                int barCol = ratio > 0.8f ? ThemeState.warn() : (ratio > 0.5f ? ThemeState.accent() : ThemeState.info());
                mCoreBar[i].setBackgroundColor(barCol);
            }
        }
        if (snap.gpuName != null && !snap.gpuName.isEmpty() && !"GPU".equals(snap.gpuName)) {
            mGpuTitle.setText("GPU · " + snap.gpuName);
        } else {
            mGpuTitle.setText("GPU");
        }
        int gpuMhz = snap.gpuKhz / 1000;
        if (gpuMhz > 0) {
            mGpuValue.setText(gpuMhz + " MHz");
            mGpuValue.setTextColor(ThemeState.info());
        } else if (!mInteractive) {
            mGpuValue.setText("ROOT");
            mGpuValue.setTextColor(ThemeState.textMuted());
        } else {
            mGpuValue.setText("-- MHz");
            mGpuValue.setTextColor(ThemeState.info());
        }
    }

    private GradientDrawable makeTileBg(boolean online, boolean isGpu) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(12));
        if (isGpu) {
            d.setColor(ThemeState.infoSoft());
            d.setStroke(dp(1), ThemeState.borderSubtle());
        } else {
            d.setColor(online ? ThemeState.surfaceSubtle() : ThemeState.dangerSoft());
            d.setStroke(dp(1), ThemeState.borderSubtle());
        }
        return d;
    }

    private int dp(float v) {
        return Math.round(v * mDensity);
    }
}
