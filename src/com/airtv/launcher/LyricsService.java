package com.airtv.launcher;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Zero-dependency dual-source lyrics engine (synced LRC + plain fallback):
 * 1) LRCLIB (https://lrclib.net/api — free, open-source, time-synced LRC for global & Russian tracks)
 * 2) Yandex Music native /tracks/{id}/supplement fallback for tracks missing in LRCLIB
 */
public final class LyricsService {

    public static final class LyricLine {
        public final long timeMs;
        public final String text;

        public LyricLine(long timeMs, String text) {
            this.timeMs = timeMs;
            this.text = text;
        }
    }

    public static final class LyricsData {
        public final boolean found;
        public final boolean synced;
        public final String source;
        public final List<LyricLine> lines;

        public static final LyricsData NONE = new LyricsData(false, false, "", Collections.emptyList());

        public LyricsData(boolean found, boolean synced, String source, List<LyricLine> lines) {
            this.found = found;
            this.synced = synced;
            this.source = source != null ? source : "";
            this.lines = lines != null ? lines : Collections.emptyList();
        }

        public int findActiveIndex(long positionMs) {
            if (!synced || lines.isEmpty()) return -1;
            int lo = 0, hi = lines.size() - 1, ans = -1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                if (lines.get(mid).timeMs <= positionMs + 140L) {
                    ans = mid;
                    lo = mid + 1;
                } else {
                    hi = mid - 1;
                }
            }
            return ans;
        }

