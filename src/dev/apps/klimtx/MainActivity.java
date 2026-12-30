package dev.apps.klimtx;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import dev.apps.klimtx.core.CapabilityManager;
import dev.apps.klimtx.core.KernelController;
import dev.apps.klimtx.core.KlimtConfig;
import dev.apps.klimtx.grip.GripCallService;
import dev.apps.klimtx.service.GameWatcherService;
import dev.apps.klimtx.ui.Strings;
import dev.apps.klimtx.ui.ThemeState;
import dev.apps.klimtx.ui.components.UiKit;
import dev.apps.klimtx.ui.glass.AppBarBlurView;
import dev.apps.klimtx.ui.glass.AuroraBackgroundView;
import dev.apps.klimtx.ui.glass.FloatingBar;
import dev.apps.klimtx.ui.glass.PillButton;
import dev.apps.klimtx.ui.pages.CameraPage;
import dev.apps.klimtx.ui.pages.ChargingPage;
import dev.apps.klimtx.ui.pages.FeaturesTabView;
import dev.apps.klimtx.ui.pages.GamesPage;
import dev.apps.klimtx.ui.pages.GripAwarePage;
import dev.apps.klimtx.ui.pages.HomeTabView;
import dev.apps.klimtx.ui.pages.LanguagePage;
import dev.apps.klimtx.ui.pages.PerformancePage;
import dev.apps.klimtx.ui.pages.SettingsTabView;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int TAB_HOME = 0;
    private static final int TAB_FEATURES = 1;
    private static final int TAB_SETTINGS = 2;

    private static final int SUB_NONE = 0;
    private static final int SUB_CHARGING = 1;
    private static final int SUB_PERFORMANCE = 2;
    private static final int SUB_GAMES = 3;
    private static final int SUB_LANGUAGE = 4;
    private static final int SUB_GRIP_AWARE = 5;
    private static final int SUB_CAMERA = 6;

    private final ExecutorService mIo = Executors.newSingleThreadExecutor();
    private final Handler mMain = new Handler(Looper.getMainLooper());

    private KlimtConfig mConfig;
    private CapabilityManager.Status mCap;
    private KernelController.TelemetrySnapshot mLastSnap;

    private int mActiveTab = TAB_HOME;
    private int mSubPage = SUB_NONE;
    private int mSubReturnTab = TAB_FEATURES;
    private boolean mPendingBypassEdit = false;
    private boolean mPendingProfileEdit = false;
    private boolean mLastRenderedGameBypass = false;
    private int mLastRenderedGameProf = 0;

    private FrameLayout mRoot;
    private ScrollView mScroll;
    private FrameLayout mPageSlot;
    private AppBarBlurView mAppBarBlur;
    private LinearLayout mHeaderRow;
    private TextView mHeaderTitle;
    private ImageView mHeaderLogo;
    private PillButton mBackBtn;
    private FloatingBar mFloatingBar;

    private HomeTabView mHomeView;
    private FeaturesTabView mFeaturesView;
    private SettingsTabView mSettingsView;
    private ChargingPage mChargingPage;
    private PerformancePage mPerformancePage;
    private GamesPage mGamesPage;
    private GripAwarePage mGripAwarePage;
    private CameraPage mCameraPage;

    private int mTopInset = 0;
    private int mBottomInset = 0;
    private boolean mPolling = false;

    private final Runnable mPollTask = new Runnable() {
        @Override
        public void run() {
            if (!mPolling) return;
            refreshTelemetryAsync();
            mMain.postDelayed(this, mConfig.pollMs);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mConfig = KlimtConfig.load(this);
        ThemeState.resolve(this, mConfig.themeMode, mConfig.accentMode);
        ThemeState.sAppHaptics = mConfig.haptics;
        Strings.resolve(mConfig.langMode);
        mCap = CapabilityManager.getCached();

        configureEdgeToEdge();
        buildShell();
        showScreen();

        // Request POST_NOTIFICATIONS on Android 13+ so game heads-up alerts work
        if (Build.VERSION.SDK_INT >= 33
            && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            try {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1001);
            } catch (Throwable ignored) {}
        }

        // Check Root / LSPosed / Aureum Kernel asynchronously on startup (never blocks UI)
        mIo.execute(new Runnable() {
            @Override
            public void run() {
                final CapabilityManager.Status st = CapabilityManager.refresh();
                if (st.hasRoot) {
                    KlimtConfig.syncFromModuleStorage(MainActivity.this, mConfig);
                }
                if (st.hasRoot && Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    dev.apps.klimtx.core.RootShell.exec("pm grant dev.apps.klimtx android.permission.POST_NOTIFICATIONS", 2500L);
                }
                mMain.post(new Runnable() {
                    @Override
                    public void run() {
                        mCap = st;
                        if (mHomeView != null) mHomeView.renderCapabilities(st);
                        if (mFeaturesView != null) mFeaturesView.refreshRequirements(st);
                        GameWatcherService.syncState(MainActivity.this);
                        GripCallService.syncState(MainActivity.this);
                    }
                });
                final KernelController.TelemetrySnapshot snap = KernelController.readSnapshot(MainActivity.this, st);
                mMain.post(new Runnable() {
                    @Override
                    public void run() {
                        mLastSnap = snap;
                        if (mHomeView != null) mHomeView.renderTelemetry(snap);
                        if (mPerformancePage != null) mPerformancePage.updateEffectiveCaps(snap);
                    }
                });
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        mPolling = true;
        mMain.removeCallbacks(mPollTask);
        mMain.postDelayed(mPollTask, 500L);
        if (mSubPage == SUB_GRIP_AWARE && mGripAwarePage != null) {
            mConfig = KlimtConfig.load(this);
            mGripAwarePage.refresh(this, new GripAwarePage.Host() {
                @Override public KlimtConfig getConfig() { return mConfig; }
                @Override public void onGripConfigChanged() {
                    mConfig.save(MainActivity.this);
                    GripCallService.syncState(MainActivity.this);
                }
            });
        }
    }

    @Override
    protected void onPause() {
        mPolling = false;
        mMain.removeCallbacks(mPollTask);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        mPolling = false;
        mMain.removeCallbacksAndMessages(null);
        mIo.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (mSubPage != SUB_NONE) {
            navigateBackFromSub();
            return;
        }
        super.onBackPressed();
    }

    private void openSubPage(int subPage, int returnTab) {
        mSubReturnTab = returnTab;
        mSubPage = subPage;
        showScreen();
    }

    private void navigateBackFromSub() {
        mSubPage = SUB_NONE;
        mActiveTab = mSubReturnTab;
        if (mFloatingBar != null) {
            mFloatingBar.setSelectedIndex(mActiveTab, false);
        }
        showScreen();
    }

    private void configureEdgeToEdge() {
        Window w = getWindow();
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) {
            w.setNavigationBarContrastEnforced(false);
        }
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
        if (ThemeState.sIsLightTheme && Build.VERSION.SDK_INT >= 26) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        w.getDecorView().setSystemUiVisibility(flags);
    }

    private void buildShell() {
        mRoot = new FrameLayout(this);
        mRoot.setBackgroundColor(ThemeState.bg());

        // Aurora shader background from HyperZen
        AuroraBackgroundView aurora = new AuroraBackgroundView(this);
        mRoot.addView(aurora, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Scrollable content area
        mScroll = new ScrollView(this);
        mScroll.setVerticalScrollBarEnabled(false);
        mScroll.setClipToPadding(false);
        mPageSlot = new FrameLayout(this);
        mScroll.addView(mPageSlot, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        mRoot.addView(mScroll, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Top AppBar blur view from HyperZen
        mAppBarBlur = new AppBarBlurView(this, ThemeState.bg(), !ThemeState.sIsLightTheme, 1.0f);
        final FrameLayout.LayoutParams blurLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, UiKit.dp(this, 88));
        blurLp.gravity = Gravity.TOP;
        mRoot.addView(mAppBarBlur, blurLp);

        // Collapse & fade title bar smoothly on scroll
        final float collapseDist = UiKit.dp(this, 72);
        final float pivotX = UiKit.dp(this, 16);
        final float maxShiftY = UiKit.dp(this, 20);
        mScroll.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            @Override
            public void onScrollChange(View v, int scrollX, int scrollY, int oldScrollX, int oldScrollY) {
                float t = Math.max(0f, Math.min(1f, scrollY / collapseDist));
                mHeaderRow.setPivotX(pivotX);
                mHeaderRow.setPivotY(mHeaderRow.getHeight() * 0.5f);
                mHeaderRow.setAlpha(1f - t);
                mHeaderRow.setScaleX(1f - 0.16f * t);
                mHeaderRow.setScaleY(1f - 0.16f * t);
                mHeaderRow.setTranslationY(-maxShiftY * t);
                mHeaderRow.setVisibility(t >= 0.99f ? View.INVISIBLE : View.VISIBLE);
                mAppBarBlur.setAlpha(1f - t);
            }
        });

        // Top Header row (logo + title only; Back button sits at bottom in place of FloatingBar)
        mHeaderRow = new LinearLayout(this);
        mHeaderRow.setOrientation(LinearLayout.HORIZONTAL);
        mHeaderRow.setGravity(Gravity.CENTER_VERTICAL);
        mHeaderRow.setPadding(UiKit.dp(this, 16), UiKit.dp(this, 10), UiKit.dp(this, 16), UiKit.dp(this, 10));

        mHeaderLogo = new ImageView(this);
        mHeaderLogo.setImageResource(R.drawable.ic_klimtx_logo);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(UiKit.dp(this, 30), UiKit.dp(this, 30));
        llp.rightMargin = UiKit.dp(this, 10);
        mHeaderRow.addView(mHeaderLogo, llp);

        mHeaderTitle = new TextView(this);
        mHeaderTitle.setText("KlimtX");
        mHeaderTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        mHeaderTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        mHeaderTitle.setTextColor(ThemeState.textPrimary());
        mHeaderRow.addView(mHeaderTitle);

        final FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.gravity = Gravity.TOP;
        mRoot.addView(mHeaderRow, hlp);

        // Floating glass bottom bar from HyperZen (3 tabs: Home, Features, Settings)
        mFloatingBar = new FloatingBar(this);
        mFloatingBar.setPullUpEnabled(false);
        android.graphics.drawable.GradientDrawable barScrim = new android.graphics.drawable.GradientDrawable();
        barScrim.setCornerRadius(UiKit.dp(this, 30));
        barScrim.setColor(ThemeState.sIsLightTheme ? Color.parseColor("#D9F8FAFC") : Color.parseColor("#CC0F172A"));
        barScrim.setStroke(UiKit.dp(this, 1), ThemeState.borderSubtle());
        mFloatingBar.setBackground(barScrim);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int barW = Math.min(dm.widthPixels - UiKit.dp(this, 36), UiKit.dp(this, 340));
        mFloatingBar.setTabs(
            new String[]{Strings.tabHome(), Strings.tabFeatures(), Strings.tabSettings()},
            new int[]{0, 2, 5},
            mActiveTab,
            barW,
            false
        );
        mFloatingBar.setOnTabSelectedListener(new FloatingBar.OnTabSelectedListener() {
            @Override
            public void onTabSelected(int index) {
                if (mActiveTab == index && mSubPage == SUB_NONE) return;
                ThemeState.hapticTap(mFloatingBar);
                mActiveTab = index;
                mSubPage = SUB_NONE;
                showScreen();
            }
        });
        final FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(barW, UiKit.dp(this, 60));
        flp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        flp.bottomMargin = UiKit.dp(this, 16);
        mRoot.addView(mFloatingBar, flp);

        // Floating Back pill button occupying FloatingBar's position on sub-pages (theme-synced)
        mBackBtn = new PillButton(this, "<  " + Strings.tabFeatures(), 0);
        mBackBtn.setVisibility(View.GONE);
        mBackBtn.setMinimumWidth(UiKit.dp(this, 180));
        android.graphics.drawable.GradientDrawable backScrim = new android.graphics.drawable.GradientDrawable();
        backScrim.setCornerRadius(UiKit.dp(this, 30));
        backScrim.setColor(ThemeState.sIsLightTheme ? Color.parseColor("#E6FFFFFF") : Color.parseColor("#CC0F172A"));
        backScrim.setStroke(UiKit.dp(this, 1), ThemeState.borderSubtle());
        mBackBtn.setBackground(backScrim);
        mBackBtn.setTextColor(ThemeState.textPrimary());
        mBackBtn.setOnClickListener(v -> {
            ThemeState.hapticTap(v);
            navigateBackFromSub();
        });
        final FrameLayout.LayoutParams bbp = new FrameLayout.LayoutParams(
            UiKit.dp(this, 196), UiKit.dp(this, 54));
        bbp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        bbp.bottomMargin = UiKit.dp(this, 16);
        mRoot.addView(mBackBtn, bbp);

        // Handle system bar insets cleanly
        mRoot.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                mTopInset = insets.getSystemWindowInsetTop();
                mBottomInset = insets.getSystemWindowInsetBottom();
                hlp.topMargin = mTopInset;
                mHeaderRow.setLayoutParams(hlp);
                blurLp.height = mTopInset + UiKit.dp(MainActivity.this, 56);
                mAppBarBlur.setLayoutParams(blurLp);
                flp.bottomMargin = mBottomInset + UiKit.dp(MainActivity.this, 14);
                mFloatingBar.setLayoutParams(flp);
                bbp.bottomMargin = mBottomInset + UiKit.dp(MainActivity.this, 14);
                mBackBtn.setLayoutParams(bbp);
                applyScrollPadding();
                return insets;
            }
        });

        setContentView(mRoot);
        applyScrollPadding();
    }

    private void applyScrollPadding() {
        int padH = UiKit.dp(this, 14);
        int padTop = mTopInset + UiKit.dp(this, 62);
        // Always reserve bottom clearance for FloatingBar or bottom Back pill button
        int padBot = mBottomInset + UiKit.dp(this, 96);
        mScroll.setPadding(padH, padTop, padH, padBot);
    }

    private void showScreen() {
        mPageSlot.removeAllViews();
        boolean inSub = mSubPage != SUB_NONE;

        mBackBtn.setVisibility(inSub ? View.VISIBLE : View.GONE);
        mHeaderLogo.setVisibility(inSub ? View.GONE : View.VISIBLE);
        mFloatingBar.setVisibility(inSub ? View.GONE : View.VISIBLE);
        if (inSub) {
            String backTarget = mSubReturnTab == TAB_HOME ? Strings.tabHome()
                : (mSubReturnTab == TAB_SETTINGS ? Strings.tabSettings() : Strings.tabFeatures());
            mBackBtn.setText("<  " + backTarget);
            mBackBtn.setTextColor(ThemeState.textPrimary());
        }
        // Reset collapsing header state on screen switch
        mHeaderRow.setAlpha(1f);
        mHeaderRow.setScaleX(1f);
        mHeaderRow.setScaleY(1f);
        mHeaderRow.setTranslationY(0f);
        mHeaderRow.setVisibility(View.VISIBLE);
        mAppBarBlur.setAlpha(1f);
        applyScrollPadding();
        mScroll.scrollTo(0, 0);

        if (mSubPage == SUB_LANGUAGE) {
            mHeaderTitle.setText(Strings.languagePageTitle());
            mPageSlot.addView(new LanguagePage(this, new LanguagePage.Host() {
                @Override public String getCurrentLangMode() { return mConfig.langMode; }
                @Override
                public void onLanguageSelected(String langMode) {
                    mConfig.langMode = langMode;
                    mConfig.save(MainActivity.this);
                    recreate();
                }
            }));
            return;
        }

        if (mSubPage == SUB_CHARGING) {
            mHeaderTitle.setText(Strings.featChargingTitle());
            if (mChargingPage == null) {
                mChargingPage = new ChargingPage(this, new ChargingPage.Host() {
                    @Override public KlimtConfig getConfig() { return mConfig; }
                    @Override public boolean isGameBypassActive() { return isGameBypassOverriding(); }
                    @Override public boolean isPendingBypassEdit() { return mPendingBypassEdit; }
                    @Override public void onChargingChanged() { persistAndApplyCharging(); }
                    @Override public void onGameWatcherConfigChanged() { persistAndSyncWatcher(); }
                });
            } else {
                mChargingPage.refresh(this, new ChargingPage.Host() {
                    @Override public KlimtConfig getConfig() { return mConfig; }
                    @Override public boolean isGameBypassActive() { return isGameBypassOverriding(); }
                    @Override public boolean isPendingBypassEdit() { return mPendingBypassEdit; }
                    @Override public void onChargingChanged() { persistAndApplyCharging(); }
                    @Override public void onGameWatcherConfigChanged() { persistAndSyncWatcher(); }
                });
            }
            mPageSlot.addView(mChargingPage);
            return;
        }
        if (mSubPage == SUB_PERFORMANCE) {
            mHeaderTitle.setText(Strings.featPerfTitle());
            if (mPerformancePage == null) {
                mPerformancePage = new PerformancePage(this, new PerformancePage.Host() {
                    @Override public KlimtConfig getConfig() { return mConfig; }
                    @Override public int getGameProfileActive() { return activeGameProfile(); }
                    @Override public String getGameCustomIdActive() { return GameWatcherService.sGameCustomIdActive; }
                    @Override public boolean isPendingProfileEdit() { return mPendingProfileEdit; }
                    @Override public KernelController.TelemetrySnapshot getLastSnapshot() { return mLastSnap; }
                    @Override public void onApplyProfile(KlimtConfig.PerfProfile p) { applyProfile(p); }
                    @Override public void onUnleashChanged(boolean enabled) { applyUnleash(enabled); }
                    @Override public void onProfilesModified() {
                        mConfig.save(MainActivity.this);
                        if (mHomeView != null) mHomeView.renderQuickControls();
                        if (mCap.hasRoot) mIo.execute(() -> KlimtConfig.syncToModuleStorage(mConfig));
                    }
                });
            } else {
                mPerformancePage.refresh(this);
            }
            mPageSlot.addView(mPerformancePage);
            return;
        }
        if (mSubPage == SUB_GRIP_AWARE) {
            mHeaderTitle.setText(Strings.featGripTitle());
            GripAwarePage.Host gHost = new GripAwarePage.Host() {
                @Override public KlimtConfig getConfig() { return mConfig; }
                @Override public void onGripConfigChanged() {
                    mConfig.save(MainActivity.this);
                    GripCallService.syncState(MainActivity.this);
                }
            };
            if (mGripAwarePage == null) {
                mGripAwarePage = new GripAwarePage(this, gHost);
            } else {
                mGripAwarePage.refresh(this, gHost);
            }
            mPageSlot.addView(mGripAwarePage);
            return;
        }
        if (mSubPage == SUB_CAMERA) {
            mHeaderTitle.setText(Strings.featCameraTitle());
            CameraPage.Host cHost = new CameraPage.Host() {
                @Override public KlimtConfig getConfig() { return mConfig; }
                @Override public void onCameraConfigChanged() {
                    mConfig.save(MainActivity.this);
                }
            };
            if (mCameraPage == null) {
                mCameraPage = new CameraPage(this, cHost);
            } else {
                mCameraPage.refresh(this, cHost);
            }
            mPageSlot.addView(mCameraPage);
            return;
        }
        if (mSubPage == SUB_GAMES) {
            mHeaderTitle.setText(Strings.featGamesTitle());
            if (mGamesPage == null) {
                mGamesPage = new GamesPage(this, new GamesPage.Host() {
                    @Override public KlimtConfig getConfig() { return mConfig; }
                    @Override public void onGameWatcherConfigChanged() { persistAndSyncWatcher(); }
                });
            } else {
                mGamesPage.updateLiveStatus();
            }
            mPageSlot.addView(mGamesPage);
            return;
        }

        // Root Tabs
        if (mActiveTab == TAB_HOME) {
            mHeaderTitle.setText("KlimtX");
            if (mHomeView == null) {
                mHomeView = new HomeTabView(this, new HomeTabView.Host() {
                    @Override public KlimtConfig getConfig() { return mConfig; }
                    @Override public boolean isGameBypassActive() { return isGameBypassOverriding(); }
                    @Override public int getGameProfileActive() { return activeGameProfile(); }
                    @Override public String getGameCustomIdActive() { return GameWatcherService.sGameCustomIdActive; }
                    @Override public boolean isPendingBypassEdit() { return mPendingBypassEdit; }
                    @Override public boolean isPendingProfileEdit() { return mPendingProfileEdit; }
                    @Override
                    public void onToggleBypass() {
                        mConfig.bypassEnable = mConfig.bypassEnable == 1 ? 0 : 1;
                        persistAndApplyCharging();
                    }
                    @Override
                    public void onToggleUnlockCharger() {
                        if (mConfig.unlockChargerEnable == 1) {
                            mConfig.unlockChargerEnable = 0;
                            persistAndApplyCharging();
                        } else {
                            UiKit.showConfirm(MainActivity.this, Strings.unlockWarnTitle(),
                                Strings.unlockWarnMsg(mConfig.unlockChargerTarget, mConfig.unlockChargerMaxTemp),
                                Strings.confirm(), () -> {
                                    mConfig.unlockChargerEnable = 1;
                                    persistAndApplyCharging();
                                });
                        }
                    }
                    @Override public void onSelectProfile(KlimtConfig.PerfProfile p) { applyProfile(p); }
                    @Override public void onToggleCore(int coreId, boolean nextOnline) { toggleCore(coreId, nextOnline); }
                    @Override
                    public void onOpenCharging() {
                        if (mCap.hasRoot && mCap.aureumKernel) {
                            openSubPage(SUB_CHARGING, TAB_HOME);
                        }
                    }
                    @Override
                    public void onOpenGames() {
                        if (mCap.hasRoot && mCap.aureumKernel) {
                            openSubPage(SUB_GAMES, TAB_HOME);
                        }
                    }
                    @Override public void onShowStatusDetails() { showStatusDialog(); }
                });
            }
            mHomeView.renderCapabilities(mCap);
            if (mLastSnap != null) mHomeView.renderTelemetry(mLastSnap);
            mPageSlot.addView(mHomeView);
        } else if (mActiveTab == TAB_FEATURES) {
            mHeaderTitle.setText(Strings.tabFeatures());
            if (mFeaturesView == null) {
                mFeaturesView = new FeaturesTabView(this, new FeaturesTabView.Host() {
                    @Override public void onOpenCharging() { openSubPage(SUB_CHARGING, TAB_FEATURES); }
                    @Override public void onOpenPerformance() { openSubPage(SUB_PERFORMANCE, TAB_FEATURES); }
                    @Override public void onOpenGames() { openSubPage(SUB_GAMES, TAB_FEATURES); }
                    @Override public void onOpenGripAware() { openSubPage(SUB_GRIP_AWARE, TAB_FEATURES); }
                    @Override public void onOpenCamera() { openSubPage(SUB_CAMERA, TAB_FEATURES); }
                });
            } else {
                mFeaturesView.refreshRequirements(mCap);
            }
            mPageSlot.addView(mFeaturesView);
        } else {
            mHeaderTitle.setText(Strings.tabSettings());
            mSettingsView = new SettingsTabView(this, new SettingsTabView.Host() {
                @Override public KlimtConfig getConfig() { return mConfig; }
                @Override
                public void onThemeChanged(int mode) {
                    mConfig.themeMode = mode;
                    mConfig.save(MainActivity.this);
                    recreate();
                }
                @Override
                public void onAccentChanged(String accentMode) {
                    mConfig.accentMode = accentMode;
                    mConfig.save(MainActivity.this);
                    recreate();
                }
                @Override
                public void onOpenLanguagePage() {
                    openSubPage(SUB_LANGUAGE, TAB_SETTINGS);
                }
                @Override
                public void onPollRateChanged(int ms) {
                    mConfig.pollMs = ms;
                    mConfig.save(MainActivity.this);
                    mHomeView = null;
                    showScreen();
                }
                @Override
                public void onHapticsChanged(boolean enabled) {
                    mConfig.haptics = enabled;
                    ThemeState.sAppHaptics = enabled;
                    mConfig.save(MainActivity.this);
                }
                @Override public void onRequestDiagnostics() { showDiagnosticsDialog(); }
                @Override
                public void onResetDefaults() {
                    KlimtConfig.resetDefaults(MainActivity.this);
                    recreate();
                }
            });
            mPageSlot.addView(mSettingsView);
        }
    }

    private void refreshTelemetryAsync() {
        final CapabilityManager.Status cap = mCap;
        mIo.execute(new Runnable() {
            @Override
            public void run() {
                final KernelController.TelemetrySnapshot snap = KernelController.readSnapshot(MainActivity.this, cap);
                mMain.post(new Runnable() {
                    @Override
                    public void run() {
                        mLastSnap = snap;
                        boolean curGameBp = isGameBypassOverriding();
                        int curGameProf = activeGameProfile();
                        boolean stateChanged = (curGameBp != mLastRenderedGameBypass) || (curGameProf != mLastRenderedGameProf);
                        if (!curGameBp) mPendingBypassEdit = false;
                        if (curGameProf == 0) mPendingProfileEdit = false;
                        mLastRenderedGameBypass = curGameBp;
                        mLastRenderedGameProf = curGameProf;
                        if (mHomeView != null && mActiveTab == TAB_HOME && mSubPage == SUB_NONE) {
                            if (stateChanged) mHomeView.renderQuickControls();
                            mHomeView.renderTelemetry(snap);
                        }
                        if (mPerformancePage != null && mSubPage == SUB_PERFORMANCE) {
                            mPerformancePage.updateEffectiveCaps(snap);
                        }
                        if (mGamesPage != null && mSubPage == SUB_GAMES) {
                            mGamesPage.updateLiveStatus();
                        }
                    }
                });
            }
        });
    }

    private boolean isGameBypassOverriding() {
        return GameWatcherService.sGameBypassActive || (mLastSnap != null && mLastSnap.bypassAutoLive);
    }

    private int activeGameProfile() {
        if (GameWatcherService.sGameProfileActive > 0) return GameWatcherService.sGameProfileActive;
        return mLastSnap != null ? mLastSnap.autoProfileLive : 0;
    }

    private void persistAndApplyCharging() {
        mConfig.save(this);
        final boolean deferred = isGameBypassOverriding();
        if (deferred) {
            mPendingBypassEdit = true;
        }
        if (mHomeView != null) mHomeView.renderQuickControls();
        mIo.execute(() -> {
            if (mCap.hasRoot) KlimtConfig.syncToModuleStorage(mConfig);
            if (!deferred) {
                KernelController.applyCharging(mConfig);
            }
            refreshTelemetryAsync();
        });
    }

    private void persistAndSyncWatcher() {
        mConfig.save(this);
        if (mCap.hasRoot) mIo.execute(() -> KlimtConfig.syncToModuleStorage(mConfig));
        GameWatcherService.syncState(this);
    }

    private void applyProfile(final KlimtConfig.PerfProfile p) {
        mConfig.applyProfileSpec(p);
        mConfig.save(this);
        final boolean deferred = activeGameProfile() > 0;
        if (deferred) {
            mPendingProfileEdit = true;
        }
        if (mHomeView != null) mHomeView.renderQuickControls();
        mIo.execute(() -> {
            if (mCap.hasRoot) KlimtConfig.syncToModuleStorage(mConfig);
            if (!deferred) {
                KernelController.applyPerformance(mConfig);
            }
            refreshTelemetryAsync();
        });
    }

    private void applyUnleash(final boolean enabled) {
        mConfig.unleashMode = enabled ? 1 : 0;
        mConfig.save(this);
        mIo.execute(() -> {
            if (mCap.hasRoot) KlimtConfig.syncToModuleStorage(mConfig);
            KernelController.applyUnleashMode(MainActivity.this, mConfig, enabled);
            refreshTelemetryAsync();
        });
    }

    private void toggleCore(final int coreId, final boolean nextOnline) {
        if (mHomeView == null || mHomeView.isCoreBusy()) return;
        mHomeView.setCoreBusy(coreId);
        final CapabilityManager.Status cap = mCap;
        mIo.execute(() -> {
            final String err = KernelController.toggleCore(coreId, nextOnline);
            final KernelController.TelemetrySnapshot snap = KernelController.readSnapshot(MainActivity.this, cap);
            mMain.post(() -> {
                if (mHomeView != null) {
                    mHomeView.clearCoreBusy();
                    mLastSnap = snap;
                    mHomeView.renderTelemetry(snap);
                }
                if (err != null) {
                    String msg = "boot_cpu_protected".equals(err) ? Strings.coreBootProtected()
                        : ("min_cores_guard".equals(err) ? Strings.coreMinGuard() : Strings.coreWriteFailed());
                    Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void showStatusDialog() {
        StringBuilder sb = new StringBuilder();
        sb.append("Device: ").append(mCap.deviceName).append('\n');
        sb.append("OS: ").append(mCap.osInfo).append('\n');
        sb.append("Kernel: ").append(mCap.kernelName).append('\n');
        sb.append('\n');
        sb.append("Root: ").append(mCap.hasRoot ? Strings.active() : Strings.missing()).append('\n');
        sb.append("LSPosed: ").append(mCap.lsposedActive ? Strings.active() : Strings.missing()).append('\n');
        sb.append("Aureum Kernel: ").append(mCap.aureumKernel ? Strings.active() : Strings.missing()).append('\n');
        if (mCap.scopeDbReadable) {
            sb.append("LSPosed Scopes: ").append(mCap.lsposedScopes.isEmpty() ? "(none)" : mCap.lsposedScopes.toString()).append('\n');
        }
        UiKit.showInfo(this, Strings.scopeDetailsTitle(), sb.toString());
    }

    private void showDiagnosticsDialog() {
        mIo.execute(() -> {
            final String diag = KernelController.collectDiagnostics(MainActivity.this);
            mMain.post(() -> {
                new AlertDialog.Builder(MainActivity.this,
                    ThemeState.sIsLightTheme ? android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
                        : android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(Strings.exportDiag())
                    .setMessage(diag)
                    .setPositiveButton(Strings.copy(), (d, w) -> SettingsTabView.copyToClipboard(MainActivity.this, "KlimtX Diag", diag))
                    .setNegativeButton(Strings.close(), null)
                    .show();
            });
        });
    }
}
