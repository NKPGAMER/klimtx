package dev.apps.klimtx.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import dev.apps.klimtx.core.KlimtConfig;
import dev.apps.klimtx.grip.GripEngine;
import dev.apps.klimtx.grip.GripNativeEngine;
import dev.apps.klimtx.grip.GripProfile;
import dev.apps.klimtx.grip.GripSensorEngine;
import dev.apps.klimtx.ui.components.UiKit;
import dev.apps.klimtx.ui.glass.AuroraBackgroundView;
import java.util.ArrayList;
import java.util.Locale;

public class GripTestActivity extends Activity implements GripEngine.Listener {
    private static final int CALL_RINGING = 0;
    private static final int CALL_ANSWERED = 1;
    private static final int CALL_DECLINED = 2;

    private static final int COLOR_ANSWER = Color.parseColor("#22C55E");
    private static final int COLOR_DECLINE = Color.parseColor("#EF4444");
    private static final int COLOR_GLASS_DARK = Color.parseColor("#D9161E2E");
    private static final int COLOR_PILL_GLASS = Color.parseColor("#CC1E242E");
    private static final int COLOR_GLASS_BORDER = Color.parseColor("#38FFFFFF");

    private KlimtConfig mConfig;
    private GripSensorEngine mEngine;

    private FrameLayout mRoot;
    private LinearLayout mBanner;
    private View mPulseDot;
    private TextView mCallSubtitle;
    private LinearLayout mEdgePill;
    private LinearLayout mTopHud;
    private LinearLayout mSensorCard;
    private LinearLayout mSensorBody;
    private TextView mSideBig;
    private TextView mSideMeta;
    private TextView mGateBadge;
    private ProgressBar mHoldBar;
    private TextView mSensorToggleLabel;
    private TextView mSensorLine1;
    private TextView mSensorLine2;
    private TextView mSensorLine3;
    private TextView mSensorLine4;
    private TextView mLogCountTv;

    private TextView mChipAuto, mChipL, mChipR;
    private TextView mChipGtOff, mChipGtL, mChipGtR;
    private TextView mChipDb150, mChipDb350, mChipDb600;
    private TextView mChipInvert;

    private ObjectAnimator mPulseAnim;
    private AnimatorSet mPillAnim;
    private GripEngine.Side mDisplayedSide = GripEngine.Side.RIGHT;
    private GripEngine.Snapshot mLastSnap;
    private int mCallState = CALL_RINGING;
    private boolean mSensorExpanded = true;
    private int mTopInset = 0;
    private int mBottomInset = 0;
    private int mRootW = 0;
    private int mRootH = 0;
    private boolean mPillAnimRunning = false;
    private boolean mPillDragging = false;

    // Non-blocking full-screen swipe arc recorder
    private final ArrayList<Float> mSwipePts = new ArrayList<Float>(128);
    private float mSwipeDownX, mSwipeDownY;
    private boolean mSwipeMoved;
    private int mTouchSlop;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mConfig = KlimtConfig.load(this);
        ThemeState.resolve(this, mConfig.themeMode, mConfig.accentMode);
        Strings.resolve(mConfig.langMode);
        mTouchSlop = ViewConfiguration.get(this).getScaledTouchSlop();

        mEngine = new GripSensorEngine(this);
        mEngine.setDebounceMs(mConfig.gripDebounceMs);
        mEngine.setInvertTilt(mConfig.gripInvertTilt);
        mEngine.setMultiWindow(Build.VERSION.SDK_INT >= 24 && isInMultiWindowMode());
        mEngine.setListener(this);

