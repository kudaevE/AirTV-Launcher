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
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Studio-precision lyrics engine (Official Yandex LRC + Duration-Verified LRCLIB + Plain fallback):
 * 1) Official Yandex Music /tracks/{id}/lyrics?format=LRC (exact master track ID -> zero version drift)
 * 2) LRCLIB (/api/get + duration-scored /api/search rejecting >7s mismatched edits/remixes)
 * 3) Yandex Music /tracks/{id}/supplement plain fallback
 * Supports:
 * - Standard [offset:+/-ms] LRC header tags
 * - Empty instrumental-break timestamps ([00:45.60]) marking exact vocal end + instrumental dots
 * - Enhanced LRC word-by-word timestamps (<mm:ss.xx>Word) for millisecond-accurate karaoke
 * - Syllable-aware natural vocal pacing for line-level LRC
 */
public final class LyricsService {

    public static final class WordTiming {
        public final long startMs;
        public final long endMs;
        public final int charStart;
        public final int charEnd;

        public WordTiming(long startMs, long endMs, int charStart, int charEnd) {
            this.startMs = startMs;
            this.endMs = endMs;
            this.charStart = charStart;
            this.charEnd = charEnd;
        }
    }

    public static final class LyricLine {
        public final long timeMs;
        public final long explicitEndMs; // -1 if not closed by an empty instrumental-break timestamp
        public final String text;
        public final List<WordTiming> words; // non-empty when Enhanced LRC <mm:ss.xx> tags exist

        public LyricLine(long timeMs, long explicitEndMs, String text, List<WordTiming> words) {
            this.timeMs = timeMs;
            this.explicitEndMs = explicitEndMs;
            this.text = text;
            this.words = words != null ? words : Collections.emptyList();
        }
    }

    public static final class LyricsData {
        public final boolean found;
        public final boolean synced;
        public final boolean wordSynced;
        public final String source;
        public final List<LyricLine> lines;

        public static final LyricsData NONE = new LyricsData(false, false, false, "", Collections.emptyList());

        public LyricsData(boolean found, boolean synced, boolean wordSynced, String source, List<LyricLine> lines) {
            this.found = found;
            this.synced = synced;
            this.wordSynced = wordSynced;
            this.source = source != null ? source : "";
            this.lines = lines != null ? lines : Collections.emptyList();
        }

        public int findActiveIndex(long positionMs) {
            if (!synced || lines.isEmpty()) return -1;
            int lo = 0, hi = lines.size() - 1, ans = -1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                if (lines.get(mid).timeMs <= positionMs + 25L) {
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
            LyricLine cur = lines.get(index);
            long start = cur.timeMs;

            // 1. Enhanced LRC last word end time is ground truth
            if (!cur.words.isEmpty()) {
                long lastWordEnd = cur.words.get(cur.words.size() - 1).endMs;
                if (lastWordEnd > start) return lastWordEnd;
            }

            // 2. Explicit empty instrumental-break timestamp in LRC file
            long nextStart = (index + 1 < lines.size()) ? lines.get(index + 1).timeMs : -1L;
            if (cur.explicitEndMs > start + 250L) {
                return nextStart > start ? Math.min(cur.explicitEndMs, nextStart) : cur.explicitEndMs;
            }

            // 3. Syllable/character-aware vocal pacing bounded cleanly by next line start
            long naturalSpan = Math.max(1050L, Math.min(6200L, 420L + cur.text.length() * 68L));
            if (nextStart > start) {
                long gap = nextStart - start;
                if (gap <= 1400L) return nextStart;
                // Keep vocal light moving naturally without crawling through long guitar solos
                long bounded = Math.min(gap - 120L, Math.max(naturalSpan, (long) (gap * 0.78f)));
                if (gap > naturalSpan + 2400L) {
                    bounded = naturalSpan;
                }
                return start + Math.max(600L, bounded);
            }
            long fallbackEnd = trackDurationMs > start ? Math.min(trackDurationMs, start + naturalSpan) : (start + naturalSpan);
            return Math.max(start + 1000L, fallbackEnd);
        }

        /**
         * Returns true when audio is currently in a noticeable instrumental pause between lines
         * (either before the first line or after the active line finished with >2.8s until the next).
         */
        public boolean isInstrumentalGap(int activeIndex, long posMs, long trackDurationMs) {
            if (!synced || lines.isEmpty()) return false;
            if (activeIndex < 0) {
                return posMs + 400L < lines.get(0).timeMs;
            }
            if (activeIndex + 1 < lines.size()) {
                long end = getLineEndMs(activeIndex, trackDurationMs);
                long next = lines.get(activeIndex + 1).timeMs;
                return posMs > end + 350L && (next - end) >= 2800L && posMs < next - 300L;
            }
            return false;
        }
    }

