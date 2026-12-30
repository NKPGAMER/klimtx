package dev.apps.klimtx.ui.components;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.view.View;
import dev.apps.klimtx.ui.Strings;
import dev.apps.klimtx.ui.ThemeState;

public class TempChartView extends View {
    private static final int MAX_SAMPLES = 30;

    private final float[] mCpu = new float[MAX_SAMPLES];
    private final float[] mGpu = new float[MAX_SAMPLES];
    private final float[] mBatt = new float[MAX_SAMPLES];
    private int mCount = 0;

    private final Paint mGridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mPath = new Path();
    private final float mDensity;

    private static final int COL_CPU = Color.parseColor("#EF4444");
    private static final int COL_GPU = Color.parseColor("#38BDF8");
    private static final int COL_BATT = Color.parseColor("#22C55E");

    public TempChartView(Context context) {
        super(context);
        mDensity = context.getResources().getDisplayMetrics().density;

        mGridPaint.setStyle(Paint.Style.STROKE);
        mGridPaint.setStrokeWidth(dp(1));
        mGridPaint.setPathEffect(new DashPathEffect(new float[]{dp(3), dp(3)}, 0));

        mTextPaint.setTextSize(dp(10.5f));
        mTextPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));

        mLinePaint.setStyle(Paint.Style.STROKE);
        mLinePaint.setStrokeWidth(dp(2.2f));
        mLinePaint.setStrokeJoin(Paint.Join.ROUND);
        mLinePaint.setStrokeCap(Paint.Cap.ROUND);

        mDotPaint.setStyle(Paint.Style.FILL);
    }

    public void pushSample(float cpuC, float gpuC, float battC) {
        if (mCount == 0) {
            // Pre-fill full width baseline immediately, then scroll in real time
            for (int i = 0; i < MAX_SAMPLES; i++) {
                mCpu[i] = cpuC;
                mGpu[i] = gpuC;
                mBatt[i] = battC;
            }
            mCount = MAX_SAMPLES;
        } else {
            System.arraycopy(mCpu, 1, mCpu, 0, MAX_SAMPLES - 1);
            System.arraycopy(mGpu, 1, mGpu, 0, MAX_SAMPLES - 1);
            System.arraycopy(mBatt, 1, mBatt, 0, MAX_SAMPLES - 1);
            mCpu[MAX_SAMPLES - 1] = cpuC;
            mGpu[MAX_SAMPLES - 1] = gpuC;
            mBatt[MAX_SAMPLES - 1] = battC;
            // Backfill zeros when a series (e.g., CPU/GPU after root check) first becomes active
            if (cpuC > 0f && mCpu[0] <= 0f) {
                for (int i = 0; i < MAX_SAMPLES - 1; i++) {
                    if (mCpu[i] <= 0f) mCpu[i] = cpuC;
                }
            }
            if (gpuC > 0f && mGpu[0] <= 0f) {
                for (int i = 0; i < MAX_SAMPLES - 1; i++) {
                    if (mGpu[i] <= 0f) mGpu[i] = gpuC;
                }
            }
        }
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        setMeasuredDimension(w, (int) dp(154));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        float legendH = dp(24);
        float padL = dp(32);
        float padR = dp(10);
        float padT = legendH + dp(8);
        float padB = dp(10);
        float chartW = w - padL - padR;
        float chartH = h - padT - padB;

        // Current values legend row at top
        float curCpu = mCount > 0 ? mCpu[mCount - 1] : 0f;
        float curGpu = mCount > 0 ? mGpu[mCount - 1] : 0f;
        float curBatt = mCount > 0 ? mBatt[mCount - 1] : 0f;
        drawLegendItem(canvas, dp(4), dp(14), COL_CPU,
            Strings.tempCpu() + (curCpu > 0f ? String.format(" %.1f°C", curCpu) : " --"));
        drawLegendItem(canvas, w * 0.35f, dp(14), COL_GPU,
            Strings.tempGpu() + (curGpu > 0f ? String.format(" %.1f°C", curGpu) : " --"));
        drawLegendItem(canvas, w * 0.70f, dp(14), COL_BATT,
            Strings.tempBatt() + (curBatt > 0f ? String.format(" %.1f°C", curBatt) : " --"));

        // Compute dynamic Y scale
        float minY = 25f;
        float maxY = 65f;
        for (int i = 0; i < mCount; i++) {
            if (mCpu[i] > 0) {
                minY = Math.min(minY, mCpu[i] - 5f);
                maxY = Math.max(maxY, mCpu[i] + 5f);
            }
            if (mGpu[i] > 0) {
                minY = Math.min(minY, mGpu[i] - 5f);
                maxY = Math.max(maxY, mGpu[i] + 5f);
            }
            if (mBatt[i] > 0) {
                minY = Math.min(minY, mBatt[i] - 5f);
                maxY = Math.max(maxY, mBatt[i] + 5f);
            }
        }
        minY = Math.max(10f, (float) Math.floor(minY / 5f) * 5f);
        maxY = Math.min(115f, (float) Math.ceil(maxY / 5f) * 5f);
        if (maxY - minY < 15f) maxY = minY + 15f;

        mGridPaint.setColor(ThemeState.sIsLightTheme ? Color.parseColor("#240F172A") : Color.parseColor("#28FFFFFF"));
        mTextPaint.setColor(ThemeState.textMuted());

        int steps = 3;
        for (int s = 0; s <= steps; s++) {
            float ratio = s / (float) steps;
            float y = padT + chartH * (1f - ratio);
            canvas.drawLine(padL, y, w - padR, y, mGridPaint);
            int val = Math.round(minY + (maxY - minY) * ratio);
            canvas.drawText(val + "°", dp(2), y + dp(3.5f), mTextPaint);
        }

        if (mCount == 0) return;
        drawSeries(canvas, mCpu, COL_CPU, padL, padT, chartW, chartH, minY, maxY);
        drawSeries(canvas, mGpu, COL_GPU, padL, padT, chartW, chartH, minY, maxY);
        drawSeries(canvas, mBatt, COL_BATT, padL, padT, chartW, chartH, minY, maxY);
    }

    private void drawLegendItem(Canvas canvas, float x, float y, int color, String label) {
        mDotPaint.setColor(color);
        canvas.drawCircle(x + dp(4), y - dp(3.5f), dp(3.5f), mDotPaint);
        mTextPaint.setColor(ThemeState.textSecondary());
        canvas.drawText(label, x + dp(11), y, mTextPaint);
    }

    private void drawSeries(Canvas canvas, float[] data, int color, float padL, float padT,
                            float chartW, float chartH, float minY, float maxY) {
        mLinePaint.setColor(color);
        mDotPaint.setColor(color);
        mPath.reset();

        float span = Math.max(1f, maxY - minY);
        float denom = Math.max(1, MAX_SAMPLES - 1);
        int startIdx = 0;
        boolean started = false;
        float lastX = 0f, lastY = 0f;

        for (int i = startIdx; i < mCount; i++) {
            if (data[i] <= 0f) continue;
            float x = padL + chartW * ((MAX_SAMPLES - mCount + i) / denom);
            float norm = (data[i] - minY) / span;
            norm = Math.max(0f, Math.min(1f, norm));
            float y = padT + chartH * (1f - norm);
            if (!started) {
                mPath.moveTo(x, y);
                started = true;
            } else {
                mPath.lineTo(x, y);
            }
            lastX = x;
            lastY = y;
        }
        if (started) {
            if (mCount > 1) canvas.drawPath(mPath, mLinePaint);
            canvas.drawCircle(lastX, lastY, dp(3.2f), mDotPaint);
        }
    }

    private float dp(float v) {
        return v * mDensity;
    }
}
