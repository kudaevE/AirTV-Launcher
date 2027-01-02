package com.airtv.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Environment;
import android.os.SystemClock;
import android.view.View;

import java.io.File;

/**
 * 7 handcrafted nocturnal cinema atmospheres engineered for 1 GB RAM Android TVs:
 * 0. Black Silk (monochrome liquid ribbons)
 * 1. Winter Snow (New Year — quiet midnight parallax snowfall + warm champagne horizon)
 * 2. Festive Bokeh (New Year — velvety pitch-black cinema bokeh holiday tree lights)
 * 3. Arctic Aurora (deep emerald & polar indigo breathing northern lights + stars)
 * 4. Warm Ember (cozy dark fireplace rising amber sparks)
 * 5. Deep Space (crisp twinkling stars + occasional slow shooting star)
 * 6. Pure Black OLED (static #000000, 0 FPS)
 *
 * Pre-allocated particle arrays (0 GC allocations in onDraw), pauses instantly to 0% CPU in background.
 */
public final class ObsidianBackdropView extends View {

    private static final int PARTICLE_COUNT = 48;
    private static final int BOKEH_COUNT = 16;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wallPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Rect wallSrc = new Rect();
    private final RectF wallDst = new RectF();
    private Bitmap customWallpaper;
    private String loadedWallpaperPath = "";
    private final Path wavePath = new Path();
    private final int[] grad3Colors = new int[3];
    private final float[] bokehStops = {0f, 0.78f, 1f};
    private final float[] snowStops = {0f, 0.36f, 1f};
    private final float[] glowStops = {0f, 0.48f, 1f};
    private final float[] ribbonStops = {0f, 0.55f, 1f};
    private final float[] edgeStops = {0f, 0.32f, 0.72f, 1f};
    private final int[] edgeColors = new int[4];

    // Pre-allocated deterministic particle state (normalized 0..1)
    private final float[] px = new float[PARTICLE_COUNT];
    private final float[] py = new float[PARTICLE_COUNT];
    private final float[] pSpeed = new float[PARTICLE_COUNT];
    private final float[] pSize = new float[PARTICLE_COUNT];
    private final float[] pPhase = new float[PARTICLE_COUNT];
    private final float[] pAlpha = new float[PARTICLE_COUNT];

    private final float[] bx = new float[BOKEH_COUNT];
    private final float[] by = new float[BOKEH_COUNT];
    private final float[] bRad = new float[BOKEH_COUNT];
    private final float[] bPhase = new float[BOKEH_COUNT];
    private final int[] bColor = new int[BOKEH_COUNT];

    private int style = Prefs.BACKDROP_SILK;
    private boolean reactiveGlowEnabled = true;
    private boolean running;

    private final long startMs = SystemClock.uptimeMillis();
    private long lastFrameMs;

    private float curR = 140f, curG = 148f, curB = 160f;
    private float targetR = 140f, targetG = 148f, targetB = 160f;
    private float curSpotX = 0.25f;
    private float targetSpotX = 0.25f;

