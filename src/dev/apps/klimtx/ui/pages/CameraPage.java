package dev.apps.klimtx.ui.pages;

import android.content.Context;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import dev.apps.klimtx.core.CapabilityManager;
import dev.apps.klimtx.core.KlimtConfig;
import dev.apps.klimtx.ui.Strings;
import dev.apps.klimtx.ui.ThemeState;
import dev.apps.klimtx.ui.components.GlassCardView;
import dev.apps.klimtx.ui.components.UiKit;

public class CameraPage extends LinearLayout {
    public interface Host {
        KlimtConfig getConfig();
        void onCameraConfigChanged();
    }

    private static final String CAMERA_PKG = "com.android.camera";

    public CameraPage(Context ctx, Host host) {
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
        final CapabilityManager.Status cap = CapabilityManager.getCached();
        int gap = UiKit.dp(ctx, 12);

        // LSPosed / Camera scope status card
        boolean lspOk = cap != null && cap.lsposedActive;
        boolean scopeOk = cap != null && cap.lsposedScopes != null && cap.lsposedScopes.contains(CAMERA_PKG);
        boolean scopeKnown = cap != null && cap.scopeDbReadable;

        GlassCardView statusCard = new GlassCardView(ctx);
        LinearLayout pillRow = UiKit.makeRow(ctx);
        pillRow.addView(statusPill(ctx, lspOk ? "LSPosed: OK" : "LSPosed: OFF", lspOk));
        if (scopeKnown) {
            pillRow.addView(statusPill(ctx, scopeOk ? "Camera Scope: OK" : "Camera Scope: OFF", scopeOk), leftLp(ctx, 8));
        } else {
            pillRow.addView(UiKit.makePill(ctx, "Scope: com.android.camera", ThemeState.textSecondary(), ThemeState.surfaceChip()), leftLp(ctx, 8));
        }
        statusCard.addBodyView(pillRow);

        if (!lspOk || (scopeKnown && !scopeOk)) {
            TextView hint = UiKit.makeDesc(ctx, Strings.t(
                "Hãy bật module KlimtX và tích chọn \"Camera\" (com.android.camera) trong LSPosed Manager, sau đó buộc dừng Camera.",
                "Enable KlimtX and check \"Camera\" (com.android.camera) in LSPosed Manager, then force-stop Camera.",
                "Включите KlimtX и выберите Camera в LSPosed, затем перезапустите камеру.",
                "Увімкніть KlimtX і виберіть Camera в LSPosed, потім перезапустіть камеру."));
            hint.setTextColor(ThemeState.warn());
            statusCard.addBodyView(hint, topLp(ctx, 8));
        } else {
            TextView hint = UiKit.makeDesc(ctx, Strings.t(
                "Các thay đổi có hiệu lực khi mở lại chế độ Video trong MiuiCamera (hoặc quay lại từ background).",
                "Changes take effect when reopening Video mode in MiuiCamera (or resuming Camera).",
                "Изменения применяются при повторном открытии режима видео.",
                "Зміни застосовуються при повторному відкритті режиму відео."));
            statusCard.addBodyView(hint, topLp(ctx, 8));
        }
        addView(statusCard, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Horizon Lock Box
        GlassCardView hlCard = new GlassCardView(ctx);
        boolean masterOn = cfg.horizonMasterEnabled == 1;
        if (masterOn) hlCard.setAccentTint(ThemeState.accent());

        hlCard.addBodyView(UiKit.makeTitle(ctx, "Horizon Lock"));
        hlCard.addBodyView(UiKit.makeSwitchRow(
            ctx,
            Strings.t("Kích hoạt Horizon Lock", "Enable Horizon Lock", "Включить Horizon Lock", "Увімкнути Horizon Lock"),
            Strings.t(
                "Gắn GLES proxy pass-through khi mở Video (camera sau). Bấm nút trên thanh Top bar Camera để bật/tắt tức thì.",
                "Attaches pass-through GLES proxy in rear Video mode. Tap the Camera Top bar button to toggle instantly.",
                "Подключает GLES прокси в режиме видео (основная камера). Переключение кнопкой сверху.",
                "Підключає GLES проксі в режимі відео (основна камера). Перемикання кнопкою зверху."),
            masterOn,
            val -> {
                cfg.horizonMasterEnabled = val ? 1 : 0;
                host.onCameraConfigChanged();
                build(ctx, host);
            }
        ), topLp(ctx, 8));

        LinearLayout subOpts = new LinearLayout(ctx);
        subOpts.setOrientation(LinearLayout.VERTICAL);

        // Lock angle mode chips
        TextView modeLbl = UiKit.makeDesc(ctx, Strings.t("Phạm vi khóa góc", "Lock Angle Range", "Диапазон угла", "Діапазон кута"));
        modeLbl.setTextColor(ThemeState.textSecondary());
        subOpts.addView(modeLbl, topLp(ctx, 12));

        LinearLayout modeRow = UiKit.makeRow(ctx);
        String[] modeLabels = new String[]{"360°", "±45°", "±30°"};
        for (int i = 0; i < modeLabels.length; i++) {
            final int mode = i;
            TextView chip = UiKit.makeChip(ctx, modeLabels[i], cfg.horizonLockMode == mode, v -> {
                cfg.horizonLockMode = mode;
                host.onCameraConfigChanged();
                build(ctx, host);
            });
            LayoutParams clp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) clp.leftMargin = UiKit.dp(ctx, 8);
            modeRow.addView(chip, clp);
        }
        subOpts.addView(modeRow, topLp(ctx, 8));

        // Fast Shutter (Anti-Motion-Blur) chips
        TextView shutterLbl = UiKit.makeDesc(ctx, Strings.t(
            "Chống mờ khi xoay nhanh (Fast Shutter)",
            "Fast Shutter (Anti-Motion-Blur)",
            "Быстрая выдержка",
            "Швидка витримка"));
        shutterLbl.setTextColor(ThemeState.textSecondary());
        subOpts.addView(shutterLbl, topLp(ctx, 12));

        LinearLayout shutterRow = UiKit.makeRow(ctx);
        String[] shutterLabels = new String[]{
            Strings.t("Tắt", "Off", "Выкл", "Вимк"),
            "Auto 1/250s",
            "1/120s"
        };
        for (int i = 0; i < shutterLabels.length; i++) {
            final int sm = i;
            TextView chip = UiKit.makeChip(ctx, shutterLabels[i], cfg.horizonFastShutterMode == sm, v -> {
                cfg.horizonFastShutterMode = sm;
                host.onCameraConfigChanged();
                build(ctx, host);
            });
            LayoutParams clp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) clp.leftMargin = UiKit.dp(ctx, 8);
            shutterRow.addView(chip, clp);
        }
        subOpts.addView(shutterRow, topLp(ctx, 8));