    public interface Callback {
        void onLyricsReady(String cacheKey, LyricsData data);
    }

    private static final String LRCLIB_UA = "AirTVLauncher/" + SettingsBackup.CURRENT_VERSION + " (https://github.com/kudaevE/AirTV-Launcher)";
    private static final Pattern LRC_TAG = Pattern.compile("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?\\]");
    private static final Pattern WORD_TAG = Pattern.compile("<(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?>");
    private static final Pattern OFFSET_TAG = Pattern.compile("\\[offset\\s*:\\s*([+-]?\\d+)\\s*\\]", Pattern.CASE_INSENSITIVE);

    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "airtv-lyrics");
        t.setDaemon(true);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final Map<String, LyricsData> CACHE = Collections.synchronizedMap(
            new LinkedHashMap<String, LyricsData>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, LyricsData> eldest) {
                    return size() > 16;
                }
            });

    private LyricsService() {}

    public static String cacheKey(String yandexTrackId, String title, String artist) {
        if (yandexTrackId != null && !yandexTrackId.trim().isEmpty()) {
            return "ym:" + yandexTrackId.trim();
        }
        return (artist != null ? artist.trim().toLowerCase(Locale.ROOT) : "")
                + "|" + (title != null ? title.trim().toLowerCase(Locale.ROOT) : "");
    }

    public static void fetchAsync(Prefs prefs, String title, String artist,
                                  long durationMs, String yandexTrackId, Callback cb) {
        final String key = cacheKey(yandexTrackId, title, artist);
        if ((yandexTrackId == null || yandexTrackId.trim().isEmpty())
                && (title == null || title.trim().isEmpty())) {
            MAIN.post(() -> cb.onLyricsReady(key, LyricsData.NONE));
            return;
        }
        LyricsData cached = CACHE.get(key);
        if (cached != null) {
            MAIN.post(() -> cb.onLyricsReady(key, cached));
            return;
        }

        final String token = prefs != null ? prefs.getYandexToken() : "";
        final String safeTitle = title != null ? title.trim() : "";
        final String safeArtist = artist != null ? artist.trim() : "";
        IO.execute(() -> {
            LyricsData result = LyricsData.NONE;
            LyricsData plainFallback = LyricsData.NONE;

            // 1. Official Yandex Music time-synced LRC first (exact master track ID -> millisecond accuracy!)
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

            // 2. Duration-verified LRCLIB open synced-lyrics database
            if (!result.found && !safeTitle.isEmpty()) {
                LyricsData lrc = fetchFromLrclib(safeTitle, safeArtist, durationMs);
                if (lrc.found && lrc.synced) {
                    result = lrc;
                } else if (lrc.found && !plainFallback.found) {
                    plainFallback = lrc;
                }
            }

            // 3. Yandex Music plain supplement fallback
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

            // Only cache positive hits so transient Wi-Fi glitches never lock a track into "no lyrics"
            if (result.found) {
                CACHE.put(key, result);
            }
            final LyricsData finalRes = result;
            MAIN.post(() -> cb.onLyricsReady(key, finalRes));
        });
    }

    private static LyricsData fetchFromLrclib(String rawTitle, String rawArtist, long durationMs) {
        String title = rawTitle != null ? rawTitle.trim() : "";
        String artist = rawArtist != null ? rawArtist.trim() : "";
        if (title.isEmpty()) return LyricsData.NONE;
        double trackSec = durationMs > 5000L ? (durationMs / 1000.0) : -1.0;

        try {
            // 1. Exact lookup via /api/get (includes exact track duration!)
            StringBuilder url = new StringBuilder("https://lrclib.net/api/get?track_name=")
                    .append(URLEncoder.encode(title, "UTF-8"));
            if (!artist.isEmpty()) {
                url.append("&artist_name=").append(URLEncoder.encode(artist, "UTF-8"));
            }
            if (trackSec > 0) {
                url.append("&duration=").append(Math.round(trackSec));
            }
            LyricsData bestPlain = LyricsData.NONE;
            String raw = httpGet(url.toString());
            if (raw != null && raw.trim().startsWith("{")) {
                JSONObject obj = new JSONObject(raw);
                double candDur = obj.optDouble("duration", -1.0);
                boolean durOk = (trackSec <= 0 || candDur <= 0 || Math.abs(candDur - trackSec) <= 6.5);
                LyricsData parsed = parseLrclibObject(obj);
                if (parsed.found && parsed.synced && durOk) return parsed;
                if (parsed.found && !parsed.synced) bestPlain = parsed;
            }

            // 2. Duration-scored search via /api/search (strips parenthesized remaster/feat tags)
            String cleanTitle = stripParens(title);
            if (cleanTitle.isEmpty()) cleanTitle = title;
            String primaryArtist = artist.contains(",") ? artist.substring(0, artist.indexOf(',')).trim() : artist;
            String q = primaryArtist.isEmpty() ? cleanTitle : (primaryArtist + " " + cleanTitle);

            String searchRaw = httpGet("https://lrclib.net/api/search?q=" + URLEncoder.encode(q, "UTF-8"));
            if (searchRaw != null && searchRaw.trim().startsWith("[")) {
                JSONArray arr = new JSONArray(searchRaw);
                LyricsData bestSynced = LyricsData.NONE;
                double bestScore = Double.MAX_VALUE;
                String normTitle = normalize(cleanTitle);
                String normArtist = normalize(primaryArtist);

                for (int i = 0; i < arr.length() && i < 15; i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String cTitle = normalize(stripParens(o.optString("trackName", "")));
                    String cArtist = normalize(o.optString("artistName", ""));
                    double cDur = o.optDouble("duration", -1.0);

                    // Reject mismatched artists / covers
                    if (!normArtist.isEmpty() && !cArtist.isEmpty() && !sharesToken(normArtist, cArtist)) {
                        continue;
                    }
                    if (!normTitle.isEmpty() && !cTitle.isEmpty() && !sharesToken(normTitle, cTitle)) {
                        continue;
                    }

                    LyricsData d = parseLrclibObject(o);
                    if (!d.found) continue;

                    if (d.synced) {
                        double durDiff = (trackSec > 0 && cDur > 0) ? Math.abs(cDur - trackSec) : 3.5;
                        // Hard guard: never serve synced LRC from a version whose length differs > 7s!
                        if (trackSec > 0 && cDur > 0 && durDiff > 7.0) {
                            if (!bestPlain.found) {
                                String pl = o.optString("plainLyrics", "").trim();
                                if (!pl.isEmpty() && !"null".equals(pl)) bestPlain = parsePlain(pl, "LRCLIB");
                            }
                            continue;
                        }
                        double titlePenalty = cTitle.equals(normTitle) ? 0.0 : 2.5;
                        double score = durDiff + titlePenalty;
                        if (score < bestScore) {
                            bestScore = score;
                            bestSynced = d;
                        }
                    } else if (!bestPlain.found) {
                        bestPlain = d;
                    }
                }
                if (bestSynced.found) return bestSynced;
            }
            if (bestPlain.found) return bestPlain;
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

    private static final class RawStamp {
        final long timeMs;
        final String rawBody; // empty string = explicit instrumental break / line end marker

        RawStamp(long timeMs, String rawBody) {
            this.timeMs = timeMs;
            this.rawBody = rawBody;
        }
    }

    public static LyricsData parseLrc(String raw, String source) {
        if (raw == null || raw.isEmpty()) return LyricsData.NONE;

        // Parse standard [offset:+/-ms] tag (+ms shifts lyrics earlier, -ms shifts later)
        long headerOffsetMs = 0L;
        Matcher om = OFFSET_TAG.matcher(raw);
        if (om.find()) {
            try { headerOffsetMs = Long.parseLong(om.group(1)); } catch (Exception ignored) {}
        }

        List<RawStamp> rawStamps = new ArrayList<>();
        for (String line : raw.split("\\r?\\n")) {
            Matcher m = LRC_TAG.matcher(line);
            List<Long> stamps = new ArrayList<>();
            int lastEnd = 0;
            while (m.find()) {
                long ts = parseTimestampMs(m.group(1), m.group(2), m.group(3));
                stamps.add(Math.max(0L, ts - headerOffsetMs));
                lastEnd = m.end();
            }
            if (!stamps.isEmpty()) {
                String body = line.substring(lastEnd).trim();
                for (Long ts : stamps) {
                    rawStamps.add(new RawStamp(ts, body));
                }
            }
        }
        if (rawStamps.isEmpty()) return LyricsData.NONE;
        Collections.sort(rawStamps, (a, b) -> Long.compare(a.timeMs, b.timeMs));

        List<LyricLine> list = new ArrayList<>();
        boolean anyWordSync = false;

        for (int i = 0; i < rawStamps.size(); i++) {
            RawStamp rs = rawStamps.get(i);
            if (rs.rawBody.isEmpty()) continue;

            // If the very next timestamp is an empty break marker (e.g. [00:45.60]), capture it as exact endMs!
            long explicitEnd = -1L;
            if (i + 1 < rawStamps.size() && rawStamps.get(i + 1).rawBody.isEmpty()) {
                explicitEnd = rawStamps.get(i + 1).timeMs;
            }

            // Parse Enhanced LRC word-by-word <mm:ss.xx> tags if present
            List<WordTiming> words = new ArrayList<>();
            StringBuilder clean = new StringBuilder();
            Matcher wm = WORD_TAG.matcher(rs.rawBody);
            int pos = 0;
            long curWordTs = rs.timeMs;
            boolean hasWords = false;

            while (wm.find()) {
                hasWords = true;
                String seg = rs.rawBody.substring(pos, wm.start());
                long nextTs = Math.max(0L, parseTimestampMs(wm.group(1), wm.group(2), wm.group(3)) - headerOffsetMs);
                if (!seg.isEmpty()) {
                    int cs = clean.length();
                    clean.append(seg);
                    words.add(new WordTiming(curWordTs, Math.max(curWordTs + 80L, nextTs), cs, clean.length()));
                }
                curWordTs = nextTs;
                pos = wm.end();
            }

            if (hasWords) {
                String tail = rs.rawBody.substring(pos);
                if (!tail.isEmpty()) {
                    int cs = clean.length();
                    clean.append(tail);
                    long tailEnd = explicitEnd > curWordTs ? explicitEnd : (curWordTs + Math.max(350L, tail.length() * 75L));
                    words.add(new WordTiming(curWordTs, tailEnd, cs, clean.length()));
                }
                String finalText = clean.toString().trim();
                if (!finalText.isEmpty()) {
                    anyWordSync = true;
                    list.add(new LyricLine(rs.timeMs, explicitEnd, finalText, words));
                }
            } else {
                String cleanText = rs.rawBody.trim();
                if (!cleanText.isEmpty()) {
                    list.add(new LyricLine(rs.timeMs, explicitEnd, cleanText, null));
                }
            }
        }

        if (list.isEmpty()) return LyricsData.NONE;
        return new LyricsData(true, true, anyWordSync, source, list);
    }

    private static long parseTimestampMs(String minStr, String secStr, String fracStr) {
        long min = Long.parseLong(minStr);
        long sec = Long.parseLong(secStr);
        long ms = 0L;
        if (fracStr != null && !fracStr.isEmpty()) {
            if (fracStr.length() == 1) ms = Long.parseLong(fracStr) * 100L;
            else if (fracStr.length() == 2) ms = Long.parseLong(fracStr) * 10L;
            else ms = Long.parseLong(fracStr.substring(0, 3));
        }
        return min * 60_000L + sec * 1000L + ms;
    }

    private static LyricsData parsePlain(String raw, String source) {
        List<LyricLine> list = new ArrayList<>();
        for (String line : raw.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                list.add(new LyricLine(-1L, -1L, trimmed, null));
            }
        }
        if (list.isEmpty()) return LyricsData.NONE;
        return new LyricsData(true, false, false, source, list);
    }

    private static String stripParens(String s) {
        if (s == null) return "";
        return s.replaceAll("\\s*[\\(\\[].*?[\\)\\]]", "")
                .replaceAll("(?i)\\s+(feat\\.?|ft\\.?|remastered|radio edit|slowed|reverb).*$", "")
                .trim();
    }

    private static String normalize(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.ROOT)
                .replace('ё', 'е')
                .replaceAll("[^\\p{L}\\p{N}\\s]+", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static boolean sharesToken(String a, String b) {
        if (a.equals(b) || a.contains(b) || b.contains(a)) return true;
        String[] ta = a.split(" ");
        for (String t : ta) {
            if (t.length() >= 3 && b.contains(t)) return true;
        }
        return false;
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
                    while ((l = br.readLine()) != null) {
                        if (sb.length() > 0) sb.append('\n');
                        sb.append(l);
                    }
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
