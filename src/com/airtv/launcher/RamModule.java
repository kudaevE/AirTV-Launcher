package com.airtv.launcher;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Quiet editorial RAM readout + System shortcuts overlay for 1 GB RAM TVs.
 */
public final class RamModule implements ModuleRegistry.TopModule {

    private TextView textView;
    private Ui.GlyphView iconView;
    private Context uiCtx;
    private boolean focused;
    private boolean lowRam;

    @Override
    public String getId() {
        return "ram";
    }

    @Override
    public boolean isEnabled(Prefs prefs) {
        return prefs.isShowRam();
    }

    @Override
    public View createView(Context ctx, MainActivity host) {
        this.uiCtx = ctx;
        LinearLayout item = new LinearLayout(ctx);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setFocusable(true);
        item.setFocusableInTouchMode(true);
        item.setClickable(true);
        item.setPadding(Ui.dp(ctx, 11), Ui.dp(ctx, 7), Ui.dp(ctx, 12), Ui.dp(ctx, 7));
        item.setBackground(Ui.createQuietRailBackground(ctx));

        Ui.GlyphView icon = new Ui.GlyphView(ctx, Ui.GlyphView.ICON_RAM, Ui.COLOR_TEXT_MUTED);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(ctx, 16), Ui.dp(ctx, 16));
        ilp.rightMargin = Ui.dp(ctx, 6);
        item.addView(icon, ilp);