        // Dynamic Zoom (Gyroflow-style adaptive crop) switch
        subOpts.addView(UiKit.makeSwitchRow(
            ctx,
            Strings.t("Thu phóng động (Dynamic Zoom)", "Dynamic Zoom (Gyroflow)", "Динамический зум", "Динамічний зум"),
            Strings.t(
                "Giữ nguyên góc rộng 1.0× khi cầm thẳng, chỉ tự crop vừa đủ khi nghiêng/xoay máy (không hở viền đen).",
                "Keeps full 1.0× lens FOV when upright; dynamically crops only as much as needed when tilted/spinning.",
                "Сохраняет полный угол 1.0×, кропит только при наклоне.",
                "Зберігає повний кут 1.0×, кропить лише при нахилі."),
            cfg.horizonDynamicZoom,
            val -> {
                cfg.horizonDynamicZoom = val;
                host.onCameraConfigChanged();
            }
        ), topLp(ctx, 10));

        // Rolling Shutter compensation switch
        subOpts.addView(UiKit.makeSwitchRow(
            ctx,
            Strings.t("Bù méo Rolling Shutter (3D)", "Rolling Shutter Un-Skew (3D)", "Компенсация Rolling Shutter", "Компенсація Rolling Shutter"),
            Strings.t(
                "Khử méo/nghiêng từng dòng khi quăng xoay nhanh bằng gyro 400Hz & homography 3D.",
                "Per-row un-skew during fast whips using 400Hz hardware gyro & 3D homography.",
                "Построчная компенсация при быстром вращении (400Гц гироскоп).",
                "Порядкова компенсація під час швидкого обертання (400Гц гіроскоп)."),
            cfg.horizonRollingShutter,
            val -> {
                cfg.horizonRollingShutter = val;
                host.onCameraConfigChanged();
            }
        ), topLp(ctx, 10));

