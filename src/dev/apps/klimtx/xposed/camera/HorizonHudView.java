package dev.apps.klimtx.xposed.camera;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;
import java.util.Locale;

public final class HorizonHudView extends View {
    private static final long TICK_MS = 33L; // ~30 fps HUD refresh
    private static final int COLOR_GOLD = Color.parseColor("#FFCE16");

    private final HorizonConfig mConfig;
    private final HorizonSensorEngine mSensor;
    private final Paint mLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float mDensity;
    private final float[] mYawPitch = new float[2];
    private boolean mTicking = false;

    private final Runnable mTick = new Runnable() {
        @Override
        public void run() {
            if (!mTicking) return;
            invalidate();
            postDelayed(this, TICK_MS);
        }
    };

    public HorizonHudView(Context ctx, HorizonConfig cfg, HorizonSensorEngine sensor) {
        super(ctx);
        mConfig = cfg;
        mSensor = sensor;
        mDensity = ctx.getResources().getDisplayMetrics().density;

        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        mLinePaint.setColor(COLOR_GOLD);
        mLinePaint.setStrokeWidth(1.5f * mDensity);
        mLinePaint.setStrokeCap(Paint.Cap.ROUND);

        mShadowPaint.setColor(Color.argb(110, 0, 0, 0));
        mShadowPaint.setStrokeWidth(3.0f * mDensity);
        mShadowPaint.setStrokeCap(Paint.Cap.ROUND);

        mTextPaint.setColor(COLOR_GOLD);
        mTextPaint.setTextSize(12f * mDensity);
        mTextPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        mTextPaint.setTextAlign(Paint.Align.CENTER);
        mTextPaint.setShadowLayer(3f * mDensity, 0f, 1f * mDensity, Color.argb(180, 0, 0, 0));
    }

    public void updateVisibility() {
        boolean show = HorizonState.isActive() && mConfig.showHud;
        setVisibility(show ? View.VISIBLE : View.GONE);
        setAlpha(HorizonState.isRecording() ? 0.25f : 0.90f);
        if (show && !mTicking) {
            mTicking = true;
            post(mTick);
        } else if (!show && mTicking) {
            mTicking = false;
            removeCallbacks(mTick);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        mTicking = false;
        removeCallbacks(mTick);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!HorizonState.isActive() || !mConfig.showHud) return;
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float halfSpan = Math.min(w, h) * 0.26f;
        float gap = 14f * mDensity;

        // Thin centered horizontal reference line (split around center)
        canvas.drawLine(cx - halfSpan, cy, cx - gap, cy, mShadowPaint);
        canvas.drawLine(cx + gap, cy, cx + halfSpan, cy, mShadowPaint);
        canvas.drawLine(cx - halfSpan, cy, cx - gap, cy, mLinePaint);
        canvas.drawLine(cx + gap, cy, cx + halfSpan, cy, mLinePaint);

        // Center dot + subtle live aim dot showing 3-axis center-of-gravity compensation
        canvas.drawCircle(cx, cy, 2.2f * mDensity, mLinePaint);
        if (mSensor != null && mConfig.centerLock) {
            mSensor.getStabilizedPan(mYawPitch);
            float maxOff = 18f * mDensity;
            float ax = Math.max(-maxOff, Math.min(maxOff, mYawPitch[0] * 90f * mDensity));
            float ay = Math.max(-maxOff, Math.min(maxOff, -mYawPitch[1] * 90f * mDensity));
            canvas.drawCircle(cx + ax, cy + ay, 3.2f * mDensity, mShadowPaint);
            canvas.drawCircle(cx + ax, cy + ay, 2.0f * mDensity, mLinePaint);
        }

        // Label showing lock mode, live roll angle, and upright-flip indicator
        float deg = mSensor != null ? mSensor.getCurrentRollDeg() : 0f;
        boolean flipped = mConfig.uprightPreview && Math.abs(deg) > 105f;

        // Subtle rotating device-tilt reticle showing phone rotation around locked center of gravity
        float reticleR = 26f * mDensity;
        canvas.save();
        canvas.rotate(-deg, cx, cy);
        float tickIn = reticleR - 5f * mDensity;
        float tickOut = reticleR + 5f * mDensity;
        canvas.drawLine(cx - tickOut, cy, cx - tickIn, cy, mShadowPaint);
        canvas.drawLine(cx + tickIn, cy, cx + tickOut, cy, mShadowPaint);
        canvas.drawLine(cx - tickOut, cy, cx - tickIn, cy, mLinePaint);
        canvas.drawLine(cx + tickIn, cy, cx + tickOut, cy, mLinePaint);
        canvas.drawLine(cx, cy - reticleR - 3f * mDensity, cx, cy - reticleR + 4f * mDensity, mLinePaint);
        canvas.restore();

        String lockTag = "";
        if (mSensor != null && mConfig.centerLock) {
            lockTag = mSensor.getLastOutScale() > 0.05f ? " · 🔒" : " · EDGE";
        }
        String label = String.format(Locale.US, "HL %s  %+.0f°%s%s",
            mConfig.modeLabel(), deg, flipped ? " ↻" : "", lockTag);
        canvas.drawText(label, cx, cy - reticleR - 10f * mDensity, mTextPaint);
    }
}
