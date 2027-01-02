package com.airtv.launcher;

import android.content.Context;
import android.content.Intent;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Unified obsidian slide-over Settings sheet with real hardware-style mini switches,
 * remote button remapper, JSON backup/restore, RU/EN switcher, and 1-click safe rollback.
 */
public final class SettingsOverlay {

    private static final int[] IDLE_OPTIONS = {0, 3, 5, 10};

    private SettingsOverlay() {}

    public static View build(Context ctx, MainActivity host) {
        return build(ctx, host, -1, 0);
    }

    private static View build(Context ctx, MainActivity host, int restoreFocusIdx, int restoreScrollY) {
        Prefs prefs = host.getPrefs();

        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xBB000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        if (restoreFocusIdx < 0) panel.setTag("slide_right");
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 20));
        panel.setPadding(Ui.dp(ctx, 18), Ui.dp(ctx, 20), Ui.dp(ctx, 18), Ui.dp(ctx, 18));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 450), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                panelW, FrameLayout.LayoutParams.MATCH_PARENT);
        lp.gravity = Gravity.END;
        lp.setMargins(0, Ui.dp(ctx, 18), Ui.dp(ctx, 18), Ui.dp(ctx, 18));
        backdrop.addView(panel, lp);

        TextView header = new TextView(ctx);
        header.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(header, 20f);
        header.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        header.setPadding(Ui.dp(ctx, 12), 0, Ui.dp(ctx, 12), 0);
        header.setText(I18n.t("Настройки", "Settings"));
        panel.addView(header);

        TextView version = new TextView(ctx);
        version.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(version, 12f);
        version.setTextColor(Ui.COLOR_TEXT_MUTED);
        version.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 2), Ui.dp(ctx, 12), Ui.dp(ctx, 12));
        version.setText("AirTV " + SettingsBackup.CURRENT_VERSION + "  ·  Android TV 8.0+");
        panel.addView(version);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        List<View> focusRows = new ArrayList<>();

        focusRows.add(addValueRow(ctx, list, false,
                I18n.t("Телефон: APK, Музыка, обои (QR)", "Phone: APK, Music, setup (QR)"),
                "Wi-Fi ›", () -> host.showOverlay(WebConfigOverlay.build(ctx, host), null)));

        addSectionTitle(ctx, list, I18n.t("Экран и фон", "Display & backdrop"));

        focusRows.add(addValueRow(ctx, list, false,
                I18n.t("Темы оформления", "Themes & atmosphere"),
                Prefs.themeName(prefs.getThemeId()) + " ›", () ->
                        host.showOverlay(ThemeOverlay.build(ctx, host), null)));

        boolean hasWall = !prefs.getWallpaperPath().isEmpty();
        final int wallIdx = focusRows.size();
        focusRows.add(addValueRow(ctx, list, true,
                I18n.t("Свои обои", "Custom wallpaper"),
                (hasWall ? I18n.t("Установлены", "Active") : I18n.t("Нет", "None")) + " ›", () ->
                        host.showOverlay(buildWallpaperOverlay(ctx, host, wallIdx, scroll.getScrollY()), null)));

        final int catIdx = focusRows.size();
        List<Prefs.CategoryRow> cats = prefs.getCategories();
        focusRows.add(addValueRow(ctx, list, true,
                I18n.t("Строки-категории (Кино / ТВ / Игры)", "Category shelves (Cinema / TV / Games)"),
                (cats.isEmpty() ? I18n.t("Нет", "None") : String.valueOf(cats.size())) + " ›", () ->
                        host.showOverlay(buildCategoriesOverlay(ctx, host, catIdx, scroll.getScrollY()), null)));

        final int accentIdx = focusRows.size();
        focusRows.add(addValueRow(ctx, list, true,
                I18n.t("Акцентный цвет", "Accent color"),
                Prefs.accentName(prefs.getAccentId()), () -> {
                    prefs.setAccentId((prefs.getAccentId() + 1) % Prefs.ACCENT_COUNT);
                    Ui.applyAccent(prefs);
                    Ui.playConfirm(panel, prefs);
                    host.rebuildTopModules();
                    host.rebuildAppSections(null);
                    host.showOverlay(build(ctx, host, accentIdx, scroll.getScrollY()), null);
                }));

        focusRows.add(addLiveToggleRow(ctx, list, true,
                I18n.t("Подсветка в цвет карточки", "Reactive focus aura"),
                prefs.isReactiveGlow(), next -> {
                    prefs.setReactiveGlow(next);
                    Ui.playToggle(panel, prefs, next);
                    host.applyThemeBackground();
                }));

        focusRows.add(addLiveToggleRow(ctx, list, true,
                I18n.t("Блик и ореол карточек (Apple TV)", "Card glass sheen & aura"),
                prefs.isCardSheen(), next -> {
                    prefs.setCardSheen(next);
                    Ui.playToggle(panel, prefs, next);
                    host.rebuildAppSections(null);
                }));

        focusRows.add(addLiveToggleRow(ctx, list, true,
                I18n.t("Единый тёмный стиль карточек", "Unified dark studio cards"),
                prefs.isDarkCards(), next -> {
                    prefs.setDarkCards(next);
                    Ui.playToggle(panel, prefs, next);
                    host.getAppRepository().trimMemory();
                    host.rebuildAppSections(null);
                }));

        focusRows.add(addLiveToggleRow(ctx, list, true,
                I18n.t("Не дублировать избранное", "Hide pinned in other apps"),
                prefs.isHidePinnedFromAll(), next -> {
                    prefs.setHidePinnedFromAll(next);
                    Ui.playToggle(panel, prefs, next);
                    host.rebuildAppSections(null);
                }));

        focusRows.add(addLiveToggleRow(ctx, list, true,
                I18n.t("Скрыть подписи карточек", "Hide card labels (posters)"),
                prefs.isHideCardLabels(), next -> {
                    prefs.setHideCardLabels(next);
                    Ui.playToggle(panel, prefs, next);
                    host.rebuildAppSections(null);
                }));

        focusRows.add(addLiveValueRow(ctx, list, true,
                I18n.t("Колонок в сетке", "Grid columns"),
                () -> {
                    int c = prefs.getColumns();
                    return c == 3 ? I18n.t("3 (Крупный)", "3 (Large)") : String.valueOf(c);
                }, () -> {
                    int c = prefs.getColumns();
                    prefs.setColumns(c >= 6 ? 3 : c + 1);
                    Ui.playClick(panel, prefs);
                    host.rebuildAppSections(null);
                }));

        focusRows.add(addLiveToggleRow(ctx, list, true,
                I18n.t("Минималистичный режим", "Minimal mode"),
                prefs.isMinimalMode(), next -> {
                    prefs.setMinimalMode(next);
                    Ui.playToggle(panel, prefs, next);
                    host.rebuildAppSections(null);
                }));

        focusRows.add(addLiveToggleRow(ctx, list, true,
                I18n.t("Крупный режим (32\" / для родителей)", "Large UI mode (32\" / Seniors)"),
                prefs.isSeniorLargeUi(), next -> {
                    prefs.setSeniorLargeUi(next);
                    Ui.playToggle(panel, prefs, next);
                    host.applySeniorUiSizing();
                    host.rebuildAppSections(null);
                }));

        focusRows.add(addLiveToggleRow(ctx, list, true,
                I18n.t("Цифры 1–9 на карточках избранного", "Show 1–9 badges on Favorites"),
                prefs.isShowDigitBadges(), next -> {
                    prefs.setShowDigitBadges(next);
                    Ui.playToggle(panel, prefs, next);
                    host.rebuildAppSections(null);
                }));

        focusRows.add(addLiveValueRow(ctx, list, true,
                I18n.t("Отступы краёв (Overscan)", "Overscan margins"),
                () -> prefs.isOverscanSafe() ? I18n.t("Увеличенные", "Large") : I18n.t("Стандарт", "Standard"), () -> {
                    boolean next = !prefs.isOverscanSafe();
                    prefs.setOverscanSafe(next);
                    Ui.playToggle(panel, prefs, next);
                    host.applyShellPadding();
                    host.rebuildAppSections(null);
                }));

        focusRows.add(addLiveValueRow(ctx, list, true,
                I18n.t("Ночные часы (OLED)", "OLED night clock"),
                () -> {
                    int m = prefs.getIdleMinutes();
                    return m == 0 ? I18n.t("Выкл", "Off") : m + I18n.t(" мин", " min");
                }, () -> {
                    int cur = prefs.getIdleMinutes();
                    int idx = 0;
                    for (int i = 0; i < IDLE_OPTIONS.length; i++) {
                        if (IDLE_OPTIONS[i] == cur) { idx = i; break; }
                    }
                    int next = IDLE_OPTIONS[(idx + 1) % IDLE_OPTIONS.length];
                    prefs.setIdleMinutes(next);
                    Ui.playToggle(panel, prefs, next > 0);
                    host.resetIdleTimer();
                }));

        focusRows.add(addLiveValueRow(ctx, list, true,
                I18n.t("Звуки интерфейса (SFX)", "Interface sounds (SFX)"),
                () -> SoundEngine.profileName(prefs.getSfxProfile()), () -> {
                    int next = (prefs.getSfxProfile() + 1) % SoundEngine.PROFILE_COUNT;
                    prefs.setSfxProfile(next);
                    SoundEngine.get().ensureLoaded(ctx, next);
                    Ui.playConfirm(panel, prefs);
                }));

        focusRows.add(addLiveValueRow(ctx, list, true,
                I18n.t("Формат часов", "Clock format"),
                () -> prefs.isClock24h() ? "24h" : "12h", () -> {
                    prefs.setClock24h(!prefs.isClock24h());
                    Ui.playClick(panel, prefs);
                    host.updateClock();
                }));

        addSectionTitle(ctx, list, I18n.t("Верхняя панель", "Top utility rail"));

        focusRows.add(addLiveToggleRow(ctx, list, false, I18n.t("Поиск (голос и приложения)", "Search (voice & apps)"),
                prefs.isShowSearch(), next -> {
                    prefs.setShowSearch(next);
                    Ui.playToggle(panel, prefs, next);
                    host.rebuildTopModules();
                }));

        focusRows.add(addLiveToggleRow(ctx, list, true, "Happ / VPN", prefs.isShowVpn(), next -> {
            prefs.setShowVpn(next);
            Ui.playToggle(panel, prefs, next);
            host.rebuildTopModules();
        }));

        focusRows.add(addLiveToggleRow(ctx, list, true, I18n.t("Музыка (Яндекс Музыка и Радио)", "Music (Yandex Music & Radio)"),
                prefs.isShowMusic(), next -> {
                    prefs.setShowMusic(next);
                    Ui.playToggle(panel, prefs, next);
                    host.rebuildTopModules();
                }));

        focusRows.add(addLiveToggleRow(ctx, list, true, I18n.t("Погода", "Weather"), prefs.isShowWeather(), next -> {
            prefs.setShowWeather(next);
            Ui.playToggle(panel, prefs, next);
            host.rebuildTopModules();
        }));

        focusRows.add(addLiveToggleRow(ctx, list, true, I18n.t("Входы HDMI", "HDMI inputs"), prefs.isShowInputs(), next -> {
            prefs.setShowInputs(next);
            Ui.playToggle(panel, prefs, next);
            host.rebuildTopModules();
        }));

        focusRows.add(addLiveToggleRow(ctx, list, true, I18n.t("Память ОЗУ", "RAM monitor"), prefs.isShowRam(), next -> {
            prefs.setShowRam(next);
            Ui.playToggle(panel, prefs, next);
            host.rebuildTopModules();
        }));

        focusRows.add(addLiveToggleRow(ctx, list, true, I18n.t("Подсказки пульта", "Remote hints"), prefs.isShowHints(), next -> {
            prefs.setShowHints(next);
            Ui.playToggle(panel, prefs, next);
            host.updateHintsVisibility();
        }));

        addSectionTitle(ctx, list, I18n.t("Пульт, язык и система", "Remote, language & system"));

        List<Prefs.KeyBinding> keyBindings = prefs.getKeyBindings();
        String mappedBadge;
        if (keyBindings.size() == 1) {
            mappedBadge = keyBindings.get(0).displayLabel();
        } else if (keyBindings.size() > 1) {
            int n = keyBindings.size();
            mappedBadge = I18n.isRu()
                    ? n + ((n >= 2 && n <= 4) ? " кнопки" : " кнопок")
                    : n + " keys";
        } else if (prefs.isHoldBackVpn()) {
            mappedBadge = I18n.t("Назад (удерж.)", "Hold Back");
        } else {
            mappedBadge = I18n.t("Не заданы", "None");
        }
        boolean keySvcWarn = !keyBindings.isEmpty() && !HappToggleService.isServiceEnabled(ctx);
        final int keyMapIdx = focusRows.size();
        focusRows.add(addValueRow(ctx, list, false,
                I18n.t("Кнопки пульта", "Remote hotkeys"),
                (keySvcWarn ? "⚠ " : "") + mappedBadge + " ›",
                () -> host.showOverlay(buildKeyMapperOverlay(ctx, host, keyMapIdx, scroll.getScrollY()), null)));

        focusRows.add(addLiveToggleRow(ctx, list, true,
                I18n.t("Цифры 1–9 (Избранное) и 0 (VPN)", "Digits 1–9 (Favorites) & 0 (VPN)"),
                prefs.isDigitShortcuts(), next -> {
                    prefs.setDigitShortcuts(next);
                    Ui.playToggle(panel, prefs, next);
                    host.rebuildAppSections(null);
                }));

        final int autoIdx = focusRows.size();
        String autoPkg = prefs.getAutoLaunchPkg();
        String autoLabel = I18n.t("Выкл", "Off");
        if (!autoPkg.isEmpty()) {
            autoLabel = autoPkg;
            for (AppModel a : host.getAppRepository().getCachedApps()) {
                if (autoPkg.equals(a.packageName)) { autoLabel = a.label; break; }
            }
        }
        focusRows.add(addValueRow(ctx, list, true,
                I18n.t("Автозапуск при старте ТВ", "Auto-launch app on TV boot"),
                autoLabel + " ›",
                () -> host.showOverlay(buildAutoLaunchOverlay(ctx, host, autoIdx, scroll.getScrollY()), null)));

        final int pinIdx = focusRows.size();
        focusRows.add(addValueRow(ctx, list, true,
                I18n.t("Родительский замок (PIN)", "Parental PIN lock"),
                (prefs.hasParentalPin() ? I18n.t("Вкл (4 стрелки)", "On (4 arrows)") : I18n.t("Выкл", "Off")) + " ›",
                () -> host.showOverlay(PinLockOverlay.buildSetup(ctx, host,
                        () -> host.showOverlay(build(ctx, host, pinIdx, scroll.getScrollY()), null)), null)));

        focusRows.add(addLiveToggleRow(ctx, list, true,
                I18n.t("Защищать VPN PIN-кодом", "Require PIN for VPN"),
                prefs.isPinLockVpn(), next -> {
                    prefs.setPinLockVpn(next);
                    Ui.playToggle(panel, prefs, next);
                }));

        focusRows.add(addValueRow(ctx, list, true,
                I18n.t("Детский режим", "Kids Mode"),
                (prefs.isKidsMode() ? I18n.t("Вкл", "On") : I18n.t("Выкл", "Off")) + " ›", () -> {
                    boolean next = !prefs.isKidsMode();
                    if (next && !prefs.hasParentalPin()) {
                        Toast.makeText(ctx, I18n.t("Совет: задайте PIN-код для защиты выхода из Детского режима",
                                "Tip: set a Parental PIN to lock Kids Mode exit"), Toast.LENGTH_LONG).show();
                    }
                    prefs.setKidsMode(next);
                    Ui.playToggle(panel, prefs, next);
                    host.rebuildTopModules();
                    host.rebuildAppSections(null);
                    host.dismissOverlay();
                }));

        String[] langLabels = {I18n.t("Авто", "Auto"), "Русский", "English"};
        final int langIdx = focusRows.size();
        focusRows.add(addValueRow(ctx, list, true, I18n.t("Язык / Language", "Language / Язык"),
                langLabels[prefs.getLangMode()], () -> {
                    prefs.setLangMode((prefs.getLangMode() + 1) % 3);
                    I18n.apply(prefs);
                    Ui.playConfirm(panel, prefs);
                    host.rebuildTopModules();
                    host.updateClock();
                    host.rebuildAppSections(null);
                    host.showOverlay(build(ctx, host, langIdx, scroll.getScrollY()), null);
                }));

        focusRows.add(addValueRow(ctx, list, true, I18n.t("Настройка Happ / VPN", "Happ / VPN settings"), "›", () ->
                host.getVpnModule().openVpnMenu(ctx, host, null)));

        focusRows.add(addValueRow(ctx, list, true, I18n.t("Город для погоды", "Weather city"), "›", () ->
                host.getWeatherModule().openOverlay(ctx, host, null)));

        Set<String> hidden = prefs.getHiddenPackages();
        final int hiddenIdx = focusRows.size();
        focusRows.add(addValueRow(ctx, list, true, I18n.t("Скрытые приложения", "Hidden apps"),
                String.valueOf(hidden.size()), () ->
                        host.showOverlay(buildHiddenAppsOverlay(ctx, host, hiddenIdx, scroll.getScrollY()), null)));

        focusRows.add(addValueRow(ctx, list, true, I18n.t("Полная резервная копия (1-в-1)", "Full 1-to-1 clone backup"), "JSON", () -> {
            String msg = SettingsBackup.exportSettings(ctx, prefs, true);
            Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show();
        }));

        focusRows.add(addValueRow(ctx, list, true, I18n.t("Восстановить из копии", "Import settings JSON"), "JSON", () -> {
            if (SettingsBackup.importSettings(ctx, prefs)) {
                I18n.apply(prefs);
                Ui.applyAccent(prefs);
                host.reloadKeyBindings();
                host.applyShellPadding();
                host.applyThemeBackground();
                host.rebuildTopModules();
                host.reloadApps(null);
                Toast.makeText(ctx, I18n.t("Настройки восстановлены", "Settings restored"), Toast.LENGTH_SHORT).show();
                host.dismissOverlay();
            } else {
                Toast.makeText(ctx, I18n.t("Файл airtv-backup.json не найден", "airtv-backup.json not found"),
                        Toast.LENGTH_SHORT).show();
            }
        }));

        String availTag = prefs.getAvailableUpdateTag();
        String otaBadge = (!availTag.isEmpty() && SettingsBackup.isNewerVersion(availTag, SettingsBackup.CURRENT_VERSION))
                ? ("● v" + availTag)
                : ("v" + SettingsBackup.CURRENT_VERSION);
        focusRows.add(addValueRow(ctx, list, true, I18n.t("Проверить обновления (OTA)", "Check for updates (OTA)"),
                otaBadge, () -> {
                    Toast.makeText(ctx, I18n.t("Проверяем GitHub Releases...", "Checking GitHub Releases..."),
                            Toast.LENGTH_SHORT).show();
                    SettingsBackup.checkUpdatesDetailedAsync(info -> {
                        if (info.ok) {
                            prefs.setAvailableUpdateTag(info.hasUpdate ? info.latestVersion : "");
                            host.refreshSettingsBadge();
                        }
                        if (info.ok && info.hasUpdate) {
                            host.showOverlay(buildUpdateOverlay(ctx, host, info), null);
                        } else {
                            Toast.makeText(ctx, info.message, Toast.LENGTH_LONG).show();
                        }
                    });
                }));

        focusRows.add(addValueRow(ctx, list, true, I18n.t("Мастер быстрой настройки", "Setup wizard"), "›", () ->
                host.showOverlay(SetupOverlay.buildWizard(ctx, host), null)));

        focusRows.add(addValueRow(ctx, list, true, I18n.t("Откат и удаление AirTV", "Rollback & uninstall AirTV"), "›", () ->
                host.showOverlay(SetupOverlay.buildRollbackOverlay(ctx, host), null)));

        final int idxToFocus = (restoreFocusIdx >= 0 && restoreFocusIdx < focusRows.size()) ? restoreFocusIdx : 0;
        final View targetFocus = focusRows.get(idxToFocus);
        scroll.post(() -> {
            if (restoreScrollY > 0) scroll.scrollTo(0, restoreScrollY);
            targetFocus.requestFocus();
        });
        return backdrop;
    }

    private static View buildWallpaperOverlay(Context ctx, MainActivity host, int retIdx, int retScroll) {
        Prefs prefs = host.getPrefs();
        boolean hasWall = !prefs.getWallpaperPath().isEmpty();

        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 20));
        panel.setPadding(Ui.dp(ctx, 22), Ui.dp(ctx, 20), Ui.dp(ctx, 22), Ui.dp(ctx, 18));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 500), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                panelW, FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(title, 18.5f);
        title.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        title.setPadding(Ui.dp(ctx, 12), 0, Ui.dp(ctx, 12), Ui.dp(ctx, 4));
        title.setText(I18n.t("Свои обои", "Custom wallpaper"));
        panel.addView(title);

        TextView sub = new TextView(ctx);
        sub.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(sub, 12.5f);
        sub.setTextColor(Ui.COLOR_TEXT_SECONDARY);
        sub.setPadding(Ui.dp(ctx, 12), 0, Ui.dp(ctx, 12), Ui.dp(ctx, 12));
        sub.setText(I18n.t("Автоматическая тёмная виньетка сохранит чёткость часов и карточек",
                "Automatic cinema vignette keeps clock and tiles crisp"));
        panel.addView(sub);

        View first = addValueRow(ctx, panel, false,
                I18n.t("Загрузить фото с телефона (QR)", "Upload photo from phone (QR)"),
                "Wi-Fi ›", () -> host.showOverlay(WebConfigOverlay.build(ctx, host), null));

        addValueRow(ctx, panel, true,
                I18n.t("Взять из Download/airtv-wallpaper.jpg", "Load Download/airtv-wallpaper.jpg"),
                "USB/Файлы", () -> {
                    File pub = ObsidianBackdropView.findPublicWallpaperFile();
                    if (pub != null) {
                        prefs.setWallpaperPath(pub.getAbsolutePath());
                        host.applyThemeBackground();
                        Toast.makeText(ctx, I18n.t("Обои применены", "Wallpaper applied"), Toast.LENGTH_SHORT).show();
                        host.showOverlay(build(ctx, host, retIdx, retScroll), null);
                    } else {
                        Toast.makeText(ctx, I18n.t("Положите файл airtv-wallpaper.jpg в папку Download",
                                "Place airtv-wallpaper.jpg in TV Downloads folder"), Toast.LENGTH_LONG).show();
                    }
                });

        if (hasWall) {
            addValueRow(ctx, panel, true,
                    I18n.t("Сбросить обои (вернуть тему)", "Clear wallpaper (restore theme)"),
                    "", () -> {
                        File f = new File(ctx.getFilesDir(), "custom_wallpaper.img");
                        if (f.exists()) f.delete();
                        prefs.setWallpaperPath("");
                        host.applyThemeBackground();
                        Toast.makeText(ctx, I18n.t("Обои сброшены", "Wallpaper cleared"), Toast.LENGTH_SHORT).show();
                        host.showOverlay(build(ctx, host, retIdx, retScroll), null);
                    });
        }

        addValueRow(ctx, panel, true, I18n.t("Назад", "Back"), "", () ->
                host.showOverlay(build(ctx, host, retIdx, retScroll), null));

        first.post(first::requestFocus);
        return backdrop;
    }

    private static View buildCategoriesOverlay(Context ctx, MainActivity host, int retIdx, int retScroll) {
        Prefs prefs = host.getPrefs();
        List<Prefs.CategoryRow> cats = prefs.getCategories();

        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 20));
        panel.setPadding(Ui.dp(ctx, 20), Ui.dp(ctx, 20), Ui.dp(ctx, 20), Ui.dp(ctx, 18));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 500), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                panelW, Math.min(Ui.dp(ctx, 430), Ui.screenHeightPx(ctx) - Ui.dp(ctx, 48)));
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(title, 18.5f);
        title.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        title.setPadding(Ui.dp(ctx, 12), 0, Ui.dp(ctx, 12), Ui.dp(ctx, 4));
        title.setText(I18n.t("Строки-категории", "Category shelves"));
        panel.addView(title);

        TextView sub = new TextView(ctx);
        sub.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(sub, 12f);
        sub.setTextColor(Ui.COLOR_TEXT_SECONDARY);
        sub.setPadding(Ui.dp(ctx, 12), 0, Ui.dp(ctx, 12), Ui.dp(ctx, 10));
        sub.setText(I18n.t("Назначайте приложения в категории долгим нажатием OK на любой карточке (или через QR с телефона)",
                "Assign apps via Hold OK on any tile (or via Phone QR Web UI)"));
        panel.addView(sub);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        View first = null;
        for (int i = 0; i < cats.size(); i++) {
            Prefs.CategoryRow c = cats.get(i);
            View r = addValueRow(ctx, list, i > 0, c.name + "  ·  " + c.packages.size(), I18n.t("Удалить", "Delete"), () -> {
                prefs.deleteCategory(c.id);
                host.rebuildAppSections(null);
                host.showOverlay(buildCategoriesOverlay(ctx, host, retIdx, retScroll), null);
            });
            if (first == null) first = r;
        }

        String[] presets = {
                I18n.t("Кино и сериалы", "Cinema & Series"),
                I18n.t("ТВ и Спорт", "Live TV & Sports"),
                I18n.t("Игры", "Games"),
                I18n.t("Детям", "Kids"),
                I18n.t("Утилиты", "Tools")
        };
        addSectionTitle(ctx, list, I18n.t("Добавить готовую категорию", "Quick-add category"));
        for (int i = 0; i < presets.length; i++) {
            final String pname = presets[i];
            View r = addValueRow(ctx, list, i > 0, "+ " + pname, "", () -> {
                prefs.addCategory(pname);
                host.rebuildAppSections(null);
                host.showOverlay(buildCategoriesOverlay(ctx, host, retIdx, retScroll), null);
            });
            if (first == null) first = r;
        }

        View backBtn = addValueRow(ctx, list, true, I18n.t("Назад", "Back"), "", () ->
                host.showOverlay(build(ctx, host, retIdx, retScroll), null));
        if (first == null) first = backBtn;
        first.post(first::requestFocus);
        return backdrop;
    }

    private static View buildAutoLaunchOverlay(Context ctx, MainActivity host, int retIdx, int retScroll) {
        Prefs prefs = host.getPrefs();
        String cur = prefs.getAutoLaunchPkg();

        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 20));
        panel.setPadding(Ui.dp(ctx, 20), Ui.dp(ctx, 20), Ui.dp(ctx, 20), Ui.dp(ctx, 18));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 480), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                panelW, Math.min(Ui.dp(ctx, 430), Ui.screenHeightPx(ctx) - Ui.dp(ctx, 48)));
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(title, 18.5f);
        title.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        title.setPadding(Ui.dp(ctx, 12), 0, Ui.dp(ctx, 12), Ui.dp(ctx, 4));
        title.setText(I18n.t("Автозапуск при старте ТВ", "Auto-launch app on TV boot"));
        panel.addView(title);

        TextView sub = new TextView(ctx);
        sub.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(sub, 12f);
        sub.setTextColor(Ui.COLOR_TEXT_SECONDARY);
        sub.setPadding(Ui.dp(ctx, 12), 0, Ui.dp(ctx, 12), Ui.dp(ctx, 10));
        sub.setText(I18n.t("Запускается через 3 секунды после включения ТВ (можно отменить любой кнопкой)",
                "Launches 3s after TV boots (press any remote key to cancel)"));
        panel.addView(sub);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        View first = addValueRow(ctx, list, false, I18n.t("Выкл (оставаться в лаунчере)", "Off (stay on Home screen)"),
                cur.isEmpty() ? "✓" : "", () -> {
                    prefs.setAutoLaunchPkg("");
                    host.showOverlay(build(ctx, host, retIdx, retScroll), null);
                });

        for (AppModel a : host.getAppRepository().getCachedApps()) {
            addValueRow(ctx, list, true, a.label, a.packageName.equals(cur) ? "✓" : "", () -> {
                prefs.setAutoLaunchPkg(a.packageName);
                Toast.makeText(ctx, I18n.t("Автозапуск: ", "Auto-launch: ") + a.label, Toast.LENGTH_SHORT).show();
                host.showOverlay(build(ctx, host, retIdx, retScroll), null);
            });
        }

        addValueRow(ctx, list, true, I18n.t("Назад", "Back"), "", () ->
                host.showOverlay(build(ctx, host, retIdx, retScroll), null));

        first.post(first::requestFocus);
        return backdrop;
    }

    private static View buildUpdateOverlay(Context ctx, MainActivity host, SettingsBackup.UpdateInfo info) {
        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 20));
        panel.setPadding(Ui.dp(ctx, 24), Ui.dp(ctx, 20), Ui.dp(ctx, 24), Ui.dp(ctx, 18));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 520), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                panelW, FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(title, 19f);
        title.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        title.setText(I18n.t("Доступно обновление AirTV v", "Update available: AirTV v") + info.latestVersion);
        panel.addView(title);

        String notes = info.releaseNotes;
        if (notes.length() > 320) notes = notes.substring(0, 320).trim() + "…";
        TextView sub = new TextView(ctx);
        sub.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(sub, 12.8f);
        sub.setTextColor(Ui.COLOR_TEXT_SECONDARY);
        sub.setLineSpacing(Ui.dpf(ctx, 3), 1f);
        sub.setText(notes.isEmpty()
                ? I18n.t("Нажмите кнопку ниже — APK скачается с GitHub и откроется системный установщик.",
                        "Press below to download the signed APK from GitHub and launch the installer.")
                : notes);
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = Ui.dp(ctx, 8);
        sLp.bottomMargin = Ui.dp(ctx, 16);
        panel.addView(sub, sLp);

        View first = addValueRow(ctx, panel, false,
                I18n.t("Скачать и установить v", "Download & install v") + info.latestVersion,
                "OTA ›", () -> {
                    Toast.makeText(ctx, I18n.t("Скачиваем обновление...", "Downloading update..."),
                            Toast.LENGTH_SHORT).show();
                    SettingsBackup.downloadAndInstallUpdateAsync(ctx, info.apkUrl, (ok, msg) -> {
                        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show();
                        if (ok) host.dismissOverlay();
                    });
                });

        addValueRow(ctx, panel, true, I18n.t("Позже", "Later"), "", () ->
                host.showOverlay(build(ctx, host), null));

        first.post(first::requestFocus);
        return backdrop;
    }

    private static View buildKeyMapperOverlay(Context ctx, MainActivity host) {
        return buildKeyMapperOverlay(ctx, host, -1, 0);
    }

    private static View buildKeyMapperOverlay(Context ctx, MainActivity host, int retIdx, int retScroll) {
        Prefs prefs = host.getPrefs();
        HappToggleService.setCaptureListener(null);
        host.setActivityKeyCapture(null);

        boolean svcOn = HappToggleService.isServiceEnabled(ctx);
        List<Prefs.KeyBinding> bindings = prefs.getKeyBindings();

        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 20));
        panel.setPadding(Ui.dp(ctx, 22), Ui.dp(ctx, 18), Ui.dp(ctx, 22), Ui.dp(ctx, 18));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 560), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        int maxPanelH = Math.min(Ui.dp(ctx, 456), Ui.screenHeightPx(ctx) - Ui.dp(ctx, 40));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                panelW, bindings.size() >= 3 ? maxPanelH : FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(title, 19f);
        title.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        title.setPadding(Ui.dp(ctx, 8), 0, Ui.dp(ctx, 8), 0);
        title.setText(I18n.t("Кнопки пульта", "Remote hotkeys"));
        panel.addView(title);

        // Live service status indicator
        LinearLayout statusRow = new LinearLayout(ctx);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        statusRow.setPadding(Ui.dp(ctx, 8), Ui.dp(ctx, 6), Ui.dp(ctx, 8), Ui.dp(ctx, 10));
        View dot = new View(ctx);
        dot.setBackground(Ui.createDotDrawable(svcOn ? Ui.COLOR_ACCENT_GREEN : Ui.COLOR_ACCENT_AMBER));
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 7), Ui.dp(ctx, 7));
        dLp.rightMargin = Ui.dp(ctx, 8);
        statusRow.addView(dot, dLp);

        TextView statusTv = new TextView(ctx);
        statusTv.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(statusTv, 12.2f);
        statusTv.setTextColor(svcOn ? Ui.COLOR_ACCENT_GREEN : Ui.COLOR_ACCENT_AMBER);
        statusTv.setText(svcOn
                ? I18n.t("Служба кнопок активна — можно назначить сколько угодно клавиш пульта",
                        "Key service active — map as many remote buttons as you want")
                : I18n.t("Служба кнопок выключена — для Netflix/Prime включите службу ниже",
                        "Key service off — enable below to capture Netflix/Prime & work globally"));
        statusRow.addView(statusTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        panel.addView(statusRow);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        panel.addView(scroll, bindings.size() >= 3
                ? new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
                : new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        View firstFocus = null;

        // 1. Enable key-intercept service in 1 click if disabled
        if (!svcOn) {
            firstFocus = addValueRow(ctx, list, false,
                    I18n.t("Включить службу кнопок (в 1 клик)", "Enable key service (1-click)"),
                    I18n.t("Через ТВ", "Local ADB"), () -> {
                        Toast.makeText(ctx, I18n.t("Включаем службу кнопок...", "Enabling key service..."),
                                Toast.LENGTH_SHORT).show();
                        LocalAdb.enableKeyServiceAsync(ctx, res -> {
                            Toast.makeText(ctx, res.message, Toast.LENGTH_LONG).show();
                            host.showOverlay(buildKeyMapperOverlay(ctx, host), null);
                        });
                    });

            addValueRow(ctx, list, true,
                    I18n.t("Открыть «Специальные возможности»", "Open Accessibility settings"),
                    I18n.t("Вручную ›", "Manual ›"), () -> {
                        try {
                            Intent i = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            ctx.startActivity(i);
                        } catch (Exception ignored) {}
                    });
        }

        // 2. "+ Add remote button" -> captures button then immediately opens Action Picker
        if (!svcOn) Ui.addHairlineDivider(ctx, list);
        LinearLayout addRow = new LinearLayout(ctx);
        addRow.setOrientation(LinearLayout.HORIZONTAL);
        addRow.setGravity(Gravity.CENTER_VERTICAL);
        addRow.setFocusable(true);
        addRow.setFocusableInTouchMode(true);
        addRow.setClickable(true);
        addRow.setBackground(Ui.createSheetRowBackground(ctx, 10));
        addRow.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 11), Ui.dp(ctx, 12), Ui.dp(ctx, 11));

        TextView addTitle = new TextView(ctx);
        addTitle.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(addTitle, 14f);
        addTitle.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_PRIMARY));
        addTitle.setDuplicateParentStateEnabled(true);
        addTitle.setText(I18n.t("+ Добавить кнопку пульта", "+ Add remote button"));
        addRow.addView(addTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView addVal = new TextView(ctx);
        addVal.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(addVal, 13f);
        addVal.setTextColor(Ui.createInvertedSubtextColors());
        addVal.setDuplicateParentStateEnabled(true);
        addVal.setText(I18n.t("Нажмите OK", "Press OK"));
        addRow.addView(addVal);

        addRow.setOnClickListener(v -> {
            addTitle.setText(I18n.t("Нажмите любую кнопку на пульте...", "Press any remote button now..."));
            addVal.setText(I18n.t("Жду...", "Listening"));
            final AtomicBoolean done = new AtomicBoolean(false);
            HappToggleService.KeyCaptureListener listener = (kc, sc, lbl) -> {
                if (!done.compareAndSet(false, true)) return;
                HappToggleService.setCaptureListener(null);
                host.setActivityKeyCapture(null);
                host.showOverlay(buildActionPickerOverlay(ctx, host, -1, kc, sc, lbl), null);
            };
            HappToggleService.setCaptureListener(listener);
            host.setActivityKeyCapture(listener);
        });
        list.addView(addRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        if (firstFocus == null) firstFocus = addRow;

        // 3. List of all currently mapped buttons
        if (!bindings.isEmpty()) {
            addSectionTitle(ctx, list, I18n.t("Назначенные кнопки  ·  ", "Mapped buttons  ·  ") + bindings.size());
            for (int i = 0; i < bindings.size(); i++) {
                final int idx = i;
                Prefs.KeyBinding b = bindings.get(i);
                addValueRow(ctx, list, i > 0,
                        b.displayLabel(),
                        "→ " + describeMappedAction(host, b.action) + " ›", () -> {
                            HappToggleService.setCaptureListener(null);
                            host.setActivityKeyCapture(null);
                            host.showOverlay(buildEditBindingOverlay(ctx, host, idx), null);
                        });
            }
        }

        // 4. Universal Hold-Back -> Happ VPN toggle
        addSectionTitle(ctx, list, I18n.t("Дополнительно", "Extra"));
        addLiveToggleRow(ctx, list, false,
                I18n.t("Удержание «Назад» → Happ VPN", "Hold Back → Happ VPN"),
                prefs.isHoldBackVpn(), next -> {
                    prefs.setHoldBackVpn(next);
                    Ui.playToggle(panel, prefs, next);
                });

        if (bindings.size() >= 2) {
            addValueRow(ctx, list, true, I18n.t("Очистить все кнопки", "Clear all buttons"), "", () -> {
                prefs.clearKeyBindings();
                host.reloadKeyBindings();
                host.showOverlay(buildKeyMapperOverlay(ctx, host), null);
            });
        }

        addValueRow(ctx, list, true, I18n.t("Назад", "Back"), "", () -> {
            HappToggleService.setCaptureListener(null);
            host.setActivityKeyCapture(null);
            host.showOverlay(build(ctx, host, retIdx, retScroll), null);
        });

        final View f = firstFocus;
        f.post(f::requestFocus);
        return backdrop;
    }

    private static View buildEditBindingOverlay(Context ctx, MainActivity host, int index) {
        Prefs prefs = host.getPrefs();
        List<Prefs.KeyBinding> list = prefs.getKeyBindings();
        if (index < 0 || index >= list.size()) {
            return buildKeyMapperOverlay(ctx, host);
        }
        Prefs.KeyBinding b = list.get(index);

        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 20));
        panel.setPadding(Ui.dp(ctx, 22), Ui.dp(ctx, 18), Ui.dp(ctx, 22), Ui.dp(ctx, 18));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 480), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                panelW, FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(title, 18.5f);
        title.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        title.setPadding(Ui.dp(ctx, 12), 0, Ui.dp(ctx, 12), 0);
        title.setText(I18n.t("Кнопка: ", "Button: ") + b.displayLabel());
        panel.addView(title);

        TextView sub = new TextView(ctx);
        sub.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(sub, 12.8f);
        sub.setTextColor(Ui.COLOR_TEXT_SECONDARY);
        sub.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 3), Ui.dp(ctx, 12), Ui.dp(ctx, 12));
        sub.setText("→ " + describeMappedAction(host, b.action));
        panel.addView(sub);

        View first = addValueRow(ctx, panel, false,
                I18n.t("Изменить действие", "Change action"),
                describeMappedAction(host, b.action) + " ›", () ->
                        host.showOverlay(buildActionPickerOverlay(ctx, host, index, b.keyCode, b.scanCode, b.displayLabel()), null));

        // Re-capture just this slot's button inline
        Ui.addHairlineDivider(ctx, panel);
        LinearLayout remapRow = new LinearLayout(ctx);
        remapRow.setOrientation(LinearLayout.HORIZONTAL);
        remapRow.setGravity(Gravity.CENTER_VERTICAL);
        remapRow.setFocusable(true);
        remapRow.setFocusableInTouchMode(true);
        remapRow.setClickable(true);
        remapRow.setBackground(Ui.createSheetRowBackground(ctx, 10));
        remapRow.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 11), Ui.dp(ctx, 12), Ui.dp(ctx, 11));

        TextView remapTitle = new TextView(ctx);
        remapTitle.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(remapTitle, 14f);
        remapTitle.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_PRIMARY));
        remapTitle.setDuplicateParentStateEnabled(true);
        remapTitle.setText(I18n.t("Перезаписать кнопку", "Reassign button"));
        remapRow.addView(remapTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView remapVal = new TextView(ctx);
        remapVal.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(remapVal, 13f);
        remapVal.setTextColor(Ui.createInvertedSubtextColors());
        remapVal.setDuplicateParentStateEnabled(true);
        remapVal.setText(b.displayLabel());
        remapRow.addView(remapVal);

        remapRow.setOnClickListener(v -> {
            remapTitle.setText(I18n.t("Нажмите новую кнопку...", "Press new button..."));
            remapVal.setText(I18n.t("Жду...", "Listening"));
            final AtomicBoolean done = new AtomicBoolean(false);
            HappToggleService.KeyCaptureListener listener = (kc, sc, lbl) -> {
                if (!done.compareAndSet(false, true)) return;
                HappToggleService.setCaptureListener(null);
                host.setActivityKeyCapture(null);
                prefs.replaceKeyBindingKey(index, kc, sc, lbl);
                host.reloadKeyBindings();
                Toast.makeText(ctx, I18n.t("Обновлена кнопка: ", "Updated button: ") + lbl, Toast.LENGTH_SHORT).show();
                host.showOverlay(buildKeyMapperOverlay(ctx, host), null);
            };
            HappToggleService.setCaptureListener(listener);
            host.setActivityKeyCapture(listener);
        });
        panel.addView(remapRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        addValueRow(ctx, panel, true,
                I18n.t("Удалить эту кнопку", "Remove this button"), "", () -> {
                    prefs.removeKeyBinding(index);
                    host.reloadKeyBindings();
                    host.showOverlay(buildKeyMapperOverlay(ctx, host), null);
                });

        addValueRow(ctx, panel, true, I18n.t("Назад", "Back"), "", () -> {
            HappToggleService.setCaptureListener(null);
            host.setActivityKeyCapture(null);
            host.showOverlay(buildKeyMapperOverlay(ctx, host), null);
        });

        first.post(first::requestFocus);
        return backdrop;
    }

    private static View buildActionPickerOverlay(Context ctx, MainActivity host,
                                                 int editIndex, int kc, int sc, String keyLabel) {
        Prefs prefs = host.getPrefs();
        String curAction = "";
        if (editIndex >= 0) {
            List<Prefs.KeyBinding> list = prefs.getKeyBindings();
            if (editIndex < list.size()) curAction = list.get(editIndex).action;
        }

        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 20));
        panel.setPadding(Ui.dp(ctx, 20), Ui.dp(ctx, 18), Ui.dp(ctx, 20), Ui.dp(ctx, 18));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 500), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(panelW, Ui.dp(ctx, 420));
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(title, 18f);
        title.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        title.setPadding(Ui.dp(ctx, 12), 0, Ui.dp(ctx, 12), Ui.dp(ctx, 8));
        title.setText(I18n.t("Действие для ", "Action for ") + "«" + keyLabel + "»");
        panel.addView(title);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        final String finalCur = curAction;
        java.util.function.Consumer<String> commit = chosen -> {
            if (editIndex >= 0) {
                prefs.updateKeyBindingAction(editIndex, chosen);
            } else {
                prefs.upsertKeyBinding(kc, sc, keyLabel, chosen);
            }
            host.reloadKeyBindings();
            Toast.makeText(ctx, keyLabel + " → " + describeMappedAction(host, chosen), Toast.LENGTH_SHORT).show();
            host.showOverlay(buildKeyMapperOverlay(ctx, host), null);
        };

        addSectionTitle(ctx, list, I18n.t("Быстрые действия", "Quick actions"));
        View first = addValueRow(ctx, list, false,
                I18n.t("Happ VPN (Слот 1 · тихо вкл/выкл)", "Happ VPN (Slot 1 · silent toggle)"),
                "vpn".equals(finalCur) ? "✓" : "", () -> commit.accept("vpn"));

        addValueRow(ctx, list, true,
                I18n.t("VPN / DPI Слот 2 (ByeDPI / Резерв)", "VPN / DPI Slot 2 (ByeDPI / Secondary)"),
                "vpn_2".equals(finalCur) ? "✓" : "", () -> commit.accept("vpn_2"));

        addValueRow(ctx, list, true,
                I18n.t("VPN Слот 3 (Запасной)", "VPN Slot 3 (Backup)"),
                "vpn_3".equals(finalCur) ? "✓" : "", () -> commit.accept("vpn_3"));

        addValueRow(ctx, list, true,
                I18n.t("Голосовой поиск и приложения", "Voice search & apps"),
                "voice_search".equals(finalCur) ? "✓" : "", () -> commit.accept("voice_search"));

        addValueRow(ctx, list, true,
                I18n.t("Bluetooth (наушники / геймпады)", "Bluetooth (headphones / gamepads)"),
                "bluetooth".equals(finalCur) ? "✓" : "", () -> commit.accept("bluetooth"));

        addValueRow(ctx, list, true,
                I18n.t("USB-накопитель (плеер / файлы)", "USB storage (media / files)"),
                "usb".equals(finalCur) ? "✓" : "", () -> commit.accept("usb"));

        addValueRow(ctx, list, true,
                I18n.t("Детский режим (вкл / выкл)", "Kids Mode (toggle)"),
                "kids_mode".equals(finalCur) ? "✓" : "", () -> commit.accept("kids_mode"));

        addValueRow(ctx, list, true,
                I18n.t("Домой (AirTV Launcher)", "Home (AirTV Launcher)"),
                "home".equals(finalCur) ? "✓" : "", () -> commit.accept("home"));

        addValueRow(ctx, list, true,
                I18n.t("Входы HDMI", "HDMI inputs"),
                "inputs".equals(finalCur) ? "✓" : "", () -> commit.accept("inputs"));

        addValueRow(ctx, list, true,
                I18n.t("Темы оформления", "Themes & atmosphere"),
                "themes".equals(finalCur) ? "✓" : "", () -> commit.accept("themes"));

        addValueRow(ctx, list, true,
                I18n.t("Настройки AirTV", "AirTV Settings"),
                "settings".equals(finalCur) ? "✓" : "", () -> commit.accept("settings"));

        addSectionTitle(ctx, list, I18n.t("Музыка (Яндекс Музыка / ТВ-Радио)", "Music (Yandex Music / Radio)"));
        addValueRow(ctx, list, false,
                I18n.t("Яндекс Музыка: Моя волна (1 клик)", "Yandex Music: My Wave (1-click)"),
                "yandex_wave".equals(finalCur) ? "✓" : "", () -> commit.accept("yandex_wave"));

        addValueRow(ctx, list, true,
                I18n.t("Открыть AirTV Музыку", "Open AirTV Music Hub"),
                "yandex_music".equals(finalCur) ? "✓" : "", () -> commit.accept("yandex_music"));

        addValueRow(ctx, list, true,
                I18n.t("Экран «Сейчас играет» (Текст песни)", "Full-screen Now Playing (Lyrics)"),
                "now_playing".equals(finalCur) ? "✓" : "", () -> commit.accept("now_playing"));

        addValueRow(ctx, list, true,
                I18n.t("Музыка: Пауза / Плей", "Music: Play / Pause"),
                "media_play_pause".equals(finalCur) ? "✓" : "", () -> commit.accept("media_play_pause"));

        addValueRow(ctx, list, true,
                I18n.t("Музыка: Следующий трек", "Music: Next track"),
                "media_next".equals(finalCur) ? "✓" : "", () -> commit.accept("media_next"));

        addValueRow(ctx, list, true,
                I18n.t("Музыка: Предыдущий трек", "Music: Previous track"),
                "media_prev".equals(finalCur) ? "✓" : "", () -> commit.accept("media_prev"));

        addValueRow(ctx, list, true,
                I18n.t("Музыка: Лайк ♥", "Music: Like ♥"),
                "media_like".equals(finalCur) ? "✓" : "", () -> commit.accept("media_like"));

        addSectionTitle(ctx, list, I18n.t("Открыть приложение", "Launch app"));
        List<AppModel> apps = host.getAppRepository().getCachedApps();
        for (int i = 0; i < apps.size(); i++) {
            AppModel a = apps.get(i);
            addValueRow(ctx, list, i > 0, a.label, a.packageName.equals(finalCur) ? "✓" : "",
                    () -> commit.accept(a.packageName));
        }

        addValueRow(ctx, list, true, I18n.t("Отмена", "Cancel"), "", () ->
                host.showOverlay(buildKeyMapperOverlay(ctx, host), null));

        first.post(first::requestFocus);
        return backdrop;
    }

    private static String describeMappedAction(MainActivity host, String action) {
        if (action == null || action.isEmpty() || "vpn".equals(action)) {
            return I18n.t("Happ VPN (Слот 1)", "Happ VPN (Slot 1)");
        }
        if ("vpn_2".equals(action)) return I18n.t("VPN / DPI Слот 2", "VPN / DPI Slot 2");
        if ("vpn_3".equals(action)) return I18n.t("VPN Слот 3", "VPN Slot 3");
        if ("voice_search".equals(action)) return I18n.t("Голосовой поиск", "Voice search");
        if ("bluetooth".equals(action)) return "Bluetooth";
        if ("usb".equals(action)) return I18n.t("USB-накопитель", "USB storage");
        if ("kids_mode".equals(action)) return I18n.t("Детский режим", "Kids Mode");
        if ("home".equals(action)) return I18n.t("Домой (AirTV)", "Home (AirTV)");
        if ("inputs".equals(action)) return I18n.t("Входы HDMI", "HDMI inputs");
        if ("themes".equals(action)) return I18n.t("Темы оформления", "Themes");
        if ("settings".equals(action)) return I18n.t("Настройки AirTV", "Settings");
        if ("yandex_wave".equals(action)) return I18n.t("Моя волна (Яндекс)", "My Wave (Yandex)");
        if ("yandex_music".equals(action)) return I18n.t("AirTV Музыка", "AirTV Music");
        if ("now_playing".equals(action)) return I18n.t("Плеер + текст песни", "Full-screen lyrics");
        if ("media_play_pause".equals(action)) return I18n.t("Музыка: Пауза / Плей", "Play / Pause");
        if ("media_next".equals(action)) return I18n.t("Следующий трек", "Next track");
        if ("media_prev".equals(action)) return I18n.t("Предыдущий трек", "Prev track");
        if ("media_like".equals(action)) return I18n.t("Лайк ♥", "Like ♥");
        if ("music_overlay".equals(action)) return I18n.t("Плеер", "Player");
        for (AppModel a : host.getAppRepository().getCachedApps()) {
            if (action.equals(a.packageName)) return a.label;
        }
        return action;
    }

    private static View buildHiddenAppsOverlay(Context ctx, MainActivity host, int retIdx, int retScroll) {
        Prefs prefs = host.getPrefs();
        Set<String> hidden = prefs.getHiddenPackages();

        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 20));
        panel.setPadding(Ui.dp(ctx, 20), Ui.dp(ctx, 20), Ui.dp(ctx, 20), Ui.dp(ctx, 18));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 460), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(panelW, Ui.dp(ctx, 380));
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(title, 18.5f);
        title.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        title.setPadding(Ui.dp(ctx, 12), 0, Ui.dp(ctx, 12), Ui.dp(ctx, 12));
        title.setText(I18n.t("Скрытые приложения", "Hidden apps"));
        panel.addView(title);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        View firstFocus = null;
        List<AppModel> hiddenModels = new ArrayList<>();
        for (AppModel a : host.getAppRepository().getCachedApps()) {
            if (hidden.contains(a.packageName)) hiddenModels.add(a);
        }

        if (hiddenModels.isEmpty()) {
            TextView empty = new TextView(ctx);
            empty.setTextColor(Ui.COLOR_TEXT_SECONDARY);
            Ui.setTextSizeU(empty, 14f);
            empty.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 6), Ui.dp(ctx, 12), Ui.dp(ctx, 14));
            empty.setText(I18n.t("Нет скрытых приложений", "No hidden apps"));
            list.addView(empty);
        } else {
            for (int i = 0; i < hiddenModels.size(); i++) {
                AppModel a = hiddenModels.get(i);
                View r = addValueRow(ctx, list, i > 0, a.label, I18n.t("Вернуть", "Restore"), () -> {
                    prefs.setHidden(a.packageName, false);
                    host.rebuildAppSections(null);
                    host.showOverlay(buildHiddenAppsOverlay(ctx, host, retIdx, retScroll), null);
                });
                if (firstFocus == null) firstFocus = r;
            }
        }

        View backBtn = addValueRow(ctx, list, !hiddenModels.isEmpty(), I18n.t("Назад", "Back"), "", () ->
                host.showOverlay(build(ctx, host, retIdx, retScroll), null));
        if (firstFocus == null) firstFocus = backBtn;
        firstFocus.post(firstFocus::requestFocus);
        return backdrop;
    }

    private static void addSectionTitle(Context ctx, LinearLayout parent, String text) {
        TextView tv = new TextView(ctx);
        tv.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(tv, 11.5f);
        tv.setTextColor(Ui.COLOR_TEXT_MUTED);
        tv.setText(text);
        tv.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 14), Ui.dp(ctx, 12), Ui.dp(ctx, 6));
        parent.addView(tv);
    }

    private interface BoolConsumer {
        void accept(boolean value);
    }

    private interface StringSupplier {
        String get();
    }

    private static View addLiveToggleRow(Context ctx, LinearLayout parent, boolean divider,
                                         String title, boolean initialChecked, BoolConsumer onToggle) {
        if (divider) Ui.addHairlineDivider(ctx, parent);
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);
        row.setClickable(true);
        row.setBackground(Ui.createSheetRowBackground(ctx, 10));
        row.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 11), Ui.dp(ctx, 12), Ui.dp(ctx, 11));

        TextView t = new TextView(ctx);
        t.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(t, 14f);
        t.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_PRIMARY));
        t.setDuplicateParentStateEnabled(true);
        t.setText(title);
        row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        final boolean[] state = {initialChecked};
        Ui.MiniSwitchView sw = new Ui.MiniSwitchView(ctx, initialChecked);
        row.addView(sw);

        row.setOnClickListener(v -> {
            state[0] = !state[0];
            sw.setChecked(state[0]);
            onToggle.accept(state[0]);
        });
        parent.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private static View addLiveValueRow(Context ctx, LinearLayout parent, boolean divider,
                                        String title, StringSupplier valueSupplier, Runnable onCycle) {
        if (divider) Ui.addHairlineDivider(ctx, parent);
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);
        row.setClickable(true);
        row.setBackground(Ui.createSheetRowBackground(ctx, 10));
        row.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 11), Ui.dp(ctx, 12), Ui.dp(ctx, 11));

        TextView t = new TextView(ctx);
        t.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(t, 14f);
        t.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_PRIMARY));
        t.setDuplicateParentStateEnabled(true);
        t.setText(title);
        row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView valTv = new TextView(ctx);
        valTv.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(valTv, 13f);
        valTv.setTextColor(Ui.createInvertedSubtextColors());
        valTv.setDuplicateParentStateEnabled(true);
        valTv.setText(valueSupplier.get());
        row.addView(valTv);

        row.setOnClickListener(v -> {
            onCycle.run();
            valTv.setText(valueSupplier.get());
        });
        parent.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private static View addToggleRow(Context ctx, LinearLayout parent, boolean divider,
                                     String title, boolean checked, Runnable action) {
        if (divider) Ui.addHairlineDivider(ctx, parent);
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);
        row.setClickable(true);
        row.setBackground(Ui.createSheetRowBackground(ctx, 10));
        row.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 11), Ui.dp(ctx, 12), Ui.dp(ctx, 11));

        TextView t = new TextView(ctx);
        t.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(t, 14f);
        t.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_PRIMARY));
        t.setDuplicateParentStateEnabled(true);
        t.setText(title);
        row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Ui.MiniSwitchView sw = new Ui.MiniSwitchView(ctx, checked);
        row.addView(sw);

        row.setOnClickListener(v -> action.run());
        parent.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private static View addValueRow(Context ctx, LinearLayout parent, boolean divider,
                                    String title, String value, Runnable action) {
        if (divider) Ui.addHairlineDivider(ctx, parent);
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);
        row.setClickable(true);
        row.setBackground(Ui.createSheetRowBackground(ctx, 10));
        row.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 11), Ui.dp(ctx, 12), Ui.dp(ctx, 11));

        TextView t = new TextView(ctx);
        t.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(t, 14f);
        t.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_PRIMARY));
        t.setDuplicateParentStateEnabled(true);
        t.setText(title);
        row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        if (value != null && !value.isEmpty()) {
            TextView v = new TextView(ctx);
            v.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(v, 13f);
            v.setTextColor(Ui.createInvertedSubtextColors());
            v.setDuplicateParentStateEnabled(true);
            v.setText(value);
            row.addView(v);
        }

        row.setOnClickListener(v -> action.run());
        parent.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return row;
    }
}
