package com.airtv.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Full-Screen Yandex Music TV Studio Player (Zero-Slop, Zero-Freeze):
 * - Real-photo StackBlur album backdrop (9 KB RAM, 0% idle CPU)
 * - Left: 240dp pure artwork (+ seamless Yandex video canvas), Title/Artist + Like/Dislike,
 *   interactive D-Pad scrubber, airy frameless transport (Shuffle, Prev, Hero Play, Next, Repeat)
 * - Right: 4 zero-freeze in-place studio tabs:
 *   1) Текст — 30 FPS zero-GC editorial karaoke (Official Yandex LRC + ELRC + LRCLIB)
 *   2) Далее — Live queue with real thumbnails & 1-click jump
 *   3) Волна — Manual Source switcher (My Wave / Liked / Playlists) + Mood / Character / Language chips
 *   4) Звук — Genuine 5-band EQ curve + presets, inline lyrics sync, Sleep Timer, 320/192 kbps, Stop
 */
public final class NowPlayingOverlay {

    private static final int TAB_LYRICS = 0;
    private static final int TAB_QUEUE = 1;
    private static final int TAB_WAVE = 2;
    private static final int TAB_SOUND = 3;

    private static final int TEXT_PRI = 0xFFF5F5F7;
    private static final int TEXT_SEC = 0xFF9E9EA8;
    private static final int TEXT_MUTED = 0xFF686872;
    private static final int INK_DARK = 0xFF0D0D0F;
    private static final int SURFACE_SUBTLE = 0x18FFFFFF;
    private static final int BORDER_HAIR = 0x16FFFFFF;

