package dev.apps.klimtx.ui.pages;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.Switch;
import android.widget.TextView;
import dev.apps.klimtx.core.KlimtConfig;
import dev.apps.klimtx.service.GameWatcherService;
import dev.apps.klimtx.ui.Strings;
import dev.apps.klimtx.ui.ThemeState;
import dev.apps.klimtx.ui.components.GlassCardView;
import dev.apps.klimtx.ui.components.UiKit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class GamesPage extends LinearLayout {
    public interface Host {
        KlimtConfig getConfig();
        void onGameWatcherConfigChanged();
    }

    private static final class AppEntry {
        final String pkg;
        final String label;
        final boolean isGame;

        AppEntry(String pkg, String label, boolean isGame) {
            this.pkg = pkg;
            this.label = label;
            this.isGame = isGame;
        }
    }

    private static final class RowHolder {
        ImageView icon;
        TextView name;
        TextView gameBadge;
        TextView pkg;
        Switch toggle;
    }

    private final Host mHost;
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final ExecutorService mIconPool = Executors.newFixedThreadPool(2);
    private final LruCache<String, Drawable> mIconCache = new LruCache<String, Drawable>(64);

    private final List<AppEntry> mAllApps = new ArrayList<AppEntry>();
    private final List<AppEntry> mFilteredApps = new ArrayList<AppEntry>();

    private final LinearLayout mSkeletonContainer;
    private ValueAnimator mSkeletonAnim;
    private final ListView mListView;
    private final AppAdapter mAdapter;
    private final TextView mCountPill;
    private final TextView mLivePill;
    private final TextView mFilterBtn;
    private final LinearLayout mProfChips;
    private final LinearLayout mGraceSlider;

    private int mFilter = 0; // 0=All, 1=Selected, 2=Games
    private String mQuery = "";
    private boolean mLoading = false;

    public GamesPage(final Context ctx, final Host host) {
        super(ctx);
        mHost = host;
        setOrientation(LinearLayout.VERTICAL);
        final KlimtConfig cfg = host.getConfig();
        int gap = UiKit.dp(ctx, 12);

        // Auto Controls Card
        GlassCardView ctrlCard = new GlassCardView(ctx);
        ctrlCard.addBodyView(UiKit.makeTitle(ctx, Strings.autoProfileLabel()));
        mLivePill = UiKit.makePill(ctx, Strings.gameBannerIdle(), ThemeState.textSecondary(), ThemeState.surfaceChip());
        ctrlCard.addBodyView(mLivePill, wrapTopLp(ctx, 8));

        HorizontalScrollView hsv = new HorizontalScrollView(ctx);
        hsv.setHorizontalScrollBarEnabled(false);
        mProfChips = new LinearLayout(ctx);
        mProfChips.setOrientation(LinearLayout.HORIZONTAL);
        hsv.addView(mProfChips);
        ctrlCard.addBodyView(hsv, topLp(ctx, 10));
        renderProfileChips(ctx);

        ctrlCard.addBodyView(UiKit.makeSwitchRow(ctx, Strings.bypassAutoTitle(), Strings.bypassAutoDesc(),
            cfg.bypassAutoGame == 1, val -> {
                cfg.bypassAutoGame = val ? 1 : 0;
                host.onGameWatcherConfigChanged();
                updateGraceEnabled();
            }), topLp(ctx, 12));

        mGraceSlider = UiKit.makeSlider(ctx, Strings.graceLabel(), 15, 30, cfg.gameGraceSec, "s",
            (v, commit) -> {
                cfg.gameGraceSec = v;
                if (commit) host.onGameWatcherConfigChanged();
            });
        ctrlCard.addBodyView(mGraceSlider, topLp(ctx, 10));
        updateGraceEnabled();
        addView(ctrlCard, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Apps List Card
        GlassCardView listCard = new GlassCardView(ctx);
        LinearLayout lHead = UiKit.makeRow(ctx);
        lHead.addView(UiKit.makeTitle(ctx, Strings.gameListTitle()),
            new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mCountPill = UiKit.makePill(ctx, String.valueOf(cfg.gameList.size()), ThemeState.accent(), ThemeState.accentSoft());
        lHead.addView(mCountPill);
        listCard.addBodyView(lHead);

        // Merged Filter PopupMenu + Scan button row
        LinearLayout actionRow = UiKit.makeRow(ctx);
        mFilterBtn = UiKit.makeChip(ctx, currentFilterLabel(), false, v -> showFilterMenu(ctx, v));
        LayoutParams flp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.rightMargin = UiKit.dp(ctx, 8);
        actionRow.addView(mFilterBtn, flp);

        TextView scanBtn = UiKit.makeChip(ctx, Strings.rescan(), false, v -> loadAppsAsync(ctx));
        actionRow.addView(scanBtn);
        listCard.addBodyView(actionRow, topLp(ctx, 10));

        EditText search = new EditText(ctx);
        search.setHint(Strings.searchHint());
        search.setSingleLine(true);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        search.setTextColor(ThemeState.textPrimary());
        search.setHintTextColor(ThemeState.textMuted());
        search.setPadding(UiKit.dp(ctx, 12), UiKit.dp(ctx, 9), UiKit.dp(ctx, 12), UiKit.dp(ctx, 9));
        GradientDrawable sbg = new GradientDrawable();
        sbg.setCornerRadius(UiKit.dp(ctx, 12));
        sbg.setColor(ThemeState.surfaceSubtle());
        sbg.setStroke(UiKit.dp(ctx, 1), ThemeState.borderSubtle());
        search.setBackground(sbg);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                mQuery = s.toString().trim().toLowerCase(Locale.ROOT);
                applyFilterAndSort();
            }
        });
        listCard.addBodyView(search, topLp(ctx, 10));

        // Skeleton loading container
        mSkeletonContainer = new LinearLayout(ctx);
        mSkeletonContainer.setOrientation(LinearLayout.VERTICAL);
        buildSkeletonRows(ctx);
        listCard.addBodyView(mSkeletonContainer, topLp(ctx, 10));

        // Bounded independent scrollable ListView
        mAdapter = new AppAdapter(ctx);
        mListView = new ListView(ctx);
        mListView.setDivider(null);
        mListView.setDividerHeight(0);
        mListView.setVerticalScrollBarEnabled(true);
        mListView.setAdapter(mAdapter);
        mListView.setVisibility(View.GONE);
        mListView.setOnTouchListener(new OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    v.getParent().requestDisallowInterceptTouchEvent(false);
                }
                return false;
            }
        });
        LayoutParams lvLp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(ctx, 400));
        lvLp.topMargin = UiKit.dp(ctx, 8);
        listCard.addBodyView(mListView, lvLp);

        addView(listCard, topLp(ctx, gap));

        updateLiveStatus();
        loadAppsAsync(ctx);
    }

    @Override
    protected void onDetachedFromWindow() {
        stopSkeletonAnim();
        mIconPool.shutdownNow();
        super.onDetachedFromWindow();
    }

    private void buildSkeletonRows(Context ctx) {
        mSkeletonContainer.removeAllViews();
        for (int i = 0; i < 6; i++) {
            LinearLayout row = UiKit.makeRow(ctx);
            row.setPadding(0, UiKit.dp(ctx, 8), 0, UiKit.dp(ctx, 8));

            View iconPh = new View(ctx);
            GradientDrawable ig = new GradientDrawable();
            ig.setCornerRadius(UiKit.dp(ctx, 10));
            ig.setColor(ThemeState.surfaceChip());
            iconPh.setBackground(ig);
            LayoutParams ilp = new LayoutParams(UiKit.dp(ctx, 36), UiKit.dp(ctx, 36));
            ilp.rightMargin = UiKit.dp(ctx, 10);
            row.addView(iconPh, ilp);

            LinearLayout mid = new LinearLayout(ctx);
            mid.setOrientation(LinearLayout.VERTICAL);
            View line1 = new View(ctx);
            GradientDrawable l1 = new GradientDrawable();
            l1.setCornerRadius(UiKit.dp(ctx, 6));
            l1.setColor(ThemeState.surfaceChip());
            line1.setBackground(l1);
            mid.addView(line1, new LayoutParams(UiKit.dp(ctx, 140), UiKit.dp(ctx, 12)));

            View line2 = new View(ctx);
            GradientDrawable l2 = new GradientDrawable();
            l2.setCornerRadius(UiKit.dp(ctx, 5));
            l2.setColor(ThemeState.surfaceSubtle());
            line2.setBackground(l2);
            LayoutParams l2lp = new LayoutParams(UiKit.dp(ctx, 190), UiKit.dp(ctx, 9));
            l2lp.topMargin = UiKit.dp(ctx, 6);
            mid.addView(line2, l2lp);
            row.addView(mid, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            View swPh = new View(ctx);
            GradientDrawable sg = new GradientDrawable();
            sg.setCornerRadius(UiKit.dp(ctx, 99));
            sg.setColor(ThemeState.surfaceChip());
            swPh.setBackground(sg);
            row.addView(swPh, new LayoutParams(UiKit.dp(ctx, 40), UiKit.dp(ctx, 22)));

            mSkeletonContainer.addView(row);
        }
    }

    private void showSkeleton(boolean show) {
        if (show) {
            mSkeletonContainer.setVisibility(View.VISIBLE);
            mListView.setVisibility(View.GONE);
            stopSkeletonAnim();
            mSkeletonAnim = ValueAnimator.ofFloat(0.35f, 0.85f);
            mSkeletonAnim.setDuration(680L);
            mSkeletonAnim.setRepeatMode(ValueAnimator.REVERSE);
            mSkeletonAnim.setRepeatCount(ValueAnimator.INFINITE);
            mSkeletonAnim.addUpdateListener(anim -> mSkeletonContainer.setAlpha((Float) anim.getAnimatedValue()));
            mSkeletonAnim.start();
        } else {
            stopSkeletonAnim();
            mSkeletonContainer.setVisibility(View.GONE);
            mListView.setVisibility(View.VISIBLE);
        }
    }

    private void stopSkeletonAnim() {
        if (mSkeletonAnim != null) {
            mSkeletonAnim.cancel();
            mSkeletonAnim = null;
        }
    }

    private String currentFilterLabel() {
        String name = mFilter == 1 ? Strings.filterSelected()
            : (mFilter == 2 ? Strings.filterGames() : Strings.filterAll());
        return Strings.filterPrefix() + name + " ▾";
    }

    private void showFilterMenu(Context ctx, View anchor) {
        PopupMenu pm = new PopupMenu(ctx, anchor);
        pm.getMenu().add(0, 0, 0, Strings.filterAll());
        pm.getMenu().add(0, 1, 1, Strings.filterSelected());
        pm.getMenu().add(0, 2, 2, Strings.filterGames());
        pm.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem item) {
                mFilter = item.getItemId();
                mFilterBtn.setText(currentFilterLabel());
                applyFilterAndSort();
                return true;
            }
        });
        pm.show();
    }

    public void updateLiveStatus() {
        if (GameWatcherService.sGameActive) {
            if (GameWatcherService.sGameGraceLeft > 0) {
                mLivePill.setText(Strings.gameBannerGrace(GameWatcherService.sGameGraceLeft, GameWatcherService.sGamePkg));
            } else {
                mLivePill.setText(Strings.gameBannerActive(GameWatcherService.sGamePkg));
            }
            mLivePill.setTextColor(ThemeState.accent());
        } else {
            mLivePill.setText(Strings.gameBannerIdle());
            mLivePill.setTextColor(ThemeState.textSecondary());
        }
    }

    private void updateGraceEnabled() {
        KlimtConfig cfg = mHost.getConfig();
        boolean active = cfg.autoGameProfile > 0 || cfg.bypassAutoGame == 1;
        UiKit.setEnabledTree(mGraceSlider, active);
    }

    private void renderProfileChips(final Context ctx) {
        mProfChips.removeAllViews();
        final KlimtConfig cfg = mHost.getConfig();
        addProfChip(ctx, Strings.profileNone(), cfg.autoGameProfile == 0, () -> {
            cfg.autoGameProfile = 0;
            cfg.autoGameCustomId = "";
            mHost.onGameWatcherConfigChanged();
            renderProfileChips(ctx);
            updateGraceEnabled();
        });
        for (int i = 1; i <= 4; i++) {
            final int id = i;
            addProfChip(ctx, Strings.profileName(i), cfg.autoGameProfile == i, () -> {
                cfg.autoGameProfile = id;
                cfg.autoGameCustomId = "";
                mHost.onGameWatcherConfigChanged();
                renderProfileChips(ctx);
                updateGraceEnabled();
            });
        }
        for (final KlimtConfig.PerfProfile cp : cfg.customProfiles) {
            addProfChip(ctx, cp.name, cfg.autoGameProfile == 5 && cp.id.equals(cfg.autoGameCustomId), () -> {
                cfg.autoGameProfile = 5;
                cfg.autoGameCustomId = cp.id;
                mHost.onGameWatcherConfigChanged();
                renderProfileChips(ctx);
                updateGraceEnabled();
            });
        }
    }

    private void addProfChip(Context ctx, String label, boolean active, final Runnable onClick) {
        TextView c = UiKit.makeChip(ctx, label, active, v -> onClick.run());
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = UiKit.dp(ctx, 6);
        mProfChips.addView(c, lp);
    }

    private void loadAppsAsync(final Context ctx) {
        if (mLoading) return;
        mLoading = true;
        showSkeleton(true);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<AppEntry> result = new ArrayList<AppEntry>();
                try {
                    PackageManager pm = ctx.getPackageManager();
                    List<ApplicationInfo> installed = pm.getInstalledApplications(0);
                    for (ApplicationInfo ai : installed) {
                        if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
                        if (ctx.getPackageName().equals(ai.packageName)) continue;
                        CharSequence lblCs = pm.getApplicationLabel(ai);
                        String lbl = lblCs != null ? lblCs.toString() : ai.packageName;
                        boolean isGame = (ai.category == ApplicationInfo.CATEGORY_GAME)
                            || ((ai.flags & ApplicationInfo.FLAG_IS_GAME) != 0);
                        result.add(new AppEntry(ai.packageName, lbl, isGame));
                    }
                } catch (Throwable ignored) {}
                mMain.post(new Runnable() {
                    @Override
                    public void run() {
                        mLoading = false;
                        mAllApps.clear();
                        mAllApps.addAll(result);
                        applyFilterAndSort();
                        showSkeleton(false);
                    }
                });
            }
        }, "KlimtX-ScanApps").start();
    }

    private void applyFilterAndSort() {
        final KlimtConfig cfg = mHost.getConfig();
        mFilteredApps.clear();
        for (AppEntry e : mAllApps) {
            boolean selected = cfg.gameList.contains(e.pkg);
            if (mFilter == 1 && !selected) continue;
            if (mFilter == 2 && !e.isGame) continue;
            if (!mQuery.isEmpty()
                && !e.label.toLowerCase(Locale.ROOT).contains(mQuery)
                && !e.pkg.toLowerCase(Locale.ROOT).contains(mQuery)) {
                continue;
            }
            mFilteredApps.add(e);
        }
        // Strict sort order: Selected > Game > App, then alphabetical by label
        Collections.sort(mFilteredApps, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                boolean sa = cfg.gameList.contains(a.pkg);
                boolean sb = cfg.gameList.contains(b.pkg);
                if (sa != sb) return sa ? -1 : 1;
                if (a.isGame != b.isGame) return a.isGame ? -1 : 1;
                return a.label.compareToIgnoreCase(b.label);
            }
        });
        mCountPill.setText(String.valueOf(cfg.gameList.size()));
        mAdapter.notifyDataSetChanged();
    }

    private void loadIconLazy(final Context ctx, final ImageView iv, final String pkg) {
        Drawable cached = mIconCache.get(pkg);
        if (cached != null) {
            iv.setImageDrawable(cached);
            return;
        }
        iv.setImageDrawable(null);
        iv.setTag(pkg);
        if (mIconPool.isShutdown()) return;
        mIconPool.execute(new Runnable() {
            @Override
            public void run() {
                Drawable d = null;
                try {
                    d = ctx.getPackageManager().getApplicationIcon(pkg);
                } catch (Throwable ignored) {}
                if (d != null) {
                    mIconCache.put(pkg, d);
                    final Drawable icon = d;
                    mMain.post(new Runnable() {
                        @Override
                        public void run() {
                            if (pkg.equals(iv.getTag())) {
                                iv.setImageDrawable(icon);
                            }
                        }
                    });
                }
            }
        });
    }

    private final class AppAdapter extends BaseAdapter {
        private final Context mCtx;

        AppAdapter(Context ctx) {
            mCtx = ctx;
        }

        @Override public int getCount() { return mFilteredApps.size(); }
        @Override public Object getItem(int position) { return mFilteredApps.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            RowHolder h;
            if (convertView == null) {
                LinearLayout row = UiKit.makeRow(mCtx);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, UiKit.dp(mCtx, 8), 0, UiKit.dp(mCtx, 8));

                ImageView iv = new ImageView(mCtx);
                LayoutParams ilp = new LayoutParams(UiKit.dp(mCtx, 36), UiKit.dp(mCtx, 36));
                ilp.rightMargin = UiKit.dp(mCtx, 10);
                row.addView(iv, ilp);

                LinearLayout meta = new LinearLayout(mCtx);
                meta.setOrientation(LinearLayout.VERTICAL);
                LinearLayout titleLine = UiKit.makeRow(mCtx);
                TextView nameTv = new TextView(mCtx);
                nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                nameTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                nameTv.setTextColor(ThemeState.textPrimary());
                titleLine.addView(nameTv);

                TextView gt = UiKit.makePill(mCtx, Strings.gameTag(), ThemeState.accent(), ThemeState.accentSoft());
                gt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
                LayoutParams glp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                glp.leftMargin = UiKit.dp(mCtx, 6);
                titleLine.addView(gt, glp);

                TextView pkgTv = UiKit.makeDesc(mCtx, "");
                pkgTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
                pkgTv.setTypeface(Typeface.MONOSPACE, Typeface.NORMAL);
                meta.addView(titleLine);
                meta.addView(pkgTv);
                row.addView(meta, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                Switch sw = new Switch(mCtx);
                row.addView(sw);

                h = new RowHolder();
                h.icon = iv;
                h.name = nameTv;
                h.gameBadge = gt;
                h.pkg = pkgTv;
                h.toggle = sw;
                row.setTag(h);
                convertView = row;
            } else {
                h = (RowHolder) convertView.getTag();
            }

            final AppEntry e = mFilteredApps.get(position);
            final KlimtConfig cfg = mHost.getConfig();
            boolean selected = cfg.gameList.contains(e.pkg);

            h.name.setText(e.label);
            h.pkg.setText(e.pkg);
            h.gameBadge.setVisibility(e.isGame ? View.VISIBLE : View.GONE);
            h.toggle.setOnCheckedChangeListener(null);
            h.toggle.setChecked(selected);
            h.toggle.setOnCheckedChangeListener((bv, isChecked) -> {
                ThemeState.hapticTap(bv);
                if (isChecked) cfg.gameList.add(e.pkg);
                else cfg.gameList.remove(e.pkg);
                mHost.onGameWatcherConfigChanged();
                applyFilterAndSort();
            });

            loadIconLazy(mCtx, h.icon, e.pkg);
            return convertView;
        }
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
