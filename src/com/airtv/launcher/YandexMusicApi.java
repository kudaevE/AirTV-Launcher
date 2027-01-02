package com.airtv.launcher;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Zero-dependency pure-Java Yandex Music REST API client + curated live-verified HTTPS TV Radio catalog.
 * Talks directly to https://api.music.yandex.net (no WebView, ~0 MB idle RAM).
 */
public final class YandexMusicApi {

    public static final String OAUTH_URL =
            "https://oauth.yandex.ru/authorize?response_type=token&client_id=23cabbbdc6cd418abb4b39c32c41195d";

    private static final String API_BASE = "https://api.music.yandex.net";
    private static final String SIGN_SALT = "XGRlBW9FXlekgbPrRHuSiA";
    private static final String LYRICS_HMAC_KEY = "p93jhgh689SBReK6ghtw62";
    private static final String CLIENT_HEADER = "YandexMusicAndroid/24023231";
    private static final String USER_AGENT = "Yandex-Music-API";
    private static volatile long serverClockOffsetSec = 0L;

    public static final class AccountInfo {
        public final String uid;
        public final String login;
        public final String displayName;
        public final boolean hasPlus;

        public AccountInfo(String uid, String login, String displayName, boolean hasPlus) {
            this.uid = uid;
            this.login = login;
            this.displayName = displayName;
            this.hasPlus = hasPlus;
        }
    }

    public static final class TrackItem {
        public final String id;
        public final String albumId;
        public final String title;
        public final String artist;
        public final String coverUri;
        public final String videoUri;
        public final long durationMs;

        public TrackItem(String id, String albumId, String title, String artist,
                         String coverUri, String videoUri, long durationMs) {
            this.id = id != null ? id : "";
            this.albumId = albumId != null ? albumId : "";
            this.title = title != null ? title : "";
            this.artist = artist != null ? artist : "";
            this.coverUri = coverUri != null ? coverUri : "";
            this.videoUri = videoUri != null ? videoUri : "";
            this.durationMs = durationMs;
        }

        public String fullId() {
            return albumId.isEmpty() ? id : (id + ":" + albumId);
        }
    }

    public static final class WaveBatch {
        public final String batchId;
        public final List<TrackItem> tracks;

        public WaveBatch(String batchId, List<TrackItem> tracks) {
            this.batchId = batchId != null ? batchId : "";
            this.tracks = tracks;
        }
    }

    public static final class LikedResult {
        public final List<TrackItem> tracks;
        public final Set<String> likedIds;

        public LikedResult(List<TrackItem> tracks, Set<String> likedIds) {
            this.tracks = tracks;
            this.likedIds = likedIds;
        }
    }

    public static final class PlaylistInfo {
        public final String ownerUid;
        public final String kind;
        public final String title;
        public final String subtitle;
        public final String coverUri;
        public final int trackCount;

        public PlaylistInfo(String ownerUid, String kind, String title, int trackCount) {
            this(ownerUid, kind, title, "", "", trackCount);
        }

        public PlaylistInfo(String ownerUid, String kind, String title, String subtitle, String coverUri, int trackCount) {
            this.ownerUid = ownerUid != null ? ownerUid : "";
            this.kind = kind != null ? kind : "";
            this.title = title != null ? title : "";
            this.subtitle = subtitle != null ? subtitle : "";
            this.coverUri = coverUri != null ? coverUri : "";
            this.trackCount = trackCount;
        }
    }

    public static final class RadioStation {
        public final String name;
        public final String genre;
        public final String url;
        public final boolean custom;
        public final int customIndex;

        public RadioStation(String name, String genre, String url, boolean custom, int customIndex) {
            this.name = name;
            this.genre = genre;
            this.url = url;
            this.custom = custom;
            this.customIndex = customIndex;
        }
    }

