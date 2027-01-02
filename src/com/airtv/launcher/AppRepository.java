package com.airtv.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.os.UserManager;
import android.util.LruCache;

import java.io.File;
import java.io.FileOutputStream;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Ultra-lightweight PackageManager loader, RGB_565 card bitmap cache,
 * and per-app dominant accent color extractor for reactive cinema glow.
 */
public final class AppRepository {

    public interface AppsCallback {
        void onAppsLoaded(List<AppModel> allApps);
    }

    public interface CardCallback {
        void onCardReady(String key, Bitmap bmp, int accentColor);
    }

    // Known non-user OEM/MStar dummy launcher stubs filtered cleanly
    private static final Set<String> IGNORED_SYSTEM_STUBS = new HashSet<>(Arrays.asList(
            "com.mstar.android.tv.disclaimercustomization",
            "com.mediatek.wwtv.disclaimercustomization"
    ));

    private static final String[] DEFAULT_FAVORITE_CANDIDATES = {
            "com.teamsmart.videomanager.tv",
            "com.liskovsoft.smarttubetv.beta",
            "com.google.android.youtube.tv",
            "ru.kinopoisk.tv",
            "ru.kinopoisk",
            "com.vk.tv",
            "com.movielab.tv",
            "top.rootu.lampa",
            "com.happproxy",
            "su.happ.proxyutility",
            "ru.ivi.client",
            "ru.rt.video.app.tv",
            "org.videolan.vlc",
            "org.xbmc.kodi",
            "ru.yourok.torrserve"
    };

