package dev.apps.klimtx.ui;

import java.util.Locale;

public final class Strings {
    private static volatile String sLang = "en"; // "vi", "en", "ru", "uk"

    private Strings() {}

    public static void resolve(String langMode) {
        if ("vi".equals(langMode) || "en".equals(langMode) || "ru".equals(langMode) || "uk".equals(langMode)) {
            sLang = langMode;
            return;
        }
        String sys = Locale.getDefault().getLanguage().toLowerCase(Locale.ROOT);
        if ("vi".equals(sys)) sLang = "vi";
        else if ("ru".equals(sys)) sLang = "ru";
        else if ("uk".equals(sys)) sLang = "uk";
        else sLang = "en";
    }

    public static String currentLangName(String langMode) {
        if ("vi".equals(langMode)) return "Tiếng Việt";
        if ("en".equals(langMode)) return "English";
        if ("ru".equals(langMode)) return "Русский";
        if ("uk".equals(langMode)) return "Українська";
        return langAuto();
    }

    public static String t(String vi, String en, String ru, String uk) {
        switch (sLang) {
            case "vi": return vi;
            case "ru": return ru;
            case "uk": return uk;
            default: return en;
        }
    }

    // Tabs
    public static String tabHome() { return t("Trang chủ", "Home", "Главная", "Головна"); }
    public static String tabFeatures() { return t("Tính năng", "Features", "Функции", "Функції"); }
    public static String tabSettings() { return t("Cài đặt", "Settings", "Настройки", "Налаштування"); }

    // Common
    public static String on() { return t("BẬT", "ON", "ВКЛ", "УВІМК"); }
    public static String off() { return t("TẮT", "OFF", "ВЫКЛ", "ВИМК"); }
    public static String cancel() { return t("Hủy", "Cancel", "Отмена", "Скасувати"); }
    public static String confirm() { return t("Xác nhận", "Confirm", "Подтвердить", "Підтвердити"); }
    public static String save() { return t("Lưu", "Save", "Сохранить", "Зберегти"); }
    public static String close() { return t("Đóng", "Close", "Закрыть", "Закрити"); }
    public static String copy() { return t("Sao chép", "Copy", "Копировать", "Копіювати"); }
    public static String copied() { return t("Đã sao chép", "Copied", "Скопировано", "Скопійовано"); }
    public static String readOnly() { return t("CHỈ XEM", "READ-ONLY", "ТОЛЬКО ЧТЕНИЕ", "ЛИШЕ ПЕРЕГЛЯД"); }
    public static String active() { return t("Hoạt động", "Active", "Активно", "Активно"); }
    public static String missing() { return t("Chưa có", "Missing", "Отсутствует", "Відсутнє"); }

    // Status pills
    public static String statusRootOk() { return t("Root: Có", "Root: OK", "Root: Есть", "Root: Є"); }
    public static String statusRootNo() { return t("Root: Không", "Root: No", "Root: Нет", "Root: Немає"); }
    public static String statusLspOk() { return t("LSPosed: Bật", "LSPosed: Active", "LSPosed: Активен", "LSPosed: Активний"); }
    public static String statusLspNo() { return t("LSPosed: Tắt", "LSPosed: Inactive", "LSPosed: Выкл", "LSPosed: Вимк"); }
    public static String statusAureumOk() { return t("Aureum: Hỗ trợ", "Aureum: Ready", "Aureum: Готов", "Aureum: Готовий"); }
    public static String statusAureumNo() { return t("Aureum: Không", "Aureum: N/A", "Aureum: Нет", "Aureum: Немає"); }

    // Profiles
    public static String profileName(int id) {
        switch (id) {
            case 0: return t("Mặc định", "Stock", "Сток", "Сток");
            case 1: return t("Tiết kiệm", "Battery", "Экономия", "Економія");
            case 2: return t("Cân bằng", "Balanced", "Баланс", "Баланс");
            case 3: return t("Chơi game", "Gaming", "Игры", "Ігри");
            case 4: return t("Cực đại", "Extreme", "Экстрим", "Екстрим");
            default: return t("Tùy chỉnh", "Custom", "Свой", "Власний");
        }
    }

    public static String profileDesc(int id) {
        switch (id) {
            case 0: return t("Giữ nguyên thông số gốc của hệ thống", "Keep factory kernel defaults", "Заводские настройки ядра", "Заводські налаштування ядра");
            case 1: return t("Hạ xung nhịp, giảm nhiệt và tiết kiệm pin", "Lower clocks for cooler runtime", "Низкие частоты для экономии заряда", "Нижчі частоти для економії заряду");
            case 2: return t("Tối ưu mượt mà hằng ngày", "Balanced daily smoothness", "Баланс плавности на каждый день", "Баланс плавності на кожен день");
            case 3: return t("Mở khóa xung, boost GPU & FPSGO", "Unlocked clocks, GPU & FPSGO boost", "Разгон, ускорение GPU и FPSGO", "Розгін, прискорення GPU та FPSGO");
            case 4: return t("Hiệu năng cao nhất, giới hạn nhiệt 48°C", "Peak sustained performance (48°C)", "Макс. производительность (48°C)", "Макс. продуктивність (48°C)");
            default: return t("Cấu hình tùy chỉnh", "Custom profile", "Пользовательский профиль", "Власний профіль");
        }
    }

