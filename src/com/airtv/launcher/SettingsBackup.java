package com.airtv.launcher;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Zero-permission JSON backup/restore (scoped-storage safe on Android 8-15)
 * + on-demand GitHub Releases OTA updater (downloads & triggers native Android package installer).
 */
public final class SettingsBackup {

    private static final String BACKUP_FILENAME = "airtv-backup.json";
    public static final String CURRENT_VERSION = "6.1.0";
    private static final String GITHUB_API_LATEST =
            "https://api.github.com/repos/kudaevE/AirTV-Launcher/releases/latest";

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "airtv-backup");
        t.setDaemon(true);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static final class UpdateInfo {
        public final boolean ok;
        public final boolean hasUpdate;
        public final String latestVersion;
        public final String releaseNotes;
        public final String apkUrl;
        public final String message;

        public UpdateInfo(boolean ok, boolean hasUpdate, String latestVersion,
                          String releaseNotes, String apkUrl, String message) {
            this.ok = ok;
            this.hasUpdate = hasUpdate;
            this.latestVersion = latestVersion;
            this.releaseNotes = releaseNotes;
            this.apkUrl = apkUrl;
            this.message = message;
        }
    }

    public interface UpdateCallback {
        void onResult(String message);
    }

    public interface DetailedUpdateCallback {
        void onResult(UpdateInfo info);
    }

    public interface DownloadCallback {
        void onFinished(boolean ok, String message);
    }

    private SettingsBackup() {}

    public static String exportSettings(Context ctx, Prefs prefs) {
        String json = prefs.exportToJson();
        byte[] data = json.getBytes(StandardCharsets.UTF_8);

        File appDir = ctx.getExternalFilesDir(null);
        if (appDir != null) {
            try (FileOutputStream fos = new FileOutputStream(new File(appDir, BACKUP_FILENAME))) {
                fos.write(data);
            } catch (Exception ignored) {}
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.Downloads.DISPLAY_NAME, BACKUP_FILENAME);
                cv.put(MediaStore.Downloads.MIME_TYPE, "application/json");
                cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                Uri uri = ctx.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri != null) {
                    try (OutputStream os = ctx.getContentResolver().openOutputStream(uri)) {
                        if (os != null) {
                            os.write(data);
                            return I18n.t("Сохранено в Download/airtv-backup.json",
                                    "Saved to Download/airtv-backup.json");
                        }
                    }
                }
            } catch (Exception ignored) {}
        }

        return appDir != null
                ? I18n.t("Сохранено в ", "Saved to ") + new File(appDir, BACKUP_FILENAME).getPath()
                : I18n.t("Ошибка сохранения", "Export failed");
    }

    public static boolean importSettings(Context ctx, Prefs prefs) {
        File[] candidates = new File[]{
                new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), BACKUP_FILENAME),
                ctx.getExternalFilesDir(null) != null ? new File(ctx.getExternalFilesDir(null), BACKUP_FILENAME) : null
        };
        for (File f : candidates) {
            if (f != null && f.exists() && f.canRead()) {
                try (FileInputStream fis = new FileInputStream(f);
                     BufferedReader br = new BufferedReader(new InputStreamReader(fis, StandardCharsets.UTF_8))) {
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                    if (prefs.importFromJson(sb.toString())) return true;
                } catch (Exception ignored) {}
            }
        }
        return false;
    }

    private static final long SILENT_CHECK_INTERVAL_MS = 72L * 3600L * 1000L;

    public static void checkUpdatesAsync(UpdateCallback cb) {
        checkUpdatesDetailedAsync(info -> cb.onResult(info.message));
    }

    /**
     * Quietly checks GitHub Releases at most once every 3 days; stores newer tag for the tiny
     * Settings dot badge without showing any popups or blocking the UI thread.
     */
    public static void checkUpdatesSilentlyIfDue(Prefs prefs, Runnable onBadgeUpdated) {
        if (prefs == null) return;
        long now = System.currentTimeMillis();
        if (now - prefs.getLastOtaCheckMs() < SILENT_CHECK_INTERVAL_MS) return;
        prefs.setLastOtaCheckMs(now);
        checkUpdatesDetailedAsync(info -> {
            if (info.ok) {
                prefs.setAvailableUpdateTag(info.hasUpdate ? info.latestVersion : "");
                if (onBadgeUpdated != null) onBadgeUpdated.run();
            }
        });
    }

    public static void checkUpdatesDetailedAsync(DetailedUpdateCallback cb) {
        EXEC.execute(() -> {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(GITHUB_API_LATEST).openConnection();
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(6000);
                conn.setRequestProperty("User-Agent", "AirTVLauncher/" + CURRENT_VERSION);
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                if (conn.getResponseCode() == 200) {
                    try (BufferedReader br = new BufferedReader(
                            new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                        JSONObject o = new JSONObject(sb.toString());
                        String tag = o.optString("tag_name", "").replaceFirst("^[vV]", "").trim();
                        String notes = o.optString("body", "").trim();
                        String apkUrl = "";
                        JSONArray assets = o.optJSONArray("assets");
                        if (assets != null) {
                            for (int i = 0; i < assets.length(); i++) {
                                JSONObject a = assets.optJSONObject(i);
                                if (a != null && a.optString("name", "").endsWith(".apk")) {
                                    apkUrl = a.optString("browser_download_url", "");
                                    break;
                                }
                            }
                        }
                        boolean newer = isNewerVersion(tag, CURRENT_VERSION);
                        String msg = newer
                                ? I18n.t("Доступна новая версия: v" + tag, "New version available: v" + tag)
                                : I18n.t("Установлена последняя версия v" + CURRENT_VERSION,
                                        "You are on the latest version v" + CURRENT_VERSION);
                        UpdateInfo info = new UpdateInfo(true, newer, tag, notes, apkUrl, msg);
                        MAIN.post(() -> cb.onResult(info));
                        return;
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
            UpdateInfo err = new UpdateInfo(false, false, CURRENT_VERSION, "", "",
                    I18n.t("Не удалось проверить обновления", "Update check failed"));
            MAIN.post(() -> cb.onResult(err));
        });
    }

    /**
     * Downloads the release APK from GitHub over HTTPS into cacheDir and launches Android's
     * native package installer via AirFileProvider (zero external dependencies).
     */
    public static void downloadAndInstallUpdateAsync(Context ctx, String apkUrl, DownloadCallback cb) {
        final Context appCtx = ctx.getApplicationContext();
        EXEC.execute(() -> {
            if (apkUrl == null || apkUrl.isEmpty()) {
                MAIN.post(() -> cb.onFinished(false, I18n.t("Ссылка на APK не найдена", "APK link missing")));
                return;
            }
            HttpURLConnection conn = null;
            try {
                String currentUrl = apkUrl;
                for (int hop = 0; hop < 5; hop++) {
                    conn = (HttpURLConnection) new URL(currentUrl).openConnection();
                    conn.setConnectTimeout(10000);
                    conn.setReadTimeout(15000);
                    conn.setInstanceFollowRedirects(true);
                    conn.setRequestProperty("User-Agent", "AirTVLauncher/" + CURRENT_VERSION);
                    int code = conn.getResponseCode();
                    if (code >= 300 && code < 400) {
                        String next = conn.getHeaderField("Location");
                        conn.disconnect();
                        if (next == null || next.isEmpty()) break;
                        currentUrl = next;
                    } else {
                        break;
                    }
                }
                if (conn == null || conn.getResponseCode() != 200) {
                    MAIN.post(() -> cb.onFinished(false, I18n.t("Ошибка загрузки APK", "APK download failed")));
                    return;
                }
                File dst = AirFileProvider.getUpdateApkFile(appCtx);
                File tmp = new File(appCtx.getCacheDir(), "airtv-update.tmp");
                try (InputStream is = conn.getInputStream();
                     FileOutputStream fos = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[16384];
                    int r;
                    while ((r = is.read(buf)) > 0) fos.write(buf, 0, r);
                }
                if (dst.exists()) dst.delete();
                if (!tmp.renameTo(dst) || dst.length() < 30000) {
                    MAIN.post(() -> cb.onFinished(false, I18n.t("Файл обновления повреждён", "Corrupted APK")));
                    return;
                }
                MAIN.post(() -> {
                    try {
                        Uri uri = AirFileProvider.getUpdateApkUri();
                        Intent install = new Intent(Intent.ACTION_VIEW);
                        install.setDataAndType(uri, "application/vnd.android.package-archive");
                        install.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        appCtx.startActivity(install);
                        cb.onFinished(true, I18n.t("Открыт установщик обновления", "Installer opened"));
                    } catch (Exception e) {
                        cb.onFinished(false, I18n.t("Разрешите установку из AirTV в настройках ТВ",
                                "Allow unknown apps for AirTV in TV settings"));
                    }
                });
            } catch (Exception e) {
                MAIN.post(() -> cb.onFinished(false, I18n.t("Ошибка загрузки обновления", "Download failed")));
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    public static boolean isNewerVersion(String remote, String local) {
        if (remote == null || remote.isEmpty()) return false;
        String[] rp = remote.split("\\.");
        String[] lp = local.split("\\.");
        int n = Math.max(rp.length, lp.length);
        for (int i = 0; i < n; i++) {
            int rv = i < rp.length ? parseIntSafe(rp[i]) : 0;
            int lv = i < lp.length ? parseIntSafe(lp[i]) : 0;
            if (rv != lv) return rv > lv;
        }
        return false;
    }

    private static int parseIntSafe(String s) {
        try {
            return Integer.parseInt(s.replaceAll("[^0-9]", ""));
        } catch (Exception e) {
            return 0;
        }
    }
}
