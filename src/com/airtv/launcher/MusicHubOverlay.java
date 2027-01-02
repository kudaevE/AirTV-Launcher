package com.airtv.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Full-Screen Native Yandex Music + TV Radio Media Hub (Zero-Slop Studio Craft):
 * - Deep graphite neutral ramp (#0D0D0F / #16161A / #1F1F24) + single warm Yandex Yellow (#FED42B) accent
 * - Hero "My Wave" stage with live D-Pad Wave Tuner (Mood, Character, Language via Yandex Rotor API)
 * - Horizontal cover shelves: Liked tracks, Personal playlists (Daily, Deja Vu, Chart), My Playlists, TV Radio
 * - Visual search with album art thumbnails — 0 WebView, 0 external libraries
 */
public final class MusicHubOverlay {

    private static final int BG_PAGE = 0xFF0D0D0F;
    private static final int BG_CARD = 0xFF16161A;
    private static final int BG_CHIP = 0xFF1F1F25;
    private static final int BORDER_HAIR = 0x14FFFFFF;
    private static final int TEXT_PRI = 0xFFF5F5F7;
    private static final int TEXT_SEC = 0xFF9A9AA6;
    private static final int TEXT_MUTED = 0xFF5E5E68;
    private static final int INK_DARK = 0xFF0D0D0F;

    private static final ExecutorService HUB_IO = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "airtv-mhub-io");
        t.setDaemon(true);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private MusicHubOverlay() {}

    public static View build(Context ctx, MainActivity host) {
        return new HubView(ctx, host);
    }

    private static final class HubView extends FrameLayout {

        private final MainActivity host;
        private final Prefs prefs;

        private final LinearLayout waveTunerDrawer;
        private final TextView waveDescLabel;
        private final LinearLayout forYouRow;
        private final LinearLayout myPlaylistsRow;
        private final TextView myPlaylistsHeader;
        private final HorizontalScrollView myPlaylistsScroll;

        private View nowPlayingPill;
        private ThumbView nowPlayingThumb;
        private TextView nowPlayingText;

        private String selMood;
        private String selDiv;
        private String selLang;
        private boolean waveTunerBuilt;
        private final java.util.List<Runnable> chipRefreshers = new java.util.ArrayList<>();
        private View firstWaveChip;
        private View primaryHeroBtn;

        private final MediaControlHub.Listener mediaListener = this::updateNowPlayingPill;

        HubView(Context ctx, MainActivity host) {
            super(ctx);
            this.host = host;
            this.prefs = host.getPrefs();
            this.selMood = prefs.getWaveMood();
            this.selDiv = prefs.getWaveDiversity();
            this.selLang = prefs.getWaveLang();

            setBackgroundColor(BG_PAGE);
            setClickable(true);

            boolean connected = prefs.hasYandexToken();
            int padX = Ui.dp(ctx, prefs.isOverscanSafe() ? 48 : 36);
            int padY = Ui.dp(ctx, prefs.isOverscanSafe() ? 24 : 20);

            LinearLayout root = new LinearLayout(ctx);
            root.setOrientation(LinearLayout.VERTICAL);
            addView(root, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            // 1. Quiet Top Header Bar (40dp height)
            LinearLayout topBar = new LinearLayout(ctx);
            topBar.setOrientation(LinearLayout.HORIZONTAL);
            topBar.setGravity(Gravity.CENTER_VERTICAL);
            topBar.setPadding(padX, padY, padX, Ui.dp(ctx, 12));
            root.addView(topBar, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            // Brand mark: flat warm yellow disc with dark music glyph (no glow, no gradient)
            FrameLayout brandDot = new FrameLayout(ctx);
            GradientDrawable bdBg = new GradientDrawable();
            bdBg.setShape(GradientDrawable.OVAL);
            bdBg.setColor(Ui.COLOR_YM_YELLOW);
            brandDot.setBackground(bdBg);
            Ui.GlyphView brandGlyph = new Ui.GlyphView(ctx, Ui.GlyphView.ICON_MUSIC, INK_DARK);
            FrameLayout.LayoutParams bgLp = new FrameLayout.LayoutParams(Ui.dp(ctx, 13), Ui.dp(ctx, 13));
            bgLp.gravity = Gravity.CENTER;
            brandDot.addView(brandGlyph, bgLp);
            LinearLayout.LayoutParams bdLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 24), Ui.dp(ctx, 24));
            bdLp.rightMargin = Ui.dp(ctx, 10);
            topBar.addView(brandDot, bdLp);

            TextView brandTitle = new TextView(ctx);
            brandTitle.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(brandTitle, 17f);
            brandTitle.setTextColor(TEXT_PRI);
            brandTitle.setText(I18n.t("Музыка", "Music"));
            topBar.addView(brandTitle);

            String login = prefs.getYandexLogin();
            if (connected && !login.isEmpty()) {
                TextView accTv = new TextView(ctx);
                accTv.setTypeface(Ui.FONT_REGULAR);
                Ui.setTextSizeU(accTv, 12.5f);
                accTv.setTextColor(TEXT_MUTED);
                accTv.setText(login);
                LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                aLp.leftMargin = Ui.dp(ctx, 12);
                topBar.addView(accTv, aLp);
            }

            View spacer = new View(ctx);
            topBar.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

            // Active Now Playing shortcut pill (shown only when playback is active)
            nowPlayingPill = buildNowPlayingShortcut(ctx);
            LinearLayout.LayoutParams npLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(ctx, 34));
            npLp.rightMargin = Ui.dp(ctx, 8);
            topBar.addView(nowPlayingPill, npLp);

            if (connected) {
                View searchBtn = makeHeaderBtn(ctx, Ui.GlyphView.ICON_SEARCH, I18n.t("Поиск", "Search"), () -> {
                    Ui.playConfirm(this, prefs);
                    host.showOverlay(buildSearchScreen(ctx, host), null);
                });
                LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(ctx, 34));
                sbLp.rightMargin = Ui.dp(ctx, 8);
                topBar.addView(searchBtn, sbLp);
            }

            View accBtn = makeHeaderBtn(ctx, 0,
                    connected ? I18n.t("Выйти", "Sign out") : I18n.t("Войти по QR", "Sign in via QR"),
                    () -> {
                        if (connected) {
                            Ui.playBack(this, prefs);
                            AirAudioService.stopPlayback(ctx);
                            prefs.clearYandexAccount();
                            Toast.makeText(ctx, I18n.t("Аккаунт отключён", "Account disconnected"),
                                    Toast.LENGTH_SHORT).show();
                            host.showOverlay(MusicHubOverlay.build(ctx, host), null);
                        } else {
                            Ui.playConfirm(this, prefs);
                            host.showOverlay(WebConfigOverlay.build(ctx, host), null);
                        }
                    });
            topBar.addView(accBtn, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(ctx, 34)));

            // 2. Scrollable Main Canvas
            ScrollView mainScroll = new ScrollView(ctx);
            mainScroll.setVerticalScrollBarEnabled(false);
            mainScroll.setClipToPadding(false);
            root.addView(mainScroll, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

            LinearLayout body = new LinearLayout(ctx);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(padX, Ui.dp(ctx, 4), padX, Ui.dp(ctx, 28));
            body.setClipChildren(false);
            body.setClipToPadding(false);
            mainScroll.addView(body);

            // 3. HERO CARD — "Моя волна" (or clean Sign-In Hero when unconnected)
            FrameLayout hero = new FrameLayout(ctx);
            GradientDrawable heroBg = new GradientDrawable();
            heroBg.setCornerRadius(Ui.dpf(ctx, 16));
            heroBg.setColor(BG_CARD);
            heroBg.setStroke(Math.max(1, Ui.dp(ctx, 0.8f)), BORDER_HAIR);
            hero.setBackground(heroBg);
            hero.setClipToOutline(true);
            hero.setMinimumHeight(Ui.dp(ctx, 152));
            LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            hLp.bottomMargin = Ui.dp(ctx, 16);
            body.addView(hero, hLp);

            // Subtle editorial wave ribbons on right half of the Hero card
            WaveRibbonCanvas ribbon = new WaveRibbonCanvas(ctx);
            hero.addView(ribbon, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, Ui.dp(ctx, 156)));

            LinearLayout heroContent = new LinearLayout(ctx);
            heroContent.setOrientation(LinearLayout.VERTICAL);
            heroContent.setGravity(Gravity.CENTER_VERTICAL);
            heroContent.setPadding(Ui.dp(ctx, 24), Ui.dp(ctx, 18), Ui.dp(ctx, 24), Ui.dp(ctx, 20));
            hero.addView(heroContent, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));

            TextView heroEyebrow = new TextView(ctx);
            heroEyebrow.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(heroEyebrow, 11.5f);
            heroEyebrow.setTextColor(TEXT_SEC);
            heroEyebrow.setText(connected
                    ? I18n.t("Персональный поток Яндекс Музыки", "Personal Yandex Music stream")
                    : I18n.t("Нативный плеер без рекламы и WebView", "Native TV player with zero WebView"));
            heroContent.addView(heroEyebrow);

            TextView heroTitle = new TextView(ctx);
            heroTitle.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(heroTitle, 24f);
            heroTitle.setTextColor(TEXT_PRI);
            heroTitle.setText(connected
                    ? I18n.t("Моя волна", "My Wave")
                    : I18n.t("Подключите Яндекс Музыку", "Connect Yandex Music"));
            LinearLayout.LayoutParams htLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            htLp.topMargin = Ui.dp(ctx, 2);
            heroContent.addView(heroTitle, htLp);

            waveDescLabel = new TextView(ctx);
            waveDescLabel.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(waveDescLabel, 13f);
            waveDescLabel.setTextColor(TEXT_SEC);
            waveDescLabel.setText(connected
                    ? Prefs.describeWaveSettings(prefs)
                    : I18n.t("Моя волна, плейлисты и синхронные тексты песен — авторизация за 10 секунд с телефона",
                            "My Wave, playlists & synced karaoke lyrics — 10-second sign-in via QR"));
            LinearLayout.LayoutParams wdLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            wdLp.topMargin = Ui.dp(ctx, 4);
            heroContent.addView(waveDescLabel, wdLp);

            LinearLayout heroActions = new LinearLayout(ctx);
            heroActions.setOrientation(LinearLayout.HORIZONTAL);
            heroActions.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams haLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            haLp.topMargin = Ui.dp(ctx, 14);
            heroContent.addView(heroActions, haLp);

            // Inline Wave Tuner Drawer (collapsed until user clicks "Настроить волну")
            waveTunerDrawer = new LinearLayout(ctx);
            waveTunerDrawer.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable drBg = new GradientDrawable();
            drBg.setCornerRadius(Ui.dpf(ctx, 14));
            drBg.setColor(BG_CARD);
            drBg.setStroke(Math.max(1, Ui.dp(ctx, 0.8f)), BORDER_HAIR);
            waveTunerDrawer.setBackground(drBg);
            waveTunerDrawer.setPadding(Ui.dp(ctx, 20), Ui.dp(ctx, 16), Ui.dp(ctx, 20), Ui.dp(ctx, 16));
            waveTunerDrawer.setVisibility(View.GONE);

            View primaryBtn;
            if (connected) {
                primaryBtn = makePrimaryYellowBtn(ctx, Ui.GlyphView.ICON_PLAY, I18n.t("Слушать", "Listen"), () -> {
                    Ui.playConfirm(this, prefs);
                    AirAudioService.playYandexWave(ctx);
                    host.showOverlay(NowPlayingOverlay.build(ctx, host), null);
                });
                heroActions.addView(primaryBtn, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(ctx, 38)));

                View tuneBtn = makeSecondaryBtn(ctx, Ui.GlyphView.ICON_SLIDERS,
                        I18n.t("Настроить волну", "Tune My Wave"), () -> {
                            Ui.playClick(this, prefs);
                            boolean show = waveTunerDrawer.getVisibility() != View.VISIBLE;
                            waveTunerDrawer.setVisibility(show ? View.VISIBLE : View.GONE);
                            if (show) {
                                ensureWaveTunerBuilt(ctx);
                                if (firstWaveChip != null) firstWaveChip.post(firstWaveChip::requestFocus);
                            }
                        });
                LinearLayout.LayoutParams tbLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(ctx, 38));
                tbLp.leftMargin = Ui.dp(ctx, 10);
                heroActions.addView(tuneBtn, tbLp);
            } else {
                primaryBtn = makePrimaryYellowBtn(ctx, Ui.GlyphView.ICON_PHONE,
                        I18n.t("Подключить по QR", "Connect via QR"), () -> {
                            Ui.playConfirm(this, prefs);
                            host.showOverlay(WebConfigOverlay.build(ctx, host), null);
                        });
                heroActions.addView(primaryBtn, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(ctx, 38)));
            }

            LinearLayout.LayoutParams wtdLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            wtdLp.bottomMargin = Ui.dp(ctx, 16);
            body.addView(waveTunerDrawer, wtdLp);

            // 4. SHELF 1 — "Собрано для вас" (Liked + Personal Playlists + Chart)
            forYouRow = new LinearLayout(ctx);
            forYouRow.setOrientation(LinearLayout.HORIZONTAL);
            forYouRow.setClipChildren(false);
            forYouRow.setClipToPadding(false);

            myPlaylistsHeader = makeSectionHeader(ctx, I18n.t("Мои плейлисты", "My playlists"));
            myPlaylistsRow = new LinearLayout(ctx);
            myPlaylistsRow.setOrientation(LinearLayout.HORIZONTAL);
            myPlaylistsRow.setClipChildren(false);
            myPlaylistsRow.setClipToPadding(false);
            myPlaylistsScroll = new HorizontalScrollView(ctx);
            myPlaylistsScroll.setHorizontalScrollBarEnabled(false);
            myPlaylistsScroll.setClipChildren(false);
            myPlaylistsScroll.setClipToPadding(false);
            myPlaylistsScroll.addView(myPlaylistsRow);

            if (connected) {
                body.addView(makeSectionHeader(ctx, I18n.t("Коллекция и подборки", "Collection & Made for you")));

                HorizontalScrollView forYouScroll = new HorizontalScrollView(ctx);
                forYouScroll.setHorizontalScrollBarEnabled(false);
                forYouScroll.setClipChildren(false);
                forYouScroll.setClipToPadding(false);
                forYouScroll.addView(forYouRow);
                LinearLayout.LayoutParams fysLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                fysLp.bottomMargin = Ui.dp(ctx, 20);
                body.addView(forYouScroll, fysLp);

                // First static editorial card: "Мне нравится"
                forYouRow.addView(buildLikedCard(ctx));

                // Second shelf: My Playlists (hidden until loaded & non-empty)
                myPlaylistsHeader.setVisibility(View.GONE);
                myPlaylistsScroll.setVisibility(View.GONE);
                body.addView(myPlaylistsHeader);
                LinearLayout.LayoutParams mpsLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                mpsLp.bottomMargin = Ui.dp(ctx, 20);
                body.addView(myPlaylistsScroll, mpsLp);

                loadYandexShelvesAsync(ctx);
            }

            // 5. SHELF 3 — "ТВ-Радио · Прямой эфир" (Zero-Auth HTTPS MP3)
            body.addView(makeSectionHeader(ctx, I18n.t("ТВ-Радио · Прямой эфир", "TV Radio · Live")));
            HorizontalScrollView radioScroll = new HorizontalScrollView(ctx);
            radioScroll.setHorizontalScrollBarEnabled(false);
            radioScroll.setClipChildren(false);
            radioScroll.setClipToPadding(false);
            LinearLayout radioRow = new LinearLayout(ctx);
            radioRow.setOrientation(LinearLayout.HORIZONTAL);
            radioRow.setClipChildren(false);
            radioRow.setClipToPadding(false);
            radioScroll.addView(radioRow);

            List<YandexMusicApi.RadioStation> stations = YandexMusicApi.getAllRadioStations(prefs);
            for (int i = 0; i < stations.size(); i++) {
                final int idx = i;
                YandexMusicApi.RadioStation st = stations.get(i);
                View rCard = buildRadioCard(ctx, st, () -> {
                    Ui.playConfirm(this, prefs);
                    AirAudioService.playRadioStation(ctx, idx);
                    host.showOverlay(NowPlayingOverlay.build(ctx, host), null);
                });
                LinearLayout.LayoutParams rcLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 168), Ui.dp(ctx, 72));
                if (i > 0) rcLp.leftMargin = Ui.dp(ctx, 12);
                radioRow.addView(rCard, rcLp);
            }
            LinearLayout.LayoutParams rsLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rsLp.bottomMargin = Ui.dp(ctx, 12);
            body.addView(radioScroll, rsLp);

            primaryHeroBtn = primaryBtn;
            updateNowPlayingPill(MediaControlHub.get().getState());
            primaryBtn.post(primaryBtn::requestFocus);
        }

        @Override
        public boolean dispatchKeyEvent(android.view.KeyEvent event) {
            if (event.getAction() == android.view.KeyEvent.ACTION_DOWN && findFocus() == null && primaryHeroBtn != null) {
                primaryHeroBtn.requestFocus();
                return true;
            }
            return super.dispatchKeyEvent(event);
        }

        private void ensureWaveTunerBuilt(Context ctx) {
            if (waveTunerBuilt) {
                refreshAllChips();
                return;
            }
            waveTunerBuilt = true;
            waveTunerDrawer.removeAllViews();
            chipRefreshers.clear();
            firstWaveChip = null;

            addWaveChipGroup(ctx, I18n.t("Настроение", "Mood"),
                    new String[]{"all", "active", "fun", "calm", "sad"},
                    new String[]{
                            I18n.t("Любое", "Any"), I18n.t("Бодрое", "Energetic"),
                            I18n.t("Весёлое", "Upbeat"), I18n.t("Спокойное", "Calm"),
                            I18n.t("Грустное", "Sad")
                    }, () -> selMood, v -> {
                        selMood = v;
                        refreshAllChips();
                    });

            addWaveChipGroup(ctx, I18n.t("Характер", "Character"),
                    new String[]{"default", "favorite", "discover", "popular"},
                    new String[]{
                            I18n.t("Обычный", "Balanced"), I18n.t("Любимое", "Favorites"),
                            I18n.t("Незнакомое", "Discovery"), I18n.t("Популярное", "Popular")
                    }, () -> selDiv, v -> {
                        selDiv = v;
                        refreshAllChips();
                    });

            addWaveChipGroup(ctx, I18n.t("Язык", "Language"),
                    new String[]{"any", "russian", "not-russian", "without-words"},
                    new String[]{
                            I18n.t("Любой", "Any"), I18n.t("Русский", "Russian"),
                            I18n.t("Иностранный", "Foreign"), I18n.t("Без слов", "Instrumental")
                    }, () -> selLang, v -> {
                        selLang = v;
                        refreshAllChips();
                    });

            LinearLayout actions = new LinearLayout(ctx);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            aLp.topMargin = Ui.dp(ctx, 8);
            waveTunerDrawer.addView(actions, aLp);

            View applyBtn = makePrimaryYellowBtn(ctx, Ui.GlyphView.ICON_PLAY,
                    I18n.t("Применить и запустить", "Apply & play"), () -> {
                        Ui.playConfirm(this, prefs);
                        AirAudioService.applyWaveSettingsAndRestart(ctx, selMood, selDiv, selLang);
                        waveDescLabel.setText(Prefs.describeWaveSettings(prefs));
                        waveTunerDrawer.setVisibility(View.GONE);
                        host.showOverlay(NowPlayingOverlay.build(ctx, host), null);
                    });
            actions.addView(applyBtn, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(ctx, 36)));

            View resetBtn = makeSecondaryBtn(ctx, 0, I18n.t("Сбросить", "Reset"), () -> {
                Ui.playClick(this, prefs);
                selMood = "all";
                selDiv = "default";
                selLang = "any";
                refreshAllChips();
            });
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(ctx, 36));
            rLp.leftMargin = Ui.dp(ctx, 10);
            actions.addView(resetBtn, rLp);

            refreshAllChips();
        }

        private void refreshAllChips() {
            for (Runnable r : chipRefreshers) r.run();
        }

        private interface StrSupplier { String get(); }
        private interface StrConsumer { void accept(String val); }

        private void addWaveChipGroup(Context ctx, String label, String[] keys, String[] titles,
                                      StrSupplier getter, StrConsumer onPick) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rLp.bottomMargin = Ui.dp(ctx, 10);
            waveTunerDrawer.addView(row, rLp);

            TextView lbl = new TextView(ctx);
            lbl.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(lbl, 12.5f);
            lbl.setTextColor(TEXT_SEC);
            lbl.setText(label);
            row.addView(lbl, new LinearLayout.LayoutParams(Ui.dp(ctx, 104), LinearLayout.LayoutParams.WRAP_CONTENT));

            for (int i = 0; i < keys.length; i++) {
                final String k = keys[i];
                TextView chip = new TextView(ctx);
                chip.setTypeface(Ui.FONT_MEDIUM);
                Ui.setTextSizeU(chip, 12.2f);
                chip.setText(titles[i]);
                chip.setFocusable(true);
                chip.setFocusableInTouchMode(true);
                chip.setClickable(true);
                chip.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 6), Ui.dp(ctx, 12), Ui.dp(ctx, 6));

                Runnable styleFn = () -> {
                    boolean active = k.equals(getter.get());
                    boolean focused = chip.isFocused();
                    chip.setBackground(makeChipBg(ctx, active));
                    chip.setTextColor((focused || active) ? INK_DARK : TEXT_PRI);
                };
                chipRefreshers.add(styleFn);

                chip.setOnFocusChangeListener((v, f) -> {
                    if (f) Ui.playClick(v, prefs);
                    boolean active = k.equals(getter.get());
                    chip.setTextColor((f || active) ? INK_DARK : TEXT_PRI);
                });
                chip.setOnClickListener(v -> {
                    Ui.playToggle(v, prefs, true);
                    onPick.accept(k);
                });
                LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                if (i > 0) cLp.leftMargin = Ui.dp(ctx, 8);
                row.addView(chip, cLp);
                if (firstWaveChip == null) firstWaveChip = chip;
            }
        }

        private void loadYandexShelvesAsync(Context ctx) {
            final String token = prefs.getYandexToken();
            final String uid = prefs.getYandexUid();
            HUB_IO.execute(() -> {
                List<YandexMusicApi.PlaylistInfo> personal = YandexMusicApi.fetchPersonalPlaylists(token);
                MAIN.post(() -> {
                    if (!isAttachedToWindow()) return;
                    for (YandexMusicApi.PlaylistInfo pl : personal) {
                        forYouRow.addView(buildPlaylistPosterCard(ctx, pl));
                    }
                });

                List<YandexMusicApi.PlaylistInfo> mine = YandexMusicApi.fetchPlaylists(token, uid);
                MAIN.post(() -> {
                    if (!isAttachedToWindow() || mine.isEmpty()) return;
                    myPlaylistsHeader.setVisibility(View.VISIBLE);
                    myPlaylistsScroll.setVisibility(View.VISIBLE);
                    myPlaylistsRow.removeAllViews();
                    for (int i = 0; i < mine.size(); i++) {
                        View card = buildPlaylistPosterCard(ctx, mine.get(i));
                        if (i == 0) {
                            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) card.getLayoutParams();
                            if (lp != null) lp.leftMargin = 0;
                        }
                        myPlaylistsRow.addView(card);
                    }
                });
            });
        }

        private View buildLikedCard(Context ctx) {
            LinearLayout card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setFocusable(true);
            card.setFocusableInTouchMode(true);
            card.setClickable(true);
            card.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 6), Ui.dp(ctx, 6), Ui.dp(ctx, 8));
            card.setBackground(makePosterFocusBg(ctx));

            int artPx = Ui.dp(ctx, 128);
            FrameLayout artBox = new FrameLayout(ctx);
            GradientDrawable abBg = new GradientDrawable();
            abBg.setCornerRadius(Ui.dpf(ctx, 10));
            abBg.setColor(0xFF28171C);
            abBg.setStroke(Math.max(1, Ui.dp(ctx, 0.8f)), BORDER_HAIR);
            artBox.setBackground(abBg);
            Ui.GlyphView heart = new Ui.GlyphView(ctx, Ui.GlyphView.ICON_HEART_FILLED, Ui.COLOR_YM_YELLOW);
            FrameLayout.LayoutParams hLp = new FrameLayout.LayoutParams(Ui.dp(ctx, 42), Ui.dp(ctx, 42));
            hLp.gravity = Gravity.CENTER;
            artBox.addView(heart, hLp);
            card.addView(artBox, new LinearLayout.LayoutParams(artPx, artPx));

            TextView title = new TextView(ctx);
            title.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(title, 13f);
            title.setTextColor(Ui.createInvertedTextColors(TEXT_PRI));
            title.setDuplicateParentStateEnabled(true);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setText(I18n.t("Мне нравится", "Liked tracks"));
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(artPx, LinearLayout.LayoutParams.WRAP_CONTENT);
            tLp.topMargin = Ui.dp(ctx, 8);
            card.addView(title, tLp);

            TextView sub = new TextView(ctx);
            sub.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(sub, 11.5f);
            sub.setTextColor(Ui.createInvertedSubtextColors());
            sub.setDuplicateParentStateEnabled(true);
            sub.setSingleLine(true);
            sub.setText(I18n.t("Коллекция", "Collection"));
            card.addView(sub, new LinearLayout.LayoutParams(artPx, LinearLayout.LayoutParams.WRAP_CONTENT));

            card.setOnFocusChangeListener((v, f) -> {
                if (f) Ui.playClick(v, prefs);
                Ui.animateFocusScale(v, f, 1.03f);
            });
            card.setOnClickListener(v -> {
                Ui.playConfirm(this, prefs);
                host.showOverlay(buildPlaylistBrowserScreen(ctx, host,
                        I18n.t("Мне нравится", "Liked tracks"), prefs.getYandexUid(), "", true), null);
            });
            card.setOnLongClickListener(v -> {
                Ui.playConfirm(this, prefs);
                AirAudioService.playYandexLikes(ctx);
                host.showOverlay(NowPlayingOverlay.build(ctx, host), null);
                return true;
            });

            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            card.setLayoutParams(cLp);
            return card;
        }

        private View buildPlaylistPosterCard(Context ctx, YandexMusicApi.PlaylistInfo pl) {
            LinearLayout card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setFocusable(true);
            card.setFocusableInTouchMode(true);
            card.setClickable(true);
            card.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 6), Ui.dp(ctx, 6), Ui.dp(ctx, 8));
            card.setBackground(makePosterFocusBg(ctx));

            int artPx = Ui.dp(ctx, 128);
            ThumbView thumb = new ThumbView(ctx, 10);
            card.addView(thumb, new LinearLayout.LayoutParams(artPx, artPx));

            if (!pl.coverUri.isEmpty()) {
                Bitmap cached = YandexMusicApi.getCachedThumb(pl.coverUri);
                if (cached != null) {
                    thumb.setBitmap(cached);
                } else {
                    HUB_IO.execute(() -> {
                        Bitmap b = YandexMusicApi.downloadThumbBitmap(pl.coverUri, 200);
                        if (b != null) {
                            MAIN.post(() -> {
                                if (thumb.isAttachedToWindow()) thumb.setBitmap(b);
                            });
                        }
                    });
                }
            }

            TextView title = new TextView(ctx);
            title.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(title, 13f);
            title.setTextColor(Ui.createInvertedTextColors(TEXT_PRI));
            title.setDuplicateParentStateEnabled(true);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setText(pl.title);
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(artPx, LinearLayout.LayoutParams.WRAP_CONTENT);
            tLp.topMargin = Ui.dp(ctx, 8);
            card.addView(title, tLp);

            TextView sub = new TextView(ctx);
            sub.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(sub, 11.5f);
            sub.setTextColor(Ui.createInvertedSubtextColors());
            sub.setDuplicateParentStateEnabled(true);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            sub.setText(!pl.subtitle.isEmpty() ? pl.subtitle : (pl.trackCount + I18n.t(" тр.", " tr.")));
            card.addView(sub, new LinearLayout.LayoutParams(artPx, LinearLayout.LayoutParams.WRAP_CONTENT));

            card.setOnFocusChangeListener((v, f) -> {
                if (f) Ui.playClick(v, prefs);
                Ui.animateFocusScale(v, f, 1.03f);
            });
            card.setOnClickListener(v -> {
                Ui.playConfirm(this, prefs);
                host.showOverlay(buildPlaylistBrowserScreen(ctx, host, pl.title, pl.ownerUid, pl.kind, false), null);
            });
            card.setOnLongClickListener(v -> {
                Ui.playConfirm(this, prefs);
                AirAudioService.playYandexPlaylist(ctx, pl.ownerUid, pl.kind, pl.title);
                host.showOverlay(NowPlayingOverlay.build(ctx, host), null);
                return true;
            });

            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cLp.leftMargin = Ui.dp(ctx, 10);
            card.setLayoutParams(cLp);
            return card;
        }

        private View buildRadioCard(Context ctx, YandexMusicApi.RadioStation st, Runnable onClick) {
            LinearLayout card = new LinearLayout(ctx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setFocusable(true);
            card.setFocusableInTouchMode(true);
            card.setClickable(true);
            card.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 12), Ui.dp(ctx, 14), Ui.dp(ctx, 12));
            card.setBackground(makeCardBtnBg(ctx, 12));

            TextView name = new TextView(ctx);
            name.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(name, 13.5f);
            name.setTextColor(Ui.createInvertedTextColors(TEXT_PRI));
            name.setDuplicateParentStateEnabled(true);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setText(st.name);
            card.addView(name);

            TextView genre = new TextView(ctx);
            genre.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(genre, 11.5f);
            genre.setTextColor(Ui.createInvertedSubtextColors());
            genre.setDuplicateParentStateEnabled(true);
            genre.setSingleLine(true);
            genre.setEllipsize(TextUtils.TruncateAt.END);
            genre.setText(st.genre);
            LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            gLp.topMargin = Ui.dp(ctx, 2);
            card.addView(genre, gLp);

            card.setOnFocusChangeListener((v, f) -> {
                if (f) Ui.playClick(v, prefs);
            });
            card.setOnClickListener(v -> onClick.run());
            return card;
        }

        private View buildNowPlayingShortcut(Context ctx) {
            LinearLayout pill = new LinearLayout(ctx);
            pill.setOrientation(LinearLayout.HORIZONTAL);
            pill.setGravity(Gravity.CENTER_VERTICAL);
            pill.setFocusable(true);
            pill.setFocusableInTouchMode(true);
            pill.setClickable(true);
            pill.setBackground(makeCardBtnBg(ctx, 10));
            pill.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 4), Ui.dp(ctx, 12), Ui.dp(ctx, 4));
            pill.setVisibility(View.GONE);

            nowPlayingThumb = new ThumbView(ctx, 6);
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 24), Ui.dp(ctx, 24));
            tLp.rightMargin = Ui.dp(ctx, 8);
            pill.addView(nowPlayingThumb, tLp);

            nowPlayingText = new TextView(ctx);
            nowPlayingText.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(nowPlayingText, 12.2f);
            nowPlayingText.setTextColor(Ui.createInvertedTextColors(TEXT_PRI));
            nowPlayingText.setDuplicateParentStateEnabled(true);
            nowPlayingText.setSingleLine(true);
            nowPlayingText.setEllipsize(TextUtils.TruncateAt.END);
            nowPlayingText.setMaxWidth(Ui.dp(ctx, 180));
            pill.addView(nowPlayingText);

            pill.setOnFocusChangeListener((v, f) -> {
                if (f) Ui.playClick(v, prefs);
            });
            pill.setOnClickListener(v -> {
                Ui.playConfirm(this, prefs);
                host.showOverlay(NowPlayingOverlay.build(ctx, host), null);
            });
            return pill;
        }

        private void updateNowPlayingPill(MediaControlHub.TrackState st) {
            if (nowPlayingPill == null) return;
            if (st != null && st.active) {
                nowPlayingPill.setVisibility(View.VISIBLE);
                nowPlayingThumb.setBitmap(st.artwork);
                nowPlayingText.setText(st.title);
            } else {
                nowPlayingPill.setVisibility(View.GONE);
            }
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            MediaControlHub.get().addListener(mediaListener);
        }

        @Override
        protected void onDetachedFromWindow() {
            MediaControlHub.get().removeListener(mediaListener);
            super.onDetachedFromWindow();
        }

        private View makeHeaderBtn(Context ctx, int icon, String text, Runnable action) {
            LinearLayout btn = new LinearLayout(ctx);
            btn.setOrientation(LinearLayout.HORIZONTAL);
            btn.setGravity(Gravity.CENTER_VERTICAL);
            btn.setFocusable(true);
            btn.setFocusableInTouchMode(true);
            btn.setClickable(true);
            btn.setBackground(makeCardBtnBg(ctx, 10));
            btn.setPadding(Ui.dp(ctx, 12), 0, Ui.dp(ctx, 12), 0);

            Ui.GlyphView gv = null;
            if (icon != 0) {
                gv = new Ui.GlyphView(ctx, icon, TEXT_SEC);
                LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 14), Ui.dp(ctx, 14));
                gLp.rightMargin = Ui.dp(ctx, 6);
                btn.addView(gv, gLp);
            }
            TextView tv = new TextView(ctx);
            tv.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(tv, 12.5f);
            tv.setTextColor(Ui.createInvertedTextColors(TEXT_PRI));
            tv.setDuplicateParentStateEnabled(true);
            tv.setText(text);
            btn.addView(tv);

            final Ui.GlyphView refG = gv;
            btn.setOnFocusChangeListener((v, f) -> {
                if (f) Ui.playClick(v, prefs);
                if (refG != null) refG.setTint(f ? INK_DARK : TEXT_SEC);
            });
            btn.setOnClickListener(v -> action.run());
            return btn;
        }

        private View makePrimaryYellowBtn(Context ctx, int icon, String text, Runnable action) {
            LinearLayout btn = new LinearLayout(ctx);
            btn.setOrientation(LinearLayout.HORIZONTAL);
            btn.setGravity(Gravity.CENTER);
            btn.setFocusable(true);
            btn.setFocusableInTouchMode(true);
            btn.setClickable(true);
            btn.setPadding(Ui.dp(ctx, 18), 0, Ui.dp(ctx, 20), 0);

            GradientDrawable normal = new GradientDrawable();
            normal.setCornerRadius(Ui.dpf(ctx, 10));
            normal.setColor(Ui.COLOR_YM_YELLOW);

            GradientDrawable focused = new GradientDrawable();
            focused.setCornerRadius(Ui.dpf(ctx, 10));
            focused.setColor(0xFFFFFFFF);

            StateListDrawable bg = new StateListDrawable();
            bg.addState(new int[]{android.R.attr.state_focused}, focused);
            bg.addState(new int[]{android.R.attr.state_pressed}, focused);
            bg.addState(new int[]{}, normal);
            btn.setBackground(bg);

            if (icon != 0) {
                Ui.GlyphView gv = new Ui.GlyphView(ctx, icon, INK_DARK);
                LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 14), Ui.dp(ctx, 14));
                gLp.rightMargin = Ui.dp(ctx, 8);
                btn.addView(gv, gLp);
            }
            TextView tv = new TextView(ctx);
            tv.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(tv, 13.5f);
            tv.setTextColor(INK_DARK);
            tv.setText(text);
            btn.addView(tv);

            btn.setOnFocusChangeListener((v, f) -> {
                if (f) Ui.playClick(v, prefs);
                Ui.animateFocusScale(v, f, 1.03f);
            });
            btn.setOnClickListener(v -> action.run());
            return btn;
        }

        private View makeSecondaryBtn(Context ctx, int icon, String text, Runnable action) {
            LinearLayout btn = new LinearLayout(ctx);
            btn.setOrientation(LinearLayout.HORIZONTAL);
            btn.setGravity(Gravity.CENTER);
            btn.setFocusable(true);
            btn.setFocusableInTouchMode(true);
            btn.setClickable(true);
            btn.setBackground(makeCardBtnBg(ctx, 10));
            btn.setPadding(Ui.dp(ctx, 14), 0, Ui.dp(ctx, 16), 0);

            Ui.GlyphView gv = null;
            if (icon != 0) {
                gv = new Ui.GlyphView(ctx, icon, TEXT_PRI);
                LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 14), Ui.dp(ctx, 14));
                gLp.rightMargin = Ui.dp(ctx, 8);
                btn.addView(gv, gLp);
            }
            TextView tv = new TextView(ctx);
            tv.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(tv, 13f);
            tv.setTextColor(Ui.createInvertedTextColors(TEXT_PRI));
            tv.setDuplicateParentStateEnabled(true);
            tv.setText(text);
            btn.addView(tv);

            final Ui.GlyphView refG = gv;
            btn.setOnFocusChangeListener((v, f) -> {
                if (f) Ui.playClick(v, prefs);
                if (refG != null) refG.setTint(f ? INK_DARK : TEXT_PRI);
            });
            btn.setOnClickListener(v -> action.run());
            return btn;
        }

        private TextView makeSectionHeader(Context ctx, String text) {
            TextView tv = new TextView(ctx);
            tv.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(tv, 14.5f);
            tv.setTextColor(TEXT_PRI);
            tv.setText(text);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(ctx, 4);
            lp.bottomMargin = Ui.dp(ctx, 10);
            tv.setLayoutParams(lp);
            return tv;
        }
    }

    /**
     * Full-screen Playlist / Liked Tracklist Browser with instant Play All, Shuffle,
     * per-track launch, and Hold-OK -> "Play Next" queue insertion.
     */
    private static View buildPlaylistBrowserScreen(Context ctx, MainActivity host,
                                                   String playlistTitle, String ownerUid,
                                                   String kind, boolean isLikes) {
        Prefs prefs = host.getPrefs();
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG_PAGE);
        root.setClickable(true);
        int padX = Ui.dp(ctx, prefs.isOverscanSafe() ? 48 : 36);
        int padY = Ui.dp(ctx, prefs.isOverscanSafe() ? 24 : 20);
        root.setPadding(padX, padY, padX, padY);

        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hLp.bottomMargin = Ui.dp(ctx, 14);
        root.addView(header, hLp);

        TextView backBtn = new TextView(ctx);
        backBtn.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(backBtn, 13f);
        backBtn.setTextColor(Ui.createInvertedTextColors(TEXT_PRI));
        backBtn.setBackground(makeCardBtnBg(ctx, 10));
        backBtn.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 8), Ui.dp(ctx, 14), Ui.dp(ctx, 8));
        backBtn.setFocusable(true);
        backBtn.setFocusableInTouchMode(true);
        backBtn.setClickable(true);
        backBtn.setText(I18n.t("Назад", "Back"));
        backBtn.setOnClickListener(v -> host.showOverlay(MusicHubOverlay.build(ctx, host), null));
        header.addView(backBtn);

        LinearLayout titleCol = new LinearLayout(ctx);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tcLp.leftMargin = Ui.dp(ctx, 16);
        tcLp.rightMargin = Ui.dp(ctx, 12);
        header.addView(titleCol, tcLp);

        TextView titleTv = new TextView(ctx);
        titleTv.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(titleTv, 19f);
        titleTv.setTextColor(TEXT_PRI);
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        titleTv.setText(playlistTitle);
        titleCol.addView(titleTv);

        TextView subTv = new TextView(ctx);
        subTv.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(subTv, 12f);
        subTv.setTextColor(TEXT_SEC);
        subTv.setText(I18n.t("Загрузка треков…", "Loading tracks…"));
        titleCol.addView(subTv);

        final java.util.concurrent.atomic.AtomicReference<List<YandexMusicApi.TrackItem>> loadedHolder =
                new java.util.concurrent.atomic.AtomicReference<>(java.util.Collections.emptyList());

        TextView playAllBtn = new TextView(ctx);
        playAllBtn.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(playAllBtn, 13f);
        playAllBtn.setTextColor(INK_DARK);
        GradientDrawable paNorm = new GradientDrawable();
        paNorm.setCornerRadius(Ui.dpf(ctx, 10));
        paNorm.setColor(Ui.COLOR_YM_YELLOW);
        GradientDrawable paFoc = new GradientDrawable();
        paFoc.setCornerRadius(Ui.dpf(ctx, 10));
        paFoc.setColor(0xFFFFFFFF);
        StateListDrawable paBg = new StateListDrawable();
        paBg.addState(new int[]{android.R.attr.state_focused}, paFoc);
        paBg.addState(new int[]{}, paNorm);
        playAllBtn.setBackground(paBg);
        playAllBtn.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 8), Ui.dp(ctx, 16), Ui.dp(ctx, 8));
        playAllBtn.setFocusable(true);
        playAllBtn.setFocusableInTouchMode(true);
        playAllBtn.setClickable(true);
        playAllBtn.setText(I18n.t("▶ Слушать всё", "▶ Play all"));
        playAllBtn.setOnClickListener(v -> {
            Ui.playConfirm(root, prefs);
            if (isLikes) {
                AirAudioService.playYandexLikes(ctx);
            } else if (!loadedHolder.get().isEmpty()) {
                AirAudioService.playYandexTrackList(ctx, playlistTitle, loadedHolder.get(), 0);
            } else {
                AirAudioService.playYandexPlaylist(ctx, ownerUid, kind, playlistTitle);
            }
            host.showOverlay(NowPlayingOverlay.build(ctx, host), null);
        });
        header.addView(playAllBtn);

        TextView shufBtn = new TextView(ctx);
        shufBtn.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(shufBtn, 13f);
        shufBtn.setTextColor(Ui.createInvertedTextColors(TEXT_PRI));
        shufBtn.setBackground(makeCardBtnBg(ctx, 10));
        shufBtn.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 8), Ui.dp(ctx, 14), Ui.dp(ctx, 8));
        shufBtn.setFocusable(true);
        shufBtn.setFocusableInTouchMode(true);
        shufBtn.setClickable(true);
        shufBtn.setText(I18n.t("🔀 Перемешать", "🔀 Shuffle"));
        shufBtn.setOnClickListener(v -> {
            Ui.playConfirm(root, prefs);
            prefs.setShuffle(true);
            if (isLikes) {
                AirAudioService.playYandexLikes(ctx);
            } else if (!loadedHolder.get().isEmpty()) {
                AirAudioService.playYandexTrackList(ctx, playlistTitle, loadedHolder.get(), 0);
            } else {
                AirAudioService.playYandexPlaylist(ctx, ownerUid, kind, playlistTitle);
            }
            host.showOverlay(NowPlayingOverlay.build(ctx, host), null);
        });
        LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        shLp.leftMargin = Ui.dp(ctx, 8);
        header.addView(shufBtn, shLp);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        HUB_IO.execute(() -> {
            String token = prefs.getYandexToken();
            final List<YandexMusicApi.TrackItem> tracks;
            if (isLikes) {
                YandexMusicApi.LikedResult lr = YandexMusicApi.fetchLikedTracks(token, ownerUid, 120);
                tracks = lr.tracks;
            } else {
                tracks = YandexMusicApi.fetchPlaylistTracks(token, ownerUid, kind);
            }
            MAIN.post(() -> {
                if (!list.isAttachedToWindow()) return;
                loadedHolder.set(tracks);
                list.removeAllViews();
                if (tracks.isEmpty()) {
                    subTv.setText(I18n.t("Нет доступных треков", "No playable tracks"));
                    return;
                }
                subTv.setText(tracks.size() + I18n.t(" треков  ·  Долгий OK — играть следующим",
                        " tracks  ·  Hold OK — play next"));
                for (int i = 0; i < tracks.size(); i++) {
                    final int idx = i;
                    final YandexMusicApi.TrackItem tr = tracks.get(i);
                    View row = buildSearchTrackRow(ctx, tr, () -> {
                        Ui.playConfirm(root, prefs);
                        AirAudioService.playYandexTrackList(ctx, playlistTitle, tracks, idx);
                        host.showOverlay(NowPlayingOverlay.build(ctx, host), null);
                    }, () -> {
                        Ui.playToggle(root, prefs, true);
                        AirAudioService.insertPlayNext(ctx, tr);
                    });
                    list.addView(row);
                }
            });
        });

        playAllBtn.post(playAllBtn::requestFocus);
        return root;
    }

    /**
     * Full-screen Visual Track Search with real album covers.
     */
    private static View buildSearchScreen(Context ctx, MainActivity host) {
        Prefs prefs = host.getPrefs();
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG_PAGE);
        root.setClickable(true);
        int padX = Ui.dp(ctx, prefs.isOverscanSafe() ? 48 : 36);
        int padY = Ui.dp(ctx, prefs.isOverscanSafe() ? 24 : 20);
        root.setPadding(padX, padY, padX, padY);

        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hLp.bottomMargin = Ui.dp(ctx, 16);
        root.addView(header, hLp);

        TextView backBtn = new TextView(ctx);
        backBtn.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(backBtn, 13f);
        backBtn.setTextColor(Ui.createInvertedTextColors(TEXT_PRI));
        backBtn.setBackground(makeCardBtnBg(ctx, 10));
        backBtn.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 8), Ui.dp(ctx, 14), Ui.dp(ctx, 8));
        backBtn.setFocusable(true);
        backBtn.setFocusableInTouchMode(true);
        backBtn.setClickable(true);
        backBtn.setText(I18n.t("Назад", "Back"));
        backBtn.setOnClickListener(v -> host.showOverlay(MusicHubOverlay.build(ctx, host), null));
        header.addView(backBtn);

        EditText input = new EditText(ctx);
        input.setHint(I18n.t("Трек или исполнитель", "Track or artist"));
        input.setHintTextColor(TEXT_MUTED);
        input.setTextColor(TEXT_PRI);
        input.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(input, 15f);
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        GradientDrawable inBg = new GradientDrawable();
        inBg.setCornerRadius(Ui.dpf(ctx, 10));
        inBg.setColor(BG_CARD);
        inBg.setStroke(Math.max(1, Ui.dp(ctx, 0.8f)), BORDER_HAIR);
        input.setBackground(inBg);
        input.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 10), Ui.dp(ctx, 16), Ui.dp(ctx, 10));
        LinearLayout.LayoutParams inLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        inLp.leftMargin = Ui.dp(ctx, 12);
        inLp.rightMargin = Ui.dp(ctx, 12);
        header.addView(input, inLp);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout results = new LinearLayout(ctx);
        results.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(results);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        Runnable doSearch = () -> {
            String q = input.getText() != null ? input.getText().toString().trim() : "";
            if (q.length() < 2) return;
            results.removeAllViews();
            TextView st = new TextView(ctx);
            st.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(st, 13.5f);
            st.setTextColor(TEXT_SEC);
            st.setPadding(Ui.dp(ctx, 8), Ui.dp(ctx, 12), Ui.dp(ctx, 8), Ui.dp(ctx, 12));
            st.setText(I18n.t("Поиск…", "Searching…"));
            results.addView(st);

            HUB_IO.execute(() -> {
                List<YandexMusicApi.TrackItem> found = YandexMusicApi.searchTracks(prefs.getYandexToken(), q);
                MAIN.post(() -> {
                    if (!results.isAttachedToWindow()) return;
                    results.removeAllViews();
                    if (found.isEmpty()) {
                        st.setText(I18n.t("Ничего не найдено", "Nothing found"));
                        results.addView(st);
                        return;
                    }
                    TextView tip = new TextView(ctx);
                    tip.setTypeface(Ui.FONT_REGULAR);
                    Ui.setTextSizeU(tip, 11.5f);
                    tip.setTextColor(TEXT_MUTED);
                    tip.setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 2), Ui.dp(ctx, 10), Ui.dp(ctx, 8));
                    tip.setText(I18n.t("OK — воспроизвести  ·  Долгий OK — играть следующим",
                            "OK — play  ·  Hold OK — play next"));
                    results.addView(tip);
                    View first = null;
                    for (int i = 0; i < found.size(); i++) {
                        final int idx = i;
                        YandexMusicApi.TrackItem tr = found.get(i);
                        View row = buildSearchTrackRow(ctx, tr, () -> {
                            Ui.playConfirm(root, prefs);
                            AirAudioService.playYandexTrackList(ctx, q, found, idx);
                            host.showOverlay(NowPlayingOverlay.build(ctx, host), null);
                        }, () -> {
                            Ui.playToggle(root, prefs, true);
                            AirAudioService.insertPlayNext(ctx, tr);
                        });
                        results.addView(row);
                        if (first == null) first = row;
                    }
                    if (first != null) first.post(first::requestFocus);
                });
            });
        };

        TextView goBtn = new TextView(ctx);
        goBtn.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(goBtn, 13.5f);
        goBtn.setTextColor(INK_DARK);
        GradientDrawable goNormal = new GradientDrawable();
        goNormal.setCornerRadius(Ui.dpf(ctx, 10));
        goNormal.setColor(Ui.COLOR_YM_YELLOW);
        GradientDrawable goFocus = new GradientDrawable();
        goFocus.setCornerRadius(Ui.dpf(ctx, 10));
        goFocus.setColor(0xFFFFFFFF);
        StateListDrawable goBg = new StateListDrawable();
        goBg.addState(new int[]{android.R.attr.state_focused}, goFocus);
        goBg.addState(new int[]{}, goNormal);
        goBtn.setBackground(goBg);
        goBtn.setPadding(Ui.dp(ctx, 18), Ui.dp(ctx, 10), Ui.dp(ctx, 18), Ui.dp(ctx, 10));
        goBtn.setFocusable(true);
        goBtn.setFocusableInTouchMode(true);
        goBtn.setClickable(true);
        goBtn.setText(I18n.t("Найти", "Search"));
        goBtn.setOnClickListener(v -> doSearch.run());
        header.addView(goBtn);

        input.setOnEditorActionListener((v, actionId, ev) -> {
            doSearch.run();
            return true;
        });

        input.post(input::requestFocus);
        return root;
    }

    private static View buildSearchTrackRow(Context ctx, YandexMusicApi.TrackItem tr,
                                            Runnable onClick, Runnable onLongClick) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);
        row.setClickable(true);
        row.setLongClickable(onLongClick != null);
        row.setBackground(makePosterFocusBg(ctx));
        row.setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 8), Ui.dp(ctx, 14), Ui.dp(ctx, 8));

        ThumbView thumb = new ThumbView(ctx, 6);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 44), Ui.dp(ctx, 44));
        tLp.rightMargin = Ui.dp(ctx, 14);
        row.addView(thumb, tLp);

        if (!tr.coverUri.isEmpty()) {
            Bitmap cached = YandexMusicApi.getCachedThumb(tr.coverUri);
            if (cached != null) {
                thumb.setBitmap(cached);
            } else {
                HUB_IO.execute(() -> {
                    Bitmap b = YandexMusicApi.downloadThumbBitmap(tr.coverUri, 120);
                    if (b != null) MAIN.post(() -> { if (thumb.isAttachedToWindow()) thumb.setBitmap(b); });
                });
            }
        }

        LinearLayout col = new LinearLayout(ctx);
        col.setOrientation(LinearLayout.VERTICAL);
        row.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(title, 14f);
        title.setTextColor(Ui.createInvertedTextColors(TEXT_PRI));
        title.setDuplicateParentStateEnabled(true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setText(tr.title);
        col.addView(title);

        TextView artist = new TextView(ctx);
        artist.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(artist, 12f);
        artist.setTextColor(Ui.createInvertedSubtextColors());
        artist.setDuplicateParentStateEnabled(true);
        artist.setSingleLine(true);
        artist.setEllipsize(TextUtils.TruncateAt.END);
        artist.setText(tr.artist);
        col.addView(artist);

        if (tr.durationMs > 0) {
            long sec = tr.durationMs / 1000L;
            TextView dur = new TextView(ctx);
            dur.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(dur, 12f);
            dur.setFontFeatureSettings("tnum");
            dur.setTextColor(Ui.createInvertedSubtextColors());
            dur.setDuplicateParentStateEnabled(true);
            dur.setText(String.format(java.util.Locale.US, "%d:%02d", sec / 60L, sec % 60L));
            row.addView(dur);
        }

        row.setOnClickListener(v -> onClick.run());
        if (onLongClick != null) {
            row.setOnLongClickListener(v -> {
                onLongClick.run();
                return true;
            });
        }
        return row;
    }

    private static StateListDrawable makeCardBtnBg(Context ctx, float radiusU) {
        float r = Ui.dpf(ctx, radiusU);
        GradientDrawable normal = new GradientDrawable();
        normal.setCornerRadius(r);
        normal.setColor(BG_CHIP);
        normal.setStroke(Math.max(1, Ui.dp(ctx, 0.8f)), BORDER_HAIR);

        GradientDrawable focused = new GradientDrawable();
        focused.setCornerRadius(r);
        focused.setColor(0xFFF5F5F7);

        StateListDrawable sld = new StateListDrawable();
        sld.addState(new int[]{android.R.attr.state_focused}, focused);
        sld.addState(new int[]{android.R.attr.state_pressed}, focused);
        sld.addState(new int[]{}, normal);
        return sld;
    }

    private static StateListDrawable makePosterFocusBg(Context ctx) {
        float r = Ui.dpf(ctx, 12);
        GradientDrawable normal = new GradientDrawable();
        normal.setCornerRadius(r);
        normal.setColor(0x00000000);

        GradientDrawable focused = new GradientDrawable();
        focused.setCornerRadius(r);
        focused.setColor(0xFFF5F5F7);

        StateListDrawable sld = new StateListDrawable();
        sld.addState(new int[]{android.R.attr.state_focused}, focused);
        sld.addState(new int[]{android.R.attr.state_pressed}, focused);
        sld.addState(new int[]{}, normal);
        return sld;
    }

    private static StateListDrawable makeChipBg(Context ctx, boolean selected) {
        float r = Ui.dpf(ctx, 8);
        GradientDrawable normal = new GradientDrawable();
        normal.setCornerRadius(r);
        normal.setColor(selected ? Ui.COLOR_YM_YELLOW : BG_CHIP);

        GradientDrawable focused = new GradientDrawable();
        focused.setCornerRadius(r);
        focused.setColor(0xFFF5F5F7);

        StateListDrawable sld = new StateListDrawable();
        sld.addState(new int[]{android.R.attr.state_focused}, focused);
        sld.addState(new int[]{android.R.attr.state_pressed}, focused);
        sld.addState(new int[]{}, normal);
        return sld;
    }

    /**
     * Restrained editorial geometric wave ribbons on the right half of the "My Wave" Hero card.
     * Pure thin hairlines — zero glossy orbs, zero blur blobs, 0% CPU.
     */
    private static final class WaveRibbonCanvas extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        WaveRibbonCanvas(Context ctx) {
            super(ctx);
            setWillNotDraw(false);
            p.setStyle(Paint.Style.STROKE);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;

            float x0 = w * 0.44f;
            for (int i = 0; i < 6; i++) {
                float frac = i / 5f;
                int alpha = Math.round(16 + (1f - Math.abs(frac - 0.5f) * 1.6f) * 42);
                p.setColor((alpha << 24) | (Ui.COLOR_YM_YELLOW & 0x00FFFFFF));
                p.setStrokeWidth(Ui.dpf(getContext(), 1.1f + (i == 2 ? 0.5f : 0f)));

                float baseY = h * (0.24f + frac * 0.52f);
                float amp = h * (0.14f + (i % 3) * 0.05f);
                path.reset();
                path.moveTo(x0, baseY + amp * 0.4f);
                path.cubicTo(
                        x0 + (w - x0) * 0.30f, baseY - amp,
                        x0 + (w - x0) * 0.66f, baseY + amp,
                        w + Ui.dpf(getContext(), 8), baseY - amp * 0.35f);
                c.drawPath(path, p);
            }
        }
    }

    /**
     * Crisp rounded album artwork thumbnail with quiet matte placeholder (no shine/glow slop).
     */
    static final class ThumbView extends View {
        private final float radiusU;
        private Bitmap bitmap;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Rect src = new Rect();
        private final RectF dst = new RectF();
        private final Path clip = new Path();

        ThumbView(Context ctx, float radiusU) {
            super(ctx);
            this.radiusU = radiusU;
            setWillNotDraw(false);
            border.setStyle(Paint.Style.STROKE);
            border.setColor(BORDER_HAIR);
            border.setStrokeWidth(Math.max(1f, Ui.dpf(ctx, 0.8f)));
        }

        void setBitmap(Bitmap b) {
            this.bitmap = b;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float r = Ui.dpf(getContext(), radiusU);
            dst.set(0, 0, w, h);
            clip.reset();
            clip.addRoundRect(dst, r, r, Path.Direction.CW);
            c.save();
            c.clipPath(clip);

            if (bitmap != null && !bitmap.isRecycled()) {
                int bw = bitmap.getWidth(), bh = bitmap.getHeight();
                int sq = Math.min(bw, bh);
                src.set((bw - sq) / 2, (bh - sq) / 2, (bw + sq) / 2, (bh + sq) / 2);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFFFFFFFF);
                c.drawBitmap(bitmap, src, dst, paint);
            } else {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFF1D1D23);
                c.drawRect(dst, paint);
                float cx = w * 0.5f, cy = h * 0.5f, s = Math.min(w, h) * 0.34f;
                paint.setColor(0x55FFFFFF);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1.4f, Ui.dpf(getContext(), 1.6f)));
                paint.setStrokeCap(Paint.Cap.ROUND);
                c.drawLine(cx - s * 0.14f, cy + s * 0.24f, cx - s * 0.14f, cy - s * 0.30f, paint);
                c.drawLine(cx + s * 0.28f, cy + s * 0.16f, cx + s * 0.28f, cy - s * 0.36f, paint);
                c.drawLine(cx - s * 0.14f, cy - s * 0.30f, cx + s * 0.28f, cy - s * 0.36f, paint);
                paint.setStyle(Paint.Style.FILL);
                c.drawCircle(cx - s * 0.24f, cy + s * 0.26f, s * 0.13f, paint);
                c.drawCircle(cx + s * 0.18f, cy + s * 0.18f, s * 0.13f, paint);
            }
            c.restore();
            c.drawRoundRect(dst, r, r, border);
        }
    }
}
