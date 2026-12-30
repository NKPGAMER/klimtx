package dev.apps.klimtx.ui.components;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import dev.apps.klimtx.ui.Strings;
import dev.apps.klimtx.ui.ThemeState;

public final class UiKit {
    public interface OnSliderListener {
        void onChanged(int value, boolean finalCommit);
    }

    public interface OnBoolListener {
        void onChanged(boolean value);
    }

    private UiKit() {}

    public static int dp(Context ctx, float v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable makePendingGlowBg(Context ctx, float cornerDp, boolean fillSoft) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(ctx, cornerDp));
        gd.setColor(fillSoft ? ThemeState.infoSoft() : ThemeState.surfaceSubtle());
        gd.setStroke(Math.max(2, Math.round(2.2f * ctx.getResources().getDisplayMetrics().density)), ThemeState.info());
        return gd;
    }

    public static void setEnabledTree(View v, boolean enabled) {
        if (v == null) return;
        v.setAlpha(enabled ? 1.0f : 0.42f);
        setEnabledRecursive(v, enabled);
    }

    private static void setEnabledRecursive(View v, boolean enabled) {
        v.setEnabled(enabled);
        v.setClickable(enabled);
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                setEnabledRecursive(vg.getChildAt(i), enabled);
            }
        }
    }

    public static TextView makeTitle(Context ctx, String text) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setTextColor(ThemeState.textPrimary());
        return tv;
    }

    public static TextView makeDesc(Context ctx, String text) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setTextColor(ThemeState.textMuted());
        tv.setLineSpacing(dp(ctx, 2), 1.0f);
        return tv;
    }

    public static TextView makePill(Context ctx, String text, int fg, int bg) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setTextColor(fg);
        tv.setPadding(dp(ctx, 9), dp(ctx, 4), dp(ctx, 9), dp(ctx, 4));
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(ctx, 99));
        gd.setColor(bg);
        tv.setBackground(gd);
        return tv;
    }

    public static LinearLayout makeRow(Context ctx) {
        LinearLayout ll = new LinearLayout(ctx);
        ll.setOrientation(LinearLayout.HORIZONTAL);
        ll.setGravity(Gravity.CENTER_VERTICAL);
        return ll;
    }

    public static LinearLayout makeStatBox(Context ctx, String label, String value, TextView[] outValRef) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(ctx, 11), dp(ctx, 9), dp(ctx, 11), dp(ctx, 9));
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(ctx, 14));
        gd.setColor(ThemeState.surfaceSubtle());
        gd.setStroke(dp(ctx, 1), ThemeState.borderSubtle());
        box.setBackground(gd);

        TextView l = new TextView(ctx);
        l.setText(label);
        l.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        l.setTextColor(ThemeState.textMuted());

        TextView v = new TextView(ctx);
        v.setText(value);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        v.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        v.setTextColor(ThemeState.textPrimary());
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = dp(ctx, 2);

        box.addView(l);
        box.addView(v, vlp);
        if (outValRef != null && outValRef.length > 0) outValRef[0] = v;
        return box;
    }

    public static LinearLayout makeSwitchRow(Context ctx, String title, String desc,
                                             boolean checked, final OnBoolListener listener) {
        LinearLayout row = makeRow(ctx);
        LinearLayout left = new LinearLayout(ctx);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(ctx);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        t.setTextColor(ThemeState.textPrimary());
        left.addView(t);
        if (desc != null && !desc.isEmpty()) {
            TextView d = makeDesc(ctx, desc);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.topMargin = dp(ctx, 2);
            left.addView(d, dlp);
        }
        row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final Switch sw = new Switch(ctx);
        sw.setChecked(checked);
        sw.setMinWidth(dp(ctx, 48));
        sw.setMinHeight(dp(ctx, 48));
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> {
            ThemeState.hapticTap(buttonView);
            if (listener != null) listener.onChanged(isChecked);
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.leftMargin = dp(ctx, 10);
        row.addView(sw, slp);
        return row;
    }

    public static LinearLayout makeSlider(Context ctx, String label, final int min, int max,
                                          int current, final String unit, final OnSliderListener listener) {
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);

        LinearLayout head = makeRow(ctx);
        TextView lbl = new TextView(ctx);
        lbl.setText(label);
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        lbl.setTextColor(ThemeState.textSecondary());
        head.addView(lbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView valTv = makePill(ctx, current + unit, ThemeState.accent(), ThemeState.accentSoft());
        head.addView(valTv);
        wrap.addView(head);

        SeekBar sb = new SeekBar(ctx);
        sb.setMax(Math.max(1, max - min));
        sb.setProgress(Math.max(0, Math.min(max - min, current - min)));
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int v = min + progress;
                valTv.setText(v + unit);
                if (fromUser && listener != null) listener.onChanged(v, false);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (listener != null) listener.onChanged(min + seekBar.getProgress(), true);
            }
        });
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sblp.topMargin = dp(ctx, 4);
        wrap.addView(sb, sblp);
        return wrap;
    }

    public static TextView makeChip(Context ctx, String text, boolean active, View.OnClickListener onClick) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setTypeface(Typeface.create("sans-serif-medium", active ? Typeface.BOLD : Typeface.NORMAL));
        tv.setTextColor(active ? (ThemeState.sIsLightTheme ? Color.WHITE : Color.parseColor("#0F172A")) : ThemeState.textSecondary());
        tv.setPadding(dp(ctx, 13), dp(ctx, 7), dp(ctx, 13), dp(ctx, 7));
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(ctx, 99));
        gd.setColor(active ? ThemeState.accent() : ThemeState.surfaceChip());
        gd.setStroke(dp(ctx, 1), active ? ThemeState.accent() : ThemeState.borderSubtle());
        tv.setBackground(gd);
        tv.setOnClickListener(v -> {
            ThemeState.hapticTap(v);
            if (onClick != null) onClick.onClick(v);
        });
        return tv;
    }

    public static void showConfirm(Context ctx, String title, String msg,
                                   String confirmLabel, final Runnable onConfirm) {
        AlertDialog.Builder b = new AlertDialog.Builder(ctx,
            ThemeState.sIsLightTheme ? android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Dialog_Alert);
        b.setTitle(title)
            .setMessage(msg)
            .setNegativeButton(Strings.cancel(), null)
            .setPositiveButton(confirmLabel != null ? confirmLabel : Strings.confirm(),
                new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (onConfirm != null) onConfirm.run();
                    }
                })
            .show();
    }

    public static void showInfo(Context ctx, String title, String msg) {
        AlertDialog.Builder b = new AlertDialog.Builder(ctx,
            ThemeState.sIsLightTheme ? android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Dialog_Alert);
        b.setTitle(title)
            .setMessage(msg)
            .setPositiveButton(Strings.close(), null)
            .show();
    }
}
