package com.airtv.launcher;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.View;

/**
 * Tactile single-View cinema card:
 * - Overhead studio-lit two-tone specular glass rim on focus
 * - Smooth upward lift (-7u) + scale (1.085x) + diagonal glass light sweep
 * - Live physical VPN switch card support
 * - Interactive live reorder mode with D-Pad Left/Right arrows
 */
public final class AppTileView extends View {

    public interface TileListener {
        void onTileClick(AppModel app, View anchor);
        void onTileLongClick(AppModel app, View anchor);
        void onTileFocused(AppModel app, int accentColor, View anchor);
        boolean onTileMoveKey(AppModel app, int keyCode);
    }

    private final AppModel app;
    private final TileListener listener;
    private final Prefs prefs;
    private final boolean hideLabelOnFocus;
    private final int cardW;
    private final int cardH;
    private final int pad;
    private final int labelAreaH;
    private final float cornerRadius;
    private final float focusStrokeW;
    private final float liftPx;

    private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint moveBadgePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    private final RectF cardRect = new RectF();
    private final RectF borderRect = new RectF();
    private final RectF shadowRect = new RectF();
    private final Path clipPath = new Path();
    private final Rect srcRect = new Rect();
    private final RectF dstRect = new RectF();

    private Bitmap bitmap;
    private int accentColor = 0xFF9CA3AF;
    private CharSequence ellipsizedLabel;
    private boolean focusedState;
    private boolean moveMode;
    private boolean longPressHandled;

    private ValueAnimator sheenAnim;
    private float sheenProgress = -1f;

    private boolean vpnCardMode;
    private String vpnLabel = "Happ";
    private boolean vpnActive;
    private boolean vpnBusy;
    private float vpnSwitchAnim;
    private ValueAnimator vpnAnimator;

    private boolean hdmiCardMode;
    private String hdmiLabel = "HDMI";
    private int digitBadge = 0; // 1..9 when shown on Favorites tiles
    private boolean lockedBadge;
    private final TextPaint badgeTextPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF badgeRect = new RectF();

    public AppTileView(Context context, AppModel app, Prefs prefs, int cardW, int cardH,
                       boolean hideLabelOnFocus, TileListener listener) {
        super(context);
        this.app = app;
        this.prefs = prefs;
        this.hideLabelOnFocus = hideLabelOnFocus;
        this.listener = listener;
        this.cardW = cardW;
        this.cardH = cardH;
        this.pad = Ui.dp(context, 6);
        this.labelAreaH = (prefs != null && prefs.isHideCardLabels()) ? Ui.dp(context, 8) : Ui.dp(context, 25);
        this.cornerRadius = Ui.dpf(context, 13);
        this.focusStrokeW = Ui.dpf(context, 1.6f);
        this.liftPx = Ui.dpf(context, 7);

        setFocusable(true);
        setFocusableInTouchMode(true);
        setClickable(true);
        setLongClickable(true);

        borderPaint.setStyle(Paint.Style.STROKE);
        shadowPaint.setColor(0x88000000);

        textPaint.setTypeface(Ui.FONT_MEDIUM);
        textPaint.setTextSize(Ui.dpf(context, 12.2f));
        textPaint.setTextAlign(Paint.Align.CENTER);
        this.ellipsizedLabel = TextUtils.ellipsize(app.label, textPaint, cardW - Ui.dp(context, 6), TextUtils.TruncateAt.END);

        moveBadgePaint.setTypeface(Ui.FONT_MEDIUM);
        moveBadgePaint.setTextSize(Ui.dpf(context, 11.5f));
        moveBadgePaint.setTextAlign(Paint.Align.CENTER);
        moveBadgePaint.setColor(Ui.COLOR_ACCENT);

        badgeTextPaint.setTypeface(Ui.FONT_MEDIUM);
        badgeTextPaint.setTextSize(Ui.dpf(context, 10.5f));
        badgeTextPaint.setTextAlign(Paint.Align.CENTER);
        badgeTextPaint.setFontFeatureSettings("tnum");

        setOnClickListener(v -> {
            if (listener != null) listener.onTileClick(app, this);
        });
        setOnLongClickListener(v -> {
            if (listener != null) listener.onTileLongClick(app, this);
            return true;
        });
    }

    public AppModel getApp() { return app; }
    public int getCardWidthPx() { return cardW; }
    public int getCardHeightPx() { return cardH; }
    public int getAccentColor() { return accentColor; }
    public boolean isVpnCardMode() { return vpnCardMode; }
    public boolean isHdmiCardMode() { return hdmiCardMode; }
    public boolean isMoveMode() { return moveMode; }

    public void setDigitBadge(int digit) {
        if (this.digitBadge != digit) {
            this.digitBadge = digit;
            invalidate();
        }
    }

