package com.airtv.launcher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.audiofx.Equalizer;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Ultra-lightweight pure-Java foreground audio engine for native Yandex Music
 * ("My Wave", Liked tracks, Playlists, Search) and HTTPS TV Radio streams.
 * - Zero WebView, ~6 MB active RAM, 0% CPU & fully stopped when idle
 * - Respects Android AudioFocus (auto-pauses cleanly when YouTube / KinoPoisk / any video starts)
 * - Registers a native MediaSession for TV remote media keys & Bluetooth headphones
 */
public final class AirAudioService extends Service {

    private static final String CHANNEL_ID = "airtv_audio_channel";
    private static final int NOTIF_ID = 4101;

    private static final int MODE_NONE = 0;
    private static final int MODE_WAVE = 1;
    private static final int MODE_LIST = 2;
    private static final int MODE_RADIO = 3;

    private static volatile AirAudioService runningInstance;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "airtv-audio-io");
        t.setDaemon(true);
        return t;
    });
    private final AtomicInteger playSeq = new AtomicInteger(0);

    private Prefs prefs;
    private AudioManager audioManager;
    private AudioFocusRequest focusRequest;
    private MediaSession mediaSession;
    private MediaPlayer player;
    private Equalizer equalizer;

    private int mode = MODE_NONE;
    private String sourceLabel = "";
    private String waveBatchId = "";
    private boolean fetchingMoreWave;

    private final List<YandexMusicApi.TrackItem> queue = new ArrayList<>();
    private final Set<String> likedIds = Collections.synchronizedSet(new HashSet<>());
    private int queueIndex = -1;
    private int radioIndex = -1;
    private List<YandexMusicApi.RadioStation> radioList = new ArrayList<>();

    private YandexMusicApi.TrackItem currentTrack;
    private YandexMusicApi.RadioStation currentRadio;
    private Bitmap currentArt;
    private boolean isPlaying;
    private boolean isBuffering;
    private boolean resumedAfterFocusLoss;

    private final AudioManager.OnAudioFocusChangeListener focusListener = change -> {
        if (change == AudioManager.AUDIOFOCUS_LOSS) {
            resumedAfterFocusLoss = false;
            pauseInternal();
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            resumedAfterFocusLoss = isPlaying;
            pauseInternal();
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            MediaPlayer mp = player;
            if (mp != null) {
                try { mp.setVolume(0.25f, 0.25f); } catch (Exception ignored) {}
            }
        } else if (change == AudioManager.AUDIOFOCUS_GAIN) {
            MediaPlayer mp = player;
            if (mp != null) {
                try { mp.setVolume(1.0f, 1.0f); } catch (Exception ignored) {}
            }
            if (resumedAfterFocusLoss) {
                resumedAfterFocusLoss = false;
                resumeInternal();
            }
        }
    };

    // --- Public Static Controller API ---

    public static boolean isActive() {
        AirAudioService s = runningInstance;
        return s != null && s.mode != MODE_NONE;
    }

    public static boolean isRadioMode() {
        AirAudioService s = runningInstance;
        return s != null && s.mode == MODE_RADIO;
    }

    public static String getCurrentTrackId() {
        AirAudioService s = runningInstance;
        return (s != null && s.currentTrack != null) ? s.currentTrack.id : "";
    }

    public static String getCurrentTrackTitle() {
        AirAudioService s = runningInstance;
        return (s != null && s.currentTrack != null) ? s.currentTrack.title : "";
    }

    public static String getCurrentTrackArtist() {
        AirAudioService s = runningInstance;
        return (s != null && s.currentTrack != null) ? s.currentTrack.artist : "";
    }

    public static boolean isBufferingNow() {
        AirAudioService s = runningInstance;
        return s != null && s.isBuffering;
    }

    public static long getPositionMs() {
        AirAudioService s = runningInstance;
        if (s == null || s.mode == MODE_RADIO || s.isBuffering) return 0L;
        MediaPlayer mp = s.player;
        if (mp == null) return 0L;
        try {
            return Math.max(0L, mp.getCurrentPosition());
        } catch (Exception e) {
            return 0L;
        }
    }

    public static long getDurationMs() {
        AirAudioService s = runningInstance;
        if (s == null || s.mode == MODE_RADIO) return 0L;
        if (s.currentTrack != null && s.currentTrack.durationMs > 0) {
            return s.currentTrack.durationMs;
        }
        MediaPlayer mp = s.player;
        if (mp == null || s.isBuffering) return 0L;
        try {
            int d = mp.getDuration();
            return d > 0 ? d : 0L;
        } catch (Exception e) {
            return 0L;
        }
    }

    public static void seekByMs(long deltaMs) {
        AirAudioService s = runningInstance;
        if (s == null || s.mode == MODE_RADIO) return;
        s.main.post(() -> {
            MediaPlayer mp = s.player;
            if (mp == null || s.isBuffering) return;
            try {
                int dur = mp.getDuration();
                if (dur <= 0) return;
                int target = (int) Math.max(0L, Math.min(dur - 500L, mp.getCurrentPosition() + deltaMs));
                mp.seekTo(target);
            } catch (Exception ignored) {}
        });
    }

    public static void playYandexWave(Context ctx) {
        sendCmd(ctx, "wave", null, null, null, 0);
    }

    public static void playYandexLikes(Context ctx) {
        sendCmd(ctx, "likes", null, null, null, 0);
    }

    public static void playYandexPlaylist(Context ctx, String ownerUid, String kind, String title) {
        sendCmd(ctx, "playlist", ownerUid, kind, title, 0);
    }

    public static void playYandexTrackList(Context ctx, String title, List<YandexMusicApi.TrackItem> tracks, int startIndex) {
        pendingListTitle = title;
        pendingListTracks = tracks != null ? new ArrayList<>(tracks) : new ArrayList<>();
        sendCmd(ctx, "list", null, null, title, startIndex);
    }

    public static void playRadioStation(Context ctx, int index) {
        sendCmd(ctx, "radio", null, null, null, index);
    }

    public static void togglePlayPause(Context ctx) {
        AirAudioService s = runningInstance;
        if (s != null) s.main.post(s::toggleInternal);
    }

    public static void skipNext(Context ctx) {
        AirAudioService s = runningInstance;
        if (s != null) s.main.post(s::nextInternal);
    }

    public static void skipPrevious(Context ctx) {
        AirAudioService s = runningInstance;
        if (s != null) s.main.post(s::prevInternal);
    }

    public static void toggleLikeCurrent(Context ctx) {
        AirAudioService s = runningInstance;
        if (s != null) s.main.post(s::toggleLikeInternal);
    }

    public static void applyEqualizerPreset(Context ctx, int preset) {
        int clamped = Math.abs(preset) % Prefs.EQ_COUNT;
        if (ctx != null) new Prefs(ctx).setEqPreset(clamped);
        AirAudioService s = runningInstance;
        if (s != null) {
            s.main.post(() -> s.applyEqLive(clamped));
        }
    }

    public static void stopPlayback(Context ctx) {
        AirAudioService s = runningInstance;
        if (s != null) {
            s.main.post(s::stopAndShutdown);
        } else {
            MediaControlHub.get().clearInternalState();
        }
    }

    private static volatile String pendingListTitle = "";
    private static volatile List<YandexMusicApi.TrackItem> pendingListTracks = Collections.emptyList();

    private static void sendCmd(Context ctx, String action, String a, String b, String c, int idx) {
        Context app = ctx.getApplicationContext();
        Intent i = new Intent(app, AirAudioService.class);
        i.putExtra("cmd", action);
        if (a != null) i.putExtra("a", a);
        if (b != null) i.putExtra("b", b);
        if (c != null) i.putExtra("c", c);
        i.putExtra("idx", idx);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                app.startForegroundService(i);
            } else {
                app.startService(i);
            }
        } catch (Exception e) {
            try { app.startService(i); } catch (Exception ignored) {}
        }
    }

    // --- Service Lifecycle ---

    @Override
    public void onCreate() {
        super.onCreate();
        runningInstance = this;
        prefs = new Prefs(this);
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        createNotifChannel();
        initMediaSession();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        promoteForeground(I18n.t("AirTV Музыка", "AirTV Music"), I18n.t("Загрузка...", "Loading..."));
        if (intent == null) return START_NOT_STICKY;
        String cmd = intent.getStringExtra("cmd");
        if (cmd == null) return START_NOT_STICKY;

        if ("wave".equals(cmd)) {
            startWave();
        } else if ("likes".equals(cmd)) {
            startLikes();
        } else if ("playlist".equals(cmd)) {
            startPlaylist(intent.getStringExtra("a"), intent.getStringExtra("b"), intent.getStringExtra("c"));
        } else if ("list".equals(cmd)) {
            startCustomTrackList(pendingListTitle, pendingListTracks, intent.getIntExtra("idx", 0));
        } else if ("radio".equals(cmd)) {
            startRadio(intent.getIntExtra("idx", 0));
        }
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        runningInstance = null;
        releasePlayer();
        abandonFocus();
        if (mediaSession != null) {
            try {
                mediaSession.setActive(false);
                mediaSession.release();
            } catch (Exception ignored) {}
            mediaSession = null;
        }
        io.shutdownNow();
        MediaControlHub.get().clearInternalState();
        super.onDestroy();
    }

    private void initMediaSession() {
        mediaSession = new MediaSession(this, "AirTvMusic");
        mediaSession.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { resumeInternal(); }
            @Override public void onPause() { pauseInternal(); }
            @Override public void onSkipToNext() { nextInternal(); }
            @Override public void onSkipToPrevious() { prevInternal(); }
            @Override public void onStop() { stopAndShutdown(); }
        });
        mediaSession.setActive(true);
    }

    // --- Playback Modes ---

    private void startWave() {
        String token = prefs.getYandexToken();
        if (token.isEmpty()) {
            toast(I18n.t("Сначала подключите Яндекс Музыку через QR", "Connect Yandex Music via QR first"));
            stopAndShutdown();
            return;
        }
        final int seq = playSeq.incrementAndGet();
        mode = MODE_WAVE;
        sourceLabel = I18n.t("Яндекс Музыка · Моя волна", "Yandex Music · My Wave");
        currentRadio = null;
        isBuffering = true;
        publishState(I18n.t("Запускаем Мою волну...", "Starting My Wave..."), sourceLabel);

        io.execute(() -> {
            if (likedIds.isEmpty() && !prefs.getYandexUid().isEmpty()) {
                YandexMusicApi.LikedResult lr = YandexMusicApi.fetchLikedTracks(token, prefs.getYandexUid(), 1);
                likedIds.addAll(lr.likedIds);
            }
            YandexMusicApi.WaveBatch batch = YandexMusicApi.fetchWaveTracks(token, "");
            if (seq != playSeq.get()) return;
            if (batch.tracks.isEmpty()) {
                main.post(() -> {
                    toast(I18n.t("Не удалось загрузить Мою волну — проверьте токен и сеть",
                            "Could not load My Wave — check token and network"));
                    stopAndShutdown();
                });
                return;
            }
            YandexMusicApi.sendWaveFeedback(token, batch.batchId, "radioStarted", null);
            main.post(() -> {
                if (seq != playSeq.get()) return;
                waveBatchId = batch.batchId;
                queue.clear();
                queue.addAll(batch.tracks);
                queueIndex = 0;
                playCurrentYandexTrack();
            });
        });
    }

    private void startLikes() {
        String token = prefs.getYandexToken();
        String uid = prefs.getYandexUid();
        if (token.isEmpty() || uid.isEmpty()) {
            toast(I18n.t("Сначала подключите Яндекс Музыку через QR", "Connect Yandex Music via QR first"));
            stopAndShutdown();
            return;
        }
        final int seq = playSeq.incrementAndGet();
        mode = MODE_LIST;
        sourceLabel = I18n.t("Яндекс Музыка · Мне нравится", "Yandex Music · Liked");
        currentRadio = null;
        isBuffering = true;
        publishState(I18n.t("Загружаем «Мне нравится»...", "Loading Liked tracks..."), sourceLabel);

        io.execute(() -> {
            YandexMusicApi.LikedResult lr = YandexMusicApi.fetchLikedTracks(token, uid, 60);
            if (seq != playSeq.get()) return;
            likedIds.clear();
            likedIds.addAll(lr.likedIds);
            if (lr.tracks.isEmpty()) {
                main.post(() -> {
                    toast(I18n.t("Список «Мне нравится» пуст или недоступен", "Liked tracks empty or unavailable"));
                    stopAndShutdown();
                });
                return;
            }
            main.post(() -> {
                if (seq != playSeq.get()) return;
                queue.clear();
                queue.addAll(lr.tracks);
                queueIndex = 0;
                playCurrentYandexTrack();
            });
        });
    }

    private void startPlaylist(String ownerUid, String kind, String title) {
        String token = prefs.getYandexToken();
        if (token.isEmpty()) {
            stopAndShutdown();
            return;
        }
        final int seq = playSeq.incrementAndGet();
        mode = MODE_LIST;
        sourceLabel = I18n.t("Яндекс Музыка · ", "Yandex Music · ") + (title != null ? title : "");
        currentRadio = null;
        isBuffering = true;
        publishState(title != null ? title : I18n.t("Плейлист...", "Playlist..."), sourceLabel);

        io.execute(() -> {
            List<YandexMusicApi.TrackItem> tracks = YandexMusicApi.fetchPlaylistTracks(token, ownerUid, kind);
            if (seq != playSeq.get()) return;
            if (tracks.isEmpty()) {
                main.post(() -> {
                    toast(I18n.t("В плейлисте нет доступных треков", "No playable tracks in playlist"));
                    stopAndShutdown();
                });
                return;
            }
            main.post(() -> {
                if (seq != playSeq.get()) return;
                queue.clear();
                queue.addAll(tracks);
                queueIndex = 0;
                playCurrentYandexTrack();
            });
        });
    }

    private void startCustomTrackList(String title, List<YandexMusicApi.TrackItem> tracks, int startIdx) {
        if (tracks == null || tracks.isEmpty()) {
            stopAndShutdown();
            return;
        }
        playSeq.incrementAndGet();
        mode = MODE_LIST;
        sourceLabel = I18n.t("Яндекс Музыка · ", "Yandex Music · ") + (title != null ? title : "");
        currentRadio = null;
        queue.clear();
        queue.addAll(tracks);
        queueIndex = Math.max(0, Math.min(startIdx, queue.size() - 1));
        playCurrentYandexTrack();
    }

    private void startRadio(int idx) {
        radioList = YandexMusicApi.getAllRadioStations(prefs);
        if (radioList.isEmpty()) {
            stopAndShutdown();
            return;
        }
        radioIndex = ((idx % radioList.size()) + radioList.size()) % radioList.size();
        YandexMusicApi.RadioStation st = radioList.get(radioIndex);
        final int seq = playSeq.incrementAndGet();
        mode = MODE_RADIO;
        currentTrack = null;
        currentArt = null;
        currentRadio = st;
        sourceLabel = I18n.t("ТВ-Радио · ", "TV Radio · ") + st.genre;
        isBuffering = true;
        isPlaying = false;
        publishState(st.name, st.genre);
        streamAudioUrl(seq, st.url, st.name, st.genre);
    }

    private void playCurrentYandexTrack() {
        if (queueIndex < 0 || queueIndex >= queue.size()) {
            stopAndShutdown();
            return;
        }
        final YandexMusicApi.TrackItem tr = queue.get(queueIndex);
        final String token = prefs.getYandexToken();
        final int seq = playSeq.incrementAndGet();

        currentTrack = tr;
        currentRadio = null;
        currentArt = null;
        isBuffering = true;
        isPlaying = false;
        publishState(tr.title, tr.artist);

        if (mode == MODE_WAVE && queueIndex >= queue.size() - 2 && !fetchingMoreWave) {
            prefetchNextWaveBatch(token, tr.fullId());
        }

        io.execute(() -> {
            String streamUrl = YandexMusicApi.resolveStreamUrl(token, tr.id);
            if (seq != playSeq.get()) return;
            if (streamUrl == null || streamUrl.isEmpty()) {
                main.post(() -> {
                    if (seq != playSeq.get()) return;
                    toast(I18n.t("Трек недоступен (нужен Яндекс Плюс) — пропускаем",
                            "Track unavailable (Yandex Plus required) — skipping"));
                    if (queueIndex + 1 < queue.size()) {
                        queueIndex++;
                        playCurrentYandexTrack();
                    } else {
                        stopAndShutdown();
                    }
                });
                return;
            }

            if (mode == MODE_WAVE) {
                YandexMusicApi.sendWaveFeedback(token, waveBatchId, "trackStarted", tr.fullId());
            }

            main.post(() -> {
                if (seq == playSeq.get()) {
                    streamAudioUrl(seq, streamUrl, tr.title, tr.artist);
                }
            });

            if (!tr.coverUri.isEmpty()) {
                Bitmap bmp = YandexMusicApi.downloadCoverBitmap(tr.coverUri, 400);
                if (bmp != null && seq == playSeq.get()) {
                    main.post(() -> {
                        if (seq == playSeq.get()) {
                            currentArt = bmp;
                            publishState(tr.title, tr.artist);
                        }
                    });
                }
            }
        });
    }

    private void prefetchNextWaveBatch(String token, String lastFullId) {
        fetchingMoreWave = true;
        io.execute(() -> {
            try {
                YandexMusicApi.WaveBatch next = YandexMusicApi.fetchWaveTracks(token, lastFullId);
                if (!next.tracks.isEmpty()) {
                    main.post(() -> {
                        if (mode == MODE_WAVE) {
                            if (!next.batchId.isEmpty()) waveBatchId = next.batchId;
                            queue.addAll(next.tracks);
                        }
                    });
                }
            } finally {
                fetchingMoreWave = false;
            }
        });
    }

    private void streamAudioUrl(int seq, String url, String title, String subtitle) {
        releasePlayer();
        if (!requestFocus()) {
            toast(I18n.t("Аудиофокус занят другим приложением", "Audio focus unavailable"));
        }

        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            mp.setDataSource(url);
            mp.setOnPreparedListener(p -> {
                if (seq != playSeq.get()) {
                    try { p.release(); } catch (Exception ignored) {}
                    return;
                }
                isBuffering = false;
                isPlaying = true;
                try { attachEqualizer(p.getAudioSessionId(), prefs.getEqPreset()); } catch (Throwable ignored) {}
                try { p.start(); } catch (Exception ignored) {}
                publishState(title, subtitle);
            });
            mp.setOnCompletionListener(p -> {
                if (seq != playSeq.get()) return;
                if (mode == MODE_WAVE && currentTrack != null) {
                    final String fid = currentTrack.fullId();
                    final String bid = waveBatchId;
                    final String tok = prefs.getYandexToken();
                    io.execute(() -> YandexMusicApi.sendWaveFeedback(tok, bid, "trackFinished", fid));
                }
                if (mode == MODE_WAVE || mode == MODE_LIST) {
                    nextInternal();
                } else if (mode == MODE_RADIO) {
                    startRadio(radioIndex);
                }
            });
            mp.setOnErrorListener((p, what, extra) -> {
                if (seq != playSeq.get()) return true;
                isBuffering = false;
                isPlaying = false;
                toast(I18n.t("Ошибка воспроизведения потока", "Audio stream error"));
                if ((mode == MODE_WAVE || mode == MODE_LIST) && queueIndex + 1 < queue.size()) {
                    queueIndex++;
                    playCurrentYandexTrack();
                } else {
                    publishState(title, subtitle);
                }
                return true;
            });
            player = mp;
            mp.prepareAsync();
        } catch (Exception e) {
            isBuffering = false;
            isPlaying = false;
            toast(I18n.t("Не удалось запустить поток", "Could not start audio stream"));
            publishState(title, subtitle);
        }
    }

    // --- Transport Controls ---

    private void toggleInternal() {
        if (isPlaying) {
            pauseInternal();
        } else {
            resumeInternal();
        }
    }

    private void pauseInternal() {
        MediaPlayer mp = player;
        if (mp != null) {
            try {
                if (mp.isPlaying()) mp.pause();
            } catch (Exception ignored) {}
        }
        isPlaying = false;
        isBuffering = false;
        refreshPublishedState();
    }

    private void resumeInternal() {
        MediaPlayer mp = player;
        if (mp != null && !isBuffering) {
            requestFocus();
            try {
                mp.start();
                isPlaying = true;
                refreshPublishedState();
                return;
            } catch (Exception ignored) {}
        }
        if (mode == MODE_RADIO && radioIndex >= 0) {
            startRadio(radioIndex);
        } else if ((mode == MODE_WAVE || mode == MODE_LIST) && queueIndex >= 0) {
            playCurrentYandexTrack();
        }
    }

    private void nextInternal() {
        if (mode == MODE_RADIO) {
            startRadio(radioIndex + 1);
            return;
        }
        if (mode == MODE_WAVE && currentTrack != null) {
            final String fid = currentTrack.fullId();
            final String bid = waveBatchId;
            final String tok = prefs.getYandexToken();
            io.execute(() -> YandexMusicApi.sendWaveFeedback(tok, bid, "skip", fid));
        }
        if (queue.isEmpty()) return;
        if (queueIndex + 1 < queue.size()) {
            queueIndex++;
            playCurrentYandexTrack();
        } else if (mode == MODE_WAVE) {
            startWave();
        } else {
            queueIndex = 0;
            playCurrentYandexTrack();
        }
    }

    private void prevInternal() {
        if (mode == MODE_RADIO) {
            startRadio(radioIndex - 1);
            return;
        }
        if (queue.isEmpty()) return;
        MediaPlayer mp = player;
        if (mp != null) {
            try {
                if (mp.getCurrentPosition() > 5000) {
                    mp.seekTo(0);
                    return;
                }
            } catch (Exception ignored) {}
        }
        queueIndex = Math.max(0, queueIndex - 1);
        playCurrentYandexTrack();
    }

    private void toggleLikeInternal() {
        if (currentTrack == null || (mode != MODE_WAVE && mode != MODE_LIST)) return;
        final String tid = currentTrack.id;
        final String token = prefs.getYandexToken();
        final String uid = prefs.getYandexUid();
        if (token.isEmpty() || uid.isEmpty()) return;

        final boolean wantLike = !likedIds.contains(tid);
        if (wantLike) likedIds.add(tid); else likedIds.remove(tid);
        refreshPublishedState();

        io.execute(() -> {
            boolean ok = YandexMusicApi.setTrackLiked(token, uid, tid, wantLike);
            main.post(() -> {
                if (!ok) {
                    if (wantLike) likedIds.remove(tid); else likedIds.add(tid);
                    refreshPublishedState();
                } else {
                    toast(wantLike
                            ? I18n.t("Добавлено в «Мне нравится»", "Added to Liked tracks")
                            : I18n.t("Удалено из «Мне нравится»", "Removed from Liked tracks"));
                }
            });
        });
    }

    private void stopAndShutdown() {
        playSeq.incrementAndGet();
        mode = MODE_NONE;
        currentTrack = null;
        currentRadio = null;
        currentArt = null;
        isPlaying = false;
        isBuffering = false;
        releasePlayer();
        abandonFocus();
        MediaControlHub.get().clearInternalState();
        try { stopForeground(STOP_FOREGROUND_REMOVE); } catch (Exception ignored) {}
        stopSelf();
    }

    // --- State Publishing & System Plumbing ---

    private void refreshPublishedState() {
        if (currentTrack != null) {
            publishState(currentTrack.title, currentTrack.artist);
        } else if (currentRadio != null) {
            publishState(currentRadio.name, currentRadio.genre);
        }
    }

    private void publishState(String title, String artist) {
        boolean canLike = currentTrack != null && (mode == MODE_WAVE || mode == MODE_LIST);
        boolean liked = canLike && likedIds.contains(currentTrack.id);
        String displayArtist = isBuffering
                ? I18n.t("Буферизация...", "Buffering...")
                : (artist != null ? artist : "");

        String videoUri = currentTrack != null ? currentTrack.videoUri : "";
        MediaControlHub.TrackState st = new MediaControlHub.TrackState(
                true, isPlaying || isBuffering, title, displayArtist,
                getPackageName(), currentArt, true, canLike, liked, sourceLabel, videoUri);
        MediaControlHub.get().setInternalState(st);

        updateMediaSession(title, displayArtist);
        promoteForeground(title, displayArtist);
    }

    private void updateMediaSession(String title, String artist) {
        if (mediaSession == null) return;
        try {
            long actions = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                    | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT
                    | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_STOP;
            int pb = isBuffering ? PlaybackState.STATE_BUFFERING
                    : (isPlaying ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED);
            mediaSession.setPlaybackState(new PlaybackState.Builder()
                    .setActions(actions)
                    .setState(pb, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                    .build());
            MediaMetadata.Builder mb = new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, artist);
            if (currentArt != null && !currentArt.isRecycled()) {
                mb.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, currentArt);
            }
            mediaSession.setMetadata(mb.build());
        } catch (Exception ignored) {}
    }

    private static final int[][] EQ_CURVES_MB = {
            {0, 0, 0, 0, 0},             // Flat (bypass)
            {560, 380, 60, 110, 180},    // Bass Boost
            {-180, 120, 440, 360, 140},  // Vocal
            {-400, -140, 260, 160, -120},// Night
            {480, 260, -80, 260, 440},   // Club
            {360, 120, -120, 280, 420}   // Rock
    };

    private void applyEqLive(int preset) {
        MediaPlayer mp = player;
        if (mp == null) return;
        try {
            if (equalizer == null) {
                attachEqualizer(mp.getAudioSessionId(), preset);
            } else {
                applyEqBands(equalizer, preset);
            }
        } catch (Throwable ignored) {}
    }

    private void attachEqualizer(int sessionId, int preset) {
        releaseEqualizer();
        if (sessionId <= 0) return;
        try {
            Equalizer eq = new Equalizer(0, sessionId);
            applyEqBands(eq, preset);
            equalizer = eq;
        } catch (Throwable ignored) {
            equalizer = null;
        }
    }

    private void applyEqBands(Equalizer eq, int preset) {
        if (eq == null) return;
        int p = (preset < 0 || preset >= EQ_CURVES_MB.length) ? 0 : preset;
        try {
            short bands = eq.getNumberOfBands();
            if (bands <= 0) return;
            short[] range = eq.getBandLevelRange();
            short minLv = (range != null && range.length >= 2) ? range[0] : -1500;
            short maxLv = (range != null && range.length >= 2) ? range[1] : 1500;
            if (p == Prefs.EQ_FLAT) {
                for (short b = 0; b < bands; b++) {
                    eq.setBandLevel(b, (short) 0);
                }
                eq.setEnabled(false);
                return;
            }
            int[] curve = EQ_CURVES_MB[p];
            eq.setEnabled(true);
            for (short b = 0; b < bands; b++) {
                float pos = bands > 1 ? ((float) b / (bands - 1)) * 4f : 2f;
                int i0 = Math.max(0, Math.min(4, (int) Math.floor(pos)));
                int i1 = Math.max(0, Math.min(4, i0 + 1));
                float frac = pos - i0;
                int mb = Math.round(curve[i0] + (curve[i1] - curve[i0]) * frac);
                short clamped = (short) Math.max(minLv, Math.min(maxLv, mb));
                eq.setBandLevel(b, clamped);
            }
        } catch (Throwable ignored) {}
    }

    private void releaseEqualizer() {
        Equalizer eq = equalizer;
        equalizer = null;
        if (eq != null) {
            try { eq.setEnabled(false); } catch (Throwable ignored) {}
            try { eq.release(); } catch (Throwable ignored) {}
        }
    }

    private void releasePlayer() {
        releaseEqualizer();
        MediaPlayer mp = player;
        player = null;
        if (mp != null) {
            try { mp.reset(); } catch (Exception ignored) {}
            try { mp.release(); } catch (Exception ignored) {}
        }
    }

    private boolean requestFocus() {
        if (audioManager == null) return true;
        try {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();
            focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener(focusListener, main)
                    .build();
            return audioManager.requestAudioFocus(focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        } catch (Exception e) {
            return true;
        }
    }

    private void abandonFocus() {
        if (audioManager != null && focusRequest != null) {
            try { audioManager.abandonAudioFocusRequest(focusRequest); } catch (Exception ignored) {}
            focusRequest = null;
        }
    }

    private void createNotifChannel() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(
                CHANNEL_ID, "AirTV Music", NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        ch.setSound(null, null);
        nm.createNotificationChannel(ch);
    }

    private void promoteForeground(String title, String text) {
        try {
            Intent openIntent = new Intent(this, MainActivity.class);
            openIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
            int piFlags = Build.VERSION.SDK_INT >= 23
                    ? PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT
                    : PendingIntent.FLAG_UPDATE_CURRENT;
            PendingIntent pi = PendingIntent.getActivity(this, 0, openIntent, piFlags);

            Notification notif = new Notification.Builder(this, CHANNEL_ID)
                    .setSmallIcon(R.drawable.app_icon)
                    .setContentTitle(title != null && !title.isEmpty() ? title : "AirTV Music")
                    .setContentText(text != null ? text : "")
                    .setContentIntent(pi)
                    .setOngoing(isPlaying || isBuffering)
                    .build();

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTIF_ID, notif);
            }
        } catch (Exception ignored) {}
    }

    private void toast(String msg) {
        main.post(() -> Toast.makeText(getApplicationContext(), msg, Toast.LENGTH_SHORT).show());
    }
}
