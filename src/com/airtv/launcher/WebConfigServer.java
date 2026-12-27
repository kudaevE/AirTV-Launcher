package com.airtv.launcher;

import android.os.Handler;
import android.os.Looper;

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
 * On-demand zero-dependency local Wi-Fi HTTP configurator (0% CPU and 0 open ports when closed).
 * Starts ONLY while WebConfigOverlay is visible on the TV screen; lets users configure themes,
 * custom wallpapers, weather city, app pinning/renaming/reordering, and JSON backups from any phone!
 */
public final class WebConfigServer {

    public interface StatusListener {
        void onClientConnected(String clientIp);
    }

    private static final int DEFAULT_PORT = 8765;
    private static final int MAX_BODY_BYTES = 6 * 1024 * 1024;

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
                client.setSoTimeout(10000);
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
            InputStream in = new BufferedInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();

            String reqLine = readLine(in);
            if (reqLine == null || reqLine.isEmpty()) return;
            String[] parts = reqLine.split(" ");
            if (parts.length < 2) return;
            String method = parts[0].toUpperCase(Locale.US);
            String fullPath = parts[1];

            int contentLength = 0;
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    String key = line.substring(0, colon).trim().toLowerCase(Locale.US);
                    if ("content-length".equals(key)) {
                        try { contentLength = Integer.parseInt(line.substring(colon + 1).trim()); } catch (Exception ignored) {}
                    }
                }
            }

            if (contentLength > MAX_BODY_BYTES) {
                sendText(out, 413, "text/plain", "Payload too large");
                return;
            }
            byte[] body = new byte[Math.max(0, contentLength)];
            int off = 0;
            while (off < body.length) {
                int r = in.read(body, off, body.length - off);
                if (r < 0) break;
                off += r;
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
                + ".card h2{font-size:14px;color:#8c909b;font-weight:500;margin:0 0 12px;text-transform:uppercase;letter-spacing:.06em}"
                + ".chips{display:flex;flex-wrap:wrap;gap:8px}"
                + ".chip{background:#1a1d26;color:#d4d7df;border:1px solid #2a2e3b;border-radius:10px;padding:8px 12px;font-size:13px;cursor:pointer}"
                + ".chip.on{background:#f2f3f5;color:#090a0d;border-color:#f2f3f5;font-weight:600}"
                + ".row{display:flex;align-items:center;justify-content:space-between;padding:9px 0;border-top:1px solid #1b1e28}"
                + ".row:first-of-type{border-top:0}"
                + "input[type=text]{flex:1;background:#181b24;border:1px solid #2c3040;color:#fff;border-radius:10px;padding:9px 12px;font-size:14px}"
                + "button.btn{background:#f2f3f5;color:#090a0d;border:0;border-radius:10px;padding:9px 14px;font-weight:600;font-size:13px;cursor:pointer}"
                + "button.ghost{background:#1b1e28;color:#e5e7eb;border:1px solid #2c3040;border-radius:10px;padding:7px 11px;font-size:12px;cursor:pointer}"
                + ".flex{display:flex;gap:8px;align-items:center}.msg{color:#34d399;font-size:12px;margin-top:8px;min-height:16px}"
                + "</style></head><body>"
                + "<h1>AirTV Launcher</h1><p class='sub'>Настройка телевизора в реальном времени по Wi-Fi</p>"
                + "<div class='card'><h2>Темы оформления</h2><div id='themes' class='chips'></div></div>"
                + "<div class='card'><h2>Свои обои</h2>"
                + "<div class='flex'><input type='file' id='wallFile' accept='image/*' style='flex:1;font-size:12px'>"
                + "<button class='btn' onclick='uploadWall()'>Загрузить</button>"
                + "<button class='ghost' onclick='clearWall()'>Сброс</button></div>"
                + "<div id='wallMsg' class='msg'></div></div>"
                + "<div class='card'><h2>Экран и акцент</h2>"
                + "<div class='row'><span>Колонок в сетке</span><div id='cols' class='chips'></div></div>"
                + "<div class='row'><span>Акцентный цвет</span><div id='accents' class='chips'></div></div>"
                + "<div class='row'><span>Скрыть подписи карточек</span><button id='btnLabels' class='ghost' onclick='toggle(\"hideLabels\")'></button></div>"
                + "<div class='row'><span>Отступы Overscan</span><button id='btnOverscan' class='ghost' onclick='toggle(\"overscan\")'></button></div>"
                + "<div class='row'><span>Запуск цифрами 1–9</span><button id='btnDigits' class='ghost' onclick='toggle(\"digitShortcuts\")'></button></div>"
                + "</div>"
                + "<div class='card'><h2>Погода — город (<span id='curCity'>—</span>)</h2>"
                + "<div class='flex'><input type='text' id='cityQ' placeholder='Например: Уфа или Москва'>"
                + "<button class='btn' onclick='searchCity()'>Найти</button></div>"
                + "<div id='cityRes' style='margin-top:8px'></div></div>"
                + "<div class='card'><h2>Приложения (переименование и избранное)</h2><div id='apps'></div></div>"
                + "<div class='card'><h2>Резервная копия JSON</h2><div class='flex'>"
                + "<a class='btn' style='text-decoration:none' href='" + base + "/api/backup'>Скачать JSON</a>"
                + "<input type='file' id='bakFile' accept='.json' style='flex:1;font-size:12px'>"
                + "<button class='ghost' onclick='uploadBackup()'>Восстановить</button></div><div id='bakMsg' class='msg'></div></div>"
                + "<script>"
                + "const B='" + base + "';let S={};"
                + "async function load(){S=await(await fetch(B+'/api/state')).json();render();}"
                + "function render(){"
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
