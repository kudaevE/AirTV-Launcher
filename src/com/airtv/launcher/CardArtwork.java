package com.airtv.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.util.Locale;

/**
 * Hand-crafted dark obsidian studio card artwork for system apps and popular TV apps,
 * plus universal live VPN toggle card rendering and bright-banner nocturnal dimming.
 */
public final class CardArtwork {

    private CardArtwork() {}

    public static final class StyledResult {
        public final Bitmap bitmap;
        public final int accentColor;

        public StyledResult(Bitmap bitmap, int accentColor) {
            this.bitmap = bitmap;
            this.accentColor = accentColor;
        }
    }

    public static StyledResult renderCustomCard(String pkg, int w, int h, boolean darkUnified) {
        if (!darkUnified || pkg == null) return null;
        String p = pkg.toLowerCase(Locale.US);

        if (p.equals("com.google.android.youtube.tv") || p.equals("com.google.android.youtube")) {
            return drawYouTubeDark(w, h, "YouTube");
        }
        if (p.contains("smarttube") || p.equals("com.teamsmart.videomanager.tv")) {
            return drawYouTubeDark(w, h, "SmartTube");
        }
        if (p.equals("com.android.vending")) {
            return drawPlayStoreDark(w, h);
        }
        if (p.contains("sendfilestotv")) {
            return drawSendFilesCard(w, h);
        }
        if (p.contains("lampa")) {
            return drawLampaCard(w, h);
        }
        if (p.contains("torrserve")) {
            return drawTorrServeCard(w, h);
        }
        if (p.contains("settings")) {
            return drawSettingsCard(w, h);
        }
        if (p.contains("deskclock") || p.endsWith(".clock")) {
            return drawClockCard(w, h);
        }
        if (p.contains("documentsui") || p.contains("filemanager")) {
            return drawFilesCard(w, h);
        }
        if (p.contains("tvcenter") || p.contains("livetv")) {
            return drawLiveTvCard(w, h);
        }
        if (p.contains("mediaexplorer") || p.contains("videoplayer")) {
            return drawMediaPlayerCard(w, h);
        }
        // Top-15 popular CIS & global Android TV studio cards
        if (p.contains(".ivi.") || p.equals("ru.ivi.client")) {
            return drawWordmarkCard(w, h, "ivi", 0xFF210E18, 0xFF0C070B, 0x38EA003D, 0xFFEA003D, 0.34f);
        }
        if (p.contains("okko") || p.equals("ru.more.play")) {
            return drawWordmarkCard(w, h, "Okko", 0xFF1A1128, 0xFF0A0810, 0x367C3AED, 0xFF8B5CF6, 0.28f);
        }
        if (p.contains("rt.video") || p.contains("wink")) {
            return drawWordmarkCard(w, h, "Wink", 0xFF22140C, 0xFF0C0907, 0x36FF6B00, 0xFFFF6B00, 0.28f);
        }
        if (p.contains("mtstv") || p.contains("kion")) {
            return drawWordmarkCard(w, h, "KION", 0xFF220E12, 0xFF0C0809, 0x36E11D48, 0xFFE11D48, 0.28f);
        }
        if (p.contains("rutube")) {
            return drawWordmarkCard(w, h, "RUTUBE", 0xFF0E1A22, 0xFF070B10, 0x300284C7, 0xFF38BDF8, 0.22f);
        }
        if (p.contains("tnt_premier") || p.contains(".premier")) {
            return drawWordmarkCard(w, h, "PREMIER", 0xFF1F1A0D, 0xFF0B0A07, 0x34FACC15, 0xFFFACC15, 0.21f);
        }
        if (p.equals("ru.start.android") || p.contains("ru.start")) {
            return drawWordmarkCard(w, h, "START", 0xFF210F12, 0xFF0B0809, 0x34EF4444, 0xFFEF4444, 0.25f);
        }
        if (p.contains("plexapp")) {
            return drawWordmarkCard(w, h, "plex", 0xFF20180B, 0xFF0C0A07, 0x36E5A00D, 0xFFE5A00D, 0.30f);
        }
        if (p.contains("jellyfin")) {
            return drawWordmarkCard(w, h, "Jellyfin", 0xFF141526, 0xFF090A12, 0x34818CF8, 0xFF818CF8, 0.24f);
        }
        if (p.contains("xbmc.kodi")) {
            return drawWordmarkCard(w, h, "KODI", 0xFF0E1B24, 0xFF070C10, 0x340EA5E9, 0xFF38BDF8, 0.27f);
        }
        if (p.contains("videolan.vlc")) {
            return drawWordmarkCard(w, h, "VLC", 0xFF24140B, 0xFF0C0907, 0x38F97316, 0xFFF97316, 0.29f);
        }
        if (p.contains("tvplayer.tv") || p.contains("tivimate")) {
            return drawWordmarkCard(w, h, "TiviMate", 0xFF0F1B24, 0xFF080C10, 0x3038BDF8, 0xFF38BDF8, 0.22f);
        }
        if (p.contains("ottnavigator")) {
            return drawWordmarkCard(w, h, "OTT Nav", 0xFF101D1B, 0xFF080D0C, 0x3014B8A6, 0xFF2DD4BF, 0.22f);
        }
        if (p.contains("vk.store") || p.contains("rustore")) {
            return drawWordmarkCard(w, h, "RuStore", 0xFF0E1826, 0xFF070B12, 0x342563EB, 0xFF3B82F6, 0.23f);
        }
        if (p.contains("amnezia")) {
            return drawWordmarkCard(w, h, "Amnezia", 0xFF1D150D, 0xFF0B0907, 0x34F59E0B, 0xFFF59E0B, 0.22f);
        }
        if (p.contains("byedpi")) {
            return drawWordmarkCard(w, h, "ByeDPI", 0xFF111C18, 0xFF080C0B, 0x3010B981, 0xFF34D399, 0.23f);
        }
        if (p.contains("wireguard") || p.contains("v2ray") || p.contains("hiddify") || p.contains("nekobox")) {
            String tag = p.contains("wireguard") ? "WireGuard" : (p.contains("hiddify") ? "Hiddify" : (p.contains("nekobox") ? "NekoBox" : "v2rayNG"));
            return drawWordmarkCard(w, h, tag, 0xFF121822, 0xFF080B10, 0x3038BDF8, 0xFF38BDF8, 0.20f);
        }
        return null;
    }

