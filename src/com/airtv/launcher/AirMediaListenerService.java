package com.airtv.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Zero-overhead NotificationListenerService whose sole purpose is authorizing
 * Android's native MediaSessionManager.getActiveSessions() for live track metadata,
 * album artwork, and TransportControls (Yandex Music in KinoPoisk, YouTube, Spotify, VK, etc.).
 * Does zero work on regular notifications (0% background CPU).
 */
public final class AirMediaListenerService extends NotificationListenerService {

    private static volatile boolean connected;

    public static ComponentName componentName(Context ctx) {
        return new ComponentName(ctx.getApplicationContext(), AirMediaListenerService.class);
    }

    public static boolean isConnected() {
        return connected;
    }

    public static boolean isEnabled(Context ctx) {
        if (connected) return true;
        try {
            String raw = Settings.Secure.getString(
                    ctx.getContentResolver(), "enabled_notification_listeners");
            if (raw == null || raw.isEmpty()) return false;
            String pkg = ctx.getPackageName();
            return raw.contains(pkg + "/" + AirMediaListenerService.class.getName())
                    || raw.contains(pkg + "/.AirMediaListenerService");
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        connected = true;
        MediaControlHub.get().onListenerReady(this);
    }

    @Override
    public void onListenerDisconnected() {
        connected = false;
        super.onListenerDisconnected();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        // Intentionally empty — zero CPU overhead on non-media notifications
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        // Intentionally empty
    }
}