    private static final RadioStation[] BUILTIN_RADIO = {
            new RadioStation("Monte Carlo", "Relax · Lounge",
                    "https://montecarlo.hostingradio.ru/montecarlo128.mp3", false, -1),
            new RadioStation("Русское Радио", "Русские хиты",
                    "https://rusradio.hostingradio.ru/rusradio128.mp3", false, -1),
            new RadioStation("DFM", "Dance · Club",
                    "https://dfm.hostingradio.ru/dfm128.mp3", false, -1),
            new RadioStation("Радио MAXIMUM", "Rock · Alternative",
                    "https://maximum.hostingradio.ru/maximum128.mp3", false, -1),
            new RadioStation("SomaFM Groove Salad", "Ambient · Chill",
                    "https://ice2.somafm.com/groovesalad-128-mp3", false, -1),
            new RadioStation("SomaFM Fluid", "Lo-Fi · Chill Beats",
                    "https://ice2.somafm.com/fluid-128-mp3", false, -1),
            new RadioStation("SomaFM Secret Agent", "Lounge · Jazz Noir",
                    "https://ice2.somafm.com/secretagent-128-mp3", false, -1),
            new RadioStation("SomaFM Christmas Lounge", "Новогодний · Holiday",
                    "https://ice2.somafm.com/christmas-128-mp3", false, -1)
    };

    private YandexMusicApi() {}

    public static List<RadioStation> getAllRadioStations(Prefs prefs) {
        List<RadioStation> out = new ArrayList<>();
        if (prefs != null) {
            JSONArray custom = prefs.getCustomRadioStations();
            for (int i = 0; i < custom.length(); i++) {
                JSONObject o = custom.optJSONObject(i);
                if (o == null) continue;
                String name = o.optString("name", "").trim();
                String url = o.optString("url", "").trim();
                if (!url.isEmpty()) {
                    out.add(new RadioStation(
                            name.isEmpty() ? "Radio" : name,
                            I18n.t("Своя станция", "Custom stream"),
                            url, true, i));
                }
            }
        }
        for (RadioStation s : BUILTIN_RADIO) out.add(s);
        return out;
    }

