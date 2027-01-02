package com.airtv.launcher;

import android.content.Context;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Quiet borderless top-bar Weather module (inverts to matte white chip on focus).
 */
public final class WeatherModule implements ModuleRegistry.TopModule {

    private final WeatherService service;
    private WeatherService.WeatherData lastData;
    private Ui.GlyphView iconView;
    private TextView textView;
    private Prefs prefs;
    private MainActivity hostRef;
    private boolean focused;

    public WeatherModule(WeatherService service) {
        this.service = service;
    }

    @Override
    public String getId() {
        return "weather";
    }

    @Override
    public boolean isEnabled(Prefs prefs) {
        return prefs.isShowWeather();
    }

    @Override
    public View createView(Context ctx, MainActivity host) {
        this.prefs = host.getPrefs();
        this.hostRef = host;
        LinearLayout item = new LinearLayout(ctx);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setFocusable(true);
        item.setFocusableInTouchMode(true);
        item.setClickable(true);
        item.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 7), Ui.dp(ctx, 13), Ui.dp(ctx, 7));
        item.setBackground(Ui.createQuietRailBackground(ctx));

        Ui.GlyphView icon = new Ui.GlyphView(ctx, Ui.GlyphView.ICON_PARTLY_CLOUDY, Ui.COLOR_TEXT_SECONDARY);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 18), Ui.dp(ctx, 18));
        iconLp.rightMargin = Ui.dp(ctx, 7);
        item.addView(icon, iconLp);

        TextView label = new TextView(ctx);
        label.setTypeface(Ui.FONT_MEDIUM);
        label.setTextSize(13.5f);
        label.setFontFeatureSettings("tnum");
        label.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_SECONDARY));
        label.setDuplicateParentStateEnabled(true);
        label.setSingleLine(true);
        label.setText(I18n.t("Погода", "Weather"));
        item.addView(label);

        item.setOnFocusChangeListener((v, hasFocus) -> {
            focused = hasFocus;
            Ui.animateFocusScale(v, hasFocus, 1.04f);
            updateTint();
        });
        item.setOnClickListener(v -> host.showOverlay(
                WeatherOverlay.build(ctx, host, service, lastData, this::applyData), item));
        item.setOnLongClickListener(v -> {
            Toast.makeText(ctx, I18n.t("Обновляем погоду...", "Refreshing weather..."), Toast.LENGTH_SHORT).show();
            refresh(true);
            return true;
        });
        item.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_MENU && event.getAction() == KeyEvent.ACTION_DOWN) {
                refresh(true);
                return true;
            }
            return false;
        });

        this.iconView = icon;
        this.textView = label;

        WeatherService.WeatherData cached = service.getCached();
        if (cached != null) applyData(cached);
        return item;
    }

    @Override
    public void onStart(MainActivity host) {
        refresh(false);
    }

    @Override
    public void onResume(MainActivity host) {
        if (lastData != null) applyData(lastData);
        refresh(false);
    }

    @Override
    public void onStop(MainActivity host) {}

    public void refresh(boolean force) {
        service.fetchIfStale(force, this::applyData);
    }

    public void openOverlay(Context ctx, MainActivity host, View returnFocus) {
        host.showOverlay(WeatherOverlay.build(ctx, host, service, lastData, this::applyData), returnFocus);
    }

    private void updateTint() {
        if (iconView == null) return;
        int code = lastData != null ? lastData.code : 2;
        int tint = focused ? Ui.COLOR_TEXT_ON_LIGHT : Ui.COLOR_TEXT_SECONDARY;
        iconView.setIcon(WeatherService.iconForWmoCode(code), tint);
    }

    private void applyData(WeatherService.WeatherData data) {
        if (data == null) return;
        this.lastData = data;
        updateTint();
        if (textView != null && prefs != null) {
            boolean f = prefs.isWeatherFahrenheit();
            int t = WeatherService.formatTemp(data.tempC, f);
            String sign = t > 0 ? "+" : "";
            String cityShort = data.city.length() > 14 ? data.city.substring(0, 13) + "…" : data.city;
            textView.setText(sign + t + "°  " + cityShort);
        }
        if (hostRef != null) {
            hostRef.updateSeniorWeatherStrip();
        }
    }
}