        configureFullscreen();
        buildUi();
        startPulse();
    }

    @Override
    public void onMultiWindowModeChanged(boolean isInMultiWindowMode) {
        super.onMultiWindowModeChanged(isInMultiWindowMode);
        if (mEngine != null) mEngine.setMultiWindow(isInMultiWindowMode);
    }

    @Override
    protected void onResume() {
        super.onResume();
        mEngine.reloadProfile(this);
        mEngine.start();
    }

    @Override
    protected void onPause() {
        mEngine.stop();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (mPulseAnim != null) mPulseAnim.cancel();
        if (mPillAnim != null) {
            mPillAnim.removeAllListeners();
            mPillAnim.cancel();
        }
        mEngine.stop();
        super.onDestroy();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (!mPillDragging && mRootW > 0 && mRootH > 0) {
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                mSwipePts.clear();
                mSwipeMoved = false;
                mSwipeDownX = ev.getRawX();
                mSwipeDownY = ev.getRawY();
                addNormPt(mSwipeDownX, mSwipeDownY);
            } else if (act == MotionEvent.ACTION_MOVE) {
                if (!mSwipeMoved && Math.hypot(ev.getRawX() - mSwipeDownX, ev.getRawY() - mSwipeDownY) > mTouchSlop) {
                    mSwipeMoved = true;
                }
                if (mSwipeMoved) {
                    int hist = ev.getHistorySize();
                    for (int i = 0; i < hist; i++) {
                        addNormPt(ev.getHistoricalX(i), ev.getHistoricalY(i));
                    }
                    addNormPt(ev.getRawX(), ev.getRawY());
                }
            } else if ((act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) && mSwipeMoved && mSwipePts.size() >= 8) {
                float[] flat = new float[mSwipePts.size()];
                for (int i = 0; i < flat.length; i++) flat[i] = mSwipePts.get(i);
                mEngine.feedSwipeArc(flat);
                mSwipePts.clear();
                mSwipeMoved = false;
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    private void addNormPt(float x, float y) {
        if (mSwipePts.size() >= 256) return;
        mSwipePts.add(x / mRootW);
        mSwipePts.add(y / mRootH);
    }

    private void configureFullscreen() {
        Window w = getWindow();
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) w.setNavigationBarContrastEnforced(false);
        w.getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        );
    }

    private void buildUi() {
        mRoot = new FrameLayout(this);
        mRoot.setBackgroundColor(Color.parseColor("#070B14"));

        AuroraBackgroundView aurora = new AuroraBackgroundView(this);
        aurora.setAlpha(0.55f);
        mRoot.addView(aurora, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Center swipe-arc hint (clear area for natural thumb swipes)
        TextView swipeHint = new TextView(this);
        swipeHint.setText(Strings.gripSwipeHint());
        swipeHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        swipeHint.setTextColor(Color.parseColor("#55CBD5E1"));
        swipeHint.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams hintLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        hintLp.topMargin = dp(60);
        mRoot.addView(swipeHint, hintLp);

        mBanner = buildHyperOsBanner();
        final FrameLayout.LayoutParams bannerLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bannerLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        bannerLp.leftMargin = dp(12);
        bannerLp.rightMargin = dp(12);
        bannerLp.topMargin = dp(42);
        mRoot.addView(mBanner, bannerLp);

        mTopHud = buildControlHud();
        final FrameLayout.LayoutParams hudLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hudLp.gravity = Gravity.TOP;
        hudLp.leftMargin = dp(16);
        hudLp.rightMargin = dp(16);
        hudLp.topMargin = dp(132);
        mRoot.addView(mTopHud, hudLp);

        mSensorCard = buildSensorDock();
        final FrameLayout.LayoutParams dockLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dockLp.gravity = Gravity.BOTTOM;
        dockLp.leftMargin = dp(16);
        dockLp.rightMargin = dp(16);
        dockLp.bottomMargin = dp(20);
        mRoot.addView(mSensorCard, dockLp);

        mEdgePill = buildHonorEdgePill();
        FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(dp(64), dp(142));
        pillLp.gravity = Gravity.TOP | Gravity.LEFT;
        mRoot.addView(mEdgePill, pillLp);

        mRoot.setOnApplyWindowInsetsListener((v, insets) -> {
            mTopInset = insets.getSystemWindowInsetTop();
            mBottomInset = insets.getSystemWindowInsetBottom();
            bannerLp.topMargin = mTopInset + dp(8);
            mBanner.setLayoutParams(bannerLp);
            hudLp.topMargin = mTopInset + dp(96);
            mTopHud.setLayoutParams(hudLp);
            dockLp.bottomMargin = mBottomInset + dp(14);
            mSensorCard.setLayoutParams(dockLp);
            positionPill(mDisplayedSide, false);
            return insets;
        });

        mRoot.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int nw = r - l;
            int nh = b - t;
            if (nw == mRootW && nh == mRootH) return;
            mRootW = nw;
            mRootH = nh;
            if (!mPillAnimRunning) positionPill(mDisplayedSide, false);
        });

        setContentView(mRoot);
        refreshChips();
        updateCallStateUi();
    }

    private LinearLayout buildHyperOsBanner() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(14), dp(12), dp(12), dp(12));
        card.setElevation(dp(12));
        card.setBackground(glassBg(COLOR_GLASS_DARK, 34, COLOR_GLASS_BORDER));

        FrameLayout avatar = new FrameLayout(this);
        GradientDrawable avBg = new GradientDrawable();
        avBg.setShape(GradientDrawable.OVAL);
        avBg.setColor(Color.parseColor("#24334D"));
        avBg.setStroke(dp(1), Color.parseColor("#33FFFFFF"));
        avatar.setBackground(avBg);
        ImageView avIcon = new ImageView(this);
        avIcon.setImageDrawable(new VectorIcon(VectorIcon.PERSON, Color.parseColor("#E2E8F0")));
        avatar.addView(avIcon, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        card.addView(avatar, new LinearLayout.LayoutParams(dp(44), dp(44)));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams infoLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        infoLp.leftMargin = dp(12);
        infoLp.rightMargin = dp(8);

        TextView name = new TextView(this);
        name.setText("Nguyễn Minh Anh");
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        name.setTextColor(Color.parseColor("#F8FAFC"));
        name.setSingleLine(true);
        info.addView(name);

        LinearLayout subRow = new LinearLayout(this);
        subRow.setOrientation(LinearLayout.HORIZONTAL);
        subRow.setGravity(Gravity.CENTER_VERTICAL);
        mPulseDot = new View(this);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(COLOR_ANSWER);
        mPulseDot.setBackground(dotBg);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(7), dp(7));
        dotLp.rightMargin = dp(6);
        subRow.addView(mPulseDot, dotLp);

        mCallSubtitle = new TextView(this);
        mCallSubtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        mCallSubtitle.setTextColor(Color.parseColor("#CBD5E1"));
        mCallSubtitle.setSingleLine(true);
        subRow.addView(mCallSubtitle);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(2);
        info.addView(subRow, subLp);
        card.addView(info, infoLp);

        View decBtn = makeCircleIconBtn(COLOR_DECLINE, VectorIcon.HANGUP, Strings.gripDecline(), v -> onCallAction(CALL_DECLINED));
        View ansBtn = makeCircleIconBtn(COLOR_ANSWER, VectorIcon.ANSWER, Strings.gripAnswer(), v -> onCallAction(CALL_ANSWERED));
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        btnLp.leftMargin = dp(8);
        card.addView(decBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));
        card.addView(ansBtn, btnLp);
        return card;
    }

    private LinearLayout buildHonorEdgePill() {
        final int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        final LinearLayout pill = new LinearLayout(this) {
            private float mStartRawY;
            private float mStartPillY;

            @Override
            public boolean onInterceptTouchEvent(MotionEvent ev) {
                if (mRootH <= 0) return false;
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        mStartRawY = ev.getRawY();
                        mStartPillY = getY();
                        mPillDragging = false;
                        return false;
                    case MotionEvent.ACTION_MOVE:
                        if (!mPillDragging && Math.abs(ev.getRawY() - mStartRawY) > slop) {
                            mPillDragging = true;
                            animate().scaleX(1.05f).scaleY(1.05f).setDuration(100).start();
                            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                            return true;
                        }
                        return mPillDragging;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        mPillDragging = false;
                        return false;
                }
                return false;
            }

            @Override
            public boolean onTouchEvent(MotionEvent ev) {
                if (mRootH <= 0) return super.onTouchEvent(ev);
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_MOVE:
                        float dy = ev.getRawY() - mStartRawY;
                        float minY = mTopInset + dp(96);
                        float maxY = mRootH - mBottomInset - getHeight() - dp(20);
                        setY(Math.max(minY, Math.min(maxY, mStartPillY + dy)));
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (mPillDragging) {
                            mPillDragging = false;
                            animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                            float centerRatio = (getY() + getHeight() * 0.5f) / Math.max(1f, mRootH);
                            mConfig.gripPillYRatio = Math.max(0.24f, Math.min(0.82f, centerRatio));
                            mConfig.save(GripTestActivity.this);
                            return true;
                        }
                        return true;
                }
                return super.onTouchEvent(ev);
            }
        };
        pill.setOrientation(LinearLayout.VERTICAL);
        pill.setGravity(Gravity.CENTER_HORIZONTAL);
        pill.setPadding(dp(7), dp(9), dp(7), dp(9));
        pill.setElevation(dp(16));
        pill.setBackground(glassBg(COLOR_PILL_GLASS, 34, COLOR_GLASS_BORDER));

        View ans = makeCircleIconBtn(COLOR_ANSWER, VectorIcon.ANSWER, Strings.gripAnswer(), v -> onCallAction(CALL_ANSWERED));
        View dec = makeCircleIconBtn(COLOR_DECLINE, VectorIcon.HANGUP, Strings.gripDecline(), v -> onCallAction(CALL_DECLINED));
        pill.addView(ans, new LinearLayout.LayoutParams(dp(50), dp(50)));
        LinearLayout.LayoutParams decLp = new LinearLayout.LayoutParams(dp(50), dp(50));
        decLp.topMargin = dp(22);
        pill.addView(dec, decLp);
        return pill;
    }

    private LinearLayout buildControlHud() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setBackground(glassBg(COLOR_GLASS_DARK, 22, Color.parseColor("#24FFFFFF")));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout sideWrap = new LinearLayout(this);
        sideWrap.setOrientation(LinearLayout.VERTICAL);
        mSideBig = new TextView(this);
        mSideBig.setText(Strings.gripSideUnknown());
        mSideBig.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        mSideBig.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        mSideBig.setTextColor(Color.parseColor("#F8FAFC"));
        mSideBig.setSingleLine(true);
        sideWrap.addView(mSideBig);

        mSideMeta = new TextView(this);
        mSideMeta.setText("0% · +0.00 · none · p=U");
        mSideMeta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        mSideMeta.setTextColor(Color.parseColor("#94A3B8"));
        mSideMeta.setSingleLine(true);
        mSideMeta.setEllipsize(android.text.TextUtils.TruncateAt.END);
        sideWrap.addView(mSideMeta);
        LinearLayout.LayoutParams sideWrapLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        sideWrapLp.rightMargin = dp(8);
        head.addView(sideWrap, sideWrapLp);

        TextView trainBtn = darkChip(Strings.gripTrainShort(), false, v ->
            startActivity(new Intent(this, GripTrainActivity.class)));
        head.addView(trainBtn);

        TextView recallBtn = darkChip(Strings.gripRecall(), false, v -> {
            mCallState = CALL_RINGING;
            updateCallStateUi();
        });
        head.addView(recallBtn, leftLp(5));

        TextView closeBtn = darkChip(Strings.close(), false, v -> finish());
        head.addView(closeBtn, leftLp(5));
        card.addView(head);

        mGateBadge = new TextView(this);
        mGateBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        mGateBadge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        mGateBadge.setTextColor(Color.parseColor("#F59E0B"));
        mGateBadge.setVisibility(View.GONE);
        card.addView(mGateBadge, topMargin(4));

        mHoldBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        mHoldBar.setMax(100);
        mHoldBar.setProgress(0);
        LinearLayout.LayoutParams hblp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(4));
        hblp.topMargin = dp(6);
        card.addView(mHoldBar, hblp);

        mChipAuto = darkChip("Auto", true, v -> { mEngine.setOverride(GripEngine.OverrideMode.AUTO); refreshChips(); });
        mChipL = darkChip(Strings.gripLeft(), false, v -> { mEngine.setOverride(GripEngine.OverrideMode.FORCE_LEFT); refreshChips(); });
        mChipR = darkChip(Strings.gripRight(), false, v -> { mEngine.setOverride(GripEngine.OverrideMode.FORCE_RIGHT); refreshChips(); });
        card.addView(chipRow(Strings.gripModeLabel(), mChipAuto, mChipL, mChipR), topMargin(8));

        mChipGtOff = darkChip("Off", true, v -> { mEngine.setGroundTruth(GripEngine.Side.UNKNOWN); refreshChips(); });
        mChipGtL = darkChip("GT=L", false, v -> { mEngine.setGroundTruth(GripEngine.Side.LEFT); refreshChips(); });
        mChipGtR = darkChip("GT=R", false, v -> { mEngine.setGroundTruth(GripEngine.Side.RIGHT); refreshChips(); });
        card.addView(chipRow("GT", mChipGtOff, mChipGtL, mChipGtR), topMargin(6));

        mChipDb150 = darkChip("150ms", false, v -> setDebounce(150));
        mChipDb350 = darkChip("350ms", true, v -> setDebounce(350));
        mChipDb600 = darkChip("600ms", false, v -> setDebounce(600));
        mChipInvert = darkChip(Strings.gripInvertShort(), false, v -> {
            mConfig.gripInvertTilt = !mConfig.gripInvertTilt;
            mConfig.save(this);
            mEngine.setInvertTilt(mConfig.gripInvertTilt);
            refreshChips();
        });
        card.addView(chipRow("Hold", mChipDb150, mChipDb350, mChipDb600, mChipInvert), topMargin(6));

        // Explicit safe confirmation row (replaces blind passive learning on pill tap)
        TextView yesBtn = darkChip(Strings.gripConfirmYes(), true, v -> confirmCurrentAsCorrect());
        TextView wrongBtn = darkChip(Strings.gripConfirmWrong(), false, v -> showLabelPicker());
        card.addView(chipRow("Learn", yesBtn, wrongBtn), topMargin(6));
        return card;
    }

    private void confirmCurrentAsCorrect() {
        if (mLastSnap == null) return;
        GripProfile.Pose target = mLastSnap.pose != GripProfile.Pose.UNKNOWN ? mLastSnap.pose
            : (mLastSnap.stableSide == GripEngine.Side.LEFT ? GripProfile.Pose.LEFT
            : (mLastSnap.stableSide == GripEngine.Side.RIGHT ? GripProfile.Pose.RIGHT : GripProfile.Pose.UNKNOWN));
        if (target == GripProfile.Pose.UNKNOWN) {
            showLabelPicker();
            return;
        }
        mEngine.confirmLabel(target, currentCond());
        Toast.makeText(this, Strings.gripConfirmSaved(target.code), Toast.LENGTH_SHORT).show();
    }

    private void showLabelPicker() {
        final GripProfile.Pose[] opts = GripProfile.TRAIN_ORDER;
        String[] labels = new String[]{
            Strings.gripPoseLeft(), Strings.gripPoseRight(),
            Strings.gripPoseFlat(), Strings.gripPoseUpright(), Strings.gripPoseLandscape()
        };
        new AlertDialog.Builder(this)
            .setTitle(Strings.gripConfirmWrong())
            .setItems(labels, (d, which) -> {
                GripProfile.Pose p = opts[which];
                mEngine.confirmLabel(p, currentCond());
                Toast.makeText(this, Strings.gripConfirmSaved(p.code), Toast.LENGTH_SHORT).show();
            })
            .show();
    }

    private int currentCond() {
        if (mLastSnap == null) return GripNativeEngine.COND_STILL;
        if ((mLastSnap.noiseFlags & GripNativeEngine.NOISE_VIB) != 0) return GripNativeEngine.COND_VIB;
        if ((mLastSnap.noiseFlags & GripNativeEngine.NOISE_SPK) != 0) return GripNativeEngine.COND_SPK;
        if (mLastSnap.pickupActive) return GripNativeEngine.COND_PICKUP;
        if (mLastSnap.arcConf > 0.2f) return GripNativeEngine.COND_SWIPE;
        return GripNativeEngine.COND_STILL;
    }

    private LinearLayout buildSensorDock() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(10), dp(14), dp(12));
        card.setBackground(glassBg(COLOR_GLASS_DARK, 22, Color.parseColor("#24FFFFFF")));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(this);
        title.setText(Strings.gripSensorHudTitle());
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setTextColor(Color.parseColor("#E2E8F0"));
        title.setSingleLine(true);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        mLogCountTv = new TextView(this);
        mLogCountTv.setText("0 rows");
        mLogCountTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        mLogCountTv.setTextColor(Color.parseColor("#94A3B8"));
        mLogCountTv.setSingleLine(true);
        header.addView(mLogCountTv);

        mSensorToggleLabel = new TextView(this);
        mSensorToggleLabel.setText(Strings.gripHide());
        mSensorToggleLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        mSensorToggleLabel.setTextColor(Color.parseColor("#38BDF8"));
        mSensorToggleLabel.setPadding(dp(10), dp(4), dp(2), dp(4));
        header.addView(mSensorToggleLabel);
        header.setOnClickListener(v -> {
            mSensorExpanded = !mSensorExpanded;
            mSensorBody.setVisibility(mSensorExpanded ? View.VISIBLE : View.GONE);
            mSensorToggleLabel.setText(mSensorExpanded ? Strings.gripHide() : Strings.gripShow());
        });
        card.addView(header);

        mSensorBody = new LinearLayout(this);
        mSensorBody.setOrientation(LinearLayout.VERTICAL);
        mSensorLine1 = monoLine();
        mSensorLine2 = monoLine();
        mSensorLine3 = monoLine();
        mSensorLine4 = monoLine();
        mSensorBody.addView(mSensorLine1, topMargin(6));
        mSensorBody.addView(mSensorLine2, topMargin(2));
        mSensorBody.addView(mSensorLine3, topMargin(2));
        mSensorBody.addView(mSensorLine4, topMargin(2));
        card.addView(mSensorBody);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        TextView exportBtn = darkChip(Strings.gripExportCsv(), true, v -> {
            String path = mEngine.exportCsv(this);
            Toast.makeText(this, path != null ? ("CSV -> " + path) : Strings.gripExportFail(), Toast.LENGTH_LONG).show();
        });
        TextView clearBtn = darkChip(Strings.gripClearLog(), false, v -> {
            mEngine.clearLogs();
            mLogCountTv.setText("0 rows");
        });
        actions.addView(exportBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        actions.addView(clearBtn, leftLp(8));
        card.addView(actions, topMargin(10));
        return card;
    }

    private LinearLayout chipRow(String label, TextView... chips) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView lbl = new TextView(this);
        lbl.setText(label);
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        lbl.setTextColor(Color.parseColor("#94A3B8"));
        lbl.setSingleLine(true);
        row.addView(lbl, new LinearLayout.LayoutParams(dp(42), ViewGroup.LayoutParams.WRAP_CONTENT));
        for (int i = 0; i < chips.length; i++) {
            row.addView(chips[i], i > 0 ? leftLp(6) : new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        return row;
    }

    private TextView darkChip(String text, boolean active, View.OnClickListener onClick) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setMinHeight(dp(32));
        tv.setPadding(dp(10), dp(5), dp(10), dp(5));
        styleChip(tv, active);
        tv.setOnClickListener(v -> {
            ThemeState.hapticTap(v);
            onClick.onClick(v);
        });
        return tv;
    }

    private void styleChip(TextView tv, boolean active) {
        tv.setTypeface(Typeface.create("sans-serif-medium", active ? Typeface.BOLD : Typeface.NORMAL));
        tv.setTextColor(active ? Color.parseColor("#0B1120") : Color.parseColor("#E2E8F0"));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(99));
        bg.setColor(active ? Color.parseColor("#38BDF8") : Color.parseColor("#1E293B"));
        bg.setStroke(dp(1), active ? Color.parseColor("#38BDF8") : Color.parseColor("#2EFFFFFF"));
        tv.setBackground(bg);
    }

    private TextView monoLine() {
        TextView tv = new TextView(this);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.4f);
        tv.setTextColor(Color.parseColor("#CBD5E1"));
        tv.setSingleLine(true);
        return tv;
    }

    private View makeCircleIconBtn(int bgColor, int iconKind, String contentDesc, View.OnClickListener onClick) {
        FrameLayout btn = new FrameLayout(this);
        btn.setContentDescription(contentDesc);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(bgColor);
        btn.setBackground(bg);
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(new VectorIcon(iconKind, Color.WHITE));
        btn.addView(iv, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        btn.setOnClickListener(v -> {
            ThemeState.hapticTap(v);
            v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(70)
                .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(100).start()).start();
            onClick.onClick(v);
        });
        return btn;
    }

    // No blind passive learning on edge-pill tap! Use explicit Learn buttons instead.
    private void onCallAction(int state) {
        mCallState = state;
        updateCallStateUi();
        String msg = state == CALL_ANSWERED ? Strings.gripAnsweredToast() : Strings.gripDeclinedToast();
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private void updateCallStateUi() {
        if (mCallState == CALL_RINGING) {
            mCallSubtitle.setText(Strings.gripCallRinging());
            mCallSubtitle.setTextColor(Color.parseColor("#CBD5E1"));
            mPulseDot.setVisibility(View.VISIBLE);
            ((GradientDrawable) mPulseDot.getBackground()).setColor(COLOR_ANSWER);
        } else if (mCallState == CALL_ANSWERED) {
            mCallSubtitle.setText(Strings.gripCallAnswered());
            mCallSubtitle.setTextColor(Color.parseColor("#4ADE80"));
            mPulseDot.setVisibility(View.VISIBLE);
            ((GradientDrawable) mPulseDot.getBackground()).setColor(COLOR_ANSWER);
        } else {
            mCallSubtitle.setText(Strings.gripCallDeclined());
            mCallSubtitle.setTextColor(Color.parseColor("#F87171"));
            mPulseDot.setVisibility(View.GONE);
        }
    }

    private void setDebounce(int ms) {
        mConfig.gripDebounceMs = ms;
        mConfig.save(this);
        mEngine.setDebounceMs(ms);
        refreshChips();
    }

    private void refreshChips() {
        GripEngine.OverrideMode ov = mEngine.getOverride();
        styleChip(mChipAuto, ov == GripEngine.OverrideMode.AUTO);
        styleChip(mChipL, ov == GripEngine.OverrideMode.FORCE_LEFT);
        styleChip(mChipR, ov == GripEngine.OverrideMode.FORCE_RIGHT);

        GripEngine.Side gt = mEngine.getGroundTruth();
        styleChip(mChipGtOff, gt == GripEngine.Side.UNKNOWN);
        styleChip(mChipGtL, gt == GripEngine.Side.LEFT);
        styleChip(mChipGtR, gt == GripEngine.Side.RIGHT);

        styleChip(mChipDb150, mConfig.gripDebounceMs == 150);
        styleChip(mChipDb350, mConfig.gripDebounceMs == 350);
        styleChip(mChipDb600, mConfig.gripDebounceMs == 600);
        styleChip(mChipInvert, mConfig.gripInvertTilt);
    }

    private void startPulse() {
        if (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) return;
        mPulseAnim = ObjectAnimator.ofFloat(mPulseDot, "alpha", 1f, 0.25f, 1f);
        mPulseAnim.setDuration(1400L);
        mPulseAnim.setRepeatCount(ValueAnimator.INFINITE);
        mPulseAnim.start();
    }

    private void positionPill(final GripEngine.Side side, boolean animate) {
        if (mEdgePill == null || mRootW <= 0 || mRootH <= 0) return;
        final int pillW = mEdgePill.getLayoutParams().width;
        final int pillH = mEdgePill.getLayoutParams().height;
        final float targetX = side == GripEngine.Side.LEFT ? dp(6) : (mRootW - pillW - dp(6));
        float rawY = mRootH * mConfig.gripPillYRatio - pillH * 0.5f;
        float minY = mTopInset + dp(96);
        float maxY = mRootH - mBottomInset - pillH - dp(20);
        final float targetY = Math.max(minY, Math.min(maxY, rawY));

        boolean animAllowed = Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled();
        if (!animate || !animAllowed) {
            cancelPillAnim();
            mEdgePill.setLayerType(View.LAYER_TYPE_NONE, null);
            mEdgePill.setX(targetX);
            mEdgePill.setY(targetY);
            mEdgePill.setAlpha(1f);
            mEdgePill.setScaleX(1f);
            mEdgePill.setScaleY(1f);
            mDisplayedSide = side;
            return;
        }
        if (side == mDisplayedSide && !mPillAnimRunning) {
            mEdgePill.setY(targetY);
            return;
        }

        final GripEngine.Side prevSide = mDisplayedSide;
        mDisplayedSide = side;
        cancelPillAnim();
        mPillAnimRunning = true;

        final float exitX = prevSide == GripEngine.Side.LEFT ? -pillW - dp(14) : mRootW + dp(14);
        final float enterX = side == GripEngine.Side.LEFT ? -pillW - dp(14) : mRootW + dp(14);
        final PathInterpolator easeOut = new PathInterpolator(0.2f, 0f, 0f, 1f);
        final PathInterpolator easeIn = new PathInterpolator(0.4f, 0f, 1f, 1f);

        mEdgePill.setLayerType(View.LAYER_TYPE_HARDWARE, null);

        AnimatorSet outSet = new AnimatorSet();
        outSet.playTogether(
            ObjectAnimator.ofFloat(mEdgePill, View.X, mEdgePill.getX(), exitX),
            ObjectAnimator.ofFloat(mEdgePill, View.ALPHA, mEdgePill.getAlpha(), 0f)
        );
        outSet.setDuration(130L);
        outSet.setInterpolator(easeIn);

        final AnimatorSet inSet = new AnimatorSet();
        inSet.playTogether(
            ObjectAnimator.ofFloat(mEdgePill, View.X, enterX, targetX),
            ObjectAnimator.ofFloat(mEdgePill, View.ALPHA, 0f, 1f)
        );
        inSet.setDuration(230L);
        inSet.setInterpolator(easeOut);

        outSet.addListener(new AnimatorListenerAdapter() {
            private boolean mCancelled;
            @Override public void onAnimationCancel(Animator animation) { mCancelled = true; }
            @Override
            public void onAnimationEnd(Animator animation) {
                if (mCancelled) return;
                mEdgePill.setX(enterX);
                mEdgePill.setY(targetY);
                mEdgePill.setScaleX(1f);
                mEdgePill.setScaleY(1f);
                inSet.addListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        mEdgePill.setLayerType(View.LAYER_TYPE_NONE, null);
                        mPillAnimRunning = false;
                        mPillAnim = null;
                    }
                });
                mPillAnim = inSet;
                inSet.start();
            }
        });
        mPillAnim = outSet;
        outSet.start();
    }

    private void cancelPillAnim() {
        if (mPillAnim != null) {
            mPillAnim.removeAllListeners();
            mPillAnim.cancel();
            mPillAnim = null;
        }
        mEdgePill.animate().setListener(null).cancel();
        mPillAnimRunning = false;
    }

    @Override
    public void onSnapshot(GripEngine.Snapshot s) {
        mLastSnap = s;
        String sideLabel = s.stableSide == GripEngine.Side.LEFT ? Strings.gripSideLeft()
            : (s.stableSide == GripEngine.Side.RIGHT ? Strings.gripSideRight() : Strings.gripSideUnknown());
        mSideBig.setText(sideLabel);
        int sideColor = s.stableSide == GripEngine.Side.LEFT ? Color.parseColor("#38BDF8")
            : (s.stableSide == GripEngine.Side.RIGHT ? Color.parseColor("#4ADE80") : Color.parseColor("#F8FAFC"));
        mSideBig.setTextColor(sideColor);
        mSideMeta.setText(String.format(Locale.US, "%.0f%% · %+.2f · %s · p=%s · %.0fHz",
            s.confidence * 100f, s.score, s.source, s.pose.code, s.sampleHz));
        mHoldBar.setProgress(Math.round(Math.max(0f, Math.min(1f, s.holdProgress)) * 100f));

        String noise = GripNativeEngine.noiseText(s.noiseFlags);
        if (s.gate != GripNativeEngine.GATE_NONE || s.pickupActive || !noise.isEmpty()) {
            StringBuilder b = new StringBuilder();
            if (s.gate != GripNativeEngine.GATE_NONE) b.append("GATE: ").append(GripNativeEngine.gateName(s.gate));
            if (s.pickupActive) {
                if (b.length() > 0) b.append(" · ");
                b.append("PICKUP SETTLING");
            }
            if (!noise.isEmpty()) {
                if (b.length() > 0) b.append(" · ");
                b.append("NOISE: ").append(noise);
            }
            if (s.oneHandCollected) b.append(" · +OH");
            mGateBadge.setText(b.toString());
            mGateBadge.setVisibility(View.VISIBLE);
        } else {
            mGateBadge.setVisibility(View.GONE);
        }

        mSensorLine1.setText(String.format(Locale.US, "roll=%+.1f° pitch=%+.1f° raw=%s %.0fHz",
            s.rollDeg, s.pitchDeg, s.rawSide.code, s.sampleHz));
        mSensorLine2.setText(String.format(Locale.US, "linRms=%.2f hp=%.2f gyRms=%.2f prox=%s",
            s.linRms, s.linHpRms, s.gyroRms,
            s.proxValid ? (s.proxNear ? "NEAR" : "FAR") : "-"));
        mSensorLine3.setText(String.format(Locale.US, "arc=%+.2f (%.2f) imu=[%.0f,%.2f,%+.1f]",
            s.arcScore, s.arcConf, s.imuHand[0], s.imuHand[1], s.imuHand[2]));
        mSensorLine4.setText(String.format(Locale.US, "sarDiff=%.2f sarDlt=%.2f oh=%s",
            s.features[9], s.features[10],
            s.offhandValid ? String.format(Locale.US, "%.0f", s.offhand) : "-"));
        mLogCountTv.setText(mEngine.getLogCount() + " rows");
    }

    @Override
    public void onSideChanged(GripEngine.Side prev, GripEngine.Side next, GripEngine.Snapshot snapshot) {
        if (next == GripEngine.Side.LEFT || next == GripEngine.Side.RIGHT) {
            positionPill(next, true);
        }
        onSnapshot(snapshot);
    }

    private GradientDrawable glassBg(int fill, float radiusDp, int strokeColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(radiusDp));
        gd.setColor(fill);
        gd.setStroke(dp(1), strokeColor);
        return gd;
    }

    private LinearLayout.LayoutParams topMargin(int dpVal) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(dpVal);
        return lp;
    }

    private LinearLayout.LayoutParams leftLp(int dpVal) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(dpVal);
        return lp;
    }

    private int dp(float v) { return UiKit.dp(this, v); }

    private static final class VectorIcon extends Drawable {
        static final int ANSWER = 0;
        static final int HANGUP = 1;
        static final int PERSON = 2;

        private final int mKind;
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        VectorIcon(int kind, int color) {
            mKind = kind;
            mPaint.setColor(color);
            mPaint.setStyle(Paint.Style.FILL);
        }

        @Override
        public void draw(Canvas c) {
            float w = getBounds().width();
            float h = getBounds().height();
            float cx = w * 0.5f, cy = h * 0.5f;
            if (mKind == PERSON) {
                c.drawCircle(cx, h * 0.34f, w * 0.19f, mPaint);
                RectF body = new RectF(w * 0.18f, h * 0.56f, w * 0.82f, h * 0.94f);
                c.drawArc(body, 180f, 180f, true, mPaint);
                return;
            }
            c.save();
            if (mKind == ANSWER) c.rotate(-135f, cx, cy);
            Path p = new Path();
            RectF r = new RectF(w * 0.14f, h * 0.36f, w * 0.86f, h * 0.88f);
            p.addArc(r, 188f, 164f);
            Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
            stroke.setColor(mPaint.getColor());
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(w * 0.18f);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            c.drawPath(p, stroke);
            c.restore();
        }

        @Override public void setAlpha(int alpha) { mPaint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { mPaint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
