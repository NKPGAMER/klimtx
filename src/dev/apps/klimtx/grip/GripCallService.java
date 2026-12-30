package dev.apps.klimtx.grip;

import android.Manifest;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.telecom.TelecomManager;
import android.telephony.PhoneStateListener;
import android.telephony.TelephonyCallback;
import android.telephony.TelephonyManager;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Toast;
import dev.apps.klimtx.MainActivity;
import dev.apps.klimtx.R;
import dev.apps.klimtx.core.KlimtConfig;
import dev.apps.klimtx.ui.Strings;
import dev.apps.klimtx.ui.ThemeState;
import dev.apps.klimtx.ui.components.UiKit;

/**
 * Lightweight incoming-call Grip-Aware overlay service (zero InCallUI APK patching).
 * - Watches TelephonyManager call state only; sensors run strictly while RINGING (0% idle drain).
 * - Draws Honor-style draggable edge pill via TYPE_APPLICATION_OVERLAY over InCallUI & lockscreen.
 * - Uses TelecomManager.acceptRingingCall() / endCall() directly from KlimtX process with live libgrip_core.so.
 */
public class GripCallService extends Service implements GripEngine.Listener {
    private static final String TAG = "GripCall";
    private static final String CH_ID = "klimtx_grip_call";
    private static final int NOTIF_ID = 2091;

    public static final String ACTION_START = "dev.apps.klimtx.grip.CALL_START";
    public static final String ACTION_STOP = "dev.apps.klimtx.grip.CALL_STOP";
    public static final String ACTION_TEST_PREVIEW = "dev.apps.klimtx.grip.TEST_PREVIEW";

    private static final int COLOR_ANSWER = Color.parseColor("#22C55E");
    private static final int COLOR_DECLINE = Color.parseColor("#EF4444");
    private static final int COLOR_PILL_GLASS = Color.parseColor("#D91E242E");
    private static final int COLOR_GLASS_BORDER = Color.parseColor("#44FFFFFF");

    private final Handler mMain = new Handler(Looper.getMainLooper());
    private WindowManager mWm;
    private TelephonyManager mTm;
    private KlimtConfig mConfig;
    private GripSensorEngine mEngine;

    private Object mTelephonyCb;
    private PhoneStateListener mLegacyListener;

    private LinearLayout mPill;
    private WindowManager.LayoutParams mPillLp;
    private AnimatorSet mPillAnim;
    private boolean mOverlayShown;
    private boolean mPreviewMode;
    private boolean mAnimRunning;
    private GripEngine.Side mDisplayedSide = GripEngine.Side.RIGHT;
    private int mScreenW;
    private int mScreenH;

    private final Runnable mEndPreview = new Runnable() {
        @Override
        public void run() {
            if (mPreviewMode) {
                hideOverlay();
                if (!shouldKeepRunning(GripCallService.this)) {
                    stopSelf();
                }
            }
        }
    };

    public static boolean hasAllPermissions(Context ctx) {
        return hasPhonePerm(ctx) && hasAnswerPerm(ctx) && hasOverlayPerm(ctx);
    }