        TextView tv = new TextView(ctx);
        tv.setTypeface(Ui.FONT_REGULAR);
        tv.setTextSize(13f);
        tv.setFontFeatureSettings("tnum");
        tv.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_SECONDARY));
        tv.setDuplicateParentStateEnabled(true);
        tv.setSingleLine(true);
        item.addView(tv);

        item.setOnFocusChangeListener((v, hasFocus) -> {
            focused = hasFocus;
            Ui.animateFocusScale(v, hasFocus, 1.04f);
            updateIconTint();
        });
        item.setOnClickListener(v -> host.showOverlay(buildSystemOverlay(ctx, host), item));

        this.iconView = icon;
        this.textView = tv;
        refreshRam();
        return item;
    }

    @Override
    public void onStart(MainActivity host) {
        refreshRam();
    }

    @Override
    public void onResume(MainActivity host) {
        refreshRam();
    }

    @Override
    public void onStop(MainActivity host) {}

    private void updateIconTint() {
        if (iconView == null) return;
        int tint = focused ? Ui.COLOR_TEXT_ON_LIGHT
                : (lowRam ? Ui.COLOR_ACCENT_AMBER : Ui.COLOR_TEXT_MUTED);
        iconView.setTint(tint);
    }

    public void refreshRam() {
        if (uiCtx == null || textView == null) return;
        ActivityManager.MemoryInfo mi = readMemoryInfo(uiCtx);
        if (mi == null) return;
        long availMb = mi.availMem / (1024L * 1024L);
        textView.setText(availMb + " МБ");
        lowRam = mi.lowMemory || availMb < 160;
        updateIconTint();
    }

    private ActivityManager.MemoryInfo readMemoryInfo(Context ctx) {
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return null;
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            return mi;
        } catch (Exception e) {
            return null;
        }
    }

    private View buildSystemOverlay(Context ctx, MainActivity host) {
        ActivityManager.MemoryInfo mi = readMemoryInfo(ctx);
        long totalMb = mi != null ? mi.totalMem / (1024L * 1024L) : 0;
        long availMb = mi != null ? mi.availMem / (1024L * 1024L) : 0;
        long usedMb = Math.max(0, totalMb - availMb);
        long appPssMb = readOwnPssMb(ctx);

        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 18));
        panel.setPadding(Ui.dp(ctx, 24), Ui.dp(ctx, 20), Ui.dp(ctx, 24), Ui.dp(ctx, 20));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 510), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        int panelH = Math.min(Ui.dp(ctx, 470), Ui.screenHeightPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(panelW, panelH);
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(title, 19f);
        title.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        title.setText(I18n.t("Память, Bluetooth и питание", "Memory, Bluetooth & power"));
        panel.addView(title);

        TextView stats = new TextView(ctx);
        stats.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(stats, 13f);
        stats.setFontFeatureSettings("tnum");
        stats.setTextColor(Ui.COLOR_TEXT_SECONDARY);
        stats.setText(I18n.t("Свободно ", "Free ") + availMb + I18n.t(" из ", " / ") + totalMb
                + I18n.t(" МБ  ·  AirTV PSS ", " MB  ·  AirTV PSS ") + Math.max(1, appPssMb) + I18n.t(" МБ", " MB"));
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = Ui.dp(ctx, 5);
        panel.addView(stats, stLp);

        FrameLayout barTrack = new FrameLayout(ctx);
        GradientDrawable trackBg = new GradientDrawable();
        trackBg.setCornerRadius(Ui.dpf(ctx, 3));
        trackBg.setColor(0x1EFFFFFF);
        barTrack.setBackground(trackBg);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(ctx, 6));
        barLp.topMargin = Ui.dp(ctx, 9);
        barLp.bottomMargin = Ui.dp(ctx, 14);
        panel.addView(barTrack, barLp);

        View barFill = new View(ctx);
        GradientDrawable fillBg = new GradientDrawable();
        fillBg.setCornerRadius(Ui.dpf(ctx, 3));
        float ratio = totalMb > 0 ? Math.min(1f, (float) usedMb / totalMb) : 0.5f;
        fillBg.setColor(ratio > 0.85f ? Ui.COLOR_ACCENT_AMBER : Ui.COLOR_ACCENT);
        barFill.setBackground(fillBg);
        int innerBarW = Math.max(Ui.dp(ctx, 120), panelW - Ui.dp(ctx, 48));
        barTrack.addView(barFill, new FrameLayout.LayoutParams(
                Math.max(Ui.dp(ctx, 12), Math.round(innerBarW * ratio)),
                FrameLayout.LayoutParams.MATCH_PARENT));

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        View first = addBtn(ctx, list, false,
                I18n.t("Bluetooth (наушники и геймпады)", "Bluetooth (headphones & gamepads)"),
                I18n.t("Быстрое подключение аксессуаров", "Quickly pair or connect devices"), () -> {
                    host.dismissOverlay();
                    launchSettingsAction(ctx, Settings.ACTION_BLUETOOTH_SETTINGS);
                });

        addBtn(ctx, list, true,
                I18n.t("Сеть и Wi-Fi", "Network & Wi-Fi"),
                I18n.t("Подключение и IP-адрес ТВ", "Wi-Fi networks & IP address"), () -> {
                    host.dismissOverlay();
                    launchSettingsAction(ctx, Settings.ACTION_WIFI_SETTINGS);
                });

        addBtn(ctx, list, true,
                I18n.t("Освободить ОЗУ (фоновые приложения)", "Free RAM (background apps)"),
                I18n.t("Закрывает кэшированный фон, не трогая AirTV и VPN", "Trims cached background apps safely"), () -> {
                    int killed = trimBackgroundProcesses(ctx, host);
                    host.cleanCacheSafely();
                    System.gc();
                    refreshRam();
                    Toast.makeText(ctx, I18n.t("ОЗУ освобождена (обработано: ", "RAM freed (trimmed: ") + killed + ")",
                            Toast.LENGTH_SHORT).show();
                    host.dismissOverlay();
                });

        addBtn(ctx, list, true,
                I18n.t("Очистить кэш AirTV", "Clean AirTV cache"),
                I18n.t("Сжимает память без скрытия иконок", "Trim RAM without hiding icons"), () -> {
                    host.cleanCacheSafely();
                    System.gc();
                    refreshRam();
                    Toast.makeText(ctx, I18n.t("Кэш AirTV очищен", "AirTV cache cleaned"), Toast.LENGTH_SHORT).show();
                    host.dismissOverlay();
                });

        addBtn(ctx, list, true,
                I18n.t("Ночные часы (OLED сейчас)", "OLED night clock now"),
                I18n.t("Включить тёмный скринсейвер", "Start OLED burn-in-safe screensaver"), () -> {
                    host.dismissOverlay();
                    host.showIdleClockNow();
                });

        addBtn(ctx, list, true,
                I18n.t("Режим сна", "Sleep TV"),
                I18n.t("Погасить экран через локальный ADB", "Put TV to sleep via Local ADB"), () -> {
                    host.dismissOverlay();
                    LocalAdb.runPowerCommandAsync(ctx, "input keyevent 223",
                            I18n.t("Экран выключен", "TV sleeping"),
                            res -> { if (!res.ok) Toast.makeText(ctx, res.message, Toast.LENGTH_LONG).show(); });
                });

        addBtn(ctx, list, true,
                I18n.t("Перезагрузить телевизор", "Reboot TV"),
                I18n.t("Полезно, если приставка подтормаживает", "Clean restart via Local ADB"), () -> {
                    Toast.makeText(ctx, I18n.t("Перезагружаем...", "Rebooting..."), Toast.LENGTH_SHORT).show();
                    LocalAdb.runPowerCommandAsync(ctx, "reboot",
                            I18n.t("Перезагрузка...", "Rebooting..."),
                            res -> { if (!res.ok) Toast.makeText(ctx, res.message, Toast.LENGTH_LONG).show(); });
                });

        addBtn(ctx, list, true,
                I18n.t("Настройки Android TV", "Android TV Settings"),
                I18n.t("Системные параметры телевизора", "Full system settings"), () -> {
                    host.dismissOverlay();
                    launchSettingsAction(ctx, Settings.ACTION_SETTINGS);
                });

        addBtn(ctx, list, true,
                I18n.t("Приложения системы", "System apps"),
                I18n.t("Остановка фоновых приложений", "Manage / force-stop apps"), () -> {
                    host.dismissOverlay();
                    launchSettingsAction(ctx, Settings.ACTION_APPLICATION_SETTINGS);
                });

        first.post(first::requestFocus);
        return backdrop;
    }

    public static void openBluetoothSettings(Context ctx) {
        try {
            Intent i = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Exception e) {
            try {
                Intent fallback = new Intent(Settings.ACTION_SETTINGS);
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(fallback);
            } catch (Exception ignored) {}
        }
    }

    private long readOwnPssMb(Context ctx) {
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                android.os.Debug.MemoryInfo[] infos = am.getProcessMemoryInfo(new int[]{android.os.Process.myPid()});
                if (infos != null && infos.length > 0) {
                    return Math.max(1L, infos[0].getTotalPss() / 1024L);
                }
            }
        } catch (Exception ignored) {}
        return Math.max(1L, (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024L * 1024L));
    }

    private int trimBackgroundProcesses(Context ctx, MainActivity host) {
        int count = 0;
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return 0;
            String selfPkg = ctx.getPackageName();
            String vpnPkg = host.getVpnModule().resolveVpnPackage(host);
            for (AppModel app : host.getAppRepository().getCachedApps()) {
                if (app.packageName.equals(selfPkg) || app.packageName.equals(vpnPkg)) continue;
                try {
                    am.killBackgroundProcesses(app.packageName);
                    count++;
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        return count;
    }

    private void launchSettingsAction(Context ctx, String action) {
        try {
            Intent i = new Intent(action);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Exception e) {
            try {
                Intent fallback = new Intent(Settings.ACTION_SETTINGS);
                fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(fallback);
            } catch (Exception ignored) {}
        }
    }

    private View addBtn(Context ctx, LinearLayout parent, boolean divider, String title, String sub, Runnable action) {
        if (divider) Ui.addHairlineDivider(ctx, parent);
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);
        row.setClickable(true);
        row.setBackground(Ui.createSheetRowBackground(ctx, 10));
        row.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 10), Ui.dp(ctx, 14), Ui.dp(ctx, 10));

        TextView t = new TextView(ctx);
        t.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(t, 14.5f);
        t.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_PRIMARY));
        t.setDuplicateParentStateEnabled(true);
        t.setText(title);
        row.addView(t);

        TextView s = new TextView(ctx);
        s.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(s, 12f);
        s.setTextColor(Ui.createInvertedSubtextColors());
        s.setDuplicateParentStateEnabled(true);
        s.setText(sub);
        row.addView(s);

        row.setOnClickListener(v -> action.run());
        parent.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return row;
    }
}
