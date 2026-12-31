package com.airtv.launcher;

import android.content.Context;
import android.content.res.AssetManager;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Authored Manrope typography, DPI-independent 960x540 TV grid scaling,
 * unified sheet primitives, tactile mini toggle switch, and monochrome vector glyphs.
 */
public final class Ui {

    public static final int COLOR_BG_BLACK = 0xFF000000;
    public static final int COLOR_SURFACE = 0xF50D0E11;
    public static final int COLOR_SURFACE_ELEVATED = 0xFA121317;
    public static final int COLOR_SURFACE_ROW = 0xFF1A1C21;

    public static final int COLOR_TEXT_PRIMARY = 0xFFF5F5F7;
    public static final int COLOR_TEXT_SECONDARY = 0xFF8C909B;
    public static final int COLOR_TEXT_MUTED = 0xFF565A64;
    public static final int COLOR_TEXT_ON_LIGHT = 0xFF090A0D;

    public static final int COLOR_FOCUS_SURFACE = 0xFFF2F3F5;
    public static final int COLOR_BORDER_HAIRLINE = 0x16FFFFFF;
    public static final int COLOR_DIVIDER = 0x10FFFFFF;
    public static final int COLOR_ACCENT_BLUE = 0xFFA1A1AA;
    public static final int COLOR_ACCENT_GREEN = 0xFF34D399;
    public static final int COLOR_ACCENT_AMBER = 0xFFFBBF24;
    public static final int COLOR_YM_YELLOW = 0xFFFED42B;
    public static volatile int COLOR_ACCENT = COLOR_ACCENT_GREEN;

    public static void applyAccent(Prefs prefs) {
        COLOR_ACCENT = prefs != null ? Prefs.accentColor(prefs.getAccentId()) : COLOR_ACCENT_GREEN;
    }

    public static Typeface FONT_THIN = Typeface.create("sans-serif-thin", Typeface.NORMAL);
    public static Typeface FONT_LIGHT = Typeface.create("sans-serif-light", Typeface.NORMAL);
    public static Typeface FONT_REGULAR = Typeface.create("sans-serif", Typeface.NORMAL);
    public static Typeface FONT_MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    public static final PathInterpolator CINEMA_EASE = new PathInterpolator(0.22f, 1f, 0.36f, 1f);

    private Ui() {}

    /**
     * Loads bundled variable Manrope font (OFL 1.1) across weights 200-500 natively on API 26+.
     */
    public static void initFonts(Context ctx) {
        try {
            AssetManager am = ctx.getAssets();
            Typeface t200 = new Typeface.Builder(am, "fonts/Manrope.ttf")
                    .setFontVariationSettings("'wght' 250").build();
            Typeface t300 = new Typeface.Builder(am, "fonts/Manrope.ttf")
                    .setFontVariationSettings("'wght' 320").build();
            Typeface t400 = new Typeface.Builder(am, "fonts/Manrope.ttf")
                    .setFontVariationSettings("'wght' 420").build();
            Typeface t500 = new Typeface.Builder(am, "fonts/Manrope.ttf")
                    .setFontVariationSettings("'wght' 560").build();
            if (t200 != null) FONT_THIN = t200;
            if (t300 != null) FONT_LIGHT = t300;
            if (t400 != null) FONT_REGULAR = t400;
            if (t500 != null) FONT_MEDIUM = t500;
        } catch (Throwable ignored) {}
    }

    /**
     * DPI-independent virtual TV unit based on a 960x540 logical 16:9 canvas.
     * Guarantees identical proportions on 720p, 1080p, 4K, and non-standard Chinese TV boxes.
     */
    private static float tvScale(Context ctx) {
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        float sx = dm.widthPixels / 960f;
        float sy = dm.heightPixels / 540f;
        float s = Math.min(sx, sy);
        return s > 0.25f ? s : dm.density;
    }

    public static int dp(Context ctx, float units) {
        return Math.round(units * tvScale(ctx));
    }

    public static float dpf(Context ctx, float units) {
        return units * tvScale(ctx);
    }

