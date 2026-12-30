package dev.apps.klimtx.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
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

/**
 * Grip-Aware v3.2 Training Wizard (50-100 Hz, 5000 samples/class cap).
 * Core Left/Right steps run a continuous 4-phase real-call simulation:
 *   Phase 1: Giữ im (STILL)            — 70 samples (~2.1s, biological tremor baseline)
 *   Phase 2: Chỉ rung (VIB)            — 100 samples (~3.0s, varied call vibration rhythms)
 *   Phase 3: Chỉ nhạc chuông (SPK)     — 110 samples (~3.3s, actual system default ringtone)
 *   Phase 4: Chuông + Rung (RING_VIB)  — 140 samples (~4.2s, real incoming call simulation)
 * Plus Desk Flat, Upright/Stand, Landscape, and optional Pick-Up, TikTok Swipe, and 9-Point Tap.
 */
public class GripTrainActivity extends Activity implements GripSensorEngine.RawSampleListener {
    private static final String TAG = "GripAware";
    private static final int COUNTDOWN_SEC = 2;
    private static final int REQ_IMPORT_JSON = 301;

    private static final int MODE_SINGLE = 0;
    private static final int MODE_CALL_SEQUENCE = 1;
    private static final int MODE_PICKUP = 2;
    private static final int MODE_SWIPE = 3;
    private static final int MODE_TAP = 4;

    // 4-phase real incoming call sequence (total 420 samples / ~12.6s per hand)
    private static final int[] CALL_PHASE_CONDS = new int[]{
        GripNativeEngine.COND_STILL,
        GripNativeEngine.COND_VIB,
        GripNativeEngine.COND_SPK,
        GripNativeEngine.COND_RING_VIB,
    };
    private static final int[] CALL_PHASE_SAMPLES = new int[]{70, 100, 110, 140};
    private static final int CALL_TOTAL_SAMPLES = 70 + 100 + 110 + 140;
    private static final String[] CALL_PHASE_VI = new String[]{
        "1/4 · Giữ im (rung sinh học tay)",
        "2/4 · Chỉ rung (đa nhịp cuộc gọi)",
        "3/4 · Chỉ nhạc chuông hiện tại",
        "4/4 · Chuông + Rung đồng thời",
    };
    private static final String[] CALL_PHASE_EN = new String[]{
        "1/4 · Still (hand micro-tremor)",
        "2/4 · Vibrate only (varied rhythms)",
        "3/4 · Current ringtone only",
        "4/4 · Ringtone + Vibrate together",
    };

    // 4 guided TikTok-style swipe directions: down, up, left, right
    private static final int[] SWIPE_DIRS = new int[]{0, 1, 2, 3};
    private static final String[] SWIPE_ARROWS = new String[]{"↓", "↑", "←", "→"};
    private static final String[] SWIPE_LABELS_VI = new String[]{
        "Vuốt xuống (1/4)", "Vuốt lên (2/4)", "Lướt sang trái (3/4)", "Vuốt sang phải (4/4)"
    };
    private static final String[] SWIPE_LABELS_EN = new String[]{
        "Swipe Down (1/4)", "Swipe Up (2/4)", "Swipe Left (3/4)", "Swipe Right (4/4)"
    };

    private static final float[][] TAP_POINTS = new float[][]{
        {0.18f, 0.24f}, {0.50f, 0.22f}, {0.82f, 0.24f},
        {0.16f, 0.50f}, {0.50f, 0.50f}, {0.84f, 0.50f},
        {0.18f, 0.78f}, {0.50f, 0.80f}, {0.82f, 0.78f},
    };

    private static final class TrainStep {
        final GripProfile.Pose pose;
        final int mode;
        final int cond;
        final boolean optional;
        final int targetCount;
        final long minIntervalMs;
        final String titleVi, titleEn;
        final String instrVi, instrEn;
        final float maxGyro;

        TrainStep(GripProfile.Pose pose, int mode, int cond, boolean optional, int targetCount, long minIntervalMs,
                  String titleVi, String titleEn, String instrVi, String instrEn, float maxGyro) {
            this.pose = pose;
            this.mode = mode;
            this.cond = cond;
            this.optional = optional;
            this.targetCount = targetCount;
            this.minIntervalMs = minIntervalMs;
            this.titleVi = titleVi;
            this.titleEn = titleEn;
            this.instrVi = instrVi;
            this.instrEn = instrEn;
            this.maxGyro = maxGyro;
        }

        String title() { return Strings.t(titleVi, titleEn, titleEn, titleEn); }
        String instr() { return Strings.t(instrVi, instrEn, instrEn, instrEn); }
    }