    // Home Dashboard
    public static String quickBypass() { return t("Bypass Sạc", "Bypass Charge", "Обход зарядки", "Обхід зарядки"); }
    public static String quickUnlock() { return t("Mở khóa sạc", "Unlock Charger", "Разблок. зарядки", "Розблок. зарядки"); }
    public static String batteryTitle() { return t("Thông tin pin", "Battery Info", "Батарея", "Батарея"); }
    public static String statSoc() { return t("Mức pin", "Level", "Заряд", "Заряд"); }
    public static String statPower() { return t("Công suất", "Power", "Мощность", "Потужність"); }
    public static String statCurrent() { return t("Dòng điện", "Current", "Ток", "Струм"); }
    public static String statBattTemp() { return t("Nhiệt độ pin", "Battery Temp", "Темп. АКБ", "Темп. АКБ"); }
    public static String statChargeMa() { return t("Dòng vào", "Charge In", "Ток зарядки", "Струм зарядки"); }
    public static String statDischargeMa() { return t("Dòng xả", "Discharge", "Разряд", "Розряд"); }
    public static String statVoltage() { return t("Điện áp", "Voltage", "Напряжение", "Напруга"); }
    public static String statUsb() { return t("Nguồn USB", "USB Source", "Источник USB", "Джерело USB"); }
    public static String modePrefix() { return t("Chế độ: ", "Mode: ", "Режим: ", "Режим: "); }
    public static String modeBypass() { return t("Bypass", "Bypass", "Обход", "Обхід"); }
    public static String modeBypassLow() { return t("Bypass (Nạp pin thấp)", "Bypass (Low SoC)", "Обход (Низкий заряд)", "Обхід (Низький заряд)"); }
    public static String modeLimit() { return t("Giới hạn sạc", "Charge Limit", "Лимит зарядки", "Ліміт зарядки"); }
    public static String modeUnlock() { return t("Mở khóa sạc", "Unlock Charger", "Разблок. зарядки", "Розблок. зарядки"); }
    public static String modeStock() { return t("Mặc định", "Stock", "Сток", "Сток"); }
    public static String modeMissing() { return t("Không hỗ trợ", "Unsupported", "Не поддерживается", "Не підтримується"); }
    public static String usbUnplugged() { return t("Chưa cắm sạc", "Unplugged", "Не подключено", "Не підключено"); }

    public static String tempTitle() { return t("Biểu đồ nhiệt độ", "Temperature Chart", "Температура", "Температура"); }
    public static String tempSub(int sec) { return t("Cập nhật mỗi " + sec + " giây", "Live every " + sec + "s", "Обновление каждые " + sec + "с", "Оновлення кожні " + sec + "с"); }
    public static String tier(int tier) { return t("Bậc " + tier, "Tier " + tier, "Уровень " + tier, "Рівень " + tier); }
    public static String tempCpu() { return "CPU"; }
    public static String tempGpu() { return "GPU"; }
    public static String tempBatt() { return t("Pin", "Battery", "Батарея", "Батарея"); }

    public static String clocksTitle() { return t("Xung nhịp CPU / GPU", "CPU / GPU Clocks", "Частоты CPU / GPU", "Частоти CPU / GPU"); }
    public static String clocksSubRoot() { return t("Chạm nhân 1–7 để bật/tắt (CPU0 được bảo vệ)", "Tap cores 1–7 to toggle (CPU0 protected)", "Нажмите на ядра 1–7 (CPU0 защищено)", "Натисніть на ядра 1–7 (CPU0 захищено)"); }
    public static String clocksSubReadOnly() { return t("Chỉ xem (cần quyền Root để bật/tắt nhân)", "View only (Root required to toggle cores)", "Только чтение (нужен Root для ядер)", "Лише перегляд (потрібен Root)"); }
    public static String coreOff() { return t("TẮT", "OFF", "ВЫКЛ", "ВИМК"); }
    public static String coreBootProtected() { return t("CPU0 là nhân khởi động, không thể tắt", "CPU0 is protected and cannot be disabled", "CPU0 защищено и не может быть отключено", "CPU0 захищене і не може бути вимкнене"); }
    public static String coreMinGuard() { return t("Cần giữ ít nhất 2 nhân hoạt động", "At least 2 cores must stay online", "Минимум 2 ядра должны работать", "Мінімум 2 ядра мають працювати"); }
    public static String coreWriteFailed() { return t("Không thể thay đổi trạng thái nhân", "Failed to toggle core state", "Не удалось изменить состояние ядра", "Не вдалося змінити стан ядра"); }

