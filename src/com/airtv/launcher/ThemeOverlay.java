package com.airtv.launcher;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Live Full-Screen Preview Theme Gallery.
 * Occupies only the bottom cinema dock so the upper ~70% of the TV screen stays unobstructed —
 * focusing any card with ◀ ▶ previews the live snowfall / bokeh / aurora behind the Manrope clock in real time.
 */
public final class ThemeOverlay {

    private ThemeOverlay() {}

    public static View build(Context ctx, MainActivity host) {
        Prefs prefs = host.getPrefs();
        int activeTheme = prefs.getThemeId();

        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x00000000, 0x00000000, 0x66000000, 0xDD000000}));
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout dock = new LinearLayout(ctx);
        dock.setTag("slide_bottom");
        dock.setOrientation(LinearLayout.VERTICAL);
        dock.setClickable(true);
        dock.setClipChildren(false);
        dock.setClipToPadding(false);

        GradientDrawable dockBg = new GradientDrawable();
        dockBg.setShape(GradientDrawable.RECTANGLE);
        dockBg.setCornerRadius(Ui.dpf(ctx, 18));
        dockBg.setColor(0xE80C0D11);
        dockBg.setStroke(Math.max(1, Ui.dp(ctx, 0.9f)), 0x1EFFFFFF);
        dock.setBackground(dockBg);
        dock.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 14), Ui.dp(ctx, 16), Ui.dp(ctx, 14));

        int side = Ui.dp(ctx, prefs.isOverscanSafe() ? 42 : 28);
        FrameLayout.LayoutParams dockLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        dockLp.gravity = Gravity.BOTTOM;
        dockLp.setMargins(side, 0, side, Ui.dp(ctx, prefs.isOverscanSafe() ? 24 : 16));
        backdrop.addView(dock, dockLp);

        // Header row: Theme title + live subtitle on left, quiet remote hints on right
        LinearLayout headerRow = new LinearLayout(ctx);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setPadding(Ui.dp(ctx, 4), 0, Ui.dp(ctx, 4), Ui.dp(ctx, 10));
        dock.addView(headerRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout titleCol = new LinearLayout(ctx);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        headerRow.addView(titleCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView titleTv = new TextView(ctx);
        titleTv.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(titleTv, 16.5f);
        titleTv.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        titleTv.setText(I18n.t("Темы оформления", "Themes & atmosphere"));
        titleCol.addView(titleTv);

        TextView subtitleTv = new TextView(ctx);
        subtitleTv.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(subtitleTv, 12.2f);
        subtitleTv.setTextColor(Ui.COLOR_TEXT_SECONDARY);
        subtitleTv.setText(Prefs.themeName(activeTheme) + "  —  " + Prefs.themeSubtitle(activeTheme));
        titleCol.addView(subtitleTv);

        TextView hintTv = new TextView(ctx);
        hintTv.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(hintTv, 11.8f);
        hintTv.setTextColor(Ui.COLOR_TEXT_MUTED);
        hintTv.setText(I18n.t("◀ ▶ просмотр  ·  OK применить  ·  Назад отмена",
                "◀ ▶ preview  ·  OK apply  ·  Back cancel"));
        headerRow.addView(hintTv);

        // Horizontal swatch gallery
        HorizontalScrollView scroll = new HorizontalScrollView(ctx);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setClipChildren(false);
        scroll.setClipToPadding(false);
        dock.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        row.setPadding(Ui.dp(ctx, 4), Ui.dp(ctx, 6), Ui.dp(ctx, 4), Ui.dp(ctx, 4));
        scroll.addView(row, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT));

        int swatchW = Ui.dp(ctx, 108);
        int swatchH = Ui.dp(ctx, 60);
        int gap = Ui.dp(ctx, 8);

        View initialFocus = null;
        for (int id = 0; id < Prefs.THEME_COUNT; id++) {
            final int themeId = id;
            final boolean isActive = (themeId == activeTheme);

            LinearLayout card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_HORIZONTAL);
            card.setFocusable(true);
            card.setFocusableInTouchMode(true);
            card.setClickable(true);
            card.setClipChildren(false);
            card.setClipToPadding(false);

            ThemeSwatchView swatch = new ThemeSwatchView(ctx, themeId, isActive);
            card.addView(swatch, new LinearLayout.LayoutParams(swatchW, swatchH));

            TextView nameTv = new TextView(ctx);
            nameTv.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(nameTv, 11.5f);
            nameTv.setTextColor(isActive ? Ui.COLOR_TEXT_PRIMARY : Ui.COLOR_TEXT_SECONDARY);
            nameTv.setSingleLine(true);
            nameTv.setGravity(Gravity.CENTER);
            nameTv.setText(shortThemeLabel(themeId));
            LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                    swatchW, LinearLayout.LayoutParams.WRAP_CONTENT);
            nLp.topMargin = Ui.dp(ctx, 6);
            card.addView(nameTv, nLp);

            card.setOnFocusChangeListener((v, hasFocus) -> {
                Ui.animateFocusScale(v, hasFocus, 1.06f);
                swatch.setFocusedState(hasFocus);
                nameTv.setTextColor(hasFocus ? Ui.COLOR_TEXT_PRIMARY
                        : (isActive ? 0xFFD0D4DC : Ui.COLOR_TEXT_SECONDARY));
                if (hasFocus) {
                    Ui.playClick(v, prefs);
                    host.previewBackdrop(themeId);
                    subtitleTv.setText(Prefs.themeName(themeId) + "  —  " + Prefs.themeSubtitle(themeId));
                    int targetX = v.getLeft() - (scroll.getWidth() - v.getWidth()) / 2;
                    scroll.smoothScrollTo(Math.max(0, targetX), 0);
                }
            });

            card.setOnClickListener(v -> {
                prefs.setThemeId(themeId);
                host.commitBackdropPreview();
                Toast.makeText(ctx, I18n.t("Тема: ", "Theme: ") + Prefs.themeName(themeId),
                        Toast.LENGTH_SHORT).show();
                host.dismissOverlay();
            });

            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (id > 0) cLp.leftMargin = gap;
            row.addView(card, cLp);

            if (isActive) initialFocus = card;
        }

        if (initialFocus == null && row.getChildCount() > 0) {
            initialFocus = row.getChildAt(0);
        }
        if (initialFocus != null) {
            final View f = initialFocus;
            f.post(() -> {
                f.requestFocus();
                int targetX = f.getLeft() - (scroll.getWidth() - f.getWidth()) / 2;
                scroll.scrollTo(Math.max(0, targetX), 0);
            });
        }

        return backdrop;
    }

    private static String shortThemeLabel(int id) {
        switch (id) {
            case Prefs.BACKDROP_WINTER_SNOW: return I18n.t("Зимняя ночь", "Winter Snow");
            case Prefs.BACKDROP_FESTIVE_BOKEH: return I18n.t("Новогодний боке", "Festive Bokeh");
            case Prefs.BACKDROP_AURORA: return I18n.t("Сияние", "Aurora");
            case Prefs.BACKDROP_EMBER: return I18n.t("Тёплый камин", "Warm Ember");
            case Prefs.BACKDROP_SPACE: return I18n.t("Звёзды", "Deep Space");
            case Prefs.BACKDROP_PURE_BLACK: return I18n.t("Чистый OLED", "Pure OLED");
            case Prefs.BACKDROP_SILK:
            default: return I18n.t("Чёрный шёлк", "Black Silk");
        }
    }

    /**
     * Handcrafted 16:9 miniature live-styled theme preview card rendered directly on Canvas (0 bitmaps).
     */
    private static final class ThemeSwatchView extends View {
        private final int themeId;
        private final boolean isActive;
        private boolean focused;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final Path clipPath = new Path();
        private final Path wave = new Path();

        ThemeSwatchView(Context ctx, int themeId, boolean isActive) {
            super(ctx);
            this.themeId = themeId;
            this.isActive = isActive;
            setWillNotDraw(false);
            borderPaint.setStyle(Paint.Style.STROKE);
        }

        void setFocusedState(boolean focused) {
            if (this.focused != focused) {
                this.focused = focused;
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;

            float r = Ui.dpf(getContext(), 10);
            float inset = Ui.dpf(getContext(), 1.5f);
            rect.set(inset, inset, w - inset, h - inset);

            clipPath.reset();
            clipPath.addRoundRect(rect, r, r, Path.Direction.CW);
            c.save();
            c.clipPath(clipPath);

            // Pitch black cinema base
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF040507);
            c.drawRect(rect, paint);

            switch (themeId) {
                case Prefs.BACKDROP_WINTER_SNOW:
                    drawSnowSwatch(c, w, h);
                    break;
                case Prefs.BACKDROP_FESTIVE_BOKEH:
                    drawBokehSwatch(c, w, h);
                    break;
                case Prefs.BACKDROP_AURORA:
                    drawAuroraSwatch(c, w, h);
                    break;
                case Prefs.BACKDROP_EMBER:
                    drawEmberSwatch(c, w, h);
                    break;
                case Prefs.BACKDROP_SPACE:
                    drawSpaceSwatch(c, w, h);
                    break;
                case Prefs.BACKDROP_PURE_BLACK:
                    drawPureBlackSwatch(c, w, h);
                    break;
                case Prefs.BACKDROP_SILK:
                default:
                    drawSilkSwatch(c, w, h);
                    break;
            }

            // Subtle active emerald dot in top-right corner
            if (isActive) {
                paint.setShader(null);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Ui.COLOR_ACCENT_GREEN);
                c.drawCircle(w - Ui.dpf(getContext(), 10), Ui.dpf(getContext(), 10), Ui.dpf(getContext(), 3.2f), paint);
            }

            c.restore();

            // Border: crisp matte white when focused, subtle hairline at rest
            borderPaint.setColor(focused ? 0xFFF2F3F5 : 0x26FFFFFF);
            borderPaint.setStrokeWidth(Ui.dpf(getContext(), focused ? 2.1f : 0.9f));
            c.drawRoundRect(rect, r, r, borderPaint);
        }

        private void drawSilkSwatch(Canvas c, float w, float h) {
            paint.setColor(0xFFFFFFFF);
            paint.setShader(new LinearGradient(0, 0, w, h, 0xFF12151C, 0xFF030406, Shader.TileMode.CLAMP));
            c.drawRect(rect, paint);
            paint.setShader(null);

            wave.reset();
            wave.moveTo(0, h * 0.62f);
            wave.cubicTo(w * 0.30f, h * 0.25f, w * 0.68f, h * 0.78f, w, h * 0.36f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Ui.dpf(getContext(), 1.4f));
            paint.setColor(0x55E5E7EB);
            c.drawPath(wave, paint);

            wave.reset();
            wave.moveTo(0, h * 0.76f);
            wave.cubicTo(w * 0.35f, h * 0.45f, w * 0.70f, h * 0.90f, w, h * 0.56f);
            paint.setColor(0x30A1A1AA);
            c.drawPath(wave, paint);
        }

        private void drawSnowSwatch(Canvas c, float w, float h) {
            paint.setColor(0xFFFFFFFF);
            paint.setShader(new LinearGradient(0, 0, 0, h, 0xFF0D1B30, 0xFF04060A, Shader.TileMode.CLAMP));
            c.drawRect(rect, paint);

            paint.setShader(new RadialGradient(w * 0.80f, h * 0.20f, w * 0.55f,
                    0x44F4D498, 0x00000000, Shader.TileMode.CLAMP));
            c.drawRect(rect, paint);

            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            float[][] pts = {
                    {0.16f, 0.24f, 1.8f}, {0.34f, 0.54f, 1.3f}, {0.48f, 0.20f, 2.2f},
                    {0.64f, 0.44f, 1.6f}, {0.82f, 0.30f, 2.0f}, {0.26f, 0.76f, 1.5f},
                    {0.56f, 0.72f, 1.2f}, {0.75f, 0.66f, 1.9f}, {0.90f, 0.56f, 1.3f},
                    {0.10f, 0.60f, 1.1f}, {0.42f, 0.40f, 1.0f}
            };
            float sc = Ui.dpf(getContext(), 1f);
            for (float[] p : pts) {
                float fx = w * p[0], fy = h * p[1], fr = p[2] * sc * 1.6f;
                paint.setColor(0xFFFFFFFF);
                paint.setShader(new RadialGradient(fx, fy, fr,
                        new int[]{0xF0F4F8FF, 0x60D8E8FF, 0x00000000},
                        new float[]{0f, 0.42f, 1f}, Shader.TileMode.CLAMP));
                c.drawCircle(fx, fy, fr, paint);
            }
            paint.setShader(null);
        }

        private void drawBokehSwatch(Canvas c, float w, float h) {
            paint.setColor(0xFFFFFFFF);
            paint.setShader(new RadialGradient(w * 0.72f, h * 0.28f, w * 0.65f,
                    0x38D99B44, 0x00000000, Shader.TileMode.CLAMP));
            c.drawRect(rect, paint);

            int[] cols = {0xFFF6D38B, 0xFFEAB354, 0xFF34D399, 0xFFFB923C, 0xFFE2E8F0};
            float[][] orbs = {
                    {0.22f, 0.34f, 0.14f}, {0.44f, 0.56f, 0.17f},
                    {0.62f, 0.28f, 0.15f}, {0.78f, 0.58f, 0.13f},
                    {0.34f, 0.26f, 0.10f}
            };
            for (int i = 0; i < orbs.length; i++) {
                float cx = w * orbs[i][0];
                float cy = h * orbs[i][1];
                float rad = w * orbs[i][2];
                int col = cols[i % cols.length];
                int r = Color.red(col), g = Color.green(col), b = Color.blue(col);
                paint.setColor(0xFFFFFFFF);
                paint.setShader(new RadialGradient(cx, cy, rad,
                        new int[]{Color.argb(65, r, g, b), Color.argb(110, r, g, b), 0x00000000},
                        new float[]{0f, 0.75f, 1f}, Shader.TileMode.CLAMP));
                c.drawCircle(cx, cy, rad, paint);
            }
        }

        private void drawAuroraSwatch(Canvas c, float w, float h) {
            paint.setColor(0xFFFFFFFF);
            paint.setShader(new LinearGradient(0, 0, w, h,
                    new int[]{0xFF062624, 0xFF0A1633, 0xFF040507},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(rect, paint);

            paint.setShader(new LinearGradient(0, h * 0.15f, w, h * 0.65f,
                    new int[]{0x7510B981, 0x6538BDF8, 0x556366F1},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            wave.reset();
            wave.moveTo(0, h * 0.45f);
            wave.cubicTo(w * 0.32f, h * 0.10f, w * 0.66f, h * 0.65f, w, h * 0.22f);
            wave.lineTo(w, h * 0.55f);
            wave.cubicTo(w * 0.66f, h * 0.90f, w * 0.32f, h * 0.38f, 0, h * 0.72f);
            wave.close();
            c.drawPath(wave, paint);
        }

        private void drawEmberSwatch(Canvas c, float w, float h) {
            paint.setColor(0xFFFFFFFF);
            paint.setShader(new LinearGradient(0, h, 0, h * 0.15f,
                    new int[]{0x88B44412, 0x33782A0C, 0x00000000},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(rect, paint);

            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            float sc = Ui.dpf(getContext(), 1f);
            float[][] pts = {
                    {0.20f, 0.72f, 1.8f}, {0.36f, 0.48f, 1.4f}, {0.52f, 0.66f, 2.0f},
                    {0.68f, 0.38f, 1.5f}, {0.80f, 0.62f, 1.7f}, {0.44f, 0.26f, 1.1f}
            };
            for (float[] p : pts) {
                float fx = w * p[0], fy = h * p[1], fr = p[2] * sc * 1.8f;
                paint.setColor(0xFFFFFFFF);
                paint.setShader(new RadialGradient(fx, fy, fr,
                        new int[]{0xF5FED796, 0x70FB923C, 0x00000000},
                        new float[]{0f, 0.42f, 1f}, Shader.TileMode.CLAMP));
                c.drawCircle(fx, fy, fr, paint);
            }
            paint.setShader(null);
        }

        private void drawSpaceSwatch(Canvas c, float w, float h) {
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            float sc = Ui.dpf(getContext(), 1f);
            float[][] stars = {
                    {0.15f, 0.22f, 1.1f}, {0.28f, 0.58f, 0.9f}, {0.42f, 0.30f, 1.3f},
                    {0.62f, 0.68f, 1.0f}, {0.82f, 0.42f, 1.2f}, {0.72f, 0.20f, 0.9f},
                    {0.18f, 0.78f, 1.0f}, {0.52f, 0.52f, 0.8f}
            };
            paint.setColor(0xD8EEF3FF);
            for (float[] s : stars) {
                c.drawCircle(w * s[0], h * s[1], s[2] * sc, paint);
            }
            // Delicate diagonal shooting star
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Ui.dpf(getContext(), 1.3f));
            paint.setColor(0xFFFFFFFF);
            paint.setShader(new LinearGradient(w * 0.82f, h * 0.22f, w * 0.46f, h * 0.48f,
                    0x00FFFFFF, 0xE8F5F8FF, Shader.TileMode.CLAMP));
            c.drawLine(w * 0.82f, h * 0.22f, w * 0.46f, h * 0.48f, paint);
        }

        private void drawPureBlackSwatch(Canvas c, float w, float h) {
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF000000);
            c.drawRect(rect, paint);

            paint.setColor(0x668C909B);
            paint.setTypeface(Ui.FONT_MEDIUM);
            paint.setTextSize(Ui.dpf(getContext(), 11f));
            paint.setTextAlign(Paint.Align.CENTER);
            c.drawText("OLED", w * 0.5f, h * 0.56f, paint);
        }
    }
}
