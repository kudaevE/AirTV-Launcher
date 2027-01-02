package com.airtv.launcher;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.Set;

/**
 * Unified obsidian 3-step First-Run Setup Wizard (with full city search in Step 1)
 * + 1-click Safe Rollback & Uninstall UI.
 */
public final class SetupOverlay {

    private SetupOverlay() {}

    public static View buildWizard(Context ctx, MainActivity host) {
        return buildStep1City(ctx, host);
    }

    private static View buildStep1City(Context ctx, MainActivity host) {
        Prefs prefs = host.getPrefs();

        FrameLayout backdrop = newBackdrop(ctx, null);
        LinearLayout panel = newCardPanel(ctx, backdrop, 520, 430);

        addStepHeader(ctx, panel,
                I18n.t("Шаг 1 из 3", "Step 1 of 3"),
                I18n.t("Выберите ваш город для погоды", "Choose your weather city"),
                I18n.t("При включённом VPN автоопределение по IP может показать другую страну.",
                        "With VPN active, automatic IP location may detect the VPN server country."));

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        View autoRow = addSheetRow(ctx, list, false,
                I18n.t("Определить мой город по IP (1 клик)", "Auto-detect my city by IP (1-click)"),
                I18n.t("Без ввода", "Instant"), () -> {
                    Toast.makeText(ctx, I18n.t("Определяем город...", "Detecting city..."),
                            Toast.LENGTH_SHORT).show();
                    host.getWeatherService().detectCityAsync(res -> {
                        if (res == null || res.isEmpty()) {
                            Toast.makeText(ctx, I18n.t("Не удалось определить — выберите вручную", "Could not detect — choose manually"),
                                    Toast.LENGTH_SHORT).show();
                        } else {
                            WeatherService.CityResult c = res.get(0);
                            prefs.setWeatherLocation(c.name, c.lat, c.lon);
                            host.getWeatherModule().refresh(true);
                            Toast.makeText(ctx, c.name, Toast.LENGTH_SHORT).show();
                            host.showOverlay(buildStep2Backdrop(ctx, host), null);
                        }
                    });
                });

        addSheetRow(ctx, list, true,
                I18n.t("Найти другой город...", "Search any city..."),
                I18n.t("Поиск по всему миру", "Worldwide"), () ->
                        host.showOverlay(WeatherOverlay.buildCityPicker(ctx, host, host.getWeatherService(), c -> {
                            prefs.setWeatherLocation(c.name, c.lat, c.lon);
                            host.getWeatherModule().refresh(true);
                            host.showOverlay(buildStep2Backdrop(ctx, host), null);
                        }), null));

        for (WeatherService.CityResult c : WeatherService.getPresetCities()) {
            addSheetRow(ctx, list, true, c.name, c.subtitle, () -> {
                prefs.setWeatherLocation(c.name, c.lat, c.lon);
                host.getWeatherModule().refresh(true);
                host.showOverlay(buildStep2Backdrop(ctx, host), null);
            });
        }

        addSheetRow(ctx, list, true,
                I18n.t("Пропустить", "Skip"),
                I18n.t("Настроить позже", "Later"), () ->
                        host.showOverlay(buildStep2Backdrop(ctx, host), null));

        autoRow.post(autoRow::requestFocus);
        return backdrop;
    }

