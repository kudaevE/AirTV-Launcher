package com.airtv.launcher;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Zero-permission JSON backup/restore (scoped-storage safe on Android 8-15)
 * + on-demand GitHub Release version check (zero background polling).
 */
public final class SettingsBackup {

    private static final String BACKUP_FILENAME = "airtv-backup.json";
    public static final String CURRENT_VERSION = "3.3.0";
    private static final String GITHUB_API_LATEST =
            "https://api.github.com/repos/kudaevE/AirTV-Launcher/releases/latest";

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "airtv-backup");
        t.setDaemon(true);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public interface UpdateCallback {
        void onResult(String message);
    }

    private SettingsBackup() {}

    public static String exportSettings(Context ctx, Prefs prefs) {
        String json = prefs.exportToJson();
        byte[] data = json.getBytes(StandardCharsets.UTF_8);

        // Always save a reliable copy in app-scoped external storage (zero permissions on API 26-35)
        File appDir = ctx.getExternalFilesDir(null);
        if (appDir != null) {
            try (FileOutputStream fos = new FileOutputStream(new File(appDir, BACKUP_FILENAME))) {
                fos.write(data);
            } catch (Exception ignored) {}
        }

        // Also mirror to public Downloads via MediaStore on API 29+ (no storage permission needed)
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

    public static void checkUpdatesAsync(UpdateCallback cb) {
        if (GITHUB_API_LATEST.isEmpty()) {
            MAIN.post(() -> cb.onResult(I18n.t(
                    "Установлена актуальная версия AirTV " + CURRENT_VERSION,
                    "AirTV " + CURRENT_VERSION + " is up to date")));
            return;
        }
        EXEC.execute(() -> {
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(GITHUB_API_LATEST).openConnection();
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                conn.setRequestProperty("User-Agent", "AirTVLauncher/" + CURRENT_VERSION);
                if (conn.getResponseCode() == 200) {
                    try (BufferedReader br = new BufferedReader(
                            new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                        JSONObject o = new JSONObject(sb.toString());
                        String tag = o.optString("tag_name", "").replace("v", "");
                        String msg = tag.isEmpty() || tag.equals(CURRENT_VERSION)
                                ? I18n.t("Установлена последняя версия " + CURRENT_VERSION,
                                        "You are on the latest version " + CURRENT_VERSION)
                                : I18n.t("Доступна новая версия: v" + tag, "New version available: v" + tag);
                        MAIN.post(() -> cb.onResult(msg));
                        return;
                    }
                }
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
            MAIN.post(() -> cb.onResult(I18n.t("Не удалось проверить обновления", "Update check failed")));
        });
    }
}
