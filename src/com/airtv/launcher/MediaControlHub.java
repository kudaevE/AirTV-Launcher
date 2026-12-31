package com.airtv.launcher;

import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.widget.Toast;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Event-driven native Android MediaSession hub (0% polling CPU).
 * Tracks active playback from Yandex Music inside KinoPoisk (ru.kinopoisk.tv),
 * standalone Yandex Music, YouTube, Spotify, VK, VLC, etc., with 1-click TransportControls
 * and AudioManager media-key fallback.
 */
public final class MediaControlHub {

    public static final String PKG_KINOPOISK = "ru.kinopoisk.tv";
    public static final String PKG_YANDEX_MUSIC = "ru.yandex.music";
    public static final String URI_KP_MUSIC = "kpatv://music";

    public static final class TrackState {
        public final boolean active;
        public final boolean playing;
        public final String title;
        public final String artist;
        public final String packageName;
        public final Bitmap artwork;
        public final boolean internal;
        public final boolean canLike;
        public final boolean liked;
        public final String sourceName;
        public final String videoUri;

        public static final TrackState EMPTY = new TrackState(false, false, "", "", "", null);

        public TrackState(boolean active, boolean playing, String title, String artist,
                          String packageName, Bitmap artwork) {
            this(active, playing, title, artist, packageName, artwork, false, false, false, "", "");
        }

        public TrackState(boolean active, boolean playing, String title, String artist,
                          String packageName, Bitmap artwork,
                          boolean internal, boolean canLike, boolean liked, String sourceName, String videoUri) {
            this.active = active;
            this.playing = playing;
            this.title = title != null ? title : "";
            this.artist = artist != null ? artist : "";
            this.packageName = packageName != null ? packageName : "";
            this.artwork = artwork;
            this.internal = internal;
            this.canLike = canLike;
            this.liked = liked;
            this.sourceName = sourceName != null ? sourceName : "";
            this.videoUri = videoUri != null ? videoUri : "";
        }
    }

    public interface Listener {
        void onTrackChanged(TrackState state);
    }

    private static final MediaControlHub INSTANCE = new MediaControlHub();
    public static MediaControlHub get() { return INSTANCE; }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    private Context appCtx;
    private MediaSessionManager sessionManager;
    private MediaController activeController;
    private boolean sessionListenerRegistered;
    private TrackState currentState = TrackState.EMPTY;
    private TrackState internalState;

    public void setInternalState(TrackState state) {
        main.post(() -> {
            internalState = state;
            publishState(state != null ? state : TrackState.EMPTY);
        });
    }

    public void clearInternalState() {
        main.post(() -> {
            internalState = null;
            pollActiveSessions();
            if (activeController == null) publishState(TrackState.EMPTY);
        });
    }

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsChangedListener =
            controllers -> main.post(() -> attachBestController(controllers));

