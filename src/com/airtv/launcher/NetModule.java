package com.airtv.launcher;

import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Quiet offline-only network indicator.
 * Completely hidden (View.GONE, zero clutter) while online; appears in amber if network drops.
 */
public final class NetModule implements ModuleRegistry.TopModule {

    private final Handler main = new Handler(Looper.getMainLooper());
    private ConnectivityManager cm;
    private ConnectivityManager.NetworkCallback netCallback;
    private boolean registered;
    private boolean online = true;
    private boolean focused;

    private LinearLayout pillView;
    private Ui.GlyphView iconView;
    private TextView labelView;
    private MainActivity hostRef;

    @Override
    public String getId() { return "net"; }

    @Override
    public boolean isEnabled(Prefs prefs) { return true; }

    @Override
    public View createView(Context ctx, MainActivity host) {
        this.hostRef = host;
        cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);

        LinearLayout item = new LinearLayout(ctx);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setFocusable(true);
        item.setFocusableInTouchMode(true);
        item.setClickable(true);
        item.setPadding(Ui.dp(ctx, 11), Ui.dp(ctx, 7), Ui.dp(ctx, 12), Ui.dp(ctx, 7));
        item.setBackground(Ui.createQuietRailBackground(ctx));

        Ui.GlyphView icon = new Ui.GlyphView(ctx, Ui.GlyphView.ICON_WIFI_OFF, Ui.COLOR_ACCENT_AMBER);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(ctx, 17), Ui.dp(ctx, 17));
        ilp.rightMargin = Ui.dp(ctx, 6);
        item.addView(icon, ilp);

        TextView tv = new TextView(ctx);
        tv.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(tv, 13f);
        tv.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_ACCENT_AMBER));
        tv.setDuplicateParentStateEnabled(true);
        tv.setSingleLine(true);
        tv.setText(I18n.t("Нет сети", "Offline"));
        item.addView(tv);

        item.setOnFocusChangeListener((v, hasFocus) -> {
            focused = hasFocus;
            Ui.animateFocusScale(v, hasFocus, 1.04f);
            icon.setTint(hasFocus ? Ui.COLOR_TEXT_ON_LIGHT : Ui.COLOR_ACCENT_AMBER);
        });
        item.setOnClickListener(v -> {
            try {
                Intent i = new Intent(Settings.ACTION_WIFI_SETTINGS);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
            } catch (Exception ignored) {}
        });

        pillView = item;
        iconView = icon;
        labelView = tv;
        online = checkOnlineNow();
        updateVisibility();
        return item;
    }

    @Override
    public void onStart(MainActivity host) {
        online = checkOnlineNow();
        updateVisibility();
        registerCallback();
    }

    @Override
    public void onResume(MainActivity host) {
        online = checkOnlineNow();
        updateVisibility();
    }

    @Override
    public void onStop(MainActivity host) {
        unregisterCallback();
    }

    private void registerCallback() {
        if (cm == null || registered) return;
        try {
            NetworkRequest req = new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build();
            netCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    main.post(() -> { online = checkOnlineNow(); updateVisibility(); });
                }

                @Override
                public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
                    main.post(() -> { online = checkOnlineNow(); updateVisibility(); });
                }

                @Override
                public void onLost(Network network) {
                    main.post(() -> { online = checkOnlineNow(); updateVisibility(); });
                }
            };
            cm.registerNetworkCallback(req, netCallback);
            registered = true;
        } catch (Exception ignored) {}
    }

    private void unregisterCallback() {
        if (cm != null && netCallback != null && registered) {
            try { cm.unregisterNetworkCallback(netCallback); } catch (Exception ignored) {}
            registered = false;
        }
    }

    private boolean checkOnlineNow() {
        if (cm == null) return true;
        try {
            Network active = cm.getActiveNetwork();
            if (active == null) return false;
            NetworkCapabilities caps = cm.getNetworkCapabilities(active);
            if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                return false;
            }
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        } catch (Exception e) {
            return true;
        }
    }

    private void updateVisibility() {
        if (pillView != null) {
            int next = online ? View.GONE : View.VISIBLE;
            if (pillView.getVisibility() != next) {
                pillView.setVisibility(next);
                if (hostRef != null) hostRef.syncTopRailFocusLinks();
            }
        }
    }
}
