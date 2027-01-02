package com.airtv.launcher;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * AirTV Launcher v3.1 — Public Release Candidate.
 * - Bundled Manrope variable typography + DPI-independent 960x540 TV scaling
 * - Poster-balanced full-screen Hero + Favorites dock (no awkwardly cut-off bottom row)
 * - Living pitch-black kinetic silk canvas (0% CPU when paused)
 * - Quiet borderless utility rail (Offline indicator, Happ 1-click, Weather, HDMI, RAM, Settings)
 * - Live interactive ◀ ▶ card reordering + physical Happ VPN switch card
 * - Unified sheet menus with real mini toggle switches & Apple-style temperature range bars
 * - 3-step Setup Wizard + Local ADB 1-click setup & safe rollback
 */
public final class MainActivity extends Activity implements AppTileView.TileListener {

    private Prefs prefs;
    private AppRepository appRepo;
    private WeatherService weatherService;
    private ModuleRegistry moduleRegistry;
    private NetModule netModule;
    private UsbModule usbModule;
    private WeatherModule weatherModule;
    private VpnModule vpnModule;
    private MusicModule musicModule;
    private InputsModule inputsModule;
    private RamModule ramModule;
    private SettingsModule settingsModule;

    private FrameLayout rootFrame;
    private ObsidianBackdropView backdropView;
    private LinearLayout mainShell;
    private FrameLayout overlayHost;
    private IdleClockOverlay idleClock;
    private LinearLayout topModulesContainer;

    private LinearLayout firstScreenBlock;
    private TextView clockView;
    private TextView dateView;
    private LinearLayout spotlightBlock;
    private TextView spotlightTitle;
    private TextView spotlightHint;
    private TextView scrollCueView;

    private ScrollView mainScroll;
    private LinearLayout contentColumn;
    private LinearLayout favoritesRow;
    private HorizontalScrollView favoritesScroll;
    private TextView favoritesTitle;
    private TextView allAppsTitle;
    private LinearLayout allAppsGrid;
    private View minimalExpandBtn;

    private final List<AppTileView> activeTiles = new ArrayList<>();
    private List<AppModel> allApps = new ArrayList<>();
    private List<AppModel> currentPinnedApps = new ArrayList<>();
    private boolean minimalExpanded;
    private boolean playedInitialEntrance;
    private String movingPackage = null;
    private View overlayReturnFocus;
    private boolean receiversRegistered;
    private boolean backdropPreviewActive;
    private boolean loadedWhileLocked;
    private int bootWatchRetries;
    private List<Prefs.KeyBinding> cachedKeyBindings = Collections.emptyList();
    private HappToggleService.KeyCaptureListener activityKeyCapture;
    private int justCapturedKey = -1;
    private int justCapturedScan = -1;
    private long justCapturedUntilMs = 0L;
    private boolean backHoldPending;
    private boolean backHoldConsumed;

    private final Handler idleHandler = new Handler(Looper.getMainLooper());
    private final Runnable backHoldRunnable = () -> {
        if (backHoldPending && overlayHost.getVisibility() != View.VISIBLE) {
            backHoldPending = false;
            backHoldConsumed = true;
            Ui.playClick(rootFrame, prefs);
            vpnModule.toggleNow(this, this);
        }
    };
    private final Runnable enterIdleRunnable = () -> {
        if (overlayHost.getVisibility() != View.VISIBLE && !idleClock.isShowing()) {
            backdropView.stopAnimation();
            idleClock.show(prefs.isClock24h());
        }
    };

