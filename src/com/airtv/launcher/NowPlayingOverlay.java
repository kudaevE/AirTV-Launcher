package com.airtv.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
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
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Full-Screen Cinema Now Playing Stage (Apple Music tvOS inspired):
 * - Living cover-art ambient color mesh backdrop (0 blur bitmaps, ~24 FPS, 0% CPU when closed)
 * - Left: 210dp floating album art with under-glow, live audio wave visualizer, progress bar, transport & Like ♥
 * - Right: Real-time synced LRC karaoke lyrics (LRCLIB + Yandex Music) with smooth glide + ambient clock fallback
 */
public final class NowPlayingOverlay {

    private NowPlayingOverlay() {}

    public static View build(Context ctx, MainActivity host) {
        return new StageView(ctx, host);
    }

    private static final class StageView extends FrameLayout {

        private final MainActivity host;
        private final Prefs prefs;
        private final Handler main = new Handler(Looper.getMainLooper());

        private final CoverMeshBackdropView meshBackdrop;
        private final CoverMediaStage coverStage;
        private final SpectrumEqualizerView spectrumView;
        private final TextView sourceBadge;
        private final TextView eqBadge;
        private final TextView cornerClock;
        private final TextView titleView;
        private final TextView artistView;
        private final TextView elapsedView;
        private final TextView durationView;
        private final View progressFill;
        private final FrameLayout progressTrack;
        private final LinearLayout progressRow;
        private final TextView liveRadioBadge;
        private final SyncedLyricsView lyricsView;
        private final TextView bottomHint;

        private final Ui.GlyphView playGlyph;
        private final TextView playLabel;
        private final View playBtn;
        private final Ui.GlyphView likeGlyph;
        private final View likeBtn;
        private final TextView eqBtnLabel;
        private final View eqBtn;

        private String lastLyricsKey = "";
        private LyricsService.LyricsData currentLyrics = LyricsService.LyricsData.NONE;
        private boolean lyricsLoading;
        private boolean tickRunning;

        private final MediaControlHub.Listener mediaListener = this::bindState;

        private final Runnable progressTicker = new Runnable() {
            @Override
            public void run() {
                if (!tickRunning) return;
                updateProgressAndLyrics();
                main.postDelayed(this, 100L);
            }
        };

        StageView(Context ctx, MainActivity host) {
            super(ctx);
            this.host = host;
            this.prefs = host.getPrefs();
            setClickable(true);

            // Layer 0: Living Cover-Art Ambient Color Mesh
            meshBackdrop = new CoverMeshBackdropView(ctx);
            addView(meshBackdrop, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            // Layer 1: Cinema Split Stage
            LinearLayout shell = new LinearLayout(ctx);
            shell.setOrientation(LinearLayout.VERTICAL);
            int padX = Ui.dp(ctx, prefs.isOverscanSafe() ? 52 : 38);
            int padY = Ui.dp(ctx, prefs.isOverscanSafe() ? 24 : 18);
            shell.setPadding(padX, padY, padX, padY);
            addView(shell, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            // Top quiet bar: Source badge on left, EQ preset pill + tiny clock on right
            LinearLayout topBar = new LinearLayout(ctx);
            topBar.setOrientation(LinearLayout.HORIZONTAL);
            topBar.setGravity(Gravity.CENTER_VERTICAL);
            shell.addView(topBar, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            LinearLayout srcPill = new LinearLayout(ctx);
            srcPill.setOrientation(LinearLayout.HORIZONTAL);
            srcPill.setGravity(Gravity.CENTER_VERTICAL);
            topBar.addView(srcPill, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            View dot = new View(ctx);
            dot.setBackground(Ui.createDotDrawable(Ui.COLOR_ACCENT));
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 7), Ui.dp(ctx, 7));
            dLp.rightMargin = Ui.dp(ctx, 8);
            srcPill.addView(dot, dLp);

            sourceBadge = new TextView(ctx);
            sourceBadge.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(sourceBadge, 12.5f);
            sourceBadge.setTextColor(0xCCFFFFFF);
            srcPill.addView(sourceBadge);

            eqBadge = new TextView(ctx);
            eqBadge.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(eqBadge, 11.2f);
            eqBadge.setPadding(Ui.dp(ctx, 9), Ui.dp(ctx, 3), Ui.dp(ctx, 9), Ui.dp(ctx, 3));
            GradientDrawable eqPillBg = new GradientDrawable();
            eqPillBg.setCornerRadius(Ui.dpf(ctx, 99));
            eqPillBg.setColor(0x1CFFFFFF);
            eqPillBg.setStroke(Math.max(1, Ui.dp(ctx, 0.8f)), 0x24FFFFFF);
            eqBadge.setBackground(eqPillBg);
            LinearLayout.LayoutParams eqbLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            eqbLp.rightMargin = Ui.dp(ctx, 14);
            topBar.addView(eqBadge, eqbLp);

            cornerClock = new TextView(ctx);
            cornerClock.setTypeface(Ui.FONT_LIGHT);
            Ui.setTextSizeU(cornerClock, 15f);
            cornerClock.setFontFeatureSettings("tnum");
            cornerClock.setTextColor(0x99FFFFFF);
            topBar.addView(cornerClock);

            // Center split row: Left (Artwork + Spectrum + Controls) | Right (Synced Lyrics Canvas)
            LinearLayout split = new LinearLayout(ctx);
            split.setOrientation(LinearLayout.HORIZONTAL);
            split.setGravity(Gravity.CENTER_VERTICAL);
            split.setClipChildren(false);
            split.setClipToPadding(false);
            LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
            spLp.topMargin = Ui.dp(ctx, 10);
            spLp.bottomMargin = Ui.dp(ctx, 6);
            shell.addView(split, spLp);

            // LEFT COLUMN (44%)
            LinearLayout leftCol = new LinearLayout(ctx);
            leftCol.setOrientation(LinearLayout.VERTICAL);
            leftCol.setGravity(Gravity.CENTER_VERTICAL);
            leftCol.setClipChildren(false);
            leftCol.setClipToPadding(false);
            LinearLayout.LayoutParams lcLp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, 0.44f);
            lcLp.rightMargin = Ui.dp(ctx, 32);
            split.addView(leftCol, lcLp);

            int coverSize = Ui.dp(ctx, 194);
            coverStage = new CoverMediaStage(ctx);
            LinearLayout.LayoutParams covLp = new LinearLayout.LayoutParams(coverSize, coverSize);
            covLp.bottomMargin = Ui.dp(ctx, 12);
            leftCol.addView(coverStage, covLp);

            titleView = new TextView(ctx);
            titleView.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(titleView, 19.5f);
            titleView.setTextColor(Ui.COLOR_TEXT_PRIMARY);
            titleView.setMaxLines(2);
            titleView.setEllipsize(TextUtils.TruncateAt.END);
            leftCol.addView(titleView, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            artistView = new TextView(ctx);
            artistView.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(artistView, 13.5f);
            artistView.setTextColor(0xB8FFFFFF);
            artistView.setSingleLine(true);
            artistView.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams arLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            arLp.topMargin = Ui.dp(ctx, 2);
            arLp.bottomMargin = Ui.dp(ctx, 8);
            leftCol.addView(artistView, arLp);

            // 28-bar slender vertical Cinema Spectrum Equalizer shaped live by active EQ preset
            spectrumView = new SpectrumEqualizerView(ctx);
            spectrumView.setEqPreset(prefs.getEqPreset());
            LinearLayout.LayoutParams spvLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(ctx, 34));
            spvLp.bottomMargin = Ui.dp(ctx, 10);
            leftCol.addView(spectrumView, spvLp);

            // Live radio badge (shown only for radio)
            liveRadioBadge = new TextView(ctx);
            liveRadioBadge.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(liveRadioBadge, 11.5f);
            liveRadioBadge.setTextColor(Ui.COLOR_ACCENT);
            liveRadioBadge.setText(I18n.t("●  LIVE  ·  Прямой эфир HTTPS", "●  LIVE  ·  HTTPS Radio Stream"));
            liveRadioBadge.setVisibility(View.GONE);
            LinearLayout.LayoutParams lrLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lrLp.bottomMargin = Ui.dp(ctx, 14);
            leftCol.addView(liveRadioBadge, lrLp);

            // Progress bar & timecodes (for tracks with duration)
            progressRow = new LinearLayout(ctx);
            progressRow.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            prLp.bottomMargin = Ui.dp(ctx, 14);
            leftCol.addView(progressRow, prLp);

            progressTrack = new FrameLayout(ctx);
            GradientDrawable trBg = new GradientDrawable();
            trBg.setCornerRadius(Ui.dpf(ctx, 3));
            trBg.setColor(0x2EFFFFFF);
            progressTrack.setBackground(trBg);
            progressRow.addView(progressTrack, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(ctx, 5)));

            progressFill = new View(ctx);
            GradientDrawable flBg = new GradientDrawable();
            flBg.setCornerRadius(Ui.dpf(ctx, 3));
            flBg.setColor(0xF0FFFFFF);
            progressFill.setBackground(flBg);
            progressTrack.addView(progressFill, new FrameLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT));