    private static View buildStep2Backdrop(Context ctx, MainActivity host) {
        Prefs prefs = host.getPrefs();

        FrameLayout backdrop = newBackdrop(ctx, null);
        backdrop.setBackgroundColor(0x66000000);
        LinearLayout panel = newCardPanel(ctx, backdrop, 500, FrameLayout.LayoutParams.WRAP_CONTENT);

        addStepHeader(ctx, panel,
                I18n.t("Шаг 2 из 3", "Step 2 of 3"),
                I18n.t("Стиль чёрного фона", "Black backdrop style"),
                I18n.t("Переключайте и сразу смотрите анимацию на экране. В видео и играх — 0% CPU.",
                        "Cycle styles with live preview behind this sheet. 0% CPU when watching video."));

        View first = addSheetRow(ctx, panel, false,
                I18n.t("Анимация фона", "Backdrop motion"),
                Prefs.themeName(prefs.getThemeId()), () -> {
                    prefs.setThemeId((prefs.getThemeId() + 1) % Prefs.THEME_COUNT);
                    host.applyThemeBackground();
                    host.showOverlay(buildStep2Backdrop(ctx, host), null);
                });

        addSheetRow(ctx, panel, true,
                I18n.t("Подсветка в цвет карточки", "Reactive focus aura"),
                prefs.isReactiveGlow() ? I18n.t("Вкл", "On") : I18n.t("Выкл", "Off"), () -> {
                    prefs.setReactiveGlow(!prefs.isReactiveGlow());
                    host.applyThemeBackground();
                    host.showOverlay(buildStep2Backdrop(ctx, host), null);
                });

        addSheetRow(ctx, panel, true,
                I18n.t("Единый тёмный стиль карточек", "Unified dark cards"),
                prefs.isDarkCards() ? I18n.t("Вкл", "On") : I18n.t("Выкл", "Off"), () -> {
                    prefs.setDarkCards(!prefs.isDarkCards());
                    host.getAppRepository().trimMemory();
                    host.rebuildAppSections(null);
                    host.showOverlay(buildStep2Backdrop(ctx, host), null);
                });

        addSheetRow(ctx, panel, true, I18n.t("Далее →", "Continue →"), "", () ->
                host.showOverlay(buildStep3Home(ctx, host), null));

        first.post(first::requestFocus);
        return backdrop;
    }

    private static View buildStep3Home(Context ctx, MainActivity host) {
        Prefs prefs = host.getPrefs();
        boolean isHome = LocalAdb.isAirTvDefaultHome(ctx);
        String vpnPkg = host.getVpnModule().resolveVpnPackage(host);
        boolean hasHapp = !vpnPkg.isEmpty() && host.getVpnModule().supportsHappHeadless(ctx, vpnPkg);

        FrameLayout backdrop = newBackdrop(ctx, null);
        LinearLayout panel = newCardPanel(ctx, backdrop, 540, FrameLayout.LayoutParams.WRAP_CONTENT);

        String sub = (isHome
                ? I18n.t("● AirTV уже назначен домашним экраном", "● AirTV is already set as your Home screen")
                : I18n.t("○ Сейчас домашним экраном выбран штатный лаунчер", "○ Stock launcher is currently default"))
                + "\n"
                + (hasHapp
                ? I18n.t("● Happ VPN найден — тихий 1-клик готов", "● Happ VPN detected — silent 1-click ready")
                : I18n.t("○ VPN можно выбрать позже в меню Happ", "○ You can select any VPN app later"))
                + "\n"
                + I18n.t("В любой момент можно вернуть всё как было через Настройки → Откат.",
                "You can roll back to stock anytime in Settings → Rollback.");

        addStepHeader(ctx, panel,
                I18n.t("Шаг 3 из 3", "Step 3 of 3"),
                I18n.t("Домашний экран и запуск", "Home screen & launch"),
                sub);

        View first;
        if (!isHome) {
            first = addSheetRow(ctx, panel, false,
                    I18n.t("Назначить AirTV основным (1 клик)", "Set AirTV as Home (1-click)"),
                    "ADB", () -> {
                        Toast.makeText(ctx, I18n.t("Подключаемся к ТВ... Нажмите Разрешить, если появится окно",
                                "Connecting... Approve ADB prompt if shown"), Toast.LENGTH_LONG).show();
                        LocalAdb.activateAirTvAsHomeAsync(ctx, prefs, res -> {
                            Toast.makeText(ctx, res.message, Toast.LENGTH_LONG).show();
                            if (res.ok) host.showOverlay(buildStep3Home(ctx, host), null);
                        });
                    });
            addSheetRow(ctx, panel, true,
                    I18n.t("Системный выбор лаунчера", "System Home picker"), "", () -> {
                        try {
                            Intent i = new Intent(Settings.ACTION_HOME_SETTINGS);
                            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            ctx.startActivity(i);
                        } catch (Exception e) {
                            Toast.makeText(ctx, I18n.t("Используйте AirTV-Manager.bat с ПК", "Use AirTV-Manager.bat on PC"),
                                    Toast.LENGTH_LONG).show();
                        }
                    });
            addSheetRow(ctx, panel, true, I18n.t("Начать пользоваться AirTV", "Start using AirTV"), "", () -> {
                prefs.setSetupDone(true);
                host.dismissOverlayToHome();
            });
        } else {
            if (!HappToggleService.isServiceEnabled(ctx)) {
                first = addSheetRow(ctx, panel, false,
                        I18n.t("Включить службу кнопок пульта (1 клик)", "Enable remote key service (1-click)"),
                        "ADB", () -> LocalAdb.enableKeyServiceAsync(ctx, res -> {
                            Toast.makeText(ctx, res.message, Toast.LENGTH_LONG).show();
                            host.showOverlay(buildStep3Home(ctx, host), null);
                        }));
                addSheetRow(ctx, panel, true,
                        I18n.t("Готово — открыть главный экран", "Done — open Home screen"), "", () -> {
                            prefs.setSetupDone(true);
                            host.dismissOverlayToHome();
                        });
            } else {
                first = addSheetRow(ctx, panel, false,
                        I18n.t("Готово — открыть главный экран", "Done — open Home screen"), "", () -> {
                            prefs.setSetupDone(true);
                            host.dismissOverlayToHome();
                        });
            }
        }

        first.post(first::requestFocus);
        return backdrop;
    }

