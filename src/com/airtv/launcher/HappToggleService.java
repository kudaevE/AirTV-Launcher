package com.airtv.launcher;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Lightweight Accessibility helper for:
 * 1) Global hardware remote button remapping (supports both keyCode AND scanCode,
 *    capturing branded OEM keys like Netflix / Prime / Mi / Color BEFORE OS intercepts them!)
 * 2) Optional 1-click toggle fallback for third-party VPN apps without headless deeplinks.
 *
 * Zero overhead when idle: onAccessibilityEvent exits in nanoseconds when not armed,
 * and onKeyEvent checks one cached integer in memory without disk I/O.
 */
public final class HappToggleService extends AccessibilityService {

    public interface KeyCaptureListener {
        void onKeyCaptured(int keyCode, int scanCode, String label);
    }

    public static final String EXTRA_OPEN_OVERLAY = "airtv_open_overlay";

    private static volatile long armedUntilMs = 0L;
    private static volatile String targetPackage = "";
    private static volatile boolean clickedInSession = false;
    private static volatile HappToggleService activeInstance;

    private static volatile KeyCaptureListener captureListener;
    private static volatile int justCapturedKey = -1;
    private static volatile int justCapturedScan = -1;
    private static volatile long justCapturedUntilMs = 0L;
    private static volatile List<Prefs.KeyBinding> cachedBindings = Collections.emptyList();
    private static volatile boolean configLoaded = false;

    private final Handler handler = new Handler(Looper.getMainLooper());

    public static void reloadKeyConfig(Prefs prefs) {
        if (prefs == null) return;
        cachedBindings = Collections.unmodifiableList(prefs.getKeyBindings());
        configLoaded = true;
    }

    public static void setCaptureListener(KeyCaptureListener listener) {
        captureListener = listener;
    }

    public static void armToggle(String pkg) {
        targetPackage = pkg != null ? pkg : "";
        clickedInSession = false;
        armedUntilMs = SystemClock.uptimeMillis() + 6500L;
    }

    public static void disarm() {
        armedUntilMs = 0L;
        clickedInSession = false;
    }