    private final MediaController.Callback controllerCallback = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            main.post(() -> refreshFromActiveController());
        }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            main.post(() -> refreshFromActiveController());
        }

        @Override
        public void onSessionDestroyed() {
            main.post(() -> {
                detachController();
                pollActiveSessions();
            });
        }
    };

    private MediaControlHub() {}

    public void addListener(Listener l) {
        if (l != null && !listeners.contains(l)) {
            listeners.add(l);
            l.onTrackChanged(currentState);
        }
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }

    public TrackState getState() {
        return currentState;
    }

    public void start(Context ctx) {
        appCtx = ctx.getApplicationContext();
        if (sessionManager == null) {
            sessionManager = (MediaSessionManager) appCtx.getSystemService(Context.MEDIA_SESSION_SERVICE);
        }
        registerSessionsListenerIfAllowed();
        pollActiveSessions();
    }

    public void onListenerReady(Context ctx) {
        appCtx = ctx.getApplicationContext();
        main.post(() -> start(appCtx));
    }

    public void stop() {
        if (sessionManager != null && sessionListenerRegistered) {
            try {
                sessionManager.removeOnActiveSessionsChangedListener(sessionsChangedListener);
            } catch (Exception ignored) {}
            sessionListenerRegistered = false;
        }
        detachController();
    }

    public void trimMemory() {
        if (currentState.artwork != null) {
            currentState = new TrackState(currentState.active, currentState.playing,
                    currentState.title, currentState.artist, currentState.packageName, null,
                    currentState.internal, currentState.canLike, currentState.liked,
                    currentState.sourceName, currentState.videoUri);
        }
    }

    private void registerSessionsListenerIfAllowed() {
        if (appCtx == null || sessionManager == null || sessionListenerRegistered) return;
        if (!AirMediaListenerService.isEnabled(appCtx)) return;
        try {
            ComponentName cn = AirMediaListenerService.componentName(appCtx);
            sessionManager.addOnActiveSessionsChangedListener(sessionsChangedListener, cn, main);
            sessionListenerRegistered = true;
        } catch (SecurityException ignored) {
            sessionListenerRegistered = false;
        } catch (Exception ignored) {}
    }

    public void pollActiveSessions() {
        if (internalState != null && internalState.active) {
            publishState(internalState);
            return;
        }
        if (appCtx == null || sessionManager == null) return;
        if (!AirMediaListenerService.isEnabled(appCtx)) {
            publishState(TrackState.EMPTY);
            return;
        }
        registerSessionsListenerIfAllowed();
        try {
            ComponentName cn = AirMediaListenerService.componentName(appCtx);
            List<MediaController> list = sessionManager.getActiveSessions(cn);
            attachBestController(list);
        } catch (SecurityException ignored) {
            publishState(TrackState.EMPTY);
        } catch (Exception ignored) {}
    }

    private void attachBestController(List<MediaController> list) {
        if (internalState != null && internalState.active) {
            publishState(internalState);
            return;
        }
        MediaController best = pickBestController(list);
        if (best == null) {
            detachController();
            publishState(TrackState.EMPTY);
            return;
        }
        if (activeController != null && activeController.getSessionToken().equals(best.getSessionToken())) {
            refreshFromActiveController();
            return;
        }
        detachController();
        activeController = best;
        try {
            activeController.registerCallback(controllerCallback, main);
        } catch (Exception ignored) {}
        refreshFromActiveController();
    }

    private MediaController pickBestController(List<MediaController> list) {
        if (list == null || list.isEmpty()) return null;
        MediaController best = null;
        int bestScore = -1;
        for (MediaController c : list) {
            if (c == null) continue;
            String pkg = c.getPackageName() != null ? c.getPackageName() : "";
            // Ignore our own internal MediaSession & dummy TV tuner sessions
            if (pkg.contains("tvcenter") || pkg.contains("livetv")
                    || (appCtx != null && appCtx.getPackageName().equals(pkg))) continue;

            PlaybackState ps = c.getPlaybackState();
            MediaMetadata md = c.getMetadata();
            int st = ps != null ? ps.getState() : PlaybackState.STATE_NONE;
            boolean hasMeta = md != null && (hasText(md.getString(MediaMetadata.METADATA_KEY_TITLE))
                    || hasText(md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)));
            if (!hasMeta && (st == PlaybackState.STATE_NONE || st == PlaybackState.STATE_STOPPED)) {
                continue;
            }

            int score = 10;
            if (st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING) score += 100;
            else if (st == PlaybackState.STATE_PAUSED) score += 50;
            if (hasMeta) score += 30;
            if (PKG_KINOPOISK.equals(pkg) || PKG_YANDEX_MUSIC.equals(pkg)) score += 20;

            if (score > bestScore) {
                bestScore = score;
                best = c;
            }
        }
        return best;
    }

    private void detachController() {
        if (activeController != null) {
            try { activeController.unregisterCallback(controllerCallback); } catch (Exception ignored) {}
            activeController = null;
        }
    }

    private void refreshFromActiveController() {
        if (internalState != null && internalState.active) {
            publishState(internalState);
            return;
        }
        MediaController ctrl = activeController;
        if (ctrl == null) {
            publishState(TrackState.EMPTY);
            return;
        }
        PlaybackState ps = ctrl.getPlaybackState();
        MediaMetadata md = ctrl.getMetadata();
        int st = ps != null ? ps.getState() : PlaybackState.STATE_NONE;
        boolean playing = (st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING);
        boolean stopped = (st == PlaybackState.STATE_NONE || st == PlaybackState.STATE_STOPPED);

        String title = "";
        String artist = "";
        Bitmap art = null;
        if (md != null) {
            title = firstNonEmpty(
                    md.getString(MediaMetadata.METADATA_KEY_TITLE),
                    md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE));
            artist = firstNonEmpty(
                    md.getString(MediaMetadata.METADATA_KEY_ARTIST),
                    md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
                    md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
                    md.getString(MediaMetadata.METADATA_KEY_ALBUM));
            Bitmap rawArt = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
            if (rawArt == null) rawArt = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
            if (rawArt == null) rawArt = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            if (rawArt != null && !rawArt.isRecycled()) {
                art = downsampleSquare(rawArt, 112);
            }
        }

        if (stopped && title.isEmpty()) {
            publishState(TrackState.EMPTY);
            return;
        }
        String pkg = ctrl.getPackageName() != null ? ctrl.getPackageName() : "";
        if (title.isEmpty()) {
            title = PKG_KINOPOISK.equals(pkg)
                    ? I18n.t("Яндекс Музыка", "Yandex Music")
                    : I18n.t("Медиаплеер", "Media player");
        }
        publishState(new TrackState(true, playing, title, artist, pkg, art));
    }

    private void publishState(TrackState next) {
        currentState = next;
        for (Listener l : listeners) {
            try { l.onTrackChanged(next); } catch (Exception ignored) {}
        }
    }

    public boolean togglePlayPause(Context ctx) {
        if (AirAudioService.isActive()) {
            AirAudioService.togglePlayPause(ctx);
            return true;
        }
        MediaController ctrl = activeController;
        if (ctrl != null) {
            try {
                PlaybackState ps = ctrl.getPlaybackState();
                int st = ps != null ? ps.getState() : PlaybackState.STATE_NONE;
                if (st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING) {
                    ctrl.getTransportControls().pause();
                } else {
                    ctrl.getTransportControls().play();
                }
                return true;
            } catch (Exception ignored) {}
        }
        return dispatchMediaKey(ctx, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE);
    }

    public boolean skipNext(Context ctx) {
        if (AirAudioService.isActive()) {
            AirAudioService.skipNext(ctx);
            return true;
        }
        MediaController ctrl = activeController;
        if (ctrl != null) {
            try {
                ctrl.getTransportControls().skipToNext();
                return true;
            } catch (Exception ignored) {}
        }
        return dispatchMediaKey(ctx, KeyEvent.KEYCODE_MEDIA_NEXT);
    }

    public boolean skipPrevious(Context ctx) {
        if (AirAudioService.isActive()) {
            AirAudioService.skipPrevious(ctx);
            return true;
        }
        MediaController ctrl = activeController;
        if (ctrl != null) {
            try {
                ctrl.getTransportControls().skipToPrevious();
                return true;
            } catch (Exception ignored) {}
        }
        return dispatchMediaKey(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS);
    }

    public boolean toggleLike(Context ctx) {
        if (AirAudioService.isActive()) {
            AirAudioService.toggleLikeCurrent(ctx);
            return true;
        }
        return false;
    }

    public void openActivePlayerOrYandexMusic(Context ctx) {
        MediaController ctrl = activeController;
        if (ctrl != null) {
            String pkg = ctrl.getPackageName();
            if (PKG_KINOPOISK.equals(pkg)) {
                openYandexMusic(ctx);
                return;
            }
            try {
                PendingIntent pi = ctrl.getSessionActivity();
                if (pi != null) {
                    pi.send();
                    return;
                }
            } catch (Exception ignored) {}
            if (pkg != null && !pkg.isEmpty() && launchPackage(ctx, pkg)) {
                return;
            }
        }
        openYandexMusic(ctx);
    }

    /**
     * Opens standalone Yandex Music if installed (supports true background playback on Android TV),
     * otherwise opens Yandex Music directly inside KinoPoisk via verified kpatv://music deeplink.
     */
    public static boolean openYandexMusic(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        if (isInstalled(pm, PKG_YANDEX_MUSIC) && launchPackage(ctx, PKG_YANDEX_MUSIC)) {
            return true;
        }
        if (isInstalled(pm, PKG_KINOPOISK)) {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(URI_KP_MUSIC));
                i.setPackage(PKG_KINOPOISK);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                ctx.startActivity(i);
                return true;
            } catch (Exception ignored) {}
            if (launchPackage(ctx, PKG_KINOPOISK)) return true;
        }
        Toast.makeText(ctx,
                I18n.t("Установите Яндекс Музыку или Кинопоиск", "Install Yandex Music or KinoPoisk"),
                Toast.LENGTH_SHORT).show();
        return false;
    }

    public static boolean isKinoPoiskOrMusicInstalled(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        return isInstalled(pm, PKG_KINOPOISK) || isInstalled(pm, PKG_YANDEX_MUSIC);
    }

    private static boolean dispatchMediaKey(Context ctx, int keyCode) {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return false;
            long now = SystemClock.uptimeMillis();
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
            am.dispatchMediaKeyEvent(new KeyEvent(now, now + 15, KeyEvent.ACTION_UP, keyCode, 0));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean isInstalled(PackageManager pm, String pkg) {
        try {
            pm.getPackageInfo(pkg, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean launchPackage(Context ctx, String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
            if (i == null) i = pm.getLaunchIntentForPackage(pkg);
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                ctx.startActivity(i);
                return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    private static Bitmap downsampleSquare(Bitmap src, int maxPx) {
        int w = src.getWidth();
        int h = src.getHeight();
        if (w <= maxPx && h <= maxPx) return src;
        float ratio = Math.min((float) maxPx / w, (float) maxPx / h);
        int nw = Math.max(1, Math.round(w * ratio));
        int nh = Math.max(1, Math.round(h * ratio));
        try {
            return Bitmap.createScaledBitmap(src, nw, nh, true);
        } catch (Throwable t) {
            return src;
        }
    }

    private static boolean hasText(String s) {
        return s != null && !s.trim().isEmpty();
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) {
            if (hasText(v)) return v.trim();
        }
        return "";
    }
}