        // Gyro latency offset slider
        subOpts.addView(UiKit.makeSlider(
            ctx,
            Strings.t("Độ trễ Gyro Offset", "Gyro Latency Offset", "Смещение Gyro", "Зміщення Gyro"),
            -60, 60, cfg.horizonGyroOffsetMs, " ms",
            (v, commit) -> {
                cfg.horizonGyroOffsetMs = v;
                if (commit) host.onCameraConfigChanged();
            }
        ), topLp(ctx, 14));

        // Smoothing slider
        subOpts.addView(UiKit.makeSlider(
            ctx,
            Strings.t("Độ mượt (Smoothing)", "Smoothing", "Сглаживание", "Згладжування"),
            0, 90, cfg.horizonSmoothing, "%",
            (v, commit) -> {
                cfg.horizonSmoothing = v;
                if (commit) host.onCameraConfigChanged();
            }
        ), topLp(ctx, 12));

        // 3-Axis Center-of-Gravity stabilization switch
        subOpts.addView(UiKit.makeSwitchRow(
            ctx,
            Strings.t("Ổn định trọng tâm 3 trục", "3-Axis Center Lock", "3-осевая стабилизация центра", "3-осьова стабілізація центру"),
            Strings.t(
                "Giữ cố định điểm ngắm (pitch/yaw) khi xoay qua lại hoặc xoay 360° (dùng homography 3D + neo giữ có độ trễ).",
                "Locks the aim point (pitch/yaw) during oscillation or 360° spins using 3D homography and a hold-gated anchor.",
                "Удерживает точку прицела при вращении.",
                "Утримує точку прицілу під час обертання."),
            cfg.horizonCenterLock,
            val -> {
                cfg.horizonCenterLock = val;
                host.onCameraConfigChanged();
                build(ctx, host);
            }
        ), topLp(ctx, 10));

        // Center-Lock Margin (Fixed Crop Headroom) chips
        TextView marginLbl = UiKit.makeDesc(ctx, Strings.t(
            "Biên dự phòng giữ trọng tâm (khuyên dùng 0.6× +25%)",
            "Center-Lock Headroom (0.6× +25% recommended)",
            "Запас кропа для центра",
            "Запас кропу для центру"));
        marginLbl.setTextColor(ThemeState.textSecondary());
        subOpts.addView(marginLbl, topLp(ctx, 8));