    public static void setTextSizeU(TextView tv, float units) {
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, dpf(tv.getContext(), units));
    }

    public static int screenWidthPx(Context ctx) {
        return ctx.getResources().getDisplayMetrics().widthPixels;
    }

    public static int screenHeightPx(Context ctx) {
        return ctx.getResources().getDisplayMetrics().heightPixels;
    }

    public static void playClick(View v, Prefs prefs) {
        SoundEngine.get().playMove(v, prefs);
    }

    public static void playConfirm(View v, Prefs prefs) {
        SoundEngine.get().playConfirm(v, prefs);
    }

    public static void playBack(View v, Prefs prefs) {
        SoundEngine.get().playBack(v, prefs);
    }

    public static void playToggle(View v, Prefs prefs, boolean enabled) {
        SoundEngine.get().playToggle(v, prefs, enabled);
    }

    public static void playLike(View v, Prefs prefs) {
        SoundEngine.get().playLike(v, prefs);
    }

    /**
     * Quiet borderless top-bar button: transparent at rest, inverted matte white on focus.
     */
    public static StateListDrawable createQuietRailBackground(Context ctx) {
        return createSheetRowBackground(ctx, 10);
    }

    /**
     * Clean unified sheet row: borderless transparent at rest, crisp inverted off-white on focus.
     * Eliminates "stack of boxed buttons" template clutter.
     */
    public static StateListDrawable createSheetRowBackground(Context ctx, float radiusU) {
        float r = dpf(ctx, radiusU);

        GradientDrawable normal = new GradientDrawable();
        normal.setShape(GradientDrawable.RECTANGLE);
        normal.setCornerRadius(r);
        normal.setColor(0x00000000);

        GradientDrawable focused = new GradientDrawable();
        focused.setShape(GradientDrawable.RECTANGLE);
        focused.setCornerRadius(r);
        focused.setColor(COLOR_FOCUS_SURFACE);

        StateListDrawable sld = new StateListDrawable();
        sld.addState(new int[]{android.R.attr.state_focused}, focused);
        sld.addState(new int[]{android.R.attr.state_pressed}, focused);
        sld.addState(new int[]{}, normal);
        return sld;
    }

    /**
     * Subtle standalone button (used only for horizontal action bars like Weather actions).
     */
    public static StateListDrawable createRowItemBackground(Context ctx, float radiusU) {
        float r = dpf(ctx, radiusU);

        GradientDrawable normal = new GradientDrawable();
        normal.setShape(GradientDrawable.RECTANGLE);
        normal.setCornerRadius(r);
        normal.setColor(0x14FFFFFF);

        GradientDrawable focused = new GradientDrawable();
        focused.setShape(GradientDrawable.RECTANGLE);
        focused.setCornerRadius(r);
        focused.setColor(COLOR_FOCUS_SURFACE);

        StateListDrawable sld = new StateListDrawable();
        sld.addState(new int[]{android.R.attr.state_focused}, focused);
        sld.addState(new int[]{android.R.attr.state_pressed}, focused);
        sld.addState(new int[]{}, normal);
        return sld;
    }

    public static StateListDrawable createActionButtonBackground(Context ctx) {
        return createRowItemBackground(ctx, 10);
    }

    public static void addHairlineDivider(Context ctx, LinearLayout parent) {
        View line = new View(ctx);
        line.setBackgroundColor(COLOR_DIVIDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(ctx, 0.8f)));
        lp.leftMargin = dp(ctx, 12);
        lp.rightMargin = dp(ctx, 12);
        parent.addView(line, lp);
    }

    public static ColorStateList createInvertedTextColors(int normalColor) {
        return new ColorStateList(
                new int[][]{
                        new int[]{android.R.attr.state_focused},
                        new int[]{android.R.attr.state_pressed},
                        new int[]{}
                },
                new int[]{COLOR_TEXT_ON_LIGHT, COLOR_TEXT_ON_LIGHT, normalColor});
    }

    public static ColorStateList createInvertedSubtextColors() {
        return new ColorStateList(
                new int[][]{
                        new int[]{android.R.attr.state_focused},
                        new int[]{android.R.attr.state_pressed},
                        new int[]{}
                },
                new int[]{0xFF454954, 0xFF454954, COLOR_TEXT_SECONDARY});
    }

    public static GradientDrawable createPanelBackground(Context ctx, float radiusU) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setCornerRadius(dpf(ctx, radiusU));
        gd.setColor(COLOR_SURFACE_ELEVATED);
        gd.setStroke(Math.max(1, dp(ctx, 0.9f)), COLOR_BORDER_HAIRLINE);
        return gd;
    }

    public static GradientDrawable createDotDrawable(int color) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor(color);
        return gd;
    }

    /**
     * Generates a silky, zero-dependency real-photo blurred backdrop from album art (~9 KB RAM, <2ms CPU).
     * Scales to 48x48 and runs 3-pass separable box blur (equivalent to Gaussian blur).
     */
    public static android.graphics.Bitmap createBlurredBackdrop(android.graphics.Bitmap src) {
        if (src == null || src.isRecycled()) return null;
        try {
            final int w = 48, h = 48;
            android.graphics.Bitmap small = android.graphics.Bitmap.createScaledBitmap(src, w, h, true);
            int[] px = new int[w * h];
            int[] tmp = new int[w * h];
            small.getPixels(px, 0, w, 0, 0, w, h);
            if (small != src) small.recycle();

            final int rad = 4;
            final int div = rad * 2 + 1;
            for (int pass = 0; pass < 3; pass++) {
                // Horizontal pass
                for (int y = 0; y < h; y++) {
                    int row = y * w;
                    for (int x = 0; x < w; x++) {
                        int sr = 0, sg = 0, sb = 0;
                        for (int k = -rad; k <= rad; k++) {
                            int nx = Math.max(0, Math.min(w - 1, x + k));
                            int c = px[row + nx];
                            sr += (c >>> 16) & 0xFF;
                            sg += (c >>> 8) & 0xFF;
                            sb += c & 0xFF;
                        }
                        tmp[row + x] = 0xFF000000 | ((sr / div) << 16) | ((sg / div) << 8) | (sb / div);
                    }
                }
                // Vertical pass
                for (int x = 0; x < w; x++) {
                    for (int y = 0; y < h; y++) {
                        int sr = 0, sg = 0, sb = 0;
                        for (int k = -rad; k <= rad; k++) {
                            int ny = Math.max(0, Math.min(h - 1, y + k));
                            int c = tmp[ny * w + x];
                            sr += (c >>> 16) & 0xFF;
                            sg += (c >>> 8) & 0xFF;
                            sb += c & 0xFF;
                        }
                        px[y * w + x] = 0xFF000000 | ((sr / div) << 16) | ((sg / div) << 8) | (sb / div);
                    }
                }
            }
            android.graphics.Bitmap out = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
            out.setPixels(px, 0, w, 0, 0, w, h);
            return out;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static void animateFocusScale(View v, boolean focused, float targetScale) {
        float s = focused ? targetScale : 1.0f;
        v.animate()
                .scaleX(s)
                .scaleY(s)
                .setDuration(focused ? 150 : 120)
                .setInterpolator(CINEMA_EASE)
                .start();
        v.setZ(focused ? 8f : 0f);
    }

    /**
     * Crisp hardware-style mini toggle switch for unified settings sheets.
     */
    public static final class MiniSwitchView extends View {
        private boolean checked;
        private boolean invertedParent;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF track = new RectF();

        public MiniSwitchView(Context ctx, boolean checked) {
            super(ctx);
            this.checked = checked;
            setDuplicateParentStateEnabled(true);
            setWillNotDraw(false);
        }

        public void setChecked(boolean checked) {
            this.checked = checked;
            invalidate();
        }

        @Override
        protected void drawableStateChanged() {
            super.drawableStateChanged();
            boolean nowInv = false;
            for (int st : getDrawableState()) {
                if (st == android.R.attr.state_focused || st == android.R.attr.state_pressed) {
                    nowInv = true;
                    break;
                }
            }
            if (nowInv != invertedParent) {
                invertedParent = nowInv;
                invalidate();
            }
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            setMeasuredDimension(dp(getContext(), 38), dp(getContext(), 21));
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth();
            float h = getHeight();
            float r = h * 0.5f;
            track.set(0, 0, w, h);

            int trackColor;
            if (checked) {
                trackColor = COLOR_ACCENT;
            } else {
                trackColor = invertedParent ? 0xFFD1D5DB : 0xFF282B34;
            }
            paint.setColor(trackColor);
            c.drawRoundRect(track, r, r, paint);

            float pad = h * 0.14f;
            float kr = r - pad;
            float kx = checked ? (w - pad - kr) : (pad + kr);
            paint.setColor(checked ? ((COLOR_ACCENT == 0xFFE4E4E7 || COLOR_ACCENT == 0xFFF3C97A) ? 0xFF090A0D : 0xFFFFFFFF)
                    : (invertedParent ? 0xFF4B5563 : 0xFF8C909B));
            c.drawCircle(kx, h * 0.5f, kr, paint);
        }
    }

    /**
     * Minimal single-weight monochrome line icon set drawn directly on Canvas.
     */
    public static final class GlyphView extends View {
        public static final int ICON_GEAR = 1;
        public static final int ICON_SHIELD = 2;
        public static final int ICON_RAM = 3;
        public static final int ICON_SUN = 4;
        public static final int ICON_PARTLY_CLOUDY = 5;
        public static final int ICON_CLOUD = 6;
        public static final int ICON_RAIN = 7;
        public static final int ICON_SNOW = 8;
        public static final int ICON_STORM = 9;
        public static final int ICON_FOG = 10;
        public static final int ICON_APPS = 11;
        public static final int ICON_INPUT = 12;
        public static final int ICON_WIFI_OFF = 13;
        public static final int ICON_MUSIC = 14;
        public static final int ICON_PLAY = 15;
        public static final int ICON_PAUSE = 16;
        public static final int ICON_PREV = 17;
        public static final int ICON_NEXT = 18;
        public static final int ICON_OPEN_EXT = 19;
        public static final int ICON_USB = 20;
        public static final int ICON_LOCK = 21;
        public static final int ICON_PHONE = 22;
        public static final int ICON_HEART = 23;
        public static final int ICON_HEART_FILLED = 24;
        public static final int ICON_STOP = 25;
        public static final int ICON_DISLIKE = 26;
        public static final int ICON_SHUFFLE = 27;
        public static final int ICON_REPEAT = 28;
        public static final int ICON_REPEAT_ONE = 29;
        public static final int ICON_SEARCH = 30;
        public static final int ICON_QUEUE = 31;
        public static final int ICON_SLIDERS = 32;
        public static final int ICON_MOON = 33;

        private int icon;
        private int tint;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final Path path = new Path();

        public GlyphView(Context context, int icon, int tint) {
            super(context);
            this.icon = icon;
            this.tint = tint;
            setWillNotDraw(false);
        }

        public void setIcon(int icon, int tint) {
            if (this.icon != icon || this.tint != tint) {
                this.icon = icon;
                this.tint = tint;
                invalidate();
            }
        }

        public void setTint(int tint) {
            if (this.tint != tint) {
                this.tint = tint;
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;
            float s = Math.min(w, h);
            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float stroke = Math.max(1.5f, s * 0.085f);

            paint.reset();
            paint.setAntiAlias(true);
            paint.setColor(tint);
            paint.setStrokeWidth(stroke);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);

            switch (icon) {
                case ICON_GEAR:
                    paint.setStyle(Paint.Style.STROKE);
                    c.drawCircle(cx, cy, s * 0.17f, paint);
                    c.drawCircle(cx, cy, s * 0.32f, paint);
                    for (int i = 0; i < 6; i++) {
                        double a = Math.toRadians(i * 60);
                        c.drawLine(
                                cx + (float) Math.cos(a) * s * 0.32f,
                                cy + (float) Math.sin(a) * s * 0.32f,
                                cx + (float) Math.cos(a) * s * 0.43f,
                                cy + (float) Math.sin(a) * s * 0.43f, paint);
                    }
                    break;

                case ICON_SHIELD:
                    paint.setStyle(Paint.Style.STROKE);
                    path.reset();
                    path.moveTo(cx, cy - s * 0.38f);
                    path.lineTo(cx + s * 0.31f, cy - s * 0.25f);
                    path.lineTo(cx + s * 0.31f, cy + s * 0.03f);
                    path.quadTo(cx + s * 0.28f, cy + s * 0.28f, cx, cy + s * 0.41f);
                    path.quadTo(cx - s * 0.28f, cy + s * 0.28f, cx - s * 0.31f, cy + s * 0.03f);
                    path.lineTo(cx - s * 0.31f, cy - s * 0.25f);
                    path.close();
                    c.drawPath(path, paint);
                    break;

                case ICON_RAM:
                    paint.setStyle(Paint.Style.STROKE);
                    rect.set(cx - s * 0.28f, cy - s * 0.24f, cx + s * 0.28f, cy + s * 0.24f);
                    c.drawRoundRect(rect, s * 0.07f, s * 0.07f, paint);
                    for (int i = -1; i <= 1; i++) {
                        float x = cx + i * s * 0.15f;
                        c.drawLine(x, cy - s * 0.37f, x, cy - s * 0.26f, paint);
                        c.drawLine(x, cy + s * 0.26f, x, cy + s * 0.37f, paint);
                    }
                    break;

                case ICON_SUN:
                    paint.setStyle(Paint.Style.STROKE);
                    c.drawCircle(cx, cy, s * 0.20f, paint);
                    for (int i = 0; i < 8; i++) {
                        double a = Math.toRadians(i * 45);
                        c.drawLine(
                                cx + (float) Math.cos(a) * s * 0.31f,
                                cy + (float) Math.sin(a) * s * 0.31f,
                                cx + (float) Math.cos(a) * s * 0.42f,
                                cy + (float) Math.sin(a) * s * 0.42f, paint);
                    }
                    break;

                case ICON_PARTLY_CLOUDY:
                    paint.setStyle(Paint.Style.STROKE);
                    c.drawCircle(cx - s * 0.15f, cy - s * 0.14f, s * 0.14f, paint);
                    drawCloudOutline(c, cx + s * 0.06f, cy + s * 0.10f, s * 0.62f);
                    break;

                case ICON_CLOUD:
                    drawCloudOutline(c, cx, cy + s * 0.04f, s * 0.72f);
                    break;

                case ICON_FOG:
                    drawCloudOutline(c, cx, cy - s * 0.08f, s * 0.64f);
                    paint.setStyle(Paint.Style.STROKE);
                    c.drawLine(cx - s * 0.26f, cy + s * 0.24f, cx + s * 0.26f, cy + s * 0.24f, paint);
                    c.drawLine(cx - s * 0.18f, cy + s * 0.36f, cx + s * 0.20f, cy + s * 0.36f, paint);
                    break;

                case ICON_RAIN:
                    drawCloudOutline(c, cx, cy - s * 0.10f, s * 0.66f);
                    paint.setStyle(Paint.Style.STROKE);
                    c.drawLine(cx - s * 0.14f, cy + s * 0.18f, cx - s * 0.20f, cy + s * 0.35f, paint);
                    c.drawLine(cx + s * 0.02f, cy + s * 0.18f, cx - s * 0.04f, cy + s * 0.35f, paint);
                    c.drawLine(cx + s * 0.18f, cy + s * 0.18f, cx + s * 0.12f, cy + s * 0.35f, paint);
                    break;

                case ICON_SNOW:
                    drawCloudOutline(c, cx, cy - s * 0.10f, s * 0.66f);
                    paint.setStyle(Paint.Style.FILL);
                    c.drawCircle(cx - s * 0.17f, cy + s * 0.26f, s * 0.05f, paint);
                    c.drawCircle(cx, cy + s * 0.33f, s * 0.05f, paint);
                    c.drawCircle(cx + s * 0.17f, cy + s * 0.26f, s * 0.05f, paint);
                    break;

                case ICON_STORM:
                    drawCloudOutline(c, cx, cy - s * 0.12f, s * 0.66f);
                    paint.setStyle(Paint.Style.STROKE);
                    path.reset();
                    path.moveTo(cx + s * 0.04f, cy + s * 0.10f);
                    path.lineTo(cx - s * 0.08f, cy + s * 0.25f);
                    path.lineTo(cx + s * 0.05f, cy + s * 0.25f);
                    path.lineTo(cx - s * 0.05f, cy + s * 0.41f);
                    c.drawPath(path, paint);
                    break;

                case ICON_APPS:
                    paint.setStyle(Paint.Style.STROKE);
                    float box = s * 0.19f;
                    float gap = s * 0.28f;
                    for (int r = -1; r <= 1; r += 2) {
                        for (int col = -1; col <= 1; col += 2) {
                            float bx = cx + col * gap * 0.52f;
                            float by = cy + r * gap * 0.52f;
                            rect.set(bx - box * 0.5f, by - box * 0.5f, bx + box * 0.5f, by + box * 0.5f);
                            c.drawRoundRect(rect, s * 0.04f, s * 0.04f, paint);
                        }
                    }
                    break;

                case ICON_INPUT:
                    paint.setStyle(Paint.Style.STROKE);
                    rect.set(cx - s * 0.36f, cy - s * 0.26f, cx + s * 0.36f, cy + s * 0.26f);
                    c.drawRoundRect(rect, s * 0.09f, s * 0.09f, paint);
                    c.drawLine(cx - s * 0.38f, cy, cx + s * 0.06f, cy, paint);
                    c.drawLine(cx - s * 0.06f, cy - s * 0.12f, cx + s * 0.07f, cy, paint);
                    c.drawLine(cx - s * 0.06f, cy + s * 0.12f, cx + s * 0.07f, cy, paint);
                    break;

                case ICON_WIFI_OFF:
                    paint.setStyle(Paint.Style.STROKE);
                    rect.set(cx - s * 0.34f, cy - s * 0.20f, cx + s * 0.34f, cy + s * 0.48f);
                    c.drawArc(rect, -140f, 100f, false, paint);
                    rect.set(cx - s * 0.18f, cy - s * 0.02f, cx + s * 0.18f, cy + s * 0.34f);
                    c.drawArc(rect, -140f, 100f, false, paint);
                    c.drawLine(cx - s * 0.34f, cy - s * 0.34f, cx + s * 0.34f, cy + s * 0.34f, paint);
                    break;

                case ICON_MUSIC:
                    paint.setStyle(Paint.Style.STROKE);
                    c.drawLine(cx - s * 0.12f, cy + s * 0.22f, cx - s * 0.12f, cy - s * 0.28f, paint);
                    c.drawLine(cx + s * 0.28f, cy + s * 0.14f, cx + s * 0.28f, cy - s * 0.34f, paint);
                    c.drawLine(cx - s * 0.12f, cy - s * 0.28f, cx + s * 0.28f, cy - s * 0.34f, paint);
                    paint.setStyle(Paint.Style.FILL);
                    c.drawCircle(cx - s * 0.21f, cy + s * 0.24f, s * 0.11f, paint);
                    c.drawCircle(cx + s * 0.19f, cy + s * 0.16f, s * 0.11f, paint);
                    break;

                case ICON_PLAY:
                    paint.setStyle(Paint.Style.FILL);
                    path.reset();
                    path.moveTo(cx - s * 0.20f, cy - s * 0.29f);
                    path.lineTo(cx + s * 0.29f, cy);
                    path.lineTo(cx - s * 0.20f, cy + s * 0.29f);
                    path.close();
                    c.drawPath(path, paint);
                    break;

                case ICON_PAUSE:
                    paint.setStyle(Paint.Style.FILL);
                    float barW = s * 0.16f;
                    float barH = s * 0.56f;
                    rect.set(cx - s * 0.24f, cy - barH * 0.5f, cx - s * 0.24f + barW, cy + barH * 0.5f);
                    c.drawRoundRect(rect, s * 0.05f, s * 0.05f, paint);
                    rect.set(cx + s * 0.08f, cy - barH * 0.5f, cx + s * 0.08f + barW, cy + barH * 0.5f);
                    c.drawRoundRect(rect, s * 0.05f, s * 0.05f, paint);
                    break;

                case ICON_PREV:
                    paint.setStyle(Paint.Style.FILL);
                    rect.set(cx - s * 0.30f, cy - s * 0.25f, cx - s * 0.20f, cy + s * 0.25f);
                    c.drawRoundRect(rect, s * 0.04f, s * 0.04f, paint);
                    path.reset();
                    path.moveTo(cx + s * 0.28f, cy - s * 0.26f);
                    path.lineTo(cx - s * 0.14f, cy);
                    path.lineTo(cx + s * 0.28f, cy + s * 0.26f);
                    path.close();
                    c.drawPath(path, paint);
                    break;

                case ICON_NEXT:
                    paint.setStyle(Paint.Style.FILL);
                    path.reset();
                    path.moveTo(cx - s * 0.28f, cy - s * 0.26f);
                    path.lineTo(cx + s * 0.14f, cy);
                    path.lineTo(cx - s * 0.28f, cy + s * 0.26f);
                    path.close();
                    c.drawPath(path, paint);
                    rect.set(cx + s * 0.20f, cy - s * 0.25f, cx + s * 0.30f, cy + s * 0.25f);
                    c.drawRoundRect(rect, s * 0.04f, s * 0.04f, paint);
                    break;

                case ICON_OPEN_EXT:
                    paint.setStyle(Paint.Style.STROKE);
                    c.drawLine(cx - s * 0.24f, cy + s * 0.24f, cx + s * 0.26f, cy - s * 0.26f, paint);
                    c.drawLine(cx - s * 0.04f, cy - s * 0.26f, cx + s * 0.26f, cy - s * 0.26f, paint);
                    c.drawLine(cx + s * 0.26f, cy - s * 0.26f, cx + s * 0.26f, cy + s * 0.04f, paint);
                    break;

                case ICON_USB:
                    paint.setStyle(Paint.Style.STROKE);
                    c.drawLine(cx, cy + s * 0.34f, cx, cy - s * 0.32f, paint);
                    c.drawLine(cx - s * 0.10f, cy - s * 0.22f, cx, cy - s * 0.34f, paint);
                    c.drawLine(cx + s * 0.10f, cy - s * 0.22f, cx, cy - s * 0.34f, paint);
                    c.drawLine(cx, cy + s * 0.14f, cx - s * 0.22f, cy - s * 0.02f, paint);
                    c.drawLine(cx - s * 0.22f, cy - s * 0.02f, cx - s * 0.22f, cy - s * 0.14f, paint);
                    c.drawLine(cx, cy + s * 0.04f, cx + s * 0.22f, cy - s * 0.10f, paint);
                    paint.setStyle(Paint.Style.FILL);
                    c.drawCircle(cx, cy + s * 0.34f, s * 0.08f, paint);
                    c.drawCircle(cx - s * 0.22f, cy - s * 0.16f, s * 0.06f, paint);
                    c.drawCircle(cx + s * 0.22f, cy - s * 0.12f, s * 0.06f, paint);
                    break;

                case ICON_LOCK:
                    paint.setStyle(Paint.Style.STROKE);
                    rect.set(cx - s * 0.26f, cy - s * 0.04f, cx + s * 0.26f, cy + s * 0.36f);
                    c.drawRoundRect(rect, s * 0.08f, s * 0.08f, paint);
                    rect.set(cx - s * 0.16f, cy - s * 0.34f, cx + s * 0.16f, cy + s * 0.02f);
                    c.drawArc(rect, 180f, 180f, false, paint);
                    break;

                case ICON_PHONE:
                    paint.setStyle(Paint.Style.STROKE);
                    rect.set(cx - s * 0.22f, cy - s * 0.36f, cx + s * 0.22f, cy + s * 0.36f);
                    c.drawRoundRect(rect, s * 0.08f, s * 0.08f, paint);
                    c.drawLine(cx - s * 0.06f, cy + s * 0.24f, cx + s * 0.06f, cy + s * 0.24f, paint);
                    break;

                case ICON_HEART:
                case ICON_HEART_FILLED:
                    paint.setStyle(icon == ICON_HEART_FILLED ? Paint.Style.FILL : Paint.Style.STROKE);
                    path.reset();
                    path.moveTo(cx, cy + s * 0.32f);
                    path.cubicTo(cx - s * 0.44f, cy + s * 0.04f, cx - s * 0.40f, cy - s * 0.34f, cx, cy - s * 0.12f);
                    path.cubicTo(cx + s * 0.40f, cy - s * 0.34f, cx + s * 0.44f, cy + s * 0.04f, cx, cy + s * 0.32f);
                    path.close();
                    c.drawPath(path, paint);
                    break;

                case ICON_STOP:
                    paint.setStyle(Paint.Style.FILL);
                    rect.set(cx - s * 0.24f, cy - s * 0.24f, cx + s * 0.24f, cy + s * 0.24f);
                    c.drawRoundRect(rect, s * 0.06f, s * 0.06f, paint);
                    break;

                case ICON_DISLIKE:
                    // Minimal broken/crossed circle ("Don't recommend / Dislike")
                    paint.setStyle(Paint.Style.STROKE);
                    c.drawCircle(cx, cy, s * 0.32f, paint);
                    c.drawLine(cx - s * 0.22f, cy - s * 0.22f, cx + s * 0.22f, cy + s * 0.22f, paint);
                    break;

                case ICON_SHUFFLE:
                    paint.setStyle(Paint.Style.STROKE);
                    path.reset();
                    path.moveTo(cx - s * 0.34f, cy - s * 0.18f);
                    path.lineTo(cx - s * 0.10f, cy - s * 0.18f);
                    path.lineTo(cx + s * 0.12f, cy + s * 0.18f);
                    path.lineTo(cx + s * 0.34f, cy + s * 0.18f);
                    c.drawPath(path, paint);
                    path.reset();
                    path.moveTo(cx - s * 0.34f, cy + s * 0.18f);
                    path.lineTo(cx - s * 0.10f, cy + s * 0.18f);
                    path.lineTo(cx + s * 0.12f, cy - s * 0.18f);
                    path.lineTo(cx + s * 0.34f, cy - s * 0.18f);
                    c.drawPath(path, paint);
                    c.drawLine(cx + s * 0.23f, cy - s * 0.28f, cx + s * 0.34f, cy - s * 0.18f, paint);
                    c.drawLine(cx + s * 0.23f, cy - s * 0.08f, cx + s * 0.34f, cy - s * 0.18f, paint);
                    c.drawLine(cx + s * 0.23f, cy + s * 0.08f, cx + s * 0.34f, cy + s * 0.18f, paint);
                    c.drawLine(cx + s * 0.23f, cy + s * 0.28f, cx + s * 0.34f, cy + s * 0.18f, paint);
                    break;

                case ICON_REPEAT:
                case ICON_REPEAT_ONE:
                    paint.setStyle(Paint.Style.STROKE);
                    path.reset();
                    path.moveTo(cx - s * 0.30f, cy + s * 0.04f);
                    path.lineTo(cx - s * 0.30f, cy - s * 0.14f);
                    path.quadTo(cx - s * 0.30f, cy - s * 0.24f, cx - s * 0.18f, cy - s * 0.24f);
                    path.lineTo(cx + s * 0.28f, cy - s * 0.24f);
                    c.drawPath(path, paint);
                    c.drawLine(cx + s * 0.16f, cy - s * 0.34f, cx + s * 0.28f, cy - s * 0.24f, paint);
                    c.drawLine(cx + s * 0.16f, cy - s * 0.14f, cx + s * 0.28f, cy - s * 0.24f, paint);
                    path.reset();
                    path.moveTo(cx + s * 0.30f, cy - s * 0.04f);
                    path.lineTo(cx + s * 0.30f, cy + s * 0.14f);
                    path.quadTo(cx + s * 0.30f, cy + s * 0.24f, cx + s * 0.18f, cy + s * 0.24f);
                    path.lineTo(cx - s * 0.28f, cy + s * 0.24f);
                    c.drawPath(path, paint);
                    c.drawLine(cx - s * 0.16f, cy + s * 0.14f, cx - s * 0.28f, cy + s * 0.24f, paint);
                    c.drawLine(cx - s * 0.16f, cy + s * 0.34f, cx - s * 0.28f, cy + s * 0.24f, paint);
                    if (icon == ICON_REPEAT_ONE) {
                        paint.setStyle(Paint.Style.FILL);
                        c.drawCircle(cx, cy, s * 0.09f, paint);
                    }
                    break;

                case ICON_SEARCH:
                    paint.setStyle(Paint.Style.STROKE);
                    c.drawCircle(cx - s * 0.06f, cy - s * 0.06f, s * 0.25f, paint);
                    c.drawLine(cx + s * 0.13f, cy + s * 0.13f, cx + s * 0.32f, cy + s * 0.32f, paint);
                    break;

                case ICON_QUEUE:
                    paint.setStyle(Paint.Style.STROKE);
                    c.drawLine(cx - s * 0.32f, cy - s * 0.22f, cx + s * 0.32f, cy - s * 0.22f, paint);
                    c.drawLine(cx - s * 0.32f, cy, cx + s * 0.32f, cy, paint);
                    c.drawLine(cx - s * 0.32f, cy + s * 0.22f, cx + s * 0.12f, cy + s * 0.22f, paint);
                    break;

                case ICON_SLIDERS:
                    paint.setStyle(Paint.Style.STROKE);
                    c.drawLine(cx - s * 0.32f, cy - s * 0.20f, cx + s * 0.32f, cy - s * 0.20f, paint);
                    c.drawLine(cx - s * 0.32f, cy, cx + s * 0.32f, cy, paint);
                    c.drawLine(cx - s * 0.32f, cy + s * 0.20f, cx + s * 0.32f, cy + s * 0.20f, paint);
                    paint.setStyle(Paint.Style.FILL);
                    c.drawCircle(cx - s * 0.10f, cy - s * 0.20f, s * 0.08f, paint);
                    c.drawCircle(cx + s * 0.14f, cy, s * 0.08f, paint);
                    c.drawCircle(cx - s * 0.04f, cy + s * 0.20f, s * 0.08f, paint);
                    break;

                case ICON_MOON:
                    paint.setStyle(Paint.Style.STROKE);
                    rect.set(cx - s * 0.28f, cy - s * 0.28f, cx + s * 0.28f, cy + s * 0.28f);
                    c.drawArc(rect, 35f, 255f, false, paint);
                    path.reset();
                    path.moveTo(cx + s * 0.06f, cy - s * 0.27f);
                    path.quadTo(cx - s * 0.04f, cy + s * 0.06f, cx + s * 0.23f, cy + s * 0.16f);
                    c.drawPath(path, paint);
                    break;
            }
        }

        private void drawCloudOutline(Canvas c, float cx, float cy, float size) {
            paint.setStyle(Paint.Style.STROKE);
            path.reset();
            float left = cx - size * 0.36f;
            float right = cx + size * 0.36f;
            float bottom = cy + size * 0.22f;
            path.moveTo(left + size * 0.12f, bottom);
            path.lineTo(right - size * 0.12f, bottom);
            path.quadTo(right + size * 0.04f, bottom, right, bottom - size * 0.16f);
            path.quadTo(right - size * 0.02f, cy - size * 0.08f, cx + size * 0.14f, cy - size * 0.08f);
            path.quadTo(cx + size * 0.08f, cy - size * 0.30f, cx - size * 0.08f, cy - size * 0.22f);
            path.quadTo(cx - size * 0.24f, cy - size * 0.18f, cx - size * 0.22f, cy - size * 0.02f);
            path.quadTo(left - size * 0.04f, cy, left + size * 0.12f, bottom);
            path.close();
            c.drawPath(path, paint);
        }
    }
}