    public static String gameBannerIdle() { return t("Giám sát game: Đang chờ", "Game Watcher: Idle", "Мониторинг игр: Ожидание", "Моніторинг ігор: Очікування"); }
    public static String gameBannerActive(String pkg) { return t("Đang chơi: " + pkg, "Active game: " + pkg, "Активная игра: " + pkg, "Активна гра: " + pkg); }
    public static String gameBannerGrace(int sec, String pkg) { return t("Đếm ngược " + sec + "s · " + pkg, "Cooldown " + sec + "s · " + pkg, "Таймер " + sec + "с · " + pkg, "Таймер " + sec + "с · " + pkg); }

    // Features Tab
    public static String featChargingTitle() { return t("Sạc & Pin", "Charging", "Зарядка", "Зарядка"); }
    public static String featChargingDesc() { return t("Bypass Charging, giới hạn mức sạc & mở khóa sạc nhanh", "Bypass Charging, charge limit & unlock charger", "Обход зарядки, лимит и разблокировка", "Обхід зарядки, ліміт і розблокування"); }
    public static String featPerfTitle() { return t("Hiệu năng", "Performance", "Производительность", "Продуктивність"); }
    public static String featPerfDesc() { return t("Unleash Mode v7, hồ sơ xung nhịp & tùy chỉnh nhiệt", "Unleash Mode v7, clock profiles & thermal limits", "Unleash v7, профили частот и лимиты", "Unleash v7, профілі частот і ліміти"); }
    public static String featGamesTitle() { return t("Trò chơi", "Games", "Игры", "Ігри"); }
    public static String featGamesDesc() { return t("Tự động chuyển hồ sơ & bật Bypass khi mở game", "Auto switch profile & bypass charging per game", "Автопрофиль и обход зарядки в играх", "Автопрофіль та обхід зарядки в іграх"); }
    public static String featLsposedTitle() { return t("System Tweaks (LSPosed)", "System Tweaks (LSPosed)", "Твики системы (LSPosed)", "Твіки системи (LSPosed)"); }
    public static String featLsposedDesc() { return t("Sẵn sàng tích hợp các hook hệ thống (yêu cầu LSPosed + scope)", "Ready for future system hooks (requires LSPosed + scopes)", "Готово для будущих хуков (нужен LSPosed)", "Готово для майбутніх хуків (потрібен LSPosed)"); }

    // Charging Page
    public static String bypassTitle() { return "Bypass Charging"; }
    public static String bypassDesc() { return t("Dùng nguồn trực tiếp từ sạc, không nạp vào pin", "Power device directly from USB without charging battery", "Питание напрямую от USB без зарядки АКБ", "Живлення напряму від USB без зарядки АКБ"); }
    public static String bypassTip() { return t("Ở tải cực cao (game 120fps / AnTuTu), PMIC MT6379 có thể mượn nhẹ 1–2% pin để giữ ổn định nguồn.", "Under extreme loads, MT6379 PMIC may briefly draw 1–2% from battery to stabilize VSYS.", "При пиковой нагрузке PMIC может кратковременно брать 1–2% с батареи.", "При піковому навантаженні PMIC може брати 1–2% з батареї."); }
    public static String bypassGuardTitle() { return t("Bảo vệ pin yếu (<15%)", "Low SoC Guard (<15%)", "Защита от разряда (<15%)", "Захист від розряду (<15%)"); }
    public static String bypassGuardDesc() { return t("Tạm sạc lên 20% nếu pin quá thấp khi đang bật Bypass", "Temporarily charge to 20% if battery drops too low", "Временно заряжать до 20% при низком заряде", "Тимчасово заряджати до 20% при низькому заряді"); }
    public static String bypassAutoTitle() { return t("Tự động bật Bypass Sạc khi chơi game", "Auto Bypass Charging in Games", "Авто-обход зарядки в играх", "Авто-обхід зарядки в іграх"); }
    public static String bypassAutoDesc() {
        return t(
            "Khi mở game đã chọn bên dưới, KlimtX tự chuyển sang dùng nguồn trực tiếp từ củ sạc (không nạp vào pin) để giảm nóng máy và hạn chế chai pin. Thoát game sẽ tự tắt.",
            "When a selected game is open, KlimtX switches to direct charger power (skipping the battery) to reduce heat and wear. Automatically turns off when you exit.",
            "При запуске выбранной игры питание идёт напрямую от зарядки (минуя АКБ), снижая нагрев и износ. Выключается после выхода.",
            "Коли відкрито обрану гру, живлення йде напряму від зарядки (минаючи АКБ), зменшуючи нагрів і знос. Вимикається після виходу."
        );
    }

    public static String limitTitle() { return t("Giới hạn mức sạc", "Charge Limit", "Лимит зарядки", "Ліміт зарядки"); }
    public static String limitDesc() { return t("Ngừng sạc khi đạt ngưỡng để bảo vệ tuổi thọ pin", "Stop charging at target percentage to protect battery health", "Останавливать зарядку на заданном уровне", "Зупиняти зарядку на заданому рівні"); }
    public static String limitLevel() { return t("Mức dừng sạc", "Stop Level", "Уровень остановки", "Рівень зупинки"); }
    public static String limitHyst() { return t("Độ trễ nạp lại (Hysteresis)", "Resume Hysteresis", "Гистерезис возобновления", "Гістерезис відновлення"); }

