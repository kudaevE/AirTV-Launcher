package com.airtv.launcher;

/**
 * Lightweight immutable descriptor for an installed Android TV or sideloaded app.
 */
public final class AppModel {
    public final String packageName;
    public final String activityName;
    public final String label;
    public final boolean isLeanback;

    public AppModel(String packageName, String activityName, String label, boolean isLeanback) {
        this.packageName = packageName;
        this.activityName = activityName;
        this.label = label != null ? label : packageName;
        this.isLeanback = isLeanback;
    }
}