    public static View buildRollbackOverlay(Context ctx, MainActivity host) {
        Prefs prefs = host.getPrefs();
        Set<String> disabled = prefs.getDisabledLaunchers();
        List<String> stock = LocalAdb.findStockLaunchers(ctx);

        FrameLayout backdrop = newBackdrop(ctx, host::dismissOverlay);
        LinearLayout panel = newCardPanel(ctx, backdrop, 540, FrameLayout.LayoutParams.WRAP_CONTENT);

        String info = I18n.t("Безопасное возвращение телевизора в исходное состояние до установки AirTV.\n",
                "Safely restore your TV to its original pre-AirTV state.\n");
        if (!disabled.isEmpty()) {
            info += I18n.t("Сохранённые штатные пакеты: ", "Saved stock packages: ") + join(disabled);
        } else if (!stock.isEmpty()) {
            info += I18n.t("Найденный штатный лаунчер: ", "Detected stock launcher: ") + join(stock);
        } else {
            info += I18n.t("Будут включены все стандартные лаунчеры Android TV / Google TV.",
                    "All standard Android TV / Google TV launchers will be re-enabled.");
        }

        addStepHeader(ctx, panel,
                I18n.t("Безопасный откат", "Safe rollback"),
                I18n.t("Вернуть всё как было", "Restore stock launcher"),
                info);

        View first = addSheetRow(ctx, panel, false,
                I18n.t("Восстановить штатный лаунчер и удалить AirTV", "Restore stock launcher & uninstall AirTV"),
                "", () -> {
                    Toast.makeText(ctx, I18n.t("Восстанавливаем штатный лаунчер...", "Restoring stock launcher..."),
                            Toast.LENGTH_SHORT).show();
                    LocalAdb.rollbackToStockAsync(ctx, prefs, res -> {
                        Toast.makeText(ctx, res.message, Toast.LENGTH_LONG).show();
                        if (res.ok) {
                            host.dismissOverlay();
                            openSelfUninstall(ctx);
                        }
                    });
                });

        addSheetRow(ctx, panel, true,
                I18n.t("Только вернуть штатный лаунчер", "Restore stock launcher only"),
                "", () -> {
                    LocalAdb.rollbackToStockAsync(ctx, prefs, res -> {
                        Toast.makeText(ctx, res.message, Toast.LENGTH_LONG).show();
                        if (res.ok) host.dismissOverlay();
                    });
                });

        addSheetRow(ctx, panel, true,
                I18n.t("Системный выбор лаунчера (без ADB)", "System Home picker (no ADB)"),
                "", () -> {
                    try {
                        Intent i = new Intent(Settings.ACTION_HOME_SETTINGS);
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        ctx.startActivity(i);
                    } catch (Exception e) {
                        Toast.makeText(ctx, I18n.t("Используйте AirTV-Manager.bat с ПК", "Use AirTV-Manager.bat on PC"),
                                Toast.LENGTH_LONG).show();
                    }
                });

        addSheetRow(ctx, panel, true, I18n.t("Назад", "Back"), "", () ->
                host.showOverlay(SettingsOverlay.build(ctx, host), null));

        first.post(first::requestFocus);
        return backdrop;
    }

