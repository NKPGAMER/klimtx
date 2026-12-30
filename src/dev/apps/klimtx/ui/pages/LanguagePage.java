package dev.apps.klimtx.ui.pages;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import dev.apps.klimtx.ui.Strings;
import dev.apps.klimtx.ui.ThemeState;
import dev.apps.klimtx.ui.components.GlassCardView;
import dev.apps.klimtx.ui.components.UiKit;

public class LanguagePage extends LinearLayout {
    public interface Host {
        String getCurrentLangMode();
        void onLanguageSelected(String langMode);
    }

    public LanguagePage(Context ctx, final Host host) {
        super(ctx);
        setOrientation(LinearLayout.VERTICAL);

        String current = host.getCurrentLangMode();
        if (current == null || current.isEmpty()) current = "sys";

        GlassCardView card = new GlassCardView(ctx);
        String[][] options = new String[][]{
            {"sys", Strings.langAuto(), "Follow system locale"},
            {"vi",  "Tiếng Việt",       "Vietnamese"},
            {"en",  "English",          "English"},
            {"ru",  "Русский",          "Russian"},
            {"uk",  "Українська",       "Ukrainian"}
        };

        for (int i = 0; i < options.length; i++) {
            final String code = options[i][0];
            String title = options[i][1];
            String sub = options[i][2];
            boolean active = code.equals(current);

            LinearLayout row = UiKit.makeRow(ctx);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(UiKit.dp(ctx, 14), UiKit.dp(ctx, 12), UiKit.dp(ctx, 14), UiKit.dp(ctx, 12));
            GradientDrawable gd = new GradientDrawable();
            gd.setCornerRadius(UiKit.dp(ctx, 14));
            gd.setColor(active ? ThemeState.accentSoft() : ThemeState.surfaceSubtle());
            gd.setStroke(UiKit.dp(ctx, 1), active ? ThemeState.accent() : ThemeState.borderSubtle());
            row.setBackground(gd);

            LinearLayout left = new LinearLayout(ctx);
            left.setOrientation(LinearLayout.VERTICAL);
            TextView tv = new TextView(ctx);
            tv.setText(title);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            tv.setTextColor(active ? ThemeState.accent() : ThemeState.textPrimary());
            left.addView(tv);
            if (!"English".equals(title)) {
                left.addView(UiKit.makeDesc(ctx, sub));
            }
            row.addView(left, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            if (active) {
                row.addView(UiKit.makePill(ctx, "✓", ThemeState.accent(), ThemeState.accentSoft()));
            }

            row.setOnClickListener(v -> {
                ThemeState.hapticTap(v);
                host.onLanguageSelected(code);
            });

            LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.topMargin = UiKit.dp(ctx, 8);
            card.addBodyView(row, lp);
        }

        addView(card, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }
}
