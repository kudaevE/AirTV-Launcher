package com.airtv.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Single lightweight SharedPreferences backing store for all AirTV Launcher state
 * with clean JSON export/import support for backup & multi-TV migration.
 */
public final class Prefs {

    private static final String FILE = "airtv_prefs";

    private static final String KEY_PINNED = "pinned_pkgs";
    private static final String KEY_PINNED_INIT = "pinned_initialized";
    private static final String KEY_HIDDEN = "hidden_pkgs";
    private static final String KEY_THEME = "backdrop_style";
    private static final String KEY_COLUMNS = "grid_columns";
    private static final String KEY_MINIMAL_MODE = "minimal_mode";
    private static final String KEY_SHOW_WEATHER = "show_weather";
    private static final String KEY_SHOW_VPN = "show_vpn";
    private static final String KEY_SHOW_MUSIC = "show_music";
    private static final String KEY_SHOW_RAM = "show_ram";
    private static final String KEY_SHOW_INPUTS = "show_inputs";
    private static final String KEY_SHOW_HINTS = "show_hints";
    private static final String KEY_CLOCK_24H = "clock_24h";
    private static final String KEY_REACTIVE_GLOW = "reactive_glow";
    private static final String KEY_DARK_CARDS = "dark_cards";
    private static final String KEY_HIDE_PINNED_IN_ALL = "hide_pinned_in_all";
    private static final String KEY_HIDE_CARD_LABELS = "hide_card_labels";
    private static final String KEY_ACCENT_ID = "accent_id";
    private static final String KEY_WALLPAPER_PATH = "wallpaper_path";
    private static final String KEY_PARENTAL_PIN = "parental_pin";
    private static final String KEY_DIGIT_SHORTCUTS = "digit_shortcuts";
    private static final String KEY_CUSTOM_LABELS = "custom_labels_json";
    private static final String KEY_IDLE_MINUTES = "idle_clock_min";
    private static final String KEY_SETUP_DONE = "setup_done";
    private static final String KEY_DISABLED_LAUNCHERS = "disabled_launchers";
    private static final String KEY_OVERSCAN_SAFE = "overscan_safe";
    private static final String KEY_CLICK_SOUNDS = "click_sounds";
    private static final String KEY_SFX_PROFILE = "sfx_profile";
    private static final String KEY_CARD_SHEEN = "card_sheen";
    private static final String KEY_LANG_MODE = "lang_mode";
    private static final String KEY_MAPPED_KEY = "mapped_key_code";
    private static final String KEY_MAPPED_SCAN = "mapped_scan_code";
    private static final String KEY_MAPPED_LABEL = "mapped_key_label";
    private static final String KEY_MAPPED_ACTION = "mapped_key_action";
    private static final String KEY_MAPPED_KEYS = "mapped_keys_json";
    private static final String KEY_HOLD_BACK_VPN = "hold_back_vpn";

    public static final class KeyBinding {
        public final int keyCode;
        public final int scanCode;
        public final String label;
        public final String action;

        public KeyBinding(int keyCode, int scanCode, String label, String action) {
            this.keyCode = keyCode;
            this.scanCode = scanCode;
            this.label = label != null ? label : "";
            this.action = (action != null && !action.isEmpty()) ? action : "vpn";
        }

        public boolean matches(int kc, int sc) {
            if (keyCode == 0 && scanCode == 0) return false;
            return (scanCode > 0 && sc == scanCode)
                    || (scanCode == 0 && keyCode > 0 && kc == keyCode)
                    || (keyCode > 0 && kc == keyCode && (sc == 0 || scanCode == sc));
        }

        public String displayLabel() {
            return !label.isEmpty() ? label : HappToggleService.describeKey(keyCode, scanCode);
        }
    }

    private static final String KEY_WEATHER_CITY = "weather_city";
    private static final String KEY_WEATHER_LAT = "weather_lat";
    private static final String KEY_WEATHER_LON = "weather_lon";
    private static final String KEY_WEATHER_CACHE = "weather_cache_json";
    private static final String KEY_WEATHER_TS = "weather_cache_ts";
    private static final String KEY_WEATHER_FAHRENHEIT = "weather_fahrenheit";

    private static final String KEY_VPN_PKG = "vpn_pkg";
    private static final String KEY_VPN_PKG_2 = "vpn_pkg_2";
    private static final String KEY_VPN_PKG_3 = "vpn_pkg_3";
    private static final String KEY_VPN_ONE_CLICK = "vpn_one_click";
    private static final String KEY_STOCK_HOME_CMP = "stock_home_component";

    private static final String KEY_CATEGORIES = "categories_json";
    private static final String KEY_PINNED_HDMI = "pinned_hdmi_json";
    private static final String KEY_KIDS_MODE = "kids_mode";
    private static final String KEY_KIDS_PKGS = "kids_pkgs";
    private static final String KEY_LOCKED_PKGS = "locked_pkgs";
    private static final String KEY_PIN_LOCK_VPN = "pin_lock_vpn";
    private static final String KEY_PIN_FAIL_COUNT = "pin_fail_count";
    private static final String KEY_PIN_LOCKOUT_MS = "pin_lockout_until_ms";
    private static final String KEY_AUTOLAUNCH_PKG = "autolaunch_pkg";
    private static final String KEY_SHOW_DIGIT_BADGES = "show_digit_badges";
    private static final String KEY_SENIOR_LARGE_UI = "senior_large_ui";
    private static final String KEY_SHOW_SEARCH = "show_search";
    private static final String KEY_USB_ACTION_PKG = "usb_action_pkg";

    public static final class CategoryRow {
        public final String id;
        public final String name;
        public final List<String> packages;

        public CategoryRow(String id, String name, List<String> packages) {
            this.id = id != null ? id : "";
            this.name = name != null ? name : "";
            this.packages = packages != null ? packages : new ArrayList<>();
        }
    }

    public static final class PinnedHdmi {
        public final String inputId;
        public final String label;

        public PinnedHdmi(String inputId, String label) {
            this.inputId = inputId != null ? inputId : "";
            this.label = label != null ? label : "HDMI";
        }
    }

    private static final String KEY_YM_TOKEN = "ym_oauth_token";
    private static final String KEY_YM_UID = "ym_uid";
    private static final String KEY_YM_LOGIN = "ym_login";
    private static final String KEY_CUSTOM_RADIO = "custom_radio_json";
    private static final String KEY_EQ_PRESET = "audio_eq_preset";
    private static final String KEY_LYRIC_GLOBAL_OFFSET = "lyric_global_offset_ms";
    private static final String KEY_LYRIC_TRACK_OFFSETS = "lyric_track_offsets_json";
    private static final String KEY_WAVE_MOOD = "ym_wave_mood";
    private static final String KEY_WAVE_DIVERSITY = "ym_wave_diversity";
    private static final String KEY_WAVE_LANG = "ym_wave_lang";
    private static final String KEY_WAVE_LAST_TRACK = "ym_wave_last_track";
    private static final String KEY_AUDIO_HQ = "ym_audio_high_quality";
    private static final String KEY_VIDEO_COVERS = "ym_video_covers";
    private static final String KEY_SHUFFLE = "ym_shuffle";
    private static final String KEY_REPEAT_MODE = "ym_repeat_mode";
    private static final String KEY_OTA_LAST_CHECK_MS = "ota_last_check_ms";
    private static final String KEY_OTA_AVAIL_TAG = "ota_avail_tag";

    public static final int REPEAT_OFF = 0;
    public static final int REPEAT_ALL = 1;
    public static final int REPEAT_ONE = 2;

    public static final int EQ_FLAT = 0;
    public static final int EQ_BASS = 1;
    public static final int EQ_VOCAL = 2;
    public static final int EQ_NIGHT = 3;
    public static final int EQ_CLUB = 4;
    public static final int EQ_ROCK = 5;
    public static final int EQ_COUNT = 6;

    public static String eqPresetName(int id) {
        switch (id) {
            case EQ_BASS: return I18n.t("Басы", "Bass Boost");
            case EQ_VOCAL: return I18n.t("Вокал", "Vocal");
            case EQ_NIGHT: return I18n.t("Ночной", "Night");
            case EQ_CLUB: return I18n.t("Клуб", "Club");
            case EQ_ROCK: return I18n.t("Рок", "Rock");
            case EQ_FLAT:
            default: return I18n.t("Стандарт", "Flat");
        }
    }