    public void setLockedBadge(boolean locked) {
        if (this.lockedBadge != locked) {
            this.lockedBadge = locked;
            invalidate();
        }
    }

    public void setHdmiCardMode(String label) {
        this.hdmiCardMode = true;
        this.hdmiLabel = (label != null && !label.isEmpty()) ? label : "HDMI";
        this.accentColor = 0xFF38BDF8;
        invalidate();
    }

    public void setMoveMode(boolean moving) {
        if (this.moveMode != moving) {
            this.moveMode = moving;
            invalidate();
        }
    }

    public void bindCard(Bitmap bmp, int accent) {
        this.bitmap = bmp;
        this.accentColor = accent;
        if (focusedState && listener != null) {
            listener.onTileFocused(app, accentColor, this);
        }
        invalidate();
    }

    public void clearBitmapReference() {
        this.bitmap = null;
        invalidate();
    }

    public boolean hasBitmap() {
        return bitmap != null && !bitmap.isRecycled();
    }

    public String getExpectedKey(boolean darkUnified) {
        return app.packageName + "_" + cardW + "x" + cardH + "_" + (darkUnified ? "d" : "o");
    }

    public void setVpnCardState(boolean isVpn, String label, boolean active, boolean busy, boolean animate) {
        boolean changed = (this.vpnCardMode != isVpn || this.vpnActive != active || this.vpnBusy != busy);
        this.vpnCardMode = isVpn;
        if (label != null && !label.isEmpty()) this.vpnLabel = label;
        this.vpnActive = active;
        this.vpnBusy = busy;
        if (isVpn) {
            this.accentColor = active ? 0xFF10B981 : 0xFF71717A;
            float target = active ? 1f : 0f;
            if (animate && isAttachedToWindow()) {
                if (vpnAnimator != null) vpnAnimator.cancel();
                vpnAnimator = ValueAnimator.ofFloat(vpnSwitchAnim, target);
                vpnAnimator.setDuration(220);
                vpnAnimator.setInterpolator(Ui.CINEMA_EASE);
                vpnAnimator.addUpdateListener(a -> {
                    vpnSwitchAnim = (Float) a.getAnimatedValue();
                    invalidate();
                });
                vpnAnimator.start();
            } else {
                vpnSwitchAnim = target;
            }
            if (focusedState && changed && listener != null) {
                listener.onTileFocused(app, accentColor, this);
            }
            invalidate();
        }
    }

    public void playEntrance(int delayMs) {
        setAlpha(0f);
        setTranslationY(Ui.dpf(getContext(), 14));
        animate()
                .alpha(1f)
                .translationY(focusedState ? -liftPx : 0f)
                .setStartDelay(delayMs)
                .setDuration(240)
                .setInterpolator(Ui.CINEMA_EASE)
                .start();
    }

    private void triggerSheenSweep() {
        if (sheenAnim != null) sheenAnim.cancel();
        sheenAnim = ValueAnimator.ofFloat(0f, 1f);
        sheenAnim.setDuration(440);
        sheenAnim.setInterpolator(Ui.CINEMA_EASE);
        sheenAnim.addUpdateListener(a -> {
            sheenProgress = (Float) a.getAnimatedValue();
            invalidate();
        });
        sheenAnim.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (sheenAnim != null) { sheenAnim.cancel(); sheenAnim = null; }
        if (vpnAnimator != null) { vpnAnimator.cancel(); vpnAnimator = null; }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(cardW + pad * 2, cardH + labelAreaH + pad * 2);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        cardRect.set(pad, pad, pad + cardW, pad + cardH);
        float half = focusStrokeW * 0.5f;
        borderRect.set(cardRect.left + half, cardRect.top + half, cardRect.right - half, cardRect.bottom - half);
        shadowRect.set(cardRect.left + Ui.dpf(getContext(), 6), cardRect.top + Ui.dpf(getContext(), 10),
                cardRect.right - Ui.dpf(getContext(), 6), cardRect.bottom + Ui.dpf(getContext(), 10));
        clipPath.reset();
        clipPath.addRoundRect(cardRect, cornerRadius, cornerRadius, Path.Direction.CW);
        setPivotX(w * 0.5f);
        setPivotY(pad + cardH * 0.5f);
    }

    @Override
    protected void onFocusChanged(boolean gainFocus, int direction, Rect previouslyFocusedRect) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
        focusedState = gainFocus;
        animate()
                .scaleX(gainFocus ? 1.085f : 1.0f)
                .scaleY(gainFocus ? 1.085f : 1.0f)
                .translationY(gainFocus ? -liftPx : 0f)
                .setDuration(gainFocus ? 185 : 140)
                .setInterpolator(Ui.CINEMA_EASE)
                .start();
        setZ(gainFocus ? 12f : 0f);