    private static final ExecutorService UI_IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "airtv-player-io");
        t.setDaemon(true);
        return t;
    });

    private NowPlayingOverlay() {}

    public static View build(Context ctx, MainActivity host) {
        return new StageView(ctx, host);
    }

    private static final class StageView extends FrameLayout {

        private final MainActivity host;
        private final Prefs prefs;
        private final Handler main = new Handler(Looper.getMainLooper());
        private final SimpleDateFormat clockFmt;
        private long lastClockMinute = -1L;

        private final BlurredArtBackdropView backdrop;
        private final TextView sourceLabel;
        private final TextView cornerClock;
        private final TextView[] tabBtns = new TextView[4];
        private final TextView karaokeBtn;
        private final LinearLayout leftCol;
        private boolean fullscreenKaraoke;
        private int activeTab = TAB_LYRICS;

        private final CoverMediaStage coverStage;
        private final TextView titleView;
        private final TextView artistView;
        private final View likeBtn;
        private final Ui.GlyphView likeGlyph;
        private final View dislikeBtn;

        private final LinearLayout progressRow;
        private final TextView liveRadioLabel;
        private final FrameLayout scrubberHit;
        private final FrameLayout progressTrack;
        private final View progressFill;
        private final View scrubberThumb;
        private final TextView elapsedView;
        private final TextView durationView;

        private final View shuffleBtn;
        private final Ui.GlyphView shuffleGlyph;
        private final View playBtn;
        private final Ui.GlyphView playGlyph;
        private final View repeatBtn;
        private final Ui.GlyphView repeatGlyph;

        private final SyncedLyricsView lyricsView;
        private final ScrollView queueScroll;
        private final LinearLayout queueList;
        private final ScrollView waveScroll;
        private final LinearLayout waveList;
        private final ScrollView soundScroll;
        private final LinearLayout soundList;

        // In-place updatable Wave tab state (zero removeAllViews on click!)
        private boolean wavePanelBuilt;
        private String selMood;
        private String selDiv;
        private String selLang;
        private final List<Runnable> waveRefreshers = new ArrayList<>();

        // In-place updatable Sound tab state (zero removeAllViews on click!)
        private boolean soundPanelBuilt;
        private EqCurveView eqCurveView;
        private final List<Runnable> eqRefreshers = new ArrayList<>();
        private TextView trackSyncValTv;
        private TextView globalSyncValTv;
        private TextView sleepValTv;
        private TextView qualityValTv;
        private TextView videoCoverValTv;

        private String lastLyricsKey = "";
        private LyricsService.LyricsData currentLyrics = LyricsService.LyricsData.NONE;
        private boolean lyricsLoading;
        private boolean tickRunning;
        private int lastQueueHash = 0;

        private final MediaControlHub.Listener mediaListener = this::bindState;

        private final Runnable progressTicker = new Runnable() {
            @Override
            public void run() {
                if (!tickRunning) return;
                updateProgressAndLyrics();
                main.postDelayed(this, 160L);
            }
        };

        StageView(Context ctx, MainActivity host) {
            super(ctx);
            this.host = host;
            this.prefs = host.getPrefs();
            this.clockFmt = new SimpleDateFormat(prefs.isClock24h() ? "HH:mm" : "h:mm a", I18n.locale());
            this.selMood = prefs.getWaveMood();
            this.selDiv = prefs.getWaveDiversity();
            this.selLang = prefs.getWaveLang();
            setClickable(true);

            // Layer 0: Real-photo StackBlur album backdrop
            backdrop = new BlurredArtBackdropView(ctx);
            addView(backdrop, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            // Layer 1: Main Shell on 4dp scale
            LinearLayout shell = new LinearLayout(ctx);
            shell.setOrientation(LinearLayout.VERTICAL);
            int padX = Ui.dp(ctx, prefs.isOverscanSafe() ? 52 : 40);
            int padY = Ui.dp(ctx, prefs.isOverscanSafe() ? 24 : 20);
            shell.setPadding(padX, padY, padX, padY);
            addView(shell, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            // TOP QUIET CHROME BAR (Source left | 4 clean tabs | Tabular clock right)
            LinearLayout topBar = new LinearLayout(ctx);
            topBar.setOrientation(LinearLayout.HORIZONTAL);
            topBar.setGravity(Gravity.CENTER_VERTICAL);
            shell.addView(topBar, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(ctx, 36)));

            sourceLabel = new TextView(ctx);
            sourceLabel.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(sourceLabel, 12.5f);
            sourceLabel.setTextColor(TEXT_SEC);
            sourceLabel.setSingleLine(true);
            sourceLabel.setEllipsize(TextUtils.TruncateAt.END);
            topBar.addView(sourceLabel, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            LinearLayout tabGroup = new LinearLayout(ctx);
            tabGroup.setOrientation(LinearLayout.HORIZONTAL);
            tabGroup.setGravity(Gravity.CENTER_VERTICAL);
            String[] tabNames = {
                    I18n.t("Текст", "Lyrics"),
                    I18n.t("Далее", "Queue"),
                    I18n.t("Волна", "Wave"),
                    I18n.t("Звук", "Sound")
            };
            for (int i = 0; i < 4; i++) {
                final int tabIdx = i;
                TextView tb = new TextView(ctx);
                tb.setTypeface(Ui.FONT_MEDIUM);
                Ui.setTextSizeU(tb, 12.5f);
                tb.setText(tabNames[i]);
                tb.setFocusable(true);
                tb.setFocusableInTouchMode(true);
                tb.setClickable(true);
                tb.setPadding(Ui.dp(ctx, 13), Ui.dp(ctx, 6), Ui.dp(ctx, 13), Ui.dp(ctx, 6));
                tb.setOnFocusChangeListener((v, f) -> {
                    if (f) Ui.playClick(v, prefs);
                    styleTab(tabIdx, f);
                });
                tb.setOnClickListener(v -> {
                    Ui.playClick(v, prefs);
                    switchTab(tabIdx);
                });
                tabBtns[i] = tb;
                LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                if (i > 0) tLp.leftMargin = Ui.dp(ctx, 4);
                tabGroup.addView(tb, tLp);
            }

            karaokeBtn = new TextView(ctx);
            karaokeBtn.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(karaokeBtn, 12.5f);
            karaokeBtn.setText("⛶");
            karaokeBtn.setFocusable(true);
            karaokeBtn.setFocusableInTouchMode(true);
            karaokeBtn.setClickable(true);
            karaokeBtn.setPadding(Ui.dp(ctx, 11), Ui.dp(ctx, 6), Ui.dp(ctx, 11), Ui.dp(ctx, 6));
            karaokeBtn.setOnFocusChangeListener((v, f) -> {
                if (f) Ui.playClick(v, prefs);
                styleKaraokeBtn(f);
            });
            karaokeBtn.setOnClickListener(v -> {
                Ui.playToggle(v, prefs, !fullscreenKaraoke);
                setFullscreenKaraoke(!fullscreenKaraoke);
            });
            LinearLayout.LayoutParams kbLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            kbLp.leftMargin = Ui.dp(ctx, 6);
            tabGroup.addView(karaokeBtn, kbLp);
            styleKaraokeBtn(false);

            LinearLayout.LayoutParams tgLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            tgLp.rightMargin = Ui.dp(ctx, 18);
            topBar.addView(tabGroup, tgLp);

            cornerClock = new TextView(ctx);
            cornerClock.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(cornerClock, 13.5f);
            cornerClock.setFontFeatureSettings("tnum");
            cornerClock.setTextColor(TEXT_MUTED);
            topBar.addView(cornerClock);

            // CENTER ASYMMETRIC SPLIT (42% Left Player | 58% Right Stage)
            LinearLayout split = new LinearLayout(ctx);
            split.setOrientation(LinearLayout.HORIZONTAL);
            split.setGravity(Gravity.CENTER_VERTICAL);
            split.setClipChildren(false);
            split.setClipToPadding(false);
            LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
            spLp.topMargin = Ui.dp(ctx, 16);
            shell.addView(split, spLp);

            // LEFT COLUMN (42%)
            leftCol = new LinearLayout(ctx);
            leftCol.setOrientation(LinearLayout.VERTICAL);
            leftCol.setGravity(Gravity.CENTER_VERTICAL);
            leftCol.setClipChildren(false);
            leftCol.setClipToPadding(false);
            LinearLayout.LayoutParams lcLp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, 0.42f);
            lcLp.rightMargin = Ui.dp(ctx, 40);
            split.addView(leftCol, lcLp);

            int coverSize = Ui.dp(ctx, 240);
            coverStage = new CoverMediaStage(ctx);
            LinearLayout.LayoutParams covLp = new LinearLayout.LayoutParams(coverSize, coverSize);
            covLp.bottomMargin = Ui.dp(ctx, 20);
            leftCol.addView(coverStage, covLp);

            // Metadata + Like / Dislike
            LinearLayout metaRow = new LinearLayout(ctx);
            metaRow.setOrientation(LinearLayout.HORIZONTAL);
            metaRow.setGravity(Gravity.CENTER_VERTICAL);
            metaRow.setClipChildren(false);
            leftCol.addView(metaRow, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            LinearLayout metaText = new LinearLayout(ctx);
            metaText.setOrientation(LinearLayout.VERTICAL);
            metaRow.addView(metaText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            titleView = new TextView(ctx);
            titleView.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(titleView, 20f);
            titleView.setTextColor(TEXT_PRI);
            titleView.setMaxLines(2);
            titleView.setEllipsize(TextUtils.TruncateAt.END);
            metaText.addView(titleView);

            artistView = new TextView(ctx);
            artistView.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(artistView, 13.5f);
            artistView.setTextColor(TEXT_SEC);
            artistView.setSingleLine(true);
            artistView.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            arLp.topMargin = Ui.dp(ctx, 2);
            metaText.addView(artistView, arLp);

            Ui.GlyphView[] lg = new Ui.GlyphView[1];
            likeBtn = makeFramelessCircleBtn(ctx, Ui.GlyphView.ICON_HEART, 36, 17, lg, () -> {
                Ui.playLike(this, prefs);
                MediaControlHub.get().toggleLike(ctx);
            });
            likeGlyph = lg[0];
            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 36), Ui.dp(ctx, 36));
            lLp.leftMargin = Ui.dp(ctx, 8);
            metaRow.addView(likeBtn, lLp);

            dislikeBtn = makeFramelessCircleBtn(ctx, Ui.GlyphView.ICON_DISLIKE, 36, 17, null, () -> {
                Ui.playBack(this, prefs);
                AirAudioService.dislikeCurrentAndSkip(ctx);
            });
            LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 36), Ui.dp(ctx, 36));
            dlLp.leftMargin = Ui.dp(ctx, 4);
            metaRow.addView(dislikeBtn, dlLp);

            liveRadioLabel = new TextView(ctx);
            liveRadioLabel.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(liveRadioLabel, 12f);
            liveRadioLabel.setTextColor(Ui.COLOR_YM_YELLOW);
            liveRadioLabel.setText(I18n.t("Прямой эфир · HTTPS", "Live stream · HTTPS"));
            liveRadioLabel.setVisibility(View.GONE);
            LinearLayout.LayoutParams lrLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lrLp.topMargin = Ui.dp(ctx, 16);
            lrLp.bottomMargin = Ui.dp(ctx, 16);
            leftCol.addView(liveRadioLabel, lrLp);

            // Interactive Scrubber Bar
            progressRow = new LinearLayout(ctx);
            progressRow.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            prLp.topMargin = Ui.dp(ctx, 16);
            prLp.bottomMargin = Ui.dp(ctx, 12);
            leftCol.addView(progressRow, prLp);

            scrubberHit = new FrameLayout(ctx);
            scrubberHit.setFocusable(true);
            scrubberHit.setFocusableInTouchMode(true);
            scrubberHit.setClickable(true);
            progressRow.addView(scrubberHit, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(ctx, 20)));

            progressTrack = new FrameLayout(ctx);
            GradientDrawable trBg = new GradientDrawable();
            trBg.setCornerRadius(Ui.dpf(ctx, 2));
            trBg.setColor(0x24FFFFFF);
            progressTrack.setBackground(trBg);
            FrameLayout.LayoutParams ptLp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, Ui.dp(ctx, 4));
            ptLp.gravity = Gravity.CENTER_VERTICAL;
            scrubberHit.addView(progressTrack, ptLp);

            progressFill = new View(ctx);
            GradientDrawable flBg = new GradientDrawable();
            flBg.setCornerRadius(Ui.dpf(ctx, 2));
            flBg.setColor(TEXT_PRI);
            progressFill.setBackground(flBg);
            progressTrack.addView(progressFill, new FrameLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT));

            scrubberThumb = new View(ctx);
            GradientDrawable thBg = new GradientDrawable();
            thBg.setShape(GradientDrawable.OVAL);
            thBg.setColor(Ui.COLOR_YM_YELLOW);
            scrubberThumb.setBackground(thBg);
            scrubberThumb.setVisibility(View.INVISIBLE);
            FrameLayout.LayoutParams thLp = new FrameLayout.LayoutParams(Ui.dp(ctx, 10), Ui.dp(ctx, 10));
            thLp.gravity = Gravity.CENTER_VERTICAL;
            scrubberHit.addView(scrubberThumb, thLp);

            scrubberHit.setOnFocusChangeListener((v, f) -> {
                if (f) Ui.playClick(v, prefs);
                GradientDrawable bg = (GradientDrawable) progressFill.getBackground();
                bg.setColor(f ? Ui.COLOR_YM_YELLOW : TEXT_PRI);
                scrubberThumb.setVisibility(f ? View.VISIBLE : View.INVISIBLE);
            });
            scrubberHit.setOnKeyListener((v, keyCode, ev) -> {
                if (ev.getAction() == KeyEvent.ACTION_DOWN) {
                    if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                        AirAudioService.seekByMs(+10_000L);
                        Ui.playClick(v, prefs);
                        return true;
                    }
                    if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                        AirAudioService.seekByMs(-10_000L);
                        Ui.playClick(v, prefs);
                        return true;
                    }
                }
                return false;
            });

            LinearLayout times = new LinearLayout(ctx);
            times.setOrientation(LinearLayout.HORIZONTAL);
            progressRow.addView(times, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            elapsedView = new TextView(ctx);
            elapsedView.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(elapsedView, 11.5f);
            elapsedView.setFontFeatureSettings("tnum");
            elapsedView.setTextColor(TEXT_MUTED);
            elapsedView.setText("0:00");
            times.addView(elapsedView, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            durationView = new TextView(ctx);
            durationView.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(durationView, 11.5f);
            durationView.setFontFeatureSettings("tnum");
            durationView.setTextColor(TEXT_MUTED);
            durationView.setGravity(Gravity.END);
            durationView.setText("0:00");
            times.addView(durationView);

            // Airy Frameless Transport Row: 🔀   ⏮   ( ⏸ )   ⏭   🔁
            LinearLayout transport = new LinearLayout(ctx);
            transport.setOrientation(LinearLayout.HORIZONTAL);
            transport.setGravity(Gravity.CENTER);
            transport.setClipChildren(false);
            transport.setClipToPadding(false);
            leftCol.addView(transport, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(ctx, 56)));

            Ui.GlyphView[] shG = new Ui.GlyphView[1];
            shuffleBtn = makeFramelessCircleBtn(ctx, Ui.GlyphView.ICON_SHUFFLE, 38, 16, shG, () -> {
                boolean on = AirAudioService.toggleShuffle(ctx);
                Ui.playToggle(this, prefs, on);
                refreshTransportAccents();
                if (activeTab == TAB_QUEUE) rebuildQueuePanel(ctx);
            });
            shuffleGlyph = shG[0];

            View prevBtn = makeFramelessCircleBtn(ctx, Ui.GlyphView.ICON_PREV, 42, 18, null, () -> {
                Ui.playConfirm(this, prefs);
                MediaControlHub.get().skipPrevious(ctx);
            });

            Ui.GlyphView[] plG = new Ui.GlyphView[1];
            playBtn = makeHeroPlayCircleBtn(ctx, plG, () -> {
                Ui.playConfirm(this, prefs);
                MediaControlHub.get().togglePlayPause(ctx);
            });
            playGlyph = plG[0];

            View nextBtn = makeFramelessCircleBtn(ctx, Ui.GlyphView.ICON_NEXT, 42, 18, null, () -> {
                Ui.playConfirm(this, prefs);
                MediaControlHub.get().skipNext(ctx);
            });

            Ui.GlyphView[] rpG = new Ui.GlyphView[1];
            repeatBtn = makeFramelessCircleBtn(ctx, Ui.GlyphView.ICON_REPEAT, 38, 16, rpG, () -> {
                int mode = AirAudioService.cycleRepeatMode(ctx);
                Ui.playToggle(this, prefs, mode != Prefs.REPEAT_OFF);
                refreshTransportAccents();
            });
            repeatGlyph = rpG[0];

            int tGap = Ui.dp(ctx, 14);
            transport.addView(shuffleBtn, new LinearLayout.LayoutParams(Ui.dp(ctx, 38), Ui.dp(ctx, 38)));
            LinearLayout.LayoutParams pvLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 42), Ui.dp(ctx, 42));
            pvLp.leftMargin = tGap;
            transport.addView(prevBtn, pvLp);
            LinearLayout.LayoutParams plLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 52), Ui.dp(ctx, 52));
            plLp.leftMargin = tGap;
            transport.addView(playBtn, plLp);
            LinearLayout.LayoutParams nxLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 42), Ui.dp(ctx, 42));
            nxLp.leftMargin = tGap;
            transport.addView(nextBtn, nxLp);
            LinearLayout.LayoutParams rpLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 38), Ui.dp(ctx, 38));
            rpLp.leftMargin = tGap;
            transport.addView(repeatBtn, rpLp);

            // RIGHT COLUMN (58%): 4 switchable panes (Lyrics | Queue | Wave | Sound)
            FrameLayout rightStage = new FrameLayout(ctx);
            split.addView(rightStage, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, 0.58f));

            lyricsView = new SyncedLyricsView(ctx, prefs);
            rightStage.addView(lyricsView, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

            queueScroll = new ScrollView(ctx);
            queueScroll.setVerticalScrollBarEnabled(false);
            queueScroll.setVisibility(View.GONE);
            queueList = new LinearLayout(ctx);
            queueList.setOrientation(LinearLayout.VERTICAL);
            queueScroll.addView(queueList);
            rightStage.addView(queueScroll, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

            waveScroll = new ScrollView(ctx);
            waveScroll.setVerticalScrollBarEnabled(false);
            waveScroll.setVisibility(View.GONE);
            waveList = new LinearLayout(ctx);
            waveList.setOrientation(LinearLayout.VERTICAL);
            waveScroll.addView(waveList);
            rightStage.addView(waveScroll, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

            soundScroll = new ScrollView(ctx);
            soundScroll.setVerticalScrollBarEnabled(false);
            soundScroll.setVisibility(View.GONE);
            soundList = new LinearLayout(ctx);
            soundList.setOrientation(LinearLayout.VERTICAL);
            soundScroll.addView(soundList);
            rightStage.addView(soundScroll, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

            switchTab(TAB_LYRICS);
            refreshTransportAccents();
            bindState(MediaControlHub.get().getState());
            playBtn.post(playBtn::requestFocus);
        }

        private void switchTab(int idx) {
            if (idx != TAB_LYRICS && fullscreenKaraoke) {
                setFullscreenKaraoke(false);
            }
            activeTab = idx;
            for (int i = 0; i < 4; i++) {
                styleTab(i, tabBtns[i].isFocused());
            }
            lyricsView.setVisibility(idx == TAB_LYRICS ? View.VISIBLE : View.GONE);
            queueScroll.setVisibility(idx == TAB_QUEUE ? View.VISIBLE : View.GONE);
            waveScroll.setVisibility(idx == TAB_WAVE ? View.VISIBLE : View.GONE);
            soundScroll.setVisibility(idx == TAB_SOUND ? View.VISIBLE : View.GONE);
            if (idx == TAB_QUEUE) rebuildQueuePanel(getContext());
            else if (idx == TAB_WAVE) ensureWavePanelBuilt(getContext());
            else if (idx == TAB_SOUND) ensureSoundPanelBuilt(getContext());
        }

        private void setFullscreenKaraoke(boolean enabled) {
            fullscreenKaraoke = enabled;
            if (enabled && activeTab != TAB_LYRICS) {
                activeTab = TAB_LYRICS;
                for (int i = 0; i < 4; i++) styleTab(i, tabBtns[i].isFocused());
                lyricsView.setVisibility(View.VISIBLE);
                queueScroll.setVisibility(View.GONE);
                waveScroll.setVisibility(View.GONE);
                soundScroll.setVisibility(View.GONE);
            }
            leftCol.setVisibility(enabled ? View.GONE : View.VISIBLE);
            lyricsView.setKaraokeMode(enabled);
            styleKaraokeBtn(karaokeBtn.isFocused());
            if (!enabled) {
                playBtn.post(playBtn::requestFocus);
            } else {
                karaokeBtn.post(karaokeBtn::requestFocus);
            }
        }

        private void styleKaraokeBtn(boolean focused) {
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(Ui.dpf(getContext(), 8));
            if (focused) {
                bg.setColor(TEXT_PRI);
                karaokeBtn.setTextColor(INK_DARK);
            } else if (fullscreenKaraoke) {
                bg.setColor(Ui.COLOR_YM_YELLOW);
                karaokeBtn.setTextColor(INK_DARK);
            } else {
                bg.setColor(0x00000000);
                karaokeBtn.setTextColor(TEXT_MUTED);
            }
            karaokeBtn.setBackground(bg);
        }

        private void styleTab(int idx, boolean focused) {
            TextView tb = tabBtns[idx];
            boolean selected = (idx == activeTab);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(Ui.dpf(getContext(), 8));
            if (focused) {
                bg.setColor(TEXT_PRI);
                tb.setTextColor(INK_DARK);
            } else if (selected) {
                bg.setColor(SURFACE_SUBTLE);
                tb.setTextColor(TEXT_PRI);
            } else {
                bg.setColor(0x00000000);
                tb.setTextColor(TEXT_MUTED);
            }
            tb.setBackground(bg);
        }

        private void refreshTransportAccents() {
            boolean sh = prefs.isShuffle();
            if (shuffleGlyph != null && !shuffleBtn.isFocused()) {
                shuffleGlyph.setTint(sh ? Ui.COLOR_YM_YELLOW : TEXT_SEC);
            }
            int rep = prefs.getRepeatMode();
            if (repeatGlyph != null) {
                int icon = (rep == Prefs.REPEAT_ONE) ? Ui.GlyphView.ICON_REPEAT_ONE : Ui.GlyphView.ICON_REPEAT;
                int tint = repeatBtn.isFocused() ? INK_DARK
                        : (rep != Prefs.REPEAT_OFF ? Ui.COLOR_YM_YELLOW : TEXT_SEC);
                repeatGlyph.setIcon(icon, tint);
            }
        }

        // --- TAB 1: QUEUE ("Далее") ---
        private void rebuildQueuePanel(Context ctx) {
            boolean focusInsideQueue = queueScroll.findFocus() != null;
            queueList.removeAllViews();
            List<YandexMusicApi.TrackItem> q = AirAudioService.getQueueSnapshot();
            int curIdx = AirAudioService.getQueueIndex();
            lastQueueHash = q.size() * 31 + curIdx;

            TextView hdr = new TextView(ctx);
            hdr.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(hdr, 13f);
            hdr.setTextColor(TEXT_SEC);
            hdr.setText(q.isEmpty()
                    ? I18n.t("Очередь пуста (прямой эфир радио)", "No queue (live radio stream)")
                    : I18n.t("Далее в очереди · ", "Up next · ") + q.size());
            LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            hLp.bottomMargin = Ui.dp(ctx, 12);
            queueList.addView(hdr, hLp);

            View firstRow = null;
            int start = Math.max(0, curIdx);
            int limit = Math.min(q.size(), start + 24);
            for (int i = start; i < limit; i++) {
                final int idx = i;
                final boolean isCurrent = (i == curIdx);
                YandexMusicApi.TrackItem tr = q.get(i);

                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setFocusable(true);
                row.setFocusableInTouchMode(true);
                row.setClickable(true);
                row.setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 8), Ui.dp(ctx, 12), Ui.dp(ctx, 8));
                row.setBackground(makeRowSelector(ctx, isCurrent));

                View bar = new View(ctx);
                bar.setBackgroundColor(isCurrent ? Ui.COLOR_YM_YELLOW : 0x00000000);
                LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 3), Ui.dp(ctx, 24));
                bLp.rightMargin = Ui.dp(ctx, 8);
                row.addView(bar, bLp);

                MusicHubOverlay.ThumbView thumb = new MusicHubOverlay.ThumbView(ctx, 6);
                LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 38), Ui.dp(ctx, 38));
                tLp.rightMargin = Ui.dp(ctx, 12);
                row.addView(thumb, tLp);

                if (!tr.coverUri.isEmpty()) {
                    Bitmap cached = YandexMusicApi.getCachedThumb(tr.coverUri);
                    if (cached != null) {
                        thumb.setBitmap(cached);
                    } else {
                        UI_IO.execute(() -> {
                            Bitmap b = YandexMusicApi.downloadThumbBitmap(tr.coverUri, 120);
                            if (b != null) main.post(() -> { if (thumb.isAttachedToWindow()) thumb.setBitmap(b); });
                        });
                    }
                }

                LinearLayout col = new LinearLayout(ctx);
                col.setOrientation(LinearLayout.VERTICAL);
                row.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                TextView tTv = new TextView(ctx);
                tTv.setTypeface(Ui.FONT_MEDIUM);
                Ui.setTextSizeU(tTv, 13.5f);
                tTv.setTextColor(Ui.createInvertedTextColors(isCurrent ? Ui.COLOR_YM_YELLOW : TEXT_PRI));
                tTv.setDuplicateParentStateEnabled(true);
                tTv.setSingleLine(true);
                tTv.setEllipsize(TextUtils.TruncateAt.END);
                tTv.setText(tr.title);
                col.addView(tTv);

                TextView aTv = new TextView(ctx);
                aTv.setTypeface(Ui.FONT_REGULAR);
                Ui.setTextSizeU(aTv, 11.8f);
                aTv.setTextColor(Ui.createInvertedSubtextColors());
                aTv.setDuplicateParentStateEnabled(true);
                aTv.setSingleLine(true);
                aTv.setEllipsize(TextUtils.TruncateAt.END);
                aTv.setText(tr.artist);
                col.addView(aTv);

                if (tr.durationMs > 0) {
                    TextView dTv = new TextView(ctx);
                    dTv.setTypeface(Ui.FONT_REGULAR);
                    Ui.setTextSizeU(dTv, 11.5f);
                    dTv.setFontFeatureSettings("tnum");
                    dTv.setTextColor(Ui.createInvertedSubtextColors());
                    dTv.setDuplicateParentStateEnabled(true);
                    dTv.setText(formatMs(tr.durationMs));
                    row.addView(dTv);
                }

                row.setOnFocusChangeListener((v, f) -> { if (f) Ui.playClick(v, prefs); });
                row.setOnClickListener(v -> {
                    Ui.playConfirm(this, prefs);
                    AirAudioService.playQueueIndex(ctx, idx);
                });
                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                rLp.bottomMargin = Ui.dp(ctx, 4);
                queueList.addView(row, rLp);
                if (firstRow == null) firstRow = row;
            }
            if (focusInsideQueue && firstRow != null) {
                firstRow.post(firstRow::requestFocus);
            }
        }

        // --- TAB 2: WAVE & SOURCE STUDIO ("Волна") — 100% IN-PLACE, ZERO FOCUS LOSS! ---
        private interface StrSup { String get(); }
        private interface StrAct { void run(String val); }

        private void ensureWavePanelBuilt(Context ctx) {
            selMood = prefs.getWaveMood();
            selDiv = prefs.getWaveDiversity();
            selLang = prefs.getWaveLang();
            if (wavePanelBuilt) {
                refreshWaveChipsInPlace();
                return;
            }
            wavePanelBuilt = true;
            waveList.removeAllViews();
            waveRefreshers.clear();

            // 1. Source Switcher: Моя волна | Мне нравится | Все плейлисты
            addSectionHeader(ctx, waveList, I18n.t("Источник музыки", "Music source"));
            LinearLayout srcRow = new LinearLayout(ctx);
            srcRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            srLp.bottomMargin = Ui.dp(ctx, 18);
            waveList.addView(srcRow, srLp);

            TextView srcWave = makeInPlaceChip(ctx, I18n.t("Моя волна", "My Wave"),
                    AirAudioService::isWaveMode, () -> {
                        Ui.playConfirm(this, prefs);
                        AirAudioService.applyWaveSettingsAndRestart(ctx, selMood, selDiv, selLang);
                        refreshWaveChipsInPlace();
                    });
            TextView srcLikes = makeInPlaceChip(ctx, I18n.t("Мне нравится", "Liked tracks"),
                    AirAudioService::isLikesMode, () -> {
                        Ui.playConfirm(this, prefs);
                        AirAudioService.playYandexLikes(ctx);
                        refreshWaveChipsInPlace();
                    });
            TextView srcHub = makeInPlaceChip(ctx, I18n.t("Все плейлисты ›", "All playlists ›"),
                    () -> false, () -> {
                        Ui.playConfirm(this, prefs);
                        host.showOverlay(MusicHubOverlay.build(ctx, host), null);
                    });

            srcRow.addView(srcWave, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams slLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            slLp.leftMargin = Ui.dp(ctx, 8);
            srcRow.addView(srcLikes, slLp);
            LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            shLp.leftMargin = Ui.dp(ctx, 8);
            srcRow.addView(srcHub, shLp);

            if (prefs.hasYandexToken()) {
                // 2. Manual Mood Chips (draft selection — saved only on Apply or Reset!)
                addSectionHeader(ctx, waveList, I18n.t("Настроение Моей волны", "My Wave mood"));
                addWaveChipRow(ctx,
                        new String[]{"all", "active", "fun", "calm", "sad"},
                        new String[]{
                                I18n.t("Любое", "Any"), I18n.t("Бодрое", "Energetic"),
                                I18n.t("Весёлое", "Upbeat"), I18n.t("Спокойное", "Calm"),
                                I18n.t("Грустное", "Sad")
                        }, () -> selMood, v -> {
                            selMood = v;
                            refreshWaveChipsInPlace();
                        });

                // 3. Character Chips
                addSectionHeader(ctx, waveList, I18n.t("Характер треков", "Track discovery"));
                addWaveChipRow(ctx,
                        new String[]{"default", "favorite", "discover", "popular"},
                        new String[]{
                                I18n.t("Обычный", "Balanced"), I18n.t("Любимое", "Favorites"),
                                I18n.t("Незнакомое", "Discovery"), I18n.t("Популярное", "Popular")
                        }, () -> selDiv, v -> {
                            selDiv = v;
                            refreshWaveChipsInPlace();
                        });

                // 4. Language Chips
                addSectionHeader(ctx, waveList, I18n.t("Язык", "Language"));
                addWaveChipRow(ctx,
                        new String[]{"any", "russian", "not-russian", "without-words"},
                        new String[]{
                                I18n.t("Любой", "Any"), I18n.t("Русский", "Russian"),
                                I18n.t("Иностранный", "Foreign"), I18n.t("Без слов", "Instrumental")
                        }, () -> selLang, v -> {
                            selLang = v;
                            refreshWaveChipsInPlace();
                        });

                // 5. Explicit Apply & Reset Row (pick multiple filters, then launch cleanly in 1 click!)
                LinearLayout actRow = new LinearLayout(ctx);
                actRow.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                aLp.topMargin = Ui.dp(ctx, 8);
                waveList.addView(actRow, aLp);

                TextView applyBtn = new TextView(ctx);
                applyBtn.setTypeface(Ui.FONT_MEDIUM);
                Ui.setTextSizeU(applyBtn, 13f);
                applyBtn.setGravity(Gravity.CENTER);
                applyBtn.setText(I18n.t("Применить и запустить волну", "Apply & start My Wave"));
                applyBtn.setTextColor(INK_DARK);
                applyBtn.setFocusable(true);
                applyBtn.setFocusableInTouchMode(true);
                applyBtn.setClickable(true);
                applyBtn.setPadding(Ui.dp(ctx, 16), Ui.dp(ctx, 10), Ui.dp(ctx, 16), Ui.dp(ctx, 10));
                applyBtn.setBackground(makePresetChipBg(ctx, true));
                applyBtn.setOnFocusChangeListener((v, f) -> { if (f) Ui.playClick(v, prefs); });
                applyBtn.setOnClickListener(v -> {
                    Ui.playConfirm(this, prefs);
                    AirAudioService.applyWaveSettingsAndRestart(ctx, selMood, selDiv, selLang);
                    Toast.makeText(ctx, I18n.t("Волна обновлена: ", "Wave updated: ")
                            + Prefs.describeWaveSettings(prefs), Toast.LENGTH_SHORT).show();
                    refreshWaveChipsInPlace();
                });
                actRow.addView(applyBtn, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

                TextView resetBtn = makeInPlaceChip(ctx, I18n.t("Сбросить", "Reset"), () -> false, () -> {
                    Ui.playClick(this, prefs);
                    selMood = "all";
                    selDiv = "default";
                    selLang = "any";
                    prefs.setWaveMood(selMood);
                    prefs.setWaveDiversity(selDiv);
                    prefs.setWaveLang(selLang);
                    refreshWaveChipsInPlace();
                });
                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT);
                rLp.leftMargin = Ui.dp(ctx, 8);
                actRow.addView(resetBtn, rLp);
            }
            refreshWaveChipsInPlace();
        }

        private interface BoolSup { boolean get(); }

        private TextView makeInPlaceChip(Context ctx, String label, BoolSup isSelected, Runnable onClick) {
            TextView chip = new TextView(ctx);
            chip.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(chip, 12f);
            chip.setText(label);
            chip.setGravity(Gravity.CENTER);
            chip.setFocusable(true);
            chip.setFocusableInTouchMode(true);
            chip.setClickable(true);
            chip.setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 9), Ui.dp(ctx, 10), Ui.dp(ctx, 9));

            Runnable updater = () -> {
                boolean sel = isSelected.get();
                boolean foc = chip.isFocused();
                chip.setBackground(makePresetChipBg(ctx, sel));
                chip.setTextColor((foc || sel) ? INK_DARK : TEXT_PRI);
            };
            waveRefreshers.add(updater);

            chip.setOnFocusChangeListener((v, f) -> {
                if (f) Ui.playClick(v, prefs);
                boolean sel = isSelected.get();
                chip.setTextColor((f || sel) ? INK_DARK : TEXT_PRI);
            });
            chip.setOnClickListener(v -> onClick.run());
            return chip;
        }

        private void addWaveChipRow(Context ctx, String[] keys, String[] labels, StrSup getter, StrAct onPick) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rLp.bottomMargin = Ui.dp(ctx, 14);
            waveList.addView(row, rLp);

            for (int i = 0; i < keys.length; i++) {
                final String k = keys[i];
                TextView chip = makeInPlaceChip(ctx, labels[i], () -> k.equals(getter.get()), () -> {
                    Ui.playToggle(this, prefs, true);
                    onPick.run(k);
                });
                LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                if (i > 0) cLp.leftMargin = Ui.dp(ctx, 6);
                row.addView(chip, cLp);
            }
        }

        private void refreshWaveChipsInPlace() {
            for (Runnable r : waveRefreshers) r.run();
        }

        // --- TAB 3: SOUND & EQ ("Звук") — 100% IN-PLACE, ZERO FOCUS LOSS! ---
        private void ensureSoundPanelBuilt(Context ctx) {
            if (soundPanelBuilt) {
                refreshSoundValuesInPlace();
                return;
            }
            soundPanelBuilt = true;
            soundList.removeAllViews();
            eqRefreshers.clear();

            // 1. REAL 5-BAND EQUALIZER CURVE + 6 IN-PLACE PRESET CHIPS
            addSectionHeader(ctx, soundList, I18n.t("Эквалайзер (5 полос)", "Equalizer (5-band)"));

            eqCurveView = new EqCurveView(ctx);
            eqCurveView.setPreset(prefs.getEqPreset());
            LinearLayout.LayoutParams eqcLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(ctx, 90));
            eqcLp.bottomMargin = Ui.dp(ctx, 10);
            soundList.addView(eqCurveView, eqcLp);

            LinearLayout eqRow = new LinearLayout(ctx);
            eqRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams eqrLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            eqrLp.bottomMargin = Ui.dp(ctx, 18);
            soundList.addView(eqRow, eqrLp);

            for (int i = 0; i < Prefs.EQ_COUNT; i++) {
                final int preset = i;
                TextView chip = new TextView(ctx);
                chip.setTypeface(Ui.FONT_MEDIUM);
                Ui.setTextSizeU(chip, 11.8f);
                chip.setText(Prefs.eqPresetName(i));
                chip.setGravity(Gravity.CENTER);
                chip.setFocusable(true);
                chip.setFocusableInTouchMode(true);
                chip.setClickable(true);
                chip.setPadding(Ui.dp(ctx, 6), Ui.dp(ctx, 8), Ui.dp(ctx, 6), Ui.dp(ctx, 8));

                Runnable updater = () -> {
                    boolean sel = (prefs.getEqPreset() == preset);
                    boolean foc = chip.isFocused();
                    chip.setBackground(makePresetChipBg(ctx, sel));
                    chip.setTextColor((foc || sel) ? INK_DARK : TEXT_PRI);
                };
                eqRefreshers.add(updater);

                chip.setOnFocusChangeListener((v, f) -> {
                    if (f) Ui.playClick(v, prefs);
                    boolean sel = (prefs.getEqPreset() == preset);
                    chip.setTextColor((f || sel) ? INK_DARK : TEXT_PRI);
                });
                chip.setOnClickListener(v -> {
                    AirAudioService.applyEqualizerPreset(ctx, preset);
                    Ui.playToggle(this, prefs, preset != Prefs.EQ_FLAT);
                    refreshSoundValuesInPlace();
                });
                LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                if (i > 0) cLp.leftMargin = Ui.dp(ctx, 6);
                eqRow.addView(chip, cLp);
            }

            // 2. INLINE LYRICS SYNC CALIBRATION (−0.25с | value | +0.25с | 0.0с)
            addSectionHeader(ctx, soundList, I18n.t("Синхрон текста", "Lyrics sync"));

            LinearLayout syncBar = new LinearLayout(ctx);
            syncBar.setOrientation(LinearLayout.HORIZONTAL);
            syncBar.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            sbLp.bottomMargin = Ui.dp(ctx, 8);
            soundList.addView(syncBar, sbLp);

            View minusBtn = makeInlineMiniBtn(ctx, "−0.25с", () -> {
                if (!lastLyricsKey.isEmpty()) {
                    nudgeSyncOffset(-250);
                    refreshSoundValuesInPlace();
                }
            });
            trackSyncValTv = new TextView(ctx);
            trackSyncValTv.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(trackSyncValTv, 12.5f);
            trackSyncValTv.setFontFeatureSettings("tnum");
            trackSyncValTv.setTextColor(TEXT_PRI);
            trackSyncValTv.setGravity(Gravity.CENTER);

            View plusBtn = makeInlineMiniBtn(ctx, "+0.25с", () -> {
                if (!lastLyricsKey.isEmpty()) {
                    nudgeSyncOffset(+250);
                    refreshSoundValuesInPlace();
                }
            });
            View resetSyncBtn = makeInlineMiniBtn(ctx, I18n.t("Сброс", "Reset"), () -> {
                if (!lastLyricsKey.isEmpty()) {
                    prefs.setTrackLyricOffsetMs(lastLyricsKey, 0);
                    lyricsView.setTrackOffsetMs(0, true);
                    Ui.playClick(this, prefs);
                    refreshSoundValuesInPlace();
                }
            });

            syncBar.addView(minusBtn, new LinearLayout.LayoutParams(Ui.dp(ctx, 76), Ui.dp(ctx, 34)));
            syncBar.addView(trackSyncValTv, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            syncBar.addView(plusBtn, new LinearLayout.LayoutParams(Ui.dp(ctx, 76), Ui.dp(ctx, 34)));
            LinearLayout.LayoutParams rsLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 72), Ui.dp(ctx, 34));
            rsLp.leftMargin = Ui.dp(ctx, 6);
            syncBar.addView(resetSyncBtn, rsLp);

            globalSyncValTv = addInPlaceSoundRow(ctx, I18n.t("Задержка ТВ / Bluetooth", "Global TV / BT delay"), () -> {
                int next = prefs.cycleLyricGlobalOffsetMs();
                Ui.playToggle(this, prefs, next != 0);
                refreshSoundValuesInPlace();
            });

            // 3. PLAYBACK CONTROLS
            addSectionHeader(ctx, soundList, I18n.t("Воспроизведение", "Playback"));

            sleepValTv = addInPlaceSoundRow(ctx, I18n.t("Таймер сна", "Sleep timer"), () -> {
                int next = AirAudioService.cycleSleepTimer(ctx);
                Ui.playToggle(this, prefs, next > 0);
                refreshSoundValuesInPlace();
            });

            qualityValTv = addInPlaceSoundRow(ctx, I18n.t("Качество аудио", "Audio quality"), () -> {
                boolean next = !prefs.isAudioHighQuality();
                prefs.setAudioHighQuality(next);
                Ui.playToggle(this, prefs, next);
                refreshSoundValuesInPlace();
            });

            videoCoverValTv = addInPlaceSoundRow(ctx, I18n.t("Видеообложки (Canvas)", "Video covers (Canvas)"), () -> {
                boolean next = !prefs.isVideoCoversEnabled();
                prefs.setVideoCoversEnabled(next);
                Ui.playToggle(this, prefs, next);
                MediaControlHub.TrackState cur = MediaControlHub.get().getState();
                coverStage.setMedia(cur.artwork, next ? cur.videoUri : "", cur.playing);
                refreshSoundValuesInPlace();
            });

            addInPlaceSoundRow(ctx, I18n.t("Остановить плеер", "Stop playback"), () -> {
                Ui.playBack(this, prefs);
                AirAudioService.stopPlayback(ctx);
                host.dismissOverlay();
            });

            refreshSoundValuesInPlace();
        }

        private void refreshSoundValuesInPlace() {
            if (eqCurveView != null) eqCurveView.setPreset(prefs.getEqPreset());
            for (Runnable r : eqRefreshers) r.run();
            if (trackSyncValTv != null) {
                int trOff = !lastLyricsKey.isEmpty() ? prefs.getTrackLyricOffsetMs(lastLyricsKey) : 0;
                trackSyncValTv.setText(Prefs.formatSyncOffsetMs(trOff));
            }
            if (globalSyncValTv != null) {
                globalSyncValTv.setText(Prefs.formatSyncOffsetMs(prefs.getLyricGlobalOffsetMs()));
            }
            if (sleepValTv != null) {
                int min = AirAudioService.getSleepTimerRemainingMin();
                sleepValTv.setText(min > 0 ? (min + I18n.t(" мин", " min")) : I18n.t("Выкл", "Off"));
            }
            if (qualityValTv != null) {
                qualityValTv.setText(prefs.isAudioHighQuality()
                        ? I18n.t("Высокое · 320 kbps", "High · 320 kbps")
                        : I18n.t("Оптимальное · 192 kbps", "Balanced · 192 kbps"));
            }
            if (videoCoverValTv != null) {
                videoCoverValTv.setText(prefs.isVideoCoversEnabled()
                        ? I18n.t("Вкл", "On")
                        : I18n.t("Выкл (экономия ОЗУ)", "Off (low RAM)"));
            }
        }

        private View makeInlineMiniBtn(Context ctx, String text, Runnable onClick) {
            TextView tv = new TextView(ctx);
            tv.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(tv, 12f);
            tv.setText(text);
            tv.setGravity(Gravity.CENTER);
            tv.setFocusable(true);
            tv.setFocusableInTouchMode(true);
            tv.setClickable(true);
            tv.setBackground(makeRowSelector(ctx, true));
            tv.setTextColor(Ui.createInvertedTextColors(TEXT_PRI));
            tv.setOnFocusChangeListener((v, f) -> { if (f) Ui.playClick(v, prefs); });
            tv.setOnClickListener(v -> onClick.run());
            return tv;
        }

        private void addSectionHeader(Context ctx, LinearLayout parent, String text) {
            TextView tv = new TextView(ctx);
            tv.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(tv, 12f);
            tv.setTextColor(TEXT_MUTED);
            tv.setText(text);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(ctx, 4);
            lp.bottomMargin = Ui.dp(ctx, 8);
            parent.addView(tv, lp);
        }

        private TextView addInPlaceSoundRow(Context ctx, String title, Runnable onClick) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setFocusable(true);
            row.setFocusableInTouchMode(true);
            row.setClickable(true);
            row.setBackground(makeRowSelector(ctx, false));
            row.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 10), Ui.dp(ctx, 12), Ui.dp(ctx, 10));

            TextView t = new TextView(ctx);
            t.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(t, 13.5f);
            t.setTextColor(Ui.createInvertedTextColors(TEXT_PRI));
            t.setDuplicateParentStateEnabled(true);
            t.setText(title);
            row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            TextView valTv = new TextView(ctx);
            valTv.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(valTv, 12.5f);
            valTv.setTextColor(Ui.createInvertedSubtextColors());
            valTv.setDuplicateParentStateEnabled(true);
            row.addView(valTv);

            row.setOnFocusChangeListener((vw, f) -> { if (f) Ui.playClick(vw, prefs); });
            row.setOnClickListener(vw -> onClick.run());
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rLp.bottomMargin = Ui.dp(ctx, 6);
            soundList.addView(row, rLp);
            return valTv;
        }

        private View makeFramelessCircleBtn(Context ctx, int glyph, int sizeU, int iconU,
                                            Ui.GlyphView[] outRef, Runnable action) {
            FrameLayout btn = new FrameLayout(ctx);
            btn.setFocusable(true);
            btn.setFocusableInTouchMode(true);
            btn.setClickable(true);

            float r = Ui.dpf(ctx, sizeU * 0.5f);
            GradientDrawable normal = new GradientDrawable();
            normal.setCornerRadius(r);
            normal.setColor(0x00000000);
            GradientDrawable focused = new GradientDrawable();
            focused.setCornerRadius(r);
            focused.setColor(TEXT_PRI);
            StateListDrawable bg = new StateListDrawable();
            bg.addState(new int[]{android.R.attr.state_focused}, focused);
            bg.addState(new int[]{android.R.attr.state_pressed}, focused);
            bg.addState(new int[]{}, normal);
            btn.setBackground(bg);

            Ui.GlyphView iv = new Ui.GlyphView(ctx, glyph, TEXT_SEC);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.dp(ctx, iconU), Ui.dp(ctx, iconU));
            lp.gravity = Gravity.CENTER;
            btn.addView(iv, lp);
            if (outRef != null) outRef[0] = iv;

            btn.setOnFocusChangeListener((v, f) -> {
                if (f) Ui.playClick(v, prefs);
                if (iv == likeGlyph) {
                    boolean liked = MediaControlHub.get().getState().liked;
                    iv.setTint(f ? INK_DARK : (liked ? Ui.COLOR_YM_YELLOW : TEXT_SEC));
                } else if (iv == shuffleGlyph) {
                    iv.setTint(f ? INK_DARK : (prefs.isShuffle() ? Ui.COLOR_YM_YELLOW : TEXT_SEC));
                } else if (iv == repeatGlyph) {
                    iv.setTint(f ? INK_DARK : (prefs.getRepeatMode() != Prefs.REPEAT_OFF ? Ui.COLOR_YM_YELLOW : TEXT_SEC));
                } else {
                    iv.setTint(f ? INK_DARK : TEXT_PRI);
                }
            });
            btn.setOnClickListener(v -> action.run());
            return btn;
        }

        private View makeHeroPlayCircleBtn(Context ctx, Ui.GlyphView[] outGlyph, Runnable action) {
            FrameLayout btn = new FrameLayout(ctx);
            btn.setFocusable(true);
            btn.setFocusableInTouchMode(true);
            btn.setClickable(true);

            float r = Ui.dpf(ctx, 26);
            GradientDrawable normal = new GradientDrawable();
            normal.setCornerRadius(r);
            normal.setColor(TEXT_PRI);
            GradientDrawable focused = new GradientDrawable();
            focused.setCornerRadius(r);
            focused.setColor(Ui.COLOR_YM_YELLOW);
            StateListDrawable bg = new StateListDrawable();
            bg.addState(new int[]{android.R.attr.state_focused}, focused);
            bg.addState(new int[]{android.R.attr.state_pressed}, focused);
            bg.addState(new int[]{}, normal);
            btn.setBackground(bg);

            Ui.GlyphView iv = new Ui.GlyphView(ctx, Ui.GlyphView.ICON_PAUSE, INK_DARK);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.dp(ctx, 20), Ui.dp(ctx, 20));
            lp.gravity = Gravity.CENTER;
            btn.addView(iv, lp);
            outGlyph[0] = iv;

            btn.setOnFocusChangeListener((v, f) -> {
                if (f) Ui.playClick(v, prefs);
                Ui.animateFocusScale(v, f, 1.06f);
            });
            btn.setOnClickListener(v -> action.run());
            return btn;
        }

        @Override
        public boolean dispatchKeyEvent(KeyEvent event) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                int code = event.getKeyCode();
                // Focus safety guard: NEVER allow dead/frozen focus inside the player!
                if (code == KeyEvent.KEYCODE_BACK && fullscreenKaraoke) {
                    Ui.playBack(this, prefs);
                    setFullscreenKaraoke(false);
                    return true;
                }
                if (findFocus() == null && code != KeyEvent.KEYCODE_BACK) {
                    (fullscreenKaraoke ? karaokeBtn : playBtn).requestFocus();
                    return true;
                }
                if (code == KeyEvent.KEYCODE_BUTTON_L1) {
                    Ui.playClick(this, prefs);
                    switchTab((activeTab + 3) % 4);
                    tabBtns[activeTab].requestFocus();
                    return true;
                }
                if (code == KeyEvent.KEYCODE_BUTTON_R1) {
                    Ui.playClick(this, prefs);
                    switchTab((activeTab + 1) % 4);
                    tabBtns[activeTab].requestFocus();
                    return true;
                }
                if (code == KeyEvent.KEYCODE_INFO || code == KeyEvent.KEYCODE_BUTTON_Y) {
                    Ui.playToggle(this, prefs, !fullscreenKaraoke);
                    setFullscreenKaraoke(!fullscreenKaraoke);
                    return true;
                }
                if (code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) {
                    AirAudioService.seekByMs(10_000L);
                    return true;
                }
                if (code == KeyEvent.KEYCODE_MEDIA_REWIND) {
                    AirAudioService.seekByMs(-10_000L);
                    return true;
                }
                if (code == KeyEvent.KEYCODE_CHANNEL_UP) {
                    if (currentLyrics.found && currentLyrics.synced && !lastLyricsKey.isEmpty()) {
                        nudgeSyncOffset(+250);
                        return true;
                    }
                }
                if (code == KeyEvent.KEYCODE_CHANNEL_DOWN) {
                    if (currentLyrics.found && currentLyrics.synced && !lastLyricsKey.isEmpty()) {
                        nudgeSyncOffset(-250);
                        return true;
                    }
                }
                if (code == KeyEvent.KEYCODE_0 || code == KeyEvent.KEYCODE_NUMPAD_0) {
                    if (currentLyrics.found && currentLyrics.synced && !lastLyricsKey.isEmpty()) {
                        prefs.setTrackLyricOffsetMs(lastLyricsKey, 0);
                        lyricsView.setTrackOffsetMs(0, true);
                        Ui.playClick(this, prefs);
                        if (soundPanelBuilt) refreshSoundValuesInPlace();
                        return true;
                    }
                }
            }
            return super.dispatchKeyEvent(event);
        }

        private void nudgeSyncOffset(int deltaMs) {
            int next = Math.max(-15_000, Math.min(15_000, prefs.getTrackLyricOffsetMs(lastLyricsKey) + deltaMs));
            prefs.setTrackLyricOffsetMs(lastLyricsKey, next);
            lyricsView.setTrackOffsetMs(next, true);
            Ui.playClick(this, prefs);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            MediaControlHub.get().addListener(mediaListener);
            tickRunning = true;
            main.post(progressTicker);
        }

        @Override
        protected void onDetachedFromWindow() {
            tickRunning = false;
            main.removeCallbacks(progressTicker);
            coverStage.release();
            MediaControlHub.get().removeListener(mediaListener);
            super.onDetachedFromWindow();
        }

        private void bindState(MediaControlHub.TrackState st) {
            refreshTransportAccents();
            if (wavePanelBuilt) refreshWaveChipsInPlace();
            if (st == null || !st.active) {
                sourceLabel.setText(I18n.t("Музыка", "Music"));
                titleView.setText(I18n.t("Ничего не играет", "Nothing playing"));
                artistView.setText("");
                backdrop.setArtwork(null);
                coverStage.setMedia(null, "", false);
                likeBtn.setVisibility(View.GONE);
                dislikeBtn.setVisibility(View.GONE);
                lyricsView.setModeAmbient("");
                return;
            }

            sourceLabel.setText(!st.sourceName.isEmpty() ? st.sourceName : I18n.t("Сейчас играет", "Now playing"));
            titleView.setText(st.title);
            artistView.setText(st.artist);
            lyricsView.setPlaying(st.playing);

            backdrop.setArtwork(st.artwork);
            coverStage.setMedia(st.artwork, prefs.isVideoCoversEnabled() ? st.videoUri : "", st.playing);

            playGlyph.setIcon(st.playing ? Ui.GlyphView.ICON_PAUSE : Ui.GlyphView.ICON_PLAY, INK_DARK);

            likeBtn.setVisibility(st.canLike ? View.VISIBLE : View.GONE);
            dislikeBtn.setVisibility(st.canLike ? View.VISIBLE : View.GONE);
            if (st.canLike) {
                boolean lf = likeBtn.isFocused();
                likeGlyph.setIcon(st.liked ? Ui.GlyphView.ICON_HEART_FILLED : Ui.GlyphView.ICON_HEART,
                        lf ? INK_DARK : (st.liked ? Ui.COLOR_YM_YELLOW : TEXT_SEC));
            }

            boolean isRadio = AirAudioService.isRadioMode() || (!st.canLike && AirAudioService.getDurationMs() == 0L);
            liveRadioLabel.setVisibility(isRadio ? View.VISIBLE : View.GONE);
            progressRow.setVisibility(isRadio ? View.GONE : View.VISIBLE);

            if (activeTab == TAB_QUEUE) {
                List<YandexMusicApi.TrackItem> q = AirAudioService.getQueueSnapshot();
                int h = q.size() * 31 + AirAudioService.getQueueIndex();
                if (h != lastQueueHash) rebuildQueuePanel(getContext());
            }

            if (isRadio) {
                lastLyricsKey = "";
                currentLyrics = LyricsService.LyricsData.NONE;
                lyricsView.setModeAmbient(st.title + (st.artist.isEmpty() ? "" : " · " + st.artist));
            } else {
                String trackId = AirAudioService.getCurrentTrackId();
                String realTitle = !AirAudioService.getCurrentTrackTitle().isEmpty()
                        ? AirAudioService.getCurrentTrackTitle() : st.title;
                String realArtist = !AirAudioService.getCurrentTrackArtist().isEmpty()
                        ? AirAudioService.getCurrentTrackArtist()
                        : (AirAudioService.isBufferingNow() ? "" : st.artist);

                if (trackId.isEmpty() && AirAudioService.isBufferingNow()) return;

                String key = LyricsService.cacheKey(trackId, realTitle, realArtist);
                if (!key.equals(lastLyricsKey)) {
                    lastLyricsKey = key;
                    currentLyrics = LyricsService.LyricsData.NONE;
                    lyricsLoading = true;
                    lyricsView.setLoading(true);
                    if (soundPanelBuilt) refreshSoundValuesInPlace();
                    final String reqKey = key;
                    LyricsService.fetchAsync(prefs, realTitle, realArtist,
                            AirAudioService.getDurationMs(), trackId,
                            (resKey, data) -> {
                                if (!reqKey.equals(lastLyricsKey)) return;
                                lyricsLoading = false;
                                currentLyrics = data;
                                if (data.found) {
                                    lyricsView.setLyrics(data, prefs.getTrackLyricOffsetMs(reqKey));
                                } else {
                                    lyricsView.setModeAmbient(I18n.t("Текст не найден", "No lyrics available"));
                                }
                            });
                }
            }
            updateProgressAndLyrics();
        }

        private void updateProgressAndLyrics() {
            long curMinute = System.currentTimeMillis() / 60_000L;
            if (curMinute != lastClockMinute) {
                lastClockMinute = curMinute;
                cornerClock.setText(clockFmt.format(new Date()));
            }

            long pos = AirAudioService.getPositionMs();
            long dur = AirAudioService.getDurationMs();
            if (dur > 0) {
                elapsedView.setText(formatMs(pos));
                durationView.setText(formatMs(dur));
                int trackW = progressTrack.getWidth();
                if (trackW > 0) {
                    float frac = Math.max(0f, Math.min(1f, (float) pos / dur));
                    int nw = Math.max(Ui.dp(getContext(), 2), Math.round(trackW * frac));
                    LayoutParams flp = (LayoutParams) progressFill.getLayoutParams();
                    if (flp.width != nw) {
                        flp.width = nw;
                        progressFill.setLayoutParams(flp);
                    }
                    int thumbHalf = Ui.dp(getContext(), 5);
                    scrubberThumb.setTranslationX(Math.max(0, Math.min(trackW - thumbHalf * 2, nw - thumbHalf)));
                }
            }
            if (activeTab == TAB_LYRICS) {
                if (currentLyrics.found && currentLyrics.synced && !lyricsLoading) {
                    lyricsView.updatePlaybackPosition(pos, dur);
                } else {
                    lyricsView.invalidate();
                }
            }
        }

        private static StateListDrawable makeRowSelector(Context ctx, boolean subtleActive) {
            float r = Ui.dpf(ctx, 10);
            GradientDrawable normal = new GradientDrawable();
            normal.setCornerRadius(r);
            normal.setColor(subtleActive ? 0x16FFFFFF : 0x0AFFFFFF);
            GradientDrawable focused = new GradientDrawable();
            focused.setCornerRadius(r);
            focused.setColor(TEXT_PRI);
            StateListDrawable sld = new StateListDrawable();
            sld.addState(new int[]{android.R.attr.state_focused}, focused);
            sld.addState(new int[]{android.R.attr.state_pressed}, focused);
            sld.addState(new int[]{}, normal);
            return sld;
        }

        private static StateListDrawable makePresetChipBg(Context ctx, boolean selected) {
            float r = Ui.dpf(ctx, 8);
            GradientDrawable normal = new GradientDrawable();
            normal.setCornerRadius(r);
            normal.setColor(selected ? Ui.COLOR_YM_YELLOW : 0x16FFFFFF);
            GradientDrawable focused = new GradientDrawable();
            focused.setCornerRadius(r);
            focused.setColor(TEXT_PRI);
            StateListDrawable sld = new StateListDrawable();
            sld.addState(new int[]{android.R.attr.state_focused}, focused);
            sld.addState(new int[]{android.R.attr.state_pressed}, focused);
            sld.addState(new int[]{}, normal);
            return sld;
        }

        private static String formatMs(long ms) {
            long sec = Math.max(0L, ms / 1000L);
            return String.format(Locale.US, "%d:%02d", sec / 60L, sec % 60L);
        }
    }

    /**
     * Real-photo StackBlur album backdrop under a calm deep graphite cinema veil (9 KB, 0% idle CPU).
     */
    private static final class BlurredArtBackdropView extends View {
        private Bitmap sourceRef;
        private Bitmap prevBlur;
        private Bitmap currBlur;
        private long fadeStartMs;
        private static final long FADE_MS = 480L;

        private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        private final Paint veilPaint = new Paint();
        private final Rect srcRect = new Rect();
        private final Rect dstRect = new Rect();
        private int lastH = -1;

        BlurredArtBackdropView(Context ctx) {
            super(ctx);
            setWillNotDraw(false);
        }

        void setArtwork(Bitmap bmp) {
            if (bmp == sourceRef) return;
            sourceRef = bmp;
            Bitmap blurred = Ui.createBlurredBackdrop(bmp);
            prevBlur = currBlur;
            currBlur = blurred;
            fadeStartMs = SystemClock.uptimeMillis();
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;

            c.drawColor(0xFF0B0B0E);
            dstRect.set(0, 0, w, h);

            float t = Math.min(1f, (SystemClock.uptimeMillis() - fadeStartMs) / (float) FADE_MS);
            if (prevBlur != null && !prevBlur.isRecycled() && t < 1f) {
                bmpPaint.setAlpha(Math.round((1f - t) * 255f));
                drawCenterCrop(c, prevBlur, w, h);
            }
            if (currBlur != null && !currBlur.isRecycled()) {
                bmpPaint.setAlpha(Math.round(t * 255f));
                drawCenterCrop(c, currBlur, w, h);
            }
            bmpPaint.setAlpha(255);

            if (lastH != h) {
                lastH = h;
                veilPaint.setShader(new LinearGradient(0, 0, 0, h,
                        new int[]{0xC80B0B0E, 0xCC0C0C10, 0xEA0A0A0D},
                        new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            }
            c.drawRect(0, 0, w, h, veilPaint);

            if (t < 1f) {
                postInvalidateDelayed(32L);
            } else if (prevBlur != null) {
                prevBlur = null;
            }
        }

        private void drawCenterCrop(Canvas c, Bitmap b, int w, int h) {
            int bw = b.getWidth(), bh = b.getHeight();
            float scale = Math.max((float) w / bw, (float) h / bh);
            int cropW = Math.round(w / scale);
            int cropH = Math.round(h / scale);
            int ox = Math.max(0, (bw - cropW) / 2);
            int oy = Math.max(0, (bh - cropH) / 2);
            srcRect.set(ox, oy, Math.min(bw, ox + cropW), Math.min(bh, oy + cropH));
            c.drawBitmap(b, srcRect, dstRect, bmpPaint);
        }
    }

    /**
     * Pure studio cover artwork + muted looping Yandex Music animated video canvas (off-thread MP release).
     */
    private static final class CoverMediaStage extends FrameLayout implements TextureView.SurfaceTextureListener {
        private final LargeCoverView coverView;
        private final TextureView videoView;

        private String currentVideoUri = "";
        private boolean wantPlaying;
        private boolean surfaceReady;
        private boolean videoPrepared;
        private Surface videoSurface;
        private MediaPlayer videoPlayer;
        private int videoW;
        private int videoH;

        CoverMediaStage(Context ctx) {
            super(ctx);
            final float radius = Ui.dpf(ctx, 14);
            setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
                }
            });
            setClipToOutline(true);
            setElevation(Ui.dpf(ctx, 10));

            coverView = new LargeCoverView(ctx);
            addView(coverView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            videoView = new TextureView(ctx);
            videoView.setAlpha(0f);
            videoView.setVisibility(View.GONE);
            videoView.setSurfaceTextureListener(this);
            addView(videoView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            View hairline = new View(ctx);
            GradientDrawable hb = new GradientDrawable();
            hb.setCornerRadius(radius);
            hb.setColor(0x00000000);
            hb.setStroke(Math.max(1, Ui.dp(ctx, 0.8f)), BORDER_HAIR);
            hairline.setBackground(hb);
            addView(hairline, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        }

        void setMedia(Bitmap bmp, String videoUri, boolean playing) {
            coverView.setArtwork(bmp);
            wantPlaying = playing;

            String uri = videoUri != null ? videoUri.trim() : "";
            if (!uri.equals(currentVideoUri)) {
                stopVideoPlayer();
                currentVideoUri = uri;
                if (uri.isEmpty()) {
                    videoView.setAlpha(0f);
                    videoView.setVisibility(View.GONE);
                } else {
                    videoView.setAlpha(0f);
                    videoView.setVisibility(View.VISIBLE);
                    if (surfaceReady) startVideoPlayer();
                }
            } else if (videoPlayer != null && videoPrepared) {
                try {
                    if (playing && !videoPlayer.isPlaying()) videoPlayer.start();
                    else if (!playing && videoPlayer.isPlaying()) videoPlayer.pause();
                } catch (Throwable ignored) {}
            }
        }

        void release() {
            currentVideoUri = "";
            wantPlaying = false;
            stopVideoPlayer();
            if (videoSurface != null) {
                try { videoSurface.release(); } catch (Throwable ignored) {}
                videoSurface = null;
            }
            surfaceReady = false;
        }

        private void startVideoPlayer() {
            if (currentVideoUri.isEmpty() || !surfaceReady || videoSurface == null) return;
            stopVideoPlayer();
            final String targetUri = currentVideoUri;
            try {
                MediaPlayer mp = new MediaPlayer();
                mp.setSurface(videoSurface);
                mp.setVolume(0f, 0f);
                mp.setLooping(true);
                mp.setDataSource(targetUri);
                mp.setOnVideoSizeChangedListener((p, w, h) -> {
                    if (p != videoPlayer) return;
                    videoW = w;
                    videoH = h;
                    applyCenterCrop();
                });
                mp.setOnInfoListener((p, what, extra) -> {
                    if (p == videoPlayer && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                        videoView.animate().cancel();
                        videoView.animate().alpha(1f).setDuration(380).setInterpolator(Ui.CINEMA_EASE).start();
                    }
                    return false;
                });
                mp.setOnPreparedListener(p -> {
                    if (p != videoPlayer || !targetUri.equals(currentVideoUri)) {
                        UI_IO.execute(() -> { try { p.release(); } catch (Throwable ignored) {} });
                        return;
                    }
                    videoPrepared = true;
                    p.setVolume(0f, 0f);
                    p.setLooping(true);
                    videoW = p.getVideoWidth();
                    videoH = p.getVideoHeight();
                    applyCenterCrop();
                    if (wantPlaying) {
                        try { p.start(); } catch (Throwable ignored) {}
                    }
                });
                mp.setOnErrorListener((p, what, extra) -> {
                    if (p == videoPlayer) {
                        stopVideoPlayer();
                        videoView.setAlpha(0f);
                    }
                    return true;
                });
                videoPlayer = mp;
                mp.prepareAsync();
            } catch (Throwable ignored) {
                stopVideoPlayer();
                videoView.setAlpha(0f);
            }
        }

        private void stopVideoPlayer() {
            videoPrepared = false;
            videoView.animate().cancel();
            final MediaPlayer mp = videoPlayer;
            videoPlayer = null;
            if (mp != null) {
                try { mp.setSurface(null); } catch (Throwable ignored) {}
                UI_IO.execute(() -> {
                    try { mp.reset(); } catch (Throwable ignored) {}
                    try { mp.release(); } catch (Throwable ignored) {}
                });
            }
        }

        private void applyCenterCrop() {
            float vw = videoView.getWidth(), vh = videoView.getHeight();
            if (vw <= 0 || vh <= 0 || videoW <= 0 || videoH <= 0) return;
            float vidA = (float) videoW / videoH;
            float viewA = vw / vh;
            float sx = 1f, sy = 1f;
            if (vidA > viewA) sx = vidA / viewA; else sy = viewA / vidA;
            Matrix m = new Matrix();
            m.setScale(sx, sy, vw * 0.5f, vh * 0.5f);
            videoView.setTransform(m);
        }

        @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int h) {
            surfaceReady = true;
            if (videoSurface != null) { try { videoSurface.release(); } catch (Throwable ignored) {} }
            videoSurface = new Surface(s);
            if (!currentVideoUri.isEmpty()) startVideoPlayer();
        }
        @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int h) { applyCenterCrop(); }
        @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) {
            surfaceReady = false;
            stopVideoPlayer();
            if (videoSurface != null) { try { videoSurface.release(); } catch (Throwable ignored) {} videoSurface = null; }
            return true;
        }
        @Override public void onSurfaceTextureUpdated(SurfaceTexture s) {}
    }

    private static final class LargeCoverView extends View {
        private Bitmap artwork;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        private final Rect src = new Rect();
        private final RectF dst = new RectF();

        LargeCoverView(Context ctx) {
            super(ctx);
            setWillNotDraw(false);
        }

        void setArtwork(Bitmap bmp) {
            this.artwork = bmp;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            dst.set(0, 0, w, h);

            if (artwork != null && !artwork.isRecycled()) {
                int bw = artwork.getWidth(), bh = artwork.getHeight();
                int sq = Math.min(bw, bh);
                src.set((bw - sq) / 2, (bh - sq) / 2, (bw + sq) / 2, (bh + sq) / 2);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFFFFFFFF);
                c.drawBitmap(artwork, src, dst, paint);
            } else {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFF18181D);
                c.drawRect(dst, paint);
                float cx = w * 0.5f, cy = h * 0.5f, s = w * 0.34f;
                paint.setColor(0x55FFFFFF);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Ui.dpf(getContext(), 3.2f));
                paint.setStrokeCap(Paint.Cap.ROUND);
                c.drawLine(cx - s * 0.14f, cy + s * 0.24f, cx - s * 0.14f, cy - s * 0.30f, paint);
                c.drawLine(cx + s * 0.28f, cy + s * 0.16f, cx + s * 0.28f, cy - s * 0.36f, paint);
                c.drawLine(cx - s * 0.14f, cy - s * 0.30f, cx + s * 0.28f, cy - s * 0.36f, paint);
                paint.setStyle(Paint.Style.FILL);
                c.drawCircle(cx - s * 0.24f, cy + s * 0.26f, s * 0.13f, paint);
                c.drawCircle(cx + s * 0.18f, cy + s * 0.18f, s * 0.13f, paint);
            }
        }
    }

    /**
     * Genuine 5-band Equalizer Frequency Response Curve chart (60 Hz - 14 kHz).
     */
    private static final class EqCurveView extends View {
        private static final float[][] CURVES = {
                {0f, 0f, 0f, 0f, 0f},
                {0.82f, 0.56f, 0.10f, 0.18f, 0.28f},
                {-0.28f, 0.20f, 0.72f, 0.58f, 0.22f},
                {-0.62f, -0.22f, 0.42f, 0.26f, -0.20f},
                {0.72f, 0.40f, -0.14f, 0.42f, 0.68f},
                {0.56f, 0.20f, -0.20f, 0.44f, 0.66f}
        };
        private static final String[] LABELS = {"60 Гц", "230 Гц", "910 Гц", "3.6 кГц", "14 кГц"};

        private int preset = 0;
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint lblPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Path curvePath = new Path();
        private final RectF box = new RectF();

        EqCurveView(Context ctx) {
            super(ctx);
            setWillNotDraw(false);
            bgPaint.setColor(0x10FFFFFF);
            gridPaint.setStyle(Paint.Style.STROKE);
            gridPaint.setColor(0x16FFFFFF);
            gridPaint.setStrokeWidth(Math.max(1f, Ui.dpf(ctx, 0.8f)));
            linePaint.setStyle(Paint.Style.STROKE);
            linePaint.setColor(Ui.COLOR_YM_YELLOW);
            linePaint.setStrokeWidth(Ui.dpf(ctx, 2.0f));
            linePaint.setStrokeCap(Paint.Cap.ROUND);
            dotPaint.setStyle(Paint.Style.FILL);
            dotPaint.setColor(Ui.COLOR_YM_YELLOW);
            lblPaint.setTypeface(Ui.FONT_REGULAR);
            lblPaint.setTextSize(Ui.dpf(ctx, 10f));
            lblPaint.setColor(TEXT_MUTED);
            lblPaint.setTextAlign(Paint.Align.CENTER);
        }

        void setPreset(int p) {
            this.preset = (p < 0 || p >= CURVES.length) ? 0 : p;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;

            float r = Ui.dpf(getContext(), 10);
            box.set(0, 0, w, h);
            c.drawRoundRect(box, r, r, bgPaint);

            float padL = Ui.dpf(getContext(), 28);
            float padR = Ui.dpf(getContext(), 28);
            float padT = Ui.dpf(getContext(), 14);
            float padB = Ui.dpf(getContext(), 24);
            float midY = padT + (h - padT - padB) * 0.5f;
            float ampY = (h - padT - padB) * 0.42f;
            float spanX = w - padL - padR;

            c.drawLine(padL, midY, w - padR, midY, gridPaint);

            float[] curve = CURVES[preset];
            float[] xs = new float[5];
            float[] ys = new float[5];
            for (int i = 0; i < 5; i++) {
                xs[i] = padL + (spanX * i / 4f);
                ys[i] = midY - curve[i] * ampY;
                c.drawLine(xs[i], padT, xs[i], h - padB, gridPaint);
                c.drawText(LABELS[i], xs[i], h - Ui.dpf(getContext(), 8), lblPaint);
            }

            curvePath.reset();
            curvePath.moveTo(xs[0], ys[0]);
            for (int i = 0; i < 4; i++) {
                float cx = (xs[i] + xs[i + 1]) * 0.5f;
                curvePath.cubicTo(cx, ys[i], cx, ys[i + 1], xs[i + 1], ys[i + 1]);
            }
            c.drawPath(curvePath, linePaint);

            float dotR = Ui.dpf(getContext(), 3.2f);
            for (int i = 0; i < 5; i++) {
                c.drawCircle(xs[i], ys[i], dotR, dotPaint);
            }
        }
    }

    /**
     * Low-GC 30 FPS editorial karaoke lyrics canvas (Official Yandex LRC + ELRC + LRCLIB).
     */
    private static final class SyncedLyricsView extends View {
        private static final long AUDIO_PIPELINE_LEAD_MS = 80L;

        private final Prefs prefs;
        private final SimpleDateFormat ambClockFmt;
        private final SimpleDateFormat ambDateFmt;
        private final TextPaint activePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint activeBasePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint dimPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint badgePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint clockPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint subPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint hudBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint hudTextPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF hudRect = new RectF();

        private LyricsService.LyricsData data = LyricsService.LyricsData.NONE;
        private final List<StaticLayout> activeLayouts = new ArrayList<>();
        private final List<StaticLayout> activeBaseLayouts = new ArrayList<>();
        private final List<StaticLayout> dimLayouts = new ArrayList<>();
        private final List<Float> lineTops = new ArrayList<>();
        private int lastLayoutW = -1;

        private LinearGradient cachedGrad;
        private float cachedGradStart = -1f;
        private int cachedGradAlpha = -1;

        private int activeIdx = 0;
        private float scrollY = 0f;
        private float targetScrollY = 0f;
        private long anchorPosMs = 0L;
        private long anchorUptimeMs = 0L;
        private long trackDurationMs = 0L;
        private int trackOffsetMs = 0;
        private long syncHudUntilMs = 0L;
        private boolean playing;
        private boolean loading;
        private boolean karaokeMode;
        private String ambientSubtitle = "";
        private long lastAmbMin = -1L;
        private String cachedAmbTime = "";
        private String cachedAmbDate = "";

        void setKaraokeMode(boolean enabled) {
            if (this.karaokeMode == enabled) return;
            this.karaokeMode = enabled;
            float activeSz = Ui.dpf(getContext(), enabled ? 31f : 23f);
            float dimSz = Ui.dpf(getContext(), enabled ? 23.5f : 19.5f);
            activePaint.setTextSize(activeSz);
            activeBasePaint.setTextSize(activeSz);
            dimPaint.setTextSize(dimSz);
            lastLayoutW = -1;
            rebuildLayouts(getWidth());
            invalidate();
        }

        SyncedLyricsView(Context ctx, Prefs prefs) {
            super(ctx);
            this.prefs = prefs;
            this.ambClockFmt = new SimpleDateFormat(prefs.isClock24h() ? "HH:mm" : "h:mm a", I18n.locale());
            this.ambDateFmt = new SimpleDateFormat("EEEE, d MMMM", I18n.locale());
            setWillNotDraw(false);

            float activeSize = Ui.dpf(ctx, 23f);
            activePaint.setTypeface(Ui.FONT_MEDIUM);
            activePaint.setTextSize(activeSize);
            activePaint.setColor(0xFFFFFFFF);

            activeBasePaint.setTypeface(Ui.FONT_MEDIUM);
            activeBasePaint.setTextSize(activeSize);
            activeBasePaint.setColor(0xFFFFFFFF);

            dimPaint.setTypeface(Ui.FONT_MEDIUM);
            dimPaint.setTextSize(Ui.dpf(ctx, 19.5f));
            dimPaint.setColor(0xFFFFFFFF);

            badgePaint.setTypeface(Ui.FONT_REGULAR);
            badgePaint.setTextSize(Ui.dpf(ctx, 11f));
            badgePaint.setTextAlign(Paint.Align.RIGHT);

            clockPaint.setTypeface(Ui.FONT_THIN);
            clockPaint.setTextSize(Ui.dpf(ctx, 78f));
            clockPaint.setColor(0xE8F5F5F7);
            clockPaint.setTextAlign(Paint.Align.CENTER);
            clockPaint.setFontFeatureSettings("tnum");

            subPaint.setTypeface(Ui.FONT_REGULAR);
            subPaint.setTextSize(Ui.dpf(ctx, 13.5f));
            subPaint.setColor(TEXT_SEC);
            subPaint.setTextAlign(Paint.Align.CENTER);

            hudBgPaint.setStyle(Paint.Style.FILL);
            hudBgPaint.setColor(0xE016161B);

            hudTextPaint.setTypeface(Ui.FONT_MEDIUM);
            hudTextPaint.setTextSize(Ui.dpf(ctx, 12f));
            hudTextPaint.setColor(TEXT_PRI);
            hudTextPaint.setTextAlign(Paint.Align.RIGHT);
        }

        void setPlaying(boolean isPlaying) {
            this.playing = isPlaying;
            if (isPlaying) {
                anchorPosMs = AirAudioService.getPositionMs();
                anchorUptimeMs = SystemClock.uptimeMillis();
                postInvalidateDelayed(32L);
            }
        }

        void setLoading(boolean isLoading) {
            this.loading = isLoading;
            this.data = LyricsService.LyricsData.NONE;
            this.trackOffsetMs = 0;
            activeLayouts.clear();
            activeBaseLayouts.clear();
            dimLayouts.clear();
            lineTops.clear();
            invalidate();
        }

        void setModeAmbient(String subtitle) {
            this.loading = false;
            this.data = LyricsService.LyricsData.NONE;
            this.trackOffsetMs = 0;
            this.ambientSubtitle = subtitle != null ? subtitle : "";
            activeLayouts.clear();
            activeBaseLayouts.clear();
            dimLayouts.clear();
            lineTops.clear();
            invalidate();
        }

        void setLyrics(LyricsService.LyricsData lyrics, int savedTrackOffsetMs) {
            this.loading = false;
            this.data = lyrics != null ? lyrics : LyricsService.LyricsData.NONE;
            this.trackOffsetMs = savedTrackOffsetMs;
            this.anchorPosMs = AirAudioService.getPositionMs();
            this.anchorUptimeMs = SystemClock.uptimeMillis();
            this.activeIdx = 0;
            if (this.data.found && this.data.synced) {
                int idx = this.data.findActiveIndex(computeEffectivePosMs(anchorPosMs));
                if (idx >= 0) this.activeIdx = idx;
            }
            this.scrollY = 0f;
            this.targetScrollY = 0f;
            this.lastLayoutW = -1;
            rebuildLayouts(getWidth());
            invalidate();
        }

        void setTrackOffsetMs(int offsetMs, boolean showHud) {
            this.trackOffsetMs = offsetMs;
            if (showHud) this.syncHudUntilMs = SystemClock.uptimeMillis() + 2600L;
            if (data.found && data.synced) {
                int idx = data.findActiveIndex(computeEffectivePosMs(AirAudioService.getPositionMs()));
                this.activeIdx = Math.max(0, idx);
                recomputeTargetScroll();
            }
            invalidate();
        }

        void updatePlaybackPosition(long posMs, long durMs) {
            if (posMs != anchorPosMs || !playing) {
                this.anchorPosMs = posMs;
                this.anchorUptimeMs = SystemClock.uptimeMillis();
            }
            this.trackDurationMs = durMs;
            if (!data.found || !data.synced) return;
            int idx = data.findActiveIndex(computeEffectivePosMs(posMs));
            int clamped = Math.max(0, idx);
            if (clamped != activeIdx) {
                activeIdx = clamped;
                recomputeTargetScroll();
            }
            invalidate();
        }

        private long computeEffectivePosMs(long rawPosMs) {
            return Math.max(0L, rawPosMs - AUDIO_PIPELINE_LEAD_MS + prefs.getLyricGlobalOffsetMs() + trackOffsetMs);
        }

        private float computeLineProgress(LyricsService.LyricLine ln, int idx, long effectivePosMs) {
            if (!ln.words.isEmpty()) {
                int totalChars = Math.max(1, ln.text.length());
                LyricsService.WordTiming firstW = ln.words.get(0);
                if (effectivePosMs <= firstW.startMs) return 0f;
                LyricsService.WordTiming lastW = ln.words.get(ln.words.size() - 1);
                if (effectivePosMs >= lastW.endMs) return 1f;
                for (int w = 0; w < ln.words.size(); w++) {
                    LyricsService.WordTiming wt = ln.words.get(w);
                    if (effectivePosMs < wt.startMs) return (float) wt.charStart / (float) totalChars;
                    if (effectivePosMs <= wt.endMs) {
                        float wf = wt.endMs > wt.startMs
                                ? (float) (effectivePosMs - wt.startMs) / (float) (wt.endMs - wt.startMs) : 1f;
                        float charsLit = wt.charStart + Math.max(0f, Math.min(1f, wf)) * (wt.charEnd - wt.charStart);
                        return Math.max(0f, Math.min(1f, charsLit / (float) totalChars));
                    }
                }
                return 1f;
            }
            long lStart = ln.timeMs;
            long lEnd = data.getLineEndMs(idx, trackDurationMs);
            if (lEnd <= lStart) return 1f;
            return Math.max(0f, Math.min(1f, (float) (effectivePosMs - lStart) / (float) (lEnd - lStart)));
        }

        private void rebuildLayouts(int w) {
            if (w <= 40 || !data.found || data.lines.isEmpty()) return;
            if (w == lastLayoutW && !activeLayouts.isEmpty()) return;
            lastLayoutW = w;
            activeLayouts.clear();
            activeBaseLayouts.clear();
            dimLayouts.clear();
            lineTops.clear();

            int availW = Math.max(80, w - Ui.dp(getContext(), karaokeMode ? 48 : 16));
            Layout.Alignment align = karaokeMode ? Layout.Alignment.ALIGN_CENTER : Layout.Alignment.ALIGN_NORMAL;
            float gap = Ui.dpf(getContext(), karaokeMode ? 28 : 20);
            float y = 0f;
            for (LyricsService.LyricLine ln : data.lines) {
                StaticLayout al = StaticLayout.Builder.obtain(ln.text, 0, ln.text.length(), activePaint, availW)
                        .setAlignment(align)
                        .setLineSpacing(Ui.dpf(getContext(), karaokeMode ? 6 : 4), 1f)
                        .build();
                StaticLayout abl = StaticLayout.Builder.obtain(ln.text, 0, ln.text.length(), activeBasePaint, availW)
                        .setAlignment(align)
                        .setLineSpacing(Ui.dpf(getContext(), karaokeMode ? 6 : 4), 1f)
                        .build();
                StaticLayout dl = StaticLayout.Builder.obtain(ln.text, 0, ln.text.length(), dimPaint, availW)
                        .setAlignment(align)
                        .setLineSpacing(Ui.dpf(getContext(), karaokeMode ? 6 : 4), 1f)
                        .build();
                lineTops.add(y);
                activeLayouts.add(al);
                activeBaseLayouts.add(abl);
                dimLayouts.add(dl);
                y += Math.max(al.getHeight(), dl.getHeight()) + gap;
            }
            recomputeTargetScroll();
            scrollY = targetScrollY;
        }

        private void recomputeTargetScroll() {
            if (lineTops.isEmpty() || getHeight() <= 0) return;
            int idx = Math.max(0, Math.min(lineTops.size() - 1, activeIdx));
            float centerAnchor = getHeight() * 0.36f;
            targetScrollY = lineTops.get(idx) - centerAnchor;
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            rebuildLayouts(w);
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;

            if (loading) {
                subPaint.setColor(TEXT_MUTED);
                c.drawText(I18n.t("Загружаем текст…", "Loading lyrics…"), w * 0.5f, h * 0.5f, subPaint);
                return;
            }

            if (!data.found || activeLayouts.isEmpty()) {
                drawEditorialAmbientClock(c, w, h);
                return;
            }

            long now = SystemClock.uptimeMillis();
            long rawPosMs = anchorPosMs;
            if (playing && data.synced) {
                long polled = AirAudioService.getPositionMs();
                if (polled > 0L && polled != anchorPosMs) {
                    anchorPosMs = polled;
                    anchorUptimeMs = now;
                }
                rawPosMs = anchorPosMs + Math.min(180L, Math.max(0L, now - anchorUptimeMs));
            }
            long effectivePosMs = computeEffectivePosMs(rawPosMs);
            int trueActiveIdx = data.synced ? data.findActiveIndex(effectivePosMs) : activeIdx;
            if (playing && data.synced) {
                int clamped = Math.max(0, trueActiveIdx);
                if (clamped != activeIdx) {
                    activeIdx = clamped;
                    recomputeTargetScroll();
                }
            }

            boolean animating = false;
            float diff = targetScrollY - scrollY;
            if (Math.abs(diff) > 0.8f) {
                scrollY += diff * 0.25f;
                animating = true;
            } else {
                scrollY = targetScrollY;
            }

            float padLeft = karaokeMode ? Ui.dpf(getContext(), 24) : Ui.dpf(getContext(), 4);
            float feather = Ui.dpf(getContext(), 22);
            boolean inGap = data.synced && playing && data.isInstrumentalGap(trueActiveIdx, effectivePosMs, trackDurationMs);

            for (int i = 0; i < activeLayouts.size(); i++) {
                float y = lineTops.get(i) - scrollY;
                StaticLayout layout = (i == activeIdx) ? activeLayouts.get(i) : dimLayouts.get(i);
                float bottom = y + layout.getHeight();
                if (bottom < -20f || y > h + 20f) continue;

                float edgeFade = 1f;
                float fadeZone = h * 0.18f;
                if (y < fadeZone) edgeFade = Math.max(0f, y / fadeZone);
                else if (bottom > h - fadeZone) edgeFade = Math.max(0f, (h - bottom) / fadeZone);

                if (i == activeIdx && data.synced) {
                    LyricsService.LyricLine ln = data.lines.get(i);
                    float progress = computeLineProgress(ln, i, effectivePosMs);

                    int baseAlpha = Math.max(0, Math.min(255, Math.round(105f * edgeFade)));
                    int litAlpha = Math.max(0, Math.min(255, Math.round(255f * edgeFade)));

                    c.save();
                    c.translate(padLeft, y);
                    activeBasePaint.setAlpha(baseAlpha);
                    activeBaseLayouts.get(i).draw(c);

                    int subCount = layout.getLineCount();
                    float totalW = 0f;
                    for (int r = 0; r < subCount; r++) totalW += Math.max(1f, layout.getLineWidth(r));
                    float litBudget = totalW * progress;
                    float accW = 0f;

                    for (int r = 0; r < subCount; r++) {
                        float subW = Math.max(1f, layout.getLineWidth(r));
                        float lineL = layout.getLineLeft(r);
                        float subLit = Math.max(0f, Math.min(subW + feather, litBudget - accW));
                        if (subLit > 0.5f) {
                            int topY = layout.getLineTop(r);
                            int botY = layout.getLineBottom(r);
                            c.save();
                            c.clipRect(lineL, topY, Math.min(w, lineL + subW + feather), botY);
                            activePaint.setColor(0xFFFFFFFF);
                            if (subLit >= subW + feather * 0.5f) {
                                activePaint.setShader(null);
                                activePaint.setAlpha(litAlpha);
                            } else {
                                float gStart = Math.max(lineL, lineL + subLit - feather);
                                float gEnd = Math.max(gStart + 1f, lineL + subLit + feather * 0.5f);
                                if (cachedGrad == null || Math.abs(gStart - cachedGradStart) >= 2f || litAlpha != cachedGradAlpha) {
                                    cachedGradStart = gStart;
                                    cachedGradAlpha = litAlpha;
                                    cachedGrad = new LinearGradient(
                                            gStart, 0, gEnd, 0,
                                            (litAlpha << 24) | 0xFFFFFF, 0x00FFFFFF,
                                            Shader.TileMode.CLAMP);
                                }
                                activePaint.setAlpha(255);
                                activePaint.setShader(cachedGrad);
                            }
                            layout.draw(c);
                            activePaint.setShader(null);
                            c.restore();
                        }
                        accW += subW;
                    }
                    c.restore();

                    if (playing && progress < 1f) animating = true;
                    if (inGap) {
                        float dotY = (trueActiveIdx < 0)
                                ? (y - Ui.dpf(getContext(), 22))
                                : (bottom + Ui.dpf(getContext(), 12));
                        if (dotY > Ui.dpf(getContext(), 10) && dotY < h - Ui.dpf(getContext(), 24)) {
                            float phase = (now % 1800L) / 1800f;
                            for (int d = 0; d < 3; d++) {
                                float p = 0.35f + 0.65f * (float) Math.max(0.0,
                                        Math.sin((phase * 2.0 * Math.PI) - d * 0.9));
                                activePaint.setShader(null);
                                activePaint.setColor(0xFFFFFFFF);
                                activePaint.setAlpha(Math.round(180 * p * edgeFade));
                                c.drawCircle(padLeft + Ui.dpf(getContext(), 4 + d * 13), dotY,
                                        Ui.dpf(getContext(), 2.8f + p * 0.8f), activePaint);
                            }
                        }
                        animating = true;
                    }
                } else {
                    int dist = Math.abs(i - activeIdx);
                    float baseAlpha = !data.synced
                            ? (dist == 0 ? 0.94f : (dist <= 2 ? 0.56f : 0.30f))
                            : (dist == 0 ? 1.0f : (dist == 1 ? 0.36f : (dist == 2 ? 0.20f : 0.11f)));
                    int alpha = Math.max(0, Math.min(255, Math.round(255f * baseAlpha * edgeFade)));
                    if (alpha <= 4) continue;

                    if (i == activeIdx) {
                        activePaint.setShader(null);
                        activePaint.setAlpha(alpha);
                    } else {
                        dimPaint.setAlpha(alpha);
                    }
                    c.save();
                    c.translate(padLeft, y);
                    layout.draw(c);
                    c.restore();
                }
            }

            badgePaint.setColor(0x52FFFFFF);
            int totalUserOff = trackOffsetMs + prefs.getLyricGlobalOffsetMs();
            String offTag = (data.synced && totalUserOff != 0)
                    ? String.format(Locale.US, " (%+.2fс)", totalUserOff / 1000.0)
                    : "";
            c.drawText(data.source + offTag, w - Ui.dpf(getContext(), 4), h - Ui.dpf(getContext(), 4), badgePaint);

            if (now < syncHudUntilMs && data.synced) {
                String hud = I18n.t("Синхрон: ", "Sync: ") + Prefs.formatSyncOffsetMs(trackOffsetMs);
                float tw = hudTextPaint.measureText(hud);
                float padH = Ui.dpf(getContext(), 12);
                float pillH = Ui.dpf(getContext(), 28);
                float right = w - Ui.dpf(getContext(), 4);
                float bot = h - Ui.dpf(getContext(), 24);
                hudRect.set(right - tw - padH * 2f, bot - pillH, right, bot);
                c.drawRoundRect(hudRect, Ui.dpf(getContext(), 8), Ui.dpf(getContext(), 8), hudBgPaint);
                c.drawText(hud, right - padH, bot - Ui.dpf(getContext(), 9.5f), hudTextPaint);
                animating = true;
            }

            if (animating || (playing && data.synced)) {
                postInvalidateDelayed(32L);
            }
        }

        private void drawEditorialAmbientClock(Canvas c, int w, int h) {
            long min = System.currentTimeMillis() / 60_000L;
            if (min != lastAmbMin) {
                lastAmbMin = min;
                Date d = new Date();
                cachedAmbTime = ambClockFmt.format(d);
                String ds = ambDateFmt.format(d);
                cachedAmbDate = ds.isEmpty() ? "" : (ds.substring(0, 1).toUpperCase(I18n.locale()) + ds.substring(1));
            }
            float cx = w * 0.5f;
            float cy = h * 0.48f;
            c.drawText(cachedAmbTime, cx, cy + Ui.dpf(getContext(), 18), clockPaint);
            subPaint.setColor(TEXT_SEC);
            c.drawText(cachedAmbDate, cx, cy + Ui.dpf(getContext(), 48), subPaint);
            if (!ambientSubtitle.isEmpty()) {
                subPaint.setColor(TEXT_MUTED);
                c.drawText(ambientSubtitle, cx, cy + Ui.dpf(getContext(), 72), subPaint);
            }
        }
    }
}