    public static final int BACKDROP_SILK = 0;
    public static final int BACKDROP_WINTER_SNOW = 1;
    public static final int BACKDROP_FESTIVE_BOKEH = 2;
    public static final int BACKDROP_AURORA = 3;
    public static final int BACKDROP_EMBER = 4;
    public static final int BACKDROP_SPACE = 5;
    public static final int BACKDROP_PURE_BLACK = 6;

    public static final int THEME_COUNT = 7;

    public static final int ACCENT_EMERALD = 0;
    public static final int ACCENT_CHAMPAGNE = 1;
    public static final int ACCENT_ICE_BLUE = 2;
    public static final int ACCENT_AMBER = 3;
    public static final int ACCENT_MONOCHROME = 4;
    public static final int ACCENT_COUNT = 5;

    public static int accentColor(int id) {
        switch (id) {
            case ACCENT_CHAMPAGNE: return 0xFFF3C97A;
            case ACCENT_ICE_BLUE: return 0xFF38BDF8;
            case ACCENT_AMBER: return 0xFFFB923C;
            case ACCENT_MONOCHROME: return 0xFFE4E4E7;
            case ACCENT_EMERALD:
            default: return 0xFF34D399;
        }
    }

    public static String accentName(int id) {
        switch (id) {
            case ACCENT_CHAMPAGNE: return I18n.t("Шампанское", "Champagne");
            case ACCENT_ICE_BLUE: return I18n.t("Ледяной синий", "Ice Blue");
            case ACCENT_AMBER: return I18n.t("Тёплый янтарь", "Warm Amber");
            case ACCENT_MONOCHROME: return I18n.t("Монохром", "Monochrome");
            case ACCENT_EMERALD:
            default: return I18n.t("Изумруд", "Emerald");
        }
    }

    public static String themeName(int id) {
        switch (id) {
            case BACKDROP_WINTER_SNOW: return I18n.t("Зимняя ночь (Снег)", "Winter Snow");
            case BACKDROP_FESTIVE_BOKEH: return I18n.t("Новогодний боке", "Festive Bokeh");
            case BACKDROP_AURORA: return I18n.t("Северное сияние", "Arctic Aurora");
            case BACKDROP_EMBER: return I18n.t("Тёплый камин", "Warm Ember");
            case BACKDROP_SPACE: return I18n.t("Звёздное небо", "Deep Space");
            case BACKDROP_PURE_BLACK: return I18n.t("Чистый чёрный OLED", "Pure Black OLED");
            case BACKDROP_SILK:
            default: return I18n.t("Чёрный шёлк", "Black Silk");
        }
    }

    public static String themeSubtitle(int id) {
        switch (id) {
            case BACKDROP_WINTER_SNOW: return I18n.t("Мягкий снегопад в тёмном зимнем небе", "Soft drifting snow in midnight sky");
            case BACKDROP_FESTIVE_BOKEH: return I18n.t("Тёплые огни ёлки в глубоком боке", "Warm out-of-focus holiday lights");
            case BACKDROP_AURORA: return I18n.t("Спокойные волны полярного сияния", "Calm polar aurora ribbons");
            case BACKDROP_EMBER: return I18n.t("Тёплые угольки в ночной темноте", "Floating warm fireplace embers");
            case BACKDROP_SPACE: return I18n.t("Ночное небо и редкие падающие звёзды", "Crisp stars & slow meteors");
            case BACKDROP_PURE_BLACK: return I18n.t("Статичный #000000 без анимации", "Static #000000, zero animation");
            case BACKDROP_SILK:
            default: return I18n.t("Плавные монохромные ленты шёлка", "Monochrome liquid silk ribbons");
        }
    }

    private final SharedPreferences sp;

