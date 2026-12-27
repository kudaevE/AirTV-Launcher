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
        long appHeapMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024L * 1024L);

        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 18));
        panel.setPadding(Ui.dp(ctx, 24), Ui.dp(ctx, 20), Ui.dp(ctx, 24), Ui.dp(ctx, 20));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 500), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                panelW, FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        title.setTextSize(19f);
        title.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        title.setText("Память и система");
        panel.addView(title);

        TextView stats = new TextView(ctx);
        stats.setTypeface(Ui.FONT_REGULAR);
        stats.setTextSize(13.5f);
        stats.setFontFeatureSettings("tnum");
        stats.setTextColor(Ui.COLOR_TEXT_SECONDARY);
        stats.setText("Свободно " + availMb + " из " + totalMb + " МБ  ·  AirTV ~" + Math.max(1, appHeapMb) + " МБ");
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = Ui.dp(ctx, 6);
        panel.addView(stats, stLp);

        FrameLayout barTrack = new FrameLayout(ctx);
        GradientDrawable trackBg = new GradientDrawable();
        trackBg.setCornerRadius(Ui.dpf(ctx, 3));
        trackBg.setColor(0x1EFFFFFF);
        barTrack.setBackground(trackBg);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(ctx, 6));
        barLp.topMargin = Ui.dp(ctx, 10);
        barLp.bottomMargin = Ui.dp(ctx, 16);
        panel.addView(barTrack, barLp);

        View barFill = new View(ctx);
        GradientDrawable fillBg = new GradientDrawable();
        fillBg.setCornerRadius(Ui.dpf(ctx, 3));
        float ratio = totalMb > 0 ? Math.min(1f, (float) usedMb / totalMb) : 0.5f;
        fillBg.setColor(ratio > 0.85f ? Ui.COLOR_ACCENT_AMBER : Ui.COLOR_TEXT_PRIMARY);
        barFill.setBackground(fillBg);
        int innerBarW = Math.max(Ui.dp(ctx, 120), panelW - Ui.dp(ctx, 48));
        barTrack.addView(barFill, new FrameLayout.LayoutParams(
                Math.max(Ui.dp(ctx, 12), Math.round(innerBarW * ratio)),
                FrameLayout.LayoutParams.MATCH_PARENT));

        View first = addBtn(ctx, panel, "Очистить кэш AirTV", "Сжимает память без скрытия иконок", () -> {
            host.cleanCacheSafely();
            System.gc();
            refreshRam();
            Toast.makeText(ctx, "Кэш AirTV очищен", Toast.LENGTH_SHORT).show();
            host.dismissOverlay();
        });

        addBtn(ctx, panel, "Настройки Android TV", "Системные параметры телевизора", () -> {
            host.dismissOverlay();
            launchSettingsAction(ctx, Settings.ACTION_SETTINGS);
        });

        addBtn(ctx, panel, "Сеть и Wi-Fi", "Подключение и IP-адрес", () -> {
            host.dismissOverlay();
            launchSettingsAction(ctx, Settings.ACTION_WIFI_SETTINGS);
        });

        addBtn(ctx, panel, "Приложения системы", "Остановка фоновых приложений", () -> {
            host.dismissOverlay();
            launchSettingsAction(ctx, Settings.ACTION_APPLICATION_SETTINGS);
        });

        addBtn(ctx, panel, "Лаунчер по умолчанию", "Системный выбор домашнего экрана", () -> {
            host.dismissOverlay();
            launchSettingsAction(ctx, Settings.ACTION_HOME_SETTINGS);
        });

        first.post(first::requestFocus);
        return backdrop;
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

    private View addBtn(Context ctx, LinearLayout parent, String title, String sub, Runnable action) {
        if (parent.getChildCount() > 3) Ui.addHairlineDivider(ctx, parent);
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
