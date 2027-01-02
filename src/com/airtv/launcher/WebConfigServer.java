package com.airtv.launcher;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * On-demand zero-dependency local Wi-Fi HTTP configurator (0% CPU & 0 open ports when closed).
 * Supports:
 * - Zero-OOM streaming Wi-Fi APK installer from phone (up to 250 MB using only 16 KB buffer!)
 * - Native Yandex Music OAuth connect, phone-keyboard Track Search, My Wave mood/character/lang tuner,
 *   5-band EQ, Sleep Timer, Likes & playback controls + custom TV Radio
 * - Themes, downscaled custom wallpapers (up to 16 MB phone photos), columns 3-6, accents, city, apps, JSON backup
 * - VPN-safe LAN IPv4 discovery (skips tun/wg/ppp VPN tunnels so QR always points to real Wi-Fi/Ethernet IP!)
 */
public final class WebConfigServer {

    public interface StatusListener {
        void onClientConnected(String clientIp);
    }

    private static final int DEFAULT_PORT = 8765;
    private static final int MAX_BODY_BYTES = 6 * 1024 * 1024;
    private static final int MAX_WALLPAPER_BYTES = 16 * 1024 * 1024;
    private static final long MAX_APK_BYTES = 260L * 1024L * 1024L;

    private final MainActivity host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final String token;
    private final StatusListener statusListener;

    private volatile ServerSocket serverSocket;
    private volatile boolean running;
    private Thread acceptThread;
    private int boundPort;
    private volatile List<YandexMusicApi.TrackItem> lastPhoneSearchTracks = Collections.emptyList();
    private volatile String lastPhoneSearchQuery = "";

    public WebConfigServer(MainActivity host, StatusListener statusListener) {
        this.host = host;
        this.statusListener = statusListener;
        this.token = String.format(Locale.US, "%04d", 1000 + new Random().nextInt(9000));
    }

    public String start() {
        stop();
        try {
            try {
                serverSocket = new ServerSocket(DEFAULT_PORT);
            } catch (IOException busy) {
                serverSocket = new ServerSocket(0);
            }
            boundPort = serverSocket.getLocalPort();
            running = true;
            acceptThread = new Thread(this::acceptLoop, "airtv-webcfg");
            acceptThread.setDaemon(true);
            acceptThread.start();
            String ip = findLocalIpv4();
            if (ip == null) ip = "127.0.0.1";
            return "http://" + ip + ":" + boundPort + "/" + token;
        } catch (Exception e) {
            stop();
            return "";
        }
    }

    public void stop() {
        running = false;
        ServerSocket ss = serverSocket;
        serverSocket = null;
        if (ss != null) {
            try { ss.close(); } catch (Exception ignored) {}
        }
    }

    private void acceptLoop() {
        while (running) {
            ServerSocket ss = serverSocket;
            if (ss == null) break;
            try {
                Socket client = ss.accept();
                client.setSoTimeout(30000);
                Thread worker = new Thread(() -> handleClient(client), "airtv-web-req");
                worker.setDaemon(true);
                worker.start();
            } catch (Exception ignored) {
                if (!running) break;
            }
        }
    }

    private void handleClient(Socket sock) {
        try (Socket s = sock) {
            InputStream in = new BufferedInputStream(s.getInputStream(), 16384);
            OutputStream out = s.getOutputStream();

            String reqLine = readLine(in);
            if (reqLine == null || reqLine.isEmpty()) return;
            String[] parts = reqLine.split(" ");
            if (parts.length < 2) return;
            String method = parts[0].toUpperCase(Locale.US);
            String fullPath = parts[1];

            long contentLength = 0L;
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    String key = line.substring(0, colon).trim().toLowerCase(Locale.US);
                    if ("content-length".equals(key)) {
                        try { contentLength = Long.parseLong(line.substring(colon + 1).trim()); } catch (Exception ignored) {}
                    }
                }
            }

            String query = "";
            String path = fullPath;
            int qIdx = fullPath.indexOf('?');
            if (qIdx >= 0) {
                path = fullPath.substring(0, qIdx);
                query = fullPath.substring(qIdx + 1);
            }

            String prefix = "/" + token;
            if (!path.equals(prefix) && !path.startsWith(prefix + "/")) {
                sendText(out, 403, "text/plain; charset=utf-8", "AirTV Web Config: scan QR on TV");
                return;
            }

            String clientIp = s.getInetAddress() != null ? s.getInetAddress().getHostAddress() : "";
            if (statusListener != null && !clientIp.isEmpty()) {
                main.post(() -> statusListener.onClientConnected(clientIp));
            }

            String sub = path.length() > prefix.length() ? path.substring(prefix.length()) : "/";

            // Stream large APK uploads straight to disk (16 KB RAM buffer, never allocates byte[] in heap!)
            if ("/api/install-apk".equals(sub) && "POST".equals(method)) {
                handleStreamApkInstall(in, contentLength, out);
                return;
            }

            // Stream large phone wallpapers (up to 16 MB) to temp file and downscale cleanly to 1080p
            if ("/api/wallpaper".equals(sub) && "POST".equals(method)) {
                handleStreamWallpaper(in, contentLength, out);
                return;
            }

            // Stream custom 16:9 app poster image (up to 16 MB -> downscaled to 480x270 JPEG)
            if ("/api/app/poster".equals(sub) && "POST".equals(method)) {
                handleStreamAppPoster(in, contentLength, extractQueryParam(query, "pkg"), out);
                return;
            }

            if (contentLength > MAX_BODY_BYTES) {
                sendText(out, 413, "application/json; charset=utf-8", "{\"ok\":false,\"error\":\"Файл слишком большой (макс. 6 МБ)\"}");
                return;
            }
            int lenInt = (int) Math.max(0L, contentLength);
            byte[] body = new byte[lenInt];
            int off = 0;
            while (off < lenInt) {
                int r = in.read(body, off, lenInt - off);
                if (r < 0) break;
                off += r;
            }

