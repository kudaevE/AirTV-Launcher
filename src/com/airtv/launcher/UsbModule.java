package com.airtv.launcher;

import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * Auto-appearing quiet USB storage pill in the top rail.
 * Completely invisible (GONE) when no USB drive is mounted; appears automatically on USB insert
 * and opens the TV's file manager in 1 click.
 */
public final class UsbModule implements ModuleRegistry.TopModule {

    private View pillView;
    private Ui.GlyphView iconView;
    private TextView labelView;
    private boolean focused;
    private boolean registered;
    private MainActivity hostRef;

    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refreshUsbState(context);
        }
    };

    @Override
    public String getId() {
        return "usb";
    }

    @Override
    public boolean isEnabled(Prefs prefs) {
        return true;
    }

    @Override
    public View createView(Context ctx, MainActivity host) {
        this.hostRef = host;

        LinearLayout item = new LinearLayout(ctx);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setFocusable(true);
        item.setFocusableInTouchMode(true);
        item.setClickable(true);
        item.setPadding(Ui.dp(ctx, 10), Ui.dp(ctx, 7), Ui.dp(ctx, 11), Ui.dp(ctx, 7));
        item.setBackground(Ui.createQuietRailBackground(ctx));
        item.setVisibility(View.GONE);

        iconView = new Ui.GlyphView(ctx, Ui.GlyphView.ICON_USB, Ui.COLOR_ACCENT);
        LinearLayout.LayoutParams iLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 16), Ui.dp(ctx, 16));
        iLp.rightMargin = Ui.dp(ctx, 6);
        item.addView(iconView, iLp);

        labelView = new TextView(ctx);
        labelView.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(labelView, 12.8f);
        labelView.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_PRIMARY));
        labelView.setDuplicateParentStateEnabled(true);
        labelView.setSingleLine(true);
        labelView.setText("USB");
        item.addView(labelView);

        item.setOnFocusChangeListener((v, hasFocus) -> {
            focused = hasFocus;
            Ui.animateFocusScale(v, hasFocus, 1.04f);
            iconView.setTint(hasFocus ? Ui.COLOR_TEXT_ON_LIGHT : Ui.COLOR_ACCENT);
        });
        item.setOnClickListener(v -> openFileManager(ctx, host));

        this.pillView = item;
        refreshUsbState(ctx);
        return item;
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    @Override
    public void onStart(MainActivity host) {
        this.hostRef = host;
        if (!registered) {
            IntentFilter f = new IntentFilter();
            f.addAction(Intent.ACTION_MEDIA_MOUNTED);
            f.addAction(Intent.ACTION_MEDIA_UNMOUNTED);
            f.addAction(Intent.ACTION_MEDIA_EJECT);
            f.addAction(Intent.ACTION_MEDIA_REMOVED);
            f.addDataScheme("file");
            try {
                if (Build.VERSION.SDK_INT >= 33) {
                    host.registerReceiver(usbReceiver, f, Context.RECEIVER_EXPORTED);
                } else {
                    host.registerReceiver(usbReceiver, f);
                }
                registered = true;
            } catch (Exception ignored) {}
        }
        refreshUsbState(host);
    }

    @Override
    public void onResume(MainActivity host) {
        refreshUsbState(host);
    }

    @Override
    public void onStop(MainActivity host) {
        if (registered) {
            try { host.unregisterReceiver(usbReceiver); } catch (Exception ignored) {}
            registered = false;
        }
    }

    private void refreshUsbState(Context ctx) {
        if (pillView == null) return;
        boolean mounted = hasMountedRemovableUsb(ctx);
        int prev = pillView.getVisibility();
        int next = mounted ? View.VISIBLE : View.GONE;
        if (prev != next) {
            pillView.setVisibility(next);
            if (hostRef != null) hostRef.syncTopRailFocusLinks();
        }
    }

    private boolean hasMountedRemovableUsb(Context ctx) {
        try {
            StorageManager sm = (StorageManager) ctx.getSystemService(Context.STORAGE_SERVICE);
            if (sm == null) return false;
            List<StorageVolume> vols = sm.getStorageVolumes();
            if (vols == null) return false;
            for (StorageVolume v : vols) {
                if (v != null && v.isRemovable() && Environment.MEDIA_MOUNTED.equals(v.getState())) {
                    return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    private void openFileManager(Context ctx, MainActivity host) {
        String[] candidates = {
                "com.lonelycatgames.Xplore",
                "com.mixplorer",
                "com.alphainventor.filemanager",
                "com.mitv.videoplayer",
                "com.xiaomi.mitv.mediaexplorer",
                "com.android.documentsui",
                "com.google.android.documentsui"
        };
        for (String pkg : candidates) {
            if (host.getAppRepository().launchPackage(ctx, pkg)) return;
        }
        for (AppModel a : host.getAppRepository().getCachedApps()) {
            String low = a.packageName.toLowerCase(java.util.Locale.US);
            if (low.contains("file") || low.contains("explorer") || low.contains("documents")) {
                if (host.getAppRepository().launchApp(ctx, a)) return;
            }
        }
        Toast.makeText(ctx, I18n.t("Файловый менеджер не найден", "File manager not found"),
                Toast.LENGTH_SHORT).show();
    }
}
