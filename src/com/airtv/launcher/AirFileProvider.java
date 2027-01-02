package com.airtv.launcher;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Zero-dependency pure-Java FileProvider serving strictly two whitelisted APKs inside cacheDir:
 * 1) airtv-update.apk   — GitHub Releases OTA self-update
 * 2) airtv-sideload.apk — APK uploaded from phone over local Wi-Fi QR configurator
 */
public final class AirFileProvider extends ContentProvider {

    public static final String AUTHORITY = "com.airtv.launcher.ota";
    public static final String APK_NAME = "airtv-update.apk";
    public static final String SIDELOAD_APK_NAME = "airtv-sideload.apk";

    public static File getUpdateApkFile(Context ctx) {
        return new File(ctx.getCacheDir(), APK_NAME);
    }

    public static Uri getUpdateApkUri() {
        return Uri.parse("content://" + AUTHORITY + "/" + APK_NAME);
    }

    public static File getSideloadApkFile(Context ctx) {
        return new File(ctx.getCacheDir(), SIDELOAD_APK_NAME);
    }

    public static Uri getSideloadApkUri() {
        return Uri.parse("content://" + AUTHORITY + "/" + SIDELOAD_APK_NAME);
    }

    /**
     * Deletes stale downloaded/sideloaded APK & temp files older than maxAgeMs
     * so large (up to 250 MB) sideloaded installers never permanently clog 8 GB TV flash storage.
     */
    public static void cleanupStaleApks(Context ctx, long maxAgeMs) {
        if (ctx == null) return;
        File dir = ctx.getApplicationContext().getCacheDir();
        if (dir == null) return;
        long cutoff = System.currentTimeMillis() - Math.max(0L, maxAgeMs);
        String[] names = {
                APK_NAME, SIDELOAD_APK_NAME,
                "airtv-update.tmp", "airtv-sideload.tmp", "airtv-wall.tmp"
        };
        for (String name : names) {
            try {
                File f = new File(dir, name);
                if (f.exists() && f.lastModified() <= cutoff) {
                    f.delete();
                }
            } catch (Exception ignored) {}
        }
    }

    private File resolveAllowedFile(Context ctx, Uri uri) {
        String seg = uri != null ? uri.getLastPathSegment() : "";
        if (APK_NAME.equals(seg)) return getUpdateApkFile(ctx);
        if (SIDELOAD_APK_NAME.equals(seg)) return getSideloadApkFile(ctx);
        return null;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        return "application/vnd.android.package-archive";
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        Context ctx = getContext();
        if (ctx == null) return null;
        File f = resolveAllowedFile(ctx, uri);
        if (f == null) return null;
        String[] cols = (projection != null && projection.length > 0)
                ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(cols, 1);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) {
                row[i] = f.getName();
            } else if (OpenableColumns.SIZE.equals(cols[i])) {
                row[i] = f.exists() ? f.length() : 0L;
            }
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        Context ctx = getContext();
        if (ctx == null) throw new FileNotFoundException("No context");
        File f = resolveAllowedFile(ctx, uri);
        if (f == null) throw new FileNotFoundException("Not allowed");
        if (!f.exists()) throw new FileNotFoundException("APK missing");
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) { return null; }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) { return 0; }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) { return 0; }
}