    private final Context appContext;
    private final PackageManager pm;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "airtv-apps-io");
        t.setPriority(Thread.NORM_PRIORITY - 1);
        t.setDaemon(true);
        return t;
    });

    private final LruCache<String, Bitmap> cardCache;
    private final Map<String, Integer> accentCache = Collections.synchronizedMap(new HashMap<>());
    private volatile List<AppModel> cachedApps = Collections.emptyList();
    private volatile int lastPackageSignature = 0;

    public AppRepository(Context context) {
        this.appContext = context.getApplicationContext();
        this.pm = this.appContext.getPackageManager();

        long maxMemKB = Runtime.getRuntime().maxMemory() / 1024L;
        int cacheKB = (int) Math.min(5120L, Math.max(2048L, maxMemKB / 12L));
        this.cardCache = new LruCache<String, Bitmap>(cacheKB) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return Math.max(1, value.getByteCount() / 1024);
            }
        };
    }

    public List<AppModel> getCachedApps() {
        return cachedApps;
    }

    public int getCachedAccent(String pkg) {
        Integer c = accentCache.get(pkg);
        return c != null ? c : 0xFF94A3B8;
    }

    public boolean isUserUnlocked() {
        try {
            UserManager um = (UserManager) appContext.getSystemService(Context.USER_SERVICE);
            return um == null || um.isUserUnlocked();
        } catch (Exception e) {
            return true;
        }
    }

    public static File getCustomPosterFile(Context ctx, String pkg) {
        if (ctx == null || pkg == null || pkg.isEmpty()) return null;
        File dir = new File(ctx.getApplicationContext().getFilesDir(), "posters");
        String safe = pkg.replaceAll("[^a-zA-Z0-9._-]", "_");
        return new File(dir, safe + ".jpg");
    }

    public static boolean hasCustomPoster(Context ctx, String pkg) {
        File f = getCustomPosterFile(ctx, pkg);
        return f != null && f.exists() && f.length() > 128;
    }

    public static boolean saveCustomPoster(Context ctx, String pkg, File sourceFile) {
        if (ctx == null || pkg == null || pkg.isEmpty() || sourceFile == null || !sourceFile.exists() || sourceFile.length() < 128) {
            return false;
        }
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(sourceFile.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false;

            int sample = 1;
            while (bounds.outWidth / (sample * 2) >= 480 && bounds.outHeight / (sample * 2) >= 270) {
                sample *= 2;
            }
            BitmapFactory.Options dec = new BitmapFactory.Options();
            dec.inSampleSize = sample;
            dec.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap src = BitmapFactory.decodeFile(sourceFile.getAbsolutePath(), dec);
            return writeCroppedPoster(ctx, pkg, src);
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean saveCustomPoster(Context ctx, String pkg, byte[] rawBytes) {
        if (ctx == null || pkg == null || pkg.isEmpty() || rawBytes == null || rawBytes.length < 128) return false;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false;

            int sample = 1;
            while (bounds.outWidth / (sample * 2) >= 480 && bounds.outHeight / (sample * 2) >= 270) {
                sample *= 2;
            }
            BitmapFactory.Options dec = new BitmapFactory.Options();
            dec.inSampleSize = sample;
            dec.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap src = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.length, dec);
            return writeCroppedPoster(ctx, pkg, src);
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean writeCroppedPoster(Context ctx, String pkg, Bitmap src) throws Exception {
        if (src == null) return false;
        // Center-crop to crisp 480x270 (16:9) RGB_565 poster (~20 KB on disk)
        Bitmap out = Bitmap.createBitmap(480, 270, Bitmap.Config.RGB_565);
        Canvas c = new Canvas(out);
        float scale = Math.max(480f / src.getWidth(), 270f / src.getHeight());
        int cw = Math.round(480f / scale);
        int ch = Math.round(270f / scale);
        int ox = Math.max(0, (src.getWidth() - cw) / 2);
        int oy = Math.max(0, (src.getHeight() - ch) / 2);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        c.drawBitmap(src, new Rect(ox, oy, Math.min(src.getWidth(), ox + cw), Math.min(src.getHeight(), oy + ch)),
                new Rect(0, 0, 480, 270), p);
        src.recycle();

        File f = getCustomPosterFile(ctx, pkg);
        if (f.getParentFile() != null && !f.getParentFile().exists()) f.getParentFile().mkdirs();
        try (FileOutputStream fos = new FileOutputStream(f)) {
            out.compress(Bitmap.CompressFormat.JPEG, 88, fos);
        }
        out.recycle();
        return true;
    }

    public static void deleteCustomPoster(Context ctx, String pkg) {
        File f = getCustomPosterFile(ctx, pkg);
        if (f != null && f.exists()) f.delete();
    }

    public void loadAppsAsync(Prefs prefs, AppsCallback callback) {
        ioExecutor.execute(() -> {
            boolean unlocked = isUserUnlocked();
            List<AppModel> loaded = queryInstalledApps(prefs);
            cachedApps = loaded;
            lastPackageSignature = computeSignature(loaded);

            // Never lock in initial defaults during Direct Boot before user storage unlocks
            if (unlocked && !prefs.isPinnedInitialized() && loaded.size() >= 2) {
                prefs.setPinnedPackages(pickInitialFavorites(loaded));
            }

            mainHandler.post(() -> callback.onAppsLoaded(loaded));
        });
    }

    /**
     * Lightweight background check for onResume(): detects APKs installed/removed via USB
     * file managers or ADB while MainActivity was paused in onStop(). Zero UI flicker if unchanged.
     */
    public void reloadIfPackagesChangedAsync(Prefs prefs, AppsCallback callback) {
        ioExecutor.execute(() -> {
            List<AppModel> loaded = queryInstalledApps(prefs);
            int sig = computeSignature(loaded);
            if (sig != lastPackageSignature || loaded.size() != cachedApps.size()) {
                cachedApps = loaded;
                lastPackageSignature = sig;
                mainHandler.post(() -> callback.onAppsLoaded(loaded));
            }
        });
    }

    private static int computeSignature(List<AppModel> list) {
        int h = list.size() * 31;
        for (AppModel a : list) {
            h = 31 * h + a.packageName.hashCode();
            h = 31 * h + a.label.hashCode();
        }
        return h;
    }

    private List<AppModel> queryInstalledApps(Prefs prefs) {
        String selfPkg = appContext.getPackageName();
        Map<String, AppModel> byPkg = new LinkedHashMap<>();

        Intent leanbackIntent = new Intent(Intent.ACTION_MAIN);
        leanbackIntent.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        collectFromIntent(leanbackIntent, true, selfPkg, prefs, byPkg);

        Intent stdIntent = new Intent(Intent.ACTION_MAIN);
        stdIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        collectFromIntent(stdIntent, false, selfPkg, prefs, byPkg);

        List<AppModel> result = new ArrayList<>(byPkg.values());
        Collator collator = Collator.getInstance(I18n.locale());
        collator.setStrength(Collator.PRIMARY);
        Collections.sort(result, (a, b) -> collator.compare(a.label, b.label));
        return result;
    }

    private void collectFromIntent(Intent intent, boolean isLeanback, String selfPkg,
                                   Prefs prefs, Map<String, AppModel> byPkg) {
        List<ResolveInfo> list = pm.queryIntentActivities(intent, 0);
        if (list == null) return;
        for (ResolveInfo ri : list) {
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (selfPkg.equals(pkg) || IGNORED_SYSTEM_STUBS.contains(pkg) || byPkg.containsKey(pkg)) {
                continue;
            }
            String custom = prefs != null ? prefs.getCustomAppLabel(pkg) : "";
            String finalLabel;
            if (!custom.isEmpty()) {
                finalLabel = custom;
            } else {
                CharSequence label = ri.loadLabel(pm);
                finalLabel = label != null ? label.toString().trim() : pkg;
            }
            byPkg.put(pkg, new AppModel(pkg, ri.activityInfo.name, finalLabel, isLeanback));
        }
    }

    private List<String> pickInitialFavorites(List<AppModel> installed) {
        List<String> pinned = new ArrayList<>();
        Map<String, AppModel> map = new LinkedHashMap<>();
        for (AppModel a : installed) map.put(a.packageName, a);

        for (String candidate : DEFAULT_FAVORITE_CANDIDATES) {
            if (map.containsKey(candidate) && pinned.size() < 5) {
                pinned.add(candidate);
            }
        }
        for (AppModel a : installed) {
            if (pinned.size() >= 5) break;
            if (a.isLeanback && !pinned.contains(a.packageName)) pinned.add(a.packageName);
        }
        for (AppModel a : installed) {
            if (pinned.size() >= 5) break;
            if (!pinned.contains(a.packageName)) pinned.add(a.packageName);
        }
        return pinned;
    }

    public void loadCardAsync(AppModel app, int widthPx, int heightPx, boolean darkUnified, CardCallback callback) {
        final String key = app.packageName + "_" + widthPx + "x" + heightPx + "_" + (darkUnified ? "d" : "o");
        Bitmap cached = cardCache.get(key);
        if (cached != null) {
            callback.onCardReady(key, cached, getCachedAccent(app.packageName));
            return;
        }
        ioExecutor.execute(() -> {
            Bitmap existing = cardCache.get(key);
            if (existing != null) {
                int acc = getCachedAccent(app.packageName);
                mainHandler.post(() -> callback.onCardReady(key, existing, acc));
                return;
            }
            Bitmap rendered = renderCardBitmap(app, widthPx, heightPx, darkUnified);
            if (rendered != null) {
                cardCache.put(key, rendered);
                int acc = getCachedAccent(app.packageName);
                mainHandler.post(() -> callback.onCardReady(key, rendered, acc));
            }
        });
    }

    private Bitmap renderCardBitmap(AppModel app, int w, int h, boolean darkUnified) {
        if (w <= 0 || h <= 0) return null;
        try {
            // 0. User-uploaded custom 16:9 poster takes highest priority
            File customPoster = getCustomPosterFile(appContext, app.packageName);
            if (customPoster != null && customPoster.exists() && customPoster.length() > 128) {
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inPreferredConfig = Bitmap.Config.RGB_565;
                Bitmap raw = BitmapFactory.decodeFile(customPoster.getAbsolutePath(), opts);
                if (raw != null) {
                    Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
                    Canvas c = new Canvas(out);
                    float sc = Math.max((float) w / raw.getWidth(), (float) h / raw.getHeight());
                    int cw = Math.round(w / sc);
                    int ch = Math.round(h / sc);
                    int ox = Math.max(0, (raw.getWidth() - cw) / 2);
                    int oy = Math.max(0, (raw.getHeight() - ch) / 2);
                    c.drawBitmap(raw, new Rect(ox, oy, Math.min(raw.getWidth(), ox + cw), Math.min(raw.getHeight(), oy + ch)),
                            new Rect(0, 0, w, h), new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
                    raw.recycle();
                    accentCache.put(app.packageName, extractAccentFromBitmap(out, app.packageName));
                    return out;
                }
            }

            // 1. Hand-crafted dark studio artwork for ugly system / white-box apps
            CardArtwork.StyledResult styled = CardArtwork.renderCustomCard(app.packageName, w, h, darkUnified);
            if (styled != null) {
                accentCache.put(app.packageName, styled.accentColor);
                return styled.bitmap;
            }

            ComponentName cn = new ComponentName(app.packageName, app.activityName);
            Drawable banner = null;
            try { banner = pm.getActivityBanner(cn); } catch (Exception ignored) {}
            if (banner == null) {
                try { banner = pm.getApplicationBanner(app.packageName); } catch (Exception ignored) {}
            }

            if (banner != null) {
                int bw = banner.getIntrinsicWidth();
                int bh = banner.getIntrinsicHeight();
                if (bw <= 0 || bh <= 0 || (float) bw / bh >= 1.25f) {
                    Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
                    Canvas c = new Canvas(out);
                    c.drawColor(0xFF101114);
                    banner.setBounds(0, 0, w, h);
                    banner.draw(c);
                    if (darkUnified) {
                        CardArtwork.applyNocturnalBalanceIfBright(out);
                    }
                    accentCache.put(app.packageName, extractAccentFromBitmap(out, app.packageName));
                    return out;
                }
            }

            Drawable icon = null;
            try { icon = pm.getActivityIcon(cn); } catch (Exception ignored) {}
            if (icon == null) {
                try { icon = pm.getApplicationIcon(app.packageName); } catch (Exception ignored) {}
            }

            int accent = extractDominantColor(icon, app.packageName);
            accentCache.put(app.packageName, accent);

            // Matte obsidian card surface with a subtle tonal shift (zero generic bright gradient)
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
            Canvas c = new Canvas(out);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);

            int topColor = blendObsidian(accent, 0.16f, 24);
            int botColor = blendObsidian(accent, 0.06f, 12);
            p.setShader(new LinearGradient(0, 0, 0, h, topColor, botColor, Shader.TileMode.CLAMP));
            c.drawRect(0, 0, w, h, p);

            if (icon != null) {
                int iconSize = Math.round(Math.min(w, h) * 0.56f);
                int left = (w - iconSize) / 2;
                int top = (h - iconSize) / 2;
                icon.setBounds(new Rect(left, top, left + iconSize, top + iconSize));
                icon.draw(c);
            }
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    private int extractAccentFromBitmap(Bitmap src, String seed) {
        try {
            Bitmap tiny = Bitmap.createScaledBitmap(src, 16, 9, true);
            int color = samplePixels(tiny, seed);
            tiny.recycle();
            return color;
        } catch (Throwable t) {
            return fallbackColor(seed);
        }
    }

    private int extractDominantColor(Drawable drawable, String seed) {
        if (drawable != null) {
            try {
                Bitmap tiny = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(tiny);
                drawable.setBounds(0, 0, 16, 16);
                drawable.draw(c);
                int color = samplePixels(tiny, seed);
                tiny.recycle();
                return color;
            } catch (Throwable ignored) {}
        }
        return fallbackColor(seed);
    }

    private int samplePixels(Bitmap tiny, String seed) {
        int w = tiny.getWidth();
        int h = tiny.getHeight();
        int[] pixels = new int[w * h];
        tiny.getPixels(pixels, 0, w, 0, 0, w, h);

        long rSum = 0, gSum = 0, bSum = 0, count = 0;
        for (int px : pixels) {
            int a = (px >>> 24) & 0xFF;
            if (a < 180) continue;
            int r = (px >>> 16) & 0xFF;
            int g = (px >>> 8) & 0xFF;
            int b = px & 0xFF;
            if (r > 235 && g > 235 && b > 235) continue;
            if (r < 22 && g < 22 && b < 22) continue;
            int sat = Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
            int weight = sat > 40 ? 5 : 1;
            rSum += (long) r * weight;
            gSum += (long) g * weight;
            bSum += (long) b * weight;
            count += weight;
        }
        if (count > 0) {
            return Color.rgb((int) (rSum / count), (int) (gSum / count), (int) (bSum / count));
        }
        return fallbackColor(seed);
    }

    private int fallbackColor(String seed) {
        if (seed.contains("happ")) return 0xFF34D399;
        if (seed.contains("youtube")) return 0xFFEF4444;
        if (seed.contains("kinopoisk")) return 0xFFF97316;
        if (seed.contains("vk")) return 0xFF3B82F6;
        return 0xFF9CA3AF;
    }

    private int blendObsidian(int color, float factor, int baseLuma) {
        int r = Math.round(baseLuma + (Color.red(color) - baseLuma) * factor);
        int g = Math.round(baseLuma + (Color.green(color) - baseLuma) * factor);
        int b = Math.round(baseLuma + (Color.blue(color) - baseLuma) * factor);
        return Color.rgb(clamp(r), clamp(g), clamp(b));
    }

    private int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }

    public boolean launchApp(Context ctx, AppModel app) {
        try {
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(app.isLeanback ? Intent.CATEGORY_LEANBACK_LAUNCHER : Intent.CATEGORY_LAUNCHER);
            intent.setComponent(new ComponentName(app.packageName, app.activityName));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            ctx.startActivity(intent);
            return true;
        } catch (Exception e) {
            try {
                Intent fallback = pm.getLeanbackLaunchIntentForPackage(app.packageName);
                if (fallback == null) fallback = pm.getLaunchIntentForPackage(app.packageName);
                if (fallback != null) {
                    fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(fallback);
                    return true;
                }
            } catch (Exception ignored) {}
            return false;
        }
    }

    public boolean launchPackage(Context ctx, String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        try {
            Intent intent = pm.getLeanbackLaunchIntentForPackage(pkg);
            if (intent == null) intent = pm.getLaunchIntentForPackage(pkg);
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                ctx.startActivity(intent);
                return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    public boolean isPackageInstalled(String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        try {
            pm.getPackageInfo(pkg, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public void trimMemory() {
        cardCache.evictAll();
    }

    public void shutdown() {
        cardCache.evictAll();
        ioExecutor.shutdownNow();
    }
}