            if (sub.isEmpty() || "/".equals(sub)) {
                sendText(out, 200, "text/html; charset=utf-8", buildMobileHtml(prefix));
            } else if ("/api/state".equals(sub) && "GET".equals(method)) {
                sendText(out, 200, "application/json; charset=utf-8", buildStateJson());
            } else if ("/api/settings".equals(sub) && "POST".equals(method)) {
                handleUpdateSettings(new String(body, StandardCharsets.UTF_8));
                sendText(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
            } else if ("/api/app".equals(sub) && "POST".equals(method)) {
                handleAppAction(new String(body, StandardCharsets.UTF_8));
                sendText(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
            } else if ("/api/app/poster".equals(sub) && "DELETE".equals(method)) {
                String pkg = extractQueryParam(query, "pkg");
                if (!pkg.isEmpty()) {
                    AppRepository.deleteCustomPoster(host, pkg);
                    main.post(() -> {
                        host.getAppRepository().trimMemory();
                        host.rebuildAppSections(null);
                    });
                }
                sendText(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
            } else if ("/api/category".equals(sub) && "POST".equals(method)) {
                handleCategoryAction(new String(body, StandardCharsets.UTF_8));
                sendText(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
            } else if ("/api/city".equals(sub) && "GET".equals(method)) {
                sendText(out, 200, "application/json; charset=utf-8", handleSearchCity(query));
            } else if ("/api/city".equals(sub) && "POST".equals(method)) {
                handleSetCity(new String(body, StandardCharsets.UTF_8));
                sendText(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
            } else if ("/api/wallpaper".equals(sub) && "DELETE".equals(method)) {
                handleClearWallpaper();
                sendText(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
            } else if ("/api/yandex/auth".equals(sub) && "POST".equals(method)) {
                sendText(out, 200, "application/json; charset=utf-8", handleYandexAuth(new String(body, StandardCharsets.UTF_8)));
            } else if ("/api/yandex/auth".equals(sub) && "DELETE".equals(method)) {
                AirAudioService.stopPlayback(host);
                host.getPrefs().clearYandexAccount();
                sendText(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
            } else if ("/api/music/search".equals(sub) && "GET".equals(method)) {
                sendText(out, 200, "application/json; charset=utf-8", handleMusicSearch(query));
            } else if ("/api/music/cmd".equals(sub) && "POST".equals(method)) {
                handleMusicCommand(new String(body, StandardCharsets.UTF_8));
                sendText(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
            } else if ("/api/radio/add".equals(sub) && "POST".equals(method)) {
                boolean ok = handleAddRadio(new String(body, StandardCharsets.UTF_8));
                sendText(out, ok ? 200 : 400, "application/json; charset=utf-8", ok ? "{\"ok\":true}" : "{\"ok\":false}");
            } else if ("/api/radio/remove".equals(sub) && "POST".equals(method)) {
                handleRemoveRadio(new String(body, StandardCharsets.UTF_8));
                sendText(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
            } else if ("/api/backup".equals(sub) && "GET".equals(method)) {
                boolean full = "1".equals(extractQueryParam(query, "full"));
                byte[] jsonBytes = host.getPrefs().exportToJson(host, full).getBytes(StandardCharsets.UTF_8);
                String hdr = "HTTP/1.1 200 OK\r\n"
                        + "Content-Type: application/json; charset=utf-8\r\n"
                        + "Content-Disposition: attachment; filename=\"airtv-backup.json\"\r\n"
                        + "Content-Length: " + jsonBytes.length + "\r\n"
                        + "Connection: close\r\n\r\n";
                out.write(hdr.getBytes(StandardCharsets.US_ASCII));
                out.write(jsonBytes);
                out.flush();
            } else if ("/api/backup".equals(sub) && "POST".equals(method)) {
                boolean ok = host.getPrefs().importFromJson(host, new String(body, StandardCharsets.UTF_8));
                if (ok) {
                    main.post(() -> {
                        I18n.apply(host.getPrefs());
                        Ui.applyAccent(host.getPrefs());
                        host.reloadKeyBindings();
                        host.applyShellPadding();
                        host.applySeniorUiSizing();
                        host.applyThemeBackground();
                        host.rebuildTopModules();
                        host.reloadApps(null);
                    });
                }
                sendText(out, ok ? 200 : 400, "application/json; charset=utf-8", ok ? "{\"ok\":true}" : "{\"ok\":false}");
            } else {
                sendText(out, 404, "text/plain", "Not found");
            }
        } catch (Exception ignored) {}
    }

    /**
     * Streams uploaded .apk directly from socket to cacheDir/airtv-sideload.apk using a 16 KB buffer,
     * validates PK ZIP magic header, and triggers Android's native Package Installer via AirFileProvider.
     */
    private void handleStreamApkInstall(InputStream in, long contentLength, OutputStream out) throws IOException {
        if (contentLength < 4096 || contentLength > MAX_APK_BYTES) {
            sendText(out, 400, "application/json; charset=utf-8",
                    "{\"ok\":false,\"error\":\"Invalid APK file size (max 250 MB)\"}");
            return;
        }
        File dst = AirFileProvider.getSideloadApkFile(host);
        File tmp = new File(host.getCacheDir(), "airtv-sideload.tmp");
        long written = 0L;
        boolean validZipMagic = false;
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            byte[] buf = new byte[16384];
            long remaining = contentLength;
            while (remaining > 0) {
                int toRead = (int) Math.min(buf.length, remaining);
                int r = in.read(buf, 0, toRead);
                if (r < 0) break;
                if (written == 0 && r >= 2) {
                    validZipMagic = (buf[0] == 'P' && buf[1] == 'K');
                }
                fos.write(buf, 0, r);
                written += r;
                remaining -= r;
            }
        } catch (Exception e) {
            if (tmp.exists()) tmp.delete();
            sendText(out, 500, "application/json; charset=utf-8", "{\"ok\":false,\"error\":\"Upload interrupted\"}");
            return;
        }

        if (!validZipMagic || written < contentLength) {
            if (tmp.exists()) tmp.delete();
            sendText(out, 400, "application/json; charset=utf-8",
                    "{\"ok\":false,\"error\":\"File is not a valid Android .apk\"}");
            return;
        }
        if (dst.exists()) dst.delete();
        if (!tmp.renameTo(dst)) {
            if (tmp.exists()) tmp.delete();
            sendText(out, 500, "application/json; charset=utf-8", "{\"ok\":false,\"error\":\"Could not save APK\"}");
            return;
        }

        final String sizeLabel = String.format(Locale.US, "%.1f", written / (1024.0 * 1024.0));
        main.post(() -> {
            try {
                Uri uri = AirFileProvider.getSideloadApkUri();
                Intent install = new Intent(Intent.ACTION_VIEW);
                install.setDataAndType(uri, "application/vnd.android.package-archive");
                install.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                host.startActivity(install);
                Toast.makeText(host, I18n.t("Открыт установщик APK (", "APK installer opened (") + sizeLabel + " MB)",
                        Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                Toast.makeText(host, I18n.t("Разрешите установку APK для AirTV в настройках ТВ",
                        "Allow unknown apps for AirTV in TV settings"), Toast.LENGTH_LONG).show();
            }
        });
        sendText(out, 200, "application/json; charset=utf-8",
                "{\"ok\":true,\"sizeMb\":\"" + sizeLabel + "\"}");
    }

    private String handleYandexAuth(String body) {
        try {
            JSONObject o = new JSONObject(body);
            String raw = o.optString("token", "");
            String tok = YandexMusicApi.extractToken(raw);
            YandexMusicApi.AccountInfo info = YandexMusicApi.validateAccount(tok);
            if (info == null) {
                return "{\"ok\":false,\"error\":\"Неверный токен или нет доступа к api.music.yandex.net\"}";
            }
            host.getPrefs().setYandexAccount(tok, info.uid, info.displayName);
            JSONObject res = new JSONObject();
            res.put("ok", true);
            res.put("login", info.displayName);
            res.put("hasPlus", info.hasPlus);
            return res.toString();
        } catch (Exception e) {
            return "{\"ok\":false,\"error\":\"Auth failed\"}";
        }
    }

    private String handleMusicSearch(String query) {
        String q = extractQueryParam(query, "q");
        JSONArray arr = new JSONArray();
        if (q.trim().length() < 2) return "[]";
        String token = host.getPrefs().getYandexToken();
        if (token.isEmpty()) return "[]";
        List<YandexMusicApi.TrackItem> found = YandexMusicApi.searchTracks(token, q);
        lastPhoneSearchTracks = found;
        lastPhoneSearchQuery = q.trim();
        for (int i = 0; i < found.size(); i++) {
            YandexMusicApi.TrackItem t = found.get(i);
            try {
                JSONObject o = new JSONObject();
                o.put("idx", i);
                o.put("title", t.title);
                o.put("artist", t.artist);
                long sec = Math.max(0L, t.durationMs / 1000L);
                o.put("dur", sec > 0 ? String.format(Locale.US, "%d:%02d", sec / 60L, sec % 60L) : "");
                arr.put(o);
            } catch (Exception ignored) {}
        }
        return arr.toString();
    }

    private void handleMusicCommand(String body) {
        try {
            JSONObject o = new JSONObject(body);
            String cmd = o.optString("cmd", "");
            if ("wave".equals(cmd)) {
                AirAudioService.playYandexWave(host);
            } else if ("likes".equals(cmd)) {
                AirAudioService.playYandexLikes(host);
            } else if ("radio".equals(cmd)) {
                AirAudioService.playRadioStation(host, o.optInt("idx", 0));
            } else if ("playSearch".equals(cmd)) {
                int idx = o.optInt("idx", 0);
                List<YandexMusicApi.TrackItem> list = lastPhoneSearchTracks;
                if (list != null && idx >= 0 && idx < list.size()) {
                    AirAudioService.playYandexTrackList(host,
                            lastPhoneSearchQuery.isEmpty() ? I18n.t("Поиск", "Search") : lastPhoneSearchQuery,
                            list, idx);
                }
            } else if ("waveCfg".equals(cmd)) {
                String mood = o.optString("mood", host.getPrefs().getWaveMood());
                String div = o.optString("div", host.getPrefs().getWaveDiversity());
                String lang = o.optString("lang", host.getPrefs().getWaveLang());
                AirAudioService.applyWaveSettingsAndRestart(host, mood, div, lang);
            } else if ("eq".equals(cmd)) {
                AirAudioService.applyEqualizerPreset(host, o.optInt("preset", 0));
            } else if ("sleep".equals(cmd)) {
                AirAudioService.setSleepTimerMinutes(host, o.optInt("min", 0));
            } else if ("openPlayer".equals(cmd)) {
                main.post(() -> host.showOverlay(NowPlayingOverlay.build(host, host), null));
            } else if ("toggle".equals(cmd)) {
                MediaControlHub.get().togglePlayPause(host);
            } else if ("next".equals(cmd)) {
                MediaControlHub.get().skipNext(host);
            } else if ("prev".equals(cmd)) {
                MediaControlHub.get().skipPrevious(host);
            } else if ("like".equals(cmd)) {
                MediaControlHub.get().toggleLike(host);
            } else if ("stop".equals(cmd)) {
                AirAudioService.stopPlayback(host);
            }
        } catch (Exception ignored) {}
    }

    private boolean handleAddRadio(String body) {
        try {
            JSONObject o = new JSONObject(body);
            String name = o.optString("name", "").trim();
            String url = o.optString("url", "").trim();
            if (!url.startsWith("https://")) return false;
            host.getPrefs().addCustomRadioStation(name, url);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void handleRemoveRadio(String body) {
        try {
            JSONObject o = new JSONObject(body);
            host.getPrefs().removeCustomRadioStation(o.optInt("index", -1));
        } catch (Exception ignored) {}
    }

    private String buildStateJson() {
        try {
            Prefs p = host.getPrefs();
            JSONObject root = new JSONObject();
            root.put("version", SettingsBackup.CURRENT_VERSION);
            root.put("theme", p.getThemeId());
            root.put("accent", p.getAccentId());
            root.put("columns", p.getColumns());
            root.put("hideLabels", p.isHideCardLabels());
            root.put("overscan", p.isOverscanSafe());
            root.put("darkCards", p.isDarkCards());
            root.put("reactiveGlow", p.isReactiveGlow());
            root.put("digitShortcuts", p.isDigitShortcuts());
            root.put("showDigitBadges", p.isShowDigitBadges());
            root.put("minimalMode", p.isMinimalMode());
            root.put("seniorLargeUi", p.isSeniorLargeUi());
            root.put("kidsMode", p.isKidsMode());
            root.put("lang", p.getLangMode());
            root.put("city", p.getWeatherCity());
            root.put("hasWallpaper", !p.getWallpaperPath().isEmpty());
            root.put("ymConnected", p.hasYandexToken());
            root.put("ymLogin", p.getYandexLogin());
            root.put("waveMood", p.getWaveMood());
            root.put("waveDiv", p.getWaveDiversity());
            root.put("waveLang", p.getWaveLang());
            root.put("eqPreset", p.getEqPreset());
            root.put("sleepMin", AirAudioService.getSleepTimerRemainingMin());
            JSONArray eqArr = new JSONArray();
            for (int i = 0; i < Prefs.EQ_COUNT; i++) eqArr.put(Prefs.eqPresetName(i));
            root.put("eqNames", eqArr);

            MediaControlHub.TrackState ts = MediaControlHub.get().getState();
            JSONObject np = new JSONObject();
            np.put("active", ts.active);
            np.put("playing", ts.playing);
            np.put("title", ts.title);
            np.put("artist", ts.artist);
            np.put("canLike", ts.canLike);
            np.put("liked", ts.liked);
            root.put("nowPlaying", np);

            JSONArray radioArr = new JSONArray();
            List<YandexMusicApi.RadioStation> stations = YandexMusicApi.getAllRadioStations(p);
            for (int i = 0; i < stations.size(); i++) {
                YandexMusicApi.RadioStation rs = stations.get(i);
                JSONObject ro = new JSONObject();
                ro.put("idx", i);
                ro.put("name", rs.name);
                ro.put("genre", rs.genre);
                ro.put("custom", rs.custom);
                ro.put("customIndex", rs.customIndex);
                radioArr.put(ro);
            }
            root.put("radio", radioArr);

            JSONArray themes = new JSONArray();
            for (int i = 0; i < Prefs.THEME_COUNT; i++) themes.put(Prefs.themeName(i));
            root.put("themes", themes);

            JSONArray accents = new JSONArray();
            for (int i = 0; i < Prefs.ACCENT_COUNT; i++) {
                JSONObject ao = new JSONObject();
                ao.put("name", Prefs.accentName(i));
                ao.put("hex", String.format("#%06X", Prefs.accentColor(i) & 0xFFFFFF));
                accents.put(ao);
            }
            root.put("accents", accents);

            List<String> pinned = p.getPinnedPackages();
            Set<String> hidden = p.getHiddenPackages();
            JSONArray apps = new JSONArray();
            for (AppModel a : host.getAppRepository().getCachedApps()) {
                JSONObject ao = new JSONObject();
                ao.put("pkg", a.packageName);
                ao.put("label", a.label);
                ao.put("pinned", pinned.contains(a.packageName));
                ao.put("pinIndex", pinned.indexOf(a.packageName));
                ao.put("hidden", hidden.contains(a.packageName));
                ao.put("hasPoster", AppRepository.hasCustomPoster(host, a.packageName));
                apps.put(ao);
            }
            root.put("apps", apps);

            JSONArray catsArr = new JSONArray();
            for (Prefs.CategoryRow c : p.getCategories()) {
                JSONObject co = new JSONObject();
                co.put("id", c.id);
                co.put("name", c.name);
                JSONArray pa = new JSONArray();
                for (String pkg : c.packages) pa.put(pkg);
                co.put("packages", pa);
                catsArr.put(co);
            }
            root.put("categories", catsArr);
            return root.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    private void handleUpdateSettings(String body) {
        try {
            JSONObject o = new JSONObject(body);
            Prefs p = host.getPrefs();
            boolean rebuildGrid = false;
            boolean rebuildTop = false;
            if (o.has("theme")) p.setThemeId(o.getInt("theme"));
            if (o.has("accent")) { p.setAccentId(o.getInt("accent")); rebuildTop = true; rebuildGrid = true; }
            if (o.has("columns")) { p.setColumns(o.getInt("columns")); rebuildGrid = true; }
            if (o.has("hideLabels")) { p.setHideCardLabels(o.getBoolean("hideLabels")); rebuildGrid = true; }
            if (o.has("overscan")) { p.setOverscanSafe(o.getBoolean("overscan")); rebuildGrid = true; }
            if (o.has("darkCards")) { p.setDarkCards(o.getBoolean("darkCards")); host.getAppRepository().trimMemory(); rebuildGrid = true; }
            if (o.has("reactiveGlow")) p.setReactiveGlow(o.getBoolean("reactiveGlow"));
            if (o.has("digitShortcuts")) { p.setDigitShortcuts(o.getBoolean("digitShortcuts")); rebuildGrid = true; }
            if (o.has("showDigitBadges")) { p.setShowDigitBadges(o.getBoolean("showDigitBadges")); rebuildGrid = true; }
            if (o.has("minimalMode")) { p.setMinimalMode(o.getBoolean("minimalMode")); rebuildGrid = true; }
            if (o.has("seniorLargeUi")) { p.setSeniorLargeUi(o.getBoolean("seniorLargeUi")); rebuildGrid = true; }
            if (o.has("kidsMode")) { p.setKidsMode(o.getBoolean("kidsMode")); rebuildTop = true; rebuildGrid = true; }
            if (o.has("lang")) { p.setLangMode(o.getInt("lang")); I18n.apply(p); rebuildTop = true; rebuildGrid = true; }

            final boolean doGrid = rebuildGrid;
            final boolean doTop = rebuildTop;
            main.post(() -> {
                Ui.applyAccent(p);
                host.applyShellPadding();
                host.applySeniorUiSizing();
                host.applyThemeBackground();
                if (doTop) host.rebuildTopModules();
                if (doGrid) host.rebuildAppSections(null);
            });
        } catch (Exception ignored) {}
    }

    private void handleCategoryAction(String body) {
        try {
            JSONObject o = new JSONObject(body);
            String op = o.optString("op", "");
            Prefs p = host.getPrefs();
            if ("add".equals(op)) {
                p.addCategory(o.optString("name", ""));
            } else if ("delete".equals(op)) {
                p.deleteCategory(o.optString("id", ""));
            } else if ("toggle".equals(op)) {
                p.toggleAppInCategory(o.optString("id", ""), o.optString("pkg", ""));
            }
            main.post(() -> host.rebuildAppSections(null));
        } catch (Exception ignored) {}
    }

    private void handleStreamAppPoster(InputStream in, long contentLength, String pkg, OutputStream out) throws IOException {
        if (pkg == null || pkg.isEmpty() || contentLength < 128 || contentLength > MAX_WALLPAPER_BYTES) {
            sendText(out, 400, "application/json; charset=utf-8", "{\"ok\":false,\"error\":\"Неверный постер\"}");
            return;
        }
        File tmp = new File(host.getCacheDir(), "airtv-poster.tmp");
        long written = 0L;
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            byte[] buf = new byte[16384];
            long rem = contentLength;
            while (rem > 0) {
                int r = in.read(buf, 0, (int) Math.min(buf.length, rem));
                if (r < 0) break;
                fos.write(buf, 0, r);
                written += r;
                rem -= r;
            }
        } catch (Exception e) {
            if (tmp.exists()) tmp.delete();
            sendText(out, 500, "application/json; charset=utf-8", "{\"ok\":false,\"error\":\"Обрыв загрузки\"}");
            return;
        }
        boolean ok = written >= contentLength && AppRepository.saveCustomPoster(host, pkg, tmp);
        if (tmp.exists()) tmp.delete();
        if (ok) {
            main.post(() -> {
                host.getAppRepository().trimMemory();
                host.rebuildAppSections(null);
            });
            sendText(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
        } else {
            sendText(out, 400, "application/json; charset=utf-8", "{\"ok\":false,\"error\":\"Не удалось сохранить постер (JPG/PNG)\"}");
        }
    }

    private void handleAppAction(String body) {
        try {
            JSONObject o = new JSONObject(body);
            String pkg = o.optString("pkg", "");
            String op = o.optString("op", "");
            if (pkg.isEmpty()) return;
            Prefs p = host.getPrefs();
            if ("pin".equals(op)) {
                p.togglePinned(pkg);
                main.post(() -> host.rebuildAppSections(null));
            } else if ("move".equals(op)) {
                p.movePinned(pkg, o.optInt("delta", 0));
                main.post(() -> host.rebuildAppSections(null));
            } else if ("hide".equals(op)) {
                p.setHidden(pkg, o.optBoolean("hidden", true));
                main.post(() -> host.rebuildAppSections(null));
            } else if ("rename".equals(op)) {
                p.setCustomAppLabel(pkg, o.optString("label", ""));
                main.post(() -> host.reloadApps(null));
            }
        } catch (Exception ignored) {}
    }

    private static String extractQueryParam(String query, String key) {
        if (query == null || query.isEmpty()) return "";
        String prefix = key + "=";
        for (String kv : query.split("&")) {
            if (kv.startsWith(prefix)) {
                try { return URLDecoder.decode(kv.substring(prefix.length()), "UTF-8"); } catch (Exception ignored) {}
            }
        }
        return "";
    }

    private String handleSearchCity(String query) {
        String q = extractQueryParam(query, "q");
        final JSONArray out = new JSONArray();
        if (q.trim().length() < 2) return "[]";
        CountDownLatch latch = new CountDownLatch(1);
        host.getWeatherService().searchCity(q, list -> {
            if (list != null) {
                for (WeatherService.CityResult c : list) {
                    try {
                        JSONObject o = new JSONObject();
                        o.put("name", c.name);
                        o.put("sub", c.subtitle);
                        o.put("lat", c.lat);
                        o.put("lon", c.lon);
                        out.put(o);
                    } catch (Exception ignored) {}
                }
            }
            latch.countDown();
        });
        try { latch.await(7, TimeUnit.SECONDS); } catch (Exception ignored) {}
        return out.toString();
    }

    private void handleSetCity(String body) {
        try {
            JSONObject o = new JSONObject(body);
            host.getPrefs().setWeatherLocation(o.getString("name"), o.getDouble("lat"), o.getDouble("lon"));
            main.post(() -> host.getWeatherModule().refresh(true));
        } catch (Exception ignored) {}
    }

    private void handleStreamWallpaper(InputStream in, long contentLength, OutputStream out) throws IOException {
        if (contentLength < 256 || contentLength > MAX_WALLPAPER_BYTES) {
            sendText(out, 413, "application/json; charset=utf-8",
                    "{\"ok\":false,\"error\":\"Фото должно быть от 1 КБ до 16 МБ\"}");
            return;
        }
        File tmp = new File(host.getCacheDir(), "airtv-wall.tmp");
        long written = 0L;
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            byte[] buf = new byte[16384];
            long rem = contentLength;
            while (rem > 0) {
                int r = in.read(buf, 0, (int) Math.min(buf.length, rem));
                if (r < 0) break;
                fos.write(buf, 0, r);
                written += r;
                rem -= r;
            }
        } catch (Exception e) {
            if (tmp.exists()) tmp.delete();
            sendText(out, 500, "application/json; charset=utf-8", "{\"ok\":false,\"error\":\"Обрыв загрузки\"}");
            return;
        }
        if (written < contentLength) {
            if (tmp.exists()) tmp.delete();
            sendText(out, 400, "application/json; charset=utf-8", "{\"ok\":false,\"error\":\"Неполный файл\"}");
            return;
        }
        try {
            // Validate & downscale huge camera images to 1920x1080 JPEG so 1 GB TVs never OOM
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(tmp.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                tmp.delete();
                sendText(out, 400, "application/json; charset=utf-8",
                        "{\"ok\":false,\"error\":\"Файл не является изображением (JPG/PNG/WebP)\"}");
                return;
            }
            int sample = 1;
            while (bounds.outWidth / (sample * 2) >= 1920 && bounds.outHeight / (sample * 2) >= 1080) {
                sample *= 2;
            }
            BitmapFactory.Options dec = new BitmapFactory.Options();
            dec.inSampleSize = sample;
            dec.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap bmp = BitmapFactory.decodeFile(tmp.getAbsolutePath(), dec);
            tmp.delete();
            if (bmp == null) {
                sendText(out, 400, "application/json; charset=utf-8",
                        "{\"ok\":false,\"error\":\"Не удалось декодировать изображение\"}");
                return;
            }
            File dst = new File(host.getFilesDir(), "custom_wallpaper.img");
            try (FileOutputStream fos = new FileOutputStream(dst)) {
                bmp.compress(Bitmap.CompressFormat.JPEG, 90, fos);
            }
            bmp.recycle();
            host.getPrefs().setWallpaperPath(dst.getAbsolutePath());
            main.post(() -> host.applyThemeBackground());
            sendText(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
        } catch (Throwable t) {
            if (tmp.exists()) tmp.delete();
            sendText(out, 500, "application/json; charset=utf-8", "{\"ok\":false,\"error\":\"Ошибка обработки фото\"}");
        }
    }

    private void handleClearWallpaper() {
        try {
            File f = new File(host.getFilesDir(), "custom_wallpaper.img");
            if (f.exists()) f.delete();
            host.getPrefs().setWallpaperPath("");
            main.post(() -> host.applyThemeBackground());
        } catch (Exception ignored) {}
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(128);
        int prev = -1, cur;
        while ((cur = in.read()) != -1) {
            if (cur == '\n') break;
            if (prev == '\r') baos.write('\r');
            if (cur != '\r') baos.write(cur);
            prev = cur;
        }
        if (cur == -1 && baos.size() == 0) return null;
        return new String(baos.toByteArray(), StandardCharsets.UTF_8);
    }

    private static void sendText(OutputStream out, int code, String contentType, String body) throws IOException {
        byte[] data = body.getBytes(StandardCharsets.UTF_8);
        String reason = code == 200 ? "OK" : (code == 403 ? "Forbidden" : (code == 404 ? "Not Found" : "Error"));
        String hdr = "HTTP/1.1 " + code + " " + reason + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + data.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(hdr.getBytes(StandardCharsets.US_ASCII));
        out.write(data);
        out.flush();
    }

    static boolean isVpnOrVirtualInterface(String ifName) {
        if (ifName == null) return false;
        String n = ifName.toLowerCase(Locale.US);
        return n.startsWith("tun") || n.startsWith("tap") || n.startsWith("wg")
                || n.startsWith("ppp") || n.startsWith("utun") || n.startsWith("dummy")
                || n.startsWith("rmnet") || n.startsWith("ccmni") || n.startsWith("v4-")
                || n.startsWith("ipsec") || n.startsWith("sit") || n.startsWith("lo");
    }

    static int scoreLanInterface(String ifName, String ip) {
        if (ip == null || ip.isEmpty() || isVpnOrVirtualInterface(ifName)) return -1;
        String n = ifName != null ? ifName.toLowerCase(Locale.US) : "";
        int score = 10;
        if (n.startsWith("wlan") || n.startsWith("eth") || n.startsWith("en")) score += 50;
        if (ip.startsWith("192.168.")) score += 30;
        else if (ip.startsWith("172.")) score += 15;
        else if (ip.startsWith("10.")) score += 10;
        return score;
    }

    public static String findLocalIpv4() {
        String bestIp = null;
        int bestScore = -1;
        String fallbackIp = null;
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface ni = ifaces.nextElement();
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                String ifName = ni.getName();
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress() && addr.isSiteLocalAddress()) {
                        String ip = addr.getHostAddress();
                        if (fallbackIp == null) fallbackIp = ip;
                        int sc = scoreLanInterface(ifName, ip);
                        if (sc > bestScore) {
                            bestScore = sc;
                            bestIp = ip;
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        return bestIp != null ? bestIp : fallbackIp;
    }

    private static String buildMobileHtml(String base) {
        return "<!doctype html><html lang='ru'><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<title>AirTV Remote Setup</title>"
                + "<style>"
                + "body{margin:0;background:#07080b;color:#f5f5f7;font-family:-apple-system,BlinkMacSystemFont,Segoe UI,Roboto,sans-serif;padding:18px;max-width:560px;margin:0 auto}"
                + "h1{font-size:22px;font-weight:500;margin:4px 0 4px}p.sub{color:#8c909b;font-size:13px;margin:0 0 18px}"
                + ".card{background:#111319;border:1px solid #222530;border-radius:16px;padding:16px;margin-bottom:14px}"
                + ".card h2{font-size:13px;color:#8c909b;font-weight:600;margin:0 0 12px;text-transform:uppercase;letter-spacing:.06em}"
                + ".chips{display:flex;flex-wrap:wrap;gap:7px}"
                + ".chip{background:#1a1d26;color:#d4d7df;border:1px solid #2a2e3b;border-radius:10px;padding:7px 11px;font-size:12.5px;cursor:pointer}"
                + ".chip.on{background:#f2f3f5;color:#090a0d;border-color:#f2f3f5;font-weight:600}"
                + ".chip.ym{background:#fed42b;color:#0d0d0f;border-color:#fed42b;font-weight:600}"
                + ".row{display:flex;align-items:center;justify-content:space-between;padding:9px 0;border-top:1px solid #1b1e28;gap:8px}"
                + ".row:first-of-type{border-top:0}"
                + "input[type=text]{flex:1;background:#181b24;border:1px solid #2c3040;color:#fff;border-radius:10px;padding:9px 12px;font-size:14px;min-width:0}"
                + "button.btn,a.btn{background:#f2f3f5;color:#090a0d;border:0;border-radius:10px;padding:9px 14px;font-weight:600;font-size:13px;cursor:pointer;text-decoration:none;display:inline-block}"
                + "button.ymbtn{background:#fed42b;color:#0d0d0f;border:0;border-radius:10px;padding:9px 14px;font-weight:600;font-size:13px;cursor:pointer}"
                + "button.ghost{background:#1b1e28;color:#e5e7eb;border:1px solid #2c3040;border-radius:10px;padding:7px 11px;font-size:12px;cursor:pointer}"
                + ".flex{display:flex;gap:8px;align-items:center;flex-wrap:wrap}.msg{color:#34d399;font-size:12px;margin-top:8px;min-height:16px}"
                + ".err{color:#f87171}.bar{height:6px;background:#1d202b;border-radius:4px;overflow:hidden;margin-top:10px;display:none}"
                + ".bar>div{height:100%;background:#34d399;width:0;transition:width .15s}"
                + ".hint{font-size:12px;color:#8c909b;line-height:1.45;margin:0 0 10px}.lbl{font-size:11.5px;color:#8c909b;margin:10px 0 6px}"
                + ".np{background:#171922;border:1px solid #262a37;border-radius:12px;padding:10px 12px;margin-bottom:10px;font-size:13px}"
                + "</style></head><body>"
                + "<h1>AirTV Launcher</h1><p class='sub'>Пульт Яндекс Музыки, установка APK и настройка ТВ по Wi-Fi</p>"

                // 1. Native Yandex Music + Phone Track Search + Wave Tuner + EQ + TV Radio
                + "<div class='card'><h2>Яндекс Музыка · Пульт с телефона</h2>"
                + "<div id='ymStatus' class='hint'></div>"
                + "<div id='npBox' class='np' style='display:none'></div>"
                + "<div id='ymControls' class='flex' style='margin-bottom:10px'></div>"
                + "<div id='ymAuthBox'>"
                + "<p class='hint'>1) Нажмите кнопку ниже, войдите в Яндекс и нажмите «Разрешить».<br>"
                + "2) Скопируйте <b>всю ссылку из адресной строки</b> (<code>music.yandex.ru/#access_token=...</code>) или сам токен и вставьте сюда:</p>"
                + "<div class='flex' style='margin-bottom:8px'><a class='ymbtn' target='_blank' rel='noopener' href='" + YandexMusicApi.OAUTH_URL + "' style='text-decoration:none;display:inline-block'>1. Получить токен Яндекса ↗</a></div>"
                + "<div class='flex'><input type='text' id='ymTok' placeholder='Вставьте ссылку или токен y0_...'>"
                + "<button class='btn' onclick='connectYandex()'>2. Подключить</button></div></div>"

                + "<div id='ymRemoteBox' style='display:none;border-top:1px solid #1b1e28;padding-top:10px;margin-top:10px'>"
                + "<div class='lbl' style='margin-top:0'>Поиск трека на ТВ (удобно с клавиатуры телефона):</div>"
                + "<div class='flex'><input type='text' id='mQuery' placeholder='Название трека или артист' onkeydown='if(event.key===\"Enter\")searchMusic()'>"
                + "<button class='ymbtn' onclick='searchMusic()'>Найти</button></div>"
                + "<div id='mResults' style='margin-top:8px'></div>"

                + "<div class='lbl'>Настроение Моей волны:</div><div id='wMood' class='chips'></div>"
                + "<div class='lbl'>Характер:</div><div id='wDiv' class='chips'></div>"
                + "<div class='lbl'>Язык:</div><div id='wLang' class='chips'></div>"
                + "<div class='flex' style='margin-top:10px'><button class='ymbtn' onclick='applyWave()'>Применить и запустить волну</button>"
                + "<button class='ghost' onclick='mcmd(\"openPlayer\")'>Открыть плеер на ТВ</button></div>"

                + "<div class='lbl'>Эквалайзер (5 полос):</div><div id='eqRow' class='chips'></div>"
                + "<div class='lbl'>Таймер сна:</div><div id='sleepRow' class='chips'></div>"
                + "</div>"

                + "<div id='ymMsg' class='msg'></div>"
                + "<div style='margin-top:12px;border-top:1px solid #1b1e28;padding-top:10px'>"
                + "<div class='hint' style='margin-bottom:6px'>ТВ-Радио и свои HTTPS станции:</div>"
                + "<div class='flex'><input type='text' id='radName' placeholder='Название'><input type='text' id='radUrl' placeholder='https://...'>"
                + "<button class='ghost' onclick='addRadio()'>+ Добавить</button></div>"
                + "<div id='radioList' style='margin-top:8px'></div></div></div>"

                // 2. Wi-Fi APK Installer card
                + "<div class='card'><h2>Установка APK на телевизор (Wi-Fi)</h2>"
                + "<p class='hint'>Заменяет Send Files to TV: выберите любой <code>.apk</code> на телефоне (до 250 МБ) — он передастся напрямую в кэш ТВ и откроется установщик.</p>"
                + "<div class='flex'><input type='file' id='apkFile' accept='.apk,application/vnd.android.package-archive' style='flex:1;font-size:12px'>"
                + "<button class='btn' onclick='uploadApk()'>Установить на ТВ</button></div>"
                + "<div id='apkBar' class='bar'><div id='apkBarFill'></div></div>"
                + "<div id='apkMsg' class='msg'></div></div>"

                // 3. Themes & Wallpapers
                + "<div class='card'><h2>Темы оформления</h2><div id='themes' class='chips'></div></div>"
                + "<div class='card'><h2>Свои обои (до 16 МБ)</h2>"
                + "<div class='flex'><input type='file' id='wallFile' accept='image/*' style='flex:1;font-size:12px'>"
                + "<button class='btn' onclick='uploadWall()'>Загрузить</button>"
                + "<button class='ghost' onclick='clearWall()'>Сброс</button></div>"
                + "<div id='wallMsg' class='msg'></div></div>"

                // 4. Display & Accents
                + "<div class='card'><h2>Экран, режимы и акцент</h2>"
                + "<div class='row'><span>Колонок в сетке</span><div id='cols' class='chips'></div></div>"
                + "<div class='row'><span>Акцентный цвет</span><div id='accents' class='chips'></div></div>"
                + "<div class='row'><span>Единый тёмный стиль карточек</span><button id='btnDark' class='ghost' onclick='toggle(\"darkCards\")'></button></div>"
                + "<div class='row'><span>Скрыть подписи карточек</span><button id='btnLabels' class='ghost' onclick='toggle(\"hideLabels\")'></button></div>"
                + "<div class='row'><span>Отступы Overscan</span><button id='btnOverscan' class='ghost' onclick='toggle(\"overscan\")'></button></div>"
                + "<div class='row'><span>Цифры 1–9 на избранном</span><button id='btnBadges' class='ghost' onclick='toggle(\"showDigitBadges\")'></button></div>"
                + "<div class='row'><span>Запуск цифрами 1–9</span><button id='btnDigits' class='ghost' onclick='toggle(\"digitShortcuts\")'></button></div>"
                + "<div class='row'><span>Крупный режим (32\" / родители)</span><button id='btnSenior' class='ghost' onclick='toggle(\"seniorLargeUi\")'></button></div>"
                + "<div class='row'><span>Детский режим</span><button id='btnKids' class='ghost' onclick='toggle(\"kidsMode\")'></button></div>"
                + "</div>"

                // 5. Weather city
                + "<div class='card'><h2>Погода — город (<span id='curCity'>—</span>)</h2>"
                + "<div class='flex'><input type='text' id='cityQ' placeholder='Например: Уфа или Москва' onkeydown='if(event.key===\"Enter\")searchCity()'>"
                + "<button class='btn' onclick='searchCity()'>Найти</button></div>"
                + "<div id='cityRes' style='margin-top:8px'></div></div>"

                // 6. Categories & Apps (reorder, rename, custom 16:9 posters) & Full Backup
                + "<div class='card'><h2>Строки-категории (Кино, ТВ, Игры)</h2>"
                + "<div class='flex' style='margin-bottom:8px'><input type='text' id='catName' placeholder='Название полки (напр. Кино)' onkeydown='if(event.key===\"Enter\")addCat()'>"
                + "<button class='btn' onclick='addCat()'>+ Полка</button></div>"
                + "<div id='cats'></div></div>"

                + "<div class='card'><h2>Приложения (порядок ▲▼, постеры 16:9, избранное)</h2>"
                + "<input type='file' id='posterFile' accept='image/*' style='display:none' onchange='onPosterChosen()'>"
                + "<div id='posterMsg' class='msg'></div><div id='apps'></div></div>"

                + "<div class='card'><h2>Резервная копия JSON (1-в-1 клон)</h2>"
                + "<label class='hint' style='display:flex;align-items:center;gap:8px;margin-bottom:10px'>"
                + "<input type='checkbox' id='bakFull' checked> Включить обои, PIN и аккаунт Яндекс Музыки</label>"
                + "<div class='flex'>"
                + "<button class='btn' onclick='downloadBackup()'>Скачать JSON</button>"
                + "<input type='file' id='bakFile' accept='.json' style='flex:1;font-size:12px'>"
                + "<button class='ghost' onclick='uploadBackup()'>Восстановить</button></div><div id='bakMsg' class='msg'></div></div>"

                + "<script>"
                + "const B='" + base + "';let S={},CITIES=[],SORTED_APPS=[],POSTER_PKG='',wM='all',wD='default',wL='any';"
                + "const MOODS=[['all','Любое'],['active','Бодрое'],['fun','Весёлое'],['calm','Спокойное'],['sad','Грустное']];"
                + "const DIVS=[['default','Обычный'],['favorite','Любимое'],['discover','Незнакомое'],['popular','Популярное']];"
                + "const LANGS=[['any','Любой'],['russian','Русский'],['not-russian','Иностранный'],['without-words','Без слов']];"
                + "const SLEEPS=[[0,'Выкл'],[15,'15м'],[30,'30м'],[45,'45м'],[60,'60м']];"
                + "function esc(v){return String(v??'').replace(/[&<>\"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','\"':'&quot;',\"'\":'&#39;'}[c]));}"
                + "async function load(){S=await(await fetch(B+'/api/state')).json();wM=S.waveMood||'all';wD=S.waveDiv||'default';wL=S.waveLang||'any';render();}"
                + "function renderWaveChips(){"
                + "document.getElementById('wMood').innerHTML=MOODS.map(([k,l])=>`<button class='chip ${wM===k?'ym':''}' onclick='wM=\"${k}\";renderWaveChips()'>${l}</button>`).join('');"
                + "document.getElementById('wDiv').innerHTML=DIVS.map(([k,l])=>`<button class='chip ${wD===k?'ym':''}' onclick='wD=\"${k}\";renderWaveChips()'>${l}</button>`).join('');"
                + "document.getElementById('wLang').innerHTML=LANGS.map(([k,l])=>`<button class='chip ${wL===k?'ym':''}' onclick='wL=\"${k}\";renderWaveChips()'>${l}</button>`).join('');}"
                + "function render(){"
                + "document.getElementById('ymStatus').innerHTML=S.ymConnected?`Подключён аккаунт: <b style='color:#34d399'>${esc(S.ymLogin||'Yandex')}</b>`:'Яндекс Музыка пока не подключена (ТВ-Радио работает без входа).';"
                + "document.getElementById('ymAuthBox').style.display=S.ymConnected?'none':'block';"
                + "document.getElementById('ymRemoteBox').style.display=S.ymConnected?'block':'none';"
                + "const np=document.getElementById('npBox');if(S.nowPlaying&&S.nowPlaying.active){np.style.display='block';np.innerHTML=`<b>${esc(S.nowPlaying.title)}</b><div style='color:#9e9ea8;font-size:12px'>${esc(S.nowPlaying.artist)}</div>`;}else{np.style.display='none';}"
                + "let ctl='';if(S.ymConnected){ctl+=`<button class='ymbtn' onclick='mcmd(\"wave\")'>▶ Моя волна</button><button class='ghost' onclick='mcmd(\"likes\")'>♥ Мне нравится</button><button class='ghost' onclick='disconnectYandex()'>Выйти</button>`;}"
                + "if(S.nowPlaying&&S.nowPlaying.active){ctl+=`<button class='ghost' onclick='mcmd(\"prev\")'>⏮</button><button class='ghost' onclick='mcmd(\"toggle\")'>${S.nowPlaying.playing?'⏸':'▶'}</button><button class='ghost' onclick='mcmd(\"next\")'>⏭</button>${S.nowPlaying.canLike?`<button class='ghost' onclick='mcmd(\"like\")'>${S.nowPlaying.liked?'♥':'♡'}</button>`:''}<button class='ghost' onclick='mcmd(\"stop\")'>■</button>`;}"
                + "document.getElementById('ymControls').innerHTML=ctl;"
                + "if(S.ymConnected){renderWaveChips();"
                + "document.getElementById('eqRow').innerHTML=(S.eqNames||[]).map((n,i)=>`<button class='chip ${S.eqPreset===i?'on':''}' onclick='setEq(${i})'>${esc(n)}</button>`).join('');"
                + "document.getElementById('sleepRow').innerHTML=SLEEPS.map(([m,l])=>`<button class='chip ${(m===0&&!S.sleepMin)||(m>0&&S.sleepMin>0&&Math.abs(S.sleepMin-m)<=7)?'on':''}' onclick='setSleep(${m})'>${l}</button>`).join('');}"
                + "document.getElementById('radioList').innerHTML=(S.radio||[]).map(r=>`<div class='row'><span><b>${esc(r.name)}</b> <small style='color:#8c909b'>${esc(r.genre)}</small></span><div class='flex'><button class='ghost' onclick='mcmd(\"radio\",${r.idx})'>▶</button>${r.custom?`<button class='ghost' onclick='delRadio(${r.customIndex})'>✕</button>`:''}</div></div>`).join('');"
                + "document.getElementById('themes').innerHTML=(S.themes||[]).map((t,i)=>`<button class='chip ${S.theme===i?'on':''}' onclick='set({theme:${i}})'>${esc(t)}</button>`).join('');"
                + "document.getElementById('cols').innerHTML=[3,4,5,6].map(c=>`<button class='chip ${S.columns===c?'on':''}' onclick='set({columns:${c}})'>${c}</button>`).join('');"
                + "document.getElementById('accents').innerHTML=(S.accents||[]).map((a,i)=>`<button class='chip ${S.accent===i?'on':''}' onclick='set({accent:${i}})'><span style='display:inline-block;width:8px;height:8px;border-radius:50%;background:${esc(a.hex)};margin-right:6px'></span>${esc(a.name)}</button>`).join('');"
                + "document.getElementById('btnDark').textContent=S.darkCards?'Вкл':'Выкл';"
                + "document.getElementById('btnLabels').textContent=S.hideLabels?'Вкл':'Выкл';"
                + "document.getElementById('btnOverscan').textContent=S.overscan?'Увеличенные':'Стандарт';"
                + "document.getElementById('btnBadges').textContent=S.showDigitBadges?'Вкл':'Выкл';"
                + "document.getElementById('btnDigits').textContent=S.digitShortcuts?'Вкл':'Выкл';"
                + "document.getElementById('btnSenior').textContent=S.seniorLargeUi?'Вкл':'Выкл';"
                + "document.getElementById('btnKids').textContent=S.kidsMode?'Вкл':'Выкл';"
                + "document.getElementById('curCity').textContent=S.city||'Авто';"
                + "document.getElementById('cats').innerHTML=(S.categories||[]).length?(S.categories||[]).map((c,ci)=>`<div class='row'><span><b>${esc(c.name)}</b> <small style='color:#8c909b'>(${(c.packages||[]).length} прил.)</small></span><button class='ghost' onclick='delCatIdx(${ci})'>Удалить</button></div>`).join(''):'<div class=\"hint\">Пока нет полок — добавьте выше или через долгий OK на карточке ТВ.</div>';"
                + "SORTED_APPS=[...(S.apps||[])].sort((a,b)=>(b.pinned-a.pinned)||(a.pinIndex-b.pinIndex));"
                + "const pinCount=SORTED_APPS.filter(a=>a.pinned).length;"
                + "document.getElementById('apps').innerHTML=SORTED_APPS.map((a,i)=>`<div class='row'><div><b>${a.pinned&&i<9?`<span style='color:#34d399;margin-right:5px'>${i+1}</span>`:''}${esc(a.label)}</b><div style='font-size:11px;color:#717582'>${esc(a.pkg)}</div></div><div class='flex'>"
                + "${a.pinned&&pinCount>1?`<button class='ghost' onclick='appMoveIdx(${i},-1)'>▲</button><button class='ghost' onclick='appMoveIdx(${i},1)'>▼</button>`:''}"
                + "<button class='ghost' onclick='appOpIdx(${i},\"pin\")'>${a.pinned?'★':'☆'}</button>"
                + "<button class='ghost' title='Постер 16:9' onclick='pickPosterIdx(${i})'>🖼</button>"
                + "${a.hasPoster?`<button class='ghost' title='Сбросить постер' onclick='clearPosterIdx(${i})'>✕🖼</button>`:''}"
                + "<button class='ghost' onclick='renameAppIdx(${i})'>✎</button>"
                + "<button class='ghost' onclick='appOpIdx(${i},\"hide\",${!a.hidden})'>${a.hidden?'Показать':'Скрыть'}</button></div></div>`).join('');"
                + "}"
                + "async function addCat(){const inp=document.getElementById('catName');const name=inp.value.trim();if(!name)return;await fetch(B+'/api/category',{method:'POST',body:JSON.stringify({op:'add',name})});inp.value='';await load();}"
                + "async function delCatIdx(ci){const c=(S.categories||[])[ci];if(!c)return;await fetch(B+'/api/category',{method:'POST',body:JSON.stringify({op:'delete',id:c.id})});await load();}"
                + "async function appMoveIdx(i,delta){const a=SORTED_APPS[i];if(!a)return;await fetch(B+'/api/app',{method:'POST',body:JSON.stringify({pkg:a.pkg,op:'move',delta})});await load();}"
                + "function pickPosterIdx(i){const a=SORTED_APPS[i];if(!a)return;POSTER_PKG=a.pkg;const inp=document.getElementById('posterFile');inp.value='';inp.click();}"
                + "async function onPosterChosen(){const f=document.getElementById('posterFile').files[0];if(!f||!POSTER_PKG)return;const m=document.getElementById('posterMsg');m.className='msg';m.textContent='Загружаем постер 16:9...';const resp=await fetch(B+'/api/app/poster?pkg='+encodeURIComponent(POSTER_PKG),{method:'POST',body:f});let r={};try{r=await resp.json();}catch(e){}if(resp.ok&&r.ok){m.textContent='Постер обновлён на ТВ!';await load();}else{m.className='msg err';m.textContent=r.error||'Ошибка постера';}}"
                + "async function clearPosterIdx(i){const a=SORTED_APPS[i];if(!a)return;await fetch(B+'/api/app/poster?pkg='+encodeURIComponent(a.pkg),{method:'DELETE'});document.getElementById('posterMsg').textContent='Постер сброшен';await load();}"
                + "function downloadBackup(){const full=document.getElementById('bakFull').checked?'?full=1':'';window.location.href=B+'/api/backup'+full;}"
                + "async function searchMusic(){const q=document.getElementById('mQuery').value.trim();if(q.length<2)return;const box=document.getElementById('mResults');box.innerHTML='<div class=\"hint\">Ищем...</div>';const list=await(await fetch(B+'/api/music/search?q='+encodeURIComponent(q))).json();if(!list.length){box.innerHTML='<div class=\"hint\">Ничего не найдено</div>';return;}box.innerHTML=list.map(t=>`<div class='row'><div><b>${esc(t.title)}</b><div style='font-size:11.5px;color:#8c909b'>${esc(t.artist)} ${esc(t.dur)}</div></div><button class='ymbtn' onclick='playSearch(${t.idx})'>▶</button></div>`).join('');}"
                + "async function playSearch(idx){await fetch(B+'/api/music/cmd',{method:'POST',body:JSON.stringify({cmd:'playSearch',idx})});document.getElementById('ymMsg').textContent='Запущено на телевизоре';setTimeout(load,900);}"
                + "async function applyWave(){await fetch(B+'/api/music/cmd',{method:'POST',body:JSON.stringify({cmd:'waveCfg',mood:wM,div:wD,lang:wL})});document.getElementById('ymMsg').textContent='Настройки Моей волны применены!';setTimeout(load,900);}"
                + "async function setEq(preset){await fetch(B+'/api/music/cmd',{method:'POST',body:JSON.stringify({cmd:'eq',preset})});await load();}"
                + "async function setSleep(min){await fetch(B+'/api/music/cmd',{method:'POST',body:JSON.stringify({cmd:'sleep',min})});document.getElementById('ymMsg').textContent=min?`Таймер сна: ${min} мин`:'Таймер сна выключен';setTimeout(load,300);}"
                + "function uploadApk(){const f=document.getElementById('apkFile').files[0];if(!f)return;const msg=document.getElementById('apkMsg');const bar=document.getElementById('apkBar');const fill=document.getElementById('apkBarFill');bar.style.display='block';fill.style.width='0%';msg.className='msg';msg.textContent='Отправляем '+f.name+'...';const x=new XMLHttpRequest();x.open('POST',B+'/api/install-apk');x.upload.onprogress=e=>{if(e.lengthComputable){const p=Math.round(e.loaded*100/e.total);fill.style.width=p+'%';msg.textContent=`Передача: ${p}% (${(e.loaded/1048576).toFixed(1)} / ${(e.total/1048576).toFixed(1)} МБ)`;}};x.onload=()=>{try{const r=JSON.parse(x.responseText);if(r.ok){fill.style.width='100%';msg.textContent='Готово ('+r.sizeMb+' МБ) — подтвердите установку на экране ТВ!';}else{msg.className='msg err';msg.textContent=r.error||'Ошибка APK';}}catch(e){msg.className='msg err';msg.textContent='Ошибка ответа ТВ';}};x.onerror=()=>{msg.className='msg err';msg.textContent='Ошибка сети — проверьте Wi-Fi/VPN на ТВ';};x.send(f);}"
                + "async function connectYandex(){const tok=document.getElementById('ymTok').value.trim();if(!tok)return;const m=document.getElementById('ymMsg');m.className='msg';m.textContent='Проверяем токен...';const r=await(await fetch(B+'/api/yandex/auth',{method:'POST',body:JSON.stringify({token:tok})})).json();if(r.ok){m.textContent='Подключено: '+r.login+(r.hasPlus?' (Плюс активен)':' (без Плюса возможны ограничения)');document.getElementById('ymTok').value='';await load();}else{m.className='msg err';m.textContent=r.error||'Неверный токен';}}"
                + "async function disconnectYandex(){await fetch(B+'/api/yandex/auth',{method:'DELETE'});await load();}"
                + "async function mcmd(cmd,idx){await fetch(B+'/api/music/cmd',{method:'POST',body:JSON.stringify({cmd,idx:idx||0})});setTimeout(load,700);}"
                + "async function addRadio(){const name=document.getElementById('radName').value.trim();const url=document.getElementById('radUrl').value.trim();const r=await fetch(B+'/api/radio/add',{method:'POST',body:JSON.stringify({name,url})});document.getElementById('ymMsg').textContent=r.ok?'Станция добавлена':'Нужна прямая https:// ссылка на поток';if(r.ok){document.getElementById('radName').value='';document.getElementById('radUrl').value='';await load();}}"
                + "async function delRadio(index){await fetch(B+'/api/radio/remove',{method:'POST',body:JSON.stringify({index})});await load();}"
                + "async function set(obj){await fetch(B+'/api/settings',{method:'POST',body:JSON.stringify(obj)});await load();}"
                + "function toggle(k){set({[k]:!S[k]});}"
                + "async function appOpIdx(i,op,hidden){const a=SORTED_APPS[i];if(!a)return;await fetch(B+'/api/app',{method:'POST',body:JSON.stringify({pkg:a.pkg,op,hidden})});await load();}"
                + "async function renameAppIdx(i){const a=SORTED_APPS[i];if(!a)return;const n=prompt('Новое название (пусто = сброс):',a.label);if(n===null)return;await fetch(B+'/api/app',{method:'POST',body:JSON.stringify({pkg:a.pkg,op:'rename',label:n})});setTimeout(load,400);}"
                + "async function searchCity(){const q=document.getElementById('cityQ').value;CITIES=await(await fetch(B+'/api/city?q='+encodeURIComponent(q))).json();"
                + "document.getElementById('cityRes').innerHTML=CITIES.map((c,i)=>`<div class='row'><span>${esc(c.name)} <small style='color:#8c909b'>${esc(c.sub)}</small></span><button class='ghost' onclick='pickCity(${i})'>Выбрать</button></div>`).join('');}"
                + "async function pickCity(i){const c=CITIES[i];if(!c)return;await fetch(B+'/api/city',{method:'POST',body:JSON.stringify(c)});document.getElementById('cityRes').innerHTML='';await load();}"
                + "async function uploadWall(){const f=document.getElementById('wallFile').files[0];if(!f)return;const m=document.getElementById('wallMsg');m.className='msg';m.textContent='Загружаем фото...';const resp=await fetch(B+'/api/wallpaper',{method:'POST',body:f});let r={};try{r=await resp.json();}catch(e){}if(resp.ok&&r.ok){m.textContent='Обои применены на ТВ!';}else{m.className='msg err';m.textContent=r.error||'Ошибка загрузки (макс. 16 МБ)';}}"
                + "async function clearWall(){await fetch(B+'/api/wallpaper',{method:'DELETE'});document.getElementById('wallMsg').textContent='Обои сброшены';}"
                + "async function uploadBackup(){const f=document.getElementById('bakFile').files[0];if(!f)return;const r=await fetch(B+'/api/backup',{method:'POST',body:await f.text()});document.getElementById('bakMsg').textContent=r.ok?'Настройки восстановлены!':'Ошибка файла';await load();}"
                + "load();</script></body></html>";
    }
}
