package com.airtv.launcher;

import android.app.Application;
import android.content.ComponentCallbacks2;
import android.os.Build;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.List;

/**
 * Lightweight Application entry point with centralized low-RAM trim hooks,
 * custom Manrope font init, and crash trace logger for public beta diagnostics.
 */
public final class AirTvApp extends Application {

    public interface TrimListener {
        void onTrim(int level);
    }

    private static AirTvApp instance;
    private final List<WeakReference<TrimListener>> trimListeners = new ArrayList<>();

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        Ui.initFonts(this);
        installCrashLogger();
    }

    private void installCrashLogger() {
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, ex) -> {
            try {
                File dir = getExternalFilesDir(null);
                if (dir != null) {
                    File log = new File(dir, "airtv-crash.txt");
                    try (PrintWriter pw = new PrintWriter(new FileWriter(log, false))) {
                        pw.println("AirTV Launcher Crash Report");
                        pw.println("Time: " + new Date());
                        pw.println("Device: " + Build.MANUFACTURER + " " + Build.MODEL + " (API " + Build.VERSION.SDK_INT + ")");
                        pw.println("Thread: " + thread.getName());
                        ex.printStackTrace(pw);
                    }
                }
            } catch (Throwable ignored) {}
            if (prev != null) prev.uncaughtException(thread, ex);
        });
    }

    public static AirTvApp get() {
        return instance;
    }

    public void addTrimListener(TrimListener listener) {
        synchronized (trimListeners) {
            trimListeners.add(new WeakReference<>(listener));
        }
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            synchronized (trimListeners) {
                Iterator<WeakReference<TrimListener>> it = trimListeners.iterator();
                while (it.hasNext()) {
                    TrimListener l = it.next().get();
                    if (l == null) {
                        it.remove();
                    } else {
                        l.onTrim(level);
                    }
                }
            }
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND);
    }
}