        LinearLayout marginRow = UiKit.makeRow(ctx);
        int[] marginVals = new int[]{0, 15, 25, 35};
        for (int i = 0; i < marginVals.length; i++) {
            final int mv = marginVals[i];
            String lbl = mv == 0 ? "0%" : ("+" + mv + "%");
            TextView chip = UiKit.makeChip(ctx, lbl, cfg.horizonMarginPct == mv, v -> {
                cfg.horizonMarginPct = mv;
                host.onCameraConfigChanged();
                build(ctx, host);
            });
            LayoutParams clp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) clp.leftMargin = UiKit.dp(ctx, 8);
            marginRow.addView(chip, clp);
        }
        subOpts.addView(marginRow, topLp(ctx, 6));

        // Translation & wrist-pivot offset damping switch (Stable-Action inspired)
        subOpts.addView(UiKit.makeSwitchRow(
            ctx,
            Strings.t("Bù lệch tay / cổ tay (Translation)", "Hand & Wrist Translation Damping", "Компенсация смещения руки", "Компенсація зміщення руки"),
            Strings.t(
                "Tích phân gia tốc tuyến tính 400Hz (trừ trọng lực & lực ly tâm cổ tay) để giữ trọng tâm khi rung/quăng tay.",
                "400Hz linear-accel integration (gravity & wrist centrifugal removed) to counter hand/wrist offset shifts.",
                "Компенсация линейного смещения руки и запястья (400Гц).",
                "Компенсація лінійного зміщення руки й зап'ястя (400Гц)."),
            cfg.horizonTransLock,
            val -> {
                cfg.horizonTransLock = val;
                host.onCameraConfigChanged();
            }
        ), topLp(ctx, 8));

        // Smart Upright Preview switch
        subOpts.addView(UiKit.makeSwitchRow(
            ctx,
            Strings.t("Tự lật preview khi cầm ngược", "Smart Upright Preview", "Автопереворот превью", "Автопереворот прев'ю"),
            Strings.t(
                "Khi cầm máy ngược (>105°), tự lật thuận chiều preview để tránh bị ngược tay (video ghi ra vẫn giữ khóa 360°).",
                "Flips only the viewfinder upright when held upside-down (>105°) so steering never inverts; recorded MP4 stays 360° locked.",
                "Переворачивает только превью при удержании вверх ногами (>105°).",
                "Перевертає лише прев'ю при триманні догори дриґом (>105°)."),
            cfg.horizonUprightPreview,
            val -> {
                cfg.horizonUprightPreview = val;
                host.onCameraConfigChanged();
            }
        ), topLp(ctx, 6));

        // Disable Stock EIS switch
        subOpts.addView(UiKit.makeSwitchRow(
            ctx,
            Strings.t("Tắt EIS gốc của Xiaomi", "Disable Stock EIS", "Отключить штатный EIS", "Вимкнути штатний EIS"),
            Strings.t(
                "Tắt chống rung phần mềm khi bật Horizon Lock (chỉ giữ OIS) để tránh crop chồng hoặc lệch pha.",
                "Disables software EIS while Horizon Lock is active (keeps OIS) to avoid double crop or phase lag.",
                "Отключает программный EIS при активном Horizon Lock.",
                "Вимикає програмний EIS при активному Horizon Lock."),
            cfg.horizonDisableStockEis,
            val -> {
                cfg.horizonDisableStockEis = val;
                host.onCameraConfigChanged();
            }
        ), topLp(ctx, 6));

        // Show HUD switch
        subOpts.addView(UiKit.makeSwitchRow(
            ctx,
            Strings.t("Vạch chỉ báo chân trời", "Horizon Indicator HUD", "Индикатор горизонта", "Індикатор горизонту"),
            Strings.t(
                "Hiện vạch ngang và góc nghiêng trên viewfinder (tự làm mờ khi đang quay).",
                "Shows a thin level line and tilt angle on the viewfinder (dims while recording).",
                "Показывает линию горизонта и угол наклона.",
                "Показує лінію горизонту та кут нахилу."),
            cfg.horizonShowHud,
            val -> {
                cfg.horizonShowHud = val;
                host.onCameraConfigChanged();
            }
        ), topLp(ctx, 6));

        UiKit.setEnabledTree(subOpts, masterOn);
        hlCard.addBodyView(subOpts);

        addView(hlCard, topLp(ctx, gap));
    }

    private TextView statusPill(Context ctx, String label, boolean ok) {
        return UiKit.makePill(ctx, label,
            ok ? ThemeState.accent() : ThemeState.warn(),
            ok ? ThemeState.accentSoft() : ThemeState.warnSoft());
    }

    private static LayoutParams topLp(Context ctx, float dp) {
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = UiKit.dp(ctx, dp);
        return lp;
    }

    private static LayoutParams leftLp(Context ctx, float dp) {
        LayoutParams lp = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = UiKit.dp(ctx, dp);
        return lp;
    }
}
