package com.airtv.launcher;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * Clean unified obsidian sheet for app card actions (with live ◀ ▶ reorder mode).
 */
public final class AppActionOverlay {

    private AppActionOverlay() {}

    public static View build(Context ctx, MainActivity host, AppModel app) {
        Prefs prefs = host.getPrefs();
        // Pinned HDMI card quick-action menu
        if (app.packageName != null && app.packageName.startsWith(MainActivity.HDMI_PKG_PREFIX)) {
            return buildHdmiActionOverlay(ctx, host, app);
        }

        List<String> pinned = prefs.getPinnedPackages();
        boolean isPinned = pinned.contains(app.packageName);

        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 20));
        panel.setPadding(Ui.dp(ctx, 18), Ui.dp(ctx, 20), Ui.dp(ctx, 18), Ui.dp(ctx, 16));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 430), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        int maxH = Math.min(Ui.dp(ctx, 470), Ui.screenHeightPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                panelW, FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(title, 18.5f);
        title.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        title.setPadding(Ui.dp(ctx, 12), 0, Ui.dp(ctx, 12), 0);
        title.setText(app.label);
        panel.addView(title);

        TextView pkgTv = new TextView(ctx);
        pkgTv.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(pkgTv, 11.5f);
        pkgTv.setTextColor(Ui.COLOR_TEXT_MUTED);
        pkgTv.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 2), Ui.dp(ctx, 12), Ui.dp(ctx, 10));
        pkgTv.setText(app.packageName);
        panel.addView(pkgTv);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, maxH - Ui.dp(ctx, 90)));

        boolean isVpnApp = host.getVpnModule().isVpnApp(host, app.packageName);
        View first;
        if (isVpnApp) {
            boolean vpnOn = host.getVpnModule().isVpnActive();
            first = addSheetRow(ctx, list, false,
                    vpnOn ? I18n.t("Выключить VPN", "Disconnect VPN") : I18n.t("Включить VPN", "Connect VPN"),
                    () -> {
                        host.dismissOverlay();
                        host.getVpnModule().toggleNow(ctx, host);
                    });
            addSheetRow(ctx, list, true,
                    I18n.t("Открыть " + app.label + " (серверы)", "Open " + app.label),
                    () -> {
                        host.dismissOverlay();
                        host.getAppRepository().launchApp(ctx, app);
                    });
        } else {
            first = addSheetRow(ctx, list, false, I18n.t("Открыть", "Open"), () -> {
                host.dismissOverlay();
                host.getAppRepository().launchApp(ctx, app);
            });
        }

        if (isPinned && pinned.size() > 1) {
            addSheetRow(ctx, list, true, I18n.t("Переместить стрелками  ◀ ▶", "Reorder with  ◀ ▶"), () -> {
                host.dismissOverlay();
                host.startMoveMode(app.packageName);
            });
        }

        addSheetRow(ctx, list, true,
                isPinned ? I18n.t("Убрать из избранного", "Unpin from Favorites")
                        : I18n.t("Закрепить в избранном", "Pin to Favorites"),
                () -> {
                    prefs.togglePinned(app.packageName);
                    host.dismissOverlay();
                    host.rebuildAppSections(app.packageName);
                });

        addSheetRow(ctx, list, true,
                I18n.t("Строка-категория (Кино / ТВ / Игры) ›", "Category shelf (Cinema / TV / Games) ›"),
                () -> host.showOverlay(buildCategoryAssignOverlay(ctx, host, app), null));

        boolean isAuto = app.packageName.equals(prefs.getAutoLaunchPkg());
        addSheetRow(ctx, list, true,
                isAuto ? I18n.t("★ Автозапуск при старте ТВ: Вкл", "★ Auto-launch on TV boot: On")
                        : I18n.t("Автозапуск при старте ТВ", "Auto-launch on TV boot"),
                () -> {
                    prefs.setAutoLaunchPkg(isAuto ? "" : app.packageName);
                    Toast.makeText(ctx, isAuto
                            ? I18n.t("Автозапуск отключён", "Auto-launch disabled")
                            : I18n.t("Будет запускаться при включении ТВ: ", "Will auto-launch on boot: ") + app.label,
                            Toast.LENGTH_SHORT).show();
                    host.dismissOverlay();
                });

        boolean isLocked = prefs.isAppLocked(app.packageName);
        addSheetRow(ctx, list, true,
                isLocked ? I18n.t("🔒 Снять PIN-замок с приложения", "🔒 Unlock app PIN")
                        : I18n.t("Заблокировать PIN-кодом", "Lock with Parental PIN"),
                () -> {
                    if (!prefs.hasParentalPin()) {
                        Toast.makeText(ctx, I18n.t("Сначала задайте родительский PIN", "Set a Parental PIN first"),
                                Toast.LENGTH_SHORT).show();
                        host.showOverlay(PinLockOverlay.buildSetup(ctx, host, () -> {
                            if (prefs.hasParentalPin()) {
                                prefs.setAppLocked(app.packageName, true);
                                host.rebuildAppSections(app.packageName);
                            }
                            host.dismissOverlay();
                        }), null);
                    } else {
                        prefs.setAppLocked(app.packageName, !isLocked);
                        host.dismissOverlay();
                        host.rebuildAppSections(app.packageName);
                    }
                });

        boolean inKids = prefs.isKidsPackage(app.packageName);
        addSheetRow(ctx, list, true,
                inKids ? I18n.t("✓ Разрешено в Детском режиме", "✓ Allowed in Kids Mode")
                        : I18n.t("Разрешить в Детском режиме", "Allow in Kids Mode"),
                () -> {
                    prefs.setKidsPackage(app.packageName, !inKids);
                    Toast.makeText(ctx, !inKids
                            ? I18n.t("Добавлено в Детский режим", "Added to Kids Mode")
                            : I18n.t("Убрано из Детского режима", "Removed from Kids Mode"),
                            Toast.LENGTH_SHORT).show();
                    host.dismissOverlay();
                    if (prefs.isKidsMode()) host.rebuildAppSections(null);
                });

        addSheetRow(ctx, list, true, I18n.t("Переименовать", "Rename"), () ->
                host.showOverlay(buildRenameOverlay(ctx, host, app), null));

        if (AppRepository.hasCustomPoster(ctx, app.packageName)) {
            addSheetRow(ctx, list, true, I18n.t("Сбросить свой постер", "Reset custom poster"), () -> {
                AppRepository.deleteCustomPoster(ctx, app.packageName);
                host.getAppRepository().trimMemory();
                host.dismissOverlay();
                host.rebuildAppSections(app.packageName);
            });
        }

        addSheetRow(ctx, list, true, I18n.t("Скрыть", "Hide"), () -> {
            prefs.setHidden(app.packageName, true);
            host.dismissOverlay();
            host.rebuildAppSections(null);
        });

        addSheetRow(ctx, list, true, I18n.t("О приложении (Остановить / Кэш)", "App info (Force stop / Cache)"), () -> {
            host.dismissOverlay();
            try {
                Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + app.packageName));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
            } catch (Exception e) {
                Toast.makeText(ctx, I18n.t("Недоступно", "Unavailable"), Toast.LENGTH_SHORT).show();
            }
        });

        addSheetRow(ctx, list, true, I18n.t("Удалить", "Uninstall"), () -> {
            host.dismissOverlay();
            try {
                Intent i = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + app.packageName));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
            } catch (Exception e) {
                Toast.makeText(ctx, I18n.t("Системное приложение нельзя удалить", "System app cannot be uninstalled"),
                        Toast.LENGTH_SHORT).show();
            }
        });

        first.post(first::requestFocus);
        return backdrop;
    }

    private static View buildHdmiActionOverlay(Context ctx, MainActivity host, AppModel app) {
        String inputId = app.packageName.substring(MainActivity.HDMI_PKG_PREFIX.length());
        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 20));
        panel.setPadding(Ui.dp(ctx, 18), Ui.dp(ctx, 20), Ui.dp(ctx, 18), Ui.dp(ctx, 16));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 400), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(panelW, FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(title, 18.5f);
        title.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        title.setPadding(Ui.dp(ctx, 12), 0, Ui.dp(ctx, 12), Ui.dp(ctx, 12));
        title.setText("HDMI · " + app.label);
        panel.addView(title);

        View first = addSheetRow(ctx, panel, false, I18n.t("Переключить на этот вход", "Switch to this input"), () -> {
            host.dismissOverlay();
            host.getInputsModule().switchToInputId(ctx, inputId);
        });
        addSheetRow(ctx, panel, true, I18n.t("Убрать HDMI с главного экрана", "Unpin HDMI from Home"), () -> {
            host.getPrefs().togglePinnedHdmi(inputId, app.label);
            host.dismissOverlay();
            host.rebuildAppSections(null);
        });
        first.post(first::requestFocus);
        return backdrop;
    }

    private static View buildCategoryAssignOverlay(Context ctx, MainActivity host, AppModel app) {
        Prefs prefs = host.getPrefs();
        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 20));
        panel.setPadding(Ui.dp(ctx, 18), Ui.dp(ctx, 20), Ui.dp(ctx, 18), Ui.dp(ctx, 16));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 440), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(panelW, FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(title, 18f);
        title.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        title.setPadding(Ui.dp(ctx, 12), 0, Ui.dp(ctx, 12), Ui.dp(ctx, 10));
        title.setText(I18n.t("Категории для «", "Categories for \"") + app.label + I18n.t("»", "\""));
        panel.addView(title);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.min(Ui.dp(ctx, 320), Ui.screenHeightPx(ctx) - Ui.dp(ctx, 180))));

        View first = null;
        List<Prefs.CategoryRow> cats = prefs.getCategories();
        for (int i = 0; i < cats.size(); i++) {
            Prefs.CategoryRow c = cats.get(i);
            boolean has = c.packages.contains(app.packageName);
            View r = addSheetRow(ctx, list, i > 0, (has ? "✓  " : "+  ") + c.name, () -> {
                prefs.toggleAppInCategory(c.id, app.packageName);
                host.rebuildAppSections(null);
                host.showOverlay(buildCategoryAssignOverlay(ctx, host, app), null);
            });
            if (first == null) first = r;
        }

        // Quick 1-click CIS presets so users can create rows without typing on TV!
        String[] presets = {
                I18n.t("Кино и сериалы", "Cinema & Shows"),
                I18n.t("ТВ и Спорт", "TV & Sports"),
                I18n.t("Игры", "Games"),
                I18n.t("Детям", "Kids"),
                I18n.t("Утилиты", "Utilities")
        };
        for (String pName : presets) {
            boolean exists = false;
            for (Prefs.CategoryRow c : cats) {
                if (c.name.equalsIgnoreCase(pName)) { exists = true; break; }
            }
            if (!exists) {
                View r = addSheetRow(ctx, list, list.getChildCount() > 0,
                        I18n.t("Создать строку «", "Create row \"") + pName + I18n.t("»", "\""), () -> {
                            String id = prefs.addCategory(pName);
                            prefs.toggleAppInCategory(id, app.packageName);
                            host.rebuildAppSections(null);
                            host.showOverlay(buildCategoryAssignOverlay(ctx, host, app), null);
                        });
                if (first == null) first = r;
            }
        }

        View done = addSheetRow(ctx, list, list.getChildCount() > 0, I18n.t("Готово", "Done"), host::dismissOverlay);
        if (first == null) first = done;
        first.post(first::requestFocus);
        return backdrop;
    }

    private static View buildRenameOverlay(Context ctx, MainActivity host, AppModel app) {
        Prefs prefs = host.getPrefs();
        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 20));
        panel.setPadding(Ui.dp(ctx, 22), Ui.dp(ctx, 20), Ui.dp(ctx, 22), Ui.dp(ctx, 18));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 460), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                panelW, FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(title, 18f);
        title.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        title.setText(I18n.t("Переименовать приложение", "Rename app"));
        panel.addView(title);

        EditText input = new EditText(ctx);
        input.setText(app.label);
        input.setSelection(app.label.length());
        input.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        input.setHintTextColor(Ui.COLOR_TEXT_MUTED);
        input.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(input, 14.5f);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setBackground(Ui.createPanelBackground(ctx, 10));
        input.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 10), Ui.dp(ctx, 12), Ui.dp(ctx, 10));
        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        etLp.topMargin = Ui.dp(ctx, 12);
        etLp.bottomMargin = Ui.dp(ctx, 14);
        panel.addView(input, etLp);

        Runnable save = () -> {
            prefs.setCustomAppLabel(app.packageName, input.getText().toString().trim());
            host.dismissOverlay();
            host.reloadApps(app.packageName);
        };

        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
                save.run();
                return true;
            }
            return false;
        });

        addSheetRow(ctx, panel, false, I18n.t("Сохранить название", "Save name"), save);
        addSheetRow(ctx, panel, true, I18n.t("Сбросить к исходному", "Reset to default"), () -> {
            prefs.setCustomAppLabel(app.packageName, "");
            host.dismissOverlay();
            host.reloadApps(app.packageName);
        });
        addSheetRow(ctx, panel, true, I18n.t("Отмена", "Cancel"), host::dismissOverlay);

        input.post(input::requestFocus);
        return backdrop;
    }

    private static View addSheetRow(Context ctx, LinearLayout parent, boolean divider, String label, Runnable action) {
        if (divider) Ui.addHairlineDivider(ctx, parent);
        TextView tv = new TextView(ctx);
        tv.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(tv, 14.5f);
        tv.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_PRIMARY));
        tv.setText(label);
        tv.setFocusable(true);
        tv.setFocusableInTouchMode(true);
        tv.setClickable(true);
        tv.setBackground(Ui.createSheetRowBackground(ctx, 10));
        tv.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 11), Ui.dp(ctx, 14), Ui.dp(ctx, 11));
        tv.setOnClickListener(v -> action.run());

        parent.addView(tv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return tv;
    }
}