    // Bulletproof Direct Boot unlock watcher: handles the race where ACTION_USER_UNLOCKED fires
    // during cold boot right as PackageManager transitions from 1 direct-boot app to all user apps.
    private final Runnable bootUnlockWatchRunnable = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed()) return;
            boolean unlocked = appRepo != null && appRepo.isUserUnlocked();
            if (unlocked) {
                if (loadedWhileLocked || allApps.size() <= 2) {
                    loadedWhileLocked = false;
                    reloadApps(null);
                    applyThemeBackground();
                    if (vpnModule != null) vpnModule.updateVisuals();
                }
                if (allApps.size() <= 2 && bootWatchRetries < 12) {
                    bootWatchRetries++;
                    idleHandler.postDelayed(this, 1000L);
                }
            } else if (bootWatchRetries < 35) {
                loadedWhileLocked = true;
                bootWatchRetries++;
                idleHandler.postDelayed(this, 800L);
            }
        }
    };

    private final BroadcastReceiver timeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            updateClock();
            if (idleClock != null && idleClock.isShowing()) {
                idleClock.updateTime(prefs.isClock24h());
            }
        }
    };

    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            reloadApps(null);
        }
    };

    private final BroadcastReceiver unlockReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            loadedWhileLocked = false;
            reloadApps(null);
            applyThemeBackground();
            if (vpnModule != null) vpnModule.updateVisuals();
            if (weatherModule != null) weatherModule.refresh(false);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        prefs = new Prefs(this);
        I18n.apply(prefs);
        Ui.applyAccent(prefs);
        SoundEngine.get().ensureLoaded(this, prefs.getSfxProfile());
        reloadKeyBindings();
        appRepo = new AppRepository(this);
        weatherService = new WeatherService(prefs);

        moduleRegistry = new ModuleRegistry();
        netModule = new NetModule();
        usbModule = new UsbModule();
        vpnModule = new VpnModule();
        vpnModule.setStateListener((active, busy) -> syncVpnTiles(active, busy, true));
        musicModule = new MusicModule();
        weatherModule = new WeatherModule(weatherService);
        inputsModule = new InputsModule();
        ramModule = new RamModule();
        settingsModule = new SettingsModule();
        moduleRegistry.register(netModule);
        moduleRegistry.register(usbModule);
        moduleRegistry.register(musicModule);
        moduleRegistry.register(vpnModule);
        moduleRegistry.register(weatherModule);
        moduleRegistry.register(inputsModule);
        moduleRegistry.register(ramModule);
        moduleRegistry.register(settingsModule);

        AirTvApp app = AirTvApp.get();
        if (app != null) {
            app.addTrimListener(level -> {
                if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
                    runOnUiThread(this::trimCachesWhenHidden);
                }
            });
        }

        buildRootLayout();
        applyShellPadding();
        applyThemeBackground();
        applyFullscreen();
        updateClock();
        reloadApps(null);

        if (!prefs.isSetupDone()) {
            rootFrame.post(() -> showOverlay(SetupOverlay.buildWizard(this, this), null));
        } else {
            handleOverlayIntent(getIntent());
        }

        // Clean up old (>1h) sideloaded/OTA APKs from cacheDir & run quiet 3-day OTA badge check
        new Thread(() -> AirFileProvider.cleanupStaleApks(getApplicationContext(), 3600_000L), "airtv-cache-clean").start();
        idleHandler.postDelayed(() -> SettingsBackup.checkUpdatesSilentlyIfDue(prefs, this::refreshSettingsBadge), 6000L);
        startBootUnlockWatcherIfNeeded();
    }

    private void startBootUnlockWatcherIfNeeded() {
        if (appRepo == null) return;
        if (!appRepo.isUserUnlocked() || allApps.size() <= 2) {
            loadedWhileLocked = !appRepo.isUserUnlocked();
            bootWatchRetries = 0;
            idleHandler.removeCallbacks(bootUnlockWatchRunnable);
            idleHandler.postDelayed(bootUnlockWatchRunnable, 800L);
        }
    }

    public void refreshSettingsBadge() {
        if (settingsModule != null) settingsModule.refreshBadge();
    }

    private void buildRootLayout() {
        rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(Ui.COLOR_BG_BLACK);

        // Layer 0: Living pitch-black kinetic canvas
        backdropView = new ObsidianBackdropView(this);
        rootFrame.addView(backdropView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Layer 1: Main chrome shell
        mainShell = new LinearLayout(this);
        mainShell.setOrientation(LinearLayout.VERTICAL);
        mainShell.setClipChildren(true);
        mainShell.setClipToPadding(true);
        rootFrame.addView(mainShell, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // --- QUIET TOP UTILITY RAIL ---
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        topBar.setClipChildren(false);
        topBar.setClipToPadding(false);
        topBar.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 6));
        mainShell.addView(topBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        topModulesContainer = new LinearLayout(this);
        topModulesContainer.setOrientation(LinearLayout.HORIZONTAL);
        topModulesContainer.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        topModulesContainer.setClipChildren(false);
        topModulesContainer.setClipToPadding(false);
        topBar.addView(topModulesContainer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        rebuildTopModules();

        // --- MAIN SCROLLABLE CINEMA STAGE ---
        mainScroll = new ScrollView(this);
        mainScroll.setVerticalScrollBarEnabled(false);
        mainScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        mainScroll.setClipChildren(true);
        mainScroll.setClipToPadding(true);
        mainScroll.setClipToOutline(true);
        mainScroll.setFillViewport(true);
        mainScroll.setOnScrollChangeListener((v, scrollX, scrollY, oldX, oldY) -> {
            if (scrollCueView != null) {
                float fadeDist = Math.max(1f, Ui.dpf(this, 64));
                scrollCueView.setAlpha(Math.max(0f, 1f - scrollY / fadeDist));
            }
        });
        mainShell.addView(mainScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        contentColumn = new LinearLayout(this);
        contentColumn.setOrientation(LinearLayout.VERTICAL);
        contentColumn.setClipChildren(false);
        contentColumn.setClipToPadding(false);
        contentColumn.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 44));
        mainScroll.addView(contentColumn, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));

        // --- SCREEN 1 POSTER BLOCK (fills exact viewport cleanly, zero cut-off lower cards!) ---
        firstScreenBlock = new LinearLayout(this);
        firstScreenBlock.setOrientation(LinearLayout.VERTICAL);
        firstScreenBlock.setClipChildren(false);
        firstScreenBlock.setClipToPadding(false);
        contentColumn.addView(firstScreenBlock, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // Hero Stage: flexible upper canvas so Favorites sit cleanly in the lower third
        LinearLayout heroStage = new LinearLayout(this);
        heroStage.setOrientation(LinearLayout.HORIZONTAL);
        heroStage.setGravity(Gravity.BOTTOM);
        heroStage.setPadding(Ui.dp(this, 4), Ui.dp(this, 24), Ui.dp(this, 4), Ui.dp(this, 32));
        firstScreenBlock.addView(heroStage, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout clockCol = new LinearLayout(this);
        clockCol.setOrientation(LinearLayout.VERTICAL);
        heroStage.addView(clockCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        clockView = new TextView(this);
        clockView.setTypeface(Ui.FONT_THIN);
        Ui.setTextSizeU(clockView, 78f);
        clockView.setLetterSpacing(-0.035f);
        clockView.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        clockView.setFontFeatureSettings("tnum");
        clockView.setIncludeFontPadding(false);
        clockCol.addView(clockView);

        dateView = new TextView(this);
        dateView.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(dateView, 15f);
        dateView.setTextColor(Ui.COLOR_TEXT_SECONDARY);
        LinearLayout.LayoutParams dvLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dvLp.topMargin = Ui.dp(this, 4);
        dvLp.leftMargin = Ui.dp(this, 4);
        clockCol.addView(dateView, dvLp);

        LinearLayout heroRightCol = new LinearLayout(this);
        heroRightCol.setOrientation(LinearLayout.VERTICAL);
        heroRightCol.setGravity(Gravity.END | Gravity.BOTTOM);
        heroRightCol.setClipChildren(false);
        heroRightCol.setClipToPadding(false);
        heroStage.addView(heroRightCol, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        View heroMusicWidget = musicModule.createHeroWidget(this, this);
        LinearLayout.LayoutParams hmLp = new LinearLayout.LayoutParams(
                Ui.dp(this, 310), LinearLayout.LayoutParams.WRAP_CONTENT);
        hmLp.bottomMargin = Ui.dp(this, 14);
        heroRightCol.addView(heroMusicWidget, hmLp);

        spotlightBlock = new LinearLayout(this);
        spotlightBlock.setOrientation(LinearLayout.VERTICAL);
        spotlightBlock.setGravity(Gravity.END);
        heroRightCol.addView(spotlightBlock, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        spotlightTitle = new TextView(this);
        spotlightTitle.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(spotlightTitle, 22f);
        spotlightTitle.setTextColor(Ui.COLOR_TEXT_PRIMARY);
        spotlightTitle.setGravity(Gravity.END);
        spotlightBlock.addView(spotlightTitle);

        spotlightHint = new TextView(this);
        spotlightHint.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(spotlightHint, 12.2f);
        spotlightHint.setTextColor(Ui.COLOR_TEXT_MUTED);
        spotlightHint.setGravity(Gravity.END);
        LinearLayout.LayoutParams shLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        shLp.topMargin = Ui.dp(this, 4);
        spotlightBlock.addView(spotlightHint, shLp);
        updateHintsVisibility();

        // Favorites Cinema Dock
        favoritesTitle = createSectionLabel(I18n.t("Избранное", "Favorites"));
        firstScreenBlock.addView(favoritesTitle);

        favoritesScroll = new HorizontalScrollView(this);
        favoritesScroll.setHorizontalScrollBarEnabled(false);
        favoritesScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        favoritesScroll.setClipChildren(true);
        favoritesScroll.setClipToPadding(true);
        LinearLayout.LayoutParams fsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fsLp.bottomMargin = Ui.dp(this, 8);
        firstScreenBlock.addView(favoritesScroll, fsLp);

        favoritesRow = new LinearLayout(this);
        favoritesRow.setOrientation(LinearLayout.HORIZONTAL);
        favoritesRow.setClipChildren(false);
        favoritesRow.setClipToPadding(false);
        favoritesRow.setPadding(Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 10));
        favoritesScroll.addView(favoritesRow, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT));

        minimalExpandBtn = buildMinimalExpandButton();
        LinearLayout.LayoutParams meLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        meLp.leftMargin = Ui.dp(this, 8);
        meLp.bottomMargin = Ui.dp(this, 12);
        firstScreenBlock.addView(minimalExpandBtn, meLp);

        // Quiet centered scroll cue at bottom of Screen 1 (replaces chopped cards!)
        scrollCueView = new TextView(this);
        scrollCueView.setTypeface(Ui.FONT_REGULAR);
        Ui.setTextSizeU(scrollCueView, 12f);
        scrollCueView.setTextColor(0x668C909B);
        scrollCueView.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams cueLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cueLp.topMargin = Ui.dp(this, 6);
        cueLp.bottomMargin = Ui.dp(this, 14);
        firstScreenBlock.addView(scrollCueView, cueLp);

        // --- SCREEN 2: OTHER / ALL APPS LIBRARY ---
        allAppsTitle = createSectionLabel(I18n.t("Другие приложения", "Other apps"));
        LinearLayout.LayoutParams aatLp = (LinearLayout.LayoutParams) allAppsTitle.getLayoutParams();
        aatLp.topMargin = Ui.dp(this, 18);
        contentColumn.addView(allAppsTitle);

        allAppsGrid = new LinearLayout(this);
        allAppsGrid.setOrientation(LinearLayout.VERTICAL);
        allAppsGrid.setClipChildren(false);
        allAppsGrid.setClipToPadding(false);
        allAppsGrid.setPadding(Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 16));
        contentColumn.addView(allAppsGrid, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // Soft bottom fade scrim
        View bottomScrim = new View(this);
        bottomScrim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x00000000, 0xB8000000}));
        FrameLayout.LayoutParams bsLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 24));
        bsLp.gravity = Gravity.BOTTOM;
        rootFrame.addView(bottomScrim, bsLp);

        // Layer 2: Modal Overlay Host
        overlayHost = new FrameLayout(this);
        overlayHost.setVisibility(View.GONE);
        rootFrame.addView(overlayHost, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Layer 3: OLED Night Clock Screensaver
        idleClock = new IdleClockOverlay(this, this::wakeFromIdle);
        rootFrame.addView(idleClock.getView(), new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        setContentView(rootFrame);
    }

    public void applyShellPadding() {
        boolean overscan = prefs != null && prefs.isOverscanSafe();
        int side = Ui.dp(this, overscan ? 52 : 34);
        int top = Ui.dp(this, overscan ? 26 : 16);
        mainShell.setPadding(side, top, side, 0);

        // Size Screen 1 poster block to fill exact viewport below top rail
        int screenH = Ui.screenHeightPx(this);
        int topBarReserve = top + Ui.dp(this, 46);
        int posterH = Math.max(Ui.dp(this, 420), screenH - topBarReserve);
        firstScreenBlock.setMinimumHeight(posterH);
    }

    private View buildMinimalExpandButton() {
        LinearLayout btn = new LinearLayout(this);
        btn.setOrientation(LinearLayout.HORIZONTAL);
        btn.setGravity(Gravity.CENTER_VERTICAL);
        btn.setFocusable(true);
        btn.setFocusableInTouchMode(true);
        btn.setClickable(true);
        btn.setPadding(Ui.dp(this, 14), Ui.dp(this, 9), Ui.dp(this, 16), Ui.dp(this, 9));
        btn.setBackground(Ui.createRowItemBackground(this, 10));

        Ui.GlyphView icon = new Ui.GlyphView(this, Ui.GlyphView.ICON_APPS, Ui.COLOR_TEXT_SECONDARY);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(this, 16), Ui.dp(this, 16));
        ilp.rightMargin = Ui.dp(this, 8);
        btn.addView(icon, ilp);

        TextView tv = new TextView(this);
        tv.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(tv, 13.5f);
        tv.setTextColor(Ui.createInvertedTextColors(Ui.COLOR_TEXT_PRIMARY));
        tv.setDuplicateParentStateEnabled(true);
        tv.setText(I18n.t("Все приложения", "All apps"));
        btn.addView(tv);

        btn.setOnFocusChangeListener((v, hasFocus) -> {
            Ui.animateFocusScale(v, hasFocus, 1.04f);
            icon.setTint(hasFocus ? Ui.COLOR_TEXT_ON_LIGHT : Ui.COLOR_TEXT_SECONDARY);
        });
        btn.setOnClickListener(v -> {
            minimalExpanded = !minimalExpanded;
            rebuildAppSections(null);
            if (minimalExpanded && allAppsGrid.getChildCount() > 0) {
                View firstRow = allAppsGrid.getChildAt(0);
                if (firstRow instanceof ViewGroup && ((ViewGroup) firstRow).getChildCount() > 0) {
                    ((ViewGroup) firstRow).getChildAt(0).requestFocus();
                }
            }
        });
        return btn;
    }

    private TextView createSectionLabel(String title) {
        TextView tv = new TextView(this);
        tv.setTypeface(Ui.FONT_MEDIUM);
        Ui.setTextSizeU(tv, 12.5f);
        tv.setTextColor(Ui.COLOR_TEXT_MUTED);
        tv.setText(title);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(this, 8);
        lp.bottomMargin = Ui.dp(this, 6);
        tv.setLayoutParams(lp);
        return tv;
    }

    public void rebuildTopModules() {
        moduleRegistry.stopAll(this);
        topModulesContainer.removeAllViews();
        int gap = Ui.dp(this, 6);
        for (ModuleRegistry.TopModule module : moduleRegistry.getModules()) {
            if (!module.isEnabled(prefs)) continue;
            View pill = module.createView(this, this);
            if (pill.getId() == View.NO_ID) pill.setId(View.generateViewId());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            if (topModulesContainer.getChildCount() > 0) lp.leftMargin = gap;
            topModulesContainer.addView(pill, lp);
        }
        moduleRegistry.startAll(this);
        syncTopRailFocusLinks();
    }

    public void syncTopRailFocusLinks() {
        if (favoritesRow == null || topModulesContainer == null) return;
        List<View> topFocusable = new ArrayList<>();
        for (int i = 0; i < topModulesContainer.getChildCount(); i++) {
            View child = topModulesContainer.getChildAt(i);
            if (child.getVisibility() == View.VISIBLE && child.isFocusable()) {
                if (child.getId() == View.NO_ID) child.setId(View.generateViewId());
                topFocusable.add(child);
            }
        }
        if (topFocusable.isEmpty()) return;

        boolean heroMusicVisible = musicModule != null && musicModule.isHeroVisible()
                && musicModule.getHeroPrimaryFocusView() != null;
        int heroMusicPrimaryId = View.NO_ID;
        if (heroMusicVisible) {
            View hp = musicModule.getHeroPrimaryFocusView();
            if (hp.getId() == View.NO_ID) hp.setId(View.generateViewId());
            heroMusicPrimaryId = hp.getId();
        }

        int favCount = favoritesRow.getChildCount();
        int firstFavId = View.NO_ID;
        for (int i = 0; i < favCount; i++) {
            View tile = favoritesRow.getChildAt(i);
            if (tile.getId() == View.NO_ID) tile.setId(View.generateViewId());
            if (firstFavId == View.NO_ID) firstFavId = tile.getId();
            if (heroMusicVisible && i >= favCount / 2) {
                tile.setNextFocusUpId(heroMusicPrimaryId);
            } else {
                int mappedIdx = favCount <= 1
                        ? topFocusable.size() - 1
                        : Math.min(topFocusable.size() - 1, (i * topFocusable.size()) / favCount);
                tile.setNextFocusUpId(topFocusable.get(mappedIdx).getId());
            }
        }

        int lastTopId = topFocusable.get(topFocusable.size() - 1).getId();
        if (heroMusicVisible) {
            List<View> ctrlBtns = musicModule.getHeroControlButtons();
            for (int i = 0; i < ctrlBtns.size(); i++) {
                View btn = ctrlBtns.get(i);
                int topIdx = Math.min(topFocusable.size() - 1, (i * topFocusable.size()) / Math.max(1, ctrlBtns.size()));
                btn.setNextFocusUpId(topFocusable.get(topIdx).getId());
                if (firstFavId != View.NO_ID) {
                    View targetFav = favoritesRow.getChildAt(Math.min(favCount - 1, Math.max(0, favCount - 1)));
                    btn.setNextFocusDownId(targetFav != null ? targetFav.getId() : firstFavId);
                }
            }
        }
        if (firstFavId != View.NO_ID) {
            for (int i = 0; i < topFocusable.size(); i++) {
                View topBtn = topFocusable.get(i);
                if (heroMusicVisible && i >= topFocusable.size() / 2) {
                    topBtn.setNextFocusDownId(heroMusicPrimaryId);
                } else {
                    topBtn.setNextFocusDownId(firstFavId);
                }
            }
        }
    }

    public void applyThemeBackground() {
        backdropPreviewActive = false;
        backdropView.loadCustomWallpaper(prefs.getWallpaperPath());
        backdropView.setStyle(prefs.getThemeId(), prefs.isReactiveGlow());
    }

    public void previewBackdrop(int themeId) {
        backdropPreviewActive = true;
        backdropView.setStyle(themeId, prefs.isReactiveGlow());
    }

    public void commitBackdropPreview() {
        backdropPreviewActive = false;
        backdropView.setStyle(prefs.getThemeId(), prefs.isReactiveGlow());
    }

    public void restoreBackdrop() {
        if (backdropPreviewActive) {
            backdropPreviewActive = false;
            backdropView.setStyle(prefs.getThemeId(), prefs.isReactiveGlow());
        }
    }

    public void setActivityKeyCapture(HappToggleService.KeyCaptureListener listener) {
        this.activityKeyCapture = listener;
    }

    public void reloadKeyBindings() {
        cachedKeyBindings = prefs.getKeyBindings();
        HappToggleService.reloadKeyConfig(prefs);
    }

    public void updateHintsVisibility() {
        if (spotlightHint != null) {
            spotlightHint.setVisibility(prefs.isShowHints() ? View.VISIBLE : View.GONE);
        }
    }

    public void updateClock() {
        Date now = new Date();
        String pattern = prefs.isClock24h() ? "HH:mm" : "h:mm a";
        clockView.setText(new SimpleDateFormat(pattern, I18n.locale()).format(now));
        String dateStr = new SimpleDateFormat("EEEE, d MMMM", I18n.locale()).format(now);
        if (!dateStr.isEmpty()) {
            dateStr = dateStr.substring(0, 1).toUpperCase(I18n.locale()) + dateStr.substring(1);
        }
        dateView.setText(dateStr);
    }

    public void resetIdleTimer() {
        idleHandler.removeCallbacks(enterIdleRunnable);
        int mins = prefs != null ? prefs.getIdleMinutes() : 0;
        if (mins > 0) idleHandler.postDelayed(enterIdleRunnable, mins * 60_000L);
    }

    private void wakeFromIdle() {
        if (idleClock != null && idleClock.isShowing()) {
            idleClock.hide();
            backdropView.startAnimation();
        }
        resetIdleTimer();
    }

    public void showIdleClockNow() {
        if (idleClock != null && !idleClock.isShowing()) {
            backdropView.stopAnimation();
            idleClock.show(prefs.isClock24h());
        }
    }

    public void runWithPinCheck(Context ctx, View returnFocus, Runnable action) {
        if (prefs != null && prefs.hasParentalPin()) {
            showOverlay(PinLockOverlay.buildVerify(ctx, this, action), returnFocus);
        } else if (action != null) {
            action.run();
        }
    }

    public void reloadApps(String focusPkg) {
        final boolean unlockedBefore = appRepo != null && appRepo.isUserUnlocked();
        if (!unlockedBefore) loadedWhileLocked = true;
        appRepo.loadAppsAsync(prefs, loaded -> {
            this.allApps = loaded;
            if (appRepo.isUserUnlocked() && loaded.size() > 2) {
                loadedWhileLocked = false;
                idleHandler.removeCallbacks(bootUnlockWatchRunnable);
            } else {
                startBootUnlockWatcherIfNeeded();
            }
            vpnModule.updateVisuals();
            rebuildAppSections(focusPkg);
        });
    }

    public void startMoveMode(String pkg) {
        this.movingPackage = pkg;
        for (AppTileView tile : activeTiles) {
            if (pkg.equals(tile.getApp().packageName) && tile.getParent() == favoritesRow) {
                tile.setMoveMode(true);
                tile.requestFocus();
                spotlightHint.setText(I18n.t("◀ ▶ переместить  ·  OK готово", "◀ ▶ reorder  ·  OK done"));
                return;
            }
        }
        this.movingPackage = null;
    }

    @Override
    public boolean onTileMoveKey(AppModel app, int keyCode) {
        if (movingPackage == null || !movingPackage.equals(app.packageName)) return false;
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            if (prefs.movePinned(app.packageName, -1)) {
                rebuildAppSections(app.packageName);
                reapplyMoveMode(app.packageName);
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (prefs.movePinned(app.packageName, +1)) {
                rebuildAppSections(app.packageName);
                reapplyMoveMode(app.packageName);
            }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_DPAD_UP
                || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            movingPackage = null;
            for (AppTileView t : activeTiles) t.setMoveMode(false);
            Toast.makeText(this, I18n.t("Порядок сохранён", "Order saved"), Toast.LENGTH_SHORT).show();
            return true;
        }
        return false;
    }

    private void reapplyMoveMode(String pkg) {
        favoritesRow.post(() -> {
            for (AppTileView t : activeTiles) {
                if (pkg.equals(t.getApp().packageName) && t.getParent() == favoritesRow) {
                    t.setMoveMode(true);
                    t.requestFocus();
                    break;
                }
            }
        });
    }

    public void rebuildAppSections(String focusPkg) {
        activeTiles.clear();
        favoritesRow.removeAllViews();
        allAppsGrid.removeAllViews();
        favoritesTitle.setText(I18n.t("Избранное", "Favorites"));

        Set<String> hidden = prefs.getHiddenPackages();
        List<String> pinnedPkgs = prefs.getPinnedPackages();

        Map<String, AppModel> visibleMap = new LinkedHashMap<>();
        List<AppModel> visibleAll = new ArrayList<>();
        for (AppModel a : allApps) {
            if (!hidden.contains(a.packageName)) {
                visibleMap.put(a.packageName, a);
                visibleAll.add(a);
            }
        }

        List<AppModel> pinnedApps = new ArrayList<>();
        for (String pkg : pinnedPkgs) {
            AppModel m = visibleMap.get(pkg);
            if (m != null) pinnedApps.add(m);
        }
        currentPinnedApps = pinnedApps;

        boolean hidePinned = prefs.isHidePinnedFromAll() && !pinnedApps.isEmpty();
        List<AppModel> gridApps = new ArrayList<>();
        for (AppModel a : visibleAll) {
            if (!hidePinned || !pinnedPkgs.contains(a.packageName)) {
                gridApps.add(a);
            }
        }

        int cols = prefs.getColumns();
        int screenW = Ui.screenWidthPx(this);
        int sideMargin = Ui.dp(this, prefs.isOverscanSafe() ? 52 : 34) * 2 + Ui.dp(this, 28);
        int tilePad = Ui.dp(this, 12);
        int gap = Ui.dp(this, 12);
        int usableW = Math.max(Ui.dp(this, 480), screenW - sideMargin);

        int gridCardW = (usableW - gap * (cols - 1)) / cols - tilePad;
        int gridCardH = Math.round(gridCardW * 9f / 16f);

        int favCols = Math.min(5, Math.max(3, cols));
        int favCardW = (usableW - gap * (favCols - 1)) / favCols - tilePad;
        int favCardH = Math.round(favCardW * 9f / 16f);

        View targetFocus = null;
        boolean doStagger = !playedInitialEntrance;
        playedInitialEntrance = true;

        // 1. Favorites Dock
        if (!pinnedApps.isEmpty()) {
            favoritesTitle.setVisibility(View.VISIBLE);
            favoritesScroll.setVisibility(View.VISIBLE);
            for (int i = 0; i < pinnedApps.size(); i++) {
                AppModel app = pinnedApps.get(i);
                AppTileView tile = new AppTileView(this, app, prefs, favCardW, favCardH, true, this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                if (i > 0) lp.leftMargin = gap;
                favoritesRow.addView(tile, lp);
                activeTiles.add(tile);
                bindTileCard(tile);
                if (doStagger) tile.playEntrance(i * 35);

                if (focusPkg != null && focusPkg.equals(app.packageName) && targetFocus == null) {
                    targetFocus = tile;
                }
            }
        } else {
            favoritesTitle.setVisibility(View.GONE);
            favoritesScroll.setVisibility(View.GONE);
        }

        // Only reserve full viewport height for Screen 1 when Favorites exist;
        // otherwise keep Screen 1 compact so All Apps sit immediately visible on screen!
        if (pinnedApps.isEmpty()) {
            firstScreenBlock.setMinimumHeight(0);
        } else {
            int top = Ui.dp(this, prefs.isOverscanSafe() ? 26 : 16);
            int posterH = Math.max(Ui.dp(this, 420), Ui.screenHeightPx(this) - (top + Ui.dp(this, 46)));
            firstScreenBlock.setMinimumHeight(posterH);
        }

        // 2. Minimal Mode toggle & Lower Grid
        boolean minimal = prefs.isMinimalMode() && !pinnedApps.isEmpty();
        minimalExpandBtn.setVisibility(minimal ? View.VISIBLE : View.GONE);
        boolean showGrid = !minimal || minimalExpanded;

        if (showGrid && !gridApps.isEmpty()) {
            allAppsTitle.setVisibility(View.VISIBLE);
            allAppsGrid.setVisibility(View.VISIBLE);
            String secLabel = (hidePinned
                    ? I18n.t("Другие приложения  ·  ", "Other apps  ·  ")
                    : I18n.t("Все приложения  ·  ", "All apps  ·  ")) + gridApps.size();
            allAppsTitle.setText(secLabel);

            scrollCueView.setVisibility(pinnedApps.isEmpty() ? View.GONE : View.VISIBLE);
            scrollCueView.setText("⌄  " + secLabel);

            LinearLayout currentRow = null;
            for (int i = 0; i < gridApps.size(); i++) {
                int colIdx = i % cols;
                if (colIdx == 0) {
                    currentRow = new LinearLayout(this);
                    currentRow.setOrientation(LinearLayout.HORIZONTAL);
                    currentRow.setClipChildren(false);
                    currentRow.setClipToPadding(false);
                    LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    rLp.bottomMargin = Ui.dp(this, 12);
                    allAppsGrid.addView(currentRow, rLp);
                }
                AppModel app = gridApps.get(i);
                AppTileView tile = new AppTileView(this, app, prefs, gridCardW, gridCardH, false, this);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                if (colIdx > 0) lp.leftMargin = gap;
                currentRow.addView(tile, lp);
                activeTiles.add(tile);
                bindTileCard(tile);

                if (focusPkg != null && focusPkg.equals(app.packageName) && targetFocus == null) {
                    targetFocus = tile;
                }
            }
        } else {
            allAppsTitle.setVisibility(View.GONE);
            allAppsGrid.setVisibility(View.GONE);
            scrollCueView.setVisibility(View.GONE);
        }

        syncTopRailFocusLinks();

        if (targetFocus == null && !activeTiles.isEmpty()) {
            targetFocus = activeTiles.get(0);
        }
        if (targetFocus != null && overlayHost.getVisibility() != View.VISIBLE) {
            final View f = targetFocus;
            f.post(f::requestFocus);
        }
    }

    private void bindTileCard(AppTileView tile) {
        if (vpnModule.isVpnApp(this, tile.getApp().packageName)) {
            String vpnLbl = vpnModule.resolveVpnLabel(this, tile.getApp().packageName);
            tile.setVpnCardState(true, vpnLbl, vpnModule.isVpnActive(), vpnModule.isBusyToggling(), false);
            return;
        }
        boolean darkCards = prefs.isDarkCards();
        appRepo.loadCardAsync(tile.getApp(), tile.getCardWidthPx(), tile.getCardHeightPx(), darkCards, (key, bmp, accent) -> {
            if (key.equals(tile.getExpectedKey(darkCards))) {
                tile.bindCard(bmp, accent);
            }
        });
    }

    private void syncVpnTiles(boolean active, boolean busy, boolean animate) {
        for (AppTileView tile : activeTiles) {
            if (vpnModule.isVpnApp(this, tile.getApp().packageName)) {
                String vpnLbl = vpnModule.resolveVpnLabel(this, tile.getApp().packageName);
                tile.setVpnCardState(true, vpnLbl, active, busy, animate);
            }
        }
    }

    private void rebindMissingTileBitmaps() {
        for (AppTileView tile : activeTiles) {
            if (vpnModule.isVpnApp(this, tile.getApp().packageName)) {
                String vpnLbl = vpnModule.resolveVpnLabel(this, tile.getApp().packageName);
                tile.setVpnCardState(true, vpnLbl, vpnModule.isVpnActive(), vpnModule.isBusyToggling(), false);
            } else if (!tile.hasBitmap()) {
                bindTileCard(tile);
            }
        }
    }

    public void trimCachesWhenHidden() {
        for (AppTileView tile : activeTiles) {
            tile.clearBitmapReference();
        }
        backdropView.trimWallpaperMemory();
        appRepo.trimMemory();
        moduleRegistry.trimAll();
    }

    public void cleanCacheSafely() {
        appRepo.trimMemory();
        moduleRegistry.trimAll();
        for (AppTileView tile : activeTiles) {
            if (!tile.isVpnCardMode() && !tile.hasBitmap()) {
                bindTileCard(tile);
            }
        }
    }

    @Override
    public void onTileClick(AppModel app, View anchor) {
        if (vpnModule.isVpnApp(this, app.packageName)
                && prefs.isVpnOneClick()
                && vpnModule.supportsHappHeadless(this, app.packageName)) {
            vpnModule.toggleNow(this, this);
            return;
        }
        if (!appRepo.launchApp(this, app)) {
            Toast.makeText(this, I18n.t("Не удалось запустить ", "Could not launch ") + app.label,
                    Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onTileLongClick(AppModel app, View anchor) {
        runWithPinCheck(this, anchor, () -> showOverlay(AppActionOverlay.build(this, this, app), anchor));
    }

    @Override
    public void onTileFocused(AppModel app, int accentColor, View anchor) {
        int[] loc = new int[2];
        anchor.getLocationOnScreen(loc);
        float screenW = Math.max(1f, Ui.screenWidthPx(this));
        float normX = (loc[0] + anchor.getWidth() * 0.5f) / screenW;
        backdropView.setFocusedAccent(accentColor, normX);

        boolean isLiveVpn = vpnModule.isVpnApp(this, app.packageName)
                && prefs.isVpnOneClick()
                && vpnModule.supportsHappHeadless(this, app.packageName);
        if (movingPackage != null && movingPackage.equals(app.packageName)) {
            spotlightHint.setText(I18n.t("◀ ▶ переместить  ·  OK готово", "◀ ▶ reorder  ·  OK done"));
        } else if (isLiveVpn) {
            spotlightHint.setText(I18n.t("OK вкл/выкл VPN  ·  Долгий OK открыть Happ",
                    "OK toggle VPN  ·  Hold OK open Happ"));
        } else {
            spotlightHint.setText(I18n.t("OK открыть  ·  Долгий OK опции",
                    "OK open  ·  Hold OK options"));
        }

        if (!app.label.contentEquals(spotlightTitle.getText())) {
            spotlightTitle.animate().cancel();
            spotlightTitle.setText(app.label);
            spotlightTitle.setAlpha(0f);
            spotlightTitle.setTranslationY(Ui.dpf(this, 6));
            spotlightTitle.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(190)
                    .setInterpolator(Ui.CINEMA_EASE)
                    .start();
        }
    }

    public void showOverlay(View overlayView, View returnFocus) {
        if (returnFocus != null) {
            overlayReturnFocus = returnFocus;
        } else if (overlayReturnFocus == null) {
            overlayReturnFocus = getCurrentFocus();
        }
        mainShell.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        overlayHost.removeAllViews();
        overlayHost.addView(overlayView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        overlayHost.setAlpha(0f);
        overlayHost.setVisibility(View.VISIBLE);
        overlayHost.animate().alpha(1f).setDuration(180).setInterpolator(Ui.CINEMA_EASE).start();

        if (overlayView instanceof ViewGroup && ((ViewGroup) overlayView).getChildCount() > 0) {
            View card = ((ViewGroup) overlayView).getChildAt(0);
            if ("slide_right".equals(card.getTag())) {
                card.setTranslationX(Ui.dpf(this, 42));
                card.animate().translationX(0f).setDuration(220).setInterpolator(Ui.CINEMA_EASE).start();
            } else if ("slide_bottom".equals(card.getTag())) {
                card.setTranslationY(Ui.dpf(this, 44));
                card.animate().translationY(0f).setDuration(220).setInterpolator(Ui.CINEMA_EASE).start();
            } else {
                card.setScaleX(0.95f);
                card.setScaleY(0.95f);
                card.animate().scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(Ui.CINEMA_EASE).start();
            }
        }
    }

    public void dismissOverlay() {
        activityKeyCapture = null;
        HappToggleService.setCaptureListener(null);
        WebConfigOverlay.stopIfRunning();
        restoreBackdrop();
        if (overlayHost.getVisibility() == View.VISIBLE) {
            overlayHost.removeAllViews();
            overlayHost.setVisibility(View.GONE);
            mainShell.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            if (overlayReturnFocus != null && overlayReturnFocus.isAttachedToWindow()) {
                overlayReturnFocus.post(overlayReturnFocus::requestFocus);
            } else if (!activeTiles.isEmpty()) {
                activeTiles.get(0).post(activeTiles.get(0)::requestFocus);
            }
            overlayReturnFocus = null;
        }
    }

    public void dismissOverlayToHome() {
        overlayReturnFocus = null;
        dismissOverlay();
        mainScroll.smoothScrollTo(0, 0);
        if (!activeTiles.isEmpty()) {
            activeTiles.get(0).post(activeTiles.get(0)::requestFocus);
        }
    }

    public Prefs getPrefs() { return prefs; }
    public AppRepository getAppRepository() { return appRepo; }
    public WeatherService getWeatherService() { return weatherService; }
    public WeatherModule getWeatherModule() { return weatherModule; }
    public VpnModule getVpnModule() { return vpnModule; }

    @Override
    protected void onStart() {
        super.onStart();
        registerReceivers();
        updateClock();
        rebindMissingTileBitmaps();
        startBootUnlockWatcherIfNeeded();
        moduleRegistry.startAll(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyFullscreen();
        updateClock();
        if (loadedWhileLocked || allApps.size() <= 2) {
            reloadApps(null);
        } else {
            rebindMissingTileBitmaps();
        }
        backdropView.loadCustomWallpaper(prefs.getWallpaperPath());
        if (!idleClock.isShowing()) backdropView.startAnimation();
        resetIdleTimer();
        moduleRegistry.resumeAll(this);
    }

    @Override
    protected void onPause() {
        idleHandler.removeCallbacks(enterIdleRunnable);
        backdropView.stopAnimation();
        super.onPause();
    }

    @Override
    protected void onStop() {
        idleHandler.removeCallbacks(enterIdleRunnable);
        idleHandler.removeCallbacks(bootUnlockWatchRunnable);
        backdropView.stopAnimation();
        WebConfigOverlay.stopIfRunning();
        super.onStop();
        unregisterReceivers();
        moduleRegistry.stopAll(this);
    }

    @Override
    protected void onDestroy() {
        idleHandler.removeCallbacks(enterIdleRunnable);
        idleHandler.removeCallbacks(bootUnlockWatchRunnable);
        if (idleClock != null) idleClock.hide();
        backdropView.stopAnimation();
        WebConfigOverlay.stopIfRunning();
        SoundEngine.get().release();
        unregisterReceivers();
        appRepo.shutdown();
        weatherService.shutdown();
        super.onDestroy();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        wakeFromIdle();
        if (overlayHost.getVisibility() == View.VISIBLE) dismissOverlay();
        if (minimalExpanded) {
            minimalExpanded = false;
            rebuildAppSections(null);
        }
        mainScroll.smoothScrollTo(0, 0);
        if (loadedWhileLocked || allApps.size() <= 2) {
            reloadApps(null);
        } else if (!activeTiles.isEmpty()) {
            activeTiles.get(0).requestFocus();
        }
        handleOverlayIntent(intent);
    }

    private void handleOverlayIntent(Intent intent) {
        if (intent == null) return;
        String target = intent.getStringExtra(HappToggleService.EXTRA_OPEN_OVERLAY);
        if (target == null || target.isEmpty()) return;
        intent.removeExtra(HappToggleService.EXTRA_OPEN_OVERLAY);
        rootFrame.post(() -> executeMappedActionLocally(target));
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (idleClock != null && idleClock.isShowing()) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) wakeFromIdle();
            return true;
        }
        resetIdleTimer();

        int code = event.getKeyCode();
        int scan = event.getScanCode();
        int action = event.getAction();

        // 1. Live remote button capture inside Settings -> Remote hotkeys (handles keyCode AND scanCode)
        if (activityKeyCapture != null) {
            if (!HappToggleService.isReservedNavigationKey(code) && (code > 0 || scan > 0)) {
                if (action == KeyEvent.ACTION_DOWN) {
                    HappToggleService.KeyCaptureListener cap = activityKeyCapture;
                    activityKeyCapture = null;
                    justCapturedKey = code;
                    justCapturedScan = scan;
                    justCapturedUntilMs = SystemClock.uptimeMillis() + 700L;
                    cap.onKeyCaptured(code, scan, HappToggleService.describeKey(code, scan));
                }
                return true;
            }
        }
        if (SystemClock.uptimeMillis() < justCapturedUntilMs
                && code == justCapturedKey && scan == justCapturedScan) {
            return true;
        }

        // 2. Mapped remote hotkeys work directly on Home screen even without Accessibility service
        if (overlayHost.getVisibility() != View.VISIBLE && !cachedKeyBindings.isEmpty()) {
            for (int i = 0; i < cachedKeyBindings.size(); i++) {
                Prefs.KeyBinding b = cachedKeyBindings.get(i);
                if (b.matches(code, scan)) {
                    if (action == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                        executeMappedActionLocally(b.action);
                    }
                    return true;
                }
            }
        }

        // 2b. Numeric remote keys 1-9 -> instant launch Favorites (#1..#9), 0 -> Happ VPN toggle
        if (overlayHost.getVisibility() != View.VISIBLE && movingPackage == null && prefs.isDigitShortcuts()) {
            if (code == KeyEvent.KEYCODE_0) {
                if (action == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                    Ui.playClick(rootFrame, prefs);
                    vpnModule.toggleNow(this, this);
                }
                return true;
            }
            if (code >= KeyEvent.KEYCODE_1 && code <= KeyEvent.KEYCODE_9) {
                int idx = code - KeyEvent.KEYCODE_1;
                if (idx < currentPinnedApps.size()) {
                    if (action == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                        Ui.playClick(rootFrame, prefs);
                        onTileClick(currentPinnedApps.get(idx), rootFrame);
                    }
                    return true;
                }
            }
        }

        // 3. Optional Hold-Back (650ms) -> silent Happ VPN toggle on Home screen (works on 100% of TV remotes)
        if (code == KeyEvent.KEYCODE_BACK && prefs.isHoldBackVpn()
                && overlayHost.getVisibility() != View.VISIBLE && movingPackage == null) {
            if (action == KeyEvent.ACTION_DOWN) {
                if (event.getRepeatCount() == 0) {
                    backHoldPending = true;
                    backHoldConsumed = false;
                    idleHandler.removeCallbacks(backHoldRunnable);
                    idleHandler.postDelayed(backHoldRunnable, 650L);
                }
                return true;
            } else if (action == KeyEvent.ACTION_UP) {
                idleHandler.removeCallbacks(backHoldRunnable);
                boolean wasConsumed = backHoldConsumed;
                backHoldPending = false;
                backHoldConsumed = false;
                if (!wasConsumed) {
                    handleHomeBackPress();
                }
                return true;
            }
        }

        if (action == KeyEvent.ACTION_DOWN) {
            if (code == KeyEvent.KEYCODE_BACK) {
                if (movingPackage != null) {
                    movingPackage = null;
                    for (AppTileView t : activeTiles) t.setMoveMode(false);
                    return true;
                }
                if (overlayHost.getVisibility() == View.VISIBLE) {
                    if (!prefs.isSetupDone()) prefs.setSetupDone(true);
                    Ui.playBack(rootFrame, prefs);
                    dismissOverlay();
                    return true;
                }
                handleHomeBackPress();
                return true;
            }
            if ((code == KeyEvent.KEYCODE_SETTINGS || code == KeyEvent.KEYCODE_MENU)
                    && overlayHost.getVisibility() != View.VISIBLE) {
                View focus = getCurrentFocus();
                runWithPinCheck(this, focus, () -> showOverlay(SettingsOverlay.build(this, this), focus));
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private void handleHomeBackPress() {
        if (minimalExpanded) {
            minimalExpanded = false;
            rebuildAppSections(null);
            return;
        }
        if (mainScroll.getScrollY() > 0) {
            mainScroll.smoothScrollTo(0, 0);
            if (!activeTiles.isEmpty()) activeTiles.get(0).requestFocus();
        }
    }

    private void executeMappedActionLocally(String mappedAction) {
        if (mappedAction == null || mappedAction.isEmpty() || "vpn".equals(mappedAction)) {
            vpnModule.toggleNow(this, this);
        } else if ("home".equals(mappedAction)) {
            if (overlayHost.getVisibility() == View.VISIBLE) dismissOverlay();
            mainScroll.smoothScrollTo(0, 0);
            if (!activeTiles.isEmpty()) activeTiles.get(0).requestFocus();
        } else if ("inputs".equals(mappedAction)) {
            inputsModule.openInputsOverlay(this, this, getCurrentFocus());
        } else if ("themes".equals(mappedAction)) {
            View focus = getCurrentFocus();
            runWithPinCheck(this, focus, () -> showOverlay(ThemeOverlay.build(this, this), focus));
        } else if ("settings".equals(mappedAction)) {
            View focus = getCurrentFocus();
            runWithPinCheck(this, focus, () -> showOverlay(SettingsOverlay.build(this, this), focus));
        } else if ("music_overlay".equals(mappedAction)) {
            musicModule.openOverlay(this, this, getCurrentFocus());
        } else if ("now_playing".equals(mappedAction)) {
            musicModule.openFullScreen(this, this, getCurrentFocus());
        } else if ("yandex_wave".equals(mappedAction)) {
            if (prefs.hasYandexToken()) {
                AirAudioService.playYandexWave(this);
            } else {
                musicModule.openOverlay(this, this, getCurrentFocus());
            }
        } else if ("yandex_music".equals(mappedAction)) {
            musicModule.openOverlay(this, this, getCurrentFocus());
        } else if ("media_play_pause".equals(mappedAction)) {
            MediaControlHub.get().togglePlayPause(this);
        } else if ("media_next".equals(mappedAction)) {
            MediaControlHub.get().skipNext(this);
        } else if ("media_prev".equals(mappedAction)) {
            MediaControlHub.get().skipPrevious(this);
        } else if ("media_like".equals(mappedAction)) {
            MediaControlHub.get().toggleLike(this);
        } else {
            for (AppModel a : allApps) {
                if (mappedAction.equals(a.packageName)) {
                    appRepo.launchApp(this, a);
                    return;
                }
            }
            try {
                Intent i = getPackageManager().getLeanbackLaunchIntentForPackage(mappedAction);
                if (i == null) i = getPackageManager().getLaunchIntentForPackage(mappedAction);
                if (i != null) {
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                }
            } catch (Exception ignored) {}
        }
    }

    private void registerReceivers() {
        if (receiversRegistered) return;
        IntentFilter timeFilter = new IntentFilter();
        timeFilter.addAction(Intent.ACTION_TIME_TICK);
        timeFilter.addAction(Intent.ACTION_TIME_CHANGED);
        timeFilter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiverCompat(timeReceiver, timeFilter);

        IntentFilter pkgFilter = new IntentFilter();
        pkgFilter.addAction(Intent.ACTION_PACKAGE_ADDED);
        pkgFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pkgFilter.addAction(Intent.ACTION_PACKAGE_REPLACED);
        pkgFilter.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pkgFilter.addDataScheme("package");
        registerReceiverCompat(packageReceiver, pkgFilter);

        IntentFilter unlockFilter = new IntentFilter();
        unlockFilter.addAction(Intent.ACTION_USER_UNLOCKED);
        unlockFilter.addAction(Intent.ACTION_BOOT_COMPLETED);
        unlockFilter.addAction(Intent.ACTION_EXTERNAL_APPLICATIONS_AVAILABLE);
        registerReceiverCompat(unlockReceiver, unlockFilter);
        receiversRegistered = true;
    }

    private void unregisterReceivers() {
        if (!receiversRegistered) return;
        try { unregisterReceiver(timeReceiver); } catch (Exception ignored) {}
        try { unregisterReceiver(packageReceiver); } catch (Exception ignored) {}
        try { unregisterReceiver(unlockReceiver); } catch (Exception ignored) {}
        receiversRegistered = false;
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private void registerReceiverCompat(BroadcastReceiver receiver, IntentFilter filter) {
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(receiver, filter);
        }
    }

    @SuppressWarnings("deprecation")
    private void applyFullscreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController ctrl = getWindow().getInsetsController();
            if (ctrl != null) {
                ctrl.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                ctrl.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
    }
}
