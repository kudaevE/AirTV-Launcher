package com.airtv.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Modular Music & Yandex Music (KinoPoisk) widget:
 * 1) Quiet top-rail pill: 1-click opens kpatv://music when idle, or opens rich player overlay when playing.
 * 2) Restrained Hero cinema mini-player card (appears opposite the clock ONLY when a music session is active):
 *    album art + track/artist + tactile ⏮ ⏯ ⏭ ↗ D-Pad controls.
 */
public final class MusicModule implements ModuleRegistry.TopModule {

    private View pillView;
    private View pillDot;
    private Ui.GlyphView pillIcon;
    private TextView pillLabel;
    private boolean pillFocused;

    private LinearLayout heroCard;
    private CoverArtView heroCover;
    private View heroLiveDot;
    private TextView heroTitle;
    private TextView heroArtist;
    private Ui.GlyphView heroPlayGlyph;
    private final List<View> heroControlButtons = new ArrayList<>();
    private View heroPrimaryButton;

    // Live overlay references (null when overlay not showing)
    private CoverArtView overlayCover;
    private TextView overlayTitle;
    private TextView overlayArtist;
    private Ui.GlyphView overlayPlayGlyph;
    private TextView overlayPlayLabel;

    private MainActivity hostRef;
    private final MediaControlHub.Listener hubListener = this::applyTrackState;

    @Override
    public String getId() {
        return "music";
    }

    @Override
    public boolean isEnabled(Prefs prefs) {
        return prefs.isShowMusic();
    }