    private static final TrainStep[] STEPS = new TrainStep[]{
        new TrainStep(GripProfile.Pose.LEFT, MODE_CALL_SEQUENCE, GripNativeEngine.COND_STILL, false, CALL_TOTAL_SAMPLES, 30L,
            "Tay trái · Đủ 4 pha gọi thật", "Left Hand · 4-Phase Call Sim",
            "Cầm tự nhiên bằng tay trái suốt ~12.5s. App tự chạy: Giữ im → Rung → Nhạc chuông thật → Chuông + Rung (420 mẫu).",
            "Hold naturally in left hand (~12.5s). Auto-runs: Still → Vibrate → Real Ringtone → Ring+Vibrate (420 samples).", 2.4f),
        new TrainStep(GripProfile.Pose.RIGHT, MODE_CALL_SEQUENCE, GripNativeEngine.COND_STILL, false, CALL_TOTAL_SAMPLES, 30L,
            "Tay phải · Đủ 4 pha gọi thật", "Right Hand · 4-Phase Call Sim",
            "Chuyển sang tay phải suốt ~12.5s. App tự chạy: Giữ im → Rung → Nhạc chuông thật → Chuông + Rung (420 mẫu).",
            "Hold naturally in right hand (~12.5s). Auto-runs: Still → Vibrate → Real Ringtone → Ring+Vibrate (420 samples).", 2.4f),
        new TrainStep(GripProfile.Pose.DESK_FLAT, MODE_SINGLE, GripNativeEngine.COND_STILL, false, 100, 15L,
            "Đặt phẳng trên bàn", "Flat on Desk",
            "Đặt ngửa điện thoại trên mặt bàn phẳng, giữ yên để lấy 100 mẫu.",
            "Lay phone flat face-up on a desk for 100 samples.", 0.65f),
        new TrainStep(GripProfile.Pose.UPRIGHT, MODE_SINGLE, GripNativeEngine.COND_STILL, false, 100, 15L,
            "Dựng đứng / Giá đỡ", "Upright / Stand",
            "Dựng đứng điện thoại (ngang tầm mắt hoặc trên giá đỡ) để lấy 100 mẫu.",
            "Hold or prop the phone upright on a stand for 100 samples.", 0.75f),
        new TrainStep(GripProfile.Pose.LANDSCAPE, MODE_SINGLE, GripNativeEngine.COND_STILL, false, 100, 15L,
            "Nằm ngang", "Landscape",
            "Xoay ngang máy như khi xem video để lấy 100 mẫu.",
            "Hold sideways in landscape for 100 samples.", 1.05f),
        new TrainStep(GripProfile.Pose.LEFT, MODE_PICKUP, GripNativeEngine.COND_PICKUP, true, 120, 25L,
            "Nhấc lên tay trái", "Pick Up → Left",
            "Đặt máy trên bàn. Sau đếm ngược, app TỰ ĐỘNG ghi ngay khi bạn nhấc máy lên (~3s).",
            "Rest phone on desk. After countdown, recording AUTO-STARTS on lift (~3s).", 4.5f),
        new TrainStep(GripProfile.Pose.RIGHT, MODE_PICKUP, GripNativeEngine.COND_PICKUP, true, 120, 25L,
            "Nhấc lên tay phải", "Pick Up → Right",
            "Đặt máy trên bàn. Sau đếm ngược, app TỰ ĐỘNG ghi ngay khi bạn nhấc máy lên (~3s).",
            "Rest phone on desk. After countdown, recording AUTO-STARTS on lift (~3s).", 4.5f),
        new TrainStep(GripProfile.Pose.LEFT, MODE_SWIPE, GripNativeEngine.COND_SWIPE, true, 4, 0L,
            "Vuốt toàn màn · Tay trái", "Full-Screen Swipe · Left",
            "Trang toàn màn kiểu TikTok: vuốt Xuống → Lên → Trái → Phải bằng ngón cái trái.",
            "Full-screen TikTok-style page: swipe Down → Up → Left → Right with left thumb.", 3.0f),
        new TrainStep(GripProfile.Pose.RIGHT, MODE_SWIPE, GripNativeEngine.COND_SWIPE, true, 4, 0L,
            "Vuốt toàn màn · Tay phải", "Full-Screen Swipe · Right",
            "Trang toàn màn kiểu TikTok: vuốt Xuống → Lên → Trái → Phải bằng ngón cái phải.",
            "Full-screen TikTok-style page: swipe Down → Up → Left → Right with right thumb.", 3.0f),
        new TrainStep(GripProfile.Pose.LEFT, MODE_TAP, GripNativeEngine.COND_TAP, true, TAP_POINTS.length, 40L,
            "Nhấn điểm · Tay trái", "Tap Points · Left",
            "Cầm tay trái, nhấn lần lượt 9 điểm toàn màn hình (ghi cảm biến xuyên suốt + lúc chạm).",
            "Hold in left hand, tap all 9 points (continuous sensors + tap bursts).", 2.6f),
        new TrainStep(GripProfile.Pose.RIGHT, MODE_TAP, GripNativeEngine.COND_TAP, true, TAP_POINTS.length, 40L,
            "Nhấn điểm · Tay phải", "Tap Points · Right",
            "Cầm tay phải, nhấn lần lượt 9 điểm toàn màn hình (ghi cảm biến xuyên suốt + lúc chạm).",
            "Hold in right hand, tap all 9 points (continuous sensors + tap bursts).", 2.6f),
    };

    private final Handler mMain = new Handler(Looper.getMainLooper());
    private GripSensorEngine mEngine;
    private KlimtConfig mConfig;
    private Vibrator mVibrator;
    private MediaPlayer mRingPlayer;
    private Ringtone mRingFallback;
    private ToneGenerator mToneGen;

    private int mStepIdx = 0;
    private int mCallPhase = 0;
    private int mPhaseSaved = 0;
    private boolean mCountdownActive = false;
    private boolean mWaitingForLift = false;
    private boolean mCapturing = false;
    private boolean mSummaryMode = false;
    private int mCountdownLeft = 0;
    private int mStepSaved = 0;
    private long mLastSavedTsMs = 0L;
    private float mBaseRoll = 0f, mBasePitch = 0f;
    private int mSwipeSubIdx = 0;
    private int mTapSubIdx = 0;
    private int mTapBurstLeft = 0;
    private final ArrayList<Float> mStepSwipePts = new ArrayList<Float>(128);
    private float mSwStartX, mSwStartY;
    private volatile GripEngine.Snapshot mLatestSnap;
    private int mSelfTestConfirmed = 0;

    private FrameLayout mRoot;
    private TextView mStepCounter;
    private TextView mTitleTv;
    private TextView mDescTv;
    private PoseDiagramView mDiagram;
    private TextView mLiveReadout;
    private TextView mStatusBadge;
    private TextView mPhaseBadge;
    private ProgressBar mProgress;
    private LinearLayout mSummaryBox;
    private TextView mSelfTestTv;
    private TextView mPrimaryBtn;
    private TextView mSkipBtn;

    private FrameLayout mSwipeOverlay;
    private LinearLayout mSwipeCard;
    private TextView mSwipeArrowTv;
    private TextView mSwipeLabelTv;
    private TextView mSwipeSubTv;

    private FrameLayout mTapOverlay;
    private TextView mTapHeaderTv;
    private View mTapTarget;

    private final Runnable mCountdownTick = new Runnable() {
        @Override
        public void run() {
            if (!mCountdownActive || mSummaryMode) return;
            if (mCountdownLeft > 0) {
                mStatusBadge.setText(Strings.gripCountdown(mCountdownLeft));
                mStatusBadge.setTextColor(Color.parseColor("#F59E0B"));
                mCountdownLeft--;
                mMain.postDelayed(this, 1000L);
            } else {
                mCountdownActive = false;
                if (STEPS[mStepIdx].mode == MODE_PICKUP) {
                    if (mLatestSnap != null) {
                        mBaseRoll = mLatestSnap.rollDeg;
                        mBasePitch = mLatestSnap.pitchDeg;
                    }
                    mWaitingForLift = true;
                    mStatusBadge.setText(Strings.t(
                        "Đang chờ bạn nhấc máy lên…",
                        "Waiting for you to lift the phone…", "Waiting for lift…", "Waiting for lift…"));
                    mStatusBadge.setTextColor(Color.parseColor("#F59E0B"));
                } else {
                    beginActiveCapture();
                }
            }
        }
    };

    private final Runnable mTonePulse = new Runnable() {
        @Override
        public void run() {
            if (!mCapturing || mSummaryMode) return;
            if (mToneGen != null) {
                try { mToneGen.startTone(ToneGenerator.TONE_PROP_BEEP, 350); } catch (Throwable ignored) {}
                mMain.postDelayed(this, 420L);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mConfig = KlimtConfig.load(this);
        ThemeState.resolve(this, mConfig.themeMode, mConfig.accentMode);
        Strings.resolve(mConfig.langMode);

        mEngine = new GripSensorEngine(this);
        mEngine.setRawSampleListener(this);
        mVibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);

        Window w = getWindow();
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) w.setNavigationBarContrastEnforced(false);
        w.getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        );

