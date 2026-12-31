package com.airtv.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Native AirTV Music Hub:
 * - Quiet borderless top-rail pill ("Музыка" when idle, live dot + track name when playing)
 * - Hero Cinema Mini-Player opposite the clock (hidden when idle, glides in when playing with ⏮ ⏯ ⏭ ♥/↗)
 * - Built-in zero-WebView Yandex Music ("Моя волна", "Мне нравится", Playlists, Search, Like ♥)
 * - Built-in Zero-Auth HTTPS TV Radio (8 curated stations + custom stations from Phone QR)
 */
public final class MusicModule implements ModuleRegistry.TopModule {

    private static final ExecutorService UI_IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "airtv-music-ui");
        t.setDaemon(true);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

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
    private Ui.GlyphView heroActionGlyph;
    private View heroActionBtn;
    private final List<View> heroControlButtons = new ArrayList<>();
    private View heroPrimaryButton;

    // Live overlay references (null when overlay not showing)
    private CoverArtView overlayCover;
    private TextView overlayBadge;
    private TextView overlayTitle;
    private TextView overlayArtist;
    private Ui.GlyphView overlayPlayGlyph;
    private TextView overlayPlayLabel;
    private Ui.GlyphView overlayLikeGlyph;
    private View overlayLikeBtn;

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
        pillDot.setBackground(Ui.createDotDrawable(Ui.COLOR_ACCENT));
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
        pillLabel.setMaxWidth(Ui.dp(ctx, 145));
        pillLabel.setText(I18n.t("Музыка", "Music"));
        item.addView(pillLabel);

        item.setOnFocusChangeListener((v, hasFocus) -> {
            pillFocused = hasFocus;
            Ui.animateFocusScale(v, hasFocus, 1.04f);
            updatePillTints(MediaControlHub.get().getState());
        });

        item.setOnClickListener(v -> openOverlay(ctx, host, item));

        item.setOnLongClickListener(v -> {
            MediaControlHub.TrackState st = MediaControlHub.get().getState();
            if (st.active) {
                MediaControlHub.get().togglePlayPause(ctx);
            } else if (host.getPrefs().hasYandexToken()) {
                AirAudioService.playYandexWave(ctx);
            } else {
                AirAudioService.playRadioStation(ctx, 0);
            }
            return true;
        });

        this.pillView = item;
        applyTrackState(MediaControlHub.get().getState());
        return item;
    }

    /**
     * Restrained Hero cinema mini-player positioned opposite the clock.
     * Hidden (GONE) whenever no audio is playing so Screen 1 stays completely uncluttered.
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
        heroLiveDot.setBackground(Ui.createDotDrawable(Ui.COLOR_ACCENT));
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

        // Tactile transport row: ⏮  ⏯  ⏭  ♥/↗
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
        Ui.GlyphView[] actGlyphHolder = new Ui.GlyphView[1];
        View actBtn = buildTransportBtnWithRef(ctx, Ui.GlyphView.ICON_OPEN_EXT, actGlyphHolder, () -> {
            Ui.playConfirm(heroCard, host.getPrefs());
            openFullScreen(ctx, host, heroPrimaryButton);
        });
        heroActionGlyph = actGlyphHolder[0];
        heroActionBtn = actBtn;

        int btnGap = Ui.dp(ctx, 6);
        addControlBtn(controls, prevBtn, 0);
        addControlBtn(controls, playBtn, btnGap);
        addControlBtn(controls, nextBtn, btnGap);
        addControlBtn(controls, actBtn, btnGap);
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
        host.showOverlay(MusicHubOverlay.build(ctx, host), returnFocus);
    }

    public void openFullScreen(Context ctx, MainActivity host, View returnFocus) {
        host.showOverlay(NowPlayingOverlay.build(ctx, host), returnFocus);
    }

    private View buildMusicOverlay(Context ctx, MainActivity host) {
        Prefs prefs = host.getPrefs();
        MediaControlHub.TrackState st = MediaControlHub.get().getState();
        boolean ymConnected = prefs.hasYandexToken();

        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 20));
        panel.setPadding(Ui.dp(ctx, 24), Ui.dp(ctx, 20), Ui.dp(ctx, 24), Ui.dp(ctx, 18));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 560), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        int panelH = Math.min(Ui.dp(ctx, 465), Ui.screenHeightPx(ctx) - Ui.dp(ctx, 36));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(panelW, panelH);
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        // 1. Now Playing Header
        LinearLayout topRow = new LinearLayout(ctx);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        trLp.bottomMargin = Ui.dp(ctx, 14);
        panel.addView(topRow, trLp);

        int bigArt = Ui.dp(ctx, 64);
        overlayCover = new CoverArtView(ctx);
        overlayCover.setArtwork(st.artwork);
        LinearLayout.LayoutParams oaLp = new LinearLayout.LayoutParams(bigArt, bigArt);
        oaLp.rightMargin = Ui.dp(ctx, 14);
        topRow.addView(overlayCover, oaLp);

        LinearLayout metaCol = new LinearLayout(ctx);
        metaCol.setOrientation(LinearLayout.VERTICAL);
        topRow.addView(metaCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        overlayBadge = new TextView(ctx);
        overlayBadge.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(overlayBadge, 11.2f);
        overlayBadge.setTextColor(st.playing ? Ui.COLOR_ACCENT : Ui.COLOR_TEXT_MUTED);
        overlayBadge.setText(resolveSourceLabel(st));
        metaCol.addView(overlayBadge);

        overlayTitle = new TextView(ctx);
        overlayTitle.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(overlayTitle, 17.5f);
        overlayTitle.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        overlayTitle.setSingleLine(true);
        overlayTitle.setEllipsize(TextUtils.TruncateAt.END);
        overlayTitle.setText(st.active ? st.title : I18n.t("AirTV Музыка", "AirTV Music"));
        LinearLayout.LayoutParams otLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        otLp.topMargin = Ui.dp(ctx, 2);
        metaCol.addView(overlayTitle, otLp);

        overlayArtist = new TextView(ctx);
        overlayArtist.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(overlayArtist, 12.8f);
        overlayArtist.setTextColor(Ui.COLOR_TEXT_SECONDARY);
        overlayArtist.setSingleLine(true);
        overlayArtist.setEllipsize(TextUtils.TruncateAt.END);
        overlayArtist.setText(st.active
                ? (!st.artist.isEmpty() ? st.artist : resolveSourceLabel(st))
                : I18n.t("Яндекс Музыка и ТВ-Радио в фоне (0% WebView)", "Native Yandex Music & HTTPS TV Radio"));
        LinearLayout.LayoutParams oarLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        oarLp.topMargin = Ui.dp(ctx, 2);
        metaCol.addView(overlayArtist, oarLp);

        // 2. Transport Controls (visible when playing/active)
        View playBtn = null;
        if (st.active) {
            LinearLayout controls = new LinearLayout(ctx);
            controls.setOrientation(LinearLayout.HORIZONTAL);
            controls.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams ctlLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            ctlLp.bottomMargin = Ui.dp(ctx, 12);
            panel.addView(controls, ctlLp);

            View prevBtn = buildLabeledTransportBtn(ctx, Ui.GlyphView.ICON_PREV, "", null, null,
                    () -> MediaControlHub.get().skipPrevious(ctx));
            Ui.GlyphView[] opGlyph = new Ui.GlyphView[1];
            TextView[] opLabel = new TextView[1];
            playBtn = buildLabeledTransportBtn(ctx,
                    st.playing ? Ui.GlyphView.ICON_PAUSE : Ui.GlyphView.ICON_PLAY,
                    st.playing ? I18n.t("Пауза", "Pause") : I18n.t("Играть", "Play"),
                    opGlyph, opLabel, () -> MediaControlHub.get().togglePlayPause(ctx));
            overlayPlayGlyph = opGlyph[0];
            overlayPlayLabel = opLabel[0];
            View nextBtn = buildLabeledTransportBtn(ctx, Ui.GlyphView.ICON_NEXT, "", null, null,
                    () -> MediaControlHub.get().skipNext(ctx));

            int gap = Ui.dp(ctx, 7);
            int btnH = Ui.dp(ctx, 38);
            controls.addView(prevBtn, new LinearLayout.LayoutParams(Ui.dp(ctx, 50), btnH));
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(0, btnH, 1f);
            pLp.leftMargin = gap;
            controls.addView(playBtn, pLp);
            LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 50), btnH);
            nLp.leftMargin = gap;
            controls.addView(nextBtn, nLp);

            if (st.canLike) {
                Ui.GlyphView[] lHolder = new Ui.GlyphView[1];
                View likeBtn = buildTransportBtnWithRef(ctx,
                        st.liked ? Ui.GlyphView.ICON_HEART_FILLED : Ui.GlyphView.ICON_HEART,
                        lHolder, () -> {
                            Ui.playLike(panel, host.getPrefs());
                            MediaControlHub.get().toggleLike(ctx);
                        });
                overlayLikeGlyph = lHolder[0];
                overlayLikeBtn = likeBtn;
                if (st.liked) overlayLikeGlyph.setTint(0xFFF43F5E);
                LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 48), btnH);
                lLp.leftMargin = gap;
                controls.addView(likeBtn, lLp);
            }

            View fullBtn = buildTransportBtn(ctx, Ui.GlyphView.ICON_OPEN_EXT, () -> {
                Ui.playConfirm(panel, host.getPrefs());
                openFullScreen(ctx, host, null);
            });
            LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 48), btnH);
            fLp.leftMargin = gap;
            controls.addView(fullBtn, fLp);

            if (st.internal) {
                View stopBtn = buildTransportBtn(ctx, Ui.GlyphView.ICON_STOP, () -> {
                    Ui.playBack(panel, host.getPrefs());
                    AirAudioService.stopPlayback(ctx);
                    host.dismissOverlay();
                });
                LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 48), btnH);
                sLp.leftMargin = gap;
                controls.addView(stopBtn, sLp);
            }
        } else {
            overlayPlayGlyph = null;
            overlayPlayLabel = null;
            overlayLikeGlyph = null;
            overlayLikeBtn = null;
        }

        // 3. Scrollable Music Hub Library
        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        if (st.active) {
            addOverlayRow(ctx, list, false,
                    I18n.t("Развернуть на весь экран (Текст · Видео · EQ)", "Full-screen stage (Lyrics · Video · EQ)"),
                    "↗", () -> {
                        Ui.playConfirm(panel, host.getPrefs());
                        openFullScreen(ctx, host, null);
                    });
        }

        // Live 5-band Hardware Equalizer switcher right in Music Hub
        TextView[] eqValRef = new TextView[1];
        addOverlayRowWithValueRef(ctx, list, st.active,
                I18n.t("Эквалайзер (5 полос)", "Equalizer (5-band)"),
                Prefs.eqPresetName(prefs.getEqPreset()), eqValRef, () -> {
                    int next = (prefs.getEqPreset() + 1) % Prefs.EQ_COUNT;
                    AirAudioService.applyEqualizerPreset(ctx, next);
                    Ui.playToggle(panel, prefs, next != Prefs.EQ_FLAT);
                    if (eqValRef[0] != null) eqValRef[0].setText(Prefs.eqPresetName(next));
                });

        // Global TV / Bluetooth audio latency calibration for karaoke lyrics
        TextView[] syncValRef = new TextView[1];
        addOverlayRowWithValueRef(ctx, list, true,
                I18n.t("Синхрон текста (ТВ / BT)", "Lyrics sync (TV / BT)"),
                Prefs.formatSyncOffsetMs(prefs.getLyricGlobalOffsetMs()), syncValRef, () -> {
                    int nextMs = prefs.cycleLyricGlobalOffsetMs();
                    Ui.playToggle(panel, prefs, nextMs != 0);
                    if (syncValRef[0] != null) syncValRef[0].setText(Prefs.formatSyncOffsetMs(nextMs));
                });

        addSectionLabel(ctx, list, I18n.t("Яндекс Музыка (нативно в фоне)", "Yandex Music (native background)"));
        View firstListRow;

        if (ymConnected) {
            firstListRow = addOverlayRow(ctx, list, false,
                    I18n.t("Моя волна", "My Wave"),
                    I18n.t("▶ Поток", "▶ Stream"), () -> {
                        AirAudioService.playYandexWave(ctx);
                        Toast.makeText(ctx, I18n.t("Запускаем Мою волну...", "Starting My Wave..."),
                                Toast.LENGTH_SHORT).show();
                        host.dismissOverlay();
                    });

            addOverlayRow(ctx, list, true,
                    I18n.t("Мне нравится", "Liked tracks"),
                    "♥ ›", () -> {
                        AirAudioService.playYandexLikes(ctx);
                        Toast.makeText(ctx, I18n.t("Загружаем «Мне нравится»...", "Loading Liked tracks..."),
                                Toast.LENGTH_SHORT).show();
                        host.dismissOverlay();
                    });

            addOverlayRow(ctx, list, true,
                    I18n.t("Мои плейлисты", "My playlists"),
                    "›", () -> host.showOverlay(buildPlaylistsOverlay(ctx, host), null));

            addOverlayRow(ctx, list, true,
                    I18n.t("Поиск треков", "Search tracks"),
                    "›", () -> host.showOverlay(buildSearchOverlay(ctx, host), null));

            String login = prefs.getYandexLogin();
            addOverlayRow(ctx, list, true,
                    I18n.t("Аккаунт: ", "Account: ") + (login.isEmpty() ? "Yandex" : login),
                    I18n.t("Отключить", "Disconnect"), () -> {
                        AirAudioService.stopPlayback(ctx);
                        prefs.clearYandexAccount();
                        Toast.makeText(ctx, I18n.t("Яндекс Музыка отключена", "Yandex Music disconnected"),
                                Toast.LENGTH_SHORT).show();
                        host.showOverlay(buildMusicOverlay(ctx, host), null);
                    });
        } else {
            firstListRow = addOverlayRow(ctx, list, false,
                    I18n.t("Подключить Яндекс Музыку", "Connect Yandex Music"),
                    I18n.t("QR с телефона ›", "Phone QR ›"), () ->
                            host.showOverlay(WebConfigOverlay.build(ctx, host), null));
        }

        // 4. Zero-Auth HTTPS TV Radio Catalog
        addSectionLabel(ctx, list, I18n.t("ТВ-Радио и фон (без входа · HTTPS)", "TV Radio & Ambient (no login · HTTPS)"));
        List<YandexMusicApi.RadioStation> stations = YandexMusicApi.getAllRadioStations(prefs);
        for (int i = 0; i < stations.size(); i++) {
            final int idx = i;
            YandexMusicApi.RadioStation rs = stations.get(i);
            addOverlayRow(ctx, list, i > 0, rs.name, rs.genre, () -> {
                AirAudioService.playRadioStation(ctx, idx);
                Toast.makeText(ctx, "▶ " + rs.name, Toast.LENGTH_SHORT).show();
                host.dismissOverlay();
            });
        }

        addSectionLabel(ctx, list, I18n.t("Дополнительно", "More"));
        if (MediaControlHub.isKinoPoiskOrMusicInstalled(ctx)) {
            addOverlayRow(ctx, list, false,
                    I18n.t("Открыть в Кинопоиске", "Open in KinoPoisk"), "kpatv ›", () -> {
                        host.dismissOverlay();
                        MediaControlHub.openYandexMusic(ctx);
                    });
        }
        addOverlayRow(ctx, list, true, I18n.t("Закрыть", "Close"), "", host::dismissOverlay);

        View firstFocus = (playBtn != null) ? playBtn : firstListRow;
        if (firstFocus != null) firstFocus.post(firstFocus::requestFocus);
        return backdrop;
    }

    private View buildPlaylistsOverlay(Context ctx, MainActivity host) {
        Prefs prefs = host.getPrefs();
        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 20));
        panel.setPadding(Ui.dp(ctx, 24), Ui.dp(ctx, 20), Ui.dp(ctx, 24), Ui.dp(ctx, 18));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 520), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(panelW, Ui.dp(ctx, 420));
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(title, 18.5f);
        title.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        title.setPadding(Ui.dp(ctx, 8), 0, Ui.dp(ctx, 8), Ui.dp(ctx, 12));
        title.setText(I18n.t("Мои плейлисты Яндекс Музыки", "My Yandex Music Playlists"));
        panel.addView(title);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView loading = new TextView(ctx);
        loading.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(loading, 13.5f);
        loading.setTextColor(Ui.COLOR_TEXT_SECONDARY);
        loading.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 10), Ui.dp(ctx, 12), Ui.dp(ctx, 12));
        loading.setText(I18n.t("Загружаем плейлисты...", "Loading playlists..."));
        list.addView(loading);

        View backBtn = addOverlayRow(ctx, panel, true, I18n.t("Назад", "Back"), "", () ->
                host.showOverlay(buildMusicOverlay(ctx, host), null));
        backBtn.post(backBtn::requestFocus);

        UI_IO.execute(() -> {
            List<YandexMusicApi.PlaylistInfo> pls = YandexMusicApi.fetchPlaylists(
                    prefs.getYandexToken(), prefs.getYandexUid());
            MAIN.post(() -> {
                if (!list.isAttachedToWindow()) return;
                list.removeAllViews();
                if (pls.isEmpty()) {
                    loading.setText(I18n.t("Плейлисты не найдены", "No playlists found"));
                    list.addView(loading);
                    return;
                }
                View first = null;
                for (int i = 0; i < pls.size(); i++) {
                    YandexMusicApi.PlaylistInfo pl = pls.get(i);
                    View r = addOverlayRow(ctx, list, i > 0, pl.title,
                            pl.trackCount + I18n.t(" тр.", " tr."), () -> {
                                AirAudioService.playYandexPlaylist(ctx, pl.ownerUid, pl.kind, pl.title);
                                Toast.makeText(ctx, "▶ " + pl.title, Toast.LENGTH_SHORT).show();
                                host.dismissOverlay();
                            });
                    if (first == null) first = r;
                }
                if (first != null) first.post(first::requestFocus);
            });
        });

        return backdrop;
    }

    private View buildSearchOverlay(Context ctx, MainActivity host) {
        Prefs prefs = host.getPrefs();
        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 20));
        panel.setPadding(Ui.dp(ctx, 24), Ui.dp(ctx, 20), Ui.dp(ctx, 24), Ui.dp(ctx, 18));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 540), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(panelW, Ui.dp(ctx, 430));
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(title, 18.5f);
        title.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        title.setText(I18n.t("Поиск в Яндекс Музыке", "Search Yandex Music"));
        panel.addView(title);

        LinearLayout searchBar = new LinearLayout(ctx);
        searchBar.setOrientation(LinearLayout.HORIZONTAL);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sbLp.topMargin = Ui.dp(ctx, 10);
        sbLp.bottomMargin = Ui.dp(ctx, 10);
        panel.addView(searchBar, sbLp);

        EditText input = new EditText(ctx);
        input.setHint(I18n.t("Исполнитель или трек...", "Artist or song..."));
        input.setHintTextColor(Ui.COLOR_TEXT_MUTED);
        input.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setBackground(Ui.createRowItemBackground(ctx, 10));
        input.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 9), Ui.dp(ctx, 12), Ui.dp(ctx, 9));
        searchBar.addView(input, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout results = new LinearLayout(ctx);
        results.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(results);
        panel.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        Runnable doSearch = () -> {
            String q = input.getText() != null ? input.getText().toString().trim() : "";
            if (q.length() < 2) return;
            results.removeAllViews();
            TextView stTv = new TextView(ctx);
            stTv.setTextColor(Ui.COLOR_TEXT_SECONDARY);
            Ui.setTextSizeU(stTv, 13f);
            stTv.setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 8), Ui.dp(ctx, 10), Ui.dp(ctx, 8));
            stTv.setText(I18n.t("Ищем...", "Searching..."));
            results.addView(stTv);
            UI_IO.execute(() -> {
                List<YandexMusicApi.TrackItem> found = YandexMusicApi.searchTracks(prefs.getYandexToken(), q);
                MAIN.post(() -> {
                    if (!results.isAttachedToWindow()) return;
                    results.removeAllViews();
                    if (found.isEmpty()) {
                        stTv.setText(I18n.t("Ничего не найдено", "Nothing found"));
                        results.addView(stTv);
                        return;
                    }
                    View first = null;
                    for (int i = 0; i < found.size(); i++) {
                        final int idx = i;
                        YandexMusicApi.TrackItem tr = found.get(i);
                        View r = addOverlayRow(ctx, results, i > 0, tr.title, tr.artist, () -> {
                            AirAudioService.playYandexTrackList(ctx, q, found, idx);
                            host.dismissOverlay();
                        });
                        if (first == null) first = r;
                    }
                    if (first != null) first.post(first::requestFocus);
                });
            });
        };

        TextView goBtn = new TextView(ctx);
        goBtn.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(goBtn, 13.5f);
        goBtn.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_PRIMARY));
        goBtn.setBackground(Ui.createRowItemBackground(ctx, 10));
        goBtn.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 9), Ui.dp(ctx, 14), Ui.dp(ctx, 9));
        goBtn.setFocusable(true);
        goBtn.setFocusableInTouchMode(true);
        goBtn.setClickable(true);
        goBtn.setText(I18n.t("Найти", "Search"));
        goBtn.setOnClickListener(v -> doSearch.run());
        LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        gLp.leftMargin = Ui.dp(ctx, 8);
        searchBar.addView(goBtn, gLp);

        input.setOnEditorActionListener((v, actionId, ev) -> {
            doSearch.run();
            return true;
        });

        addOverlayRow(ctx, panel, true, I18n.t("Назад", "Back"), "", () ->
                host.showOverlay(buildMusicOverlay(ctx, host), null));
        input.post(input::requestFocus);
        return backdrop;
    }

    private void addSectionLabel(Context ctx, LinearLayout parent, String text) {
        TextView tv = new TextView(ctx);
        tv.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(tv, 11.5f);
        tv.setTextColor(Ui.COLOR_TEXT_MUTED);
        tv.setText(text);
        tv.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 12), Ui.dp(ctx, 12), Ui.dp(ctx, 5));
        parent.addView(tv);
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
            boolean isLikedHeart = (iv == heroActionGlyph || iv == overlayLikeGlyph)
                    && MediaControlHub.get().getState().liked;
            iv.setTint(hasFocus ? Ui.COLOR_TEXT_ON_LIGHT
                    : (isLikedHeart ? 0xFFF43F5E : Ui.COLOR_TEXT_PRIMARY));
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
        if (label != null && !label.isEmpty()) iLp.rightMargin = Ui.dp(ctx, 7);
        btn.addView(iv, iLp);

        if (label != null && !label.isEmpty()) {
            TextView tv = new TextView(ctx);
            tv.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(tv, 13.5f);
            tv.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_PRIMARY));
            tv.setDuplicateParentStateEnabled(true);
            tv.setSingleLine(true);
            tv.setText(label);
            btn.addView(tv);
            if (outLabel != null) outLabel[0] = tv;
        }

        if (outGlyph != null) outGlyph[0] = iv;

        btn.setOnFocusChangeListener((v, hasFocus) -> {
            Ui.animateFocusScale(v, hasFocus, 1.04f);
            iv.setTint(hasFocus ? Ui.COLOR_TEXT_ON_LIGHT : Ui.COLOR_TEXT_PRIMARY);
        });
        btn.setOnClickListener(v -> action.run());
        return btn;
    }

    private View addOverlayRow(Context ctx, LinearLayout parent, boolean divider,
                               String title, String value, Runnable action) {
        return addOverlayRowWithValueRef(ctx, parent, divider, title, value, null, action);
    }

    private View addOverlayRowWithValueRef(Context ctx, LinearLayout parent, boolean divider,
                                           String title, String value, TextView[] outVal, Runnable action) {
        if (divider) Ui.addHairlineDivider(ctx, parent);
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);
        row.setClickable(true);
        row.setBackground(Ui.createSheetRowBackground(ctx, 10));
        row.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 10), Ui.dp(ctx, 12), Ui.dp(ctx, 10));

        TextView t = new TextView(ctx);
        t.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(t, 13.8f);
        t.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_PRIMARY));
        t.setDuplicateParentStateEnabled(true);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setText(title);
        row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        if (value != null && !value.isEmpty()) {
            TextView v = new TextView(ctx);
            v.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(v, 12.2f);
            v.setTextColor(Ui.createInvertedSubtextColors());
            v.setDuplicateParentStateEnabled(true);
            v.setSingleLine(true);
            v.setEllipsize(TextUtils.TruncateAt.END);
            v.setMaxWidth(Ui.dp(ctx, 165));
            v.setText(value);
            if (outVal != null) outVal[0] = v;
            LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            vLp.leftMargin = Ui.dp(ctx, 8);
            row.addView(v, vLp);
        }
        row.setOnClickListener(v -> action.run());
        parent.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private void applyTrackState(MediaControlHub.TrackState st) {
        if (st == null) st = MediaControlHub.TrackState.EMPTY;

        // 1. Quiet top-rail pill (always accessible when enabled; shows live dot + track when playing)
        boolean linksDirty = false;
        if (pillView != null && pillLabel != null) {
            if (st.active) {
                pillDot.setBackground(Ui.createDotDrawable(Ui.COLOR_ACCENT));
                pillDot.setVisibility(st.playing ? View.VISIBLE : View.GONE);
                pillLabel.setText(st.title);
            } else {
                pillDot.setVisibility(View.GONE);
                pillLabel.setText(I18n.t("Музыка", "Music"));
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
                heroLiveDot.setBackground(Ui.createDotDrawable(Ui.COLOR_ACCENT));
                heroLiveDot.setVisibility(st.playing ? View.VISIBLE : View.GONE);
                heroCover.setArtwork(st.artwork);
                if (heroPlayGlyph != null) {
                    int tint = heroPrimaryButton != null && heroPrimaryButton.isFocused()
                            ? Ui.COLOR_TEXT_ON_LIGHT : Ui.COLOR_TEXT_PRIMARY;
                    heroPlayGlyph.setIcon(st.playing ? Ui.GlyphView.ICON_PAUSE : Ui.GlyphView.ICON_PLAY, tint);
                }
                if (heroActionGlyph != null) {
                    boolean focused = heroActionBtn != null && heroActionBtn.isFocused();
                    heroActionGlyph.setIcon(Ui.GlyphView.ICON_OPEN_EXT,
                            focused ? Ui.COLOR_TEXT_ON_LIGHT : Ui.COLOR_TEXT_PRIMARY);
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
            if (overlayBadge != null) {
                overlayBadge.setTextColor(st.playing ? Ui.COLOR_ACCENT : Ui.COLOR_TEXT_MUTED);
                overlayBadge.setText(resolveSourceLabel(st));
            }
            overlayTitle.setText(st.active ? st.title : I18n.t("AirTV Музыка", "AirTV Music"));
            if (overlayArtist != null) {
                overlayArtist.setText(st.active
                        ? (!st.artist.isEmpty() ? st.artist : resolveSourceLabel(st))
                        : I18n.t("Яндекс Музыка и ТВ-Радио в фоне", "Native Yandex Music & TV Radio"));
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
            if (overlayLikeGlyph != null) {
                boolean f = overlayLikeBtn != null && overlayLikeBtn.isFocused();
                overlayLikeGlyph.setIcon(
                        st.liked ? Ui.GlyphView.ICON_HEART_FILLED : Ui.GlyphView.ICON_HEART,
                        f ? Ui.COLOR_TEXT_ON_LIGHT : (st.liked ? 0xFFF43F5E : Ui.COLOR_TEXT_PRIMARY));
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
        if (st != null && st.active && !st.sourceName.isEmpty()) return st.sourceName;
        if (st == null || !st.active) return I18n.t("Яндекс Музыка · ТВ-Радио", "Yandex Music · TV Radio");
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
        YandexMusicApi.clearThumbCache();
    }

    /**
     * Rounded square album art canvas with a tasteful dark obsidian placeholder.
     */
    private static final class CoverArtView extends View {
        private Bitmap artwork;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF dst = new RectF();
        private final Rect src = new Rect();
        private final Path clip = new Path();

        CoverArtView(Context ctx) {
            super(ctx);
            setWillNotDraw(false);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setColor(0x28FFFFFF);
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
                paint.setShader(null);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFFFFFFFF);
                c.drawBitmap(artwork, src, dst, paint);
                paint.setShader(new LinearGradient(0, 0, w * 0.7f, h * 0.55f,
                        0x24FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
                c.drawRect(dst, paint);
                paint.setShader(null);
            } else {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFF1A1D24);
                c.drawRect(dst, paint);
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