            LinearLayout times = new LinearLayout(ctx);
            times.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams tmLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            tmLp.topMargin = Ui.dp(ctx, 5);
            progressRow.addView(times, tmLp);

            elapsedView = new TextView(ctx);
            elapsedView.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(elapsedView, 11.2f);
            elapsedView.setFontFeatureSettings("tnum");
            elapsedView.setTextColor(0x99FFFFFF);
            elapsedView.setText("0:00");
            times.addView(elapsedView, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            durationView = new TextView(ctx);
            durationView.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(durationView, 11.2f);
            durationView.setFontFeatureSettings("tnum");
            durationView.setTextColor(0x99FFFFFF);
            durationView.setGravity(Gravity.END);
            durationView.setText("0:00");
            times.addView(durationView);

            // Transport bar: ⏮ | [⏸ / ▶] | ⏭ | ♥ | EQ | ■
            LinearLayout controls = new LinearLayout(ctx);
            controls.setOrientation(LinearLayout.HORIZONTAL);
            controls.setGravity(Gravity.CENTER_VERTICAL);
            controls.setClipChildren(false);
            controls.setClipToPadding(false);
            leftCol.addView(controls, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            int btnH = Ui.dp(ctx, 38);
            int gap = Ui.dp(ctx, 6);

            View prevBtn = makeIconBtn(ctx, Ui.GlyphView.ICON_PREV, null, () -> {
                Ui.playConfirm(this, prefs);
                MediaControlHub.get().skipPrevious(ctx);
            });
            prevBtn.setOnLongClickListener(v -> {
                AirAudioService.seekByMs(-10_000L);
                Ui.playClick(this, prefs);
                return true;
            });

            Ui.GlyphView[] pg = new Ui.GlyphView[1];
            TextView[] pl = new TextView[1];
            playBtn = makePlayBtn(ctx, pg, pl, () -> {
                Ui.playConfirm(this, prefs);
                MediaControlHub.get().togglePlayPause(ctx);
            });
            playGlyph = pg[0];
            playLabel = pl[0];

            View nextBtn = makeIconBtn(ctx, Ui.GlyphView.ICON_NEXT, null, () -> {
                Ui.playConfirm(this, prefs);
                MediaControlHub.get().skipNext(ctx);
            });
            nextBtn.setOnLongClickListener(v -> {
                AirAudioService.seekByMs(10_000L);
                Ui.playClick(this, prefs);
                return true;
            });

            Ui.GlyphView[] lg = new Ui.GlyphView[1];
            likeBtn = makeIconBtn(ctx, Ui.GlyphView.ICON_HEART, lg, () -> {
                Ui.playLike(this, prefs);
                MediaControlHub.get().toggleLike(ctx);
            });
            likeGlyph = lg[0];

            TextView[] eqLblHolder = new TextView[1];
            eqBtn = makeTextBtn(ctx, "EQ", eqLblHolder, () -> {
                int nextEq = (prefs.getEqPreset() + 1) % Prefs.EQ_COUNT;
                AirAudioService.applyEqualizerPreset(ctx, nextEq);
                Ui.playToggle(this, prefs, nextEq != Prefs.EQ_FLAT);
                refreshEqUi();
                Toast.makeText(ctx, I18n.t("Эквалайзер: ", "Equalizer: ") + Prefs.eqPresetName(nextEq),
                        Toast.LENGTH_SHORT).show();
            });
            eqBtn.setOnLongClickListener(v -> resetTrackSyncOffset());
            eqBtnLabel = eqLblHolder[0];

            View stopBtn = makeIconBtn(ctx, Ui.GlyphView.ICON_STOP, null, () -> {
                Ui.playBack(this, prefs);
                AirAudioService.stopPlayback(ctx);
                host.dismissOverlay();
            });

            controls.addView(prevBtn, new LinearLayout.LayoutParams(Ui.dp(ctx, 42), btnH));
            LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(0, btnH, 1f);
            pLp.leftMargin = gap;
            controls.addView(playBtn, pLp);
            LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 42), btnH);
            nLp.leftMargin = gap;
            controls.addView(nextBtn, nLp);
            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 42), btnH);
            lLp.leftMargin = gap;
            controls.addView(likeBtn, lLp);
            LinearLayout.LayoutParams eqLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 46), btnH);
            eqLp.leftMargin = gap;
            controls.addView(eqBtn, eqLp);
            LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 42), btnH);
            stLp.leftMargin = gap;
            controls.addView(stopBtn, stLp);

            // RIGHT COLUMN (56%): Synced Karaoke Lyrics + Ambient Clock Fallback
            lyricsView = new SyncedLyricsView(ctx, prefs);
            LinearLayout.LayoutParams rcLp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.MATCH_PARENT, 0.56f);
            split.addView(lyricsView, rcLp);

            // Subtle footer hint
            bottomHint = new TextView(ctx);
            bottomHint.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(bottomHint, 11.2f);
            bottomHint.setTextColor(0x66FFFFFF);
            bottomHint.setGravity(Gravity.CENTER);
            bottomHint.setText(I18n.t(
                    "▲ ▼ прокрутка текста  ·  EQ эквалайзер  ·  Долгий ⏮/⏭ перемотка 10с  ·  Назад свернуть",
                    "▲ ▼ scroll lyrics  ·  EQ equalizer  ·  Hold ⏮/⏭ seek 10s  ·  Back minimize"));
            shell.addView(bottomHint, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            refreshEqUi();
            bindState(MediaControlHub.get().getState());
            playBtn.post(playBtn::requestFocus);
        }

        private void refreshEqUi() {
            int preset = prefs.getEqPreset();
            boolean active = preset != Prefs.EQ_FLAT;
            eqBadge.setText("EQ · " + Prefs.eqPresetName(preset));
            eqBadge.setTextColor(active ? Ui.COLOR_ACCENT : 0xA8FFFFFF);
            spectrumView.setEqPreset(preset);
            if (eqBtnLabel != null && !eqBtn.isFocused()) {
                eqBtnLabel.setTextColor(active ? Ui.COLOR_ACCENT : Ui.COLOR_TEXT_PRIMARY);
            }
        }

        private View makeTextBtn(Context ctx, String label, TextView[] outLbl, Runnable action) {
            FrameLayout btn = new FrameLayout(ctx);
            btn.setFocusable(true);
            btn.setFocusableInTouchMode(true);
            btn.setClickable(true);
            btn.setBackground(Ui.createRowItemBackground(ctx, 11));

            TextView tv = new TextView(ctx);
            tv.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(tv, 12.2f);
            tv.setText(label);
            tv.setTextColor(Ui.COLOR_TEXT_PRIMARY);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.CENTER;
            btn.addView(tv, lp);
            if (outLbl != null) outLbl[0] = tv;

            btn.setOnFocusChangeListener((v, hasFocus) -> {
                Ui.animateFocusScale(v, hasFocus, 1.06f);
                if (hasFocus) Ui.playClick(v, prefs);
                boolean eqActive = prefs.getEqPreset() != Prefs.EQ_FLAT;
                tv.setTextColor(hasFocus ? Ui.COLOR_TEXT_ON_LIGHT
                        : (eqActive ? Ui.COLOR_ACCENT : Ui.COLOR_TEXT_PRIMARY));
            });
            btn.setOnClickListener(v -> action.run());
            return btn;
        }

        private View makeIconBtn(Context ctx, int glyph, Ui.GlyphView[] outRef, Runnable action) {
            FrameLayout btn = new FrameLayout(ctx);
            btn.setFocusable(true);
            btn.setFocusableInTouchMode(true);
            btn.setClickable(true);
            btn.setBackground(Ui.createRowItemBackground(ctx, 11));

            Ui.GlyphView iv = new Ui.GlyphView(ctx, glyph, Ui.COLOR_TEXT_PRIMARY);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Ui.dp(ctx, 16), Ui.dp(ctx, 16));
            lp.gravity = Gravity.CENTER;
            btn.addView(iv, lp);
            if (outRef != null) outRef[0] = iv;

            btn.setOnFocusChangeListener((v, hasFocus) -> {
                Ui.animateFocusScale(v, hasFocus, 1.06f);
                if (hasFocus) Ui.playClick(v, prefs);
                boolean likedHeart = (iv == likeGlyph) && MediaControlHub.get().getState().liked;
                iv.setTint(hasFocus ? Ui.COLOR_TEXT_ON_LIGHT
                        : (likedHeart ? 0xFFF43F5E : Ui.COLOR_TEXT_PRIMARY));
            });
            btn.setOnClickListener(v -> action.run());
            return btn;
        }

        private View makePlayBtn(Context ctx, Ui.GlyphView[] outGlyph, TextView[] outLbl, Runnable action) {
            LinearLayout btn = new LinearLayout(ctx);
            btn.setOrientation(LinearLayout.HORIZONTAL);
            btn.setGravity(Gravity.CENTER);
            btn.setFocusable(true);
            btn.setFocusableInTouchMode(true);
            btn.setClickable(true);
            btn.setBackground(Ui.createRowItemBackground(ctx, 11));
            btn.setPadding(Ui.dp(ctx, 10), 0, Ui.dp(ctx, 10), 0);

            Ui.GlyphView iv = new Ui.GlyphView(ctx, Ui.GlyphView.ICON_PAUSE, Ui.COLOR_TEXT_PRIMARY);
            LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 16), Ui.dp(ctx, 16));
            iLp.rightMargin = Ui.dp(ctx, 7);
            btn.addView(iv, iLp);

            TextView tv = new TextView(ctx);
            tv.setTypeface(Ui.FONT_MEDIUM);
            Ui.setTextSizeU(tv, 13.5f);
            tv.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_PRIMARY));
            tv.setDuplicateParentStateEnabled(true);
            tv.setSingleLine(true);
            btn.addView(tv);

            outGlyph[0] = iv;
            outLbl[0] = tv;

            btn.setOnFocusChangeListener((v, hasFocus) -> {
                Ui.animateFocusScale(v, hasFocus, 1.04f);
                if (hasFocus) Ui.playClick(v, prefs);
                iv.setTint(hasFocus ? Ui.COLOR_TEXT_ON_LIGHT : Ui.COLOR_TEXT_PRIMARY);
            });
            btn.setOnClickListener(v -> action.run());
            return btn;
        }

        @Override
        public boolean dispatchKeyEvent(KeyEvent event) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                int code = event.getKeyCode();
                if (code == KeyEvent.KEYCODE_DPAD_UP) {
                    if (currentLyrics.found && currentLyrics.synced && !lastLyricsKey.isEmpty()) {
                        nudgeSyncOffset(+250);
                    } else {
                        lyricsView.nudgeManualScroll(-1);
                    }
                    return true;
                }
                if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
                    if (currentLyrics.found && currentLyrics.synced && !lastLyricsKey.isEmpty()) {
                        nudgeSyncOffset(-250);
                    } else {
                        lyricsView.nudgeManualScroll(+1);
                    }
                    return true;
                }
                if (code == KeyEvent.KEYCODE_0 || code == KeyEvent.KEYCODE_NUMPAD_0) {
                    if (currentLyrics.found && currentLyrics.synced && !lastLyricsKey.isEmpty()) {
                        prefs.setTrackLyricOffsetMs(lastLyricsKey, 0);
                        lyricsView.setTrackOffsetMs(0, true);
                        Ui.playClick(this, prefs);
                        return true;
                    }
                }
                if (code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) {
                    AirAudioService.seekByMs(10_000L);
                    return true;
                }
                if (code == KeyEvent.KEYCODE_MEDIA_REWIND) {
                    AirAudioService.seekByMs(-10_000L);
                    return true;
                }
            }
            return super.dispatchKeyEvent(event);
        }

        private boolean resetTrackSyncOffset() {
            if (currentLyrics.found && currentLyrics.synced && !lastLyricsKey.isEmpty()) {
                prefs.setTrackLyricOffsetMs(lastLyricsKey, 0);
                lyricsView.setTrackOffsetMs(0, true);
                Ui.playClick(this, prefs);
                Toast.makeText(getContext(), I18n.t("Синхрон текста сброшен (0.0с)", "Lyrics sync reset (0.0s)"),
                        Toast.LENGTH_SHORT).show();
                return true;
            }
            return false;
        }

        private void nudgeSyncOffset(int deltaMs) {
            int next = Math.max(-15_000, Math.min(15_000, prefs.getTrackLyricOffsetMs(lastLyricsKey) + deltaMs));
            prefs.setTrackLyricOffsetMs(lastLyricsKey, next);
            lyricsView.setTrackOffsetMs(next, true);
            Ui.playClick(this, prefs);
        }

        private void updateBottomHint(boolean syncedLyrics) {
            if (syncedLyrics) {
                bottomHint.setText(I18n.t(
                        "▲ ▼ синхрон текста (±0.25с)  ·  0 сброс  ·  EQ эквалайзер  ·  Долгий ⏮/⏭ ±10с  ·  Назад свернуть",
                        "▲ ▼ sync lyrics (±0.25s)  ·  0 reset  ·  EQ equalizer  ·  Hold ⏮/⏭ ±10s  ·  Back minimize"));
            } else {
                bottomHint.setText(I18n.t(
                        "▲ ▼ прокрутка текста  ·  EQ эквалайзер  ·  Долгий ⏮/⏭ перемотка 10с  ·  Назад свернуть",
                        "▲ ▼ scroll lyrics  ·  EQ equalizer  ·  Hold ⏮/⏭ seek 10s  ·  Back minimize"));
            }
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            MediaControlHub.get().addListener(mediaListener);
            tickRunning = true;
            meshBackdrop.setRunning(true);
            main.post(progressTicker);
        }

        @Override
        protected void onDetachedFromWindow() {
            tickRunning = false;
            main.removeCallbacks(progressTicker);
            meshBackdrop.setRunning(false);
            spectrumView.setPlaying(false);
            coverStage.release();
            MediaControlHub.get().removeListener(mediaListener);
            super.onDetachedFromWindow();
        }

        private void bindState(MediaControlHub.TrackState st) {
            refreshEqUi();
            if (st == null || !st.active) {
                sourceBadge.setText(I18n.t("AirTV Музыка", "AirTV Music"));
                titleView.setText(I18n.t("Музыка не воспроизводится", "Nothing playing"));
                artistView.setText("");
                coverStage.setMedia(null, "", Ui.COLOR_ACCENT, false);
                meshBackdrop.setArtwork(null);
                spectrumView.setPlaying(false);
                likeBtn.setVisibility(View.GONE);
                lyricsView.setModeAmbient(I18n.t("Включите Яндекс Музыку или ТВ-Радио", "Start Yandex Music or TV Radio"));
                return;
            }

            sourceBadge.setText(!st.sourceName.isEmpty() ? st.sourceName : I18n.t("Сейчас играет", "Now playing"));
            titleView.setText(st.title);
            artistView.setText(st.artist);
            spectrumView.setPlaying(st.playing);
            lyricsView.setPlaying(st.playing);

            int accent = meshBackdrop.setArtwork(st.artwork);
            spectrumView.setAccentColor(accent);
            coverStage.setMedia(st.artwork, st.videoUri, accent, st.playing);

            boolean playFocused = playBtn.isFocused();
            playGlyph.setIcon(st.playing ? Ui.GlyphView.ICON_PAUSE : Ui.GlyphView.ICON_PLAY,
                    playFocused ? Ui.COLOR_TEXT_ON_LIGHT : Ui.COLOR_TEXT_PRIMARY);
            playLabel.setText(st.playing ? I18n.t("Пауза", "Pause") : I18n.t("Играть", "Play"));

            likeBtn.setVisibility(st.canLike ? View.VISIBLE : View.GONE);
            if (st.canLike) {
                boolean lf = likeBtn.isFocused();
                likeGlyph.setIcon(st.liked ? Ui.GlyphView.ICON_HEART_FILLED : Ui.GlyphView.ICON_HEART,
                        lf ? Ui.COLOR_TEXT_ON_LIGHT : (st.liked ? 0xFFF43F5E : Ui.COLOR_TEXT_PRIMARY));
            }

            boolean isRadio = AirAudioService.isRadioMode() || !st.canLike && AirAudioService.getDurationMs() == 0L;
            liveRadioBadge.setVisibility(isRadio ? View.VISIBLE : View.GONE);
            progressRow.setVisibility(isRadio ? View.GONE : View.VISIBLE);

            if (isRadio) {
                lastLyricsKey = "";
                currentLyrics = LyricsService.LyricsData.NONE;
                updateBottomHint(false);
                lyricsView.setModeAmbient(st.title + (st.artist.isEmpty() ? "" : "  ·  " + st.artist));
            } else {
                String trackId = AirAudioService.getCurrentTrackId();
                String realTitle = !AirAudioService.getCurrentTrackTitle().isEmpty()
                        ? AirAudioService.getCurrentTrackTitle() : st.title;
                String realArtist = !AirAudioService.getCurrentTrackArtist().isEmpty()
                        ? AirAudioService.getCurrentTrackArtist()
                        : (AirAudioService.isBufferingNow() ? "" : st.artist);

                // Never trigger a bogus search while buffering has no trackId or artist yet
                if (trackId.isEmpty() && AirAudioService.isBufferingNow()) {
                    return;
                }

                String key = LyricsService.cacheKey(trackId, realTitle, realArtist);
                if (!key.equals(lastLyricsKey)) {
                    lastLyricsKey = key;
                    currentLyrics = LyricsService.LyricsData.NONE;
                    lyricsLoading = true;
                    updateBottomHint(false);
                    lyricsView.setLoading(true);
                    final String reqKey = key;
                    LyricsService.fetchAsync(prefs, realTitle, realArtist,
                            AirAudioService.getDurationMs(), trackId,
                            (resKey, data) -> {
                                if (!reqKey.equals(lastLyricsKey)) return;
                                lyricsLoading = false;
                                currentLyrics = data;
                                updateBottomHint(data.found && data.synced);
                                if (data.found) {
                                    lyricsView.setLyrics(data, prefs.getTrackLyricOffsetMs(reqKey));
                                } else {
                                    lyricsView.setModeAmbient(I18n.t(
                                            "Текст для этого трека не найден",
                                            "No lyrics found for this track"));
                                }
                            });
                }
            }
            updateProgressAndLyrics();
        }

        private void updateProgressAndLyrics() {
            String pat = prefs.isClock24h() ? "HH:mm" : "h:mm a";
            cornerClock.setText(new SimpleDateFormat(pat, I18n.locale()).format(new Date()));

            long pos = AirAudioService.getPositionMs();
            long dur = AirAudioService.getDurationMs();
            if (dur > 0) {
                elapsedView.setText(formatMs(pos));
                durationView.setText(formatMs(dur));
                int trackW = progressTrack.getWidth();
                if (trackW > 0) {
                    float frac = Math.max(0f, Math.min(1f, (float) pos / dur));
                    LayoutParams flp = (LayoutParams) progressFill.getLayoutParams();
                    int nw = Math.max(Ui.dp(getContext(), 4), Math.round(trackW * frac));
                    if (flp.width != nw) {
                        flp.width = nw;
                        progressFill.setLayoutParams(flp);
                    }
                }
            }
            if (currentLyrics.found && currentLyrics.synced && !lyricsLoading) {
                lyricsView.updatePlaybackPosition(pos, dur);
            } else {
                lyricsView.invalidate();
            }
        }

        private static String formatMs(long ms) {
            long sec = Math.max(0L, ms / 1000L);
            return String.format(Locale.US, "%d:%02d", sec / 60L, sec % 60L);
        }
    }

    /**
     * Living cover-art color mesh backdrop: 3 slowly orbiting radial color clouds on pitch obsidian.
     */
    private static final class CoverMeshBackdropView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int[] stops3 = new int[3];
        private final float[] pos3 = {0f, 0.52f, 1f};

        private float c1R = 24, c1G = 148, c1B = 112;
        private float c2R = 45, c2G = 72, c2B = 160;
        private float c3R = 165, c3G = 105, c3B = 55;

        private float t1R = 24, t1G = 148, t1B = 112;
        private float t2R = 45, t2G = 72, t2B = 160;
        private float t3R = 165, t3G = 105, t3B = 55;

        private final long startMs = SystemClock.uptimeMillis();
        private boolean running;
        private final Runnable ticker = new Runnable() {
            @Override
            public void run() {
                if (!running) return;
                invalidate();
                postDelayed(this, 42L);
            }
        };

        CoverMeshBackdropView(Context ctx) {
            super(ctx);
            setWillNotDraw(false);
        }

        void setRunning(boolean r) {
            running = r;
            removeCallbacks(ticker);
            if (r) post(ticker);
        }

        int setArtwork(Bitmap bmp) {
            if (bmp == null || bmp.isRecycled()) {
                int acc = Ui.COLOR_ACCENT;
                t1R = Color.red(acc); t1G = Color.green(acc); t1B = Color.blue(acc);
                t2R = 48; t2G = 72; t2B = 168;
                t3R = 140; t3G = 96; t3B = 52;
                return acc;
            }
            try {
                Bitmap tiny = Bitmap.createScaledBitmap(bmp, 8, 8, true);
                int[] px = new int[64];
                tiny.getPixels(px, 0, 8, 0, 0, 8, 8);
                tiny.recycle();
                int best1 = pickVibrant(px, 0, 22);
                int best2 = pickVibrant(px, 22, 44);
                int best3 = pickVibrant(px, 44, 64);
                t1R = Color.red(best1); t1G = Color.green(best1); t1B = Color.blue(best1);
                t2R = Color.red(best2); t2G = Color.green(best2); t2B = Color.blue(best2);
                t3R = Color.red(best3); t3G = Color.green(best3); t3B = Color.blue(best3);
                return best1;
            } catch (Throwable ignored) {
                return Ui.COLOR_ACCENT;
            }
        }

        private static int pickVibrant(int[] px, int from, int to) {
            int best = Ui.COLOR_ACCENT;
            int bestScore = -1;
            for (int i = from; i < to && i < px.length; i++) {
                int r = (px[i] >>> 16) & 0xFF;
                int g = (px[i] >>> 8) & 0xFF;
                int b = px[i] & 0xFF;
                int max = Math.max(r, Math.max(g, b));
                int min = Math.min(r, Math.min(g, b));
                if (max < 35) continue;
                int sat = max - min;
                int score = sat * 2 + (max < 230 ? 40 : 0);
                if (score > bestScore) {
                    bestScore = score;
                    best = Color.rgb(r, g, b);
                }
            }
            return best;
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;

            c1R += (t1R - c1R) * 0.08f; c1G += (t1G - c1G) * 0.08f; c1B += (t1B - c1B) * 0.08f;
            c2R += (t2R - c2R) * 0.08f; c2G += (t2G - c2G) * 0.08f; c2B += (t2B - c2B) * 0.08f;
            c3R += (t3R - c3R) * 0.08f; c3G += (t3G - c3G) * 0.08f; c3B += (t3B - c3B) * 0.08f;

            c.drawColor(0xFF06070B);
            float t = (SystemClock.uptimeMillis() - startMs) * 0.00045f;

            drawCloud(c, w * (0.24f + 0.08f * (float) Math.sin(t)),
                    h * (0.34f + 0.09f * (float) Math.cos(t * 0.8f)),
                    w * 0.62f, (int) c1R, (int) c1G, (int) c1B, 96);
            drawCloud(c, w * (0.76f + 0.07f * (float) Math.cos(t * 0.9f)),
                    h * (0.64f + 0.08f * (float) Math.sin(t * 1.1f)),
                    w * 0.58f, (int) c2R, (int) c2G, (int) c2B, 82);
            drawCloud(c, w * (0.50f + 0.10f * (float) Math.sin(t * 0.65f + 2f)),
                    h * (0.18f + 0.06f * (float) Math.cos(t * 0.7f)),
                    w * 0.46f, (int) c3R, (int) c3G, (int) c3B, 56);
        }

        private void drawCloud(Canvas c, float cx, float cy, float rad, int r, int g, int b, int peakA) {
            paint.setColor(0xFFFFFFFF);
            stops3[0] = Color.argb(peakA, clamp(r), clamp(g), clamp(b));
            stops3[1] = Color.argb(peakA / 3, clamp(r), clamp(g), clamp(b));
            stops3[2] = 0x00000000;
            paint.setShader(new RadialGradient(cx, cy, rad, stops3, pos3, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, getWidth(), getHeight(), paint);
        }

        private static int clamp(int v) { return Math.max(0, Math.min(255, v)); }
    }

    /**
     * Studio-grade Cover Media Stage:
     * - Soft colored ambient under-glow behind the rounded studio frame
     * - 400x400 ARGB_8888 sharp album art with subtle top glass bevel & diagonal studio sheen
     * - Hardware-accelerated muted looping Yandex Music animated video cover ("Canvas" / backgroundVideoUri)
     *   center-cropped cleanly with smooth crossfade and zero memory leaks on 1 GB RAM TVs
     */
    private static final class CoverMediaStage extends FrameLayout implements TextureView.SurfaceTextureListener {
        private final CoverGlowView glowView;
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
            setClipChildren(false);
            setClipToPadding(false);

            int glowPad = Ui.dp(ctx, 6);
            final float radius = Ui.dpf(ctx, 18);

            // Outer ambient under-glow
            glowView = new CoverGlowView(ctx);
            addView(glowView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            // Rounded studio frame clipping both HD cover & looping video canvas identically
            FrameLayout mediaFrame = new FrameLayout(ctx);
            mediaFrame.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
                }
            });
            mediaFrame.setClipToOutline(true);
            mediaFrame.setElevation(Ui.dpf(ctx, 12));
            LayoutParams mfLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT);
            mfLp.setMargins(glowPad, glowPad, glowPad, glowPad);
            addView(mediaFrame, mfLp);

            coverView = new LargeCoverView(ctx);
            mediaFrame.addView(coverView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            videoView = new TextureView(ctx);
            videoView.setAlpha(0f);
            videoView.setVisibility(View.GONE);
            videoView.setSurfaceTextureListener(this);
            mediaFrame.addView(videoView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

            // Top glass specular bevel & crisp border rim rendered above both static art & video canvas
            CoverRimOverlay rimOverlay = new CoverRimOverlay(ctx, radius);
            mediaFrame.addView(rimOverlay, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        }

        void setMedia(Bitmap bmp, String videoUri, int accent, boolean playing) {
            glowView.setGlowColor(accent);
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
                    if (playing && !videoPlayer.isPlaying()) {
                        videoPlayer.start();
                    } else if (!playing && videoPlayer.isPlaying()) {
                        videoPlayer.pause();
                    }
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
                mp.setOnVideoSizeChangedListener((p, width, height) -> {
                    if (p != videoPlayer) return;
                    videoW = width;
                    videoH = height;
                    applyCenterCropTransform();
                });
                mp.setOnInfoListener((p, what, extra) -> {
                    if (p == videoPlayer && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                        videoView.animate().cancel();
                        videoView.animate().alpha(1f).setDuration(420).setInterpolator(Ui.CINEMA_EASE).start();
                    }
                    return false;
                });
                mp.setOnPreparedListener(p -> {
                    if (p != videoPlayer || !targetUri.equals(currentVideoUri)) {
                        try { p.release(); } catch (Throwable ignored) {}
                        return;
                    }
                    videoPrepared = true;
                    p.setVolume(0f, 0f);
                    p.setLooping(true);
                    videoW = p.getVideoWidth();
                    videoH = p.getVideoHeight();
                    applyCenterCropTransform();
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
            MediaPlayer mp = videoPlayer;
            videoPlayer = null;
            if (mp != null) {
                try { mp.setSurface(null); } catch (Throwable ignored) {}
                try { mp.reset(); } catch (Throwable ignored) {}
                try { mp.release(); } catch (Throwable ignored) {}
            }
        }

        private void applyCenterCropTransform() {
            float vw = videoView.getWidth();
            float vh = videoView.getHeight();
            if (vw <= 0 || vh <= 0 || videoW <= 0 || videoH <= 0) return;
            float vidAspect = (float) videoW / (float) videoH;
            float viewAspect = vw / vh;
            float sx = 1f, sy = 1f;
            if (vidAspect > viewAspect) {
                sx = vidAspect / viewAspect;
            } else {
                sy = viewAspect / vidAspect;
            }
            Matrix m = new Matrix();
            m.setScale(sx, sy, vw * 0.5f, vh * 0.5f);
            videoView.setTransform(m);
        }

        @Override
        public void onSurfaceTextureAvailable(SurfaceTexture surface, int width, int height) {
            surfaceReady = true;
            if (videoSurface != null) {
                try { videoSurface.release(); } catch (Throwable ignored) {}
            }
            videoSurface = new Surface(surface);
            if (!currentVideoUri.isEmpty()) startVideoPlayer();
        }

        @Override
        public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int width, int height) {
            applyCenterCropTransform();
        }

        @Override
        public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) {
            surfaceReady = false;
            stopVideoPlayer();
            if (videoSurface != null) {
                try { videoSurface.release(); } catch (Throwable ignored) {}
                videoSurface = null;
            }
            return true;
        }

        @Override
        public void onSurfaceTextureUpdated(SurfaceTexture surface) {}
    }

    private static final class CoverGlowView extends View {
        private int glowColor = Ui.COLOR_ACCENT;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        CoverGlowView(Context ctx) {
            super(ctx);
            setWillNotDraw(false);
        }

        void setGlowColor(int color) {
            this.glowColor = color;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            paint.setShader(new RadialGradient(w * 0.5f, h * 0.55f, w * 0.55f,
                    Color.argb(105, Color.red(glowColor), Color.green(glowColor), Color.blue(glowColor)),
                    0x00000000, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
        }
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
                paint.setShader(null);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xFFFFFFFF);
                c.drawBitmap(artwork, src, dst, paint);

                // Subtle bottom studio depth shadow for crisp framing
                paint.setShader(new LinearGradient(0, h * 0.72f, 0, h,
                        0x00000000, 0x38000000, Shader.TileMode.CLAMP));
                c.drawRect(dst, paint);
                paint.setShader(null);
            } else {
                paint.setStyle(Paint.Style.FILL);
                paint.setShader(new LinearGradient(0, 0, w, h, 0xFF1C212D, 0xFF0E1017, Shader.TileMode.CLAMP));
                c.drawRect(dst, paint);
                paint.setShader(null);
                float cx = w * 0.5f, cy = h * 0.5f, s = w * 0.36f;
                paint.setColor(0xAAFFFFFF);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Ui.dpf(getContext(), 4f));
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

    private static final class CoverRimOverlay extends View {
        private final float radius;
        private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rimRect = new RectF();

        CoverRimOverlay(Context ctx, float radius) {
            super(ctx);
            this.radius = radius;
            setWillNotDraw(false);
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(Math.max(1.2f, Ui.dpf(ctx, 1.2f)));
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;

            // Delicate top-left diagonal Apple TV studio glass specular sheen
            sheenPaint.setShader(new LinearGradient(0, 0, w * 0.72f, h * 0.52f,
                    new int[]{0x2CFFFFFF, 0x0BFFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.38f, 1f}, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h * 0.58f, sheenPaint);
            sheenPaint.setShader(null);

            // Top-lit frosted glass border bevel
            float inset = rimPaint.getStrokeWidth() * 0.5f;
            rimRect.set(inset, inset, w - inset, h - inset);
            rimPaint.setShader(new LinearGradient(0, 0, 0, h,
                    0x58FFFFFF, 0x16FFFFFF, Shader.TileMode.CLAMP));
            c.drawRoundRect(rimRect, radius, radius, rimPaint);
            rimPaint.setShader(null);
        }
    }

    /**
     * Slender 28-bar vertical Cinema Spectrum Equalizer:
     * - Crisp vertical columns with natural frequency envelope (sub-bass -> mids -> highs)
     * - Dynamically shaped by the active 5-band hardware EQ preset
     * - Floating peak-hold caps with smooth gravity falloff, 0% CPU when paused or closed
     */
    private static final class SpectrumEqualizerView extends View {
        private static final int BARS = 28;
        private static final float[][] PRESET_CURVE = {
                {0.82f, 0.90f, 0.94f, 0.88f, 0.78f}, // Flat
                {1.28f, 1.12f, 0.78f, 0.84f, 0.90f}, // Bass
                {0.58f, 0.88f, 1.24f, 1.12f, 0.80f}, // Vocal
                {0.44f, 0.64f, 0.96f, 0.84f, 0.56f}, // Night
                {1.20f, 0.96f, 0.72f, 1.04f, 1.20f}, // Club
                {1.08f, 0.86f, 0.70f, 1.08f, 1.22f}  // Rock
        };

        private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint peakPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF barRect = new RectF();
        private final float[] levels = new float[BARS];
        private final float[] peaks = new float[BARS];
        private int accentColor = Ui.COLOR_ACCENT;
        private int eqPreset = Prefs.EQ_FLAT;
        private boolean playing;
        private final long t0 = SystemClock.uptimeMillis();
        private final Runnable tick = new Runnable() {
            @Override
            public void run() {
                if (!playing) return;
                invalidate();
                postDelayed(this, 36L);
            }
        };

        SpectrumEqualizerView(Context ctx) {
            super(ctx);
            setWillNotDraw(false);
        }

        void setPlaying(boolean play) {
            if (this.playing != play) {
                this.playing = play;
                removeCallbacks(tick);
                if (play) post(tick);
                invalidate();
            }
        }

        void setAccentColor(int color) {
            this.accentColor = color;
            invalidate();
        }

        void setEqPreset(int preset) {
            this.eqPreset = (preset < 0 || preset >= PRESET_CURVE.length) ? 0 : preset;
            invalidate();
        }

        private float curveGainForBar(int barIdx) {
            float[] c = PRESET_CURVE[eqPreset];
            float pos = ((float) barIdx / (BARS - 1)) * 4f;
            int i0 = Math.max(0, Math.min(4, (int) Math.floor(pos)));
            int i1 = Math.max(0, Math.min(4, i0 + 1));
            float frac = pos - i0;
            return c[i0] + (c[i1] - c[i0]) * frac;
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;

            float t = (SystemClock.uptimeMillis() - t0) * 0.0056f;
            float slotW = w / BARS;
            float bw = Math.min(Ui.dpf(getContext(), 4.2f), slotW * 0.48f);
            float padX = (slotW - bw) * 0.5f;
            float rad = bw * 0.48f;
            float capH = Ui.dpf(getContext(), 2.0f);
            float minBarH = Ui.dpf(getContext(), 3.2f);
            float usableH = Math.max(minBarH, h - capH - Ui.dpf(getContext(), 3f));

            int r = Color.red(accentColor), g = Color.green(accentColor), b = Color.blue(accentColor);
            // Brighten very dark cover accents slightly so bars remain luminous on obsidian mesh
            int maxCh = Math.max(r, Math.max(g, b));
            if (maxCh < 120) {
                float boost = 140f / Math.max(30f, maxCh);
                r = Math.min(255, Math.round(r * boost));
                g = Math.min(255, Math.round(g * boost));
                b = Math.min(255, Math.round(b * boost));
            }
            int baseCol = Color.argb(230, r, g, b);
            barPaint.setShader(new LinearGradient(0, h, 0, 0, baseCol, 0xF5FFFFFF, Shader.TileMode.CLAMP));

            for (int i = 0; i < BARS; i++) {
                float target;
                if (playing) {
                    // Distinct per-band harmonic peaks so adjacent bars visibly dance at varied heights
                    float w1 = (float) Math.sin(t * (1.15f + (i % 7) * 0.24f) + i * 1.13f);
                    float w2 = (float) Math.cos(t * (2.05f + ((i * 3) % 5) * 0.27f) - i * 0.87f);
                    float pulse = 0.5f + 0.5f * (float) Math.sin(t * 1.85f - i * 0.22f);
                    float energy = Math.abs(w1 * 0.56f + w2 * 0.44f);
                    float shaped = 0.08f + 0.78f * (energy * energy * 0.55f + energy * 0.45f) * (0.45f + 0.55f * pulse);
                    target = Math.min(0.98f, Math.max(0.08f, shaped * curveGainForBar(i)));
                } else {
                    target = 0.08f * curveGainForBar(i);
                }

                levels[i] += (target - levels[i]) * (playing ? 0.34f : 0.20f);
                if (levels[i] >= peaks[i]) {
                    peaks[i] = levels[i];
                } else {
                    peaks[i] = Math.max(levels[i], peaks[i] - 0.018f);
                }

                float x = i * slotW + padX;
                float bh = Math.max(minBarH, usableH * levels[i]);
                float top = h - bh;
                barRect.set(x, top, x + bw, h);
                c.drawRoundRect(barRect, rad, rad, barPaint);

                if (playing && peaks[i] > 0.16f) {
                    float py = Math.max(0f, h - usableH * peaks[i] - capH - Ui.dpf(getContext(), 2f));
                    peakPaint.setColor(0xD8FFFFFF);
                    barRect.set(x, py, x + bw, py + capH);
                    c.drawRoundRect(barRect, capH * 0.5f, capH * 0.5f, peakPaint);
                }
            }
            barPaint.setShader(null);
        }
    }

    /**
     * Studio-precision 60 FPS time-synced karaoke lyrics canvas:
     * - Official Yandex Music LRC + duration-verified LRCLIB + Enhanced LRC (<mm:ss.xx>) word timings
     * - Direct audio-clock lock with Android TV latency compensation + live per-track & global sync calibration
     * - Breathing 3-dot instrumental pulse before intro & during musical breaks + ambient clock fallback
     */
    private static final class SyncedLyricsView extends View {
        private static final long AUDIO_PIPELINE_LEAD_MS = 80L;

        private final Prefs prefs;
        private final TextPaint activePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint activeBasePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint dimPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint badgePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint clockPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint subPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint hudBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint hudTextPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF hudRect = new RectF();

        private LyricsService.LyricsData data = LyricsService.LyricsData.NONE;
        private final List<StaticLayout> activeLayouts = new ArrayList<>();
        private final List<StaticLayout> activeBaseLayouts = new ArrayList<>();
        private final List<StaticLayout> dimLayouts = new ArrayList<>();
        private final List<Float> lineTops = new ArrayList<>();
        private int lastLayoutW = -1;

        private int activeIdx = 0;
        private float scrollY = 0f;
        private float targetScrollY = 0f;
        private long anchorPosMs = 0L;
        private long anchorUptimeMs = 0L;
        private long trackDurationMs = 0L;
        private int trackOffsetMs = 0;
        private long syncHudUntilMs = 0L;
        private boolean playing;
        private boolean manualMode;
        private long manualUntilMs;
        private boolean loading;
        private String ambientSubtitle = "";
        private final long startMs = SystemClock.uptimeMillis();

        SyncedLyricsView(Context ctx, Prefs prefs) {
            super(ctx);
            this.prefs = prefs;
            setWillNotDraw(false);

            float activeSize = Ui.dpf(ctx, 21.5f);
            activePaint.setTypeface(Ui.FONT_MEDIUM);
            activePaint.setTextSize(activeSize);
            activePaint.setColor(0xFFFFFFFF);

            activeBasePaint.setTypeface(Ui.FONT_MEDIUM);
            activeBasePaint.setTextSize(activeSize);
            activeBasePaint.setColor(0xFFFFFFFF);

            dimPaint.setTypeface(Ui.FONT_MEDIUM);
            dimPaint.setTextSize(Ui.dpf(ctx, 18.2f));
            dimPaint.setColor(0xFFFFFFFF);

            badgePaint.setTypeface(Ui.FONT_MEDIUM);
            badgePaint.setTextSize(Ui.dpf(ctx, 11f));
            badgePaint.setTextAlign(Paint.Align.RIGHT);

            clockPaint.setTypeface(Ui.FONT_THIN);
            clockPaint.setTextSize(Ui.dpf(ctx, 84f));
            clockPaint.setColor(0xEBFFFFFF);
            clockPaint.setTextAlign(Paint.Align.CENTER);
            clockPaint.setFontFeatureSettings("tnum");

            subPaint.setTypeface(Ui.FONT_REGULAR);
            subPaint.setTextSize(Ui.dpf(ctx, 14f));
            subPaint.setColor(0x88FFFFFF);
            subPaint.setTextAlign(Paint.Align.CENTER);

            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeWidth(Ui.dpf(ctx, 1.2f));

            hudBgPaint.setStyle(Paint.Style.FILL);
            hudBgPaint.setColor(0xD810131A);

            hudTextPaint.setTypeface(Ui.FONT_MEDIUM);
            hudTextPaint.setTextSize(Ui.dpf(ctx, 12.2f));
            hudTextPaint.setColor(0xFFFFFFFF);
            hudTextPaint.setTextAlign(Paint.Align.RIGHT);
        }

        void setPlaying(boolean isPlaying) {
            this.playing = isPlaying;
            if (isPlaying) {
                anchorPosMs = AirAudioService.getPositionMs();
                anchorUptimeMs = SystemClock.uptimeMillis();
                postInvalidateOnAnimation();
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
            this.manualMode = false;
            this.lastLayoutW = -1;
            rebuildLayouts(getWidth());
            invalidate();
        }

        void setTrackOffsetMs(int offsetMs, boolean showHud) {
            this.trackOffsetMs = offsetMs;
            if (showHud) {
                this.syncHudUntilMs = SystemClock.uptimeMillis() + 2600L;
            }
            if (data.found && data.synced) {
                int idx = data.findActiveIndex(computeEffectivePosMs(AirAudioService.getPositionMs()));
                this.activeIdx = Math.max(0, idx);
                recomputeTargetScroll();
            }
            postInvalidateOnAnimation();
        }

        void updatePlaybackPosition(long posMs, long durMs) {
            if (posMs != anchorPosMs || !playing) {
                this.anchorPosMs = posMs;
                this.anchorUptimeMs = SystemClock.uptimeMillis();
            }
            this.trackDurationMs = durMs;
            if (!data.found || !data.synced) return;
            if (manualMode && SystemClock.uptimeMillis() > manualUntilMs) {
                manualMode = false;
            }
            int idx = data.findActiveIndex(computeEffectivePosMs(posMs));
            int clamped = Math.max(0, idx);
            if (!manualMode && clamped != activeIdx) {
                activeIdx = clamped;
                recomputeTargetScroll();
            }
            invalidate();
        }

        void nudgeManualScroll(int dir) {
            if (!data.found || data.lines.isEmpty()) return;
            manualMode = true;
            manualUntilMs = SystemClock.uptimeMillis() + 6000L;
            activeIdx = Math.max(0, Math.min(data.lines.size() - 1, activeIdx + dir));
            recomputeTargetScroll();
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
                    if (effectivePosMs < wt.startMs) {
                        return (float) wt.charStart / (float) totalChars;
                    }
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

            int availW = Math.max(80, w - Ui.dp(getContext(), 20));
            float gap = Ui.dpf(getContext(), 16);
            float y = 0f;
            for (LyricsService.LyricLine ln : data.lines) {
                StaticLayout al = StaticLayout.Builder.obtain(ln.text, 0, ln.text.length(), activePaint, availW)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                        .setLineSpacing(Ui.dpf(getContext(), 3), 1f)
                        .build();
                StaticLayout abl = StaticLayout.Builder.obtain(ln.text, 0, ln.text.length(), activeBasePaint, availW)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                        .setLineSpacing(Ui.dpf(getContext(), 3), 1f)
                        .build();
                StaticLayout dl = StaticLayout.Builder.obtain(ln.text, 0, ln.text.length(), dimPaint, availW)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                        .setLineSpacing(Ui.dpf(getContext(), 3), 1f)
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
                subPaint.setColor(0x99FFFFFF);
                c.drawText(I18n.t("Ищем синхронный текст…", "Fetching synced lyrics…"),
                        w * 0.5f, h * 0.5f, subPaint);
                return;
            }

            if (!data.found || activeLayouts.isEmpty()) {
                drawAmbientClockStage(c, w, h);
                return;
            }

            // Audio-locked 60 FPS clock: reads live MediaPlayer position + sub-frame interpolation (0 drift!)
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
            if (playing && data.synced && !manualMode) {
                int clamped = Math.max(0, trueActiveIdx);
                if (clamped != activeIdx) {
                    activeIdx = clamped;
                    recomputeTargetScroll();
                }
            }

            // Smooth exponential glide toward active line
            boolean animating = false;
            float diff = targetScrollY - scrollY;
            if (Math.abs(diff) > 0.6f) {
                scrollY += diff * 0.24f;
                animating = true;
            } else {
                scrollY = targetScrollY;
            }

            float padLeft = Ui.dpf(getContext(), 8);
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

                if (i == activeIdx && data.synced && !manualMode) {
                    LyricsService.LyricLine ln = data.lines.get(i);
                    float progress = computeLineProgress(ln, i, effectivePosMs);

                    int baseAlpha = Math.max(0, Math.min(255, Math.round(115f * edgeFade)));
                    int litAlpha = Math.max(0, Math.min(255, Math.round(255f * edgeFade)));

                    c.save();
                    c.translate(padLeft, y);

                    // 1. Draw unsung active line base in soft translucent silver
                    activeBasePaint.setAlpha(baseAlpha);
                    activeBaseLayouts.get(i).draw(c);

                    // 2. Sweep pure white illuminated karaoke light left-to-right across each wrapped sub-line
                    int subCount = layout.getLineCount();
                    float totalW = 0f;
                    for (int r = 0; r < subCount; r++) totalW += Math.max(1f, layout.getLineWidth(r));
                    float litBudget = totalW * progress;
                    float accW = 0f;

                    for (int r = 0; r < subCount; r++) {
                        float subW = Math.max(1f, layout.getLineWidth(r));
                        float subLit = Math.max(0f, Math.min(subW + feather, litBudget - accW));
                        if (subLit > 0.5f) {
                            int topY = layout.getLineTop(r);
                            int botY = layout.getLineBottom(r);
                            c.save();
                            c.clipRect(0, topY, Math.min(w, subW + feather), botY);
                            activePaint.setColor(0xFFFFFFFF);
                            if (subLit >= subW + feather * 0.5f) {
                                activePaint.setShader(null);
                                activePaint.setAlpha(litAlpha);
                            } else {
                                float gStart = Math.max(0f, subLit - feather);
                                float gEnd = Math.max(gStart + 1f, subLit + feather * 0.5f);
                                activePaint.setAlpha(255);
                                activePaint.setShader(new LinearGradient(
                                        gStart, 0, gEnd, 0,
                                        (litAlpha << 24) | 0xFFFFFF, 0x00FFFFFF,
                                        Shader.TileMode.CLAMP));
                            }
                            layout.draw(c);
                            activePaint.setShader(null);
                            c.restore();
                        }
                        accW += subW;
                    }
                    c.restore();

                    if (playing && progress < 1f) animating = true;
                    // Apple Music breathing 3-dot pulse during intro or instrumental breaks
                    if (inGap) {
                        float dotY = (trueActiveIdx < 0)
                                ? (y - Ui.dpf(getContext(), 22))
                                : (bottom + Ui.dpf(getContext(), 10));
                        if (dotY > Ui.dpf(getContext(), 10) && dotY < h - Ui.dpf(getContext(), 24)) {
                            float phase = (now % 1800L) / 1800f;
                            for (int d = 0; d < 3; d++) {
                                float p = 0.35f + 0.65f * (float) Math.max(0.0,
                                        Math.sin((phase * 2.0 * Math.PI) - d * 0.9));
                                activePaint.setShader(null);
                                activePaint.setColor(0xFFFFFFFF);
                                activePaint.setAlpha(Math.round(215 * p * edgeFade));
                                c.drawCircle(padLeft + Ui.dpf(getContext(), 5 + d * 14), dotY,
                                        Ui.dpf(getContext(), 3.2f + p * 0.9f), activePaint);
                            }
                        }
                        animating = true;
                    }
                } else {
                    int dist = Math.abs(i - activeIdx);
                    float baseAlpha = !data.synced
                            ? (dist == 0 ? 0.96f : (dist <= 2 ? 0.62f : 0.36f))
                            : (dist == 0 ? 1.0f : (dist == 1 ? 0.42f : (dist == 2 ? 0.24f : 0.14f)));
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

            // Quiet bottom-right sync badge (+ subtle offset tag if calibrated)
            if (data.synced) {
                badgePaint.setColor((0xB8 << 24) | (Ui.COLOR_ACCENT & 0x00FFFFFF));
                String kind = data.wordSynced ? I18n.t("Пословный · ", "Word-sync · ") : I18n.t("Синхрон · ", "Synced · ");
                int totalUserOff = trackOffsetMs + prefs.getLyricGlobalOffsetMs();
                String offTag = totalUserOff != 0
                        ? String.format(Locale.US, " (%+.2fс)", totalUserOff / 1000.0)
                        : "";
                c.drawText("● " + kind + data.source + offTag,
                        w - Ui.dpf(getContext(), 4), h - Ui.dpf(getContext(), 6), badgePaint);
            } else {
                badgePaint.setColor(0x55FFFFFF);
                c.drawText(I18n.t("Текст · ", "Lyrics · ") + data.source,
                        w - Ui.dpf(getContext(), 4), h - Ui.dpf(getContext(), 6), badgePaint);
            }

            // Live transient Sync Nudge HUD pill when adjusting ▲ ▼
            if (now < syncHudUntilMs && data.synced) {
                String hud = I18n.t("Синхрон: ", "Sync: ") + Prefs.formatSyncOffsetMs(trackOffsetMs);
                float tw = hudTextPaint.measureText(hud);
                float padH = Ui.dpf(getContext(), 12);
                float pillH = Ui.dpf(getContext(), 28);
                float right = w - Ui.dpf(getContext(), 4);
                float bot = h - Ui.dpf(getContext(), 26);
                hudRect.set(right - tw - padH * 2f, bot - pillH, right, bot);
                c.drawRoundRect(hudRect, pillH * 0.5f, pillH * 0.5f, hudBgPaint);
                c.drawText(hud, right - padH, bot - Ui.dpf(getContext(), 9.5f), hudTextPaint);
                animating = true;
            }

            if (animating || (playing && data.synced)) {
                postInvalidateOnAnimation();
            }
        }

        private void drawAmbientClockStage(Canvas c, int w, int h) {
            float cx = w * 0.5f;
            float cy = h * 0.47f;
            float t = (SystemClock.uptimeMillis() - startMs) * 0.0012f;

            // Subtle breathing ambient rings behind the clock
            int acc = Ui.COLOR_ACCENT;
            for (int i = 0; i < 3; i++) {
                float phase = (t * 0.35f + i * 0.33f) % 1f;
                float r = Ui.dpf(getContext(), 76) + phase * Ui.dpf(getContext(), 96);
                int alpha = Math.round((1f - phase) * 34f);
                ringPaint.setColor(Color.argb(alpha, Color.red(acc), Color.green(acc), Color.blue(acc)));
                c.drawCircle(cx, cy, r, ringPaint);
            }

            String pat = prefs.isClock24h() ? "HH:mm" : "h:mm a";
            String nowTime = new SimpleDateFormat(pat, I18n.locale()).format(new Date());
            String dateStr = new SimpleDateFormat("EEEE, d MMMM", I18n.locale()).format(new Date());
            if (!dateStr.isEmpty()) {
                dateStr = dateStr.substring(0, 1).toUpperCase(I18n.locale()) + dateStr.substring(1);
            }
            c.drawText(nowTime, cx, cy + Ui.dpf(getContext(), 22), clockPaint);
            subPaint.setColor(0xA6FFFFFF);
            c.drawText(dateStr, cx, cy + Ui.dpf(getContext(), 54), subPaint);
            if (!ambientSubtitle.isEmpty()) {
                subPaint.setColor(0x66FFFFFF);
                c.drawText(ambientSubtitle, cx, cy + Ui.dpf(getContext(), 82), subPaint);
            }
        }
    }
}