    private static void openSelfUninstall(Context ctx) {
        try {
            Intent del = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + ctx.getPackageName()));
            del.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(del);
        } catch (Exception ignored) {}
    }

    private static FrameLayout newBackdrop(Context ctx, Runnable onOutsideClick) {
        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        if (onOutsideClick != null) backdrop.setOnClickListener(v -> onOutsideClick.run());
        return backdrop;
    }

    private static LinearLayout newCardPanel(Context ctx, FrameLayout parent, int widthU, int heightSpec) {
        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 20));
        panel.setPadding(Ui.dp(ctx, 22), Ui.dp(ctx, 22), Ui.dp(ctx, 22), Ui.dp(ctx, 18));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, widthU), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        int panelH = heightSpec > 0 ? Ui.dp(ctx, heightSpec) : heightSpec;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(panelW, panelH);
        lp.gravity = Gravity.CENTER;
        parent.addView(panel, lp);
        return panel;
    }

    private static void addStepHeader(Context ctx, LinearLayout panel, String eyebrow, String title, String subtitle) {
        TextView ey = new TextView(ctx);
        ey.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(ey, 11.5f);
        ey.setTextColor(Ui.COLOR_ACCENT_GREEN);
        ey.setPadding(Ui.dp(ctx, 10), 0, Ui.dp(ctx, 10), 0);
        ey.setText(eyebrow);
        panel.addView(ey);

        TextView t = new TextView(ctx);
        t.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(t, 20f);
        t.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        t.setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 3), Ui.dp(ctx, 10), 0);
        t.setText(title);
        panel.addView(t);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView s = new TextView(ctx);
            s.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(s, 13f);
            s.setLineSpacing(Ui.dpf(ctx, 3), 1f);
            s.setTextColor(Ui.COLOR_TEXT_SECONDARY);
            s.setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 6), Ui.dp(ctx, 10), Ui.dp(ctx, 14));
            s.setText(subtitle);
            panel.addView(s);
        }
    }

    private static View addSheetRow(Context ctx, LinearLayout parent, boolean divider,
                                    String title, String trailing, Runnable action) {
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

        if (trailing != null && !trailing.isEmpty()) {
            TextView s = new TextView(ctx);
            s.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(s, 12.5f);
            s.setTextColor(Ui.createInvertedSubtextColors());
            s.setDuplicateParentStateEnabled(true);
            s.setText(trailing);
            row.addView(s);
        }
        row.setOnClickListener(v -> action.run());
        parent.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private static String join(Iterable<String> items) {
        StringBuilder sb = new StringBuilder();
        for (String s : items) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(s);
        }
        return sb.toString();
    }
}