    public static boolean hasPhonePerm(Context ctx) {
        return ctx.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean hasAnswerPerm(Context ctx) {
        return ctx.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean hasOverlayPerm(Context ctx) {
        return Settings.canDrawOverlays(ctx);
    }

    public static boolean shouldKeepRunning(Context ctx) {
        KlimtConfig cfg = KlimtConfig.load(ctx);
        return cfg.gripAwareEnabled == 1 && hasPhonePerm(ctx);
    }

    public static void syncState(Context ctx) {
        try {
            Intent i = new Intent(ctx, GripCallService.class);
            if (shouldKeepRunning(ctx)) {
                i.setAction(ACTION_START);
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
                else ctx.startService(i);
            } else {
                i.setAction(ACTION_STOP);
                ctx.stopService(i);
            }
        } catch (Throwable t) {
            Log.w(TAG, "syncState fail: " + t.getMessage());
        }
    }

    public static void launchPreview(Context ctx) {
        try {
            Intent i = new Intent(ctx, GripCallService.class);
            i.setAction(ACTION_TEST_PREVIEW);
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
            else ctx.startService(i);
        } catch (Throwable t) {
            Log.w(TAG, "launchPreview fail: " + t.getMessage());
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        mWm = (WindowManager) getSystemService(WINDOW_SERVICE);
        mTm = (TelephonyManager) getSystemService(TELEPHONY_SERVICE);
        mConfig = KlimtConfig.load(this);
        Strings.resolve(mConfig.langMode);
        mEngine = new GripSensorEngine(this);
        mEngine.setDebounceMs(mConfig.gripDebounceMs);
        mEngine.setInvertTilt(mConfig.gripInvertTilt);
        mEngine.setListener(this);
        updateDisplayMetrics();
        startAsForeground();
        registerPhoneState();
        Log.i(TAG, "Service created (overlay=" + hasOverlayPerm(this)
            + " phone=" + hasPhonePerm(this) + " answer=" + hasAnswerPerm(this) + ")");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        mConfig = KlimtConfig.load(this);
        mEngine.setDebounceMs(mConfig.gripDebounceMs);
        mEngine.setInvertTilt(mConfig.gripInvertTilt);
        String action = intent != null ? intent.getAction() : ACTION_START;

        if (ACTION_STOP.equals(action)) {
            hideOverlay();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_TEST_PREVIEW.equals(action)) {
            if (!hasOverlayPerm(this)) {
                Toast.makeText(this, "Missing overlay permission", Toast.LENGTH_SHORT).show();
                if (!shouldKeepRunning(this)) stopSelf();
                return START_NOT_STICKY;
            }
            showOverlay(true);
            mMain.removeCallbacks(mEndPreview);
            mMain.postDelayed(mEndPreview, 10000L);
            return START_NOT_STICKY;
        }
        if (!shouldKeepRunning(this)) {
            hideOverlay();
            stopSelf();
            return START_NOT_STICKY;
        }
        registerPhoneState();
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        mMain.removeCallbacks(mEndPreview);
        unregisterPhoneState();
        hideOverlay();
        super.onDestroy();
        Log.i(TAG, "Service destroyed");
    }

    private void startAsForeground() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null && Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                CH_ID, "Grip-Aware Call", NotificationManager.IMPORTANCE_MIN);
            ch.setShowBadge(false);
            ch.enableVibration(false);
            nm.createNotificationChannel(ch);
        }
        PendingIntent pi = PendingIntent.getActivity(
            this, 0, new Intent(this, MainActivity.class),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
            ? new Notification.Builder(this, CH_ID)
            : new Notification.Builder(this);
        Notification n = b.setSmallIcon(R.drawable.ic_klimtx_logo)
            .setContentTitle("Grip-Aware Call")
            .setContentText("Ready for incoming calls")
            .setContentIntent(pi)
            .setOngoing(true)
            .build();
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_ID, n);
            }
        } catch (Throwable t) {
            Log.w(TAG, "startForeground fail: " + t.getMessage());
        }
    }

    private void registerPhoneState() {
        if (mTm == null || !hasPhonePerm(this)) return;
        if (Build.VERSION.SDK_INT >= 31) {
            if (mTelephonyCb != null) return;
            try {
                CallStateCb cb = new CallStateCb();
                mTm.registerTelephonyCallback(getMainExecutor(), cb);
                mTelephonyCb = cb;
            } catch (Throwable t) {
                Log.w(TAG, "registerTelephonyCallback fail: " + t.getMessage());
            }
        } else {
            if (mLegacyListener != null) return;
            try {
                mLegacyListener = new PhoneStateListener() {
                    @Override
                    public void onCallStateChanged(int state, String phoneNumber) {
                        handleCallState(state);
                    }
                };
                mTm.listen(mLegacyListener, PhoneStateListener.LISTEN_CALL_STATE);
            } catch (Throwable t) {
                Log.w(TAG, "listen fail: " + t.getMessage());
            }
        }
    }

    private void unregisterPhoneState() {
        if (mTm == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 31 && mTelephonyCb != null) {
                mTm.unregisterTelephonyCallback((TelephonyCallback) mTelephonyCb);
                mTelephonyCb = null;
            } else if (mLegacyListener != null) {
                mTm.listen(mLegacyListener, PhoneStateListener.LISTEN_NONE);
                mLegacyListener = null;
            }
        } catch (Throwable ignored) {}
    }

    @android.annotation.TargetApi(31)
    private final class CallStateCb extends TelephonyCallback implements TelephonyCallback.CallStateListener {
        @Override
        public void onCallStateChanged(int state) {
            handleCallState(state);
        }
    }

    private void handleCallState(int state) {
        Log.i(TAG, "Call state=" + state);
        if (state == TelephonyManager.CALL_STATE_RINGING) {
            if (KlimtConfig.load(this).gripAwareEnabled == 1 && hasOverlayPerm(this)) {
                showOverlay(false);
            }
        } else {
            // OFFHOOK or IDLE: stop sensors & hide immediately
            if (!mPreviewMode) {
                hideOverlay();
            }
        }
    }

    private void updateDisplayMetrics() {
        DisplayMetrics dm = new DisplayMetrics();
        if (mWm != null && mWm.getDefaultDisplay() != null) {
            mWm.getDefaultDisplay().getRealMetrics(dm);
        } else {
            dm = getResources().getDisplayMetrics();
        }
        mScreenW = Math.max(1, dm.widthPixels);
        mScreenH = Math.max(1, dm.heightPixels);
    }

    private void showOverlay(boolean preview) {
        mPreviewMode = preview;
        mConfig = KlimtConfig.load(this);
        updateDisplayMetrics();
        mEngine.reloadProfile(this);
        mEngine.setDebounceMs(mConfig.gripDebounceMs);
        mEngine.setInvertTilt(mConfig.gripInvertTilt);
        mEngine.start();

        if (mOverlayShown && mPill != null) {
            positionPill(mDisplayedSide, false);
            return;
        }
        buildPillView();
        int pillW = dp(64);
        int pillH = dp(142);
        int type = Build.VERSION.SDK_INT >= 26
            ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            : WindowManager.LayoutParams.TYPE_PHONE;
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
            | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON;
        mPillLp = new WindowManager.LayoutParams(pillW, pillH, type, flags, PixelFormat.TRANSLUCENT);
        mPillLp.gravity = Gravity.TOP | Gravity.LEFT;
        mPillLp.x = mDisplayedSide == GripEngine.Side.LEFT ? dp(6) : (mScreenW - pillW - dp(6));
        mPillLp.y = clampPillY(Math.round(mScreenH * mConfig.gripPillYRatio - pillH * 0.5f), pillH);
        try {
            mWm.addView(mPill, mPillLp);
            mOverlayShown = true;
            Log.i(TAG, "Overlay shown preview=" + preview + " side=" + mDisplayedSide.code);
        } catch (Throwable t) {
            Log.e(TAG, "addView fail: " + t.getMessage());
            mEngine.stop();
        }
    }

    private void hideOverlay() {
        mMain.removeCallbacks(mEndPreview);
        mPreviewMode = false;
        mEngine.stop();
        cancelAnim();
        if (mOverlayShown && mPill != null && mWm != null) {
            try {
                mWm.removeViewImmediate(mPill);
            } catch (Throwable ignored) {}
            Log.i(TAG, "Overlay hidden");
        }
        mOverlayShown = false;
        mPill = null;
        mPillLp = null;
    }

    private int clampPillY(int y, int pillH) {
        int minY = dp(96);
        int maxY = Math.max(minY, mScreenH - pillH - dp(48));
        return Math.max(minY, Math.min(maxY, y));
    }

    private void buildPillView() {
        final int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        final LinearLayout pill = new LinearLayout(this) {
            private float mStartRawY;
            private int mStartLpY;
            private boolean mDragging;

            @Override
            public boolean onInterceptTouchEvent(MotionEvent ev) {
                if (mPillLp == null) return false;
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        mStartRawY = ev.getRawY();
                        mStartLpY = mPillLp.y;
                        mDragging = false;
                        return false;
                    case MotionEvent.ACTION_MOVE:
                        if (!mDragging && Math.abs(ev.getRawY() - mStartRawY) > slop) {
                            mDragging = true;
                            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                            return true;
                        }
                        return mDragging;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        mDragging = false;
                        return false;
                }
                return false;
            }

            @Override
            public boolean onTouchEvent(MotionEvent ev) {
                if (mPillLp == null || mWm == null) return false;
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_MOVE:
                        mPillLp.y = clampPillY(mStartLpY + Math.round(ev.getRawY() - mStartRawY), mPillLp.height);
                        try { mWm.updateViewLayout(this, mPillLp); } catch (Throwable ignored) {}
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (mDragging) {
                            mDragging = false;
                            float ratio = (mPillLp.y + mPillLp.height * 0.5f) / Math.max(1f, mScreenH);
                            mConfig.gripPillYRatio = Math.max(0.24f, Math.min(0.82f, ratio));
                            mConfig.save(GripCallService.this);
                        }
                        return true;
                }
                return false;
            }
        };
        pill.setOrientation(LinearLayout.VERTICAL);
        pill.setGravity(Gravity.CENTER_HORIZONTAL);
        pill.setPadding(dp(7), dp(9), dp(7), dp(9));
        pill.setElevation(dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(34));
        bg.setColor(COLOR_PILL_GLASS);
        bg.setStroke(dp(1), COLOR_GLASS_BORDER);
        pill.setBackground(bg);

        View ans = circleBtn(COLOR_ANSWER, true, v -> onAction(true));
        View dec = circleBtn(COLOR_DECLINE, false, v -> onAction(false));
        pill.addView(ans, new LinearLayout.LayoutParams(dp(50), dp(50)));
        LinearLayout.LayoutParams decLp = new LinearLayout.LayoutParams(dp(50), dp(50));
        decLp.topMargin = dp(22);
        pill.addView(dec, decLp);
        mPill = pill;
    }

    private View circleBtn(int color, boolean answer, View.OnClickListener listener) {
        FrameLayout btn = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(color);
        btn.setBackground(bg);
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(new PhoneIcon(answer, Color.WHITE));
        btn.addView(iv, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        btn.setOnClickListener(v -> {
            ThemeState.hapticTap(v);
            listener.onClick(v);
        });
        return btn;
    }

    private void onAction(boolean answer) {
        if (mPreviewMode) {
            Toast.makeText(this,
                answer ? Strings.gripAnsweredToast() : Strings.gripDeclinedToast(),
                Toast.LENGTH_SHORT).show();
            hideOverlay();
            if (!shouldKeepRunning(this)) stopSelf();
            return;
        }
        try {
            TelecomManager tm = (TelecomManager) getSystemService(TELECOM_SERVICE);
            if (tm != null && hasAnswerPerm(this)) {
                if (answer) {
                    tm.acceptRingingCall();
                    Log.i(TAG, "Accepted call via TelecomManager");
                } else {
                    if (Build.VERSION.SDK_INT >= 28) {
                        tm.endCall();
                        Log.i(TAG, "Declined call via TelecomManager");
                    }
                }
            } else {
                Toast.makeText(this, "Missing ANSWER_PHONE_CALLS permission", Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable t) {
            Log.e(TAG, "Call action fail: " + t.getMessage());
        }
        hideOverlay();
    }

    private void positionPill(final GripEngine.Side side, boolean animate) {
        if (!mOverlayShown || mPill == null || mPillLp == null || mWm == null) return;
        updateDisplayMetrics();
        final int pillW = mPillLp.width;
        final int targetX = side == GripEngine.Side.LEFT ? dp(6) : (mScreenW - pillW - dp(6));
        final int targetY = clampPillY(Math.round(mScreenH * mConfig.gripPillYRatio - mPillLp.height * 0.5f), mPillLp.height);

        if (!animate) {
            mPillLp.x = targetX;
            mPillLp.y = targetY;
            mPill.setTranslationX(0f);
            mPill.setAlpha(1f);
            mDisplayedSide = side;
            try { mWm.updateViewLayout(mPill, mPillLp); } catch (Throwable ignored) {}
            return;
        }
        if (side == mDisplayedSide && !mAnimRunning) return;

        final GripEngine.Side prev = mDisplayedSide;
        mDisplayedSide = side;
        cancelAnim();
        mAnimRunning = true;

        final float outShift = prev == GripEngine.Side.LEFT ? -(pillW + dp(16)) : (pillW + dp(16));
        final float inFrom = side == GripEngine.Side.LEFT ? -(pillW + dp(16)) : (pillW + dp(16));

        mPill.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        AnimatorSet outSet = new AnimatorSet();
        outSet.playTogether(
            ObjectAnimator.ofFloat(mPill, View.TRANSLATION_X, 0f, outShift),
            ObjectAnimator.ofFloat(mPill, View.ALPHA, mPill.getAlpha(), 0f)
        );
        outSet.setDuration(120L);
        outSet.setInterpolator(new PathInterpolator(0.4f, 0f, 1f, 1f));

        final AnimatorSet inSet = new AnimatorSet();
        inSet.playTogether(
            ObjectAnimator.ofFloat(mPill, View.TRANSLATION_X, inFrom, 0f),
            ObjectAnimator.ofFloat(mPill, View.ALPHA, 0f, 1f)
        );
        inSet.setDuration(220L);
        inSet.setInterpolator(new PathInterpolator(0.2f, 0f, 0f, 1f));

        outSet.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(Animator a) { cancelled = true; }
            @Override
            public void onAnimationEnd(Animator a) {
                if (cancelled || !mOverlayShown || mPill == null || mPillLp == null) return;
                mPillLp.x = targetX;
                mPillLp.y = targetY;
                mPill.setTranslationX(inFrom);
                try { mWm.updateViewLayout(mPill, mPillLp); } catch (Throwable ignored) {}
                inSet.addListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator anim) {
                        if (mPill != null) mPill.setLayerType(View.LAYER_TYPE_NONE, null);
                        mAnimRunning = false;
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

    private void cancelAnim() {
        if (mPillAnim != null) {
            mPillAnim.removeAllListeners();
            mPillAnim.cancel();
            mPillAnim = null;
        }
        mAnimRunning = false;
    }

    @Override
    public void onSnapshot(GripEngine.Snapshot snapshot) {}

    @Override
    public void onSideChanged(GripEngine.Side prev, GripEngine.Side next, GripEngine.Snapshot snapshot) {
        if (mOverlayShown && (next == GripEngine.Side.LEFT || next == GripEngine.Side.RIGHT)) {
            Log.i(TAG, "Edge switch " + prev.code + "->" + next.code + " src=" + snapshot.source);
            positionPill(next, true);
        }
    }

    private int dp(float v) {
        return UiKit.dp(this, v);
    }

    private static final class PhoneIcon extends Drawable {
        private final boolean mAnswer;
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        PhoneIcon(boolean answer, int color) {
            mAnswer = answer;
            mPaint.setColor(color);
            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override
        public void draw(Canvas c) {
            float w = getBounds().width();
            float h = getBounds().height();
            mPaint.setStrokeWidth(w * 0.18f);
            c.save();
            if (mAnswer) c.rotate(-135f, w * 0.5f, h * 0.5f);
            Path p = new Path();
            p.addArc(new RectF(w * 0.14f, h * 0.36f, w * 0.86f, h * 0.88f), 188f, 164f);
            c.drawPath(p, mPaint);
            c.restore();
        }

        @Override public void setAlpha(int alpha) { mPaint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { mPaint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