    private static StyledResult drawWordmarkCard(int w, int h, String word, int topRgb, int botRgb,
                                                 int spotCol, int accentCol, float sizeFrac) {
        Bitmap bmp = newCardSurface(w, h, topRgb, botRgb, spotCol);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Ui.FONT_MEDIUM);
        p.setTextSize(h * sizeFrac);
        p.setColor(0xFFF5F5F7);
        p.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText(word, w * 0.5f, h * 0.5f - (fm.ascent + fm.descent) * 0.5f, p);

        // Subtle signature accent underline bar
        float barW = w * 0.14f;
        float barH = Math.max(2f, h * 0.025f);
        p.setColor(accentCol);
        c.drawRoundRect(new RectF(w * 0.5f - barW * 0.5f, h * 0.74f, w * 0.5f + barW * 0.5f, h * 0.74f + barH),
                barH, barH, p);
        return new StyledResult(bmp, accentCol);
    }

    /**
     * Softly tones down overly bright / white third-party banners so no single card
     * glares harshly on a pure-black cinema TV home screen.
     */
    public static void applyNocturnalBalanceIfBright(Bitmap bmp) {
        if (bmp == null || !bmp.isMutable()) return;
        try {
            int w = bmp.getWidth();
            int h = bmp.getHeight();
            int stepX = Math.max(1, w / 12);
            int stepY = Math.max(1, h / 8);
            long lumaSum = 0;
            int count = 0;
            for (int y = stepY; y < h - stepY; y += stepY) {
                for (int x = stepX; x < w - stepX; x += stepX) {
                    int px = bmp.getPixel(x, y);
                    int r = (px >> 16) & 0xFF;
                    int g = (px >> 8) & 0xFF;
                    int b = px & 0xFF;
                    lumaSum += (r * 299L + g * 587L + b * 114L) / 1000L;
                    count++;
                }
            }
            if (count > 0) {
                int avgLuma = (int) (lumaSum / count);
                if (avgLuma > 180) {
                    int veilAlpha = Math.min(72, (avgLuma - 165) * 2 / 3);
                    Canvas c = new Canvas(bmp);
                    c.drawColor(Color.argb(veilAlpha, 6, 8, 12));
                }
            }
        } catch (Throwable ignored) {}
    }

    private static Bitmap newCardSurface(int w, int h, int topRgb, int botRgb, int spotColor) {
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);

        p.setShader(new LinearGradient(0, 0, w * 0.4f, h, topRgb, botRgb, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, p);

        if (spotColor != 0) {
            p.setShader(new RadialGradient(w * 0.5f, h * 0.45f, w * 0.55f,
                    spotColor, 0x00000000, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);
        }
        return out;
    }

    private static StyledResult drawYouTubeDark(int w, int h, String label) {
        Bitmap bmp = newCardSurface(w, h, 0xFF181214, 0xFF0B0A0C, 0x30DC2626);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        float cy = h * 0.5f;
        float badgeH = h * 0.33f;
        float badgeW = badgeH * 1.44f;

        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextSize(h * (label.length() > 7 ? 0.21f : 0.25f));
        float txtW = p.measureText(label);
        float gap = w * 0.042f;
        float totalW = badgeW + gap + txtW;
        float startX = (w - totalW) * 0.5f;

        RectF pill = new RectF(startX, cy - badgeH * 0.5f, startX + badgeW, cy + badgeH * 0.5f);
        p.setColor(0xFFE52521);
        c.drawRoundRect(pill, badgeH * 0.28f, badgeH * 0.28f, p);

        Path tri = new Path();
        float triH = badgeH * 0.44f;
        float triW = triH * 0.86f;
        float tcx = pill.centerX() + badgeW * 0.03f;
        tri.moveTo(tcx - triW * 0.45f, cy - triH * 0.5f);
        tri.lineTo(tcx + triW * 0.55f, cy);
        tri.lineTo(tcx - triW * 0.45f, cy + triH * 0.5f);
        tri.close();
        p.setColor(0xFFF8FAFC);
        c.drawPath(tri, p);

        p.setColor(0xFFF5F5F7);
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText(label, startX + badgeW + gap, cy - (fm.ascent + fm.descent) * 0.5f, p);

        return new StyledResult(bmp, 0xFFDC2626);
    }

    private static StyledResult drawPlayStoreDark(int w, int h) {
        Bitmap bmp = newCardSurface(w, h, 0xFF13171D, 0xFF0A0C10, 0x2638BDF8);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        float cy = h * 0.5f;
        float s = h * 0.34f;
        float cx = w * 0.30f;

        Path left = new Path();
        left.moveTo(cx - s * 0.42f, cy - s * 0.52f);
        left.lineTo(cx + s * 0.14f, cy);
        left.lineTo(cx - s * 0.42f, cy + s * 0.52f);
        left.close();
        p.setColor(0xFF38BDF8);
        c.drawPath(left, p);

        Path top = new Path();
        top.moveTo(cx - s * 0.42f, cy - s * 0.52f);
        top.lineTo(cx + s * 0.36f, cy - s * 0.14f);
        top.lineTo(cx + s * 0.14f, cy);
        top.close();
        p.setColor(0xFF34D399);
        c.drawPath(top, p);

        Path bot = new Path();
        bot.moveTo(cx - s * 0.42f, cy + s * 0.52f);
        bot.lineTo(cx + s * 0.14f, cy);
        bot.lineTo(cx + s * 0.36f, cy + s * 0.14f);
        bot.close();
        p.setColor(0xFFF43F5E);
        c.drawPath(bot, p);

        Path tip = new Path();
        tip.moveTo(cx + s * 0.36f, cy - s * 0.14f);
        tip.lineTo(cx + s * 0.58f, cy);
        tip.lineTo(cx + s * 0.36f, cy + s * 0.14f);
        tip.lineTo(cx + s * 0.14f, cy);
        tip.close();
        p.setColor(0xFFFBBF24);
        c.drawPath(tip, p);

        p.setColor(0xFFE5E7EB);
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextSize(h * 0.22f);
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText("Play", cx + s * 0.82f, cy - (fm.ascent + fm.descent) * 0.5f, p);

        return new StyledResult(bmp, 0xFF38BDF8);
    }

    private static StyledResult drawSendFilesCard(int w, int h) {
        Bitmap bmp = newCardSurface(w, h, 0xFF101C21, 0xFF090D10, 0x2814B8A6);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float s = Math.min(w, h) * 0.28f;

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(Math.max(2f, s * 0.14f));

        // Top arrow right
        p.setColor(0xFF2DD4BF);
        c.drawLine(cx - s, cy - s * 0.38f, cx + s, cy - s * 0.38f, p);
        c.drawLine(cx + s * 0.56f, cy - s * 0.78f, cx + s, cy - s * 0.38f, p);
        c.drawLine(cx + s * 0.56f, cy + s * 0.02f, cx + s, cy - s * 0.38f, p);

        // Bottom arrow left
        p.setColor(0xFFE2E8F0);
        c.drawLine(cx + s, cy + s * 0.38f, cx - s, cy + s * 0.38f, p);
        c.drawLine(cx - s * 0.56f, cy - s * 0.02f, cx - s, cy + s * 0.38f, p);
        c.drawLine(cx - s * 0.56f, cy + s * 0.78f, cx - s, cy + s * 0.38f, p);

        return new StyledResult(bmp, 0xFF14B8A6);
    }

    private static StyledResult drawLampaCard(int w, int h) {
        Bitmap bmp = newCardSurface(w, h, 0xFF1D1710, 0xFF0C0A08, 0x32F59E0B);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextSize(h * 0.26f);
        p.setColor(0xFFF5F5F7);
        p.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText("LAMPA", w * 0.5f, h * 0.5f - (fm.ascent + fm.descent) * 0.5f, p);
        return new StyledResult(bmp, 0xFFF59E0B);
    }

    private static StyledResult drawTorrServeCard(int w, int h) {
        Bitmap bmp = newCardSurface(w, h, 0xFF101C18, 0xFF090D0B, 0x2810B981);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextSize(h * 0.22f);
        p.setColor(0xFFE5E7EB);
        p.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText("TorrServe", w * 0.5f, h * 0.5f - (fm.ascent + fm.descent) * 0.5f, p);
        return new StyledResult(bmp, 0xFF10B981);
    }

    private static StyledResult drawSettingsCard(int w, int h) {
        Bitmap bmp = newCardSurface(w, h, 0xFF17191E, 0xFF0C0D10, 0x229CA3AF);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float r = Math.min(w, h) * 0.27f;

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(0xFFD1D5DB);
        p.setStrokeWidth(Math.max(2f, r * 0.13f));
        c.drawCircle(cx, cy, r * 0.44f, p);
        c.drawCircle(cx, cy, r * 0.82f, p);

        for (int i = 0; i < 8; i++) {
            double a = Math.toRadians(i * 45);
            c.drawLine(
                    cx + (float) Math.cos(a) * r * 0.82f,
                    cy + (float) Math.sin(a) * r * 0.82f,
                    cx + (float) Math.cos(a) * r * 1.10f,
                    cy + (float) Math.sin(a) * r * 1.10f, p);
        }
        return new StyledResult(bmp, 0xFF9CA3AF);
    }

    private static StyledResult drawClockCard(int w, int h) {
        Bitmap bmp = newCardSurface(w, h, 0xFF16171B, 0xFF0B0C0F, 0x20D4D4D8);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float r = Math.min(w, h) * 0.32f;

        p.setStyle(Paint.Style.STROKE);
        p.setColor(0x40FFFFFF);
        p.setStrokeWidth(Math.max(1.5f, r * 0.06f));
        c.drawCircle(cx, cy, r, p);

        p.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < 12; i++) {
            double a = Math.toRadians(i * 30 - 90);
            boolean major = (i % 3 == 0);
            p.setColor(major ? 0xFFD4D4D8 : 0x55FFFFFF);
            p.setStrokeWidth(major ? r * 0.075f : r * 0.045f);
            float inner = major ? r * 0.72f : r * 0.80f;
            c.drawLine(cx + (float) Math.cos(a) * inner, cy + (float) Math.sin(a) * inner,
                    cx + (float) Math.cos(a) * r * 0.89f, cy + (float) Math.sin(a) * r * 0.89f, p);
        }

        p.setColor(0xFFF5F5F7);
        p.setStrokeWidth(r * 0.09f);
        c.drawLine(cx, cy, cx - r * 0.36f, cy - r * 0.24f, p);
        p.setStrokeWidth(r * 0.07f);
        c.drawLine(cx, cy, cx + r * 0.44f, cy - r * 0.34f, p);

        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFF97316);
        c.drawCircle(cx, cy, r * 0.10f, p);

        return new StyledResult(bmp, 0xFFA1A1AA);
    }

    private static StyledResult drawFilesCard(int w, int h) {
        Bitmap bmp = newCardSurface(w, h, 0xFF141820, 0xFF0B0D12, 0x2460A5FA);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float cx = w * 0.5f;
        float cy = h * 0.52f;
        float fw = Math.min(w, h) * 0.62f;
        float fh = fw * 0.72f;

        Path folder = new Path();
        float l = cx - fw * 0.5f;
        float t = cy - fh * 0.5f;
        float r = cx + fw * 0.5f;
        float b = cy + fh * 0.5f;
        float cr = fh * 0.16f;

        folder.moveTo(l, t + cr);
        folder.quadTo(l, t, l + cr, t);
        folder.lineTo(l + fw * 0.38f, t);
        folder.lineTo(l + fw * 0.48f, t + fh * 0.17f);
        folder.lineTo(r - cr, t + fh * 0.17f);
        folder.quadTo(r, t + fh * 0.17f, r, t + fh * 0.17f + cr);
        folder.lineTo(r, b - cr);
        folder.quadTo(r, b, r - cr, b);
        folder.lineTo(l + cr, b);
        folder.quadTo(l, b, l, b - cr);
        folder.close();

        p.setStyle(Paint.Style.FILL);
        p.setColor(0x2060A5FA);
        c.drawPath(folder, p);

        p.setStyle(Paint.Style.STROKE);
        p.setColor(0xFFD6E4FF);
        p.setStrokeWidth(Math.max(2f, fw * 0.055f));
        p.setStrokeJoin(Paint.Join.ROUND);
        c.drawPath(folder, p);

        return new StyledResult(bmp, 0xFF60A5FA);
    }

    private static StyledResult drawLiveTvCard(int w, int h) {
        Bitmap bmp = newCardSurface(w, h, 0xFF121722, 0xFF0A0C12, 0x266366F1);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float cx = w * 0.5f;
        float cy = h * 0.48f;
        float bw = Math.min(w, h) * 0.62f;
        float bh = bw * 0.64f;

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(Math.max(2f, bw * 0.055f));
        p.setColor(0xFFE2E8F0);

        RectF screen = new RectF(cx - bw * 0.5f, cy - bh * 0.5f, cx + bw * 0.5f, cy + bh * 0.5f);
        c.drawRoundRect(screen, bh * 0.16f, bh * 0.16f, p);
        c.drawLine(cx - bw * 0.22f, screen.bottom + bh * 0.20f, cx + bw * 0.22f, screen.bottom + bh * 0.20f, p);

        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFEF4444);
        c.drawCircle(cx - bw * 0.18f, cy, bh * 0.10f, p);

        p.setColor(0xFFF5F5F7);
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextSize(bh * 0.36f);
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText("TV", cx - bw * 0.02f, cy - (fm.ascent + fm.descent) * 0.5f, p);

        return new StyledResult(bmp, 0xFF6366F1);
    }

    private static StyledResult drawMediaPlayerCard(int w, int h) {
        Bitmap bmp = newCardSurface(w, h, 0xFF181524, 0xFF0C0A12, 0x2C8B5CF6);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        float cx = w * 0.5f;
        float cy = h * 0.5f;
        float r = Math.min(w, h) * 0.28f;

        p.setStyle(Paint.Style.STROKE);
        p.setColor(0x66C4B5FD);
        p.setStrokeWidth(Math.max(2f, r * 0.09f));
        c.drawCircle(cx, cy, r, p);

        Path tri = new Path();
        float ts = r * 0.56f;
        tri.moveTo(cx - ts * 0.38f, cy - ts * 0.56f);
        tri.lineTo(cx + ts * 0.66f, cy);
        tri.lineTo(cx - ts * 0.38f, cy + ts * 0.56f);
        tri.close();
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFF5F5F7);
        c.drawPath(tri, p);

        return new StyledResult(bmp, 0xFF8B5CF6);
    }

    /**
     * Universal live interactive VPN toggle card (works for Happ, Amnezia, v2rayNG, WireGuard, etc.)
     */
    public static void drawLiveVpnCard(Canvas c, RectF rect, String vpnName,
                                       boolean active, boolean busy, float switchAnim) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        float w = rect.width();
        float h = rect.height();

        int topCol = blendColor(0xFF18191D, 0xFF0E2920, switchAnim);
        int botCol = blendColor(0xFF0C0D10, 0xFF071611, switchAnim);
        p.setShader(new LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
                topCol, botCol, Shader.TileMode.CLAMP));
        c.drawRect(rect, p);

        if (switchAnim > 0.02f) {
            int glowAlpha = (int) (switchAnim * 56f);
            p.setShader(new RadialGradient(rect.right - w * 0.26f, rect.centerY(), w * 0.65f,
                    Color.argb(glowAlpha, 16, 185, 129), 0x00000000, Shader.TileMode.CLAMP));
            c.drawRect(rect, p);
        }
        p.setShader(null);

        float padX = w * 0.11f;
        float padY = h * 0.16f;

        String title = (vpnName != null && !vpnName.isEmpty()) ? vpnName : "VPN";
        p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setTextSize(h * (title.length() > 7 ? 0.19f : 0.24f));
        p.setColor(0xFFF5F5F7);
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText(title, rect.left + padX, rect.top + padY - fm.ascent, p);

        p.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        p.setTextSize(h * 0.145f);
        String statusStr = busy ? (active ? "Отключаем..." : "Подключаем...")
                : (active ? "VPN включён" : "VPN выключен");
        p.setColor(busy ? Ui.COLOR_ACCENT_AMBER : (active ? Ui.COLOR_ACCENT_GREEN : 0xFF8B8F99));
        c.drawText(statusStr, rect.left + padX, rect.bottom - padY, p);

        float swW = w * 0.30f;
        float swH = h * 0.29f;
        float swR = swH * 0.5f;
        RectF track = new RectF(
                rect.right - padX - swW,
                rect.centerY() - swH * 0.5f,
                rect.right - padX,
                rect.centerY() + swH * 0.5f);

        int trackCol = busy ? 0xFF3B82F6 : blendColor(0xFF282B33, 0xFF10B981, switchAnim);
        p.setColor(trackCol);
        c.drawRoundRect(track, swR, swR, p);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, h * 0.014f));
        p.setColor(0x28FFFFFF);
        c.drawRoundRect(track, swR, swR, p);
        p.setStyle(Paint.Style.FILL);

        float knobPad = swH * 0.13f;
        float knobR = swR - knobPad;
        float minX = track.left + knobPad + knobR;
        float maxX = track.right - knobPad - knobR;
        float knobX = minX + (maxX - minX) * switchAnim;
        p.setColor(0xFFF8FAFC);
        c.drawCircle(knobX, track.centerY(), knobR, p);
    }

    private static int blendColor(int c1, int c2, float t) {
        float clamped = Math.max(0f, Math.min(1f, t));
        int r = (int) (Color.red(c1) + (Color.red(c2) - Color.red(c1)) * clamped);
        int g = (int) (Color.green(c1) + (Color.green(c2) - Color.green(c1)) * clamped);
        int b = (int) (Color.blue(c1) + (Color.blue(c2) - Color.blue(c1)) * clamped);
        return Color.rgb(r, g, b);
    }
}
