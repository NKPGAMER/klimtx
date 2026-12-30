package dev.apps.klimtx.ui.pages;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import dev.apps.klimtx.core.KlimtConfig;
import dev.apps.klimtx.core.RootShell;
import dev.apps.klimtx.grip.GripCallService;
import dev.apps.klimtx.grip.GripNativeEngine;
import dev.apps.klimtx.grip.GripProfile;
import dev.apps.klimtx.grip.GripSensorEngine;
import dev.apps.klimtx.ui.GripTestActivity;
import dev.apps.klimtx.ui.GripTrainActivity;
import dev.apps.klimtx.ui.Strings;
import dev.apps.klimtx.ui.ThemeState;
import dev.apps.klimtx.ui.components.GlassCardView;
import dev.apps.klimtx.ui.components.UiKit;
import java.util.Locale;

public class GripAwarePage extends LinearLayout {
    public interface Host {
        KlimtConfig getConfig();
        void onGripConfigChanged();
    }

    public GripAwarePage(Context ctx, Host host) {
        super(ctx);
        setOrientation(LinearLayout.VERTICAL);
        build(ctx, host);
    }

    public void refresh(Context ctx, Host host) {
        build(ctx, host);
    }

    private void build(final Context ctx, final Host host) {
        removeAllViews();
        final KlimtConfig cfg = host.getConfig();
        GripProfile.loadIntoNative(ctx);
        final GripSensorEngine probe = new GripSensorEngine(ctx);
        int gap = UiKit.dp(ctx, 12);

        // Main toggle card
        GlassCardView mainCard = new GlassCardView(ctx);
        boolean enabled = cfg.gripAwareEnabled == 1;
        if (enabled) mainCard.setAccentTint(ThemeState.accent());

        mainCard.addBodyView(UiKit.makeSwitchRow(
            ctx,
            Strings.gripEnableTitle(),
            Strings.gripEnableDesc(),
            enabled,
            val -> {
                if (val && !GripProfile.getStats().hasHandModel()) {
                    new AlertDialog.Builder(ctx)
                        .setTitle(Strings.t(
                            "Chưa có dữ liệu huấn luyện",
                            "Training Required", "Требуется обучение", "Потрібне навчання"))
                        .setMessage(Strings.t(
                            "Bạn cần huấn luyện ít nhất tay trái và tay phải (bao gồm giữ im, rung, nhạc chuông) trước khi bật Grip-Aware cho cuộc gọi thật.",
                            "Please train Left and Right hand poses (including still, vibration, and ringtone) before enabling Grip-Aware for calls.",
                            "Сначала обучите левую и правую руку.", "Спочатку навчіть ліву і праву руку."))
                        .setPositiveButton(Strings.t("Train ngay", "Train Now", "Обучить", "Навчити"), (d, w) ->
                            ctx.startActivity(new Intent(ctx, GripTrainActivity.class)))
                        .setNegativeButton(Strings.cancel(), null)
                        .show();
                    build(ctx, host);
                    return;
                }
                cfg.gripAwareEnabled = val ? 1 : 0;
                host.onGripConfigChanged();
                build(ctx, host);
            }
        ));

        TextView note = UiKit.makeDesc(ctx, Strings.gripPhaseNote());
        note.setTextColor(ThemeState.info());
        mainCard.addBodyView(note, topLp(ctx, 10));

        TextView launchBtn = new TextView(ctx);
        launchBtn.setText(Strings.gripOpenTest());
        launchBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
        launchBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        launchBtn.setTextColor(ThemeState.sIsLightTheme ? Color.WHITE : Color.parseColor("#0F172A"));
        launchBtn.setGravity(Gravity.CENTER);
        launchBtn.setSingleLine(true);
        launchBtn.setMinHeight(UiKit.dp(ctx, 48));
        launchBtn.setPadding(UiKit.dp(ctx, 18), UiKit.dp(ctx, 12), UiKit.dp(ctx, 18), UiKit.dp(ctx, 12));
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setCornerRadius(UiKit.dp(ctx, 99));
        btnBg.setColor(ThemeState.accent());
        launchBtn.setBackground(btnBg);
        launchBtn.setOnClickListener(v -> {
            ThemeState.hapticTap(v);
            ctx.startActivity(new Intent(ctx, GripTestActivity.class));
        });
        mainCard.addBodyView(launchBtn, topLp(ctx, 14));
        addView(mainCard, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Live incoming-call overlay status & preview card
        GlassCardView callCard = new GlassCardView(ctx);
        boolean allOk = GripCallService.hasAllPermissions(ctx);
        if (allOk && enabled) callCard.setAccentTint(ThemeState.accent());
        callCard.addBodyView(UiKit.makeTitle(ctx, Strings.t(
            "Tích hợp cuộc gọi thật (Overlay)", "Live Call Overlay", "Оверлей вызова", "Оверлей виклику")));
        callCard.addBodyView(UiKit.makeDesc(ctx, Strings.t(
            "Chỉ bật cảm biến khi có cuộc gọi đến (0% pin lúc chờ), tự vẽ pill cạnh màn hình đè lên InCallUI & màn khoá.",
            "Sensors run only while ringing (0% idle drain). Draws edge pill over InCallUI & lockscreen.",
            "Датчики работают только при звонке.", "Датчики працюють лише під час дзвінка.")), topLp(ctx, 4));
        LinearLayout permRow = UiKit.makeRow(ctx);
        permRow.addView(statusPill(ctx, "Phone", GripCallService.hasPhonePerm(ctx)));
        permRow.addView(statusPill(ctx, "Answer", GripCallService.hasAnswerPerm(ctx)), leftLp(ctx, 6));
        permRow.addView(statusPill(ctx, "Overlay", GripCallService.hasOverlayPerm(ctx)), leftLp(ctx, 6));
        callCard.addBodyView(permRow, topLp(ctx, 10));

        LinearLayout callBtnRow = UiKit.makeRow(ctx);
        if (!allOk) {
            TextView grantBtn = UiKit.makeChip(ctx, Strings.t(
                "Cấp quyền", "Grant Perms", "Выдать права", "Надати права"), true, v -> {
                grantCallPermissions(ctx, host);
            });
            grantBtn.setSingleLine(true);
            callBtnRow.addView(grantBtn);
        }
        TextView previewBtn = UiKit.makeChip(ctx, Strings.t(
            "Thử Overlay 10s", "Test Overlay 10s", "Тест 10с", "Тест 10с"), allOk, v -> {
            if (!GripCallService.hasOverlayPerm(ctx)) {
                openOverlaySettings(ctx);
                return;
            }
            GripCallService.launchPreview(ctx);
            Toast.makeText(ctx, Strings.t(
                "Đang hiện pill nổi 10 giây (thử nghiêng máy hoặc kéo dọc)",
                "Showing edge pill overlay for 10s (tilt or drag vertically)",
                "Оверлей 10с", "Оверлей 10с"), Toast.LENGTH_LONG).show();
        });
        previewBtn.setSingleLine(true);
        callBtnRow.addView(previewBtn, allOk
            ? new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            : leftLp(ctx, 8));
        callCard.addBodyView(callBtnRow, topLp(ctx, 10));
        addView(callCard, topLp(ctx, gap));

        // TinyML Rust profile card
        GripProfile.Stats st = GripProfile.getStats();
        GlassCardView trainCard = new GlassCardView(ctx);
        if (st.hasHandModel()) trainCard.setAccentTint(ThemeState.info());
        trainCard.addBodyView(UiKit.makeTitle(ctx, Strings.gripTrainCardTitle()));
        String desc = String.format(Locale.US,
            "%d/5 poses · %d/25000 samples (T:%d C:%d OH:%d)%s",
            st.trainedPoseCount, st.totalSamples(),
            st.trainSourceCount, st.confirmSourceCount, st.oneHandSourceCount,
            st.mlpTrained ? String.format(Locale.US, " · MLP %.0f%%", st.lastAcc * 100f) : " · Rule fallback");
        trainCard.addBodyView(UiKit.makeDesc(ctx, desc), topLp(ctx, 4));

        LinearLayout trainRow1 = UiKit.makeRow(ctx);
        TextView trainBtn = UiKit.makeChip(ctx, Strings.gripTrainOpenBtn(), true, v ->
            ctx.startActivity(new Intent(ctx, GripTrainActivity.class)));
        trainBtn.setSingleLine(true);
        trainRow1.addView(trainBtn);
        TextView exportBtn = UiKit.makeChip(ctx, Strings.gripExportJson(), false, v -> {
            String path = GripProfile.exportToDownloads(ctx);
            Toast.makeText(ctx, path != null ? ("JSON -> " + path) : Strings.gripExportFail(), Toast.LENGTH_LONG).show();
        });
        exportBtn.setSingleLine(true);
        trainRow1.addView(exportBtn, leftLp(ctx, 8));
        trainCard.addBodyView(trainRow1, topLp(ctx, 10));

        LinearLayout trainRow2 = UiKit.makeRow(ctx);
        if (st.oneHandSourceCount > 0) {
            TextView clearOhBtn = UiKit.makeChip(ctx, Strings.gripClearOneHand(), false, v -> {
                int removed = GripProfile.clearOneHand(ctx);
                Toast.makeText(ctx, "Removed " + removed + " ONE_HAND", Toast.LENGTH_SHORT).show();
                build(ctx, host);
            });
            clearOhBtn.setSingleLine(true);
            trainRow2.addView(clearOhBtn);
        }
        TextView clearModelBtn = UiKit.makeChip(ctx, Strings.gripTrainResetBtn(), false, v -> {
            new AlertDialog.Builder(ctx)
                .setTitle(Strings.gripResetConfirmTitle())
                .setMessage(Strings.gripResetConfirmMsg())
                .setPositiveButton(Strings.gripTrainResetBtn(), (d, w) -> {
                    GripProfile.clearAll(ctx);
                    Toast.makeText(ctx, Strings.gripTrainResetDone(), Toast.LENGTH_SHORT).show();
                    build(ctx, host);
                })
                .setNegativeButton(Strings.cancel(), null)
                .show();
        });
        clearModelBtn.setSingleLine(true);
        trainRow2.addView(clearModelBtn, st.oneHandSourceCount > 0 ? leftLp(ctx, 8) : new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        trainCard.addBodyView(trainRow2, topLp(ctx, 8));
        addView(trainCard, topLp(ctx, gap));

        // Sensor & Rust engine capabilities card
        GlassCardView sensorCard = new GlassCardView(ctx);
        sensorCard.addBodyView(UiKit.makeTitle(ctx, Strings.gripSensorsTitle()));
        LinearLayout pills1 = UiKit.makeRow(ctx);
        pills1.addView(statusPill(ctx, "Rust", GripNativeEngine.isAvailable()));
        pills1.addView(statusPill(ctx, "LinAcc", probe.hasLinearAcc()), leftLp(ctx, 6));
        pills1.addView(statusPill(ctx, "Prox", probe.hasProximity()), leftLp(ctx, 6));
        sensorCard.addBodyView(pills1, topLp(ctx, 10));

        LinearLayout pills2 = UiKit.makeRow(ctx);
        pills2.addView(statusPill(ctx, "IMU", probe.hasImuHand()));
        pills2.addView(statusPill(ctx, "SAR", probe.hasSar()), leftLp(ctx, 6));
        pills2.addView(statusPill(ctx, "Motion", probe.hasMotion()), leftLp(ctx, 6));
        sensorCard.addBodyView(pills2, topLp(ctx, 6));

        TextView summary = UiKit.makeDesc(ctx, "50-100Hz · " + probe.getSensorsSummary());
        summary.setTypeface(Typeface.MONOSPACE);
        summary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        sensorCard.addBodyView(summary, topLp(ctx, 8));
        addView(sensorCard, topLp(ctx, gap));

        // Saved pill position card
        GlassCardView posCard = new GlassCardView(ctx);
        LinearLayout posRow = UiKit.makeRow(ctx);
        LinearLayout left = new LinearLayout(ctx);
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(UiKit.makeTitle(ctx, Strings.gripPosTitle()));
        String pct = String.format(Locale.US, "%d%% · %dms · %s",
            Math.round(cfg.gripPillYRatio * 100f),
            cfg.gripDebounceMs,
            cfg.gripInvertTilt ? Strings.gripAxisInverted() : Strings.gripAxisNormal());
        left.addView(UiKit.makeDesc(ctx, pct), topLp(ctx, 2));
        posRow.addView(left, new LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView resetChip = UiKit.makeChip(ctx, Strings.gripResetPos(), false, v -> {
            cfg.gripPillYRatio = 0.58f;
            cfg.gripDebounceMs = 350;
            cfg.gripInvertTilt = false;
            host.onGripConfigChanged();
            Toast.makeText(ctx, Strings.gripPosResetDone(), Toast.LENGTH_SHORT).show();
            build(ctx, host);
        });
        resetChip.setSingleLine(true);
        posRow.addView(resetChip, leftLp(ctx, 10));
        posCard.addBodyView(posRow);
        addView(posCard, topLp(ctx, gap));
    }

    private void grantCallPermissions(final Context ctx, final Host host) {
        new Thread(() -> {
            RootShell.Result r = RootShell.exec(
                "pm grant dev.apps.klimtx android.permission.READ_PHONE_STATE && "
                    + "pm grant dev.apps.klimtx android.permission.ANSWER_PHONE_CALLS && "
                    + "appops set dev.apps.klimtx SYSTEM_ALERT_WINDOW allow",
                3000L);
            final boolean okRoot = r.ok();
            post(() -> {
                if (okRoot && GripCallService.hasAllPermissions(ctx)) {
                    GripCallService.syncState(ctx);
                    Toast.makeText(ctx, Strings.t("Đã cấp đủ quyền gọi & overlay", "Permissions granted", "OK", "OK"), Toast.LENGTH_SHORT).show();
                    build(ctx, host);
                } else {
                    if (ctx instanceof Activity && (!GripCallService.hasPhonePerm(ctx) || !GripCallService.hasAnswerPerm(ctx))) {
                        ((Activity) ctx).requestPermissions(new String[]{
                            Manifest.permission.READ_PHONE_STATE,
                            Manifest.permission.ANSWER_PHONE_CALLS
                        }, 1002);
                    }
                    if (!GripCallService.hasOverlayPerm(ctx)) {
                        openOverlaySettings(ctx);
                    }
                }
            });
        }).start();
    }

    private static void openOverlaySettings(Context ctx) {
        try {
            ctx.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + ctx.getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable ignored) {}
    }

    private static TextView statusPill(Context ctx, String label, boolean ok) {
        TextView tv = UiKit.makePill(
            ctx,
            label + ": " + (ok ? "OK" : "N/A"),
            ok ? ThemeState.accent() : ThemeState.textMuted(),
            ok ? ThemeState.accentSoft() : ThemeState.surfaceSubtle()
        );
        tv.setSingleLine(true);
        return tv;
    }

    private static LayoutParams topLp(Context ctx, int dp) {
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = UiKit.dp(ctx, dp);
        return lp;
    }

    private static LayoutParams leftLp(Context ctx, int dp) {
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = UiKit.dp(ctx, dp);
        return lp;
    }
}