    public static String unlockTitle() { return t("Mở khóa sạc nhanh", "Unlock Charger", "Разблокировка зарядки", "Розблокування зарядки"); }
    public static String unlockDesc() { return t("Gỡ giới hạn nhiệt phần mềm (giữ bảo vệ JEITA/Step)", "Remove software thermal throttling (keeps JEITA/Step guards)", "Снять программные лимиты (JEITA сохраняется)", "Зняти програмні ліміти (JEITA зберігається)"); }
    public static String unlockTarget() { return t("Mức pin mục tiêu", "Target Level", "Целевой уровень", "Цільовий рівень"); }
    public static String unlockMaxTemp() { return t("Nhiệt độ tối đa", "Max Temperature", "Макс. температура", "Макс. температура"); }
    public static String unlockWarnTitle() { return t("Cảnh báo mở khóa sạc", "Unlock Charger Warning", "Предупреждение", "Попередження"); }
    public static String unlockWarnMsg(int target, int temp) {
        return t(
            "Tính năng này sẽ gỡ giới hạn dòng sạc nhiệt độ phần mềm đến " + target + "% (tự ngắt nếu pin vượt " + temp + "°C). Thiết bị sẽ nóng hơn bình thường. Tiếp tục?",
            "This removes software thermal charging throttles up to " + target + "% (auto-caps at " + temp + "°C). Device will run warmer than usual. Continue?",
            "Снимает программный термоконтроль зарядки до " + target + "% (лимит " + temp + "°C). Нагрев увеличится. Продолжить?",
            "Знімає програмний термоконтроль зарядки до " + target + "% (ліміт " + temp + "°C). Нагрів зросте. Продовжити?"
        );
    }
    public static String overriddenBy(String mode) { return t("Đang bị ghi đè bởi: " + mode, "Overridden by: " + mode, "Перекрыто: " + mode, "Перекрито: " + mode); }

    // Performance Page
    public static String unleashTitle() { return t("Bung hết hiệu năng (Unleash v7)", "Unleash Mode v7", "Режим Unleash v7", "Режим Unleash v7"); }
    public static String unleashDesc() { return t("Mở khóa CPU/GPU/DRAM/UFS & 144Hz tối đa. Tự tắt khi khởi động lại.", "Unlock peak CPU/GPU/DRAM/UFS & 144Hz. Auto-resets on reboot.", "Макс. CPU/GPU/DRAM/UFS и 144Hz. Сброс после перезагрузки.", "Макс. CPU/GPU/DRAM/UFS та 144Hz. Скидання після перезавантаження."); }
    public static String unleashWarnBanner() { return t("Chế độ cực đại gây nóng máy & hao pin nhanh. Nên dùng kèm quạt tản nhiệt.", "Extreme mode increases heat and power draw. Active cooling recommended.", "Сильный нагрев и расход. Рекомендуется кулер.", "Сильний нагрів і витрата. Рекомендується кулер."); }
    public static String unleashWarnTitle() { return t("Bật Unleash Mode v7?", "Enable Unleash Mode v7?", "Включить Unleash v7?", "Увімкнути Unleash v7?"); }
    public static String unleashWarnMsg() {
        return t(
            "Hệ thống sẽ tắt GPM3.0, nâng trần nhiệt TTJ (103/97/95°C), khóa DRAM 8528 MHz, UFS performance và màn hình 144Hz. Tắt công tắc hoặc khởi động lại sẽ trả về 100% stock.",
            "Disables GPM3.0, raises TTJ thermal targets (103/97/95°C), locks DRAM 8528 MHz, UFS performance and 144Hz display. Turning off or rebooting restores stock settings.",
            "Отключает GPM3.0, повышает TTJ (103/97/95°C), фиксирует DRAM 8528 МГц, UFS performance и 144 Гц. Отключение вернет сток.",
            "Вимикає GPM3.0, підвищує TTJ (103/97/95°C), фіксує DRAM 8528 МГц, UFS performance і 144 Гц. Вимкнення поверне сток."
        );
    }
    public static String profileTitle() { return t("Hồ sơ hiệu năng", "Performance Profiles", "Профили производительности", "Профілі продуктивності"); }
    public static String addProfile() { return t("+ Thêm mới", "+ New", "+ Новый", "+ Новий"); }
    public static String editProfile() { return t("Sửa", "Edit", "Изм.", "Змін."); }
    public static String deleteProfile() { return t("Xóa", "Delete", "Удал.", "Вид."); }
    public static String effCap(int c0, int c4, int c7) {
        return t("Trần thực tế: " + c0 + " / " + c4 + " / " + c7 + " MHz",
            "Effective cap: " + c0 + " / " + c4 + " / " + c7 + " MHz",
            "Лимит: " + c0 + " / " + c4 + " / " + c7 + " МГц",
            "Ліміт: " + c0 + " / " + c4 + " / " + c7 + " МГц");
    }
    public static String profNameHint() { return t("Tên hồ sơ", "Profile name", "Название профиля", "Назва профілю"); }
    public static String cpuUnlock() { return t("Mở khóa xung CPU", "Unlock CPU Clocks", "Разблок. частот CPU", "Розблок. частот CPU"); }
    public static String thermalLimit() { return t("Giới hạn nhiệt", "Thermal Limit", "Термолимит", "Термоліміт"); }
    public static String uclampBoost() { return "Uclamp Min Boost"; }
    public static String gpuBoost() { return "GPU Boost Level"; }