    public Prefs(Context context) {
        Context storageCtx = context.isDeviceProtectedStorage()
                ? context
                : context.createDeviceProtectedStorageContext();
        this.sp = storageCtx.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public boolean isPinnedInitialized() {
        return sp.getBoolean(KEY_PINNED_INIT, false);
    }

    public List<String> getPinnedPackages() {
        String raw = sp.getString(KEY_PINNED, "");
        List<String> out = new ArrayList<>();
        if (raw == null || raw.isEmpty()) return out;
        for (String item : raw.split(",")) {
            String trimmed = item.trim();
            if (!trimmed.isEmpty() && !out.contains(trimmed)) {
                out.add(trimmed);
            }
        }
        return out;
    }

    public void setPinnedPackages(List<String> packages) {
        StringBuilder sb = new StringBuilder();
        Set<String> seen = new LinkedHashSet<>(packages);
        for (String pkg : seen) {
            if (pkg == null || pkg.trim().isEmpty()) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(pkg.trim());
        }
        sp.edit()
                .putString(KEY_PINNED, sb.toString())
                .putBoolean(KEY_PINNED_INIT, true)
                .apply();
    }

    public void togglePinned(String pkg) {
        List<String> list = getPinnedPackages();
        if (list.contains(pkg)) {
            list.remove(pkg);
        } else {
            list.add(pkg);
        }
        setPinnedPackages(list);
    }

    public boolean movePinned(String pkg, int delta) {
        List<String> list = getPinnedPackages();
        int idx = list.indexOf(pkg);
        if (idx < 0) return false;
        int next = idx + delta;
        if (next < 0 || next >= list.size()) return false;
        list.remove(idx);
        list.add(next, pkg);
        setPinnedPackages(list);
        return true;
    }

    public Set<String> getHiddenPackages() {
        String raw = sp.getString(KEY_HIDDEN, "");
        Set<String> out = new HashSet<>();
        if (raw != null && !raw.isEmpty()) {
            out.addAll(Arrays.asList(raw.split(",")));
            out.remove("");
        }
        return out;
    }

    public void setHidden(String pkg, boolean hide) {
        Set<String> set = getHiddenPackages();
        if (hide) {
            set.add(pkg);
            List<String> pinned = getPinnedPackages();
            if (pinned.remove(pkg)) setPinnedPackages(pinned);
        } else {
            set.remove(pkg);
        }
        StringBuilder sb = new StringBuilder();
        for (String p : set) {
            if (sb.length() > 0) sb.append(',');
            sb.append(p);
        }
        sp.edit().putString(KEY_HIDDEN, sb.toString()).apply();
    }

    public int getThemeId() {
        int t = sp.getInt(KEY_THEME, BACKDROP_SILK);
        return (t < 0 || t >= THEME_COUNT) ? BACKDROP_SILK : t;
    }

    public void setThemeId(int themeId) {
        sp.edit().putInt(KEY_THEME, themeId % THEME_COUNT).apply();
    }

    public boolean isReactiveGlow() { return sp.getBoolean(KEY_REACTIVE_GLOW, true); }
    public void setReactiveGlow(boolean v) { sp.edit().putBoolean(KEY_REACTIVE_GLOW, v).apply(); }

    public boolean isDarkCards() { return sp.getBoolean(KEY_DARK_CARDS, true); }
    public void setDarkCards(boolean v) { sp.edit().putBoolean(KEY_DARK_CARDS, v).apply(); }

    public boolean isShowInputs() { return sp.getBoolean(KEY_SHOW_INPUTS, true); }
    public void setShowInputs(boolean v) { sp.edit().putBoolean(KEY_SHOW_INPUTS, v).apply(); }

    public boolean isHidePinnedFromAll() { return sp.getBoolean(KEY_HIDE_PINNED_IN_ALL, true); }
    public void setHidePinnedFromAll(boolean v) { sp.edit().putBoolean(KEY_HIDE_PINNED_IN_ALL, v).apply(); }

    public boolean isHideCardLabels() { return sp.getBoolean(KEY_HIDE_CARD_LABELS, false); }
    public void setHideCardLabels(boolean v) { sp.edit().putBoolean(KEY_HIDE_CARD_LABELS, v).apply(); }

    public int getAccentId() {
        int a = sp.getInt(KEY_ACCENT_ID, ACCENT_EMERALD);
        return (a < 0 || a >= ACCENT_COUNT) ? ACCENT_EMERALD : a;
    }
    public void setAccentId(int id) { sp.edit().putInt(KEY_ACCENT_ID, Math.abs(id) % ACCENT_COUNT).apply(); }

    public String getWallpaperPath() { return sp.getString(KEY_WALLPAPER_PATH, ""); }
    public void setWallpaperPath(String path) { sp.edit().putString(KEY_WALLPAPER_PATH, path != null ? path : "").apply(); }

    public String getParentalPin() { return sp.getString(KEY_PARENTAL_PIN, ""); }
    public void setParentalPin(String pin) { sp.edit().putString(KEY_PARENTAL_PIN, pin != null ? pin : "").apply(); }
    public boolean hasParentalPin() { return !getParentalPin().isEmpty(); }

    public boolean isDigitShortcuts() { return sp.getBoolean(KEY_DIGIT_SHORTCUTS, true); }
    public void setDigitShortcuts(boolean v) { sp.edit().putBoolean(KEY_DIGIT_SHORTCUTS, v).apply(); }

    public String getCustomAppLabel(String pkg) {
        if (pkg == null || pkg.isEmpty()) return "";
        String raw = sp.getString(KEY_CUSTOM_LABELS, "");
        if (raw == null || raw.isEmpty()) return "";
        try {
            return new JSONObject(raw).optString(pkg, "");
        } catch (Exception e) {
            return "";
        }
    }

    public void setCustomAppLabel(String pkg, String label) {
        if (pkg == null || pkg.isEmpty()) return;
        try {
            String raw = sp.getString(KEY_CUSTOM_LABELS, "");
            JSONObject o = (raw != null && !raw.isEmpty()) ? new JSONObject(raw) : new JSONObject();
            String trimmed = label != null ? label.trim() : "";
            if (trimmed.isEmpty()) {
                o.remove(pkg);
            } else {
                o.put(pkg, trimmed);
            }
            sp.edit().putString(KEY_CUSTOM_LABELS, o.toString()).apply();
        } catch (Exception ignored) {}
    }

    public JSONObject getAllCustomLabelsJson() {
        String raw = sp.getString(KEY_CUSTOM_LABELS, "");
        try {
            return (raw != null && !raw.isEmpty()) ? new JSONObject(raw) : new JSONObject();
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    public int getIdleMinutes() { return sp.getInt(KEY_IDLE_MINUTES, 0); }
    public void setIdleMinutes(int mins) { sp.edit().putInt(KEY_IDLE_MINUTES, Math.max(0, mins)).apply(); }

    public boolean isSetupDone() { return sp.getBoolean(KEY_SETUP_DONE, false); }
    public void setSetupDone(boolean done) { sp.edit().putBoolean(KEY_SETUP_DONE, done).apply(); }

    public boolean isOverscanSafe() { return sp.getBoolean(KEY_OVERSCAN_SAFE, false); }
    public void setOverscanSafe(boolean v) { sp.edit().putBoolean(KEY_OVERSCAN_SAFE, v).apply(); }

    public boolean isClickSounds() { return getSfxProfile() != SoundEngine.PROFILE_OFF; }
    public void setClickSounds(boolean v) {
        setSfxProfile(v ? SoundEngine.PROFILE_PS5 : SoundEngine.PROFILE_OFF);
    }

    public int getSfxProfile() {
        if (!sp.contains(KEY_SFX_PROFILE)) {
            return sp.getBoolean(KEY_CLICK_SOUNDS, true) ? SoundEngine.PROFILE_PS5 : SoundEngine.PROFILE_OFF;
        }
        int p = sp.getInt(KEY_SFX_PROFILE, SoundEngine.PROFILE_PS5);
        return (p < 0 || p >= SoundEngine.PROFILE_COUNT) ? SoundEngine.PROFILE_PS5 : p;
    }

    public void setSfxProfile(int profile) {
        int clamped = Math.abs(profile) % SoundEngine.PROFILE_COUNT;
        sp.edit()
                .putInt(KEY_SFX_PROFILE, clamped)
                .putBoolean(KEY_CLICK_SOUNDS, clamped != SoundEngine.PROFILE_OFF)
                .apply();
    }

    public boolean isCardSheen() { return sp.getBoolean(KEY_CARD_SHEEN, true); }
    public void setCardSheen(boolean v) { sp.edit().putBoolean(KEY_CARD_SHEEN, v).apply(); }

    public int getLangMode() { return sp.getInt(KEY_LANG_MODE, 0); }
    public void setLangMode(int mode) { sp.edit().putInt(KEY_LANG_MODE, mode % 3).apply(); }

    public List<KeyBinding> getKeyBindings() {
        List<KeyBinding> out = new ArrayList<>();
        String raw = sp.getString(KEY_MAPPED_KEYS, "");
        if (raw != null && !raw.isEmpty()) {
            try {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    int kc = o.optInt("k", 0);
                    int sc = o.optInt("s", 0);
                    if (kc == 0 && sc == 0) continue;
                    out.add(new KeyBinding(kc, sc, o.optString("l", ""), o.optString("a", "vpn")));
                }
                return out;
            } catch (Exception ignored) {}
        }
        // Seamless one-time migration from legacy single-key storage
        int legK = sp.getInt(KEY_MAPPED_KEY, 0);
        int legS = sp.getInt(KEY_MAPPED_SCAN, 0);
        if (legK > 0 || legS > 0) {
            out.add(new KeyBinding(legK, legS, sp.getString(KEY_MAPPED_LABEL, ""),
                    sp.getString(KEY_MAPPED_ACTION, "vpn")));
        }
        return out;
    }

    public void setKeyBindings(List<KeyBinding> list) {
        JSONArray arr = new JSONArray();
        if (list != null) {
            for (KeyBinding b : list) {
                if (b == null || (b.keyCode == 0 && b.scanCode == 0)) continue;
                try {
                    JSONObject o = new JSONObject();
                    o.put("k", b.keyCode);
                    o.put("s", b.scanCode);
                    o.put("l", b.label);
                    o.put("a", b.action);
                    arr.put(o);
                } catch (Exception ignored) {}
            }
        }
        sp.edit()
                .putString(KEY_MAPPED_KEYS, arr.toString())
                .remove(KEY_MAPPED_KEY)
                .remove(KEY_MAPPED_SCAN)
                .remove(KEY_MAPPED_LABEL)
                .remove(KEY_MAPPED_ACTION)
                .apply();
    }

    public void upsertKeyBinding(int keyCode, int scanCode, String label, String action) {
        List<KeyBinding> list = getKeyBindings();
        KeyBinding next = new KeyBinding(keyCode, scanCode, label, action);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).matches(keyCode, scanCode)) {
                list.set(i, next);
                setKeyBindings(list);
                return;
            }
        }
        list.add(next);
        setKeyBindings(list);
    }

    public void updateKeyBindingAction(int index, String action) {
        List<KeyBinding> list = getKeyBindings();
        if (index < 0 || index >= list.size()) return;
        KeyBinding cur = list.get(index);
        list.set(index, new KeyBinding(cur.keyCode, cur.scanCode, cur.label, action));
        setKeyBindings(list);
    }

    public void replaceKeyBindingKey(int index, int keyCode, int scanCode, String label) {
        List<KeyBinding> list = getKeyBindings();
        if (index < 0 || index >= list.size()) return;
        KeyBinding cur = list.get(index);
        // Remove any other duplicate binding matching the newly captured key
        for (int i = list.size() - 1; i >= 0; i--) {
            if (i != index && list.get(i).matches(keyCode, scanCode)) {
                list.remove(i);
                if (i < index) index--;
            }
        }
        list.set(index, new KeyBinding(keyCode, scanCode, label, cur.action));
        setKeyBindings(list);
    }

    public void removeKeyBinding(int index) {
        List<KeyBinding> list = getKeyBindings();
        if (index < 0 || index >= list.size()) return;
        list.remove(index);
        setKeyBindings(list);
    }

    public void clearKeyBindings() {
        setKeyBindings(new ArrayList<>());
    }

    public boolean isHoldBackVpn() { return sp.getBoolean(KEY_HOLD_BACK_VPN, false); }
    public void setHoldBackVpn(boolean v) { sp.edit().putBoolean(KEY_HOLD_BACK_VPN, v).apply(); }

    public Set<String> getDisabledLaunchers() {
        String raw = sp.getString(KEY_DISABLED_LAUNCHERS, "");
        Set<String> out = new LinkedHashSet<>();
        if (raw != null && !raw.isEmpty()) {
            for (String s : raw.split(",")) {
                if (!s.trim().isEmpty()) out.add(s.trim());
            }
        }
        return out;
    }

    public void addDisabledLaunchers(List<String> pkgs) {
        Set<String> cur = getDisabledLaunchers();
        cur.addAll(pkgs);
        StringBuilder sb = new StringBuilder();
        for (String s : cur) {
            if (sb.length() > 0) sb.append(',');
            sb.append(s);
        }
        sp.edit().putString(KEY_DISABLED_LAUNCHERS, sb.toString()).apply();
    }

    public void clearDisabledLaunchers() {
        sp.edit().remove(KEY_DISABLED_LAUNCHERS).apply();
    }

    public int getColumns() {
        int c = sp.getInt(KEY_COLUMNS, 5);
        return (c < 3 || c > 6) ? 5 : c;
    }

    public void setColumns(int cols) { sp.edit().putInt(KEY_COLUMNS, Math.max(3, Math.min(6, cols))).apply(); }

    public boolean isMinimalMode() { return sp.getBoolean(KEY_MINIMAL_MODE, false); }
    public void setMinimalMode(boolean minimal) { sp.edit().putBoolean(KEY_MINIMAL_MODE, minimal).apply(); }

    public boolean isShowWeather() { return sp.getBoolean(KEY_SHOW_WEATHER, true); }
    public void setShowWeather(boolean v) { sp.edit().putBoolean(KEY_SHOW_WEATHER, v).apply(); }

    public boolean isShowVpn() { return sp.getBoolean(KEY_SHOW_VPN, true); }
    public void setShowVpn(boolean v) { sp.edit().putBoolean(KEY_SHOW_VPN, v).apply(); }

    public boolean isShowMusic() { return sp.getBoolean(KEY_SHOW_MUSIC, true); }
    public void setShowMusic(boolean v) { sp.edit().putBoolean(KEY_SHOW_MUSIC, v).apply(); }

    public boolean isShowRam() { return sp.getBoolean(KEY_SHOW_RAM, true); }
    public void setShowRam(boolean v) { sp.edit().putBoolean(KEY_SHOW_RAM, v).apply(); }

    public boolean isShowHints() { return sp.getBoolean(KEY_SHOW_HINTS, true); }
    public void setShowHints(boolean v) { sp.edit().putBoolean(KEY_SHOW_HINTS, v).apply(); }

    public boolean isClock24h() { return sp.getBoolean(KEY_CLOCK_24H, true); }
    public void setClock24h(boolean v) { sp.edit().putBoolean(KEY_CLOCK_24H, v).apply(); }

    public String getWeatherCity() { return sp.getString(KEY_WEATHER_CITY, ""); }

    public double getWeatherLat() {
        return Double.longBitsToDouble(sp.getLong(KEY_WEATHER_LAT, Double.doubleToRawLongBits(Double.NaN)));
    }

    public double getWeatherLon() {
        return Double.longBitsToDouble(sp.getLong(KEY_WEATHER_LON, Double.doubleToRawLongBits(Double.NaN)));
    }

    public void setWeatherLocation(String city, double lat, double lon) {
        sp.edit()
                .putString(KEY_WEATHER_CITY, city != null ? city : "")
                .putLong(KEY_WEATHER_LAT, Double.doubleToRawLongBits(lat))
                .putLong(KEY_WEATHER_LON, Double.doubleToRawLongBits(lon))
                .putLong(KEY_WEATHER_TS, 0L)
                .apply();
    }

    public String getWeatherCache() { return sp.getString(KEY_WEATHER_CACHE, ""); }
    public long getWeatherCacheTime() { return sp.getLong(KEY_WEATHER_TS, 0L); }
    public void setWeatherCache(String json, long ts) {
        sp.edit().putString(KEY_WEATHER_CACHE, json).putLong(KEY_WEATHER_TS, ts).apply();
    }

    public boolean isWeatherFahrenheit() { return sp.getBoolean(KEY_WEATHER_FAHRENHEIT, false); }
    public void setWeatherFahrenheit(boolean f) { sp.edit().putBoolean(KEY_WEATHER_FAHRENHEIT, f).apply(); }

    public String getVpnPackage() { return sp.getString(KEY_VPN_PKG, ""); }
    public void setVpnPackage(String pkg) { sp.edit().putString(KEY_VPN_PKG, pkg != null ? pkg : "").apply(); }

    public String getVpnPackageSlot(int slot) {
        if (slot == 2) return sp.getString(KEY_VPN_PKG_2, "");
        if (slot == 3) return sp.getString(KEY_VPN_PKG_3, "");
        return getVpnPackage();
    }

    public void setVpnPackageSlot(int slot, String pkg) {
        String v = pkg != null ? pkg : "";
        if (slot == 2) sp.edit().putString(KEY_VPN_PKG_2, v).apply();
        else if (slot == 3) sp.edit().putString(KEY_VPN_PKG_3, v).apply();
        else setVpnPackage(v);
    }

    public boolean isVpnOneClick() { return sp.getBoolean(KEY_VPN_ONE_CLICK, true); }
    public void setVpnOneClick(boolean enabled) { sp.edit().putBoolean(KEY_VPN_ONE_CLICK, enabled).apply(); }

    public String getStockHomeComponent() { return sp.getString(KEY_STOCK_HOME_CMP, ""); }
    public void setStockHomeComponent(String cmp) { sp.edit().putString(KEY_STOCK_HOME_CMP, cmp != null ? cmp.trim() : "").apply(); }

    public boolean isKidsMode() { return sp.getBoolean(KEY_KIDS_MODE, false); }
    public void setKidsMode(boolean on) { sp.edit().putBoolean(KEY_KIDS_MODE, on).apply(); }

    public Set<String> getKidsPackages() { return readCsvSet(KEY_KIDS_PKGS); }
    public boolean isKidsPackage(String pkg) { return getKidsPackages().contains(pkg); }
    public void setKidsPackage(String pkg, boolean allowed) {
        Set<String> s = getKidsPackages();
        if (allowed) s.add(pkg); else s.remove(pkg);
        writeCsvSet(KEY_KIDS_PKGS, s);
    }

    public Set<String> getLockedPackages() { return readCsvSet(KEY_LOCKED_PKGS); }
    public boolean isAppLocked(String pkg) { return hasParentalPin() && getLockedPackages().contains(pkg); }
    public void setAppLocked(String pkg, boolean locked) {
        Set<String> s = getLockedPackages();
        if (locked) s.add(pkg); else s.remove(pkg);
        writeCsvSet(KEY_LOCKED_PKGS, s);
    }

    public boolean isPinLockVpn() { return sp.getBoolean(KEY_PIN_LOCK_VPN, false); }
    public void setPinLockVpn(boolean on) { sp.edit().putBoolean(KEY_PIN_LOCK_VPN, on).apply(); }

    public int getPinFailCount() { return sp.getInt(KEY_PIN_FAIL_COUNT, 0); }
    public void setPinFailCount(int n) { sp.edit().putInt(KEY_PIN_FAIL_COUNT, Math.max(0, n)).apply(); }

    public long getPinLockoutUntilMs() { return sp.getLong(KEY_PIN_LOCKOUT_MS, 0L); }
    public void setPinLockoutUntilMs(long ts) { sp.edit().putLong(KEY_PIN_LOCKOUT_MS, Math.max(0L, ts)).apply(); }

    public String getAutoLaunchPkg() { return sp.getString(KEY_AUTOLAUNCH_PKG, ""); }
    public void setAutoLaunchPkg(String pkg) { sp.edit().putString(KEY_AUTOLAUNCH_PKG, pkg != null ? pkg.trim() : "").apply(); }

    public boolean isShowDigitBadges() { return sp.getBoolean(KEY_SHOW_DIGIT_BADGES, true); }
    public void setShowDigitBadges(boolean on) { sp.edit().putBoolean(KEY_SHOW_DIGIT_BADGES, on).apply(); }

    public boolean isSeniorLargeUi() { return sp.getBoolean(KEY_SENIOR_LARGE_UI, false); }
    public void setSeniorLargeUi(boolean on) { sp.edit().putBoolean(KEY_SENIOR_LARGE_UI, on).apply(); }

    public boolean isShowSearch() { return sp.getBoolean(KEY_SHOW_SEARCH, true); }
    public void setShowSearch(boolean on) { sp.edit().putBoolean(KEY_SHOW_SEARCH, on).apply(); }

    public String getUsbActionPkg() { return sp.getString(KEY_USB_ACTION_PKG, ""); }
    public void setUsbActionPkg(String pkg) { sp.edit().putString(KEY_USB_ACTION_PKG, pkg != null ? pkg.trim() : "").apply(); }

    private Set<String> readCsvSet(String key) {
        String raw = sp.getString(key, "");
        Set<String> out = new LinkedHashSet<>();
        if (raw != null && !raw.isEmpty()) {
            for (String s : raw.split(",")) {
                String t = s.trim();
                if (!t.isEmpty()) out.add(t);
            }
        }
        return out;
    }

    private void writeCsvSet(String key, Set<String> set) {
        StringBuilder sb = new StringBuilder();
        for (String p : set) {
            if (p == null || p.trim().isEmpty()) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(p.trim());
        }
        sp.edit().putString(key, sb.toString()).apply();
    }

    public List<CategoryRow> getCategories() {
        List<CategoryRow> out = new ArrayList<>();
        String raw = sp.getString(KEY_CATEGORIES, "[]");
        if (raw == null || raw.isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String id = o.optString("id", "");
                String name = o.optString("name", "").trim();
                if (id.isEmpty() || name.isEmpty()) continue;
                List<String> pkgs = new ArrayList<>();
                JSONArray pa = o.optJSONArray("pkgs");
                if (pa != null) {
                    for (int j = 0; j < pa.length(); j++) {
                        String p = pa.optString(j, "").trim();
                        if (!p.isEmpty() && !pkgs.contains(p)) pkgs.add(p);
                    }
                }
                out.add(new CategoryRow(id, name, pkgs));
            }
        } catch (Exception ignored) {}
        return out;
    }

    public void saveCategories(List<CategoryRow> rows) {
        JSONArray arr = new JSONArray();
        if (rows != null) {
            for (CategoryRow r : rows) {
                if (r == null || r.name.trim().isEmpty()) continue;
                try {
                    JSONObject o = new JSONObject();
                    o.put("id", r.id.isEmpty() ? ("cat_" + System.currentTimeMillis()) : r.id);
                    o.put("name", r.name.trim());
                    JSONArray pa = new JSONArray();
                    for (String p : r.packages) {
                        if (p != null && !p.trim().isEmpty()) pa.put(p.trim());
                    }
                    o.put("pkgs", pa);
                    arr.put(o);
                } catch (Exception ignored) {}
            }
        }
        sp.edit().putString(KEY_CATEGORIES, arr.toString()).apply();
    }

    public String addCategory(String name) {
        if (name == null || name.trim().isEmpty()) return "";
        String clean = name.trim();
        List<CategoryRow> rows = getCategories();
        for (CategoryRow r : rows) {
            if (r.name.equalsIgnoreCase(clean)) return r.id;
        }
        String id = "c" + Long.toHexString(System.currentTimeMillis()) + rows.size();
        rows.add(new CategoryRow(id, clean, new ArrayList<>()));
        saveCategories(rows);
        return id;
    }

    public void deleteCategory(String id) {
        List<CategoryRow> rows = getCategories();
        for (int i = rows.size() - 1; i >= 0; i--) {
            if (rows.get(i).id.equals(id)) rows.remove(i);
        }
        saveCategories(rows);
    }

    public boolean toggleAppInCategory(String catId, String pkg) {
        if (catId == null || pkg == null || pkg.isEmpty()) return false;
        List<CategoryRow> rows = getCategories();
        boolean added = false;
        for (CategoryRow r : rows) {
            if (r.id.equals(catId)) {
                if (r.packages.contains(pkg)) {
                    r.packages.remove(pkg);
                    added = false;
                } else {
                    r.packages.add(pkg);
                    added = true;
                }
                break;
            }
        }
        saveCategories(rows);
        return added;
    }

    public List<PinnedHdmi> getPinnedHdmi() {
        List<PinnedHdmi> out = new ArrayList<>();
        String raw = sp.getString(KEY_PINNED_HDMI, "[]");
        if (raw == null || raw.isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String id = o.optString("id", "").trim();
                String lbl = o.optString("label", "HDMI").trim();
                if (!id.isEmpty()) out.add(new PinnedHdmi(id, lbl));
            }
        } catch (Exception ignored) {}
        return out;
    }

    public boolean isHdmiPinned(String inputId) {
        if (inputId == null || inputId.isEmpty()) return false;
        for (PinnedHdmi h : getPinnedHdmi()) {
            if (inputId.equals(h.inputId)) return true;
        }
        return false;
    }

    public boolean togglePinnedHdmi(String inputId, String label) {
        if (inputId == null || inputId.isEmpty()) return false;
        List<PinnedHdmi> list = getPinnedHdmi();
        boolean removed = false;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (inputId.equals(list.get(i).inputId)) {
                list.remove(i);
                removed = true;
            }
        }
        if (!removed) {
            list.add(new PinnedHdmi(inputId, label != null && !label.isEmpty() ? label : "HDMI"));
        }
        JSONArray arr = new JSONArray();
        for (PinnedHdmi h : list) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", h.inputId);
                o.put("label", h.label);
                arr.put(o);
            } catch (Exception ignored) {}
        }
        sp.edit().putString(KEY_PINNED_HDMI, arr.toString()).apply();
        return !removed;
    }

    public int getEqPreset() {
        int e = sp.getInt(KEY_EQ_PRESET, EQ_FLAT);
        return (e < 0 || e >= EQ_COUNT) ? EQ_FLAT : e;
    }

    public void setEqPreset(int preset) {
        sp.edit().putInt(KEY_EQ_PRESET, Math.abs(preset) % EQ_COUNT).apply();
    }

    public static final int[] GLOBAL_SYNC_PRESETS_MS = {0, -200, -400, -600, 200, 400};

    public int getLyricGlobalOffsetMs() {
        return sp.getInt(KEY_LYRIC_GLOBAL_OFFSET, 0);
    }

    public void setLyricGlobalOffsetMs(int ms) {
        int clamped = Math.max(-2000, Math.min(2000, ms));
        sp.edit().putInt(KEY_LYRIC_GLOBAL_OFFSET, clamped).apply();
    }

    public int cycleLyricGlobalOffsetMs() {
        int cur = getLyricGlobalOffsetMs();
        for (int i = 0; i < GLOBAL_SYNC_PRESETS_MS.length; i++) {
            if (GLOBAL_SYNC_PRESETS_MS[i] == cur) {
                int next = GLOBAL_SYNC_PRESETS_MS[(i + 1) % GLOBAL_SYNC_PRESETS_MS.length];
                setLyricGlobalOffsetMs(next);
                return next;
            }
        }
        setLyricGlobalOffsetMs(0);
        return 0;
    }

    public static String formatSyncOffsetMs(int ms) {
        if (ms == 0) return I18n.t("0.0с (Авто)", "0.0s (Auto)");
        double sec = Math.abs(ms) / 1000.0;
        String num = String.format(java.util.Locale.US, (ms % 100 == 0) ? "%.1f" : "%.2f", sec);
        if (ms > 0) return "+" + num + I18n.t("с (раньше)", "s (earlier)");
        return "−" + num + I18n.t("с (позже)", "s (later)");
    }

    public int getTrackLyricOffsetMs(String key) {
        if (key == null || key.isEmpty()) return 0;
        String raw = sp.getString(KEY_LYRIC_TRACK_OFFSETS, "");
        if (raw == null || raw.isEmpty()) return 0;
        try {
            return new JSONObject(raw).optInt(key, 0);
        } catch (Exception e) {
            return 0;
        }
    }

    public void setTrackLyricOffsetMs(String key, int offsetMs) {
        if (key == null || key.isEmpty()) return;
        int clamped = Math.max(-15_000, Math.min(15_000, offsetMs));
        try {
            String raw = sp.getString(KEY_LYRIC_TRACK_OFFSETS, "");
            JSONObject o = (raw != null && !raw.isEmpty()) ? new JSONObject(raw) : new JSONObject();
            if (clamped == 0) {
                o.remove(key);
            } else {
                o.put(key, clamped);
                if (o.length() > 80) {
                    java.util.Iterator<String> it = o.keys();
                    if (it.hasNext()) {
                        String oldest = it.next();
                        if (!key.equals(oldest)) o.remove(oldest);
                    }
                }
            }
            sp.edit().putString(KEY_LYRIC_TRACK_OFFSETS, o.toString()).apply();
        } catch (Exception ignored) {}
    }

    public String getWaveMood() { return sp.getString(KEY_WAVE_MOOD, "all"); }
    public void setWaveMood(String v) { sp.edit().putString(KEY_WAVE_MOOD, v != null ? v : "all").apply(); }

    public String getWaveDiversity() { return sp.getString(KEY_WAVE_DIVERSITY, "default"); }
    public void setWaveDiversity(String v) { sp.edit().putString(KEY_WAVE_DIVERSITY, v != null ? v : "default").apply(); }

    public String getWaveLang() { return sp.getString(KEY_WAVE_LANG, "any"); }
    public void setWaveLang(String v) { sp.edit().putString(KEY_WAVE_LANG, v != null ? v : "any").apply(); }

    public String getWaveLastTrack() { return sp.getString(KEY_WAVE_LAST_TRACK, ""); }
    public void setWaveLastTrack(String fullId) { sp.edit().putString(KEY_WAVE_LAST_TRACK, fullId != null ? fullId : "").apply(); }

    public boolean isAudioHighQuality() { return sp.getBoolean(KEY_AUDIO_HQ, true); }
    public void setAudioHighQuality(boolean hq) { sp.edit().putBoolean(KEY_AUDIO_HQ, hq).apply(); }

    public boolean isVideoCoversEnabled() { return sp.getBoolean(KEY_VIDEO_COVERS, true); }
    public void setVideoCoversEnabled(boolean on) { sp.edit().putBoolean(KEY_VIDEO_COVERS, on).apply(); }

    public long getLastOtaCheckMs() { return sp.getLong(KEY_OTA_LAST_CHECK_MS, 0L); }
    public void setLastOtaCheckMs(long ts) { sp.edit().putLong(KEY_OTA_LAST_CHECK_MS, ts).apply(); }

    public String getAvailableUpdateTag() { return sp.getString(KEY_OTA_AVAIL_TAG, ""); }
    public void setAvailableUpdateTag(String tag) { sp.edit().putString(KEY_OTA_AVAIL_TAG, tag != null ? tag.trim() : "").apply(); }

    public boolean isShuffle() { return sp.getBoolean(KEY_SHUFFLE, false); }
    public void setShuffle(boolean v) { sp.edit().putBoolean(KEY_SHUFFLE, v).apply(); }

    public int getRepeatMode() {
        int r = sp.getInt(KEY_REPEAT_MODE, REPEAT_OFF);
        return (r < 0 || r > REPEAT_ONE) ? REPEAT_OFF : r;
    }
    public void setRepeatMode(int mode) { sp.edit().putInt(KEY_REPEAT_MODE, Math.abs(mode) % 3).apply(); }

    public static String describeWaveSettings(Prefs p) {
        List<String> parts = new ArrayList<>();
        String m = p.getWaveMood();
        if ("active".equals(m)) parts.add(I18n.t("Бодрое", "Energetic"));
        else if ("fun".equals(m)) parts.add(I18n.t("Весёлое", "Upbeat"));
        else if ("calm".equals(m)) parts.add(I18n.t("Спокойное", "Calm"));
        else if ("sad".equals(m)) parts.add(I18n.t("Грустное", "Sad"));

        String d = p.getWaveDiversity();
        if ("favorite".equals(d)) parts.add(I18n.t("Любимое", "Favorites"));
        else if ("discover".equals(d)) parts.add(I18n.t("Незнакомое", "Discovery"));
        else if ("popular".equals(d)) parts.add(I18n.t("Популярное", "Popular"));

        String l = p.getWaveLang();
        if ("russian".equals(l)) parts.add(I18n.t("Русский", "Russian"));
        else if ("not-russian".equals(l)) parts.add(I18n.t("Иностранный", "Foreign"));
        else if ("without-words".equals(l)) parts.add(I18n.t("Без слов", "Instrumental"));

        if (parts.isEmpty()) return I18n.t("По вашим вкусам", "Tailored to your taste");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) sb.append(" · ");
            sb.append(parts.get(i));
        }
        return sb.toString();
    }

    public String getYandexToken() { return sp.getString(KEY_YM_TOKEN, ""); }
    public String getYandexUid() { return sp.getString(KEY_YM_UID, ""); }
    public String getYandexLogin() { return sp.getString(KEY_YM_LOGIN, ""); }
    public boolean hasYandexToken() { return !getYandexToken().isEmpty(); }

    public void setYandexAccount(String token, String uid, String login) {
        sp.edit()
                .putString(KEY_YM_TOKEN, token != null ? token.trim() : "")
                .putString(KEY_YM_UID, uid != null ? uid.trim() : "")
                .putString(KEY_YM_LOGIN, login != null ? login.trim() : "")
                .apply();
    }

    public void clearYandexAccount() {
        sp.edit()
                .remove(KEY_YM_TOKEN)
                .remove(KEY_YM_UID)
                .remove(KEY_YM_LOGIN)
                .apply();
    }

    public JSONArray getCustomRadioStations() {
        String raw = sp.getString(KEY_CUSTOM_RADIO, "[]");
        try {
            return (raw != null && !raw.isEmpty()) ? new JSONArray(raw) : new JSONArray();
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    public void addCustomRadioStation(String name, String url) {
        if (url == null || !url.trim().startsWith("https://")) return;
        try {
            JSONArray arr = getCustomRadioStations();
            JSONObject o = new JSONObject();
            String cleanName = (name != null && !name.trim().isEmpty()) ? name.trim() : "Custom Radio";
            o.put("name", cleanName);
            o.put("url", url.trim());
            arr.put(o);
            sp.edit().putString(KEY_CUSTOM_RADIO, arr.toString()).apply();
        } catch (Exception ignored) {}
    }

    public void removeCustomRadioStation(int index) {
        try {
            JSONArray arr = getCustomRadioStations();
            if (index < 0 || index >= arr.length()) return;
            JSONArray next = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                if (i != index) next.put(arr.get(i));
            }
            sp.edit().putString(KEY_CUSTOM_RADIO, next.toString()).apply();
        } catch (Exception ignored) {}
    }

    public String exportToJson() {
        return exportToJson(null, false);
    }

    public String exportToJson(Context ctx, boolean includeFullBundle) {
        try {
            JSONObject o = new JSONObject();
            o.put("version", 7);
            o.put(KEY_PINNED, sp.getString(KEY_PINNED, ""));
            o.put(KEY_HIDDEN, sp.getString(KEY_HIDDEN, ""));
            o.put(KEY_CATEGORIES, new JSONArray(sp.getString(KEY_CATEGORIES, "[]")));
            o.put(KEY_PINNED_HDMI, new JSONArray(sp.getString(KEY_PINNED_HDMI, "[]")));
            o.put(KEY_KIDS_MODE, isKidsMode());
            o.put(KEY_KIDS_PKGS, sp.getString(KEY_KIDS_PKGS, ""));
            o.put(KEY_LOCKED_PKGS, sp.getString(KEY_LOCKED_PKGS, ""));
            o.put(KEY_PIN_LOCK_VPN, isPinLockVpn());
            o.put(KEY_AUTOLAUNCH_PKG, getAutoLaunchPkg());
            o.put(KEY_SHOW_DIGIT_BADGES, isShowDigitBadges());
            o.put(KEY_SENIOR_LARGE_UI, isSeniorLargeUi());
            o.put(KEY_SHOW_SEARCH, isShowSearch());
            o.put(KEY_USB_ACTION_PKG, getUsbActionPkg());
            o.put(KEY_THEME, getThemeId());
            o.put(KEY_ACCENT_ID, getAccentId());
            o.put(KEY_REACTIVE_GLOW, isReactiveGlow());
            o.put(KEY_CARD_SHEEN, isCardSheen());
            o.put(KEY_SFX_PROFILE, getSfxProfile());
            o.put(KEY_EQ_PRESET, getEqPreset());
            o.put(KEY_LYRIC_GLOBAL_OFFSET, getLyricGlobalOffsetMs());
            o.put(KEY_WAVE_MOOD, getWaveMood());
            o.put(KEY_WAVE_DIVERSITY, getWaveDiversity());
            o.put(KEY_WAVE_LANG, getWaveLang());
            o.put(KEY_AUDIO_HQ, isAudioHighQuality());
            o.put(KEY_VIDEO_COVERS, isVideoCoversEnabled());
            o.put(KEY_SHUFFLE, isShuffle());
            o.put(KEY_REPEAT_MODE, getRepeatMode());
            o.put(KEY_CUSTOM_RADIO, getCustomRadioStations());
            o.put(KEY_DARK_CARDS, isDarkCards());
            o.put(KEY_HIDE_PINNED_IN_ALL, isHidePinnedFromAll());
            o.put(KEY_HIDE_CARD_LABELS, isHideCardLabels());
            o.put(KEY_DIGIT_SHORTCUTS, isDigitShortcuts());
            o.put(KEY_CUSTOM_LABELS, getAllCustomLabelsJson());
            o.put(KEY_COLUMNS, getColumns());
            o.put(KEY_MINIMAL_MODE, isMinimalMode());
            o.put(KEY_IDLE_MINUTES, getIdleMinutes());
            o.put(KEY_OVERSCAN_SAFE, isOverscanSafe());
            o.put(KEY_CLICK_SOUNDS, isClickSounds());
            o.put(KEY_LANG_MODE, getLangMode());
            o.put(KEY_CLOCK_24H, isClock24h());
            o.put(KEY_SHOW_VPN, isShowVpn());
            o.put(KEY_SHOW_MUSIC, isShowMusic());
            o.put(KEY_SHOW_WEATHER, isShowWeather());
            o.put(KEY_SHOW_INPUTS, isShowInputs());
            o.put(KEY_SHOW_RAM, isShowRam());
            o.put(KEY_SHOW_HINTS, isShowHints());
            o.put(KEY_WEATHER_CITY, getWeatherCity());
            if (!Double.isNaN(getWeatherLat())) o.put(KEY_WEATHER_LAT, getWeatherLat());
            if (!Double.isNaN(getWeatherLon())) o.put(KEY_WEATHER_LON, getWeatherLon());
            o.put(KEY_WEATHER_FAHRENHEIT, isWeatherFahrenheit());
            o.put(KEY_VPN_PKG, getVpnPackage());
            o.put(KEY_VPN_PKG_2, getVpnPackageSlot(2));
            o.put(KEY_VPN_PKG_3, getVpnPackageSlot(3));
            o.put(KEY_VPN_ONE_CLICK, isVpnOneClick());
            JSONArray keysArr = new JSONArray();
            for (KeyBinding b : getKeyBindings()) {
                JSONObject ko = new JSONObject();
                ko.put("k", b.keyCode);
                ko.put("s", b.scanCode);
                ko.put("l", b.label);
                ko.put("a", b.action);
                keysArr.put(ko);
            }
            o.put(KEY_MAPPED_KEYS, keysArr);
            o.put(KEY_HOLD_BACK_VPN, isHoldBackVpn());

            if (includeFullBundle) {
                if (hasParentalPin()) o.put(KEY_PARENTAL_PIN, getParentalPin());
                if (hasYandexToken()) {
                    o.put(KEY_YM_TOKEN, getYandexToken());
                    o.put(KEY_YM_UID, getYandexUid());
                    o.put(KEY_YM_LOGIN, getYandexLogin());
                }
                if (ctx != null && !getWallpaperPath().isEmpty()) {
                    File wf = new File(getWallpaperPath());
                    if (wf.exists() && wf.length() > 256 && wf.length() <= 3 * 1024 * 1024) {
                        byte[] wb = readBytesSafe(wf);
                        if (wb != null) {
                            o.put("wallpaper_b64", Base64.encodeToString(wb, Base64.NO_WRAP));
                        }
                    }
                }
            }
            return o.toString(2);
        } catch (Exception e) {
            return "{}";
        }
    }

    private static byte[] readBytesSafe(File f) {
        try (FileInputStream fis = new FileInputStream(f);
             ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int r;
            while ((r = fis.read(buf)) > 0) baos.write(buf, 0, r);
            return baos.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }

    public boolean importFromJson(String json) {
        return importFromJson(null, json);
    }

    public boolean importFromJson(Context ctx, String json) {
        try {
            JSONObject o = new JSONObject(json);
            SharedPreferences.Editor ed = sp.edit();
            if (o.has(KEY_PINNED)) {
                ed.putString(KEY_PINNED, o.optString(KEY_PINNED, ""));
                ed.putBoolean(KEY_PINNED_INIT, true);
            }
            if (o.has(KEY_HIDDEN)) ed.putString(KEY_HIDDEN, o.optString(KEY_HIDDEN, ""));
            if (o.has(KEY_CATEGORIES)) {
                JSONArray cats = o.optJSONArray(KEY_CATEGORIES);
                if (cats != null) ed.putString(KEY_CATEGORIES, cats.toString());
            }
            if (o.has(KEY_PINNED_HDMI)) {
                JSONArray ph = o.optJSONArray(KEY_PINNED_HDMI);
                if (ph != null) ed.putString(KEY_PINNED_HDMI, ph.toString());
            }
            if (o.has(KEY_KIDS_MODE)) ed.putBoolean(KEY_KIDS_MODE, o.optBoolean(KEY_KIDS_MODE, false));
            if (o.has(KEY_KIDS_PKGS)) ed.putString(KEY_KIDS_PKGS, o.optString(KEY_KIDS_PKGS, ""));
            if (o.has(KEY_LOCKED_PKGS)) ed.putString(KEY_LOCKED_PKGS, o.optString(KEY_LOCKED_PKGS, ""));
            if (o.has(KEY_PIN_LOCK_VPN)) ed.putBoolean(KEY_PIN_LOCK_VPN, o.optBoolean(KEY_PIN_LOCK_VPN, false));
            if (o.has(KEY_AUTOLAUNCH_PKG)) ed.putString(KEY_AUTOLAUNCH_PKG, o.optString(KEY_AUTOLAUNCH_PKG, ""));
            if (o.has(KEY_SHOW_DIGIT_BADGES)) ed.putBoolean(KEY_SHOW_DIGIT_BADGES, o.optBoolean(KEY_SHOW_DIGIT_BADGES, true));
            if (o.has(KEY_SENIOR_LARGE_UI)) ed.putBoolean(KEY_SENIOR_LARGE_UI, o.optBoolean(KEY_SENIOR_LARGE_UI, false));
            if (o.has(KEY_SHOW_SEARCH)) ed.putBoolean(KEY_SHOW_SEARCH, o.optBoolean(KEY_SHOW_SEARCH, true));
            if (o.has(KEY_USB_ACTION_PKG)) ed.putString(KEY_USB_ACTION_PKG, o.optString(KEY_USB_ACTION_PKG, ""));
            if (o.has(KEY_THEME)) ed.putInt(KEY_THEME, Math.abs(o.optInt(KEY_THEME, 0)) % THEME_COUNT);
            if (o.has(KEY_ACCENT_ID)) ed.putInt(KEY_ACCENT_ID, Math.abs(o.optInt(KEY_ACCENT_ID, 0)) % ACCENT_COUNT);
            if (o.has(KEY_REACTIVE_GLOW)) ed.putBoolean(KEY_REACTIVE_GLOW, o.optBoolean(KEY_REACTIVE_GLOW, true));
            if (o.has(KEY_CARD_SHEEN)) ed.putBoolean(KEY_CARD_SHEEN, o.optBoolean(KEY_CARD_SHEEN, true));
            if (o.has(KEY_SFX_PROFILE)) ed.putInt(KEY_SFX_PROFILE, Math.abs(o.optInt(KEY_SFX_PROFILE, 1)) % SoundEngine.PROFILE_COUNT);
            if (o.has(KEY_EQ_PRESET)) ed.putInt(KEY_EQ_PRESET, Math.abs(o.optInt(KEY_EQ_PRESET, 0)) % EQ_COUNT);
            if (o.has(KEY_LYRIC_GLOBAL_OFFSET)) ed.putInt(KEY_LYRIC_GLOBAL_OFFSET, Math.max(-2000, Math.min(2000, o.optInt(KEY_LYRIC_GLOBAL_OFFSET, 0))));
            if (o.has(KEY_WAVE_MOOD)) ed.putString(KEY_WAVE_MOOD, o.optString(KEY_WAVE_MOOD, "all"));
            if (o.has(KEY_WAVE_DIVERSITY)) ed.putString(KEY_WAVE_DIVERSITY, o.optString(KEY_WAVE_DIVERSITY, "default"));
            if (o.has(KEY_WAVE_LANG)) ed.putString(KEY_WAVE_LANG, o.optString(KEY_WAVE_LANG, "any"));
            if (o.has(KEY_AUDIO_HQ)) ed.putBoolean(KEY_AUDIO_HQ, o.optBoolean(KEY_AUDIO_HQ, true));
            if (o.has(KEY_VIDEO_COVERS)) ed.putBoolean(KEY_VIDEO_COVERS, o.optBoolean(KEY_VIDEO_COVERS, true));
            if (o.has(KEY_SHUFFLE)) ed.putBoolean(KEY_SHUFFLE, o.optBoolean(KEY_SHUFFLE, false));
            if (o.has(KEY_REPEAT_MODE)) ed.putInt(KEY_REPEAT_MODE, Math.abs(o.optInt(KEY_REPEAT_MODE, 0)) % 3);
            if (o.has(KEY_CUSTOM_RADIO)) {
                JSONArray rad = o.optJSONArray(KEY_CUSTOM_RADIO);
                if (rad != null) ed.putString(KEY_CUSTOM_RADIO, rad.toString());
            }
            if (o.has(KEY_DARK_CARDS)) ed.putBoolean(KEY_DARK_CARDS, o.optBoolean(KEY_DARK_CARDS, true));
            if (o.has(KEY_HIDE_PINNED_IN_ALL)) ed.putBoolean(KEY_HIDE_PINNED_IN_ALL, o.optBoolean(KEY_HIDE_PINNED_IN_ALL, true));
            if (o.has(KEY_HIDE_CARD_LABELS)) ed.putBoolean(KEY_HIDE_CARD_LABELS, o.optBoolean(KEY_HIDE_CARD_LABELS, false));
            if (o.has(KEY_DIGIT_SHORTCUTS)) ed.putBoolean(KEY_DIGIT_SHORTCUTS, o.optBoolean(KEY_DIGIT_SHORTCUTS, true));
            if (o.has(KEY_CUSTOM_LABELS)) {
                JSONObject cl = o.optJSONObject(KEY_CUSTOM_LABELS);
                if (cl != null) ed.putString(KEY_CUSTOM_LABELS, cl.toString());
            }
            if (o.has(KEY_COLUMNS)) ed.putInt(KEY_COLUMNS, o.optInt(KEY_COLUMNS, 5));
            if (o.has(KEY_MINIMAL_MODE)) ed.putBoolean(KEY_MINIMAL_MODE, o.optBoolean(KEY_MINIMAL_MODE, false));
            if (o.has(KEY_IDLE_MINUTES)) ed.putInt(KEY_IDLE_MINUTES, o.optInt(KEY_IDLE_MINUTES, 0));
            if (o.has(KEY_OVERSCAN_SAFE)) ed.putBoolean(KEY_OVERSCAN_SAFE, o.optBoolean(KEY_OVERSCAN_SAFE, false));
            if (o.has(KEY_CLICK_SOUNDS)) ed.putBoolean(KEY_CLICK_SOUNDS, o.optBoolean(KEY_CLICK_SOUNDS, true));
            if (o.has(KEY_LANG_MODE)) ed.putInt(KEY_LANG_MODE, o.optInt(KEY_LANG_MODE, 0));
            if (o.has(KEY_CLOCK_24H)) ed.putBoolean(KEY_CLOCK_24H, o.optBoolean(KEY_CLOCK_24H, true));
            if (o.has(KEY_SHOW_VPN)) ed.putBoolean(KEY_SHOW_VPN, o.optBoolean(KEY_SHOW_VPN, true));
            if (o.has(KEY_SHOW_MUSIC)) ed.putBoolean(KEY_SHOW_MUSIC, o.optBoolean(KEY_SHOW_MUSIC, true));
            if (o.has(KEY_SHOW_WEATHER)) ed.putBoolean(KEY_SHOW_WEATHER, o.optBoolean(KEY_SHOW_WEATHER, true));
            if (o.has(KEY_SHOW_INPUTS)) ed.putBoolean(KEY_SHOW_INPUTS, o.optBoolean(KEY_SHOW_INPUTS, true));
            if (o.has(KEY_SHOW_RAM)) ed.putBoolean(KEY_SHOW_RAM, o.optBoolean(KEY_SHOW_RAM, true));
            if (o.has(KEY_SHOW_HINTS)) ed.putBoolean(KEY_SHOW_HINTS, o.optBoolean(KEY_SHOW_HINTS, true));
            if (o.has(KEY_WEATHER_CITY)) ed.putString(KEY_WEATHER_CITY, o.optString(KEY_WEATHER_CITY, ""));
            if (o.has(KEY_WEATHER_LAT)) ed.putLong(KEY_WEATHER_LAT, Double.doubleToRawLongBits(o.getDouble(KEY_WEATHER_LAT)));
            if (o.has(KEY_WEATHER_LON)) ed.putLong(KEY_WEATHER_LON, Double.doubleToRawLongBits(o.getDouble(KEY_WEATHER_LON)));
            if (o.has(KEY_WEATHER_FAHRENHEIT)) ed.putBoolean(KEY_WEATHER_FAHRENHEIT, o.optBoolean(KEY_WEATHER_FAHRENHEIT, false));
            if (o.has(KEY_VPN_PKG)) ed.putString(KEY_VPN_PKG, o.optString(KEY_VPN_PKG, ""));
            if (o.has(KEY_VPN_PKG_2)) ed.putString(KEY_VPN_PKG_2, o.optString(KEY_VPN_PKG_2, ""));
            if (o.has(KEY_VPN_PKG_3)) ed.putString(KEY_VPN_PKG_3, o.optString(KEY_VPN_PKG_3, ""));
            if (o.has(KEY_VPN_ONE_CLICK)) ed.putBoolean(KEY_VPN_ONE_CLICK, o.optBoolean(KEY_VPN_ONE_CLICK, true));
            if (o.has(KEY_PARENTAL_PIN)) ed.putString(KEY_PARENTAL_PIN, o.optString(KEY_PARENTAL_PIN, ""));
            if (o.has(KEY_YM_TOKEN)) {
                String t = o.optString(KEY_YM_TOKEN, "").trim();
                if (!t.isEmpty()) {
                    ed.putString(KEY_YM_TOKEN, t);
                    ed.putString(KEY_YM_UID, o.optString(KEY_YM_UID, ""));
                    ed.putString(KEY_YM_LOGIN, o.optString(KEY_YM_LOGIN, ""));
                }
            }
            if (ctx != null && o.has("wallpaper_b64")) {
                String b64 = o.optString("wallpaper_b64", "");
                if (!b64.isEmpty()) {
                    try {
                        byte[] wb = Base64.decode(b64, Base64.DEFAULT);
                        if (wb != null && wb.length > 256) {
                            File wf = new File(ctx.getFilesDir(), "custom_wallpaper.img");
                            try (FileOutputStream fos = new FileOutputStream(wf)) {
                                fos.write(wb);
                            }
                            ed.putString(KEY_WALLPAPER_PATH, wf.getAbsolutePath());
                        }
                    } catch (Throwable ignored) {}
                }
            }
            if (o.has(KEY_MAPPED_KEYS)) {
                JSONArray arr = o.optJSONArray(KEY_MAPPED_KEYS);
                if (arr != null) ed.putString(KEY_MAPPED_KEYS, arr.toString());
            } else if (o.has(KEY_MAPPED_KEY) || o.has(KEY_MAPPED_SCAN)) {
                int lk = o.optInt(KEY_MAPPED_KEY, 0);
                int ls = o.optInt(KEY_MAPPED_SCAN, 0);
                if (lk > 0 || ls > 0) {
                    JSONArray arr = new JSONArray();
                    JSONObject ko = new JSONObject();
                    ko.put("k", lk);
                    ko.put("s", ls);
                    ko.put("l", o.optString(KEY_MAPPED_LABEL, ""));
                    ko.put("a", o.optString(KEY_MAPPED_ACTION, "vpn"));
                    arr.put(ko);
                    ed.putString(KEY_MAPPED_KEYS, arr.toString());
                }
            }
            if (o.has(KEY_HOLD_BACK_VPN)) ed.putBoolean(KEY_HOLD_BACK_VPN, o.optBoolean(KEY_HOLD_BACK_VPN, false));
            ed.putBoolean(KEY_SETUP_DONE, true);
            ed.apply();
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
