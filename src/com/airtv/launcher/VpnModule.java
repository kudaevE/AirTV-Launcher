package com.airtv.launcher;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Quiet editorial Happ VPN top-bar control:
 * - No glowing pill border at rest; single live emerald status dot + crisp typography
 * - Inverted matte off-white chip with dark ink on D-Pad focus
 * - Native headless 1-click toggle via happ://connect_without_ui & happ://disconnect_without_ui
 * - Real-time state via ConnectivityManager.NetworkCallback (TRANSPORT_VPN)
 */
public final class VpnModule implements ModuleRegistry.TopModule {

    public interface StateListener {
        void onVpnStateChanged(boolean active, boolean busy);
    }

    private static final String[] KNOWN_HAPP_PACKAGES = {
            "com.happproxy",
            "su.happ.proxyutility",
            "com.happ.proxy",
            "com.happ.proxyutility"
    };

    private static final String[] KNOWN_VPN_KEYWORDS = {
            "happ", "vpn", "v2ray", "xray", "nekobox", "amnezia", "wireguard", "outline", "byedpi", "hiddify", "singbox"
    };

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ConnectivityManager cm;
    private ConnectivityManager.NetworkCallback vpnCallback;
    private boolean callbackRegistered;
    private volatile boolean vpnActive;
    private volatile boolean busyToggling;
    private boolean focused;

    private final Runnable clearBusyRunnable = () -> {
        busyToggling = false;
        vpnActive = checkVpnActiveNow();
        updateVisuals();
    };

    private LinearLayout pillView;
    private View dotView;
    private TextView textView;
    private Context uiCtx;
    private MainActivity hostRef;
    private StateListener stateListener;

    public void setStateListener(StateListener listener) {
        this.stateListener = listener;
    }

    public boolean isVpnActive() {
        return vpnActive;
    }

    public boolean isBusyToggling() {
        return busyToggling;
    }

    public boolean isVpnApp(MainActivity host, String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        String resolved = resolveVpnPackage(host);
        return !resolved.isEmpty() && resolved.equals(pkg);
    }

    public void toggleNow(Context ctx, MainActivity host) {
        handleQuickActionForPkg(ctx, host, resolveVpnPackage(host));
    }

    public void toggleSlot(Context ctx, MainActivity host, int slot) {
        if (slot <= 1) {
            toggleNow(ctx, host);
            return;
        }
        String pkg = host.getPrefs().getVpnPackageSlot(slot);
        if (pkg.isEmpty() || !host.getAppRepository().isPackageInstalled(pkg)) {
            Toast.makeText(ctx, I18n.t("VPN слот " + slot + " не настроен — выберите в меню VPN",
                    "VPN slot " + slot + " not set — choose in VPN menu"), Toast.LENGTH_SHORT).show();
            openVpnMenu(ctx, host, pillView);
            return;
        }
        handleQuickActionForPkg(ctx, host, pkg);
    }

    @Override
    public String getId() {
        return "vpn";
    }

    @Override
    public boolean isEnabled(Prefs prefs) {
        return prefs.isShowVpn();
    }

    @Override
    public View createView(Context ctx, MainActivity host) {
        this.uiCtx = ctx;
        this.hostRef = host;
        this.cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);

        LinearLayout item = new LinearLayout(ctx);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setFocusable(true);
        item.setFocusableInTouchMode(true);
        item.setClickable(true);
        item.setLongClickable(true);
        item.setPadding(Ui.dp(ctx, 12), Ui.dp(ctx, 7), Ui.dp(ctx, 13), Ui.dp(ctx, 7));
        item.setBackground(Ui.createQuietRailBackground(ctx));

        View dot = new View(ctx);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(Ui.dp(ctx, 7), Ui.dp(ctx, 7));
        dotLp.rightMargin = Ui.dp(ctx, 8);
        item.addView(dot, dotLp);

        TextView label = new TextView(ctx);
        label.setTypeface(Ui.FONT_MEDIUM);
        label.setTextSize(13.5f);
        label.setSingleLine(true);
        item.addView(label);