    public static boolean isServiceEnabled(Context context) {
        if (activeInstance != null) return true;
        try {
            String enabled = Settings.Secure.getString(
                    context.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (enabled == null) return false;
            String expected = context.getPackageName() + "/" + HappToggleService.class.getName();
            String shortExpected = context.getPackageName() + "/.HappToggleService";
            return enabled.contains(expected) || enabled.contains(shortExpected);
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean isReservedNavigationKey(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_BACK
                || keyCode == KeyEvent.KEYCODE_HOME
                || keyCode == KeyEvent.KEYCODE_POWER
                || keyCode == KeyEvent.KEYCODE_DPAD_UP
                || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                || keyCode == KeyEvent.KEYCODE_DPAD_LEFT
                || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                || keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_VOLUME_UP
                || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN;
    }

    public static String describeKey(int keyCode, int scanCode) {
        if (keyCode > 0) {
            String raw = KeyEvent.keyCodeToString(keyCode).replace("KEYCODE_", "");
            if (scanCode > 0 && (raw.equals("UNKNOWN") || raw.startsWith("BUTTON_") || raw.startsWith("F"))) {
                return raw + " (#" + scanCode + ")";
            }
            return raw;
        }
        return scanCode > 0 ? "Кнопка #" + scanCode : "";
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        activeInstance = this;
        reloadKeyConfig(new Prefs(this));
    }

    @Override
    public void onDestroy() {
        activeInstance = null;
        captureListener = null;
        disarm();
        super.onDestroy();
    }

    @Override
    public void onInterrupt() {
        disarm();
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (event == null) return false;
        int kc = event.getKeyCode();
        int sc = event.getScanCode();

        // 1. Live capture mode when user is assigning a button in AirTV Settings
        KeyCaptureListener cap = captureListener;
        if (cap != null) {
            if (isReservedNavigationKey(kc)) return false;
            if (kc == 0 && sc == 0) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                final String lbl = describeKey(kc, sc);
                captureListener = null;
                justCapturedKey = kc;
                justCapturedScan = sc;
                justCapturedUntilMs = SystemClock.uptimeMillis() + 800L;
                handler.post(() -> cap.onKeyCaptured(kc, sc, lbl));
            }
            // Swallow BOTH DOWN and UP so the OS does NOT open Netflix/Prime while capturing!
            return true;
        }

        // Swallow trailing UP/repeat events of a just-captured key so OEM apps never open on key release
        if (SystemClock.uptimeMillis() < justCapturedUntilMs
                && kc == justCapturedKey && sc == justCapturedScan) {
            return true;
        }

        // 2. Fast-path multi-key matching (zero disk I/O per keypress)
        if (!configLoaded) reloadKeyConfig(new Prefs(this));
        List<Prefs.KeyBinding> bindings = cachedBindings;
        if (bindings.isEmpty()) return false;

        for (int i = 0; i < bindings.size(); i++) {
            Prefs.KeyBinding b = bindings.get(i);
            if (b.matches(kc, sc)) {
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                    executeMappedAction(b.action);
                }
                return true;
            }
        }
        return false;
    }

    private void executeMappedAction(String action) {
        if (action == null || action.isEmpty() || "vpn".equals(action)) {
            triggerGlobalVpnSlotToggle(1);
        } else if ("vpn_2".equals(action)) {
            triggerGlobalVpnSlotToggle(2);
        } else if ("vpn_3".equals(action)) {
            triggerGlobalVpnSlotToggle(3);
        } else if ("home".equals(action)) {
            returnToLauncher(null);
        } else if ("bluetooth".equals(action)) {
            RamModule.openBluetoothSettings(this);
        } else if ("inputs".equals(action) || "themes".equals(action)
                || "settings".equals(action) || "music_overlay".equals(action)
                || "yandex_music".equals(action) || "now_playing".equals(action)
                || "voice_search".equals(action) || "usb".equals(action) || "kids_mode".equals(action)) {
            returnToLauncher(action);
        } else if ("yandex_wave".equals(action)) {
            Prefs p = new Prefs(this);
            if (p.hasYandexToken()) {
                AirAudioService.playYandexWave(this);
            } else {
                returnToLauncher("music_overlay");
            }
        } else if ("media_play_pause".equals(action)) {
            MediaControlHub.get().togglePlayPause(this);
        } else if ("media_next".equals(action)) {
            MediaControlHub.get().skipNext(this);
            handler.post(() -> Toast.makeText(getApplicationContext(),
                    I18n.t("Следующий трек ⏭", "Next track ⏭"), Toast.LENGTH_SHORT).show());
        } else if ("media_prev".equals(action)) {
            MediaControlHub.get().skipPrevious(this);
            handler.post(() -> Toast.makeText(getApplicationContext(),
                    I18n.t("Предыдущий трек ⏮", "Previous track ⏮"), Toast.LENGTH_SHORT).show());
        } else if ("media_like".equals(action)) {
            MediaControlHub.get().toggleLike(this);
        } else {
            launchPackageGlobal(action);
        }
    }

    private void launchPackageGlobal(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
            if (i == null) i = pm.getLaunchIntentForPackage(pkg);
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                startActivity(i);
            }
        } catch (Exception ignored) {}
    }

    private String resolveInstalledVpnPackage(Prefs prefs, int slot) {
        PackageManager pm = getPackageManager();
        String saved = prefs.getVpnPackageSlot(slot);
        if (!saved.isEmpty()) {
            try {
                pm.getPackageInfo(saved, 0);
                return saved;
            } catch (Exception ignored) {}
        }
        if (slot > 1) return "";

        String[] knownHapp = {"com.happproxy", "su.happ.proxyutility", "com.happ.proxy", "com.happ.proxyutility"};
        for (String p : knownHapp) {
            try {
                pm.getPackageInfo(p, 0);
                return p;
            } catch (Exception ignored) {}
        }
        String[] keywords = {"happ", "v2ray", "amnezia", "wireguard", "byedpi", "hiddify", "nekobox", "outline", "vpn"};
        try {
            List<android.content.pm.ApplicationInfo> apps = pm.getInstalledApplications(0);
            for (String kw : keywords) {
                for (android.content.pm.ApplicationInfo ai : apps) {
                    if (ai == null || ai.packageName == null) continue;
                    String low = ai.packageName.toLowerCase(Locale.ROOT);
                    if (low.contains(kw) && !low.startsWith("com.android.") && !low.startsWith("com.google.")) {
                        if (pm.getLeanbackLaunchIntentForPackage(ai.packageName) != null
                                || pm.getLaunchIntentForPackage(ai.packageName) != null) {
                            return ai.packageName;
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        return "";
    }

    private void triggerGlobalVpnSlotToggle(int slot) {
        try {
            Prefs prefs = new Prefs(this);
            if (prefs.isPinLockVpn() && prefs.hasParentalPin()) {
                returnToLauncher(slot <= 1 ? "vpn" : ("vpn_" + slot));
                return;
            }
            boolean active = isVpnActiveNow();
            String pkg = resolveInstalledVpnPackage(prefs, slot);
            if (pkg.isEmpty()) {
                handler.post(() -> Toast.makeText(getApplicationContext(),
                        I18n.t("VPN-клиент не найден", "No VPN app found"), Toast.LENGTH_SHORT).show());
                return;
            }

            PackageManager pm = getPackageManager();
            String uri = active ? "happ://disconnect_without_ui" : "happ://connect_without_ui";
            Intent headless = new Intent(Intent.ACTION_VIEW, Uri.parse(uri));
            headless.setPackage(pkg);
            headless.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);

            if (pm.resolveActivity(headless, 0) != null) {
                startActivity(headless);
                final String feedback = active
                        ? I18n.t("Happ VPN: выключение...", "Happ VPN: disconnecting...")
                        : I18n.t("Happ VPN: подключение...", "Happ VPN: connecting...");
                handler.post(() -> Toast.makeText(getApplicationContext(), feedback, Toast.LENGTH_SHORT).show());
                return;
            }

            // Fallback for non-Happ VPN clients (Amnezia, WireGuard, v2rayNG, Hiddify, NekoBox, ByeDPI, etc.)
            if (prefs.isVpnOneClick()) {
                armToggle(pkg);
            }
            launchPackageGlobal(pkg);
            final String fb = active
                    ? I18n.t("VPN: выключение...", "VPN: disconnecting...")
                    : I18n.t("VPN: подключение...", "VPN: connecting...");
            handler.post(() -> Toast.makeText(getApplicationContext(), fb, Toast.LENGTH_SHORT).show());
        } catch (Exception ignored) {}
    }

    @SuppressWarnings("deprecation")
    private boolean isVpnActiveNow() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            Network active = cm.getActiveNetwork();
            if (active != null) {
                NetworkCapabilities caps = cm.getNetworkCapabilities(active);
                if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return true;
            }
            Network[] all = cm.getAllNetworks();
            if (all != null) {
                for (Network n : all) {
                    NetworkCapabilities caps = cm.getNetworkCapabilities(n);
                    if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        long now = SystemClock.uptimeMillis();
        if (now > armedUntilMs || clickedInSession) return;
        if (event == null) return;

        CharSequence pkgCs = event.getPackageName();
        if (pkgCs == null) return;
        String pkg = pkgCs.toString();
        if (!targetPackage.isEmpty() && !targetPackage.equals(pkg)) return;

        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return;

        try {
            AccessibilityNodeInfo button = findBestToggleNode(root);
            if (button != null) {
                clickedInSession = true;
                armedUntilMs = 0L;
                performClickOnNode(button);
                handler.postDelayed(() -> returnToLauncher(null), 950L);
            }
        } finally {
            recycleCompat(root);
        }
    }

    @SuppressWarnings("deprecation")
    private static void recycleCompat(AccessibilityNodeInfo node) {
        if (node != null && Build.VERSION.SDK_INT < 33) node.recycle();
    }

    private boolean performClickOnNode(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo cur = node;
        int depth = 0;
        while (cur != null && depth < 5) {
            if (cur.isClickable()) return cur.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            cur = cur.getParent();
            depth++;
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
    }

    private void returnToLauncher(String openOverlay) {
        try {
            Intent home = new Intent(this, MainActivity.class);
            home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            if (openOverlay != null) {
                home.putExtra(EXTRA_OPEN_OVERLAY, openOverlay);
            }
            startActivity(home);
        } catch (Exception e) {
            performGlobalAction(GLOBAL_ACTION_HOME);
        }
    }

    private AccessibilityNodeInfo findBestToggleNode(AccessibilityNodeInfo root) {
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        collectNodes(root, all, 0);
        AccessibilityNodeInfo best = null;
        int bestScore = 0;
        for (AccessibilityNodeInfo n : all) {
            int score = scoreNode(n);
            if (score > bestScore) { bestScore = score; best = n; }
        }
        return bestScore >= 40 ? best : null;
    }

    private void collectNodes(AccessibilityNodeInfo node, List<AccessibilityNodeInfo> out, int depth) {
        if (node == null || depth > 14 || out.size() > 120) return;
        out.add(node);
        int count = node.getChildCount();
        for (int i = 0; i < count; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) collectNodes(child, out, depth + 1);
        }
    }

    private int scoreNode(AccessibilityNodeInfo n) {
        if (!n.isVisibleToUser() || !n.isEnabled()) return 0;
        String id = n.getViewIdResourceName() != null ? n.getViewIdResourceName().toLowerCase(Locale.US) : "";
        String text = n.getText() != null ? n.getText().toString().toLowerCase(Locale.ROOT) : "";
        String desc = n.getContentDescription() != null ? n.getContentDescription().toString().toLowerCase(Locale.ROOT) : "";
        String combined = id + " " + text + " " + desc;

        if (combined.contains("setting") || combined.contains("настрой")
                || combined.contains("add") || combined.contains("добав")
                || combined.contains("import") || combined.contains("импорт")
                || combined.contains("share") || combined.contains("qr")
                || combined.contains("delete") || combined.contains("удал")
                || combined.contains("back") || combined.contains("назад")) {
            return 0;
        }
        int score = n.isClickable() ? 20 : 0;
        if (containsAny(combined, "connect", "disconnect", "power", "toggle", "vpn_btn",
                "btn_connect", "connect_button", "start_vpn", "stop_vpn",
                "подключ", "отключ", "включ", "выключ", "старт", "стоп")) {
            score += 65;
        } else if (n.isClickable() && !TextUtils.isEmpty(id) && (id.contains("fab") || id.contains("switch") || id.contains("main"))) {
            score += 35;
        }
        return score;
    }

    private boolean containsAny(String hay, String... needles) {
        for (String s : needles) if (hay.contains(s)) return true;
        return false;
    }
}
