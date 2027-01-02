package com.airtv.launcher;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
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
    private final ExecutorService releaser = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "airtv-mp-release");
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
    private boolean fetchingMoreLikes;
    private final List<String> pendingLikedFullIds = new ArrayList<>();
    private int pendingLikedCursor = 0;

    private final List<YandexMusicApi.TrackItem> queue = new ArrayList<>();
    private final Set<String> likedIds = Collections.synchronizedSet(new HashSet<>());
    private final java.util.LinkedHashSet<String> recentWaveIds = new java.util.LinkedHashSet<>();
    private String lastWaveSeedFullId = "";
    private int queueIndex = -1;
    private int radioIndex = -1;
    private List<YandexMusicApi.RadioStation> radioList = new ArrayList<>();

    private YandexMusicApi.TrackItem currentTrack;
    private YandexMusicApi.RadioStation currentRadio;
    private Bitmap currentArt;
    private boolean isPlaying;
    private boolean isBuffering;
    private boolean resumedAfterFocusLoss;
    private boolean noisyReceiverRegistered;
    private int consecutiveErrors = 0;
    private boolean streamRetriedForCurrent = false;
    private long sleepDeadlineMs = 0L;

    private final BroadcastReceiver noisyReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent != null ? intent.getAction() : null)) {
                main.post(() -> {
                    if (isPlaying) {
                        pauseInternal();
                        toast(I18n.t("Наушники отключены — пауза", "Headphones disconnected — paused"));
                    }
                });
            }
        }
    };
    private final Runnable sleepCheckRunnable = new Runnable() {
        @Override
        public void run() {
            if (sleepDeadlineMs <= 0L) return;
            long left = sleepDeadlineMs - System.currentTimeMillis();
            if (left <= 0L) {
                sleepDeadlineMs = 0L;
                toast(I18n.t("Таймер сна завершил воспроизведение", "Sleep timer stopped playback"));
                stopAndShutdown();
            } else {
                main.postDelayed(this, Math.min(15_000L, left));
            }
        }
    };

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

    public static void seekToMs(long targetMs) {
        AirAudioService s = runningInstance;
        if (s == null || s.mode == MODE_RADIO) return;
        s.main.post(() -> {
            MediaPlayer mp = s.player;
            if (mp == null || s.isBuffering) return;
            try {
                int dur = mp.getDuration();
                if (dur <= 0) return;
                int target = (int) Math.max(0L, Math.min(dur - 500L, targetMs));
                mp.seekTo(target);
            } catch (Exception ignored) {}
        });
    }

    public static List<YandexMusicApi.TrackItem> getQueueSnapshot() {
        AirAudioService s = runningInstance;
        if (s == null || s.mode == MODE_RADIO) return Collections.emptyList();
        synchronized (s.queue) {
            return new ArrayList<>(s.queue);
        }
    }

    public static int getQueueIndex() {
        AirAudioService s = runningInstance;
        return (s != null && s.mode != MODE_RADIO) ? s.queueIndex : -1;
    }

    public static boolean isWaveMode() {
        AirAudioService s = runningInstance;
        return s != null && s.mode == MODE_WAVE;
    }

    public static boolean isLikesMode() {
        AirAudioService s = runningInstance;
        return s != null && s.mode == MODE_LIST && s.sourceLabel != null
                && (s.sourceLabel.contains("Мне нравится") || s.sourceLabel.contains("Liked"));
    }

    public static void playQueueIndex(Context ctx, int index) {
        AirAudioService s = runningInstance;
        if (s == null) return;
        s.main.post(() -> {
            synchronized (s.queue) {
                if (index < 0 || index >= s.queue.size()) return;
            }
            s.queueIndex = index;
            s.playCurrentYandexTrack();
        });
    }

    public static void dislikeCurrentAndSkip(Context ctx) {
        AirAudioService s = runningInstance;
        if (s != null) s.main.post(s::dislikeInternal);
    }

    public static boolean toggleShuffle(Context ctx) {
        Prefs p = new Prefs(ctx);
        boolean next = !p.isShuffle();
        p.setShuffle(next);
        AirAudioService s = runningInstance;
        if (s != null && next) {
            s.main.post(s::shuffleUpcomingInternal);
        }
        return next;
    }

    public static int cycleRepeatMode(Context ctx) {
        Prefs p = new Prefs(ctx);
        int next = (p.getRepeatMode() + 1) % 3;
        p.setRepeatMode(next);
        return next;
    }

    public static int getSleepTimerRemainingMin() {
        AirAudioService s = runningInstance;
        if (s == null || s.sleepDeadlineMs <= 0L) return 0;
        long left = s.sleepDeadlineMs - System.currentTimeMillis();
        return left > 0L ? (int) Math.ceil(left / 60_000.0) : 0;
    }

    public static int cycleSleepTimer(Context ctx) {
        AirAudioService s = runningInstance;
        if (s == null) return 0;
        int cur = getSleepTimerRemainingMin();
        int nextMin;
        if (cur <= 0) nextMin = 15;
        else if (cur <= 15) nextMin = 30;
        else if (cur <= 30) nextMin = 45;
        else if (cur <= 45) nextMin = 60;
        else nextMin = 0;
        s.main.post(() -> s.setSleepTimerInternal(nextMin));
        return nextMin;
    }

    public static void setSleepTimerMinutes(Context ctx, int minutes) {
        AirAudioService s = runningInstance;
        if (s == null) return;
        int clamped = Math.max(0, Math.min(180, minutes));
        s.main.post(() -> s.setSleepTimerInternal(clamped));
    }

    public static void applyWaveSettingsAndRestart(Context ctx, String mood, String diversity, String lang) {
        Prefs p = new Prefs(ctx);
        p.setWaveMood(mood);
        p.setWaveDiversity(diversity);
        p.setWaveLang(lang);
        String token = p.getYandexToken();
        if (token.isEmpty()) return;
        AirAudioService s = runningInstance;
        if (s != null) {
            s.io.execute(() -> {
                YandexMusicApi.applyWaveSettings(token, mood, diversity, lang);
                s.main.post(s::startWave);
            });
        } else {
            new Thread(() -> {
                YandexMusicApi.applyWaveSettings(token, mood, diversity, lang);
                playYandexWave(ctx);
            }, "airtv-wave-cfg").start();
        }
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

    /**
     * Inserts a track directly after the currently playing track without interrupting or wiping the queue.
     * If nothing is currently playing, starts playing the track immediately.
     */
    public static void insertPlayNext(Context ctx, YandexMusicApi.TrackItem track) {
        if (track == null) return;
        AirAudioService s = runningInstance;
        if (s != null && (s.mode == MODE_WAVE || s.mode == MODE_LIST)) {
            s.main.post(() -> {
                synchronized (s.queue) {
                    int pos = Math.max(0, Math.min(s.queue.size(), s.queueIndex + 1));
                    s.queue.add(pos, track);
                }
                s.refreshPublishedState();
                s.toast(I18n.t("Играет следующим: ", "Playing next: ") + track.title);
            });
        } else {
            List<YandexMusicApi.TrackItem> single = new ArrayList<>();
            single.add(track);
            playYandexTrackList(ctx, track.title, single, 0);
        }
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
        if (s != null) s.main.post(() -> s.nextInternal(false));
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

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    @Override
    public void onCreate() {
        super.onCreate();
        runningInstance = this;
        prefs = new Prefs(this);
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        createNotifChannel();
        initMediaSession();
        try {
            IntentFilter f = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(noisyReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(noisyReceiver, f);
            }
            noisyReceiverRegistered = true;
        } catch (Exception ignored) {}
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
        if (noisyReceiverRegistered) {
            try { unregisterReceiver(noisyReceiver); } catch (Exception ignored) {}
            noisyReceiverRegistered = false;
        }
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
        releaser.shutdownNow();
        MediaControlHub.get().clearInternalState();
        super.onDestroy();
    }

    private void initMediaSession() {
        mediaSession = new MediaSession(this, "AirTvMusic");
        mediaSession.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { resumeInternal(); }
            @Override public void onPause() { pauseInternal(); }
            @Override public void onSkipToNext() { nextInternal(false); }
            @Override public void onSkipToPrevious() { prevInternal(); }
            @Override public void onSeekTo(long pos) { seekToMs(pos); }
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
        consecutiveErrors = 0;
        clearPendingLikes();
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
            String seed = !lastWaveSeedFullId.isEmpty() ? lastWaveSeedFullId : prefs.getWaveLastTrack();
            YandexMusicApi.WaveBatch batch = YandexMusicApi.fetchWaveTracks(token, seed);
            List<YandexMusicApi.TrackItem> fresh = filterFreshWaveTracks(batch.tracks, false);
            if (fresh.isEmpty() && !batch.tracks.isEmpty()) {
                YandexMusicApi.TrackItem tail = batch.tracks.get(batch.tracks.size() - 1);
                YandexMusicApi.sendWaveFeedback(token, batch.batchId, "skip", tail.fullId(), 1.0);
                YandexMusicApi.WaveBatch batch2 = YandexMusicApi.fetchWaveTracks(token, tail.fullId());
                if (!batch2.tracks.isEmpty()) {
                    batch = batch2;
                    fresh = filterFreshWaveTracks(batch2.tracks, false);
                }
            }
            if (fresh.isEmpty()) fresh = batch.tracks;
            if (seq != playSeq.get()) return;
            if (fresh.isEmpty()) {
                main.post(() -> {
                    toast(I18n.t("Не удалось загрузить Мою волну — проверьте токен и сеть",
                            "Could not load My Wave — check token and network"));
                    stopAndShutdown();
                });
                return;
            }
            YandexMusicApi.sendWaveFeedback(token, batch.batchId, "radioStarted", null);
            final String bid = batch.batchId;
            final List<YandexMusicApi.TrackItem> startList = fresh;
            main.post(() -> {
                if (seq != playSeq.get()) return;
                waveBatchId = bid;
                synchronized (queue) {
                    queue.clear();
                    queue.addAll(startList);
                }
                queueIndex = 0;
                playCurrentYandexTrack();
            });
        });
    }

    private void clearPendingLikes() {
        synchronized (pendingLikedFullIds) {
            pendingLikedFullIds.clear();
            pendingLikedCursor = 0;
        }
        fetchingMoreLikes = false;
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
        consecutiveErrors = 0;
        clearPendingLikes();
        mode = MODE_LIST;
        sourceLabel = I18n.t("Яндекс Музыка · Мне нравится", "Yandex Music · Liked");
        currentRadio = null;
        isBuffering = true;
        publishState(I18n.t("Загружаем «Мне нравится»...", "Loading Liked tracks..."), sourceLabel);

        final boolean wantShuffle = prefs.isShuffle();
        io.execute(() -> {
            YandexMusicApi.LikedIdsResult idRes = YandexMusicApi.fetchAllLikedIds(token, uid);
            if (seq != playSeq.get()) return;
            likedIds.clear();
            likedIds.addAll(idRes.likedIds);

            List<String> allIds = new ArrayList<>(idRes.orderedFullIds);
            if (wantShuffle && allIds.size() > 1) {
                Collections.shuffle(allIds);
            }
            int firstBatch = Math.min(60, allIds.size());
            List<YandexMusicApi.TrackItem> tracks = firstBatch > 0
                    ? YandexMusicApi.fetchTracksByFullIds(token, allIds.subList(0, firstBatch))
                    : new ArrayList<>();
            if (seq != playSeq.get()) return;
            if (tracks.isEmpty()) {
                main.post(() -> {
                    toast(I18n.t("Список «Мне нравится» пуст или недоступен", "Liked tracks empty or unavailable"));
                    stopAndShutdown();
                });
                return;
            }
            synchronized (pendingLikedFullIds) {
                pendingLikedFullIds.clear();
                pendingLikedFullIds.addAll(allIds);
                pendingLikedCursor = firstBatch;
            }
            main.post(() -> {
                if (seq != playSeq.get()) return;
                synchronized (queue) {
                    queue.clear();
                    queue.addAll(tracks);
                }
                queueIndex = 0;
                playCurrentYandexTrack();
            });
        });
    }

    private void prefetchNextLikedBatch(String token) {
        final List<String> chunk;
        synchronized (pendingLikedFullIds) {
            if (fetchingMoreLikes || pendingLikedCursor >= pendingLikedFullIds.size()) return;
            int end = Math.min(pendingLikedFullIds.size(), pendingLikedCursor + 60);
            chunk = new ArrayList<>(pendingLikedFullIds.subList(pendingLikedCursor, end));
            pendingLikedCursor = end;
            fetchingMoreLikes = true;
        }
        io.execute(() -> {
            try {
                List<YandexMusicApi.TrackItem> more = YandexMusicApi.fetchTracksByFullIds(token, chunk);
                if (!more.isEmpty()) {
                    main.post(() -> {
                        if (mode == MODE_LIST && isLikesMode()) {
                            synchronized (queue) {
                                queue.addAll(more);
                            }
                            refreshPublishedState();
                        }
                    });
                }
            } finally {
                fetchingMoreLikes = false;
            }
        });
    }

    private void startPlaylist(String ownerUid, String kind, String title) {
        String token = prefs.getYandexToken();
        if (token.isEmpty()) {
            stopAndShutdown();
            return;
        }
        final int seq = playSeq.incrementAndGet();
        consecutiveErrors = 0;
        clearPendingLikes();
        mode = MODE_LIST;
        sourceLabel = I18n.t("Яндекс Музыка · ", "Yandex Music · ") + (title != null ? title : "");
        currentRadio = null;
        isBuffering = true;
        publishState(title != null ? title : I18n.t("Плейлист...", "Playlist..."), sourceLabel);

        final boolean wantShuffle = prefs.isShuffle();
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
            if (wantShuffle && tracks.size() > 1) {
                Collections.shuffle(tracks);
            }
            main.post(() -> {
                if (seq != playSeq.get()) return;
                synchronized (queue) {
                    queue.clear();
                    queue.addAll(tracks);
                }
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
        consecutiveErrors = 0;
        clearPendingLikes();
        mode = MODE_LIST;
        sourceLabel = I18n.t("Яндекс Музыка · ", "Yandex Music · ") + (title != null ? title : "");
        currentRadio = null;
        List<YandexMusicApi.TrackItem> copy = new ArrayList<>(tracks);
        int clampedIdx = Math.max(0, Math.min(startIdx, copy.size() - 1));
        if (prefs.isShuffle() && copy.size() > 1) {
            YandexMusicApi.TrackItem picked = copy.remove(clampedIdx);
            Collections.shuffle(copy);
            copy.add(0, picked);
            clampedIdx = 0;
        }
        synchronized (queue) {
            queue.clear();
            queue.addAll(copy);
        }
        queueIndex = clampedIdx;
        playCurrentYandexTrack();
    }

    private void startRadio(int idx) {
        clearPendingLikes();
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
        final YandexMusicApi.TrackItem tr;
        final String tailFullIdForPrefetch;
        final boolean needWavePrefetch;
        final boolean needLikesPrefetch;
        synchronized (queue) {
            // Keep long My Wave sessions memory-bounded by trimming old already-played tracks
            if (mode == MODE_WAVE && queueIndex > 25 && queue.size() > 45) {
                queue.subList(0, 15).clear();
                queueIndex -= 15;
            }
            if (queueIndex < 0 || queueIndex >= queue.size()) {
                stopAndShutdown();
                return;
            }
            tr = queue.get(queueIndex);
            needWavePrefetch = (mode == MODE_WAVE && queueIndex >= queue.size() - 3 && !fetchingMoreWave);
            tailFullIdForPrefetch = needWavePrefetch ? queue.get(queue.size() - 1).fullId() : "";
            needLikesPrefetch = (mode == MODE_LIST && isLikesMode() && queueIndex >= queue.size() - 6);
        }
        final String token = prefs.getYandexToken();
        final int seq = playSeq.incrementAndGet();

        currentTrack = tr;
        currentRadio = null;
        currentArt = null;
        isBuffering = true;
        isPlaying = false;
        streamRetriedForCurrent = false;
        if (mode == MODE_WAVE) {
            recordWavePlayed(tr);
        }
        publishState(tr.title, tr.artist);

        if (needWavePrefetch && !tailFullIdForPrefetch.isEmpty()) {
            prefetchNextWaveBatch(token, tailFullIdForPrefetch);
        } else if (needLikesPrefetch) {
            prefetchNextLikedBatch(token);
        }

        io.execute(() -> {
            String streamUrl = YandexMusicApi.resolveStreamUrl(token, tr.id, prefs.isAudioHighQuality());
            if (seq != playSeq.get()) return;
            if (streamUrl == null || streamUrl.isEmpty()) {
                main.post(() -> {
                    if (seq != playSeq.get()) return;
                    consecutiveErrors++;
                    if (consecutiveErrors >= 3) {
                        isBuffering = false;
                        isPlaying = false;
                        toast(I18n.t("Нет связи с Яндекс Музыкой — проверьте сеть или Плюс",
                                "Cannot reach Yandex Music — check network or Plus"));
                        publishState(tr.title, tr.artist);
                        return;
                    }
                    toast(I18n.t("Трек недоступен — пропускаем", "Track unavailable — skipping"));
                    boolean hasNext;
                    synchronized (queue) { hasNext = queueIndex + 1 < queue.size(); }
                    if (hasNext) {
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

    private void recordWavePlayed(YandexMusicApi.TrackItem tr) {
        if (tr == null || tr.id.isEmpty()) return;
        lastWaveSeedFullId = tr.fullId();
        prefs.setWaveLastTrack(lastWaveSeedFullId);
        synchronized (recentWaveIds) {
            recentWaveIds.add(tr.id);
            while (recentWaveIds.size() > 140) {
                java.util.Iterator<String> it = recentWaveIds.iterator();
                if (it.hasNext()) { it.next(); it.remove(); }
            }
        }
    }

    private List<YandexMusicApi.TrackItem> filterFreshWaveTracks(List<YandexMusicApi.TrackItem> incoming, boolean checkQueue) {
        List<YandexMusicApi.TrackItem> out = new ArrayList<>();
        if (incoming == null) return out;
        Set<String> inQueue = new HashSet<>();
        if (checkQueue) {
            synchronized (queue) {
                for (YandexMusicApi.TrackItem q : queue) inQueue.add(q.id);
            }
        }
        Set<String> seenHere = new HashSet<>();
        synchronized (recentWaveIds) {
            for (YandexMusicApi.TrackItem t : incoming) {
                if (t == null || t.id.isEmpty()) continue;
                if (recentWaveIds.contains(t.id) || inQueue.contains(t.id) || seenHere.contains(t.id)) continue;
                seenHere.add(t.id);
                out.add(t);
            }
        }
        return out;
    }

    private void prefetchNextWaveBatch(String token, String lastFullId) {
        fetchingMoreWave = true;
        final String curBid = waveBatchId;
        io.execute(() -> {
            try {
                YandexMusicApi.WaveBatch next = YandexMusicApi.fetchWaveTracks(token, lastFullId);
                List<YandexMusicApi.TrackItem> fresh = filterFreshWaveTracks(next.tracks, true);
                if (fresh.isEmpty() && !next.tracks.isEmpty()) {
                    YandexMusicApi.TrackItem tail = next.tracks.get(next.tracks.size() - 1);
                    YandexMusicApi.sendWaveFeedback(token, !next.batchId.isEmpty() ? next.batchId : curBid,
                            "trackFinished", tail.fullId(), 180.0);
                    YandexMusicApi.WaveBatch next2 = YandexMusicApi.fetchWaveTracks(token, tail.fullId());
                    if (!next2.tracks.isEmpty()) {
                        next = next2;
                        fresh = filterFreshWaveTracks(next2.tracks, true);
                    }
                }
                final String newBid = next.batchId;
                final List<YandexMusicApi.TrackItem> toAdd = fresh;
                if (!toAdd.isEmpty()) {
                    main.post(() -> {
                        if (mode == MODE_WAVE) {
                            if (!newBid.isEmpty()) waveBatchId = newBid;
                            synchronized (queue) {
                                queue.addAll(toAdd);
                            }
                            refreshPublishedState();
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
                    try { releaser.execute(() -> { try { p.release(); } catch (Exception ignored) {} }); } catch (Exception ignored) {}
                    return;
                }
                consecutiveErrors = 0;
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
                    final double playedSec = Math.max(1.0, getDurationMs() / 1000.0);
                    io.execute(() -> YandexMusicApi.sendWaveFeedback(tok, bid, "trackFinished", fid, playedSec));
                }
                if (mode == MODE_WAVE || mode == MODE_LIST) {
                    int rep = prefs.getRepeatMode();
                    if (rep == Prefs.REPEAT_ONE && currentTrack != null) {
                        playCurrentYandexTrack();
                    } else {
                        nextInternal(true);
                    }
                } else if (mode == MODE_RADIO) {
                    scheduleRadioReconnect(seq, title, subtitle);
                }
            });
            mp.setOnErrorListener((p, what, extra) -> {
                if (seq != playSeq.get()) return true;
                isBuffering = false;
                isPlaying = false;
                if (mode == MODE_RADIO) {
                    scheduleRadioReconnect(seq, title, subtitle);
                    return true;
                }
                // One automatic URL re-resolve handles expired Yandex CDN links after long pauses
                if ((mode == MODE_WAVE || mode == MODE_LIST) && currentTrack != null && !streamRetriedForCurrent) {
                    streamRetriedForCurrent = true;
                    final int retrySeq = seq;
                    final YandexMusicApi.TrackItem retryTrack = currentTrack;
                    final String tok = prefs.getYandexToken();
                    main.postDelayed(() -> {
                        if (retrySeq != playSeq.get() || retryTrack != currentTrack) return;
                        isBuffering = true;
                        publishState(retryTrack.title, retryTrack.artist);
                        io.execute(() -> {
                            String freshUrl = YandexMusicApi.resolveStreamUrl(tok, retryTrack.id, prefs.isAudioHighQuality());
                            if (retrySeq != playSeq.get()) return;
                            main.post(() -> {
                                if (retrySeq != playSeq.get()) return;
                                if (freshUrl != null && !freshUrl.isEmpty()) {
                                    streamAudioUrl(retrySeq, freshUrl, retryTrack.title, retryTrack.artist);
                                } else {
                                    handleTrackStreamFailure(retryTrack.title, retryTrack.artist);
                                }
                            });
                        });
                    }, 600L);
                    return true;
                }
                handleTrackStreamFailure(title, subtitle);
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

    private void handleTrackStreamFailure(String title, String subtitle) {
        consecutiveErrors++;
        if (consecutiveErrors >= 3) {
            isBuffering = false;
            isPlaying = false;
            toast(I18n.t("Поток прерван — проверьте Wi-Fi/интернет", "Stream interrupted — check Wi-Fi"));
            publishState(title, subtitle);
            return;
        }
        toast(I18n.t("Ошибка воспроизведения потока", "Audio stream error"));
        boolean hasNext;
        synchronized (queue) { hasNext = (mode == MODE_WAVE || mode == MODE_LIST) && queueIndex + 1 < queue.size(); }
        if (hasNext) {
            queueIndex++;
            playCurrentYandexTrack();
        } else {
            publishState(title, subtitle);
        }
    }

    private void scheduleRadioReconnect(int seq, String title, String subtitle) {
        consecutiveErrors++;
        if (consecutiveErrors > 3) {
            isBuffering = false;
            isPlaying = false;
            toast(I18n.t("Радиостанция временно недоступна", "Radio station temporarily unavailable"));
            publishState(title, subtitle);
            return;
        }
        long delayMs = consecutiveErrors == 1 ? 2000L : (consecutiveErrors == 2 ? 5000L : 10000L);
        isBuffering = true;
        isPlaying = false;
        publishState(title, subtitle);
        main.postDelayed(() -> {
            if (seq == playSeq.get() && mode == MODE_RADIO) {
                startRadio(radioIndex);
            }
        }, delayMs);
    }

    private void nextInternal(boolean fromCompletion) {
        if (!fromCompletion) consecutiveErrors = 0;
        if (mode == MODE_RADIO) {
            consecutiveErrors = 0;
            startRadio(radioIndex + 1);
            return;
        }
        if (mode == MODE_WAVE && currentTrack != null && !fromCompletion) {
            final String fid = currentTrack.fullId();
            final String bid = waveBatchId;
            final String tok = prefs.getYandexToken();
            final double playedSec = Math.max(0.5, getPositionMs() / 1000.0);
            io.execute(() -> YandexMusicApi.sendWaveFeedback(tok, bid, "skip", fid, playedSec));
        }
        int qSize;
        synchronized (queue) { qSize = queue.size(); }
        if (qSize == 0) return;

        if (queueIndex + 1 < qSize) {
            queueIndex++;
            playCurrentYandexTrack();
        } else if (mode == MODE_WAVE) {
            startWave();
        } else if (prefs.getRepeatMode() == Prefs.REPEAT_ALL || !fromCompletion) {
            queueIndex = 0;
            playCurrentYandexTrack();
        } else {
            // REPEAT_OFF + reached end of playlist naturally -> pause cleanly instead of endless loop
            isPlaying = false;
            isBuffering = false;
            refreshPublishedState();
            toast(I18n.t("Плейлист завершён", "Playlist finished"));
        }
    }

    private void shuffleUpcomingInternal() {
        if (mode != MODE_LIST) return;
        synchronized (queue) {
            if (queueIndex + 2 < queue.size()) {
                List<YandexMusicApi.TrackItem> tail = new ArrayList<>(queue.subList(queueIndex + 1, queue.size()));
                Collections.shuffle(tail);
                for (int i = 0; i < tail.size(); i++) {
                    queue.set(queueIndex + 1 + i, tail.get(i));
                }
            }
        }
        synchronized (pendingLikedFullIds) {
            if (pendingLikedCursor < pendingLikedFullIds.size() - 1) {
                List<String> rem = pendingLikedFullIds.subList(pendingLikedCursor, pendingLikedFullIds.size());
                Collections.shuffle(rem);
            }
        }
        refreshPublishedState();
    }

    private void dislikeInternal() {
        if (currentTrack == null || (mode != MODE_WAVE && mode != MODE_LIST)) return;
        final String tid = currentTrack.id;
        final String fid = currentTrack.fullId();
        final String bid = (mode == MODE_WAVE) ? waveBatchId : "";
        final String token = prefs.getYandexToken();
        final String uid = prefs.getYandexUid();
        likedIds.remove(tid);
        toast(I18n.t("Больше не будем предлагать", "Won't recommend this track"));
        io.execute(() -> YandexMusicApi.dislikeTrack(token, uid, tid, bid, fid));
        nextInternal(false);
    }

    private void setSleepTimerInternal(int minutes) {
        main.removeCallbacks(sleepCheckRunnable);
        if (minutes <= 0) {
            sleepDeadlineMs = 0L;
            return;
        }
        sleepDeadlineMs = System.currentTimeMillis() + minutes * 60_000L;
        main.postDelayed(sleepCheckRunnable, 15_000L);
    }

    private void prevInternal() {
        consecutiveErrors = 0;
        if (mode == MODE_RADIO) {
            startRadio(radioIndex - 1);
            return;
        }
        synchronized (queue) {
            if (queue.isEmpty()) return;
        }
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
        main.removeCallbacks(sleepCheckRunnable);
        sleepDeadlineMs = 0L;
        consecutiveErrors = 0;
        clearPendingLikes();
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
            if (mode != MODE_RADIO) actions |= PlaybackState.ACTION_SEEK_TO;
            int pb = isBuffering ? PlaybackState.STATE_BUFFERING
                    : (isPlaying ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED);
            long pos = mode == MODE_RADIO ? PlaybackState.PLAYBACK_POSITION_UNKNOWN : getPositionMs();
            mediaSession.setPlaybackState(new PlaybackState.Builder()
                    .setActions(actions)
                    .setState(pb, pos, isPlaying ? 1f : 0f)
                    .build());
            MediaMetadata.Builder mb = new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, artist);
            long dur = getDurationMs();
            if (dur > 0L) {
                mb.putLong(MediaMetadata.METADATA_KEY_DURATION, dur);
            }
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
        final MediaPlayer mp = player;
        player = null;
        if (mp != null) {
            try { mp.setOnPreparedListener(null); } catch (Exception ignored) {}
            try { mp.setOnCompletionListener(null); } catch (Exception ignored) {}
            try { mp.setOnErrorListener(null); } catch (Exception ignored) {}
            // Offload blocking NuPlayer reset/release off the main UI thread to eliminate 1-3s TV stalls
            try {
                releaser.execute(() -> {
                    try { mp.stop(); } catch (Exception ignored) {}
                    try { mp.reset(); } catch (Exception ignored) {}
                    try { mp.release(); } catch (Exception ignored) {}
                });
            } catch (Exception e) {
                try { mp.release(); } catch (Exception ignored) {}
            }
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