        if (gainFocus) {
            Ui.playClick(this, prefs);
            if (prefs == null || prefs.isCardSheen()) {
                triggerSheenSweep();
            }
            if (listener != null) listener.onTileFocused(app, accentColor, this);
        } else {
            if (sheenAnim != null) sheenAnim.cancel();
            sheenProgress = -1f;
            moveMode = false;
        }
        invalidate();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (moveMode && listener != null) {
            if (listener.onTileMoveKey(app, keyCode)) return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MENU
                || keyCode == KeyEvent.KEYCODE_BUTTON_X
                || keyCode == KeyEvent.KEYCODE_BUTTON_Y) {
            if (listener != null) listener.onTileLongClick(app, this);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            if (event.getRepeatCount() == 0) {
                longPressHandled = false;
                event.startTracking();
                animate().scaleX(1.03f).scaleY(1.03f).setDuration(65).start();
                return true;
            }
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyLongPress(int keyCode, KeyEvent event) {
        if (moveMode) return true;
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            longPressHandled = true;
            if (focusedState) animate().scaleX(1.085f).scaleY(1.085f).setDuration(100).start();
            if (listener != null) listener.onTileLongClick(app, this);
            return true;
        }
        return super.onKeyLongPress(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (moveMode) return true;
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            if (focusedState) animate().scaleX(1.085f).scaleY(1.085f).setDuration(110).start();
            if (!longPressHandled && event.isTracking() && !event.isCanceled()) {
                Ui.playConfirm(this, prefs);
                if (listener != null) listener.onTileClick(app, this);
            }
            longPressHandled = false;
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (focusedState) {
            canvas.drawRoundRect(shadowRect, cornerRadius, cornerRadius, shadowPaint);
        }

        int save = canvas.save();
        canvas.clipPath(clipPath);

        if (vpnCardMode) {
            CardArtwork.drawLiveVpnCard(canvas, cardRect, vpnLabel, vpnActive, vpnBusy, vpnSwitchAnim);
        } else if (hdmiCardMode) {
            fillPaint.setShader(new LinearGradient(cardRect.left, cardRect.top, cardRect.right, cardRect.bottom,
                    0xFF151C28, 0xFF0C1018, Shader.TileMode.CLAMP));
            canvas.drawRect(cardRect, fillPaint);
            fillPaint.setShader(null);
            badgeTextPaint.setColor(0xFF38BDF8);
            badgeTextPaint.setTextSize(Ui.dpf(getContext(), 11f));
            canvas.drawText("HDMI", cardRect.centerX(), cardRect.centerY() - Ui.dpf(getContext(), 6), badgeTextPaint);
            badgeTextPaint.setColor(0xFFF5F5F7);
            badgeTextPaint.setTextSize(Ui.dpf(getContext(), 15.5f));
            CharSequence hTxt = TextUtils.ellipsize(hdmiLabel, badgeTextPaint, cardRect.width() - Ui.dp(getContext(), 18), TextUtils.TruncateAt.END);
            canvas.drawText(hTxt, 0, hTxt.length(), cardRect.centerX(), cardRect.centerY() + Ui.dpf(getContext(), 14), badgeTextPaint);
            badgeTextPaint.setTextSize(Ui.dpf(getContext(), 10.5f));
        } else if (bitmap != null && !bitmap.isRecycled()) {
            srcRect.set(0, 0, bitmap.getWidth(), bitmap.getHeight());
            dstRect.set(cardRect);
            canvas.drawBitmap(bitmap, srcRect, dstRect, bmpPaint);
        } else {
            fillPaint.setColor(0xFF111216);
            canvas.drawRect(cardRect, fillPaint);
        }

        if (!focusedState) {
            fillPaint.setColor(0x34000000);
            canvas.drawRect(cardRect, fillPaint);
        } else if (sheenProgress >= 0f && sheenProgress < 0.99f) {
            float span = cardRect.width() + cardRect.height();
            float offset = -cardRect.height() + span * sheenProgress * 1.15f;
            float band = cardRect.width() * 0.28f;
            float x1 = cardRect.left + offset;
            float y1 = cardRect.top;
            float x2 = x1 + band;
            float y2 = cardRect.bottom;
            int peakAlpha = (int) (Math.sin(sheenProgress * Math.PI) * 68f);
            sheenPaint.setShader(new LinearGradient(x1, y1, x2, y2,
                    new int[]{0x00FFFFFF, (peakAlpha << 24) | 0xFFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRect(cardRect, sheenPaint);
        }

        // Subtle digit shortcut badge (1..9) on Favorites + tiny lock indicator for PIN-locked apps
        if (digitBadge >= 1 && digitBadge <= 9 && !moveMode
                && (prefs == null || (prefs.isDigitShortcuts() && prefs.isShowDigitBadges()))) {
            float bs = Ui.dpf(getContext(), 18f);
            float m = Ui.dpf(getContext(), 7f);
            float bx = vpnCardMode ? (cardRect.right - m - bs) : (cardRect.left + m);
            badgeRect.set(bx, cardRect.top + m, bx + bs, cardRect.top + m + bs);
            fillPaint.setColor(focusedState ? 0xE6FFFFFF : 0x99101218);
            canvas.drawRoundRect(badgeRect, Ui.dpf(getContext(), 5.5f), Ui.dpf(getContext(), 5.5f), fillPaint);
            badgeTextPaint.setColor(focusedState ? 0xFF0A0B0E : 0xD8F5F5F7);
            badgeTextPaint.setTextSize(Ui.dpf(getContext(), 10.5f));
            Paint.FontMetrics fm = badgeTextPaint.getFontMetrics();
            float cy = badgeRect.centerY() - (fm.ascent + fm.descent) * 0.5f;
            canvas.drawText(String.valueOf(digitBadge), badgeRect.centerX(), cy, badgeTextPaint);
        }
        if (lockedBadge && !moveMode) {
            float bs = Ui.dpf(getContext(), 20f);
            float m = Ui.dpf(getContext(), 7f);
            badgeRect.set(cardRect.right - m - bs, cardRect.top + m, cardRect.right - m, cardRect.top + m + bs);
            fillPaint.setColor(0xB8101218);
            canvas.drawRoundRect(badgeRect, Ui.dpf(getContext(), 6f), Ui.dpf(getContext(), 6f), fillPaint);
            badgeTextPaint.setColor(Ui.COLOR_ACCENT_AMBER);
            badgeTextPaint.setTextSize(Ui.dpf(getContext(), 10.5f));
            Paint.FontMetrics fm = badgeTextPaint.getFontMetrics();
            float cy = badgeRect.centerY() - (fm.ascent + fm.descent) * 0.5f;
            canvas.drawText("🔒", badgeRect.centerX(), cy, badgeTextPaint);
        }

        canvas.restoreToCount(save);

        // Two-tone overhead studio specular rim + subtle colored aura halo on focus
        if (moveMode) {
            borderPaint.setShader(null);
            borderPaint.setColor(Ui.COLOR_ACCENT);
            borderPaint.setStrokeWidth(Ui.dpf(getContext(), 2.2f));
            canvas.drawRoundRect(borderRect, cornerRadius, cornerRadius, borderPaint);
        } else if (focusedState) {
            if (prefs == null || prefs.isCardSheen()) {
                borderPaint.setShader(null);
                borderPaint.setColor((0x38 << 24) | (accentColor & 0x00FFFFFF));
                borderPaint.setStrokeWidth(Ui.dpf(getContext(), 5.0f));
                canvas.drawRoundRect(borderRect, cornerRadius, cornerRadius, borderPaint);
            }
            borderPaint.setColor(0xFFFFFFFF);
            borderPaint.setShader(new LinearGradient(0, borderRect.top, 0, borderRect.bottom,
                    0xFFFFFFFF, 0x99FFFFFF, Shader.TileMode.CLAMP));
            borderPaint.setStrokeWidth(Ui.dpf(getContext(), 2.0f));
            canvas.drawRoundRect(borderRect, cornerRadius, cornerRadius, borderPaint);
            borderPaint.setShader(null);
        } else {
            borderPaint.setShader(null);
            borderPaint.setColor(0x18FFFFFF);
            borderPaint.setStrokeWidth(Math.max(1f, Ui.dpf(getContext(), 0.85f)));
            canvas.drawRoundRect(borderRect, cornerRadius, cornerRadius, borderPaint);
        }

        float textY = cardRect.bottom + Ui.dpf(getContext(), 16.5f);
        boolean hideAllLabels = prefs != null && prefs.isHideCardLabels();
        if (moveMode) {
            moveBadgePaint.setColor(Ui.COLOR_ACCENT);
            canvas.drawText("◀   OK   ▶", cardRect.centerX(), cardRect.bottom - Ui.dpf(getContext(), 8f), moveBadgePaint);
        } else if (!hideAllLabels && !(focusedState && hideLabelOnFocus)) {
            textPaint.setColor(focusedState ? Ui.COLOR_TEXT_PRIMARY : Ui.COLOR_TEXT_MUTED);
            canvas.drawText(ellipsizedLabel, 0, ellipsizedLabel.length(), cardRect.centerX(), textY, textPaint);
        }
    }
}