    // Games Page
    public static String autoProfileLabel() { return t("Tự chuyển hồ sơ khi chơi game", "Auto Switch Profile", "Автосмена профиля", "Автозміна профілю"); }
    public static String profileNone() { return t("Không dùng", "Disabled", "Отключено", "Вимкнено"); }
    public static String graceLabel() { return t("Thời gian chờ thoát game", "Exit Grace Window", "Задержка выхода", "Затримка виходу"); }
    public static String gameListTitle() { return t("Danh sách ứng dụng / game", "Apps & Games List", "Приложения и игры", "Додатки та ігри"); }
    public static String searchHint() { return t("Tìm theo tên hoặc package...", "Search name or package...", "Поиск по имени или пакету...", "Пошук за назвою або пакетом..."); }
    public static String filterPrefix() { return t("Lọc: ", "Filter: ", "Фильтр: ", "Фільтр: "); }
    public static String rescan() { return t("Quét lại", "Scan", "Сканир.", "Сканув."); }
    public static String filterAll() { return t("Tất cả", "All", "Все", "Усі"); }
    public static String filterSelected() { return t("Đã chọn", "Selected", "Выбранные", "Обрані"); }
    public static String filterGames() { return t("Game", "Games", "Игры", "Ігри"); }
    public static String notifStopAction() { return t("Ngừng", "Stop", "Стоп", "Стоп"); }
    public static String notifBypassOn() { return t("BẬT", "ON", "ВКЛ", "УВІМК"); }
    public static String notifBypassOff() { return t("TẮT", "OFF", "ВЫКЛ", "ВИМК"); }
    public static String notifSuppressed() { return t("Đã ngừng áp dụng cho phiên game này", "Paused for this game session", "Приостановлено для этой игры", "Призупинено для цієї гри"); }
    public static String badgeGame() { return "Game"; }
    public static String badgeAfterGame() { return t("Sau game", "After game", "После игры", "Після гри"); }
    public static String loadingApps() { return t("Đang tải danh sách ứng dụng...", "Loading installed apps...", "Загрузка приложений...", "Завантаження додатків..."); }
    public static String gameTag() { return "GAME"; }

    // Settings Page
    public static String setAppearance() { return t("Giao diện", "Appearance", "Внешний вид", "Зовнішній вигляд"); }
    public static String setTheme() { return t("Chế độ màu", "Theme Mode", "Тема", "Тема"); }
    public static String themeSystem() { return t("Hệ thống", "System", "Система", "Система"); }
    public static String themeDark() { return t("Tối", "Dark", "Тёмная", "Темна"); }
    public static String themeLight() { return t("Sáng", "Light", "Светлая", "Світла"); }
    public static String setAccent() { return t("Màu nhấn", "Accent Color", "Акцентный цвет", "Акцентний колір"); }
    public static String accentAuto() { return t("Tự động", "Auto", "Авто", "Авто"); }
    public static String accentGold() { return "Gold"; }
    public static String accentPrism() { return "Prism"; }
    public static String accentAurora() { return "Aurora"; }
    public static String changeLanguage() { return t("Đổi ngôn ngữ", "Change Language", "Сменить язык", "Змінити мову"); }
    public static String languagePageTitle() { return t("Ngôn ngữ", "Language", "Язык", "Мова"); }
    public static String langAuto() { return t("Tự động (Hệ thống)", "Auto (System)", "Авто (Система)", "Авто (Система)"); }
    public static String setPollRate() { return t("Tần số cập nhật Dashboard", "Dashboard Poll Rate", "Частота обновления", "Частота оновлення"); }
    public static String setHaptics() { return t("Phản hồi rung", "Haptic Feedback", "Виброотклик", "Віброідгук"); }
    public static String setTools() { return t("Công cụ & Dữ liệu", "Tools & Data", "Инструменты", "Інструменти"); }
    public static String exportDiag() { return t("Xuất chẩn đoán", "Export Diagnostics", "Диагностика", "Діагностика"); }
    public static String resetDefaults() { return t("Đặt lại mặc định", "Reset Defaults", "Сброс настроек", "Скинути налаштування"); }
    public static String resetConfirmMsg() { return t("Khôi phục toàn bộ cấu hình KlimtX về mặc định?", "Restore all KlimtX settings to defaults?", "Сбросить все настройки KlimtX?", "Скинути всі налаштування KlimtX?"); }
    public static String aboutTitle() { return t("Giới thiệu KlimtX", "About KlimtX", "О KlimtX", "Про KlimtX"); }
    public static String sourceLabel() { return t("Mã nguồn (GitHub)", "Source (GitHub)", "Исходный код (GitHub)", "Вихідний код (GitHub)"); }
    public static String aboutDesc() {
        return t(
            "Trung tâm điều khiển phần cứng & hệ thống dành cho Xiaomi 15T Pro và các ROM tùy biến. Giao diện tự động thích ứng theo quyền Root, LSPosed và Kernel.",
            "Hardware & system control suite for Xiaomi 15T Pro and custom ROMs. UI dynamically adapts to Root, LSPosed, and Kernel support.",
            "Центр управления железом и системой для Xiaomi 15T Pro и кастомных прошивок.",
            "Центр керування залізом і системою для Xiaomi 15T Pro та кастомних прошивок."
        );
    }
    public static String scopeDetailsTitle() { return t("Trạng thái quyền & LSPosed", "Permission & LSPosed Status", "Права и LSPosed", "Права та LSPosed"); }

