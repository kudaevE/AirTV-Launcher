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
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Auto-appearing quiet USB storage pill + USB Media Action Sheet:
 * - Shows actual mounted volume name ("USB · Flash" or "USB (2)")
 * - Click opens sleek Action Sheet with detected Video Players (Nova, VLC, Kodi, MX, ViMu),
 *   File Managers (X-plore, MiXplorer, etc.), and Storage/Safely Eject settings
 * - Hold OK on any app in the sheet to set it as 1-click default USB opener
 */
public final class UsbModule implements ModuleRegistry.TopModule {

    private static final String[] KNOWN_MEDIA_AND_FILE_PKGS = {
            "org.courville.nova",
            "org.videolan.vlc",
            "org.xbmc.kodi",
            "net.gtvbox.videoplayer",
            "com.mxtech.videoplayer.ad",
            "com.mxtech.videoplayer.pro",
            "com.lonelycatgames.Xplore",
            "com.mixplorer",
            "com.alphainventor.filemanager",
            "com.mitv.videoplayer",
            "com.xiaomi.mitv.mediaexplorer",
            "com.android.documentsui",
            "com.google.android.documentsui"
    };

    private View pillView;
    private Ui.GlyphView iconView;
    private TextView labelView;
    private boolean focused;
    private boolean registered;
    private MainActivity hostRef;
    private List<String> mountedLabels = new ArrayList<>();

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
        item.setLongClickable(true);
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
        item.setOnClickListener(v -> {
            String defPkg = host.getPrefs().getUsbActionPkg();
            if (!defPkg.isEmpty() && host.getAppRepository().launchPackage(ctx, defPkg)) {
                return;
            }
            openUsbOverlay(ctx, host, item);
        });
        item.setOnLongClickListener(v -> {
            openUsbOverlay(ctx, host, item);
            return true;
        });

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
        mountedLabels = queryMountedRemovableUsb(ctx);
        boolean mounted = !mountedLabels.isEmpty();
        if (labelView != null && mounted) {
            if (mountedLabels.size() > 1) {
                labelView.setText("USB (" + mountedLabels.size() + ")");
            } else {
                String lbl = mountedLabels.get(0);
                if (lbl.length() > 12) lbl = lbl.substring(0, 11) + "…";
                labelView.setText(lbl.isEmpty() ? "USB" : ("USB · " + lbl));
            }
        }
        int prev = pillView.getVisibility();
        int next = mounted ? View.VISIBLE : View.GONE;
        if (prev != next) {
            pillView.setVisibility(next);
            if (hostRef != null) hostRef.syncTopRailFocusLinks();
        }
    }

    private List<String> queryMountedRemovableUsb(Context ctx) {
        List<String> out = new ArrayList<>();
        try {
            StorageManager sm = (StorageManager) ctx.getSystemService(Context.STORAGE_SERVICE);
            if (sm == null) return out;
            List<StorageVolume> vols = sm.getStorageVolumes();
            if (vols == null) return out;
            for (StorageVolume v : vols) {
                if (v != null && v.isRemovable() && Environment.MEDIA_MOUNTED.equals(v.getState())) {
                    String desc = "";
                    try { desc = v.getDescription(ctx); } catch (Exception ignored) {}
                    if (desc == null) desc = "";
                    desc = desc.trim();
                    if (desc.equalsIgnoreCase("USB drive") || desc.equalsIgnoreCase("USB-накопитель")) desc = "";
                    out.add(desc);
                }
            }
        } catch (Exception ignored) {}
        return out;
    }

    public void openUsbOverlay(Context ctx, MainActivity host, View returnFocus) {
        host.showOverlay(buildUsbActionSheet(ctx, host), returnFocus);
    }

    private View buildUsbActionSheet(Context ctx, MainActivity host) {
        Prefs prefs = host.getPrefs();
        String defaultPkg = prefs.getUsbActionPkg();
        List<String> drives = queryMountedRemovableUsb(ctx);

        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 20));
        panel.setPadding(Ui.dp(ctx, 22), Ui.dp(ctx, 20), Ui.dp(ctx, 22), Ui.dp(ctx, 18));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 500), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                panelW, Math.min(Ui.dp(ctx, 440), Ui.screenHeightPx(ctx) - Ui.dp(ctx, 48)));
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(title, 19f);
        title.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        title.setText(I18n.t("USB-накопитель", "USB Storage"));
        panel.addView(title);

        TextView sub = new TextView(ctx);
        sub.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(sub, 12.5f);
        sub.setTextColor(Ui.COLOR_TEXT_SECONDARY);
        sub.setText(drives.isEmpty()
                ? I18n.t("Выберите плеер или файловый менеджер · Долгий OK — по умолчанию",
                        "Choose media player or file manager · Hold OK — set default")
                : I18n.t("Подключено дисков: ", "Connected drives: ") + drives.size()
                        + I18n.t("  ·  Долгий OK — по умолчанию", "  ·  Hold OK — set default"));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sLp.topMargin = Ui.dp(ctx, 3);
        sLp.bottomMargin = Ui.dp(ctx, 12);
        panel.addView(sub, sLp);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        List<AppModel> candidates = collectUsbApps(host);
        View first = null;
        for (int i = 0; i < candidates.size(); i++) {
            AppModel a = candidates.get(i);
            boolean isDef = a.packageName.equals(defaultPkg);
            String badge = isDef ? I18n.t("★ По умолчанию", "★ Default") : "";
            View r = makeRow(ctx, i > 0, a.label, badge, () -> {
                host.dismissOverlay();
                host.getAppRepository().launchApp(ctx, a);
            }, () -> {
                String next = isDef ? "" : a.packageName;
                prefs.setUsbActionPkg(next);
                Toast.makeText(ctx, next.isEmpty()
                        ? I18n.t("Выбор USB по умолчанию сброшен", "Default USB app cleared")
                        : I18n.t("Открывать USB по умолчанию в ", "Default USB app: ") + a.label,
                        Toast.LENGTH_SHORT).show();
                host.showOverlay(buildUsbActionSheet(ctx, host), null);
            });
            list.addView(r);
            if (first == null) first = r;
        }

        if (candidates.isEmpty()) {
            TextView none = new TextView(ctx);
            none.setTextColor(Ui.COLOR_TEXT_SECONDARY);
            Ui.setTextSizeU(none, 13.5f);
            none.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 8), Ui.dp(ctx, 12), Ui.dp(ctx, 12));
            none.setText(I18n.t("Установите Nova Video Player, VLC или X-plore для просмотра фильмов с флешки.",
                    "Install Nova Video Player, VLC, or X-plore to play movies from USB."));
            list.addView(none);
        }

        View ejectRow = makeRow(ctx, !candidates.isEmpty(),
                I18n.t("Хранилище / Безопасно извлечь", "Storage / Safely eject"),
                I18n.t("Настройки ›", "Settings ›"), () -> {
                    host.dismissOverlay();
                    try {
                        Intent i = new Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS);
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        ctx.startActivity(i);
                    } catch (Exception e) {
                        try {
                            Intent fb = new Intent(Settings.ACTION_SETTINGS);
                            fb.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            ctx.startActivity(fb);
                        } catch (Exception ignored) {}
                    }
                }, null);
        list.addView(ejectRow);
        if (first == null) first = ejectRow;

        list.addView(makeRow(ctx, true, I18n.t("Закрыть", "Close"), "", host::dismissOverlay, null));

        first.post(first::requestFocus);
        return backdrop;
    }

    private List<AppModel> collectUsbApps(MainActivity host) {
        List<AppModel> all = host.getAppRepository().getCachedApps();
        List<AppModel> out = new ArrayList<>();
        Set<String> added = new LinkedHashSet<>();

        for (String known : KNOWN_MEDIA_AND_FILE_PKGS) {
            for (AppModel a : all) {
                if (known.equals(a.packageName) && added.add(a.packageName)) {
                    out.add(a);
                    break;
                }
            }
        }
        for (AppModel a : all) {
            if (added.contains(a.packageName)) continue;
            String low = (a.packageName + " " + a.label).toLowerCase(Locale.ROOT);
            if (low.contains("file") || low.contains("explorer") || low.contains("documents")
                    || low.contains("vlc") || low.contains("nova") || low.contains("kodi")
                    || low.contains("vimu") || low.contains("mxtech") || low.contains("videoplayer")) {
                added.add(a.packageName);
                out.add(a);
            }
        }
        return out;
    }

    private View makeRow(Context ctx, boolean divider, String title, String value,
                         Runnable onClick, Runnable onLongClick) {
        LinearLayout wrap = new LinearLayout(ctx);
        wrap.setOrientation(LinearLayout.VERTICAL);
        if (divider) Ui.addHairlineDivider(ctx, wrap);

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);
        row.setClickable(true);
        row.setLongClickable(onLongClick != null);
        row.setBackground(Ui.createSheetRowBackground(ctx, 10));
        row.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 11), Ui.dp(ctx, 14), Ui.dp(ctx, 11));

        TextView t = new TextView(ctx);
        t.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(t, 14.5f);
        t.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_PRIMARY));
        t.setDuplicateParentStateEnabled(true);
        t.setText(title);
        row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        if (value != null && !value.isEmpty()) {
            TextView v = new TextView(ctx);
            v.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(v, 12.5f);
            v.setTextColor(Ui.createInvertedSubtextColors());
            v.setDuplicateParentStateEnabled(true);
            v.setText(value);
            row.addView(v);
        }
        row.setOnClickListener(vw -> onClick.run());
        if (onLongClick != null) {
            row.setOnLongClickListener(vw -> {
                onLongClick.run();
                return true;
            });
        }
        wrap.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return wrap;
    }
}
