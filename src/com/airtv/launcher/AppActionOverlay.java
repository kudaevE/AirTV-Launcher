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

        int panelW = Math.min(Ui.dp(ctx, 400), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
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
        pkgTv.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 2), Ui.dp(ctx, 12), Ui.dp(ctx, 12));
        pkgTv.setText(app.packageName);
        panel.addView(pkgTv);

        boolean isVpnApp = host.getVpnModule().isVpnApp(host, app.packageName);
        View first;
        if (isVpnApp) {
            boolean vpnOn = host.getVpnModule().isVpnActive();
            first = addSheetRow(ctx, panel, false,
                    vpnOn ? I18n.t("Выключить VPN", "Disconnect VPN") : I18n.t("Включить VPN", "Connect VPN"),
                    () -> {
                        host.dismissOverlay();
                        host.getVpnModule().toggleNow(ctx, host);
                    });
            addSheetRow(ctx, panel, true,
                    I18n.t("Открыть " + app.label + " (серверы)", "Open " + app.label),
                    () -> {
                        host.dismissOverlay();
                        host.getAppRepository().launchApp(ctx, app);
                    });
        } else {
            first = addSheetRow(ctx, panel, false, I18n.t("Открыть", "Open"), () -> {
                host.dismissOverlay();
                host.getAppRepository().launchApp(ctx, app);
            });
        }

        if (isPinned && pinned.size() > 1) {
            addSheetRow(ctx, panel, true, I18n.t("Переместить стрелками  ◀ ▶", "Reorder with  ◀ ▶"), () -> {
                host.dismissOverlay();
                host.startMoveMode(app.packageName);
            });
        }

        addSheetRow(ctx, panel, true,
                isPinned ? I18n.t("Убрать из избранного", "Unpin from Favorites")
                        : I18n.t("Закрепить в избранном", "Pin to Favorites"),
                () -> {
                    prefs.togglePinned(app.packageName);
                    host.dismissOverlay();
                    host.rebuildAppSections(app.packageName);
                });

        addSheetRow(ctx, panel, true, I18n.t("Переименовать", "Rename"), () ->
                host.showOverlay(buildRenameOverlay(ctx, host, app), null));

        addSheetRow(ctx, panel, true, I18n.t("Скрыть", "Hide"), () -> {
            prefs.setHidden(app.packageName, true);
            host.dismissOverlay();
            host.rebuildAppSections(null);
        });

        addSheetRow(ctx, panel, true, I18n.t("О приложении (Остановить / Кэш)", "App info (Force stop / Cache)"), () -> {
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

        addSheetRow(ctx, panel, true, I18n.t("Удалить", "Uninstall"), () -> {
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
