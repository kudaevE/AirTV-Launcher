package com.airtv.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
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

import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Apple Weather-inspired obsidian forecast sheet with proportional min-max temperature range bars
 * and unified borderless city picker.
 */
public final class WeatherOverlay {

    public interface CitySelectedCallback {
        void onCityChosen(WeatherService.CityResult city);
    }

    private WeatherOverlay() {}

    public static View build(Context ctx, MainActivity host, WeatherService service,
                             WeatherService.WeatherData data, WeatherService.WeatherCallback onUpdated) {
        Prefs prefs = host.getPrefs();
        boolean f = prefs.isWeatherFahrenheit();

        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 20));
        panel.setPadding(Ui.dp(ctx, 28), Ui.dp(ctx, 24), Ui.dp(ctx, 28), Ui.dp(ctx, 22));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 560), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(
                panelW, FrameLayout.LayoutParams.WRAP_CONTENT);
        panelLp.gravity = Gravity.CENTER;
        backdrop.addView(panel, panelLp);

        // Header: current city + big Manrope temperature
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        panel.addView(header);

        Ui.GlyphView bigIcon = new Ui.GlyphView(ctx,
                data != null ? WeatherService.iconForWmoCode(data.code) : Ui.GlyphView.ICON_PARTLY_CLOUDY,
                Ui.COLOR_TEXT_PRIMARY);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 42), Ui.dp(ctx, 42));
        iconLp.rightMargin = Ui.dp(ctx, 16);
        header.addView(bigIcon, iconLp);

        LinearLayout titleCol = new LinearLayout(ctx);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        header.addView(titleCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView cityTv = new TextView(ctx);
        cityTv.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(cityTv, 21f);
        cityTv.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        cityTv.setText(data != null ? data.city : I18n.t("Погода", "Weather"));
        titleCol.addView(cityTv);

        TextView descTv = new TextView(ctx);
        descTv.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(descTv, 13f);
        descTv.setTextColor(Ui.COLOR_TEXT_SECONDARY);
        if (data != null) {
            int feels = WeatherService.formatTemp(data.feelsLikeC, f);
            descTv.setText(WeatherService.descriptionForWmoCode(data.code)
                    + "  ·  " + I18n.t("Ощущается ", "Feels ") + signTemp(feels) + WeatherService.tempUnit(f)
                    + "  ·  " + data.windKmh + I18n.t(" км/ч", " km/h") + "  ·  " + data.humidity + "%");
        } else {
            descTv.setText(I18n.t("Выберите город ниже", "Choose a city below"));
        }
        titleCol.addView(descTv);

        if (data != null) {
            TextView tempTv = new TextView(ctx);
            tempTv.setTypeface(Ui.FONT_THIN);
            Ui.setTextSizeU(tempTv, 46f);
            tempTv.setFontFeatureSettings("tnum");
            tempTv.setTextColor(Ui.COLOR_TEXT_PRIMARY);
            tempTv.setText(signTemp(WeatherService.formatTemp(data.tempC, f)) + "°");
            header.addView(tempTv);
        }

        // Hourly forecast strip for next 18 hours
        if (data != null && data.hours != null && !data.hours.isEmpty()) {
            LinearLayout hourRow = new LinearLayout(ctx);
            hourRow.setOrientation(LinearLayout.HORIZONTAL);
            hourRow.setGravity(Gravity.CENTER_VERTICAL);
            hourRow.setBackground(Ui.createPanelBackground(ctx, 12));
            hourRow.setPadding(Ui.dp(ctx, 8), Ui.dp(ctx, 9), Ui.dp(ctx, 8), Ui.dp(ctx, 9));
            LinearLayout.LayoutParams hrLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            hrLp.topMargin = Ui.dp(ctx, 14);
            panel.addView(hourRow, hrLp);

            for (WeatherService.HourForecast hf : data.hours) {
                LinearLayout col = new LinearLayout(ctx);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setGravity(Gravity.CENTER_HORIZONTAL);
                hourRow.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                TextView hTv = new TextView(ctx);
                hTv.setTypeface(Ui.FONT_REGULAR);
                Ui.setTextSizeU(hTv, 11f);
                hTv.setGravity(Gravity.CENTER);
                hTv.setFontFeatureSettings("tnum");
                hTv.setTextColor(Ui.COLOR_TEXT_MUTED);
                hTv.setText(hf.hourLabel);
                col.addView(hTv, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

                Ui.GlyphView hIc = new Ui.GlyphView(ctx, WeatherService.iconForWmoCode(hf.code), Ui.COLOR_TEXT_SECONDARY);
                LinearLayout.LayoutParams hiLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 19), Ui.dp(ctx, 19));
                hiLp.topMargin = Ui.dp(ctx, 4);
                hiLp.bottomMargin = Ui.dp(ctx, 4);
                col.addView(hIc, hiLp);

                TextView tTv = new TextView(ctx);
                tTv.setTypeface(Ui.FONT_MEDIUM);
                Ui.setTextSizeU(tTv, 12.8f);
                tTv.setGravity(Gravity.CENTER);
                tTv.setFontFeatureSettings("tnum");
                tTv.setTextColor(Ui.COLOR_TEXT_PRIMARY);
                tTv.setText(signTemp(WeatherService.formatTemp(hf.tempC, f)) + "°");
                col.addView(tTv, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            }
        }

        // Apple Weather-style borderless 5-day forecast with proportional temperature range bars
        if (data != null && data.days != null && !data.days.isEmpty()) {
            int globalMin = Integer.MAX_VALUE;
            int globalMax = Integer.MIN_VALUE;
            for (WeatherService.DayForecast d : data.days) {
                if (d.minTempC < globalMin) globalMin = d.minTempC;
                if (d.maxTempC > globalMax) globalMax = d.maxTempC;
            }
            if (globalMax <= globalMin) globalMax = globalMin + 1;

            LinearLayout daysCol = new LinearLayout(ctx);
            daysCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams dcLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            dcLp.topMargin = Ui.dp(ctx, 12);
            dcLp.bottomMargin = Ui.dp(ctx, 14);
            panel.addView(daysCol, dcLp);

            for (int i = 0; i < data.days.size(); i++) {
                if (i > 0) Ui.addHairlineDivider(ctx, daysCol);
                WeatherService.DayForecast df = data.days.get(i);

                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Ui.dp(ctx, 4), Ui.dp(ctx, 9), Ui.dp(ctx, 4), Ui.dp(ctx, 9));
                daysCol.addView(row, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

                TextView dayName = new TextView(ctx);
                dayName.setTypeface(i == 0 ? Ui.FONT_MEDIUM : Ui.FONT_REGULAR);
                Ui.setTextSizeU(dayName, 14f);
                dayName.setTextColor(i == 0 ? Ui.COLOR_TEXT_PRIMARY : Ui.COLOR_TEXT_SECONDARY);
                dayName.setText(formatDayLabel(df.dateIso, i));
                row.addView(dayName, new LinearLayout.LayoutParams(Ui.dp(ctx, 96), LinearLayout.LayoutParams.WRAP_CONTENT));

                Ui.GlyphView dIcon = new Ui.GlyphView(ctx, WeatherService.iconForWmoCode(df.code), Ui.COLOR_TEXT_PRIMARY);
                LinearLayout.LayoutParams diLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 22), Ui.dp(ctx, 22));
                diLp.rightMargin = Ui.dp(ctx, 18);
                row.addView(dIcon, diLp);

                int lo = WeatherService.formatTemp(df.minTempC, f);
                int hi = WeatherService.formatTemp(df.maxTempC, f);

                TextView minTv = new TextView(ctx);
                minTv.setTypeface(Ui.FONT_REGULAR);
                Ui.setTextSizeU(minTv, 13.5f);
                minTv.setFontFeatureSettings("tnum");
                minTv.setGravity(Gravity.END);
                minTv.setTextColor(Ui.COLOR_TEXT_MUTED);
                minTv.setText(signTemp(lo) + "°");
                row.addView(minTv, new LinearLayout.LayoutParams(Ui.dp(ctx, 44), LinearLayout.LayoutParams.WRAP_CONTENT));

                float startFrac = (float) (df.minTempC - globalMin) / (globalMax - globalMin);
                float endFrac = (float) (df.maxTempC - globalMin) / (globalMax - globalMin);
                TempRangeBar bar = new TempRangeBar(ctx, startFrac, endFrac);
                LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(0, Ui.dp(ctx, 6), 1f);
                barLp.leftMargin = Ui.dp(ctx, 12);
                barLp.rightMargin = Ui.dp(ctx, 12);
                row.addView(bar, barLp);

                TextView maxTv = new TextView(ctx);
                maxTv.setTypeface(Ui.FONT_MEDIUM);
                Ui.setTextSizeU(maxTv, 13.5f);
                maxTv.setFontFeatureSettings("tnum");
                maxTv.setGravity(Gravity.END);
                maxTv.setTextColor(Ui.COLOR_TEXT_PRIMARY);
                maxTv.setText(signTemp(hi) + "°");
                row.addView(maxTv, new LinearLayout.LayoutParams(Ui.dp(ctx, 44), LinearLayout.LayoutParams.WRAP_CONTENT));
            }
        }

        // Clean horizontal action bar
        LinearLayout actions = new LinearLayout(ctx);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        panel.addView(actions, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        View firstFocus = addActionButton(ctx, actions, I18n.t("Сменить город", "Change city"), true, () ->
                host.showOverlay(buildCityPicker(ctx, host, service, c -> {
                    prefs.setWeatherLocation(c.name, c.lat, c.lon);
                    host.dismissOverlay();
                    service.fetchIfStale(true, onUpdated);
                }), null));

        addActionButton(ctx, actions, I18n.t("Обновить", "Refresh"), false, () ->
                service.fetchIfStale(true, updated -> {
                    onUpdated.onResult(updated);
                    host.dismissOverlay();
                }));

        addActionButton(ctx, actions, f ? "°F" : "°C", false, () -> {
            prefs.setWeatherFahrenheit(!f);
            if (data != null) onUpdated.onResult(data);
            host.showOverlay(build(ctx, host, service, data, onUpdated), null);
        });

        addActionButton(ctx, actions, I18n.t("Закрыть", "Close"), false, host::dismissOverlay);

        firstFocus.post(firstFocus::requestFocus);
        return backdrop;
    }

    /**
     * Reusable unified borderless city search + preset list (used by both Weather and Setup Wizard).
     */
    public static View buildCityPicker(Context ctx, MainActivity host, WeatherService service,
                                       CitySelectedCallback onPicked) {
        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 20));
        panel.setPadding(Ui.dp(ctx, 24), Ui.dp(ctx, 20), Ui.dp(ctx, 24), Ui.dp(ctx, 20));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 540), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams panelLp = new FrameLayout.LayoutParams(panelW, Ui.dp(ctx, 420));
        panelLp.gravity = Gravity.CENTER;
        backdrop.addView(panel, panelLp);

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(title, 19f);
        title.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        title.setText(I18n.t("Поиск города", "Select city"));
        panel.addView(title);

        LinearLayout searchRow = new LinearLayout(ctx);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        srLp.topMargin = Ui.dp(ctx, 12);
        srLp.bottomMargin = Ui.dp(ctx, 10);
        panel.addView(searchRow, srLp);

        EditText searchInput = new EditText(ctx);
        searchInput.setHint(I18n.t("Введите любой город...", "Enter city name..."));
        searchInput.setHintTextColor(Ui.COLOR_TEXT_MUTED);
        searchInput.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        searchInput.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(searchInput, 14f);
        searchInput.setSingleLine(true);
        searchInput.setInputType(InputType.TYPE_CLASS_TEXT);
        searchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchInput.setBackground(Ui.createPanelBackground(ctx, 10));
        searchInput.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 9), Ui.dp(ctx, 12), Ui.dp(ctx, 9));
        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        etLp.rightMargin = Ui.dp(ctx, 8);
        searchRow.addView(searchInput, etLp);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);

        Runnable runSearch = () -> {
            String q = searchInput.getText().toString().trim();
            if (q.length() < 2) return;
            service.searchCity(q, results -> {
                if (results.isEmpty()) {
                    Toast.makeText(ctx, I18n.t("Город не найден", "City not found"), Toast.LENGTH_SHORT).show();
                    return;
                }
                populateCityList(ctx, list, results, onPicked);
            });
        };

        addActionButton(ctx, searchRow, I18n.t("Найти", "Search"), false, runSearch);
        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
                runSearch.run();
                return true;
            }
            return false;
        });

        panel.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // 1-click IP auto-detect row right above presets (zero typing needed!)
        View autoRow = makeSheetCityRow(ctx,
                I18n.t("Определить город по IP автоматически", "Auto-detect city by IP"),
                I18n.t("1 клик", "1-click"), () -> {
                    Toast.makeText(ctx, I18n.t("Определяем город...", "Detecting location..."),
                            Toast.LENGTH_SHORT).show();
                    service.detectCityAsync(results -> {
                        if (results == null || results.isEmpty()) {
                            Toast.makeText(ctx, I18n.t("Не удалось определить по IP", "Auto-detect failed"),
                                    Toast.LENGTH_SHORT).show();
                        } else {
                            onPicked.onCityChosen(results.get(0));
                        }
                    });
                });
        list.addView(autoRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        Ui.addHairlineDivider(ctx, list);

        WeatherService.CityResult[] presets = WeatherService.getPresetCities();
        for (int i = 0; i < presets.length; i++) {
            if (i > 0) Ui.addHairlineDivider(ctx, list);
            WeatherService.CityResult c = presets[i];
            View row = makeSheetCityRow(ctx, c.name, c.subtitle, () -> onPicked.onCityChosen(c));
            list.addView(row, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        autoRow.post(autoRow::requestFocus);
        return backdrop;
    }

    private static void populateCityList(Context ctx, LinearLayout list, List<WeatherService.CityResult> cities,
                                         CitySelectedCallback listener) {
        list.removeAllViews();
        for (int i = 0; i < cities.size(); i++) {
            if (i > 0) Ui.addHairlineDivider(ctx, list);
            WeatherService.CityResult c = cities.get(i);
            View row = makeSheetCityRow(ctx, c.name, c.subtitle, () -> listener.onCityChosen(c));
            list.addView(row, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        if (list.getChildCount() > 0) list.getChildAt(0).requestFocus();
    }

    private static View makeSheetCityRow(Context ctx, String title, String subtitle, Runnable action) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);
        row.setClickable(true);
        row.setBackground(Ui.createSheetRowBackground(ctx, 10));
        row.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 11), Ui.dp(ctx, 14), Ui.dp(ctx, 11));

        TextView t = new TextView(ctx);
        t.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(t, 14.5f);
        t.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_PRIMARY));
        t.setDuplicateParentStateEnabled(true);
        t.setText(title);
        row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView s = new TextView(ctx);
            s.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(s, 12.5f);
            s.setTextColor(Ui.createInvertedSubtextColors());
            s.setDuplicateParentStateEnabled(true);
            s.setText(subtitle);
            row.addView(s);
        }
        row.setOnClickListener(v -> action.run());
        return row;
    }

    private static View addActionButton(Context ctx, LinearLayout parent, String label,
                                        boolean first, Runnable action) {
        TextView btn = new TextView(ctx);
        btn.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(btn, 13.5f);
        btn.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_PRIMARY));
        btn.setGravity(Gravity.CENTER);
        btn.setText(label);
        btn.setFocusable(true);
        btn.setFocusableInTouchMode(true);
        btn.setClickable(true);
        btn.setBackground(Ui.createActionButtonBackground(ctx));
        btn.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 9), Ui.dp(ctx, 16), Ui.dp(ctx, 9));
        btn.setOnClickListener(v -> action.run());

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        if (!first && parent.getChildCount() > 0) lp.leftMargin = Ui.dp(ctx, 8);
        parent.addView(btn, lp);
        return btn;
    }

    private static String signTemp(int t) {
        return (t > 0 ? "+" : "") + t;
    }

    private static String formatDayLabel(String isoDate, int index) {
        if (index == 0) return I18n.t("Сегодня", "Today");
        if (index == 1) return I18n.t("Завтра", "Tomorrow");
        try {
            Date d = new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(isoDate);
            if (d != null) {
                String day = new SimpleDateFormat("EEE", I18n.locale()).format(d);
                return day.substring(0, 1).toUpperCase(I18n.locale()) + day.substring(1);
            }
        } catch (Exception ignored) {}
        return isoDate;
    }

    private static final class TempRangeBar extends View {
        private final float startFrac;
        private final float endFrac;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();

        TempRangeBar(Context ctx, float startFrac, float endFrac) {
            super(ctx);
            this.startFrac = Math.max(0f, Math.min(1f, startFrac));
            this.endFrac = Math.max(this.startFrac + 0.08f, Math.min(1f, endFrac));
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;
            float r = h * 0.5f;

            paint.setShader(null);
            paint.setColor(0x18FFFFFF);
            rect.set(0, 0, w, h);
            c.drawRoundRect(rect, r, r, paint);

            float x1 = w * startFrac;
            float x2 = Math.max(x1 + h, w * endFrac);
            paint.setShader(new LinearGradient(x1, 0, x2, 0,
                    0xFF60A5FA, 0xFFF5F5F7, Shader.TileMode.CLAMP));
            rect.set(x1, 0, x2, h);
            c.drawRoundRect(rect, r, r, paint);
        }
    }
}