        item.setOnFocusChangeListener((v, hasFocus) -> {
            focused = hasFocus;
            Ui.animateFocusScale(v, hasFocus, 1.04f);
            updateVisuals();
        });
        item.setOnClickListener(v -> host.runVpnActionWithPinCheck(item, () -> handleQuickAction(ctx, host)));
        item.setOnLongClickListener(v -> {
            host.runVpnActionWithPinCheck(item, () -> openVpnMenu(ctx, host, item));
            return true;
        });
        item.setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_MENU && event.getAction() == KeyEvent.ACTION_DOWN) {
                host.runVpnActionWithPinCheck(item, () -> openVpnMenu(ctx, host, item));
                return true;
            }
            return false;
        });

        this.pillView = item;
        this.dotView = dot;
        this.textView = label;

        vpnActive = checkVpnActiveNow();
        updateVisuals();
        return item;
    }

    @Override
    public void onStart(MainActivity host) {
        this.hostRef = host;
        vpnActive = checkVpnActiveNow();
        updateVisuals();
        registerVpnCallback();
    }

    @Override
    public void onResume(MainActivity host) {
        vpnActive = checkVpnActiveNow();
        updateVisuals();
    }

    @Override
    public void onStop(MainActivity host) {
        unregisterVpnCallback();
    }

    private void registerVpnCallback() {
        if (cm == null || callbackRegistered) return;
        try {
            NetworkRequest req = new NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    .build();
            vpnCallback = new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(Network network) {
                    mainHandler.post(() -> {
                        mainHandler.removeCallbacks(clearBusyRunnable);
                        busyToggling = false;
                        vpnActive = true;
                        updateVisuals();
                    });
                }

                @Override
                public void onLost(Network network) {
                    mainHandler.post(() -> {
                        mainHandler.removeCallbacks(clearBusyRunnable);
                        busyToggling = false;
                        vpnActive = checkVpnActiveNow();
                        updateVisuals();
                    });
                }
            };
            cm.registerNetworkCallback(req, vpnCallback);
            callbackRegistered = true;
        } catch (Exception ignored) {}
    }

    private void unregisterVpnCallback() {
        if (cm != null && vpnCallback != null && callbackRegistered) {
            try { cm.unregisterNetworkCallback(vpnCallback); } catch (Exception ignored) {}
            callbackRegistered = false;
        }
    }

    @SuppressWarnings("deprecation")
    private boolean checkVpnActiveNow() {
        if (cm == null) return false;
        try {
            Network active = cm.getActiveNetwork();
            if (active != null) {
                NetworkCapabilities activeCaps = cm.getNetworkCapabilities(active);
                if (activeCaps != null && activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    return true;
                }
            }
            Network[] nets = cm.getAllNetworks();
            if (nets != null) {
                for (Network n : nets) {
                    NetworkCapabilities caps = cm.getNetworkCapabilities(n);
                    if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                        return true;
                    }
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    public String resolveVpnPackage(MainActivity host) {
        Prefs prefs = host.getPrefs();
        AppRepository repo = host.getAppRepository();
        String saved = prefs.getVpnPackage();
        if (!saved.isEmpty() && repo.isPackageInstalled(saved)) return saved;
        for (String known : KNOWN_HAPP_PACKAGES) {
            if (repo.isPackageInstalled(known)) return known;
        }
        for (AppModel app : repo.getCachedApps()) {
            String low = (app.packageName + " " + app.label).toLowerCase(Locale.ROOT);
            if (low.contains("happ")) return app.packageName;
        }
        // Fallback auto-detection for popular Android TV VPN / DPI clients
        for (AppModel app : repo.getCachedApps()) {
            String low = (app.packageName + " " + app.label).toLowerCase(Locale.ROOT);
            for (String kw : KNOWN_VPN_KEYWORDS) {
                if (low.contains(kw)) return app.packageName;
            }
        }
        return "";
    }

    public String resolveVpnLabel(MainActivity host, String pkg) {
        if (pkg == null || pkg.isEmpty()) return "Happ";
        for (AppModel app : host.getAppRepository().getCachedApps()) {
            if (pkg.equals(app.packageName)) {
                String lbl = app.label;
                if (lbl.toLowerCase(Locale.ROOT).contains("happ")) return "Happ";
                return lbl.length() > 10 ? lbl.substring(0, 9) + "…" : lbl;
            }
        }
        if (pkg.toLowerCase(Locale.ROOT).contains("happ")) return "Happ";
        return "VPN";
    }

    public boolean supportsHappHeadless(Context ctx, String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        try {
            PackageManager pm = ctx.getPackageManager();
            Intent test = new Intent(Intent.ACTION_VIEW, Uri.parse("happ://connect_without_ui"));
            test.setPackage(pkg);
            return pm.resolveActivity(test, 0) != null;
        } catch (Exception e) {
            return false;
        }
    }

    public void updateVisuals() {
        if (stateListener != null) {
            stateListener.onVpnStateChanged(vpnActive, busyToggling);
        }
        if (pillView == null || uiCtx == null || hostRef == null) return;
        String pkg = resolveVpnPackage(hostRef);
        String name = resolveVpnLabel(hostRef, pkg);

        if (busyToggling) {
            dotView.setBackground(Ui.createDotDrawable(Ui.COLOR_ACCENT_AMBER));
            textView.setTextColor(focused ? Ui.COLOR_TEXT_ON_LIGHT : Ui.COLOR_TEXT_PRIMARY);
            textView.setText(name + (vpnActive ? I18n.t("  выкл...", "  off...") : I18n.t("  вкл...", "  on...")));
        } else if (vpnActive) {
            dotView.setBackground(Ui.createDotDrawable(focused ? 0xFF059669 : Ui.COLOR_ACCENT_GREEN));
            textView.setTextColor(focused ? Ui.COLOR_TEXT_ON_LIGHT : Ui.COLOR_TEXT_PRIMARY);
            textView.setText(name + I18n.t("  вкл", "  on"));
        } else {
            dotView.setBackground(Ui.createDotDrawable(focused ? 0xFF6B7280 : Ui.COLOR_TEXT_MUTED));
            textView.setTextColor(focused ? Ui.COLOR_TEXT_ON_LIGHT : Ui.COLOR_TEXT_SECONDARY);
            textView.setText(name + I18n.t("  выкл", "  off"));
        }
    }

    private void handleQuickAction(Context ctx, MainActivity host) {
        handleQuickActionForPkg(ctx, host, resolveVpnPackage(host));
    }

    private void handleQuickActionForPkg(Context ctx, MainActivity host, String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            openVpnMenu(ctx, host, pillView);
            return;
        }
        Prefs prefs = host.getPrefs();
        if (prefs.isVpnOneClick() && supportsHappHeadless(ctx, pkg)) {
            if (busyToggling) return;
            busyToggling = true;
            updateVisuals();
            mainHandler.removeCallbacks(clearBusyRunnable);
            mainHandler.postDelayed(clearBusyRunnable, 4500L);
            try {
                String uri = vpnActive ? "happ://disconnect_without_ui" : "happ://connect_without_ui";
                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(uri));
                intent.setPackage(pkg);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                ctx.startActivity(intent);
                return;
            } catch (Exception ignored) {
                busyToggling = false;
                updateVisuals();
            }
        }

        if (prefs.isVpnOneClick() && HappToggleService.isServiceEnabled(ctx)) {
            HappToggleService.armToggle(pkg);
        }
        if (!host.getAppRepository().launchPackage(ctx, pkg)) {
            Toast.makeText(ctx, I18n.t("Не удалось открыть ", "Could not open ") + pkg, Toast.LENGTH_SHORT).show();
        }
    }

    public void openVpnMenu(Context ctx, MainActivity host, View returnFocus) {
        host.showOverlay(buildVpnOverlay(ctx, host), returnFocus);
    }

    private View buildVpnOverlay(Context ctx, MainActivity host) {
        Prefs prefs = host.getPrefs();
        String pkg = resolveVpnPackage(host);
        String name = resolveVpnLabel(host, pkg);
        boolean headlessNative = supportsHappHeadless(ctx, pkg);
        boolean serviceOn = HappToggleService.isServiceEnabled(ctx);

        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 18));
        panel.setPadding(Ui.dp(ctx, 24), Ui.dp(ctx, 20), Ui.dp(ctx, 24), Ui.dp(ctx, 18));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 560), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        int panelH = Math.min(Ui.dp(ctx, 468), Ui.screenHeightPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(panelW, panelH);
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(title, 19f);
        title.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        title.setText("Happ / VPN");
        panel.addView(title);

        TextView status = new TextView(ctx);
        status.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(status, 13f);
        status.setTextColor(vpnActive ? Ui.COLOR_ACCENT_GREEN : Ui.COLOR_TEXT_SECONDARY);
        String pkgText = pkg.isEmpty() ? I18n.t("VPN-клиент не найден", "No VPN app found") : name + " (" + pkg + ")";
        status.setText((vpnActive ? I18n.t("● Подключён  ·  ", "● Connected  ·  ") : I18n.t("○ Отключён  ·  ", "○ Disconnected  ·  ")) + pkgText);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = Ui.dp(ctx, 4);
        stLp.bottomMargin = Ui.dp(ctx, 12);
        panel.addView(status, stLp);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        View firstBtn = null;
        if (!pkg.isEmpty()) {
            firstBtn = addMenuRow(ctx, list,
                    I18n.t("Открыть ", "Open ") + name + I18n.t(" (выбор сервера)", " (server list)"),
                    I18n.t("Открывает полный интерфейс приложения", "Opens the full VPN application UI"),
                    () -> {
                        host.dismissOverlay();
                        HappToggleService.disarm();
                        host.getAppRepository().launchPackage(ctx, pkg);
                    });
        }

        final TextView[] oneClickTitleRef = new TextView[1];
        final TextView[] oneClickSubRef = new TextView[1];
        Runnable refreshOneClickText = () -> {
            if (headlessNative) {
                oneClickTitleRef[0].setText(I18n.t("Тихий 1-клик (без открытия окна): ", "Silent 1-click toggle: ")
                        + (prefs.isVpnOneClick() ? I18n.t("Вкл", "On") : I18n.t("Выкл", "Off")));
                oneClickSubRef[0].setText(prefs.isVpnOneClick()
                        ? I18n.t("Включает и выключает Happ прямо с главного экрана", "Toggles Happ directly from Home screen")
                        : I18n.t("Нажатие на кнопку открывает окно Happ", "Clicking opens the Happ window"));
            } else {
                String stLabel = prefs.isVpnOneClick() && serviceOn ? I18n.t("Вкл", "On")
                        : (serviceOn ? I18n.t("Выкл", "Off") : I18n.t("Нужно разрешение", "Permission needed"));
                oneClickTitleRef[0].setText(I18n.t("Авто-переключение: ", "Auto-toggle: ") + stLabel);
                oneClickSubRef[0].setText(serviceOn
                        ? I18n.t("Переключает VPN и возвращает на главный экран", "Toggles VPN and returns to Home screen")
                        : I18n.t("Открыть Специальные возможности для стороннего VPN", "Enable Accessibility for third-party VPN"));
            }
        };

        View oneClickBtn = addMenuRowRefs(ctx, list, "", "", oneClickTitleRef, oneClickSubRef, () -> {
            if (!headlessNative && !serviceOn) {
                host.dismissOverlay();
                openAccessibilitySettings(ctx);
            } else {
                boolean next = !prefs.isVpnOneClick();
                prefs.setVpnOneClick(next);
                Ui.playToggle(panel, prefs, next);
                refreshOneClickText.run();
            }
        });
        refreshOneClickText.run();
        if (firstBtn == null) firstBtn = oneClickBtn;

        addMenuRow(ctx, list,
                I18n.t("Проверить IP, страну и YouTube", "Check IP, country & YouTube"),
                I18n.t("Показывает внешний IPv4-адрес и доступность YouTube", "Shows live IPv4 address & YouTube reachability"),
                () -> {
                    status.setText(I18n.t("Проверяем IP и YouTube…", "Checking IP & YouTube…"));
                    host.getWeatherService().runNetworkDiagAsync(diag -> {
                        if (diag == null || (diag.ip.isEmpty() && diag.city.isEmpty())) {
                            status.setText(I18n.t("✕ Нет ответа от сети", "✕ Network unreachable"));
                            Toast.makeText(ctx, I18n.t("Нет ответа от сети", "Network error"), Toast.LENGTH_SHORT).show();
                        } else {
                            String loc = diag.city + (diag.country.isEmpty() ? "" : ", " + diag.country);
                            String ipPart = diag.ip.isEmpty() ? "" : ("IP: " + diag.ip + "  ·  ");
                            String ytPart = diag.youtubeOk ? "  ·  YouTube ✓" : "  ·  YouTube ✕";
                            String full = (vpnActive ? "● " : "○ ") + ipPart + loc + ytPart;
                            status.setText(full);
                            Toast.makeText(ctx, full, Toast.LENGTH_LONG).show();
                        }
                    });
                });

        addMenuRow(ctx, list,
                I18n.t("Основной VPN (Слот 1): ", "Primary VPN (Slot 1): ") + (pkg.isEmpty() ? I18n.t("Авто", "Auto") : name),
                I18n.t("Happ, v2rayNG, Amnezia, WireGuard, ByeDPI и др.", "Happ, v2rayNG, Amnezia, WireGuard, ByeDPI, etc."),
                () -> host.showOverlay(buildVpnPickerForSlot(ctx, host, 1), null));

        String pkg2 = prefs.getVpnPackageSlot(2);
        String name2 = pkg2.isEmpty() ? I18n.t("Не задан", "Not set") : resolveVpnLabel(host, pkg2);
        addMenuRow(ctx, list,
                I18n.t("Резервный VPN / DPI (Слот 2): ", "Secondary VPN / DPI (Slot 2): ") + name2,
                pkg2.isEmpty() ? I18n.t("Например ByeDPI или запасной клиент", "e.g. ByeDPI or fallback client")
                        : I18n.t("Нажмите OK для запуска / выбора  ·  ", "OK to launch / change  ·  ") + pkg2,
                () -> host.showOverlay(buildVpnPickerForSlot(ctx, host, 2), null));
        if (!pkg2.isEmpty()) {
            addMenuRow(ctx, list,
                    I18n.t("▶ Запустить Слот 2 (", "▶ Toggle Slot 2 (") + name2 + ")",
                    I18n.t("Быстрое переключение резервного клиента", "Quick-toggle secondary client"),
                    () -> {
                        host.dismissOverlay();
                        toggleSlot(ctx, host, 2);
                    });
        }

        String pkg3 = prefs.getVpnPackageSlot(3);
        String name3 = pkg3.isEmpty() ? I18n.t("Не задан", "Not set") : resolveVpnLabel(host, pkg3);
        addMenuRow(ctx, list,
                I18n.t("Запасной VPN (Слот 3): ", "Backup VPN (Slot 3): ") + name3,
                pkg3.isEmpty() ? I18n.t("Можно назначить на отдельную кнопку пульта", "Can be mapped to a separate remote key")
                        : pkg3,
                () -> host.showOverlay(buildVpnPickerForSlot(ctx, host, 3), null));
        if (!pkg3.isEmpty()) {
            addMenuRow(ctx, list,
                    I18n.t("▶ Запустить Слот 3 (", "▶ Toggle Slot 3 (") + name3 + ")",
                    I18n.t("Быстрое переключение 3-го клиента", "Quick-toggle 3rd client"),
                    () -> {
                        host.dismissOverlay();
                        toggleSlot(ctx, host, 3);
                    });
        }

        addMenuRow(ctx, list,
                I18n.t("Системные настройки VPN", "System VPN settings"),
                I18n.t("Экран VPN в настройках Android", "Android VPN settings screen"),
                () -> {
                    host.dismissOverlay();
                    try {
                        Intent i = new Intent(Settings.ACTION_VPN_SETTINGS);
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        ctx.startActivity(i);
                    } catch (Exception e) {
                        Toast.makeText(ctx, I18n.t("Недоступно на этой прошивке", "Unavailable on this firmware"), Toast.LENGTH_SHORT).show();
                    }
                });

        addMenuRow(ctx, list, I18n.t("Закрыть", "Close"), "", host::dismissOverlay);

        firstBtn.post(firstBtn::requestFocus);
        return backdrop;
    }

    private View buildVpnPickerForSlot(Context ctx, MainActivity host, int slot) {
        Prefs prefs = host.getPrefs();
        List<AppModel> all = host.getAppRepository().getCachedApps();

        List<AppModel> sorted = new ArrayList<>();
        List<AppModel> rest = new ArrayList<>();
        for (AppModel a : all) {
            String low = (a.packageName + " " + a.label).toLowerCase(Locale.ROOT);
            boolean likely = false;
            for (String kw : KNOWN_VPN_KEYWORDS) {
                if (low.contains(kw)) { likely = true; break; }
            }
            if (likely) sorted.add(a); else rest.add(a);
        }
        sorted.addAll(rest);

        FrameLayout backdrop = new FrameLayout(ctx);
        backdrop.setBackgroundColor(0xCC000000);
        backdrop.setClickable(true);
        backdrop.setOnClickListener(v -> host.dismissOverlay());

        LinearLayout panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(Ui.createPanelBackground(ctx, 18));
        panel.setPadding(Ui.dp(ctx, 24), Ui.dp(ctx, 20), Ui.dp(ctx, 24), Ui.dp(ctx, 20));
        panel.setClickable(true);

        int panelW = Math.min(Ui.dp(ctx, 500), Ui.screenWidthPx(ctx) - Ui.dp(ctx, 48));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(panelW, Ui.dp(ctx, 410));
        lp.gravity = Gravity.CENTER;
        backdrop.addView(panel, lp);

        TextView title = new TextView(ctx);
        title.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(title, 18f);
        title.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        title.setText(slot <= 1
                ? I18n.t("Приложение для кнопки VPN (Слот 1)", "VPN button app (Slot 1)")
                : I18n.t("Выбрать VPN / DPI для Слота ", "Choose VPN / DPI for Slot ") + slot);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tLp.bottomMargin = Ui.dp(ctx, 12);
        panel.addView(title, tLp);

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout list = new LinearLayout(ctx);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        View first = addMenuRow(ctx, list,
                slot <= 1 ? I18n.t("Автоопределение VPN", "Auto-detect VPN") : I18n.t("Очистить слот", "Clear slot"),
                slot <= 1 ? I18n.t("Автоматический поиск Happ или другого VPN", "Automatically detect Happ or another VPN")
                        : I18n.t("Убрать привязку из слота ", "Remove app from slot ") + slot, () -> {
                    prefs.setVpnPackageSlot(slot, "");
                    updateVisuals();
                    host.showOverlay(buildVpnOverlay(ctx, host), null);
                });

        for (AppModel app : sorted) {
            addMenuRow(ctx, list, app.label, app.packageName, () -> {
                prefs.setVpnPackageSlot(slot, app.packageName);
                updateVisuals();
                host.showOverlay(buildVpnOverlay(ctx, host), null);
            });
        }

        first.post(first::requestFocus);
        return backdrop;
    }

    private void openAccessibilitySettings(Context ctx) {
        try {
            Intent i = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Exception e) {
            try {
                Intent i = new Intent(Settings.ACTION_SETTINGS);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
            } catch (Exception ignored) {}
        }
    }

    private View addMenuRow(Context ctx, LinearLayout parent, String title, String subtitle, Runnable action) {
        return addMenuRowRefs(ctx, parent, title, subtitle, null, null, action);
    }

    private View addMenuRowRefs(Context ctx, LinearLayout parent, String title, String subtitle,
                                TextView[] outTitle, TextView[] outSub, Runnable action) {
        if (parent.getChildCount() > 2) Ui.addHairlineDivider(ctx, parent);
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setFocusable(true);
        row.setFocusableInTouchMode(true);
        row.setClickable(true);
        row.setBackground(Ui.createSheetRowBackground(ctx, 10));
        row.setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 10), Ui.dp(ctx, 14), Ui.dp(ctx, 10));

        TextView t = new TextView(ctx);
        t.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(t, 14.5f);
        t.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_PRIMARY));
        t.setDuplicateParentStateEnabled(true);
        t.setText(title);
        row.addView(t);
        if (outTitle != null) outTitle[0] = t;

        if ((subtitle != null && !subtitle.isEmpty()) || outSub != null) {
            TextView s = new TextView(ctx);
            s.setTypeface(Ui.FONT_REGULAR);
            Ui.setTextSizeU(s, 12f);
            s.setTextColor(Ui.createInvertedSubtextColors());
            s.setDuplicateParentStateEnabled(true);
            s.setText(subtitle != null ? subtitle : "");
            row.addView(s);
            if (outSub != null) outSub[0] = s;
        }

        row.setOnClickListener(v -> action.run());
        parent.addView(row, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return row;
    }
}