        buildUi();
        renderStep();
    }

    @Override
    protected void onResume() {
        super.onResume();
        mEngine.reloadProfile(this);
        mEngine.start();
    }

    @Override
    protected void onPause() {
        stopCaptureEffects();
        mCapturing = false;
        mWaitingForLift = false;
        mCountdownActive = false;
        mMain.removeCallbacks(mCountdownTick);
        hideOverlays();
        mEngine.stop();
        super.onPause();
    }

    private void buildUi() {
        mRoot = new FrameLayout(this);
        mRoot.setBackgroundColor(Color.parseColor("#070B14"));
        AuroraBackgroundView aurora = new AuroraBackgroundView(this);
        aurora.setAlpha(0.5f);
        mRoot.addView(aurora, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(18), dp(48), dp(18), dp(24));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView hdrTitle = new TextView(this);
        hdrTitle.setText(Strings.gripTrainTitle());
        hdrTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f);
        hdrTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        hdrTitle.setTextColor(Color.parseColor("#F8FAFC"));
        header.addView(hdrTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(chip(Strings.gripTrainFresh(), false, v -> confirmFreshTrain()));
        header.addView(chip(Strings.close(), false, v -> finish()), leftLp(6));
        content.addView(header);

        LinearLayout ioRow = new LinearLayout(this);
        ioRow.setOrientation(LinearLayout.HORIZONTAL);
        ioRow.addView(chip(Strings.gripExportJson(), false, v -> {
            String path = GripProfile.exportToDownloads(this);
            Toast.makeText(this, path != null ? ("JSON -> " + path) : Strings.gripExportFail(), Toast.LENGTH_LONG).show();
        }));
        ioRow.addView(chip(Strings.gripImportJson(), false, v -> launchImportPicker()), leftLp(8));
        content.addView(ioRow, topLp(10));

        mStepCounter = new TextView(this);
        mStepCounter.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        mStepCounter.setTextColor(Color.parseColor("#38BDF8"));
        mStepCounter.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        content.addView(mStepCounter, topLp(10));

        ScrollView scroll = new ScrollView(this);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(18), dp(18), dp(18), dp(18));
        card.setBackground(glassBg(Color.parseColor("#D9161E2E"), 24, Color.parseColor("#2AFFFFFF")));

        mDiagram = new PoseDiagramView(this);
        card.addView(mDiagram, new LinearLayout.LayoutParams(dp(140), dp(140)));

        mTitleTv = new TextView(this);
        mTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19.5f);
        mTitleTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        mTitleTv.setTextColor(Color.parseColor("#F8FAFC"));
        mTitleTv.setGravity(Gravity.CENTER);
        card.addView(mTitleTv, topLp(8));

        mDescTv = new TextView(this);
        mDescTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        mDescTv.setTextColor(Color.parseColor("#CBD5E1"));
        mDescTv.setGravity(Gravity.CENTER);
        mDescTv.setLineSpacing(dp(3), 1f);
        card.addView(mDescTv, topLp(6));

        mPhaseBadge = new TextView(this);
        mPhaseBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        mPhaseBadge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        mPhaseBadge.setTextColor(Color.parseColor("#4ADE80"));
        mPhaseBadge.setGravity(Gravity.CENTER);
        mPhaseBadge.setPadding(dp(12), dp(6), dp(12), dp(6));
        mPhaseBadge.setBackground(glassBg(Color.parseColor("#224ADE80"), 99, Color.parseColor("#554ADE80")));
        mPhaseBadge.setVisibility(View.GONE);
        card.addView(mPhaseBadge, topLp(10));

        mSummaryBox = new LinearLayout(this);
        mSummaryBox.setOrientation(LinearLayout.VERTICAL);
        mSummaryBox.setVisibility(View.GONE);
        card.addView(mSummaryBox, topLp(10));

        mStatusBadge = new TextView(this);
        mStatusBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        mStatusBadge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        mStatusBadge.setGravity(Gravity.CENTER);
        card.addView(mStatusBadge, topLp(10));

        mProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        mProgress.setMax(CALL_TOTAL_SAMPLES);
        mProgress.setProgress(0);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8));
        plp.topMargin = dp(8);
        card.addView(mProgress, plp);

        mLiveReadout = new TextView(this);
        mLiveReadout.setTypeface(Typeface.MONOSPACE);
        mLiveReadout.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.6f);
        mLiveReadout.setTextColor(Color.parseColor("#94A3B8"));
        mLiveReadout.setGravity(Gravity.CENTER);
        card.addView(mLiveReadout, topLp(10));

        scroll.addView(card);
        content.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER_VERTICAL);

        mSkipBtn = chip(Strings.gripTrainSkip(), false, v -> onSkip());
        mSkipBtn.setMinHeight(dp(48));
        mSkipBtn.setPadding(dp(18), dp(12), dp(18), dp(12));

        mPrimaryBtn = chip(Strings.gripTrainStart(), true, v -> onPrimary());
        mPrimaryBtn.setMinHeight(dp(48));

        bottom.addView(mSkipBtn);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        prLp.leftMargin = dp(10);
        bottom.addView(mPrimaryBtn, prLp);
        content.addView(bottom, topLp(12));

        mRoot.addView(content, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        buildSwipeOverlay();
        buildTapOverlay();

        mRoot.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getSystemWindowInsetTop();
            int bot = insets.getSystemWindowInsetBottom();
            content.setPadding(dp(18), top + dp(12), dp(18), bot + dp(16));
            mSwipeOverlay.setPadding(0, top, 0, bot);
            mTapOverlay.setPadding(0, top, 0, bot);
            return insets;
        });
        setContentView(mRoot);
    }

    // --- Real system ringtone + multi-pattern call vibration ---
    private void startRealRingtone() {
        stopRingtoneOnly();
        try {
            Uri uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_RINGTONE);
            if (uri != null) {
                MediaPlayer mp = new MediaPlayer();
                mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
                mp.setDataSource(this, uri);
                mp.setLooping(true);
                mp.setVolume(0.85f, 0.85f);
                mp.prepare();
                mp.start();
                mRingPlayer = mp;
                Log.i(TAG, "EV=RINGTONE_PLAY src=MediaPlayer uri=" + uri);
                return;
            }
        } catch (Throwable t) {
            Log.w(TAG, "MediaPlayer ringtone fallback: " + t.getMessage());
            stopRingtoneOnly();
        }
        try {
            Uri uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_RINGTONE);
            if (uri != null) {
                Ringtone rt = RingtoneManager.getRingtone(this, uri);
                if (rt != null) {
                    if (Build.VERSION.SDK_INT >= 28) rt.setLooping(true);
                    rt.play();
                    mRingFallback = rt;
                    Log.i(TAG, "EV=RINGTONE_PLAY src=Ringtone");
                    return;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Ringtone fallback fail: " + t.getMessage());
        }
        // Last-resort built-in beep loop if device has no ringtone URI configured
        try {
            mToneGen = new ToneGenerator(AudioManager.STREAM_MUSIC, 45);
            mMain.post(mTonePulse);
            Log.i(TAG, "EV=RINGTONE_PLAY src=ToneGenerator");
        } catch (Throwable ignored) {}
    }

    private void startCallVibration() {
        stopVibrationOnly();
        try {
            if (mVibrator != null && mVibrator.hasVibrator()) {
                // Covers sharp notification taps, double call ring, long ring buzz, and gentle wave
                long[] timings = new long[]{
                    0, 90, 60, 90, 120,
                    320, 140, 320, 180,
                    750, 160,
                    200, 90, 240, 90, 140
                };
                int[] amps = new int[]{
                    0, 140, 0, 255, 0,
                    220, 0, 255, 0,
                    160, 0,
                    90, 0, 200, 0, 130
                };
                if (Build.VERSION.SDK_INT >= 26) {
                    AudioAttributes attr = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build();
                    mVibrator.vibrate(VibrationEffect.createWaveform(timings, amps, 0), attr);
                } else {
                    mVibrator.vibrate(timings, 0);
                }
            }
        } catch (Throwable ignored) {}
    }

    private void stopRingtoneOnly() {
        mMain.removeCallbacks(mTonePulse);
        try { if (mRingPlayer != null) { mRingPlayer.stop(); mRingPlayer.release(); mRingPlayer = null; } } catch (Throwable ignored) { mRingPlayer = null; }
        try { if (mRingFallback != null) { mRingFallback.stop(); mRingFallback = null; } } catch (Throwable ignored) { mRingFallback = null; }
        try { if (mToneGen != null) { mToneGen.release(); mToneGen = null; } } catch (Throwable ignored) { mToneGen = null; }
    }

    private void stopVibrationOnly() {
        try { if (mVibrator != null) mVibrator.cancel(); } catch (Throwable ignored) {}
    }

    private void stopCaptureEffects() {
        stopRingtoneOnly();
        stopVibrationOnly();
    }

    private void applyCallPhaseEffects(int phase) {
        if (phase == 0) {
            stopCaptureEffects(); // STILL (biological hand tremor)
        } else if (phase == 1) {
            stopRingtoneOnly();
            startCallVibration(); // VIB only
        } else if (phase == 2) {
            stopVibrationOnly();
            startRealRingtone();  // Real ringtone only
        } else {
            startRealRingtone();  // Real ringtone + Vibration together!
            startCallVibration();
        }
        mPhaseBadge.setText(Strings.t(CALL_PHASE_VI[phase], CALL_PHASE_EN[phase], CALL_PHASE_EN[phase], CALL_PHASE_EN[phase]));
        mPhaseBadge.setVisibility(View.VISIBLE);
    }

    // --- Overlays ---
    private void buildSwipeOverlay() {
        mSwipeOverlay = new FrameLayout(this);
        mSwipeOverlay.setBackgroundColor(Color.parseColor("#F0060A14"));
        mSwipeOverlay.setVisibility(View.GONE);
        mSwipeOverlay.setClickable(true);

        mSwipeCard = new LinearLayout(this);
        mSwipeCard.setOrientation(LinearLayout.VERTICAL);
        mSwipeCard.setGravity(Gravity.CENTER);
        mSwipeCard.setPadding(dp(28), dp(36), dp(28), dp(36));
        mSwipeCard.setBackground(glassBg(Color.parseColor("#FF111C31"), 28, Color.parseColor("#4438BDF8")));
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        clp.setMargins(dp(16), dp(68), dp(16), dp(24));
        mSwipeOverlay.addView(mSwipeCard, clp);

        mSwipeArrowTv = new TextView(this);
        mSwipeArrowTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 76f);
        mSwipeArrowTv.setTextColor(Color.parseColor("#38BDF8"));
        mSwipeArrowTv.setGravity(Gravity.CENTER);
        mSwipeCard.addView(mSwipeArrowTv);

        mSwipeLabelTv = new TextView(this);
        mSwipeLabelTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f);
        mSwipeLabelTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        mSwipeLabelTv.setTextColor(Color.parseColor("#F8FAFC"));
        mSwipeLabelTv.setGravity(Gravity.CENTER);
        mSwipeCard.addView(mSwipeLabelTv, topLp(10));

        mSwipeSubTv = new TextView(this);
        mSwipeSubTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        mSwipeSubTv.setTextColor(Color.parseColor("#94A3B8"));
        mSwipeSubTv.setGravity(Gravity.CENTER);
        mSwipeCard.addView(mSwipeSubTv, topLp(8));

        TextView skipOv = chip(Strings.gripTrainSkip(), false, v -> onSkip());
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        slp.topMargin = dp(14);
        slp.rightMargin = dp(16);
        mSwipeOverlay.addView(skipOv, slp);

        mSwipeOverlay.setOnTouchListener((v, ev) -> handleFullScreenSwipe(v, ev));
        mRoot.addView(mSwipeOverlay, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private boolean handleFullScreenSwipe(View v, MotionEvent ev) {
        if (!mCapturing || mSwipeSubIdx >= SWIPE_DIRS.length) return true;
        float w = Math.max(1f, v.getWidth());
        float h = Math.max(1f, v.getHeight());
        int act = ev.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN) {
            mStepSwipePts.clear();
            mSwStartX = ev.getX();
            mSwStartY = ev.getY();
            mStepSwipePts.add(mSwStartX / w);
            mStepSwipePts.add(mSwStartY / h);
            return true;
        } else if (act == MotionEvent.ACTION_MOVE) {
            for (int i = 0; i < ev.getHistorySize(); i++) {
                mStepSwipePts.add(ev.getHistoricalX(i) / w);
                mStepSwipePts.add(ev.getHistoricalY(i) / h);
            }
            mStepSwipePts.add(ev.getX() / w);
            mStepSwipePts.add(ev.getY() / h);
            mSwipeCard.setTranslationX((ev.getX() - mSwStartX) * 0.35f);
            mSwipeCard.setTranslationY((ev.getY() - mSwStartY) * 0.35f);
            return true;
        } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
            float dx = ev.getX() - mSwStartX;
            float dy = ev.getY() - mSwStartY;
            float minDist = Math.min(w, h) * 0.18f;
            int expected = SWIPE_DIRS[mSwipeSubIdx];
            boolean ok = (expected == 0 && dy > minDist && Math.abs(dy) >= Math.abs(dx))
                || (expected == 1 && dy < -minDist && Math.abs(dy) >= Math.abs(dx))
                || (expected == 2 && dx < -minDist && Math.abs(dx) >= Math.abs(dy))
                || (expected == 3 && dx > minDist && Math.abs(dx) >= Math.abs(dy));

            if (ok && mStepSwipePts.size() >= 8) {
                float[] flat = new float[mStepSwipePts.size()];
                for (int i = 0; i < flat.length; i++) flat[i] = mStepSwipePts.get(i);
                float[] arcRes = mEngine.feedSwipeArc(flat);
                GripEngine.Snapshot snap = mLatestSnap;
                TrainStep step = STEPS[mStepIdx];
                if (snap != null && mEngine.hasGravity()) {
                    GripNativeEngine.nativeAddSample(step.pose.nativeId, GripNativeEngine.SRC_TRAIN,
                        GripNativeEngine.COND_SWIPE, SystemClock.uptimeMillis(), snap.features);
                }
                Log.i(TAG, String.format(Locale.US, "EV=TRAIN_SWIPE hand=%s dir=%d arc=%.2f conf=%.2f",
                    step.pose.code, expected, arcRes[0], arcRes[1]));
                ThemeState.hapticTap(mSwipeCard);
                mSwipeSubIdx++;
                float outX = expected == 2 ? -w : (expected == 3 ? w : 0f);
                float outY = expected == 0 ? h : (expected == 1 ? -h : 0f);
                mSwipeCard.animate().translationX(outX * 0.6f).translationY(outY * 0.6f).alpha(0f).setDuration(150L)
                    .withEndAction(() -> {
                        mSwipeCard.setTranslationX(0f);
                        mSwipeCard.setTranslationY(0f);
                        mSwipeCard.setAlpha(1f);
                        if (mSwipeSubIdx >= SWIPE_DIRS.length) finishCurrentStep();
                        else updateSwipePrompt();
                    }).start();
            } else {
                mSwipeCard.animate().translationX(0f).translationY(0f).setDuration(160L).start();
                mSwipeSubTv.setText(Strings.t(
                    "Hãy vuốt dài hơn đúng hướng mũi tên " + SWIPE_ARROWS[expected],
                    "Swipe further along the arrow " + SWIPE_ARROWS[expected],
                    "Swipe " + SWIPE_ARROWS[expected], "Swipe " + SWIPE_ARROWS[expected]));
            }
            mStepSwipePts.clear();
            return true;
        }
        return true;
    }

    private void updateSwipePrompt() {
        TrainStep step = STEPS[mStepIdx];
        int idx = Math.min(SWIPE_DIRS.length - 1, mSwipeSubIdx);
        mSwipeArrowTv.setText(SWIPE_ARROWS[idx]);
        mSwipeLabelTv.setText(Strings.t(SWIPE_LABELS_VI[idx], SWIPE_LABELS_EN[idx],
            SWIPE_LABELS_EN[idx], SWIPE_LABELS_EN[idx]));
        mSwipeSubTv.setText(step.title() + " · " + Strings.t(
            "Vuốt tự nhiên bằng ngón cái trên toàn màn hình",
            "Swipe naturally with your thumb anywhere on screen",
            "Swipe naturally", "Swipe naturally"));
    }

    private void buildTapOverlay() {
        mTapOverlay = new FrameLayout(this);
        mTapOverlay.setBackgroundColor(Color.parseColor("#EE070B14"));
        mTapOverlay.setVisibility(View.GONE);
        mTapOverlay.setClickable(true);

        mTapHeaderTv = new TextView(this);
        mTapHeaderTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        mTapHeaderTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        mTapHeaderTv.setTextColor(Color.parseColor("#F8FAFC"));
        mTapHeaderTv.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        hlp.topMargin = dp(18);
        hlp.leftMargin = dp(16);
        hlp.rightMargin = dp(86);
        mTapOverlay.addView(mTapHeaderTv, hlp);

        TextView skipTap = chip(Strings.gripTrainSkip(), false, v -> onSkip());
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        slp.topMargin = dp(12);
        slp.rightMargin = dp(16);
        mTapOverlay.addView(skipTap, slp);

        mTapTarget = new View(this);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(Color.parseColor("#38BDF8"));
        dot.setStroke(dp(3), Color.parseColor("#88FFFFFF"));
        mTapTarget.setBackground(dot);
        mTapTarget.setElevation(dp(8));
        mTapTarget.setOnTouchListener((v, ev) -> {
            if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                onTapPointHit(ev.getRawX(), ev.getRawY());
                return true;
            }
            return true;
        });
        int sz = dp(64);
        mTapOverlay.addView(mTapTarget, new FrameLayout.LayoutParams(sz, sz));
        mRoot.addView(mTapOverlay, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void positionTapTarget() {
        mTapOverlay.post(() -> {
            int w = mTapOverlay.getWidth();
            int h = mTapOverlay.getHeight();
            if (w <= 0 || h <= 0) return;
            float[] pt = TAP_POINTS[Math.min(TAP_POINTS.length - 1, mTapSubIdx)];
            int sz = mTapTarget.getLayoutParams().width;
            mTapTarget.setX(pt[0] * w - sz * 0.5f);
            mTapTarget.setY(pt[1] * h - sz * 0.5f);
            mTapTarget.setScaleX(0.6f);
            mTapTarget.setScaleY(0.6f);
            mTapTarget.animate().scaleX(1f).scaleY(1f).setDuration(140L).start();
            mTapHeaderTv.setText(STEPS[mStepIdx].title() + " · " + (mTapSubIdx + 1) + " / " + TAP_POINTS.length);
        });
    }

    private void onTapPointHit(float rawX, float rawY) {
        if (!mCapturing) return;
        float nx = rawX / Math.max(1f, mRoot.getWidth());
        float ny = rawY / Math.max(1f, mRoot.getHeight());
        TrainStep step = STEPS[mStepIdx];
        GripEngine.Snapshot snap = mLatestSnap;
        if (snap != null && mEngine.hasGravity()) {
            GripNativeEngine.nativeAddSample(step.pose.nativeId, GripNativeEngine.SRC_TRAIN,
                GripNativeEngine.COND_TAP, SystemClock.uptimeMillis(), snap.features);
            mTapBurstLeft = 2;
            Log.i(TAG, String.format(Locale.US,
                "EV=TAP_PT hand=%s pt=%d/%d x=%.2f y=%.2f roll=%.1f pitch=%.1f lin=%.2f gy=%.2f",
                step.pose.code, mTapSubIdx + 1, TAP_POINTS.length, nx, ny,
                snap.rollDeg, snap.pitchDeg, snap.linRms, snap.gyroRms));
        }
        ThemeState.hapticTap(mTapTarget);
        mTapSubIdx++;
        if (mTapSubIdx >= TAP_POINTS.length) finishCurrentStep();
        else positionTapTarget();
    }

    private void hideOverlays() {
        if (mSwipeOverlay != null) mSwipeOverlay.setVisibility(View.GONE);
        if (mTapOverlay != null) mTapOverlay.setVisibility(View.GONE);
    }

    private void confirmFreshTrain() {
        new AlertDialog.Builder(this)
            .setTitle(Strings.gripResetConfirmTitle())
            .setMessage(Strings.gripResetConfirmMsg())
            .setPositiveButton(Strings.gripTrainFresh(), (d, w) -> {
                GripProfile.clearAll(this);
                mStepIdx = 0;
                mSummaryMode = false;
                renderStep();
            })
            .setNegativeButton(Strings.cancel(), null)
            .show();
    }

    private void launchImportPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        startActivityForResult(intent, REQ_IMPORT_JSON);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_IMPORT_JSON && resultCode == RESULT_OK && data != null && data.getData() != null) {
            final Uri uri = data.getData();
            new AlertDialog.Builder(this)
                .setTitle(Strings.gripImportModeTitle())
                .setPositiveButton(Strings.gripImportMerge(), (d, w) -> doImport(uri, true))
                .setNegativeButton(Strings.gripImportReplace(), (d, w) -> doImport(uri, false))
                .show();
        }
    }

    private void doImport(Uri uri, boolean merge) {
        int n = GripProfile.importFromUri(this, uri, merge);
        Toast.makeText(this, n >= 0 ? ("Imported " + n + " samples") : "Import failed", Toast.LENGTH_LONG).show();
        renderStep();
    }

    private void renderStep() {
        stopCaptureEffects();
        hideOverlays();
        mCapturing = false;
        mWaitingForLift = false;
        mCountdownActive = false;
        mMain.removeCallbacks(mCountdownTick);
        mProgress.setProgress(0);
        mPhaseBadge.setVisibility(View.GONE);

        if (mSummaryMode) {
            if (GripNativeEngine.isAvailable()) {
                GripNativeEngine.nativeRetrain();
                GripProfile.saveFromNative(this);
            }
            GripProfile.Stats st = GripProfile.getStats();
            mStepCounter.setText(Strings.gripTrainDoneTag());
            mDiagram.setVisibility(View.GONE);
            mProgress.setVisibility(View.GONE);
            mStatusBadge.setVisibility(View.GONE);
            mLiveReadout.setVisibility(View.GONE);
            mSummaryBox.setVisibility(View.VISIBLE);
            mSummaryBox.removeAllViews();

            mTitleTv.setText(Strings.gripTrainSummaryTitle());
            mDescTv.setText(String.format(Locale.US,
                "%d/5 poses · %d/25000 (T:%d C:%d OH:%d) · MLP %s",
                st.trainedPoseCount, st.totalSamples(),
                st.trainSourceCount, st.confirmSourceCount, st.oneHandSourceCount,
                st.mlpTrained ? String.format(Locale.US, "%.0f%% (loss %.2f)", st.lastAcc * 100f, st.lastLoss) : "N/A"));

            for (GripProfile.Pose p : GripProfile.TRAIN_ORDER) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setPadding(dp(12), dp(8), dp(12), dp(8));
                row.setBackground(glassBg(Color.parseColor("#1E293B"), 10, Color.parseColor("#22FFFFFF")));
                TextView name = new TextView(this);
                name.setText(poseLabel(p));
                name.setTextColor(Color.parseColor("#F8FAFC"));
                name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
                row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                TextView cnt = new TextView(this);
                cnt.setText(st.countFor(p) + "/5000 mẫu");
                cnt.setTextColor(st.countFor(p) >= 8 ? Color.parseColor("#4ADE80") : Color.parseColor("#94A3B8"));
                cnt.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                row.addView(cnt);
                mSummaryBox.addView(row, topLp(6));
            }

            LinearLayout testCard = new LinearLayout(this);
            testCard.setOrientation(LinearLayout.VERTICAL);
            testCard.setPadding(dp(12), dp(12), dp(12), dp(12));
            testCard.setBackground(glassBg(Color.parseColor("#1E3A5F"), 14, Color.parseColor("#6638BDF8")));

            TextView tTitle = new TextView(this);
            tTitle.setText(Strings.gripSelfTestTitle() + " (+" + mSelfTestConfirmed + ")");
            tTitle.setTextColor(Color.parseColor("#38BDF8"));
            tTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            testCard.addView(tTitle);

            mSelfTestTv = new TextView(this);
            mSelfTestTv.setTextColor(Color.parseColor("#F8FAFC"));
            mSelfTestTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            testCard.addView(mSelfTestTv, topLp(4));

            LinearLayout btnRow = new LinearLayout(this);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            btnRow.addView(chip(Strings.gripConfirmYes(), true, v -> onSelfTestYes()),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            btnRow.addView(chip(Strings.gripConfirmWrong(), false, v -> onSelfTestWrong()), leftLp(8));
            testCard.addView(btnRow, topLp(8));
            mSummaryBox.addView(testCard, topLp(12));

            mSkipBtn.setText(Strings.gripTrainRedo());
            mPrimaryBtn.setText(Strings.gripDone());
            updateSelfTestText();
            return;
        }

        TrainStep step = STEPS[mStepIdx];
        mSummaryBox.setVisibility(View.GONE);
        mDiagram.setVisibility(View.VISIBLE);
        mProgress.setVisibility(View.VISIBLE);
        mProgress.setMax(step.targetCount);
        mStatusBadge.setVisibility(View.VISIBLE);
        mLiveReadout.setVisibility(View.VISIBLE);

        String tag = step.optional ? " · Optional" : " · Core";
        mStepCounter.setText(String.format(Locale.US, "%d / %d%s", mStepIdx + 1, STEPS.length, tag));
        mDiagram.setPose(step.pose);
        mTitleTv.setText(step.title());
        mDescTv.setText(step.instr());
        int prevCnt = GripProfile.getStats().countFor(step.pose);
        mStatusBadge.setText(prevCnt > 0
            ? Strings.t("Đang có " + prevCnt + "/5000 mẫu (sẽ nối tiếp)",
                prevCnt + "/5000 saved (append mode)", prevCnt + " saved", prevCnt + " saved")
            : Strings.gripTrainReady());
        mStatusBadge.setTextColor(Color.parseColor("#94A3B8"));
        mSkipBtn.setText(Strings.gripTrainSkip());
        mPrimaryBtn.setText(Strings.gripTrainStart());
    }

    private void onSelfTestYes() {
        GripEngine.Snapshot snap = mLatestSnap;
        if (snap == null || !GripNativeEngine.isAvailable()) return;
        GripProfile.Prediction pr = GripProfile.predict(snap.features);
        GripProfile.Pose target = pr.valid ? pr.pose : GripProfile.Pose.UNKNOWN;
        if (target == GripProfile.Pose.UNKNOWN) { onSelfTestWrong(); return; }
        GripNativeEngine.nativeAddSample(target.nativeId, GripNativeEngine.SRC_CONFIRM,
            GripNativeEngine.COND_STILL, SystemClock.uptimeMillis(), snap.features);
        GripNativeEngine.nativeRetrain();
        GripProfile.saveFromNative(this);
        mSelfTestConfirmed++;
        Toast.makeText(this, Strings.gripConfirmSaved(poseLabel(target)), Toast.LENGTH_SHORT).show();
        renderStep();
    }

    private void onSelfTestWrong() {
        final GripEngine.Snapshot snap = mLatestSnap;
        if (snap == null || !GripNativeEngine.isAvailable()) return;
        final GripProfile.Pose[] opts = GripProfile.TRAIN_ORDER;
        String[] names = new String[]{
            poseLabel(GripProfile.Pose.LEFT), poseLabel(GripProfile.Pose.RIGHT),
            poseLabel(GripProfile.Pose.DESK_FLAT), poseLabel(GripProfile.Pose.UPRIGHT),
            poseLabel(GripProfile.Pose.LANDSCAPE)
        };
        new AlertDialog.Builder(this)
            .setTitle(Strings.gripConfirmWrong())
            .setItems(names, (d, which) -> {
                GripProfile.Pose p = opts[which];
                GripNativeEngine.nativeAddSample(p.nativeId, GripNativeEngine.SRC_CONFIRM,
                    GripNativeEngine.COND_STILL, SystemClock.uptimeMillis(), snap.features);
                GripNativeEngine.nativeRetrain();
                GripProfile.saveFromNative(this);
                mSelfTestConfirmed++;
                Toast.makeText(this, Strings.gripConfirmSaved(poseLabel(p)), Toast.LENGTH_SHORT).show();
                renderStep();
            })
            .show();
    }

    private void updateSelfTestText() {
        GripEngine.Snapshot snap = mLatestSnap;
        if (!mSummaryMode || mSelfTestTv == null || snap == null) return;
        GripProfile.Prediction pr = GripProfile.predict(snap.features);
        String label = pr.valid ? poseLabel(pr.pose) : "…";
        mSelfTestTv.setText(Strings.gripSelfTestPrompt(label, Math.round(pr.confidence * 100f)));
    }

    private void onPrimary() {
        if (mSummaryMode) {
            GripProfile.saveFromNative(this);
            Toast.makeText(this, Strings.gripTrainSavedToast(), Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        if (mCountdownActive || mWaitingForLift || mCapturing) {
            stopCaptureEffects();
            hideOverlays();
            mCountdownActive = false;
            mWaitingForLift = false;
            mCapturing = false;
            mMain.removeCallbacks(mCountdownTick);
            mPhaseBadge.setVisibility(View.GONE);
            mStatusBadge.setText(Strings.gripTrainReady());
            mPrimaryBtn.setText(Strings.gripTrainStart());
            return;
        }

        TrainStep step = STEPS[mStepIdx];
        mStepSaved = 0;
        mCallPhase = 0;
        mPhaseSaved = 0;
        mLastSavedTsMs = 0L;
        mProgress.setProgress(0);
        if (step.mode == MODE_SWIPE || step.mode == MODE_TAP) {
            beginActiveCapture();
            return;
        }
        mCountdownLeft = COUNTDOWN_SEC;
        mCountdownActive = true;
        mPrimaryBtn.setText(Strings.cancel());
        mMain.post(mCountdownTick);
    }

    private void beginActiveCapture() {
        mCapturing = true;
        mWaitingForLift = false;
        mLastSavedTsMs = 0L;
        TrainStep step = STEPS[mStepIdx];
        if (step.mode == MODE_CALL_SEQUENCE) {
            mCallPhase = 0;
            mPhaseSaved = 0;
            applyCallPhaseEffects(0);
        } else if (step.mode == MODE_SWIPE) {
            mSwipeSubIdx = 0;
            mSwipeOverlay.setVisibility(View.VISIBLE);
            updateSwipePrompt();
        } else if (step.mode == MODE_TAP) {
            mTapSubIdx = 0;
            mTapBurstLeft = 0;
            mTapOverlay.setVisibility(View.VISIBLE);
            positionTapTarget();
        }
        mStatusBadge.setText(Strings.gripTrainCapturing(0, step.targetCount));
        mStatusBadge.setTextColor(Color.parseColor("#38BDF8"));
    }

    private void finishCurrentStep() {
        stopCaptureEffects();
        hideOverlays();
        mCapturing = false;
        mWaitingForLift = false;
        GripProfile.saveFromNative(this);
        ThemeState.hapticTap(mPrimaryBtn);
        advanceStep();
    }

    private void onSkip() {
        stopCaptureEffects();
        hideOverlays();
        if (mSummaryMode) {
            mSummaryMode = false;
            mStepIdx = 0;
            renderStep();
            return;
        }
        mCountdownActive = false;
        mWaitingForLift = false;
        mCapturing = false;
        mMain.removeCallbacks(mCountdownTick);
        advanceStep();
    }

    private void advanceStep() {
        if (mStepIdx + 1 >= STEPS.length) mSummaryMode = true;
        else mStepIdx++;
        renderStep();
    }

    @Override
    public void onFusionSample(final GripEngine.Snapshot snap) {
        mLatestSnap = snap;
        if (mSummaryMode) {
            mMain.post(this::updateSelfTestText);
            return;
        }

        if (mWaitingForLift && mEngine.hasGravity()) {
            boolean lifted = snap.linRms > 0.35f
                || snap.gyroRms > 0.45f
                || Math.abs(snap.rollDeg - mBaseRoll) > 6.0f
                || Math.abs(snap.pitchDeg - mBasePitch) > 6.0f;
            if (lifted) {
                mMain.post(() -> { if (mWaitingForLift) beginActiveCapture(); });
            }
            return;
        }

        if (mCapturing && mEngine.hasGravity() && GripNativeEngine.isAvailable()) {
            final TrainStep step = STEPS[mStepIdx];
            if (step.mode == MODE_SWIPE) {
                if ((snap.tsMs - mLastSavedTsMs) >= 60L) {
                    mLastSavedTsMs = snap.tsMs;
                    GripNativeEngine.nativeAddSample(step.pose.nativeId, GripNativeEngine.SRC_TRAIN,
                        GripNativeEngine.COND_SWIPE, snap.tsMs, snap.features);
                }
                return;
            }
            if (step.mode == MODE_TAP) {
                long gap = mTapBurstLeft > 0 ? 12L : step.minIntervalMs;
                if ((snap.tsMs - mLastSavedTsMs) >= gap) {
                    mLastSavedTsMs = snap.tsMs;
                    GripNativeEngine.nativeAddSample(step.pose.nativeId, GripNativeEngine.SRC_TRAIN,
                        GripNativeEngine.COND_TAP, snap.tsMs, snap.features);
                    if (mTapBurstLeft > 0) mTapBurstLeft--;
                }
                return;
            }

            if (step.minIntervalMs > 0L && (snap.tsMs - mLastSavedTsMs) < step.minIntervalMs) {
                return;
            }
            if (snap.gyroRms <= step.maxGyro && Float.isFinite(snap.rollDeg)) {
                mLastSavedTsMs = snap.tsMs;
                int cond = step.mode == MODE_CALL_SEQUENCE ? CALL_PHASE_CONDS[mCallPhase] : step.cond;
                GripNativeEngine.nativeAddSample(step.pose.nativeId, GripNativeEngine.SRC_TRAIN,
                    cond, snap.tsMs, snap.features);
                mStepSaved++;

                if (step.mode == MODE_CALL_SEQUENCE) {
                    mPhaseSaved++;
                    if (mPhaseSaved >= CALL_PHASE_SAMPLES[mCallPhase]) {
                        if (mCallPhase + 1 < CALL_PHASE_CONDS.length) {
                            mCallPhase++;
                            mPhaseSaved = 0;
                            final int nextPhase = mCallPhase;
                            mMain.post(() -> {
                                if (mCapturing) applyCallPhaseEffects(nextPhase);
                            });
                        } else {
                            mCapturing = false;
                            mMain.post(this::finishCurrentStep);
                            return;
                        }
                    }
                } else if (mStepSaved >= step.targetCount) {
                    mCapturing = false;
                    mMain.post(this::finishCurrentStep);
                    return;
                }
            } else {
                mMain.post(() -> {
                    if (mCapturing) {
                        mStatusBadge.setText(Strings.gripTrainHoldSteady());
                        mStatusBadge.setTextColor(Color.parseColor("#F59E0B"));
                    }
                });
            }
        }

        if ((snap.tsMs % 66L) < 18L) {
            final TrainStep step = STEPS[mStepIdx];
            mMain.post(() -> {
                if (mSummaryMode) return;
                if (mCapturing && step.mode != MODE_SWIPE && step.mode != MODE_TAP) {
                    mProgress.setProgress(Math.min(step.targetCount, mStepSaved));
                    mStatusBadge.setText(Strings.gripTrainCapturing(mStepSaved, step.targetCount));
                    mStatusBadge.setTextColor(Color.parseColor("#38BDF8"));
                }
                mLiveReadout.setText(String.format(Locale.US,
                    "%.0fHz roll=%+.1f° pitch=%+.1f° lin=%.2f hp=%.2f gy=%.2f",
                    snap.sampleHz, snap.rollDeg, snap.pitchDeg, snap.linRms, snap.linHpRms, snap.gyroRms));
            });
        }
    }

    private String poseLabel(GripProfile.Pose p) {
        switch (p) {
            case LEFT: return Strings.gripPoseLeft();
            case RIGHT: return Strings.gripPoseRight();
            case DESK_FLAT: return Strings.gripPoseFlat();
            case UPRIGHT: return Strings.gripPoseUpright();
            case LANDSCAPE: return Strings.gripPoseLandscape();
            default: return p.code;
        }
    }

    private TextView chip(String text, boolean active, View.OnClickListener onClick) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tv.setTypeface(Typeface.create("sans-serif-medium", active ? Typeface.BOLD : Typeface.NORMAL));
        tv.setTextColor(active ? Color.parseColor("#0B1120") : Color.parseColor("#E2E8F0"));
        tv.setPadding(dp(12), dp(7), dp(12), dp(7));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(99));
        bg.setColor(active ? Color.parseColor("#38BDF8") : Color.parseColor("#1E293B"));
        bg.setStroke(dp(1), active ? Color.parseColor("#38BDF8") : Color.parseColor("#2EFFFFFF"));
        tv.setBackground(bg);
        tv.setOnClickListener(v -> {
            ThemeState.hapticTap(v);
            onClick.onClick(v);
        });
        return tv;
    }

    private GradientDrawable glassBg(int fill, float radiusDp, int stroke) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(radiusDp));
        gd.setColor(fill);
        gd.setStroke(dp(1), stroke);
        return gd;
    }

    private LinearLayout.LayoutParams topLp(int dpVal) {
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

    private static final class PoseDiagramView extends View {
        private GripProfile.Pose mPose = GripProfile.Pose.LEFT;
        private final Paint mStroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mAccent = new Paint(Paint.ANTI_ALIAS_FLAG);

        PoseDiagramView(android.content.Context ctx) {
            super(ctx);
            mStroke.setStyle(Paint.Style.STROKE);
            mStroke.setStrokeWidth(UiKit.dp(ctx, 2.5f));
            mStroke.setColor(Color.parseColor("#E2E8F0"));
            mFill.setStyle(Paint.Style.FILL);
            mFill.setColor(Color.parseColor("#1E293B"));
            mAccent.setStyle(Paint.Style.FILL);
            mAccent.setColor(Color.parseColor("#38BDF8"));
        }

        void setPose(GripProfile.Pose p) {
            mPose = p;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            float cx = w * 0.5f, cy = h * 0.5f;
            float r = Math.min(w, h) * 0.44f;

            Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
            ring.setColor(Color.parseColor("#16233A"));
            c.drawCircle(cx, cy, r, ring);

            c.save();
            RectF phone;
            if (mPose == GripProfile.Pose.LEFT) {
                c.rotate(14f, cx, cy);
                phone = new RectF(cx - r * 0.34f, cy - r * 0.58f, cx + r * 0.34f, cy + r * 0.58f);
                c.drawRoundRect(phone, 18f, 18f, mFill);
                c.drawRoundRect(phone, 18f, 18f, mStroke);
                c.drawCircle(phone.left + 8f, cy + r * 0.08f, 12f, mAccent);
            } else if (mPose == GripProfile.Pose.RIGHT) {
                c.rotate(-14f, cx, cy);
                phone = new RectF(cx - r * 0.34f, cy - r * 0.58f, cx + r * 0.34f, cy + r * 0.58f);
                c.drawRoundRect(phone, 18f, 18f, mFill);
                c.drawRoundRect(phone, 18f, 18f, mStroke);
                c.drawCircle(phone.right - 8f, cy + r * 0.08f, 12f, mAccent);
            } else if (mPose == GripProfile.Pose.DESK_FLAT) {
                Path slab = new Path();
                slab.moveTo(cx - r * 0.55f, cy + r * 0.14f);
                slab.lineTo(cx - r * 0.25f, cy - r * 0.20f);
                slab.lineTo(cx + r * 0.55f, cy - r * 0.20f);
                slab.lineTo(cx + r * 0.25f, cy + r * 0.14f);
                slab.close();
                c.drawPath(slab, mFill);
                c.drawPath(slab, mStroke);
                c.drawLine(cx - r * 0.65f, cy + r * 0.26f, cx + r * 0.65f, cy + r * 0.26f, mAccent);
            } else if (mPose == GripProfile.Pose.UPRIGHT) {
                phone = new RectF(cx - r * 0.32f, cy - r * 0.58f, cx + r * 0.32f, cy + r * 0.52f);
                c.drawRoundRect(phone, 18f, 18f, mFill);
                c.drawRoundRect(phone, 18f, 18f, mStroke);
                c.drawLine(cx - r * 0.48f, cy + r * 0.58f, cx + r * 0.48f, cy + r * 0.58f, mAccent);
            } else {
                phone = new RectF(cx - r * 0.58f, cy - r * 0.32f, cx + r * 0.58f, cy + r * 0.32f);
                c.drawRoundRect(phone, 18f, 18f, mFill);
                c.drawRoundRect(phone, 18f, 18f, mStroke);
                c.drawCircle(cx, cy, 8f, mAccent);
            }
            c.restore();
        }
    }
}