    // Grip-Aware Interaction
    public static String featGripTitle() { return t("Grip-Aware", "Grip-Aware", "Grip-Aware", "Grip-Aware"); }
    public static String featGripDesc() { return t("Nhận diện tay cầm & nút nghe/ngắt cạnh màn hình kiểu Honor", "Detect held hand & show edge call pill (Honor-style)", "Определение руки и кнопка вызова сбоку", "Визначення руки та кнопка виклику збоку"); }
    public static String featCameraTitle() { return t("Camera", "Camera", "Камера", "Камера"); }
    public static String featCameraDesc() { return t("Horizon Lock & các mod camera cho MiuiCamera", "Horizon Lock & camera mods for MiuiCamera", "Horizon Lock и моды для MiuiCamera", "Horizon Lock та моди для MiuiCamera"); }
    public static String gripEnableTitle() { return t("Bật Grip-Aware Interaction", "Enable Grip-Aware Interaction", "Включить Grip-Aware", "Увімкнути Grip-Aware"); }
    public static String gripEnableDesc() { return t("Hiển thị hộp nghe/từ chối bên cạnh tay đang cầm khi có cuộc gọi đến", "Show answer/decline pill on held screen edge during calls", "Показывать кнопки вызова на стороне руки", "Показувати кнопки виклику на стороні руки"); }
    public static String gripPhaseNote() { return t("Giai đoạn test: công tắc lưu sẵn cấu hình cho hook InCallUI sau này. Mở UI test để hiệu chuẩn cảm biến & xuất log CSV.", "Test phase: toggle saves config for the future InCallUI hook. Open Test UI to calibrate sensors & export CSV logs.", "Тест: переключатель сохраняет настройки для будущего хука InCallUI.", "Тест: перемикач зберігає налаштування для майбутнього хука InCallUI."); }
    public static String gripOpenTest() { return t("Mở UI kiểm thử cuộc gọi", "Open Call Test UI", "Открыть тест вызова", "Відкрити тест виклику"); }
    public static String gripSensorsTitle() { return t("Cảm biến hỗ trợ", "Available Sensors", "Доступные датчики", "Доступні датчики"); }
    public static String gripPosTitle() { return t("Vị trí & độ trễ đã lưu", "Saved Position & Hold", "Позиция и задержка", "Позиція та затримка"); }
    public static String gripAxisInverted() { return t("Đảo trục", "Inverted", "Инверсия", "Інверсія"); }
    public static String gripAxisNormal() { return t("Trục chuẩn", "Normal", "Норма", "Норма"); }
    public static String gripResetPos() { return t("Đặt lại", "Reset", "Сброс", "Скинути"); }
    public static String gripPosResetDone() { return t("Đã đặt lại vị trí & tham số mặc định", "Reset position & defaults", "Сброшено", "Скинуто"); }
    public static String gripAnswer() { return t("Nghe máy", "Answer", "Ответить", "Відповісти"); }
    public static String gripDecline() { return t("Từ chối", "Decline", "Отклонить", "Відхилити"); }
    public static String gripAnsweredToast() { return t("Đã nhận cuộc gọi (mô phỏng)", "Call answered (simulated)", "Вызов принят (тест)", "Виклик прийнято (тест)"); }
    public static String gripDeclinedToast() { return t("Đã từ chối cuộc gọi (mô phỏng)", "Call declined (simulated)", "Вызов отклонён (тест)", "Виклик відхилено (тест)"); }
    public static String gripCallRinging() { return t("Cuộc gọi đến · Di động", "Incoming call · Mobile", "Входящий вызов", "Вхідний виклик"); }
    public static String gripCallAnswered() { return t("Đang nghe · 00:01 (mô phỏng)", "Connected · 00:01 (sim)", "На связи · 00:01", "На зв'язку · 00:01"); }
    public static String gripCallDeclined() { return t("Đã từ chối cuộc gọi", "Call declined", "Вызов отклонён", "Виклик відхилено"); }
    public static String gripSideUnknown() { return t("CHỜ", "WAIT", "ЖДЁМ", "ОЧІК."); }
    public static String gripSideLeft() { return t("TRÁI", "LEFT", "ЛЕВАЯ", "ЛІВА"); }
    public static String gripSideRight() { return t("PHẢI", "RIGHT", "ПРАВАЯ", "ПРАВА"); }
    public static String gripLeft() { return t("Trái", "Left", "Левая", "Ліва"); }
    public static String gripRight() { return t("Phải", "Right", "Правая", "Права"); }
    public static String gripModeLabel() { return t("Mode", "Mode", "Реж.", "Реж."); }
    public static String gripInvertShort() { return t("Đảo", "Inv", "Инв", "Інв"); }
    public static String gripRecall() { return t("Gọi lại", "Recall", "Ещё", "Ще"); }
    public static String gripSensorHudTitle() { return t("Cảm biến & Log (GripAware)", "Sensors & Log (GripAware)", "Датчики и лог", "Датчики і лог"); }
    public static String gripHide() { return t("Ẩn", "Hide", "Скрыть", "Схов."); }
    public static String gripShow() { return t("Hiện", "Show", "Показ.", "Показ."); }
    public static String gripExportCsv() { return t("Xuất CSV", "Export CSV", "Экспорт CSV", "Експорт CSV"); }
    public static String gripExportFail() { return t("Xuất CSV thất bại", "CSV export failed", "Ошибка экспорта CSV", "Помилка експорту CSV"); }
    public static String gripClearLog() { return t("Xóa log", "Clear", "Очист.", "Очист."); }
    public static String gripTrainShort() { return t("Train", "Train", "Обуч.", "Навч."); }
    public static String gripTrainTitle() { return t("Huấn luyện tư thế cầm", "Train Grip Poses", "Обучение хвату", "Навчання хвату"); }
    public static String gripTrainOpenBtn() { return t("Huấn luyện tư thế (Train)", "Train Poses", "Обучить позы", "Навчити пози"); }
    public static String gripTrainResetBtn() { return t("Xóa dữ liệu học", "Reset Model", "Сбросить", "Скинути"); }
    public static String gripTrainResetDone() { return t("Đã xóa dữ liệu học", "Model reset", "Модель сброшена", "Модель скинуто"); }
    public static String gripTrainCardTitle() { return t("Hồ sơ học người dùng", "Learned User Profile", "Профиль пользователя", "Профіль користувача"); }
    public static String gripTrainCardDesc(int poses, int samples) {
        return t("Đã học " + poses + "/5 tư thế · " + samples + " mẫu (tự cập nhật khi gọi)",
            "Trained " + poses + "/5 poses · " + samples + " samples (auto-learns on calls)",
            "Обучено " + poses + "/5 поз · " + samples + " сэмплов",
            "Навчено " + poses + "/5 поз · " + samples + " зразків");
    }
    public static String gripPoseLeft() { return t("Cầm tay trái", "Left Hand", "Левая рука", "Ліва рука"); }
    public static String gripPoseRight() { return t("Cầm tay phải", "Right Hand", "Правая рука", "Права рука"); }
    public static String gripPoseFlat() { return t("Đặt phẳng trên bàn", "Flat on Desk", "На столе", "На столі"); }
    public static String gripPoseUpright() { return t("Dựng đứng", "Upright / Stand", "Вертикально", "Вертикально"); }
    public static String gripPoseLandscape() { return t("Nằm ngang", "Landscape", "Горизонтально", "Горизонтально"); }
    public static String gripTrainInstrLeft() { return t("Cầm điện thoại tự nhiên bằng tay trái, nhấn Ghi mẫu rồi giữ yên ~2.5 giây.", "Hold naturally in your left hand, tap Start, and keep steady for ~2.5s.", "Держите в левой руке ~2.5с.", "Тримайте у лівій руці ~2.5с."); }
    public static String gripTrainInstrRight() { return t("Chuyển sang cầm tự nhiên bằng tay phải, nhấn Ghi mẫu rồi giữ yên ~2.5 giây.", "Hold naturally in your right hand, tap Start, and keep steady for ~2.5s.", "Держите в правой руке ~2.5с.", "Тримайте у правій руці ~2.5с."); }
    public static String gripTrainInstrFlat() { return t("Đặt ngửa điện thoại nằm phẳng trên mặt bàn, giữ yên ~2.5 giây.", "Lay phone flat face-up on a desk and keep steady for ~2.5s.", "Положите экран вверх на стол ~2.5с.", "Покладіть екраном вгору на стіл ~2.5с."); }
    public static String gripTrainInstrUpright() { return t("Dựng đứng điện thoại (ngang tầm mắt hoặc trên giá đỡ), giữ yên ~2.5 giây.", "Hold or prop the phone upright and keep steady for ~2.5s.", "Держите вертикально ~2.5с.", "Тримайте вертикально ~2.5с."); }
    public static String gripTrainInstrLandscape() { return t("Xoay điện thoại nằm ngang như khi xem video, giữ yên ~2.5 giây.", "Hold phone sideways in landscape and keep steady for ~2.5s.", "Держите горизонтально ~2.5с.", "Тримайте горизонтально ~2.5с."); }
    public static String gripTrainStart() { return t("Ghi mẫu", "Record", "Запись", "Запис"); }
    public static String gripTrainSkip() { return t("Bỏ qua", "Skip", "Пропустить", "Пропустити"); }
    public static String gripTrainReady() { return t("Sẵn sàng ghi mẫu", "Ready to record", "Готово к записи", "Готово до запису"); }
    public static String gripTrainReadyExisting(int n) { return t("Đã có " + n + " mẫu (ghi lại để cập nhật)", n + " saved (re-record to replace)", "Есть " + n + " сэмплов", "Є " + n + " зразків"); }
    public static String gripTrainCapturing(int cur, int total) { return t("Đang học… " + cur + "/" + total, "Learning… " + cur + "/" + total, "Запись… " + cur + "/" + total, "Запис… " + cur + "/" + total); }
    public static String gripTrainHoldSteady() { return t("Đang rung — vui lòng giữ yên máy", "Moving — hold steady", "Держите неподвижно", "Тримайте нерухомо"); }
    public static String gripTrainDoneTag() { return t("HOÀN TẤT", "DONE", "ГОТОВО", "ГОТОВО"); }
    public static String gripTrainSummaryTitle() { return t("Kết quả huấn luyện", "Training Summary", "Итог обучения", "Підсумок навчання"); }
    public static String gripTrainSummaryDesc(int poses, int samples) { return t("Đã có " + poses + "/5 tư thế (" + samples + " mẫu) trong mô hình.", poses + "/5 poses (" + samples + " samples) ready.", poses + "/5 поз (" + samples + " сэмплов).", poses + "/5 поз (" + samples + " зразків)."); }
    public static String gripTrainKept(int n) { return t("Giữ cũ (" + n + ")", "Kept (" + n + ")", "Оставлено (" + n + ")", "Залишено (" + n + ")"); }
    public static String gripTrainSkipped() { return t("Đã bỏ qua", "Skipped", "Пропущено", "Пропущено"); }
    public static String gripTrainRedo() { return t("Train lại", "Redo", "Повторить", "Повторити"); }
    public static String gripTrainSavedToast() { return t("Đã lưu mô hình người dùng", "User grip model saved", "Модель сохранена", "Модель збережено"); }
    public static String gripConfirmYes() { return t("Đúng (+mẫu)", "Correct (+1)", "Верно (+1)", "Вірно (+1)"); }
    public static String gripConfirmWrong() { return t("Sai…", "Wrong…", "Неверно…", "Невірно…"); }
    public static String gripConfirmSaved(String label) { return t("Đã lưu xác nhận: " + label, "Confirmed: " + label, "Подтверждено: " + label, "Підтверджено: " + label); }
    public static String gripExportJson() { return t("Xuất JSON", "Export JSON", "Экспорт JSON", "Експорт JSON"); }
    public static String gripImportJson() { return t("Nhập JSON", "Import JSON", "Импорт JSON", "Імпорт JSON"); }
    public static String gripClearOneHand() { return t("Xóa mẫu 1 tay", "Clear 1-Hand", "Очист. 1-руки", "Очист. 1-руки"); }
    public static String gripResetConfirmTitle() { return t("Xóa toàn bộ dữ liệu train?", "Reset all training data?", "Сбросить все данные?", "Скинути всі дані?"); }
    public static String gripResetConfirmMsg() { return t("Toàn bộ mẫu và trọng số TinyML sẽ bị xóa vĩnh viễn. Tiếp tục?", "All raw samples and TinyML weights will be permanently deleted.", "Все сэмплы и веса будут удалены.", "Усі зразки та ваги будуть видалені."); }
    public static String gripTrainFresh() { return t("Train mới", "Fresh Train", "С нуля", "З нуля"); }
    public static String gripCountdown(int sec) { return t("Giữ tư thế… bắt đầu sau " + sec + "s", "Hold pose… starting in " + sec + "s", "Старт через " + sec + "с", "Старт через " + sec + "с"); }
    public static String gripSelfTestTitle() { return t("Tự kiểm tra trực tiếp", "Live Self-Test", "Самопроверка", "Самоперевірка"); }
    public static String gripSelfTestPrompt(String pose, int pct) { return t("Máy đoán: " + pose + " (" + pct + "%) — Đúng chưa?", "Guess: " + pose + " (" + pct + "%) — Correct?", "Догадка: " + pose + " (" + pct + "%)?", "Здогадка: " + pose + " (" + pct + "%)?"); }
    public static String gripImportModeTitle() { return t("Cách nhập dữ liệu JSON", "Import JSON Mode", "Режим импорта", "Режим імпорту"); }
    public static String gripImportMerge() { return t("Nối tiếp (giữ cũ)", "Merge (keep existing)", "Объединить", "Об'єднати"); }
    public static String gripImportReplace() { return t("Ghi đè toàn bộ", "Replace all", "Заменить всё", "Замінити все"); }
    public static String gripDone() { return t("Xong", "Done", "Готово", "Готово"); }
    public static String gripSwipeHint() { return t("Vuốt cong lên hoặc ngang trên màn hình", "Swipe naturally up or sideways here", "Свайпните дугой вверх или вбок", "Свайпніть дугою вгору або вбік"); }
}