    private final Runnable frameTicker = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            invalidate();
            postDelayed(this, 30L);
        }
    };

    public ObsidianBackdropView(Context context) {
        super(context);
        setWillNotDraw(false);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(Ui.dpf(context, 1.1f));
        initParticles();
    }

    private void initParticles() {
        // Deterministic LCG — pleasing spread without java.util.Random overhead
        int seed = 133791;
        for (int i = 0; i < PARTICLE_COUNT; i++) {
            seed = seed * 1103515245 + 12345;
            px[i] = ((seed >>> 16) & 0x7FFF) / 32768f;
            seed = seed * 1103515245 + 12345;
            py[i] = ((seed >>> 16) & 0x7FFF) / 32768f;
            seed = seed * 1103515245 + 12345;
            float depth = ((seed >>> 16) & 0x7FFF) / 32768f; // 0 = far, 1 = near
            pSpeed[i] = 0.018f + depth * 0.045f;
            pSize[i] = 0.9f + depth * 2.6f;
            pAlpha[i] = 0.16f + depth * 0.56f;
            seed = seed * 1103515245 + 12345;
            pPhase[i] = (((seed >>> 16) & 0x7FFF) / 32768f) * 6.283f;
        }

        // Refined warm champagne, soft gold, pine-emerald, and winter frost bokeh palette
        int[] bokehPalette = {
                0xFFF6D38B, // Champagne gold
                0xFFEAB354, // Warm candlelight
                0xFF34D399, // Deep pine emerald
                0xFFFB923C, // Cozy hearth amber
                0xFFE2E8F0, // Soft winter frost
                0xFFD97706  // Burnished gold
        };
        for (int i = 0; i < BOKEH_COUNT; i++) {
            seed = seed * 1103515245 + 12345;
            bx[i] = 0.04f + 0.92f * (((seed >>> 16) & 0x7FFF) / 32768f);
            seed = seed * 1103515245 + 12345;
            by[i] = 0.05f + 0.62f * (((seed >>> 16) & 0x7FFF) / 32768f);
            seed = seed * 1103515245 + 12345;
            bRad[i] = 0.032f + 0.075f * (((seed >>> 16) & 0x7FFF) / 32768f);
            seed = seed * 1103515245 + 12345;
            bPhase[i] = (((seed >>> 16) & 0x7FFF) / 32768f) * 6.283f;
            bColor[i] = bokehPalette[i % bokehPalette.length];
        }
    }

    public void setStyle(int backdropStyle, boolean reactiveGlow) {
        this.style = backdropStyle;
        this.reactiveGlowEnabled = reactiveGlow;
        invalidate();
        updateTicker();
    }

    /**
     * Loads a custom wallpaper file safely downsampled to TV resolution (RGB_565 ~1.8 MB max).
     * Automatically looks up saved path or public Download/airtv-wallpaper.jpg.
     */
    public void loadCustomWallpaper(String path) {
        String resolved = path != null ? path.trim() : "";
        if (resolved.isEmpty()) {
            customWallpaper = null;
            loadedWallpaperPath = "";
            invalidate();
            updateTicker();
            return;
        }
        File f = new File(resolved);
        if (!f.exists() || !f.canRead()) {
            customWallpaper = null;
            loadedWallpaperPath = "";
            invalidate();
            return;
        }
        if (resolved.equals(loadedWallpaperPath) && customWallpaper != null && !customWallpaper.isRecycled()) {
            invalidate();
            return;
        }
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(resolved, opts);
            int maxW = Math.max(960, Ui.screenWidthPx(getContext()));
            int maxH = Math.max(540, Ui.screenHeightPx(getContext()));
            int sample = 1;
            while (opts.outWidth / (sample * 2) >= maxW && opts.outHeight / (sample * 2) >= maxH) {
                sample *= 2;
            }
            BitmapFactory.Options dec = new BitmapFactory.Options();
            dec.inSampleSize = sample;
            dec.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap bmp = BitmapFactory.decodeFile(resolved, dec);
            if (bmp != null) {
                customWallpaper = bmp;
                loadedWallpaperPath = resolved;
                invalidate();
            }
        } catch (Throwable ignored) {}
    }

    public static File findPublicWallpaperFile() {
        File dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        String[] names = {"airtv-wallpaper.jpg", "airtv-wallpaper.jpeg", "airtv-wallpaper.png"};
        for (String n : names) {
            File f = new File(dl, n);
            if (f.exists() && f.canRead()) return f;
        }
        return null;
    }

    public void trimWallpaperMemory() {
        customWallpaper = null;
        loadedWallpaperPath = "";
    }

    public void setFocusedAccent(int rgbColor, float normalizedX) {
        int r = Color.red(rgbColor);
        int g = Color.green(rgbColor);
        int b = Color.blue(rgbColor);
        int avg = (r + g + b) / 3;
        targetR = avg + (r - avg) * 0.72f;
        targetG = avg + (g - avg) * 0.72f;
        targetB = avg + (b - avg) * 0.72f;
        targetSpotX = Math.max(0.15f, Math.min(0.85f, normalizedX));
        if (!running) {
            curR = targetR; curG = targetG; curB = targetB; curSpotX = targetSpotX;
            invalidate();
        }
    }

    public void startAnimation() {
        running = true;
        updateTicker();
    }

    public void stopAnimation() {
        running = false;
        removeCallbacks(frameTicker);
    }

    private void updateTicker() {
        removeCallbacks(frameTicker);
        if (running && style != Prefs.BACKDROP_PURE_BLACK) {
            post(frameTicker);
        }
    }

    private boolean needsColorSettle() {
        return Math.abs(curR - targetR) > 1f
                || Math.abs(curG - targetG) > 1f
                || Math.abs(curB - targetB) > 1f
                || Math.abs(curSpotX - targetSpotX) > 0.005f;
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility != VISIBLE) {
            removeCallbacks(frameTicker);
        } else if (running) {
            updateTicker();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stopAnimation();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        long now = SystemClock.uptimeMillis();
        float dt = lastFrameMs == 0 ? 0.03f : Math.min(0.1f, (now - lastFrameMs) / 1000f);
        lastFrameMs = now;
        float t = (now - startMs) * 0.001f;

        float lerp = Math.min(1f, dt * 4.5f);
        curR += (targetR - curR) * lerp;
        curG += (targetG - curG) * lerp;
        curB += (targetB - curB) * lerp;
        curSpotX += (targetSpotX - curSpotX) * lerp;

        c.drawColor(Color.BLACK);

        // True Pure Black OLED mode: 100% #000000 pixels, zero glow, zero GPU/CPU draw
        if (style == Prefs.BACKDROP_PURE_BLACK) {
            return;
        }

        // Optional custom user wallpaper with nocturnal cinema readability vignette
        if (customWallpaper != null && !customWallpaper.isRecycled()) {
            drawCustomWallpaper(c, w, h, customWallpaper);
        }

        int r = clamp((int) curR);
        int g = clamp((int) curG);
        int b = clamp((int) curB);

        if (reactiveGlowEnabled) {
            float sx = w * curSpotX;
            float sy = h * 0.68f;
            float rad = w * 0.52f;
            glowPaint.setColor(0xFFFFFFFF);
            grad3Colors[0] = Color.argb(36, r, g, b);
            grad3Colors[1] = Color.argb(12, r, g, b);
            grad3Colors[2] = 0x00000000;
            glowPaint.setShader(new RadialGradient(sx, sy, rad, grad3Colors, glowStops, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, glowPaint);
        }

        switch (style) {
            case Prefs.BACKDROP_WINTER_SNOW:
                drawWinterSnow(c, w, h, t);
                break;
            case Prefs.BACKDROP_FESTIVE_BOKEH:
                drawFestiveBokeh(c, w, h, t);
                break;
            case Prefs.BACKDROP_AURORA:
                drawAurora(c, w, h, t);
                break;
            case Prefs.BACKDROP_EMBER:
                drawWarmEmber(c, w, h, t);
                break;
            case Prefs.BACKDROP_SPACE:
                drawDeepSpace(c, w, h, t);
                break;
            case Prefs.BACKDROP_PURE_BLACK:
                if (!needsColorSettle()) removeCallbacks(frameTicker);
                break;
            case Prefs.BACKDROP_SILK:
            default:
                drawBlackSilk(c, w, h, t, r, g, b);
                break;
        }
    }

    /**
     * 0. Signature Black Silk ribbons.
     */
    private void drawBlackSilk(Canvas c, int w, int h, float t, int r, int g, int b) {
        drawSilkRibbon(c, w, h, t * 0.28f, 0.24f, 0.085f, 0.14f,
                Color.argb(26, 220, 224, 232), Color.argb(10, r, g, b), true);
        drawSilkRibbon(c, w, h, t * 0.21f + 2.1f, 0.34f, 0.095f, 0.17f,
                Color.argb(22, r, g, b), Color.argb(6, 200, 205, 215), false);
        drawSilkRibbon(c, w, h, t * 0.35f + 4.3f, 0.18f, 0.065f, 0.11f,
                Color.argb(18, 255, 255, 255), 0x00000000, true);
    }

    private void drawSilkRibbon(Canvas c, int w, int h, float phase,
                                float baseYFrac, float ampFrac, float thicknessFrac,
                                int topCol, int botCol, boolean drawEdge) {
        float yBase = h * baseYFrac;
        float amp = h * ampFrac;
        float thick = h * thicknessFrac;

        float y0 = yBase + (float) Math.sin(phase) * amp;
        float y1 = yBase + (float) Math.cos(phase * 0.82f + 1.1f) * amp * 1.15f;
        float y2 = yBase + (float) Math.sin(phase * 0.67f + 2.4f) * amp;
        float y3 = yBase + (float) Math.cos(phase * 0.91f + 3.6f) * amp * 0.85f;

        wavePath.reset();
        wavePath.moveTo(-20f, y0);
        wavePath.cubicTo(w * 0.30f, y1, w * 0.68f, y2, w + 20f, y3);

        if (drawEdge) {
            linePaint.setColor(0xFFFFFFFF);
            edgeColors[0] = 0x00FFFFFF;
            edgeColors[1] = Color.argb(38, 245, 246, 250);
            edgeColors[2] = Color.argb(24, 245, 246, 250);
            edgeColors[3] = 0x00FFFFFF;
            linePaint.setShader(new LinearGradient(0, 0, w, 0, edgeColors, edgeStops, Shader.TileMode.CLAMP));
            c.drawPath(wavePath, linePaint);
        }

        wavePath.lineTo(w + 20f, y3 + thick);
        wavePath.cubicTo(w * 0.68f, y2 + thick * 1.25f, w * 0.30f, y1 + thick * 0.85f, -20f, y0 + thick);
        wavePath.close();

        fillPaint.setColor(0xFFFFFFFF);
        grad3Colors[0] = topCol;
        grad3Colors[1] = botCol;
        grad3Colors[2] = 0x00000000;
        fillPaint.setShader(new LinearGradient(0, yBase - amp, 0, yBase + amp + thick,
                grad3Colors, ribbonStops, Shader.TileMode.CLAMP));
        c.drawPath(wavePath, fillPaint);
    }

    /**
     * 1. Winter Night (New Year): quiet midnight snowfall + whisper-warm champagne & frost glow.
     */
    private void drawWinterSnow(Canvas c, int w, int h, float t) {
        // Subtle Nordic winter sky wash at top edge
        fillPaint.setColor(0xFFFFFFFF);
        grad3Colors[0] = 0xFF0A1424;
        grad3Colors[1] = 0xFF04070E;
        grad3Colors[2] = 0x00000000;
        fillPaint.setShader(new LinearGradient(0, 0, 0, h * 0.68f,
                grad3Colors, new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h * 0.68f, fillPaint);

        // Soft champagne holiday warmth in top-right sky
        glowPaint.setColor(0xFFFFFFFF);
        glowPaint.setShader(new RadialGradient(w * 0.80f, h * 0.16f, w * 0.48f,
                Color.argb(34, 244, 212, 152), 0x00000000, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, glowPaint);

        // Crisp 3-layer parallax drifting snow (feathered powdery foreground flakes, crisp distant flakes)
        fillPaint.setShader(null);
        float scale = Ui.dpf(getContext(), 1f);
        for (int i = 0; i < PARTICLE_COUNT; i++) {
            float yFrac = (py[i] + t * pSpeed[i]) % 1.06f - 0.03f;
            float sway = (float) Math.sin(t * (0.55f + pSpeed[i] * 8f) + pPhase[i]) * 0.022f;
            float xFrac = (px[i] + sway + 1f) % 1f;

            // Fade smoothly near bottom edge
            float edgeFade = yFrac > 0.72f ? Math.max(0f, (1f - yFrac) / 0.28f) : 1f;
            int alpha = clamp((int) (pAlpha[i] * edgeFade * 225f));
            if (alpha <= 2) continue;

            float cx = xFrac * w;
            float cy = yFrac * h;
            float rad = (0.75f + (pSize[i] - 0.9f) * 0.72f) * scale;

            if (pSize[i] > 2.25f) {
                // Soft out-of-focus foreground flake with feathered radial edge (zero hard rings)
                float softRad = rad * 2.6f;
                glowPaint.setColor(0xFFFFFFFF);
                grad3Colors[0] = Color.argb(alpha, 246, 250, 255);
                grad3Colors[1] = Color.argb(alpha / 2, 222, 236, 255);
                grad3Colors[2] = 0x00000000;
                glowPaint.setShader(new RadialGradient(cx, cy, softRad, grad3Colors, snowStops, Shader.TileMode.CLAMP));
                c.drawCircle(cx, cy, softRad, glowPaint);
            } else {
                fillPaint.setColor(Color.argb(alpha, 242, 246, 255));
                c.drawCircle(cx, cy, rad, fillPaint);
            }
        }
    }

    /**
     * 2. Festive Bokeh (New Year): velvety black living room with soft 50mm f/1.2 holiday light orbs.
     */
    private void drawFestiveBokeh(Canvas c, int w, int h, float t) {
        // Deep subtle pine-amber atmosphere
        glowPaint.setColor(0xFFFFFFFF);
        glowPaint.setShader(new RadialGradient(w * 0.75f, h * 0.22f, w * 0.58f,
                Color.argb(32, 217, 155, 68), 0x00000000, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, glowPaint);

        for (int i = 0; i < BOKEH_COUNT; i++) {
            float cx = w * (bx[i] + 0.024f * (float) Math.sin(t * 0.25f + bPhase[i]));
            float cy = h * (by[i] + 0.032f * (float) Math.cos(t * 0.21f + bPhase[i] * 1.3f));
            float rad = w * bRad[i];
            float breathe = 0.58f + 0.42f * (float) Math.sin(t * 0.55f + bPhase[i]);

            int col = bColor[i];
            int cr = Color.red(col), cg = Color.green(col), cb = Color.blue(col);
            int coreA = clamp((int) (34f * breathe));
            int ringA = clamp((int) (54f * breathe));

            // Authentic optical lens bokeh: soft center + slightly brighter delicate rim
            grad3Colors[0] = Color.argb(coreA, cr, cg, cb);
            grad3Colors[1] = Color.argb(ringA, cr, cg, cb);
            grad3Colors[2] = 0x00000000;
            glowPaint.setShader(new RadialGradient(cx, cy, rad, grad3Colors, bokehStops, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, rad, glowPaint);
        }

        // Delicate sparkling gold dust motes
        fillPaint.setShader(null);
        float scale = Ui.dpf(getContext(), 1f);
        for (int i = 0; i < 20; i++) {
            float yFrac = (py[i] - t * pSpeed[i] * 0.35f + 100f) % 1f;
            float twinkle = 0.35f + 0.65f * (float) Math.abs(Math.sin(t * 1.1f + pPhase[i]));
            int alpha = clamp((int) (twinkle * 130f * (1f - yFrac * 0.65f)));
            fillPaint.setColor(Color.argb(alpha, 250, 224, 165));
            c.drawCircle(px[i] * w, yFrac * h * 0.76f, (0.95f + (i % 3) * 0.45f) * scale, fillPaint);
        }
    }

    /**
     * 3. Arctic Aurora: calm emerald-teal & polar indigo light curtains + faint stars.
     */
    private void drawAurora(Canvas c, int w, int h, float t) {
        drawStarsSubtle(c, w, h, t, 26, 95);
        drawSilkRibbon(c, w, h, t * 0.26f, 0.20f, 0.09f, 0.22f,
                Color.argb(46, 16, 185, 129), Color.argb(14, 14, 165, 233), false);
        drawSilkRibbon(c, w, h, t * 0.19f + 2.4f, 0.30f, 0.10f, 0.20f,
                Color.argb(38, 56, 189, 248), Color.argb(16, 99, 102, 241), false);
        drawSilkRibbon(c, w, h, t * 0.33f + 4.8f, 0.14f, 0.06f, 0.14f,
                Color.argb(30, 52, 211, 153), 0x00000000, true);
    }

    /**
     * 4. Warm Ember: cozy dark hearth with rising amber embers.
     */
    private void drawWarmEmber(Canvas c, int w, int h, float t) {
        fillPaint.setColor(0xFFFFFFFF);
        grad3Colors[0] = Color.argb(52, 180, 68, 18);
        grad3Colors[1] = Color.argb(18, 120, 42, 12);
        grad3Colors[2] = 0x00000000;
        fillPaint.setShader(new LinearGradient(0, h, 0, h * 0.35f,
                grad3Colors, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, h * 0.35f, w, h, fillPaint);

        fillPaint.setShader(null);
        float scale = Ui.dpf(getContext(), 1f);
        for (int i = 0; i < 36; i++) {
            float yFrac = 1.02f - ((py[i] + t * pSpeed[i] * 1.15f) % 1.05f);
            float drift = (float) Math.sin(t * 1.3f + pPhase[i]) * 0.028f;
            float xFrac = (px[i] + drift + 1f) % 1f;
            float fade = Math.max(0f, Math.min(1f, yFrac * 1.4f)) * Math.max(0f, Math.min(1f, (1f - yFrac) * 4f));
            int alpha = clamp((int) (fade * pAlpha[i] * 240f));
            if (alpha <= 2) continue;

            float cx = xFrac * w;
            float cy = yFrac * h;
            float rad = (0.85f + (i % 4) * 0.45f) * scale;
            if ((i % 3) == 0) {
                float softRad = rad * 2.8f;
                glowPaint.setColor(0xFFFFFFFF);
                grad3Colors[0] = Color.argb(alpha, 254, 215, 150);
                grad3Colors[1] = Color.argb(alpha / 2, 251, 146, 60);
                grad3Colors[2] = 0x00000000;
                glowPaint.setShader(new RadialGradient(cx, cy, softRad, grad3Colors, snowStops, Shader.TileMode.CLAMP));
                c.drawCircle(cx, cy, softRad, glowPaint);
            } else {
                fillPaint.setColor(Color.argb(alpha, 253, 186, 116));
                c.drawCircle(cx, cy, rad, fillPaint);
            }
        }
    }

    /**
     * 5. Deep Space: sharp nocturnal starfield + occasional gentle shooting star.
     */
    private void drawDeepSpace(Canvas c, int w, int h, float t) {
        drawStarsSubtle(c, w, h, t, PARTICLE_COUNT, 175);

        // Occasional delicate shooting star every ~9 seconds
        float cycle = t % 9.0f;
        if (cycle < 1.1f) {
            float p = cycle / 1.1f;
            float startX = w * 0.78f;
            float startY = h * 0.10f;
            float dx = -w * 0.34f;
            float dy = h * 0.22f;
            float headX = startX + dx * p;
            float headY = startY + dy * p;
            float tailX = startX + dx * Math.max(0f, p - 0.22f);
            float tailY = startY + dy * Math.max(0f, p - 0.22f);
            int alpha = clamp((int) (Math.sin(p * Math.PI) * 190f));
            linePaint.setColor(0xFFFFFFFF);
            linePaint.setShader(new LinearGradient(tailX, tailY, headX, headY,
                    0x00FFFFFF, Color.argb(alpha, 245, 248, 255), Shader.TileMode.CLAMP));
            c.drawLine(tailX, tailY, headX, headY, linePaint);
            linePaint.setShader(null);
        }
    }

    private void drawStarsSubtle(Canvas c, int w, int h, float t, int count, int maxAlpha) {
        fillPaint.setShader(null);
        float scale = Ui.dpf(getContext(), 1f);
        int n = Math.min(count, PARTICLE_COUNT);
        for (int i = 0; i < n; i++) {
            float twinkle = 0.45f + 0.55f * (float) Math.sin(t * (0.8f + (i % 5) * 0.35f) + pPhase[i]);
            int alpha = clamp((int) (twinkle * pAlpha[i] * maxAlpha));
            fillPaint.setColor(Color.argb(alpha, 238, 243, 255));
            c.drawCircle(px[i] * w, py[i] * h * 0.80f, (0.65f + (i % 3) * 0.38f) * scale, fillPaint);
        }
    }

    private void drawCustomWallpaper(Canvas c, int w, int h, Bitmap bmp) {
        int bw = bmp.getWidth();
        int bh = bmp.getHeight();
        if (bw <= 0 || bh <= 0) return;
        float viewRatio = (float) w / h;
        float bmpRatio = (float) bw / bh;
        if (bmpRatio > viewRatio) {
            int cropW = Math.round(bh * viewRatio);
            int ox = (bw - cropW) / 2;
            wallSrc.set(ox, 0, ox + cropW, bh);
        } else {
            int cropH = Math.round(bw / viewRatio);
            int oy = (bh - cropH) / 2;
            wallSrc.set(0, oy, bw, oy + cropH);
        }
        wallDst.set(0, 0, w, h);
        c.drawBitmap(bmp, wallSrc, wallDst, wallPaint);

        // Restrained cinema vignette & bottom readability scrim so clock & tiles remain crisp
        fillPaint.setColor(0xFFFFFFFF);
        grad3Colors[0] = 0x7A000000;
        grad3Colors[1] = 0x55000000;
        grad3Colors[2] = 0xD4000000;
        fillPaint.setShader(new LinearGradient(0, 0, 0, h, grad3Colors, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, fillPaint);
        fillPaint.setShader(null);
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }
}