    /**
     * Accepts either a raw Yandex OAuth token ("y0_...") OR a full pasted redirect URL
     * ("https://music.yandex.ru/#access_token=...&token_type=bearer...").
     */
    public static String extractToken(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isEmpty()) return "";
        Matcher m = Pattern.compile("access_token=([^&#\\s]+)").matcher(s);
        if (m.find()) {
            return m.group(1).trim();
        }
        if (s.startsWith("OAuth ")) s = s.substring(6).trim();
        if (s.startsWith("Bearer ")) s = s.substring(7).trim();
        return s.replaceAll("\\s+", "");
    }

    public static AccountInfo validateAccount(String rawToken) {
        String token = extractToken(rawToken);
        if (token.length() < 10) return null;
        try {
            JSONObject root = apiGet(token, "/account/status");
            if (root == null) return null;
            JSONObject res = root.optJSONObject("result");
            if (res == null) return null;
            JSONObject acc = res.optJSONObject("account");
            if (acc == null) return null;
            String uid = acc.optString("uid", "");
            if (uid.isEmpty()) return null;
            String login = acc.optString("login", uid);
            String display = acc.optString("displayName", "");
            if (display.isEmpty()) display = acc.optString("fullName", login);
            JSONObject plus = res.optJSONObject("plus");
            boolean hasPlus = plus != null && plus.optBoolean("hasPlus", false);
            return new AccountInfo(uid, login, display.isEmpty() ? login : display, hasPlus);
        } catch (Exception e) {
            return null;
        }
    }

    public static WaveBatch fetchWaveTracks(String token, String lastTrackFullId) {
        List<TrackItem> out = new ArrayList<>();
        String batchId = "";
        try {
            String path = "/rotor/station/user:onyourwave/tracks?settings2=true";
            if (lastTrackFullId != null && !lastTrackFullId.isEmpty()) {
                path += "&queue=" + URLEncoder.encode(lastTrackFullId, "UTF-8");
            }
            JSONObject root = apiGet(token, path);
            if (root == null) return new WaveBatch("", out);
            JSONObject res = root.optJSONObject("result");
            if (res == null) return new WaveBatch("", out);
            batchId = res.optString("batchId", "");
            JSONArray seq = res.optJSONArray("sequence");
            if (seq != null) {
                for (int i = 0; i < seq.length(); i++) {
                    JSONObject entry = seq.optJSONObject(i);
                    if (entry == null) continue;
                    TrackItem t = parseTrack(entry.optJSONObject("track"));
                    if (t != null) out.add(t);
                }
            }
        } catch (Exception ignored) {}
        return new WaveBatch(batchId, out);
    }

    private static String utcNowIso() {
        java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        sdf.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return sdf.format(new java.util.Date(System.currentTimeMillis() + serverClockOffsetSec * 1000L));
    }

    public static void sendWaveFeedback(String token, String batchId, String type, String trackFullId) {
        sendWaveFeedback(token, batchId, type, trackFullId, -1.0);
    }

    public static void sendWaveFeedback(String token, String batchId, String type,
                                        String trackFullId, double totalPlayedSeconds) {
        if (token == null || token.isEmpty() || type == null) return;
        try {
            String path = "/rotor/station/user:onyourwave/feedback";
            if (batchId != null && !batchId.isEmpty()) {
                path += "?batch-id=" + URLEncoder.encode(batchId, "UTF-8");
            }
            JSONObject body = new JSONObject();
            body.put("type", type);
            body.put("timestamp", utcNowIso());
            if ("radioStarted".equals(type)) {
                body.put("from", "mobile-home-rup_main-radio-default");
            }
            if (trackFullId != null && !trackFullId.isEmpty()) {
                body.put("trackId", trackFullId);
            }
            if (totalPlayedSeconds >= 0.0 && ("trackFinished".equals(type) || "skip".equals(type))) {
                body.put("totalPlayedSeconds", Math.round(totalPlayedSeconds * 10.0) / 10.0);
            }
            apiPostJson(token, path, body.toString());
        } catch (Exception ignored) {}
    }

    public static final class LikedIdsResult {
        public final List<String> orderedFullIds;
        public final Set<String> likedIds;

        public LikedIdsResult(List<String> orderedFullIds, Set<String> likedIds) {
            this.orderedFullIds = orderedFullIds;
            this.likedIds = likedIds;
        }
    }

    public static LikedIdsResult fetchAllLikedIds(String token, String uid) {
        List<String> ordered = new ArrayList<>();
        Set<String> likedIds = new HashSet<>();
        if (token == null || token.isEmpty() || uid == null || uid.isEmpty()) {
            return new LikedIdsResult(ordered, likedIds);
        }
        try {
            JSONObject root = apiGet(token, "/users/" + uid + "/likes/tracks");
            if (root == null) return new LikedIdsResult(ordered, likedIds);
            JSONObject res = root.optJSONObject("result");
            if (res == null) return new LikedIdsResult(ordered, likedIds);
            JSONObject lib = res.optJSONObject("library");
            if (lib == null) return new LikedIdsResult(ordered, likedIds);
            JSONArray tracks = lib.optJSONArray("tracks");
            if (tracks == null || tracks.length() == 0) return new LikedIdsResult(ordered, likedIds);

            for (int i = 0; i < tracks.length(); i++) {
                JSONObject item = tracks.optJSONObject(i);
                if (item == null) continue;
                String id = item.optString("id", "");
                String alb = item.optString("albumId", "");
                if (id.isEmpty()) continue;
                likedIds.add(id);
                ordered.add(alb.isEmpty() ? id : (id + ":" + alb));
            }
        } catch (Exception ignored) {}
        return new LikedIdsResult(ordered, likedIds);
    }

    public static List<TrackItem> fetchTracksByFullIds(String token, List<String> fullIds) {
        List<TrackItem> out = new ArrayList<>();
        if (token == null || token.isEmpty() || fullIds == null || fullIds.isEmpty()) return out;
        try {
            StringBuilder idsCsv = new StringBuilder();
            for (int i = 0; i < fullIds.size(); i++) {
                String fid = fullIds.get(i);
                if (fid == null || fid.isEmpty()) continue;
                if (idsCsv.length() > 0) idsCsv.append(',');
                idsCsv.append(fid);
            }
            if (idsCsv.length() == 0) return out;
            String form = "track-ids=" + URLEncoder.encode(idsCsv.toString(), "UTF-8");
            JSONObject meta = apiPostForm(token, "/tracks", form);
            if (meta != null) {
                JSONArray arr = meta.optJSONArray("result");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        TrackItem t = parseTrack(arr.optJSONObject(i));
                        if (t != null) out.add(t);
                    }
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    public static LikedResult fetchLikedTracks(String token, String uid, int maxTracks) {
        LikedIdsResult ids = fetchAllLikedIds(token, uid);
        if (ids.orderedFullIds.isEmpty() || maxTracks <= 0) {
            return new LikedResult(new ArrayList<>(), ids.likedIds);
        }
        int limit = Math.min(maxTracks, ids.orderedFullIds.size());
        List<TrackItem> tracks = fetchTracksByFullIds(token, ids.orderedFullIds.subList(0, limit));
        return new LikedResult(tracks, ids.likedIds);
    }

    public static boolean setTrackLiked(String token, String uid, String trackId, boolean like) {
        if (token == null || token.isEmpty() || uid == null || uid.isEmpty() || trackId == null || trackId.isEmpty()) {
            return false;
        }
        try {
            String path = "/users/" + uid + "/likes/tracks/" + (like ? "add-multiple" : "remove");
            String form = "track-ids=" + URLEncoder.encode(trackId, "UTF-8");
            return apiPostForm(token, path, form) != null;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean applyWaveSettings(String token, String moodEnergy, String diversity, String language) {
        if (token == null || token.isEmpty()) return false;
        try {
            JSONObject body = new JSONObject();
            body.put("type", "rotor");
            body.put("moodEnergy", (moodEnergy != null && !moodEnergy.isEmpty()) ? moodEnergy : "all");
            body.put("diversity", (diversity != null && !diversity.isEmpty()) ? diversity : "default");
            body.put("language", (language != null && !language.isEmpty()) ? language : "any");
            return apiPostJson(token, "/rotor/station/user:onyourwave/settings2", body.toString()) != null;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean dislikeTrack(String token, String uid, String trackId, String batchId, String trackFullId) {
        if (token == null || token.isEmpty() || trackId == null || trackId.isEmpty()) return false;
        boolean ok = false;
        try {
            if (uid != null && !uid.isEmpty()) {
                String form = "track-ids=" + URLEncoder.encode(trackId, "UTF-8");
                ok = apiPostForm(token, "/users/" + uid + "/dislikes/tracks/add-multiple", form) != null;
            }
            if (batchId != null && !batchId.isEmpty()) {
                sendWaveFeedback(token, batchId, "dislike", trackFullId);
                ok = true;
            }
        } catch (Exception ignored) {}
        return ok;
    }

    public static List<PlaylistInfo> fetchPersonalPlaylists(String token) {
        List<PlaylistInfo> out = new ArrayList<>();
        if (token == null || token.isEmpty()) return out;
        try {
            JSONObject root = apiGet(token, "/landing3?blocks=personal-playlists,chart");
            if (root == null) return out;
            JSONObject res = root.optJSONObject("result");
            if (res == null) return out;
            JSONArray blocks = res.optJSONArray("blocks");
            if (blocks == null) return out;
            for (int b = 0; b < blocks.length(); b++) {
                JSONObject blk = blocks.optJSONObject(b);
                if (blk == null) continue;
                String bType = blk.optString("type", "");
                JSONArray entities = blk.optJSONArray("entities");
                if (entities == null) continue;
                if ("personal-playlists".equals(bType)) {
                    for (int i = 0; i < entities.length(); i++) {
                        JSONObject ent = entities.optJSONObject(i);
                        if (ent == null) continue;
                        JSONObject data = ent.optJSONObject("data");
                        if (data == null) continue;
                        JSONObject pl = data.optJSONObject("data");
                        if (pl == null) continue;
                        PlaylistInfo info = parsePlaylistObject(pl, "", I18n.t("Для вас", "For you"));
                        if (info != null) out.add(info);
                    }
                } else if ("chart".equals(bType)) {
                    JSONObject data = blk.optJSONObject("data");
                    if (data != null && data.optJSONObject("chart") != null) {
                        PlaylistInfo ch = parsePlaylistObject(data.optJSONObject("chart"), "yamusic-top",
                                I18n.t("Чарт Яндекс Музыки", "Top Chart"));
                        if (ch != null) out.add(ch);
                    }
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static PlaylistInfo parsePlaylistObject(JSONObject o, String fallbackUid, String defaultSub) {
        if (o == null) return null;
        String kind = o.optString("kind", "");
        String title = o.optString("title", "").trim();
        int count = o.optInt("trackCount", 0);
        if (kind.isEmpty() || title.isEmpty()) return null;
        String ownerUid = fallbackUid;
        JSONObject owner = o.optJSONObject("owner");
        if (owner != null && !owner.optString("uid", "").isEmpty()) {
            ownerUid = owner.optString("uid", fallbackUid);
        }
        String cover = extractPlaylistCover(o);
        String sub = count > 0
                ? (count + I18n.t(" треков", " tracks"))
                : (defaultSub != null ? defaultSub : "");
        return new PlaylistInfo(ownerUid, kind, title, sub, cover, count);
    }

    private static String extractPlaylistCover(JSONObject o) {
        if (o == null) return "";
        JSONObject cov = o.optJSONObject("cover");
        if (cov != null) {
            String u = cov.optString("uri", "").trim();
            if (!u.isEmpty()) return u;
            JSONArray items = cov.optJSONArray("itemsUri");
            if (items != null && items.length() > 0) {
                String u0 = items.optString(0, "").trim();
                if (!u0.isEmpty()) return u0;
            }
        }
        String og = o.optString("ogImage", "").trim();
        return og;
    }

    public static List<PlaylistInfo> fetchPlaylists(String token, String uid) {
        List<PlaylistInfo> out = new ArrayList<>();
        if (token == null || token.isEmpty() || uid == null || uid.isEmpty()) return out;
        try {
            JSONObject root = apiGet(token, "/users/" + uid + "/playlists/list");
            if (root == null) return out;
            JSONArray arr = root.optJSONArray("result");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    PlaylistInfo info = parsePlaylistObject(o, uid, "");
                    if (info != null && info.trackCount > 0) {
                        out.add(info);
                    }
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    public static List<TrackItem> fetchPlaylistTracks(String token, String ownerUid, String kind) {
        List<TrackItem> out = new ArrayList<>();
        try {
            JSONObject root = apiGet(token, "/users/" + ownerUid + "/playlists/" + kind);
            if (root == null) return out;
            JSONObject res = root.optJSONObject("result");
            if (res == null) return out;
            JSONArray tracks = res.optJSONArray("tracks");
            if (tracks != null) {
                for (int i = 0; i < tracks.length(); i++) {
                    JSONObject entry = tracks.optJSONObject(i);
                    if (entry == null) continue;
                    TrackItem t = parseTrack(entry.optJSONObject("track"));
                    if (t != null) out.add(t);
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    public static List<TrackItem> searchTracks(String token, String query) {
        List<TrackItem> out = new ArrayList<>();
        if (token == null || token.isEmpty() || query == null || query.trim().length() < 2) return out;
        try {
            String path = "/search?type=track&page=0&text=" + URLEncoder.encode(query.trim(), "UTF-8");
            JSONObject root = apiGet(token, path);
            if (root == null) return out;
            JSONObject res = root.optJSONObject("result");
            if (res == null) return out;
            JSONObject tracksObj = res.optJSONObject("tracks");
            if (tracksObj == null) return out;
            JSONArray arr = tracksObj.optJSONArray("results");
            if (arr != null) {
                for (int i = 0; i < arr.length() && i < 20; i++) {
                    TrackItem t = parseTrack(arr.optJSONObject(i));
                    if (t != null) out.add(t);
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    /**
     * Resolves a trackId into a direct signed HTTPS MP3/AAC streaming URL playable by native MediaPlayer.
     */
    public static String resolveStreamUrl(String token, String trackId) {
        return resolveStreamUrl(token, trackId, true);
    }

    public static String resolveStreamUrl(String token, String trackId, boolean highQuality) {
        if (token == null || token.isEmpty() || trackId == null || trackId.isEmpty()) return null;
        try {
            JSONObject info = apiGet(token, "/tracks/" + trackId + "/download-info");
            if (info == null) return null;
            JSONArray arr = info.optJSONArray("result");
            if (arr == null || arr.length() == 0) return null;

            String bestUrl = null;
            int bestScore = -1;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String codec = o.optString("codec", "").toLowerCase(Locale.US);
                int bitrate = o.optInt("bitrateInKbps", 0);
                String dlUrl = o.optString("downloadInfoUrl", "");
                if (dlUrl.isEmpty()) continue;
                int score = highQuality ? bitrate : (400 - Math.abs(bitrate - 192));
                if ("mp3".equals(codec)) score += 1000;
                else if ("aac".equals(codec)) score += 600;
                if (score > bestScore) {
                    bestScore = score;
                    bestUrl = dlUrl;
                }
            }
            if (bestUrl == null) return null;

            String metaUrl = bestUrl + (bestUrl.contains("?") ? "&format=json" : "?format=json");
            String raw = httpRawGet(metaUrl, token);
            if (raw == null || raw.isEmpty()) return null;

            String host, path, ts, s;
            if (raw.trim().startsWith("{")) {
                JSONObject d = new JSONObject(raw);
                host = d.optString("host", "");
                path = d.optString("path", "");
                ts = d.optString("ts", "");
                s = d.optString("s", "");
            } else {
                host = extractXmlTag(raw, "host");
                path = extractXmlTag(raw, "path");
                ts = extractXmlTag(raw, "ts");
                s = extractXmlTag(raw, "s");
            }
            if (host.isEmpty() || path.isEmpty() || ts.isEmpty() || s.isEmpty()) return null;

            String trimmedPath = path.startsWith("/") ? path.substring(1) : path;
            String sign = md5Hex(SIGN_SALT + trimmedPath + s);
            String fullPath = path.startsWith("/") ? path : ("/" + path);
            return "https://" + host + "/get-mp3/" + sign + "/" + ts + fullPath;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Fetches official time-synced LRC lyrics from Yandex Music (/tracks/{id}/lyrics?format=LRC)
     * signed with HMAC-SHA256 + downloads the UTF-8 LRC file from Yandex CDN.
     */
    public static String fetchTrackSyncedLrc(String token, String trackId) {
        if (token == null || token.isEmpty() || trackId == null || trackId.isEmpty()) return "";
        try {
            String numericId = trackId.contains(":") ? trackId.substring(0, trackId.indexOf(':')) : trackId.trim();
            if (numericId.isEmpty()) return "";
            long ts = (System.currentTimeMillis() / 1000L) + serverClockOffsetSec;
            String msg = numericId + ts;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(LYRICS_HMAC_KEY.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String sign = Base64.encodeToString(mac.doFinal(msg.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);

            String path = "/tracks/" + numericId + "/lyrics?format=LRC&timeStamp=" + ts
                    + "&sign=" + URLEncoder.encode(sign, "UTF-8");
            JSONObject root = apiGet(token, path);
            if (root == null) return "";
            JSONObject res = root.optJSONObject("result");
            if (res == null) return "";
            String dlUrl = res.optString("downloadUrl", "").trim();
            if (dlUrl.isEmpty()) return "";
            String lrc = httpPlainGet(dlUrl);
            return lrc != null ? lrc.trim() : "";
        } catch (Exception e) {
            return "";
        }
    }

    public static String fetchTrackPlainLyrics(String token, String trackId) {
        if (token == null || token.isEmpty() || trackId == null || trackId.isEmpty()) return "";
        try {
            JSONObject root = apiGet(token, "/tracks/" + trackId + "/supplement");
            if (root == null) return "";
            JSONObject res = root.optJSONObject("result");
            if (res == null) return "";
            JSONObject lyr = res.optJSONObject("lyrics");
            if (lyr == null) return "";
            return lyr.optString("fullLyrics", "").trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static String httpPlainGet(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(7000);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            if (conn.getResponseCode() >= 200 && conn.getResponseCode() < 300) {
                return readAll(conn.getInputStream());
            }
        } catch (Exception ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
        return null;
    }

    private static final java.util.Map<String, Bitmap> THUMB_CACHE = java.util.Collections.synchronizedMap(
            new java.util.LinkedHashMap<String, Bitmap>(32, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<String, Bitmap> eldest) {
                    return size() > 36;
                }
            });

    public static Bitmap getCachedThumb(String coverUri) {
        if (coverUri == null || coverUri.isEmpty()) return null;
        Bitmap b = THUMB_CACHE.get(coverUri);
        return (b != null && !b.isRecycled()) ? b : null;
    }

    public static Bitmap downloadThumbBitmap(String coverUri, int sizePx) {
        if (coverUri == null || coverUri.isEmpty()) return null;
        Bitmap cached = getCachedThumb(coverUri);
        if (cached != null) return cached;
        Bitmap fresh = downloadCoverBitmap(coverUri, sizePx);
        if (fresh != null) THUMB_CACHE.put(coverUri, fresh);
        return fresh;
    }

    public static void clearThumbCache() {
        THUMB_CACHE.clear();
    }

    public static Bitmap downloadCoverBitmap(String coverUri, int sizePx) {
        if (coverUri == null || coverUri.isEmpty()) return null;
        HttpURLConnection conn = null;
        try {
            String url = coverUri.startsWith("http") ? coverUri : ("https://" + coverUri);
            String targetDim = sizePx >= 360 ? "400x400" : "200x200";
            url = url.replace("%%", targetDim);
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(7000);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            if (conn.getResponseCode() != 200) return null;
            try (InputStream is = conn.getInputStream()) {
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
                Bitmap bmp = BitmapFactory.decodeStream(is, null, opts);
                if (bmp == null) return null;
                if (bmp.getWidth() > sizePx || bmp.getHeight() > sizePx) {
                    Bitmap scaled = Bitmap.createScaledBitmap(bmp, sizePx, sizePx, true);
                    if (scaled != bmp) bmp.recycle();
                    return scaled;
                }
                return bmp;
            }
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static TrackItem parseTrack(JSONObject o) {
        if (o == null) return null;
        String id = o.optString("id", "");
        String title = o.optString("title", "").trim();
        if (id.isEmpty() || title.isEmpty()) return null;
        if (!o.optBoolean("available", true)) return null;

        String version = o.optString("version", "").trim();
        if (!version.isEmpty()) title = title + " (" + version + ")";

        StringBuilder artists = new StringBuilder();
        JSONArray aArr = o.optJSONArray("artists");
        if (aArr != null) {
            for (int i = 0; i < aArr.length(); i++) {
                JSONObject ao = aArr.optJSONObject(i);
                if (ao == null) continue;
                String n = ao.optString("name", "").trim();
                if (!n.isEmpty()) {
                    if (artists.length() > 0) artists.append(", ");
                    artists.append(n);
                }
            }
        }

        String albumId = "";
        JSONArray albums = o.optJSONArray("albums");
        if (albums != null && albums.length() > 0) {
            JSONObject alb = albums.optJSONObject(0);
            if (alb != null) albumId = alb.optString("id", "");
        }

        String cover = o.optString("coverUri", "");
        if (cover.isEmpty()) cover = o.optString("ogImage", "");
        String videoUri = o.optString("backgroundVideoUri", "").trim();
        if (!videoUri.isEmpty() && !videoUri.startsWith("http")) {
            videoUri = "https://" + videoUri;
        }
        long dur = o.optLong("durationMs", 0L);
        return new TrackItem(id, albumId, title, artists.toString(), cover, videoUri, dur);
    }

    private static JSONObject apiGet(String token, String path) {
        String raw = httpRawGet(API_BASE + path, token);
        if (raw == null || raw.isEmpty()) return null;
        try { return new JSONObject(raw); } catch (Exception e) { return null; }
    }

    private static String httpRawGet(String urlStr, String token) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(7000);
            conn.setReadTimeout(8000);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Authorization", "OAuth " + token);
            conn.setRequestProperty("X-Yandex-Music-Client", CLIENT_HEADER);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setRequestProperty("Accept", "application/json");
            int code = conn.getResponseCode();
            long srvDate = conn.getDate();
            if (srvDate > 0L) {
                serverClockOffsetSec = (srvDate / 1000L) - (System.currentTimeMillis() / 1000L);
            }
            if (code >= 200 && code < 300) {
                return readAll(conn.getInputStream());
            }
        } catch (Exception ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
        return null;
    }

    private static JSONObject apiPostForm(String token, String path, String formBody) {
        return apiPost(token, path, "application/x-www-form-urlencoded; charset=utf-8", formBody);
    }

    private static JSONObject apiPostJson(String token, String path, String jsonBody) {
        return apiPost(token, path, "application/json; charset=utf-8", jsonBody);
    }

    private static JSONObject apiPost(String token, String path, String contentType, String body) {
        HttpURLConnection conn = null;
        try {
            byte[] payload = body.getBytes(StandardCharsets.UTF_8);
            conn = (HttpURLConnection) new URL(API_BASE + path).openConnection();
            conn.setConnectTimeout(7000);
            conn.setReadTimeout(8000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Authorization", "OAuth " + token);
            conn.setRequestProperty("X-Yandex-Music-Client", CLIENT_HEADER);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            conn.setRequestProperty("Content-Type", contentType);
            conn.setFixedLengthStreamingMode(payload.length);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
            }
            if (conn.getResponseCode() >= 200 && conn.getResponseCode() < 300) {
                String raw = readAll(conn.getInputStream());
                return raw != null && !raw.isEmpty() ? new JSONObject(raw) : new JSONObject();
            }
        } catch (Exception ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
        return null;
    }

    private static String readAll(InputStream is) throws Exception {
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(line);
            }
            return sb.toString();
        }
    }

    private static String extractXmlTag(String xml, String tag) {
        Matcher m = Pattern.compile("<" + tag + ">([^<]+)</" + tag + ">").matcher(xml);
        return m.find() ? m.group(1).trim() : "";
    }

    private static String md5Hex(String s) throws Exception {
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] digest = md.digest(s.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(32);
        for (byte b : digest) {
            sb.append(Character.forDigit((b >>> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
