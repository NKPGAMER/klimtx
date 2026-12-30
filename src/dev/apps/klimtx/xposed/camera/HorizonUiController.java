package dev.apps.klimtx.xposed.camera;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.RelativeLayout;
import de.robv.android.xposed.XposedBridge;

public final class HorizonUiController {
    private static final int ID_CAMERA_APP_ROOT = 0x7f0b019f;
    private static final int ID_TOP_CONFIG_MENU = 0x7f0b0b8f;
    private static final int COLOR_GOLD = Color.parseColor("#FFCE16");
    private static final String TAG_BUTTON = "klimtx_hl_btn";
    private static final String TAG_HUD = "klimtx_hl_hud";

    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final HorizonConfig mConfig;
    private final HorizonSensorEngine mSensor;

    private ImageView mTopBtn;
    private HorizonIconDrawable mIcon;
    private HorizonHudView mHud;
    private Activity mLastActivity;

    public HorizonUiController(HorizonConfig cfg, HorizonSensorEngine sensor) {
        mConfig = cfg;
        mSensor = sensor;
    }

    public void attach(final Activity act) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        mLastActivity = act;
        mMain.post(new Runnable() {
            @Override
            public void run() {
                attachOnMain(act);
            }
        });
        mMain.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (mTopBtn == null || mHud == null) {
                    attachOnMain(act);
                }
            }
        }, 500L);
    }

    public void attachTopBar(final RelativeLayout topBar) {
        if (topBar == null) return;
        mMain.post(new Runnable() {
            @Override
            public void run() {
                injectTopBarButton(topBar.getContext(), topBar);
                applyState();
            }
        });
    }

    public void refresh() {
        mMain.post(new Runnable() {
            @Override
            public void run() {
                if (mLastActivity != null && (mTopBtn == null || mHud == null)) {
                    attachOnMain(mLastActivity);
                }
                applyState();
            }
        });
    }

    private void attachOnMain(Activity act) {
        try {
            View rootView = act.findViewById(ID_CAMERA_APP_ROOT);
            if (rootView instanceof FrameLayout) {
                FrameLayout root = (FrameLayout) rootView;
                View existingHud = root.findViewWithTag(TAG_HUD);
                if (existingHud instanceof HorizonHudView) {
                    mHud = (HorizonHudView) existingHud;
                } else {
                    mHud = new HorizonHudView(act, mConfig, mSensor);
                    mHud.setTag(TAG_HUD);
                    mHud.setVisibility(View.GONE);
                    FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
                    hlp.gravity = Gravity.CENTER;
                    root.addView(mHud, hlp);
                }
            }

            View topMenu = act.findViewById(ID_TOP_CONFIG_MENU);
            if (topMenu instanceof RelativeLayout) {
                injectTopBarButton(act, (RelativeLayout) topMenu);
            }
            applyState();
        } catch (Throwable t) {
            XposedBridge.log("[KlimtX-HL] UI attach failed: " + t);
        }
    }

    private void injectTopBarButton(Context ctx, RelativeLayout topBar) {
        if (ctx == null || topBar == null) return;
        View existingBtn = topBar.findViewWithTag(TAG_BUTTON);
        if (existingBtn instanceof ImageView) {
            mTopBtn = (ImageView) existingBtn;
            return;
        }
        float d = ctx.getResources().getDisplayMetrics().density;
        int size = Math.round(36f * d);
        mIcon = new HorizonIconDrawable(d);
        mTopBtn = new ImageView(ctx);
        mTopBtn.setTag(TAG_BUTTON);
        mTopBtn.setImageDrawable(mIcon);
        mTopBtn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        mTopBtn.setContentDescription("Horizon Lock");
        mTopBtn.setVisibility(View.GONE);
        mTopBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (HorizonState.isRecording()) {
                    v.animate().scaleX(0.88f).scaleY(0.88f).setDuration(80)
                        .withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(80).start())
                        .start();
                    return;
                }
                mConfig.reload();
                HorizonState.setDisableStockEis(mConfig.disableStockEis);
                boolean next = !HorizonState.isUserEnabled();
                HorizonState.setUserEnabled(next);
                if (mSensor != null) {
                    if (next) {
                        mSensor.lockBaseOrientation();
                    } else {
                        mSensor.unlockBaseOrientation();
                    }
                }
                XposedBridge.log("[KlimtX-HL] toggle -> " + next + " mode=" + mConfig.modeLabel());
                CameraHorizonHook.onUserToggled(next);
                applyState();
            }
        });
        RelativeLayout.LayoutParams blp = new RelativeLayout.LayoutParams(size, size);
        blp.addRule(RelativeLayout.CENTER_VERTICAL);
        blp.addRule(RelativeLayout.ALIGN_PARENT_START);
        // Place in empty slot to the right of the Flash icon
        blp.leftMargin = Math.round(68f * d);
        topBar.addView(mTopBtn, blp);
        XposedBridge.log("[KlimtX-HL] TopBar button injected into MainTopBarLayout");
    }

    private void applyState() {
        boolean showBtn = HorizonState.isMasterEnabled() && HorizonState.isInBackVideoMode();
        boolean active = HorizonState.isActive();
        boolean recording = HorizonState.isRecording();

        if (mTopBtn != null) {
            mTopBtn.setVisibility(showBtn ? View.VISIBLE : View.GONE);
            mTopBtn.setAlpha(recording ? 0.45f : 1.0f);
            if (mIcon != null) {
                mIcon.setActive(active);
            }
        }
        if (mHud != null) {
            mHud.updateVisibility();
        }
    }

    private static final class HorizonIconDrawable extends Drawable {
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float mDensity;
        private boolean mActive = false;

        HorizonIconDrawable(float density) {
            mDensity = density;
            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setStrokeWidth(1.9f * density);
            mPaint.setStrokeCap(Paint.Cap.ROUND);
            mFill.setStyle(Paint.Style.FILL);
        }

        void setActive(boolean active) {
            if (mActive != active) {
                mActive = active;
                invalidateSelf();
            }
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            float cx = b.exactCenterX();
            float cy = b.exactCenterY();
            float r = Math.min(b.width(), b.height()) * 0.34f;
            int fg = mActive ? COLOR_GOLD : Color.WHITE;

            // Subtle dark translucent badge for visibility on bright skies
            mFill.setColor(mActive ? Color.argb(120, 0, 0, 0) : Color.argb(75, 0, 0, 0));
            canvas.drawCircle(cx, cy, r + 3.5f * mDensity, mFill);

            mPaint.setColor(fg);
            // Outer circle
            canvas.drawCircle(cx, cy, r, mPaint);
            // Level horizon bar
            canvas.drawLine(cx - r * 0.68f, cy, cx + r * 0.68f, cy, mPaint);
            // Small center tick
            mFill.setColor(fg);
            canvas.drawCircle(cx, cy, 1.8f * mDensity, mFill);
            // Lock dot on top when active
            if (mActive) {
                canvas.drawArc(new RectF(cx - r, cy - r, cx + r, cy + r), -110f, 40f, false, mPaint);
            }
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(ColorFilter colorFilter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