    @Override
    public View createView(Context ctx, MainActivity host) {
        this.hostRef = host;

        LinearLayout item = new LinearLayout(ctx);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setFocusable(true);
        item.setFocusableInTouchMode(true);
        item.setClickable(true);
        item.setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 7), Ui.dp(ctx, 11), Ui.dp(ctx, 7));
        item.setBackground(Ui.createQuietRailBackground(ctx));

        pillDot = new View(ctx);
        pillDot.setBackground(Ui.createDotDrawable(Ui.COLOR_ACCENT_GREEN));
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 6), Ui.dp(ctx, 6));
        dLp.rightMargin = Ui.dp(ctx, 6);
        pillDot.setVisibility(View.GONE);
        item.addView(pillDot, dLp);

        pillIcon = new Ui.GlyphView(ctx, Ui.GlyphView.ICON_MUSIC, Ui.COLOR_TEXT_SECONDARY);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 16), Ui.dp(ctx, 16));
        iLp.rightMargin = Ui.dp(ctx, 6);
        item.addView(pillIcon, iLp);

        pillLabel = new TextView(ctx);
        pillLabel.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(pillLabel, 12.8f);
        pillLabel.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_SECONDARY));
        pillLabel.setDuplicateParentStateEnabled(true);
        pillLabel.setSingleLine(true);
        pillLabel.setEllipsize(TextUtils.TruncateAt.END);
        pillLabel.setMaxWidth(Ui.dp(ctx, 140));
        pillLabel.setText(I18n.t("Музыка", "Music"));
        item.addView(pillLabel);

        item.setOnFocusChangeListener((v, hasFocus) -> {
            pillFocused = hasFocus;
            Ui.animateFocusScale(v, hasFocus, 1.04f);
            updatePillTints(MediaControlHub.get().getState());
        });

        item.setOnClickListener(v -> {
            MediaControlHub.TrackState st = MediaControlHub.get().getState();
            if (st.active) {
                openOverlay(ctx, host, item);
            } else {
                MediaControlHub.openYandexMusic(ctx);
            }
        });

        item.setOnLongClickListener(v -> {
            MediaControlHub.TrackState st = MediaControlHub.get().getState();
            if (st.active) {
                MediaControlHub.get().togglePlayPause(ctx);
            } else {
                openOverlay(ctx, host, item);
            }
            return true;
        });

        this.pillView = item;
        item.setVisibility(View.GONE);
        applyTrackState(MediaControlHub.get().getState());
        return item;
    }

    /**
     * Builds the restrained Hero cinema mini-player card positioned opposite the clock.
     * Hidden (GONE) whenever no music session is active so Screen 1 stays completely uncluttered.
     */
    public View createHeroWidget(Context ctx, MainActivity host) {
        this.hostRef = host;
        heroControlButtons.clear();

        heroCard = new LinearLayout(ctx);
        heroCard.setOrientation(LinearLayout.VERTICAL);
        heroCard.setClipChildren(false);
        heroCard.setClipToPadding(false);

        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(Ui.dpf(ctx, 16));
        bg.setColor(0xD60E1015);
        bg.setStroke(Math.max(1, Ui.dp(ctx, 0.9f)), 0x1EFFFFFF);
        heroCard.setBackground(bg);
        heroCard.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 11), Ui.dp(ctx, 12), Ui.dp(ctx, 10));
        heroCard.setVisibility(View.GONE);

        // Top info row: album art + track title + artist
        LinearLayout infoRow = new LinearLayout(ctx);
        infoRow.setOrientation(LinearLayout.HORIZONTAL);
        infoRow.setGravity(Gravity.CENTER_VERTICAL);
        heroCard.addView(infoRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        int artSize = Ui.dp(ctx, 44);
        heroCover = new CoverArtView(ctx);
        LinearLayout.LayoutParams artLp = new LinearLayout.LayoutParams(artSize, artSize);
        artLp.rightMargin = Ui.dp(ctx, 11);
        infoRow.addView(heroCover, artLp);

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);
        infoRow.addView(textCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout titleLine = new LinearLayout(ctx);
        titleLine.setOrientation(LinearLayout.HORIZONTAL);
        titleLine.setGravity(Gravity.CENTER_VERTICAL);
        textCol.addView(titleLine);

        heroLiveDot = new View(ctx);
        heroLiveDot.setBackground(Ui.createDotDrawable(Ui.COLOR_ACCENT_GREEN));
        LinearLayout.LayoutParams ldLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 6), Ui.dp(ctx, 6));
        ldLp.rightMargin = Ui.dp(ctx, 6);
        titleLine.addView(heroLiveDot, ldLp);

        heroTitle = new TextView(ctx);
        heroTitle.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(heroTitle, 13.2f);
        heroTitle.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        heroTitle.setSingleLine(true);
        heroTitle.setEllipsize(TextUtils.TruncateAt.END);
        titleLine.addView(heroTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        heroArtist = new TextView(ctx);
        heroArtist.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(heroArtist, 11.4f);
        heroArtist.setTextColor(Ui.COLOR_TEXT_SECONDARY);
        heroArtist.setSingleLine(true);
        heroArtist.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        arLp.topMargin = Ui.dp(ctx, 2);
        textCol.addView(heroArtist, arLp);

        // Tactile transport controls row: ⏮  ⏯  ⏭  ↗
        LinearLayout controls = new LinearLayout(ctx);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setClipChildren(false);
        controls.setClipToPadding(false);
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cLp.topMargin = Ui.dp(ctx, 10);
        heroCard.addView(controls, cLp);

        View prevBtn = buildTransportBtn(ctx, Ui.GlyphView.ICON_PREV, () -> {
            Ui.playClick(heroCard, host.getPrefs());
            MediaControlHub.get().skipPrevious(ctx);
        });
        Ui.GlyphView[] playGlyphHolder = new Ui.GlyphView[1];
        View playBtn = buildTransportBtnWithRef(ctx, Ui.GlyphView.ICON_PLAY, playGlyphHolder, () -> {
            Ui.playClick(heroCard, host.getPrefs());
            MediaControlHub.get().togglePlayPause(ctx);
        });
        heroPlayGlyph = playGlyphHolder[0];
        View nextBtn = buildTransportBtn(ctx, Ui.GlyphView.ICON_NEXT, () -> {
            Ui.playClick(heroCard, host.getPrefs());
            MediaControlHub.get().skipNext(ctx);
        });
        View openBtn = buildTransportBtn(ctx, Ui.GlyphView.ICON_OPEN_EXT, () -> {
            Ui.playClick(heroCard, host.getPrefs());
            MediaControlHub.get().openActivePlayerOrYandexMusic(ctx);
        });

        int btnGap = Ui.dp(ctx, 6);
        addControlBtn(controls, prevBtn, 0);
        addControlBtn(controls, playBtn, btnGap);
        addControlBtn(controls, nextBtn, btnGap);
        addControlBtn(controls, openBtn, btnGap);
        heroPrimaryButton = playBtn;

        applyTrackState(MediaControlHub.get().getState());
        return heroCard;
    }

    private void addControlBtn(LinearLayout parent, View btn, int leftMargin) {
        if (btn.getId() == View.NO_ID) btn.setId(View.generateViewId());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(parent.getContext(), 32), 1f);
        lp.leftMargin = leftMargin;
        parent.addView(btn, lp);
        heroControlButtons.add(btn);
    }

    public boolean isHeroVisible() {
        return heroCard != null && heroCard.getVisibility() == View.VISIBLE;
    }

    public View getHeroPrimaryFocusView() {
        return heroPrimaryButton;
    }

    public List<View> getHeroControlButtons() {
        return heroControlButtons;
    }

    public void openOverlay(Context ctx, MainActivity host, View returnFocus) {
        host.showOverlay(buildMusicOverlay(ctx, host), returnFocus);
    }

    private View buildMusicOverlay(Context ctx, MainActivity host) {
        MediaControlHub.TrackState st = MediaControlHub.get().getState();
        boolean listenerOn = AirMediaListenerService.isEnabled(ctx);

        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 20));
        panel.setPadding(Ui.dp(ctx, 24), Ui.dp(ctx, 22), Ui.dp(ctx, 24), Ui.dp(ctx, 20));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 500), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                panelW, FrameLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        // Top artwork + metadata block
        LinearLayout topRow = new LinearLayout(ctx);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        trLp.bottomMargin = Ui.dp(ctx, 18);
        panel.addView(topRow, trLp);

        int bigArt = Ui.dp(ctx, 76);
        overlayCover = new CoverArtView(ctx);
        overlayCover.setArtwork(st.artwork);
        LinearLayout.LayoutParams oaLp = new LinearLayout.LayoutParams(bigArt, bigArt);
        oaLp.rightMargin = Ui.dp(ctx, 16);
        topRow.addView(overlayCover, oaLp);

        LinearLayout metaCol = new LinearLayout(ctx);
        metaCol.setOrientation(LinearLayout.VERTICAL);
        topRow.addView(metaCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView badge = new TextView(ctx);
        badge.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(badge, 11.5f);
        badge.setTextColor(st.playing ? Ui.COLOR_ACCENT_GREEN : Ui.COLOR_TEXT_MUTED);
        badge.setText(resolveSourceLabel(st));
        metaCol.addView(badge);

        overlayTitle = new TextView(ctx);
        overlayTitle.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(overlayTitle, 18f);
        overlayTitle.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        overlayTitle.setMaxLines(2);
        overlayTitle.setEllipsize(TextUtils.TruncateAt.END);
        overlayTitle.setText(st.active ? st.title : I18n.t("Музыка не воспроизводится", "Nothing playing"));
        LinearLayout.LayoutParams otLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        otLp.topMargin = Ui.dp(ctx, 3);
        metaCol.addView(overlayTitle, otLp);

        overlayArtist = new TextView(ctx);
        overlayArtist.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(overlayArtist, 13.5f);
        overlayArtist.setTextColor(Ui.COLOR_TEXT_SECONDARY);
        overlayArtist.setSingleLine(true);
        overlayArtist.setEllipsize(TextUtils.TruncateAt.END);
        overlayArtist.setText(st.active
                ? (st.artist.isEmpty() ? I18n.t("Яндекс Музыка", "Yandex Music") : st.artist)
                : I18n.t("Откройте Яндекс Музыку в Кинопоиске", "Open Yandex Music in KinoPoisk"));
        LinearLayout.LayoutParams oarLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        oarLp.topMargin = Ui.dp(ctx, 2);
        metaCol.addView(overlayArtist, oarLp);

        // Large transport control strip
        LinearLayout controls = new LinearLayout(ctx);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams ctlLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ctlLp.bottomMargin = Ui.dp(ctx, 14);
        panel.addView(controls, ctlLp);

        View prevBtn = buildLabeledTransportBtn(ctx, Ui.GlyphView.ICON_PREV, I18n.t("Назад", "Prev"), null, null,
                () -> MediaControlHub.get().skipPrevious(ctx));
        Ui.GlyphView[] opGlyph = new Ui.GlyphView[1];
        TextView[] opLabel = new TextView[1];
        View playBtn = buildLabeledTransportBtn(ctx,
                st.playing ? Ui.GlyphView.ICON_PAUSE : Ui.GlyphView.ICON_PLAY,
                st.playing ? I18n.t("Пауза", "Pause") : I18n.t("Играть", "Play"),
                opGlyph, opLabel, () -> MediaControlHub.get().togglePlayPause(ctx));
        overlayPlayGlyph = opGlyph[0];
        overlayPlayLabel = opLabel[0];
        View nextBtn = buildLabeledTransportBtn(ctx, Ui.GlyphView.ICON_NEXT, I18n.t("Дальше", "Next"), null, null,
                () -> MediaControlHub.get().skipNext(ctx));

        int gap = Ui.dp(ctx, 8);
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, Ui.dp(ctx, 42), 1f);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, Ui.dp(ctx, 42), 1.3f);
        b2.leftMargin = gap;
        LinearLayout.LayoutParams b3 = new LinearLayout.LayoutParams(0, Ui.dp(ctx, 42), 1f);
        b3.leftMargin = gap;
        controls.addView(prevBtn, b1);
        controls.addView(playBtn, b2);
        controls.addView(nextBtn, b3);

        // Open Yandex Music / Active Player
        View openRow = addOverlayRow(ctx, panel, true,
                I18n.t("Открыть Яндекс Музыку (Кинопоиск)", "Open Yandex Music (KinoPoisk)"), "kpatv ›", () -> {
                    host.dismissOverlay();
                    MediaControlHub.openYandexMusic(ctx);
                });

        if (!listenerOn) {
            addOverlayRow(ctx, panel, true,
                    I18n.t("Включить отображение треков и обложек", "Enable live track & cover display"),
                    I18n.t("1 клик", "1-click"), () -> {
                        Toast.makeText(ctx, I18n.t("Включаем доступ к трекам...", "Enabling live media access..."),
                                Toast.LENGTH_SHORT).show();
                        LocalAdb.enableMediaListenerAsync(ctx, res -> {
                            Toast.makeText(ctx, res.message, Toast.LENGTH_LONG).show();
                            MediaControlHub.get().start(ctx);
                            host.showOverlay(buildMusicOverlay(ctx, host), null);
                        });
                    });
        }

        addOverlayRow(ctx, panel, true, I18n.t("Закрыть", "Close"), "", host::dismissOverlay);

        View firstFocus = st.active ? playBtn : openRow;
        firstFocus.post(firstFocus::requestFocus);
        return backdrop;
    }

    private View buildTransportBtn(Context ctx, int glyph, Runnable action) {
        return buildTransportBtnWithRef(ctx, glyph, null, action);
    }

    private View buildTransportBtnWithRef(Context ctx, int glyph, Ui.GlyphView[] outGlyph, Runnable action) {
        FrameLayout btn = new FrameLayout(ctx);
        btn.setFocusable(true);
        btn.setFocusableInTouchMode(true);
        btn.setClickable(true);
        btn.setBackground(Ui.createRowItemBackground(ctx, 9));

        Ui.GlyphView iv = new Ui.GlyphView(ctx, glyph, Ui.COLOR_TEXT_PRIMARY);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.dp(ctx, 15), Ui.dp(ctx, 15));
        lp.gravity = Gravity.CENTER;
        btn.addView(iv, lp);
        if (outGlyph != null) outGlyph[0] = iv;

        btn.setOnFocusChangeListener((v, hasFocus) -> {
            Ui.animateFocusScale(v, hasFocus, 1.06f);
            iv.setTint(hasFocus ? Ui.COLOR_TEXT_ON_LIGHT : Ui.COLOR_TEXT_PRIMARY);
        });
        btn.setOnClickListener(v -> action.run());
        return btn;
    }

    private View buildLabeledTransportBtn(Context ctx, int glyph, String label,
                                          Ui.GlyphView[] outGlyph, TextView[] outLabel, Runnable action) {
        LinearLayout btn = new LinearLayout(ctx);
        btn.setOrientation(LinearLayout.HORIZONTAL);
        btn.setGravity(Gravity.CENTER);
        btn.setFocusable(true);
        btn.setFocusableInTouchMode(true);
        btn.setClickable(true);
        btn.setBackground(Ui.createRowItemBackground(ctx, 11));
        btn.setPadding(Ui.dp(ctx, 10), 0, Ui.dp(ctx, 10), 0);

        Ui.GlyphView iv = new Ui.GlyphView(ctx, glyph, Ui.COLOR_TEXT_PRIMARY);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 16), Ui.dp(ctx, 16));
        iLp.rightMargin = Ui.dp(ctx, 7);
        btn.addView(iv, iLp);

        TextView tv = new TextView(ctx);
        tv.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(tv, 13.5f);
        tv.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_PRIMARY));
        tv.setDuplicateParentStateEnabled(true);
        tv.setSingleLine(true);
        tv.setText(label);
        btn.addView(tv);

        if (outGlyph != null) outGlyph[0] = iv;
        if (outLabel != null) outLabel[0] = tv;

        btn.setOnFocusChangeListener((v, hasFocus) -> {
            Ui.animateFocusScale(v, hasFocus, 1.04f);
            iv.setTint(hasFocus ? Ui.COLOR_TEXT_ON_LIGHT : Ui.COLOR_TEXT_PRIMARY);
        });
        btn.setOnClickListener(v -> action.run());
        return btn;
    }

    private View addOverlayRow(Context ctx, LinearLayout parent, boolean divider,
                               String title, String value, Runnable action) {
        if (divider) Ui.addHairlineDivider(ctx, parent);
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);
        row.setClickable(true);
        row.setBackground(Ui.createSheetRowBackground(ctx, 10));
        row.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 11), Ui.dp(ctx, 12), Ui.dp(ctx, 11));

        TextView t = new TextView(ctx);
        t.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(t, 14f);
        t.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_PRIMARY));
        t.setDuplicateParentStateEnabled(true);
        t.setText(title);
        row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        if (value != null && !value.isEmpty()) {
            TextView v = new TextView(ctx);
            v.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(v, 13f);
            v.setTextColor(Ui.createInvertedSubtextColors());
            v.setDuplicateParentStateEnabled(true);
            v.setText(value);
            row.addView(v);
        }
        row.setOnClickListener(v -> action.run());
        parent.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private void applyTrackState(MediaControlHub.TrackState st) {
        if (st == null) st = MediaControlHub.TrackState.EMPTY;

        // 1. Top-rail pill update (completely hidden when idle — zero clutter!)
        boolean linksDirty = false;
        if (pillView != null && pillLabel != null) {
            int prevPillVis = pillView.getVisibility();
            int nextPillVis = st.active ? View.VISIBLE : View.GONE;
            if (st.active) {
                pillDot.setVisibility(st.playing ? View.VISIBLE : View.GONE);
                pillLabel.setText(st.title);
            }
            if (prevPillVis != nextPillVis) {
                pillView.setVisibility(nextPillVis);
                linksDirty = true;
            }
            updatePillTints(st);
        }

        // 2. Hero cinema mini-player visibility & content
        if (heroCard != null) {
            boolean showHero = st.active && (hostRef == null || hostRef.getPrefs().isShowMusic());
            int prevVis = heroCard.getVisibility();
            int nextVis = showHero ? View.VISIBLE : View.GONE;
            if (showHero) {
                heroTitle.setText(st.title);
                heroArtist.setText(!st.artist.isEmpty() ? st.artist : resolveSourceLabel(st));
                heroLiveDot.setVisibility(st.playing ? View.VISIBLE : View.GONE);
                heroCover.setArtwork(st.artwork);
                if (heroPlayGlyph != null) {
                    int tint = heroPrimaryButton != null && heroPrimaryButton.isFocused()
                            ? Ui.COLOR_TEXT_ON_LIGHT : Ui.COLOR_TEXT_PRIMARY;
                    heroPlayGlyph.setIcon(st.playing ? Ui.GlyphView.ICON_PAUSE : Ui.GlyphView.ICON_PLAY, tint);
                }
            }
            if (prevVis != nextVis) {
                heroCard.setVisibility(nextVis);
                if (showHero) {
                    heroCard.setAlpha(0f);
                    heroCard.animate().alpha(1f).setDuration(220).setInterpolator(Ui.CINEMA_EASE).start();
                }
                linksDirty = true;
            }
        }
        if (linksDirty && hostRef != null) {
            hostRef.syncTopRailFocusLinks();
        }

        // 3. Live open overlay update
        if (overlayTitle != null && overlayTitle.isAttachedToWindow()) {
            overlayTitle.setText(st.active ? st.title : I18n.t("Музыка не воспроизводится", "Nothing playing"));
            if (overlayArtist != null) {
                overlayArtist.setText(st.active
                        ? (!st.artist.isEmpty() ? st.artist : resolveSourceLabel(st))
                        : I18n.t("Откройте Яндекс Музыку в Кинопоиске", "Open Yandex Music in KinoPoisk"));
            }
            if (overlayCover != null) overlayCover.setArtwork(st.artwork);
            if (overlayPlayGlyph != null) {
                View parent = (View) overlayPlayGlyph.getParent();
                int tint = parent != null && parent.isFocused()
                        ? Ui.COLOR_TEXT_ON_LIGHT : Ui.COLOR_TEXT_PRIMARY;
                overlayPlayGlyph.setIcon(st.playing ? Ui.GlyphView.ICON_PAUSE : Ui.GlyphView.ICON_PLAY, tint);
            }
            if (overlayPlayLabel != null) {
                overlayPlayLabel.setText(st.playing ? I18n.t("Пауза", "Pause") : I18n.t("Играть", "Play"));
            }
        }
    }

    private void updatePillTints(MediaControlHub.TrackState st) {
        if (pillIcon == null || pillLabel == null) return;
        boolean playing = st != null && st.active && st.playing;
        pillIcon.setTint(pillFocused ? Ui.COLOR_TEXT_ON_LIGHT
                : (playing ? Ui.COLOR_TEXT_PRIMARY : Ui.COLOR_TEXT_SECONDARY));
        pillLabel.setTextColor(Ui.createInvertedTextColors(
                playing ? Ui.COLOR_TEXT_PRIMARY : Ui.COLOR_TEXT_SECONDARY));
    }

    private static String resolveSourceLabel(MediaControlHub.TrackState st) {
        if (st == null || !st.active) return I18n.t("Яндекс Музыка · Кинопоиск", "Yandex Music · KinoPoisk");
        if (MediaControlHub.PKG_KINOPOISK.equals(st.packageName)) {
            return I18n.t("Яндекс Музыка · Кинопоиск", "Yandex Music · KinoPoisk");
        }
        if (MediaControlHub.PKG_YANDEX_MUSIC.equals(st.packageName)) {
            return I18n.t("Яндекс Музыка", "Yandex Music");
        }
        if (st.packageName.contains("youtube")) return "YouTube";
        if (st.packageName.contains("spotify")) return "Spotify";
        if (st.packageName.contains("vk")) return "VK";
        return I18n.t("Сейчас играет", "Now playing");
    }

    @Override
    public void onStart(MainActivity host) {
        this.hostRef = host;
        MediaControlHub.get().start(host);
        MediaControlHub.get().addListener(hubListener);
    }

    @Override
    public void onResume(MainActivity host) {
        this.hostRef = host;
        MediaControlHub.get().pollActiveSessions();
    }

    @Override
    public void onStop(MainActivity host) {
        MediaControlHub.get().removeListener(hubListener);
    }

    @Override
    public void onTrimMemory() {
        MediaControlHub.get().trimMemory();
    }

    /**
     * Rounded square album art canvas with a tasteful dark obsidian placeholder when no artwork is provided.
     */
    private static final class CoverArtView extends View {
        private Bitmap artwork;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF dst = new RectF();
        private final Rect src = new Rect();
        private final Path clip = new Path();

        CoverArtView(Context ctx) {
            super(ctx);
            setWillNotDraw(false);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setColor(0x22FFFFFF);
            strokePaint.setStrokeWidth(Math.max(1f, Ui.dpf(ctx, 0.9f)));
        }

        void setArtwork(Bitmap bmp) {
            this.artwork = bmp;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth();
            float h = getHeight();
            if (w <= 0 || h <= 0) return;
            float r = Ui.dpf(getContext(), 9);
            dst.set(0, 0, w, h);

            clip.reset();
            clip.addRoundRect(dst, r, r, Path.Direction.CW);
            c.save();
            c.clipPath(clip);

            if (artwork != null && !artwork.isRecycled()) {
                int bw = artwork.getWidth();
                int bh = artwork.getHeight();
                int sq = Math.min(bw, bh);
                int ox = (bw - sq) / 2;
                int oy = (bh - sq) / 2;
                src.set(ox, oy, ox + sq, oy + sq);
                c.drawBitmap(artwork, src, dst, paint);
            } else {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFF1A1D24);
                c.drawRect(dst, paint);
                // Minimal monochrome note mark inside placeholder
                float cx = w * 0.5f;
                float cy = h * 0.5f;
                float s = Math.min(w, h) * 0.48f;
                paint.setColor(0xFF9CA3AF);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1.5f, s * 0.11f));
                paint.setStrokeCap(Paint.Cap.ROUND);
                c.drawLine(cx - s * 0.14f, cy + s * 0.24f, cx - s * 0.14f, cy - s * 0.30f, paint);
                c.drawLine(cx + s * 0.28f, cy + s * 0.16f, cx + s * 0.28f, cy - s * 0.36f, paint);
                c.drawLine(cx - s * 0.14f, cy - s * 0.30f, cx + s * 0.28f, cy - s * 0.36f, paint);
                paint.setStyle(Paint.Style.FILL);
                c.drawCircle(cx - s * 0.24f, cy + s * 0.26f, s * 0.13f, paint);
                c.drawCircle(cx + s * 0.18f, cy + s * 0.18f, s * 0.13f, paint);
            }

            c.restore();
            c.drawRoundRect(dst, r, r, strokePaint);
        }
    }
}