        public long getLineEndMs(int index, long trackDurationMs) {
            if (!synced || index < 0 || index >= lines.size()) return 0L;
            long start = lines.get(index).timeMs;
            if (index + 1 < lines.size()) {
                long next = lines.get(index + 1).timeMs;
                long span = Math.max(900L, Math.min(7200L, next - start));
                return start + span;
            }
            long fallbackEnd = trackDurationMs > start ? Math.min(trackDurationMs, start + 5000L) : (start + 4000L);
            return Math.max(start + 1200L, fallbackEnd);
        }
    }

    public interface Callback {
        void onLyricsReady(String cacheKey, LyricsData data);
    }

    private static final String LRCLIB_UA = "AirTVLauncher/5.0 (https://github.com/kudaevE/AirTV-Launcher)";
    private static final Pattern LRC_TAG = Pattern.compile("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?\\]");

    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "airtv-lyrics");
        t.setDaemon(true);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final Map<String, LyricsData> CACHE = Collections.synchronizedMap(
            new LinkedHashMap<String, LyricsData>(12, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, LyricsData> eldest) {
                    return size() > 12;
                }
            });

    private LyricsService() {}

    public static String cacheKey(String title, String artist) {
        return (artist != null ? artist.trim().toLowerCase() : "")
                + "|" + (title != null ? title.trim().toLowerCase() : "");
    }

    public static void fetchAsync(Prefs prefs, String title, String artist,
                                  long durationMs, String yandexTrackId, Callback cb) {
        final String key = cacheKey(title, artist);
        if (title == null || title.trim().isEmpty()) {
            MAIN.post(() -> cb.onLyricsReady(key, LyricsData.NONE));
            return;
        }
        LyricsData cached = CACHE.get(key);
        if (cached != null) {
            MAIN.post(() -> cb.onLyricsReady(key, cached));
            return;
        }

        final String token = prefs != null ? prefs.getYandexToken() : "";
        IO.execute(() -> {
            LyricsData result = LyricsData.NONE;
            LyricsData plainFallback = LyricsData.NONE;

            // 1. Official Yandex Music time-synced LRC first (highest accuracy for Russian & YM tracks!)
            if (!token.isEmpty() && yandexTrackId != null && !yandexTrackId.isEmpty()) {
                String ymLrc = YandexMusicApi.fetchTrackSyncedLrc(token, yandexTrackId);
                if (!ymLrc.isEmpty()) {
                    LyricsData parsedYm = parseLrc(ymLrc, "Яндекс Музыка");
                    if (parsedYm.found && parsedYm.synced) {
                        result = parsedYm;
                    } else if (!ymLrc.trim().isEmpty()) {
                        plainFallback = parsePlain(ymLrc, "Яндекс Музыка");
                    }
                }
            }

            // 2. LRCLIB open synced-lyrics database (global + Russian synced LRC)
            if (!result.found) {
                LyricsData lrc = fetchFromLrclib(title, artist, durationMs);
                if (lrc.found && lrc.synced) {
                    result = lrc;
                } else if (lrc.found && !plainFallback.found) {
                    plainFallback = lrc;
                }
            }

            // 3. Yandex Music plain supplement fallback if no synced LRC existed anywhere
            if (!result.found) {
                if (plainFallback.found) {
                    result = plainFallback;
                } else if (!token.isEmpty() && yandexTrackId != null && !yandexTrackId.isEmpty()) {
                    String plain = YandexMusicApi.fetchTrackPlainLyrics(token, yandexTrackId);
                    if (!plain.isEmpty()) {
                        result = parsePlain(plain, "Яндекс Музыка");
                    }
                }
            }

            CACHE.put(key, result);
            final LyricsData finalRes = result;
            MAIN.post(() -> cb.onLyricsReady(key, finalRes));
        });
    }

    private static LyricsData fetchFromLrclib(String rawTitle, String rawArtist, long durationMs) {
        String title = rawTitle != null ? rawTitle.trim() : "";
        String artist = rawArtist != null ? rawArtist.trim() : "";
        if (title.isEmpty()) return LyricsData.NONE;

        try {
            // 1. Exact lookup via /api/get
            StringBuilder url = new StringBuilder("https://lrclib.net/api/get?track_name=")
                    .append(URLEncoder.encode(title, "UTF-8"));
            if (!artist.isEmpty()) {
                url.append("&artist_name=").append(URLEncoder.encode(artist, "UTF-8"));
            }
            if (durationMs > 5000L) {
                url.append("&duration=").append(durationMs / 1000L);
            }
            String raw = httpGet(url.toString());
            if (raw != null && raw.trim().startsWith("{")) {
                LyricsData parsed = parseLrclibObject(new JSONObject(raw));
                if (parsed.found) return parsed;
            }

            // 2. Fuzzy search fallback via /api/search (strips parenthesized remix/feat tags)
            String cleanTitle = title.replaceAll("\\s*[\\(\\[].*?[\\)\\]]", "").trim();
            if (cleanTitle.isEmpty()) cleanTitle = title;
            String q = (artist.isEmpty() ? cleanTitle : (artist + " " + cleanTitle));
            String searchRaw = httpGet("https://lrclib.net/api/search?q=" + URLEncoder.encode(q, "UTF-8"));
            if (searchRaw != null && searchRaw.trim().startsWith("[")) {
                JSONArray arr = new JSONArray(searchRaw);
                LyricsData bestPlain = LyricsData.NONE;
                for (int i = 0; i < arr.length() && i < 6; i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    LyricsData d = parseLrclibObject(o);
                    if (d.found && d.synced) return d;
                    if (d.found && !bestPlain.found) bestPlain = d;
                }
                if (bestPlain.found) return bestPlain;
            }
        } catch (Exception ignored) {}
        return LyricsData.NONE;
    }

    private static LyricsData parseLrclibObject(JSONObject o) {
        if (o == null) return LyricsData.NONE;
        String synced = o.optString("syncedLyrics", "").trim();
        if (!synced.isEmpty() && !"null".equals(synced)) {
            LyricsData parsed = parseLrc(synced, "LRCLIB");
            if (parsed.found) return parsed;
        }
        String plain = o.optString("plainLyrics", "").trim();
        if (!plain.isEmpty() && !"null".equals(plain)) {
            return parsePlain(plain, "LRCLIB");
        }
        return LyricsData.NONE;
    }

    public static LyricsData parseLrc(String raw, String source) {
        List<LyricLine> list = new ArrayList<>();
        for (String line : raw.split("\\r?\\n")) {
            Matcher m = LRC_TAG.matcher(line);
            List<Long> stamps = new ArrayList<>();
            int lastEnd = 0;
            while (m.find()) {
                long min = Long.parseLong(m.group(1));
                long sec = Long.parseLong(m.group(2));
                String frac = m.group(3);
                long ms = 0;
                if (frac != null && !frac.isEmpty()) {
                    if (frac.length() == 1) ms = Long.parseLong(frac) * 100L;
                    else if (frac.length() == 2) ms = Long.parseLong(frac) * 10L;
                    else ms = Long.parseLong(frac.substring(0, 3));
                }
                stamps.add(min * 60_000L + sec * 1000L + ms);
                lastEnd = m.end();
            }
            if (!stamps.isEmpty()) {
                // Strip any enhanced word-tags like <00:12.34> so text renders cleanly
                String text = line.substring(lastEnd).replaceAll("<\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?>", "").trim();
                if (!text.isEmpty()) {
                    for (Long ts : stamps) {
                        list.add(new LyricLine(ts, text));
                    }
                }
            }
        }
        if (list.isEmpty()) return LyricsData.NONE;
        Collections.sort(list, (a, b) -> Long.compare(a.timeMs, b.timeMs));
        return new LyricsData(true, true, source, list);
    }

    private static LyricsData parsePlain(String raw, String source) {
        List<LyricLine> list = new ArrayList<>();
        for (String line : raw.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                list.add(new LyricLine(-1L, trimmed));
            }
        }
        if (list.isEmpty()) return LyricsData.NONE;
        return new LyricsData(true, false, source, list);
    }

    private static String httpGet(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(7000);
            conn.setRequestProperty("User-Agent", LRCLIB_UA);
            conn.setRequestProperty("Accept", "application/json");
            if (conn.getResponseCode() == 200) {
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    StringBuilder sb = new StringBuilder();
                    String l;
                    while ((l = br.readLine()) != null) sb.append(l);
                    return sb.toString();
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
        return null;
    }
}
