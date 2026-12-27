package com.airtv.launcher;

import android.content.Context;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * Clean modular registry for top-bar widgets.
 * Add new modules (e.g. HDMI Inputs, Media, TorrServe) by implementing TopModule
 * and registering it here.
 */
public final class ModuleRegistry {

    public interface TopModule {
        String getId();
        boolean isEnabled(Prefs prefs);
        View createView(Context context, MainActivity host);
        void onStart(MainActivity host);
        void onStop(MainActivity host);
        default void onResume(MainActivity host) {}
        default void onTrimMemory() {}
    }

    private final List<TopModule> modules = new ArrayList<>();

    public void register(TopModule module) {
        modules.add(module);
    }

    public List<TopModule> getModules() {
        return modules;
    }

    public void startAll(MainActivity host) {
        Prefs prefs = host.getPrefs();
        for (TopModule m : modules) {
            if (m.isEnabled(prefs)) {
                m.onStart(host);
            } else {
                m.onStop(host);
            }
        }
    }

    public void resumeAll(MainActivity host) {
        Prefs prefs = host.getPrefs();
        for (TopModule m : modules) {
            if (m.isEnabled(prefs)) m.onResume(host);
        }
    }

    public void stopAll(MainActivity host) {
        for (TopModule m : modules) m.onStop(host);
    }

    public void trimAll() {
        for (TopModule m : modules) m.onTrimMemory();
    }
}
