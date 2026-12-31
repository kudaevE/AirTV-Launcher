package com.airtv.launcher;

import android.content.Intent;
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
 * - Native Yandex Music OAuth connect, My Wave / Likes / Search & playback controls + custom TV Radio
 * - Themes, custom wallpapers, columns 3-6, accents, weather city, app rename/pin/hide, JSON backup
 */
public final class WebConfigServer {

    public interface StatusListener {
        void onClientConnected(String clientIp);
    }

    private static final int DEFAULT_PORT = 8765;
    private static final int MAX_BODY_BYTES = 6 * 1024 * 1024;
    private static final long MAX_APK_BYTES = 260L * 1024L * 1024L;

    private final MainActivity host;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final String token;
    private final StatusListener statusListener;

    private volatile ServerSocket serverSocket;
    private volatile boolean running;
    private Thread acceptThread;
    private int boundPort;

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

            if (contentLength > MAX_BODY_BYTES) {
                sendText(out, 413, "text/plain; charset=utf-8", "Payload too large");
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
            } else if ("/api/city".equals(sub) && "GET".equals(method)) {
                sendText(out, 200, "application/json; charset=utf-8", handleSearchCity(query));
            } else if ("/api/city".equals(sub) && "POST".equals(method)) {
                handleSetCity(new String(body, StandardCharsets.UTF_8));
                sendText(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
            } else if ("/api/wallpaper".equals(sub) && "POST".equals(method)) {
                boolean ok = handleUploadWallpaper(body);
                sendText(out, ok ? 200 : 400, "application/json; charset=utf-8", ok ? "{\"ok\":true}" : "{\"ok\":false}");
            } else if ("/api/wallpaper".equals(sub) && "DELETE".equals(method)) {
                handleClearWallpaper();
                sendText(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
            } else if ("/api/yandex/auth".equals(sub) && "POST".equals(method)) {
                sendText(out, 200, "application/json; charset=utf-8", handleYandexAuth(new String(body, StandardCharsets.UTF_8)));
            } else if ("/api/yandex/auth".equals(sub) && "DELETE".equals(method)) {
                AirAudioService.stopPlayback(host);
                host.getPrefs().clearYandexAccount();
                sendText(out, 200, "application/json; charset=utf-8", "{\"ok\":true}");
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
                byte[] jsonBytes = host.getPrefs().exportToJson().getBytes(StandardCharsets.UTF_8);
                String hdr = "HTTP/1.1 200 OK\r\n"
                        + "Content-Type: application/json; charset=utf-8\r\n"
                        + "Content-Disposition: attachment; filename=\"airtv-backup.json\"\r\n"
                        + "Content-Length: " + jsonBytes.length + "\r\n"
                        + "Connection: close\r\n\r\n";
                out.write(hdr.getBytes(StandardCharsets.US_ASCII));
                out.write(jsonBytes);
                out.flush();
            } else if ("/api/backup".equals(sub) && "POST".equals(method)) {
                boolean ok = host.getPrefs().importFromJson(new String(body, StandardCharsets.UTF_8));
                if (ok) {
                    main.post(() -> {
                        I18n.apply(host.getPrefs());
                        Ui.applyAccent(host.getPrefs());
                        host.reloadKeyBindings();
                        host.applyShellPadding();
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
            root.put("lang", p.getLangMode());
            root.put("city", p.getWeatherCity());
            root.put("hasWallpaper", !p.getWallpaperPath().isEmpty());
            root.put("ymConnected", p.hasYandexToken());
            root.put("ymLogin", p.getYandexLogin());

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
                apps.put(ao);
            }
            root.put("apps", apps);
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
            if (o.has("digitShortcuts")) p.setDigitShortcuts(o.getBoolean("digitShortcuts"));
            if (o.has("lang")) { p.setLangMode(o.getInt("lang")); I18n.apply(p); rebuildTop = true; rebuildGrid = true; }

            final boolean doGrid = rebuildGrid;
            final boolean doTop = rebuildTop;
            main.post(() -> {
                Ui.applyAccent(p);
                host.applyShellPadding();
                host.applyThemeBackground();
                if (doTop) host.rebuildTopModules();
                if (doGrid) host.rebuildAppSections(null);
            });
        } catch (Exception ignored) {}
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

    private String handleSearchCity(String query) {
        String q = "";
        for (String kv : query.split("&")) {
            if (kv.startsWith("q=")) {
                try { q = URLDecoder.decode(kv.substring(2), "UTF-8"); } catch (Exception ignored) {}
            }
        }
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

    private boolean handleUploadWallpaper(byte[] data) {
        if (data == null || data.length < 256) return false;
        try {
            File f = new File(host.getFilesDir(), "custom_wallpaper.img");
            try (FileOutputStream fos = new FileOutputStream(f)) {
                fos.write(data);
            }
            host.getPrefs().setWallpaperPath(f.getAbsolutePath());
            main.post(() -> host.applyThemeBackground());
            return true;
        } catch (Exception e) {
            return false;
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

    public static String findLocalIpv4() {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface ni = ifaces.nextElement();
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress() && addr.isSiteLocalAddress()) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {}
        return null;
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
                + ".chips{display:flex;flex-wrap:wrap;gap:8px}"
                + ".chip{background:#1a1d26;color:#d4d7df;border:1px solid #2a2e3b;border-radius:10px;padding:8px 12px;font-size:13px;cursor:pointer}"
                + ".chip.on{background:#f2f3f5;color:#090a0d;border-color:#f2f3f5;font-weight:600}"
                + ".row{display:flex;align-items:center;justify-content:space-between;padding:9px 0;border-top:1px solid #1b1e28;gap:8px}"
                + ".row:first-of-type{border-top:0}"
                + "input[type=text]{flex:1;background:#181b24;border:1px solid #2c3040;color:#fff;border-radius:10px;padding:9px 12px;font-size:14px;min-width:0}"
                + "button.btn,a.btn{background:#f2f3f5;color:#090a0d;border:0;border-radius:10px;padding:9px 14px;font-weight:600;font-size:13px;cursor:pointer;text-decoration:none;display:inline-block}"
                + "button.ghost{background:#1b1e28;color:#e5e7eb;border:1px solid #2c3040;border-radius:10px;padding:7px 11px;font-size:12px;cursor:pointer}"
                + ".flex{display:flex;gap:8px;align-items:center;flex-wrap:wrap}.msg{color:#34d399;font-size:12px;margin-top:8px;min-height:16px}"
                + ".err{color:#f87171}.bar{height:6px;background:#1d202b;border-radius:4px;overflow:hidden;margin-top:10px;display:none}"
                + ".bar>div{height:100%;background:#34d399;width:0;transition:width .15s}"
                + ".hint{font-size:12px;color:#8c909b;line-height:1.45;margin:0 0 10px}"
                + "</style></head><body>"
                + "<h1>AirTV Launcher</h1><p class='sub'>Установка APK, Яндекс Музыка и настройка ТВ по Wi-Fi</p>"

                // 1. Wi-Fi APK Installer card
                + "<div class='card'><h2>Установка APK на телевизор (Wi-Fi)</h2>"
                + "<p class='hint'>Заменяет Send Files to TV: выберите любой <code>.apk</code> на телефоне (до 250 МБ) — он передастся напрямую в кэш ТВ и откроется установщик.</p>"
                + "<div class='flex'><input type='file' id='apkFile' accept='.apk,application/vnd.android.package-archive' style='flex:1;font-size:12px'>"
                + "<button class='btn' onclick='uploadApk()'>Установить на ТВ</button></div>"
                + "<div id='apkBar' class='bar'><div id='apkBarFill'></div></div>"
                + "<div id='apkMsg' class='msg'></div></div>"

                // 2. Native Yandex Music + TV Radio card
                + "<div class='card'><h2>Яндекс Музыка и ТВ-Радио</h2>"
                + "<div id='ymStatus' class='hint'></div>"
                + "<div id='ymControls' class='flex' style='margin-bottom:10px'></div>"
                + "<div id='ymAuthBox'>"
                + "<p class='hint'>1) Нажмите кнопку ниже, войдите в Яндекс и нажмите «Разрешить».<br>"
                + "2) Скопируйте <b>всю ссылку из адресной строки</b> (<code>music.yandex.ru/#access_token=...</code>) или сам токен и вставьте сюда:</p>"
                + "<div class='flex' style='margin-bottom:8px'><a class='btn' target='_blank' rel='noopener' href='" + YandexMusicApi.OAUTH_URL + "'>1. Получить токен Яндекса ↗</a></div>"
                + "<div class='flex'><input type='text' id='ymTok' placeholder='Вставьте ссылку или токен y0_...'>"
                + "<button class='btn' onclick='connectYandex()'>2. Подключить</button></div></div>"
                + "<div id='ymMsg' class='msg'></div>"
                + "<div style='margin-top:12px;border-top:1px solid #1b1e28;padding-top:10px'>"
                + "<div class='hint' style='margin-bottom:6px'>Добавить свою HTTPS радиостанцию:</div>"
                + "<div class='flex'><input type='text' id='radName' placeholder='Название'><input type='text' id='radUrl' placeholder='https://...'>"
                + "<button class='ghost' onclick='addRadio()'>+ Добавить</button></div>"
                + "<div id='radioList' style='margin-top:8px'></div></div></div>"

                // 3. Themes & Wallpapers
                + "<div class='card'><h2>Темы оформления</h2><div id='themes' class='chips'></div></div>"
                + "<div class='card'><h2>Свои обои</h2>"
                + "<div class='flex'><input type='file' id='wallFile' accept='image/*' style='flex:1;font-size:12px'>"
                + "<button class='btn' onclick='uploadWall()'>Загрузить</button>"
                + "<button class='ghost' onclick='clearWall()'>Сброс</button></div>"
                + "<div id='wallMsg' class='msg'></div></div>"

                // 4. Display & Accents
                + "<div class='card'><h2>Экран и акцент</h2>"
                + "<div class='row'><span>Колонок в сетке</span><div id='cols' class='chips'></div></div>"
                + "<div class='row'><span>Акцентный цвет</span><div id='accents' class='chips'></div></div>"
                + "<div class='row'><span>Скрыть подписи карточек</span><button id='btnLabels' class='ghost' onclick='toggle(\"hideLabels\")'></button></div>"
                + "<div class='row'><span>Отступы Overscan</span><button id='btnOverscan' class='ghost' onclick='toggle(\"overscan\")'></button></div>"
                + "<div class='row'><span>Запуск цифрами 1–9</span><button id='btnDigits' class='ghost' onclick='toggle(\"digitShortcuts\")'></button></div>"
                + "</div>"

                // 5. Weather city
                + "<div class='card'><h2>Погода — город (<span id='curCity'>—</span>)</h2>"
                + "<div class='flex'><input type='text' id='cityQ' placeholder='Например: Уфа или Москва'>"
                + "<button class='btn' onclick='searchCity()'>Найти</button></div>"
                + "<div id='cityRes' style='margin-top:8px'></div></div>"

                // 6. Apps & Backup
                + "<div class='card'><h2>Приложения (переименование и избранное)</h2><div id='apps'></div></div>"
                + "<div class='card'><h2>Резервная копия JSON</h2><div class='flex'>"
                + "<a class='btn' href='" + base + "/api/backup'>Скачать JSON</a>"
                + "<input type='file' id='bakFile' accept='.json' style='flex:1;font-size:12px'>"
                + "<button class='ghost' onclick='uploadBackup()'>Восстановить</button></div><div id='bakMsg' class='msg'></div></div>"

                + "<script>"
                + "const B='" + base + "';let S={};"
                + "async function load(){S=await(await fetch(B+'/api/state')).json();render();}"
                + "function render(){"
                + "document.getElementById('ymStatus').innerHTML=S.ymConnected?`Подключён аккаунт: <b style='color:#34d399'>${S.ymLogin||'Yandex'}</b>`:'Яндекс Музыка пока не подключена (ТВ-Радио работает без входа).';"
                + "document.getElementById('ymAuthBox').style.display=S.ymConnected?'none':'block';"
                + "let ctl='';if(S.ymConnected){ctl+=`<button class='btn' onclick='mcmd(\"wave\")'>▶ Моя волна</button><button class='ghost' onclick='mcmd(\"likes\")'>♥ Мне нравится</button><button class='ghost' onclick='disconnectYandex()'>Выйти</button>`;}"
                + "if(S.nowPlaying&&S.nowPlaying.active){ctl+=`<button class='ghost' onclick='mcmd(\"prev\")'>⏮</button><button class='ghost' onclick='mcmd(\"toggle\")'>${S.nowPlaying.playing?'⏸':'▶'}</button><button class='ghost' onclick='mcmd(\"next\")'>⏭</button><button class='ghost' onclick='mcmd(\"stop\")'>■</button>`;}"
                + "document.getElementById('ymControls').innerHTML=ctl;"
                + "document.getElementById('radioList').innerHTML=(S.radio||[]).map(r=>`<div class='row'><span><b>${r.name}</b> <small style='color:#8c909b'>${r.genre}</small></span><div class='flex'><button class='ghost' onclick='mcmd(\"radio\",${r.idx})'>▶</button>${r.custom?`<button class='ghost' onclick='delRadio(${r.customIndex})'>✕</button>`:''}</div></div>`).join('');"
                + "document.getElementById('themes').innerHTML=S.themes.map((t,i)=>`<button class='chip ${S.theme===i?'on':''}' onclick='set({theme:${i}})'>${t}</button>`).join('');"
                + "document.getElementById('cols').innerHTML=[3,4,5,6].map(c=>`<button class='chip ${S.columns===c?'on':''}' onclick='set({columns:${c}})'>${c}</button>`).join('');"
                + "document.getElementById('accents').innerHTML=S.accents.map((a,i)=>`<button class='chip ${S.accent===i?'on':''}' onclick='set({accent:${i}})'><span style='display:inline-block;width:8px;height:8px;border-radius:50%;background:${a.hex};margin-right:6px'></span>${a.name}</button>`).join('');"
                + "document.getElementById('btnLabels').textContent=S.hideLabels?'Вкл':'Выкл';"
                + "document.getElementById('btnOverscan').textContent=S.overscan?'Увеличенные':'Стандарт';"
                + "document.getElementById('btnDigits').textContent=S.digitShortcuts?'Вкл':'Выкл';"
                + "document.getElementById('curCity').textContent=S.city||'Авто';"
                + "const sorted=[...S.apps].sort((a,b)=>(b.pinned-a.pinned)||(a.pinIndex-b.pinIndex));"
                + "document.getElementById('apps').innerHTML=sorted.map(a=>`<div class='row'><div><b>${a.label}</b><div style='font-size:11px;color:#717582'>${a.pkg}</div></div><div class='flex'>"
                + "<button class='ghost' onclick='appOp(\"${a.pkg}\",\"pin\")'>${a.pinned?'★':'☆'}</button>"
                + "<button class='ghost' onclick='renameApp(\"${a.pkg}\",\"${a.label.replace(/\"/g,'')}\")'>✎</button>"
                + "<button class='ghost' onclick='appOp(\"${a.pkg}\",\"hide\",${!a.hidden})'>${a.hidden?'Показать':'Скрыть'}</button></div></div>`).join('');"
                + "}"
                + "function uploadApk(){const f=document.getElementById('apkFile').files[0];if(!f)return;const msg=document.getElementById('apkMsg');const bar=document.getElementById('apkBar');const fill=document.getElementById('apkBarFill');bar.style.display='block';fill.style.width='0%';msg.className='msg';msg.textContent='Отправляем '+f.name+'...';const x=new XMLHttpRequest();x.open('POST',B+'/api/install-apk');x.upload.onprogress=e=>{if(e.lengthComputable){const p=Math.round(e.loaded*100/e.total);fill.style.width=p+'%';msg.textContent=`Передача: ${p}% (${(e.loaded/1048576).toFixed(1)} / ${(e.total/1048576).toFixed(1)} МБ)`;}};x.onload=()=>{try{const r=JSON.parse(x.responseText);if(r.ok){fill.style.width='100%';msg.textContent='Готово ('+r.sizeMb+' МБ) — подтвердите установку на экране ТВ!';}else{msg.className='msg err';msg.textContent=r.error||'Ошибка APK';}}catch(e){msg.className='msg err';msg.textContent='Ошибка ответа ТВ';}};x.onerror=()=>{msg.className='msg err';msg.textContent='Ошибка сети — проверьте Wi-Fi/VPN на ТВ';};x.send(f);}"
                + "async function connectYandex(){const tok=document.getElementById('ymTok').value.trim();if(!tok)return;const m=document.getElementById('ymMsg');m.className='msg';m.textContent='Проверяем токен...';const r=await(await fetch(B+'/api/yandex/auth',{method:'POST',body:JSON.stringify({token:tok})})).json();if(r.ok){m.textContent='Подключено: '+r.login+(r.hasPlus?' (Плюс активен)':' (без Плюса возможны ограничения)');document.getElementById('ymTok').value='';await load();}else{m.className='msg err';m.textContent=r.error||'Неверный токен';}}"
                + "async function disconnectYandex(){await fetch(B+'/api/yandex/auth',{method:'DELETE'});await load();}"
                + "async function mcmd(cmd,idx){await fetch(B+'/api/music/cmd',{method:'POST',body:JSON.stringify({cmd,idx:idx||0})});setTimeout(load,700);}"
                + "async function addRadio(){const name=document.getElementById('radName').value.trim();const url=document.getElementById('radUrl').value.trim();const r=await fetch(B+'/api/radio/add',{method:'POST',body:JSON.stringify({name,url})});document.getElementById('ymMsg').textContent=r.ok?'Станция добавлена':'Нужна прямая https:// ссылка на поток';if(r.ok){document.getElementById('radName').value='';document.getElementById('radUrl').value='';await load();}}"
                + "async function delRadio(index){await fetch(B+'/api/radio/remove',{method:'POST',body:JSON.stringify({index})});await load();}"
                + "async function set(obj){await fetch(B+'/api/settings',{method:'POST',body:JSON.stringify(obj)});await load();}"
                + "function toggle(k){set({[k]:!S[k]});}"
                + "async function appOp(pkg,op,hidden){await fetch(B+'/api/app',{method:'POST',body:JSON.stringify({pkg,op,hidden})});await load();}"
                + "async function renameApp(pkg,cur){const n=prompt('Новое название (пусто = сброс):',cur);if(n===null)return;await fetch(B+'/api/app',{method:'POST',body:JSON.stringify({pkg,op:'rename',label:n})});setTimeout(load,400);}"
                + "async function searchCity(){const q=document.getElementById('cityQ').value;const res=await(await fetch(B+'/api/city?q='+encodeURIComponent(q))).json();"
                + "document.getElementById('cityRes').innerHTML=res.map(c=>`<div class='row'><span>${c.name} <small style='color:#8c909b'>${c.sub}</small></span><button class='ghost' onclick='pickCity(${JSON.stringify(c)})'>Выбрать</button></div>`).join('');}"
                + "async function pickCity(c){await fetch(B+'/api/city',{method:'POST',body:JSON.stringify(c)});document.getElementById('cityRes').innerHTML='';await load();}"
                + "async function uploadWall(){const f=document.getElementById('wallFile').files[0];if(!f)return;const r=await fetch(B+'/api/wallpaper',{method:'POST',body:f});document.getElementById('wallMsg').textContent=r.ok?'Обои применены на ТВ!':'Ошибка загрузки';}"
                + "async function clearWall(){await fetch(B+'/api/wallpaper',{method:'DELETE'});document.getElementById('wallMsg').textContent='Обои сброшены';}"
                + "async function uploadBackup(){const f=document.getElementById('bakFile').files[0];if(!f)return;const r=await fetch(B+'/api/backup',{method:'POST',body:await f.text()});document.getElementById('bakMsg').textContent=r.ok?'Настройки восстановлены!':'Ошибка файла';await load();}"
                + "load();</script></body></html>";
    }
}
