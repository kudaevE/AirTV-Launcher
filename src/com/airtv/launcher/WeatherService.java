package com.airtv.launcher;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Zero-dependency HTTPS weather engine backed by Open-Meteo (free, no API key)
 * with local 30-minute SharedPreferences cache and IP auto-city fallback.
 */
public final class WeatherService {

    private static final long CACHE_TTL_MS = 30L * 60L * 1000L;

    public static final class HourForecast {
        public final String hourLabel;
        public final int code;
        public final int tempC;

        public HourForecast(String hourLabel, int code, int tempC) {
            this.hourLabel = hourLabel;
            this.code = code;
            this.tempC = tempC;
        }
    }

    public static final class DayForecast {
        public final String dateIso;
        public final int code;
        public final int maxTempC;
        public final int minTempC;

        public DayForecast(String dateIso, int code, int maxTempC, int minTempC) {
            this.dateIso = dateIso;
            this.code = code;
            this.maxTempC = maxTempC;
            this.minTempC = minTempC;
        }
    }

    public static final class WeatherData {
        public final String city;
        public final int tempC;
        public final int feelsLikeC;
        public final int humidity;
        public final int windKmh;
        public final int code;
        public final List<HourForecast> hours;
        public final List<DayForecast> days;

        public WeatherData(String city, int tempC, int feelsLikeC, int humidity,
                           int windKmh, int code, List<HourForecast> hours, List<DayForecast> days) {
            this.city = city;
            this.tempC = tempC;
            this.feelsLikeC = feelsLikeC;
            this.humidity = humidity;
            this.windKmh = windKmh;
            this.code = code;
            this.hours = hours;
            this.days = days;
        }
    }

    public static final class CityResult {
        public final String name;
        public final String subtitle;
        public final double lat;
        public final double lon;
        public final String ip;

        public CityResult(String name, String subtitle, double lat, double lon) {
            this(name, subtitle, lat, lon, "");
        }

        public CityResult(String name, String subtitle, double lat, double lon, String ip) {
            this.name = name;
            this.subtitle = subtitle;
            this.lat = lat;
            this.lon = lon;
            this.ip = ip != null ? ip : "";
        }
    }

    public static final class NetworkDiagResult {
        public final String ip;
        public final String city;
        public final String country;
        public final boolean youtubeOk;

        public NetworkDiagResult(String ip, String city, String country, boolean youtubeOk) {
            this.ip = ip != null ? ip : "";
            this.city = city != null ? city : "";
            this.country = country != null ? country : "";
            this.youtubeOk = youtubeOk;
        }
    }

    public interface WeatherCallback {
        void onResult(WeatherData data);
    }

    public interface CitySearchCallback {
        void onResults(List<CityResult> cities);
    }

    public interface DiagCallback {
        void onResult(NetworkDiagResult diag);
    }

    // Quick offline-ready presets for instant TV setup without typing
    public static final CityResult[] PRESET_CITIES = {
            new CityResult("Москва", "Россия", 55.7558, 37.6173),
            new CityResult("Санкт-Петербург", "Россия", 59.9343, 30.3351),
            new CityResult("Уфа", "Россия", 54.7388, 55.9721),
            new CityResult("Казань", "Россия", 55.7961, 49.1064),
            new CityResult("Екатеринбург", "Россия", 56.8389, 60.6057),
            new CityResult("Новосибирск", "Россия", 55.0084, 82.9357),
            new CityResult("Краснодар", "Россия", 45.0355, 38.9753),
            new CityResult("Алматы", "Казахстан", 43.2220, 76.8512),
            new CityResult("Минск", "Беларусь", 53.9006, 27.5590),
            new CityResult("Ташкент", "Узбекистан", 41.2995, 69.2401)
    };

    public static CityResult[] getPresetCities() {
        if (I18n.isRu()) return PRESET_CITIES;
        return new CityResult[]{
                new CityResult("Moscow", "Russia", 55.7558, 37.6173),
                new CityResult("Saint Petersburg", "Russia", 59.9343, 30.3351),
                new CityResult("Almaty", "Kazakhstan", 43.2220, 76.8512),
                new CityResult("Minsk", "Belarus", 53.9006, 27.5590),
                new CityResult("Tashkent", "Uzbekistan", 41.2995, 69.2401),
                new CityResult("London", "United Kingdom", 51.5072, -0.1276),
                new CityResult("Berlin", "Germany", 52.5200, 13.4050),
                new CityResult("New York", "USA", 40.7128, -74.0060),
                new CityResult("Dubai", "UAE", 25.2048, 55.2708),
                new CityResult("Tokyo", "Japan", 35.6762, 139.6503)
        };
    }

    private final Prefs prefs;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "airtv-weather");
        t.setDaemon(true);
        return t;
    });

    private volatile boolean fetching;

    public WeatherService(Prefs prefs) {
        this.prefs = prefs;
    }

    public WeatherData getCached() {
        String raw = prefs.getWeatherCache();
        if (raw == null || raw.isEmpty()) return null;
        return parseWeatherJson(raw, prefs.getWeatherCity());
    }

    public void fetchIfStale(boolean force, WeatherCallback callback) {
        WeatherData cached = getCached();
        if (cached != null) {
            callback.onResult(cached);
            long age = System.currentTimeMillis() - prefs.getWeatherCacheTime();
            if (!force && age < CACHE_TTL_MS) {
                return;
            }
        }
        if (fetching) return;
        fetching = true;

        executor.execute(() -> {
            try {
                String city = prefs.getWeatherCity();
                double lat = prefs.getWeatherLat();
                double lon = prefs.getWeatherLon();

                if (Double.isNaN(lat) || Double.isNaN(lon)) {
                    CityResult auto = detectLocationByIp();
                    if (auto != null) {
                        city = auto.name;
                        lat = auto.lat;
                        lon = auto.lon;
                        prefs.setWeatherLocation(city, lat, lon);
                    } else {
                        // Safe default if offline/blocked
                        city = PRESET_CITIES[0].name;
                        lat = PRESET_CITIES[0].lat;
                        lon = PRESET_CITIES[0].lon;
                    }
                }

                String url = String.format(Locale.US,
                        "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f"
                                + "&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m"
                                + "&hourly=temperature_2m,weather_code"
                                + "&daily=weather_code,temperature_2m_max,temperature_2m_min"
                                + "&timezone=auto&forecast_days=5",
                        lat, lon);
                String body = httpGet(url);
                if (body != null && !body.isEmpty()) {
                    WeatherData parsed = parseWeatherJson(body, city);
                    if (parsed != null) {
                        prefs.setWeatherCache(body, System.currentTimeMillis());
                        mainHandler.post(() -> callback.onResult(parsed));
                    }
                }
            } catch (Exception ignored) {
            } finally {
                fetching = false;
            }
        });
    }

    public void searchCity(String query, CitySearchCallback callback) {
        if (query == null || query.trim().length() < 2) {
            mainHandler.post(() -> callback.onResults(new ArrayList<>()));
            return;
        }
        executor.execute(() -> {
            List<CityResult> out = new ArrayList<>();
            try {
                String encoded = URLEncoder.encode(query.trim(), "UTF-8");
                String lang = I18n.isRu() ? "ru" : "en";
                String url = "https://geocoding-api.open-meteo.com/v1/search?name=" + encoded + "&count=8&language=" + lang + "&format=json";
                String body = httpGet(url);
                if (body != null) {
                    JSONObject root = new JSONObject(body);
                    JSONArray arr = root.optJSONArray("results");
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.getJSONObject(i);
                            String name = o.optString("name", "");
                            String admin = o.optString("admin1", "");
                            String country = o.optString("country", "");
                            String sub = !admin.isEmpty() && !admin.equals(name)
                                    ? admin + ", " + country
                                    : country;
                            out.add(new CityResult(name, sub, o.getDouble("latitude"), o.getDouble("longitude")));
                        }
                    }
                }
            } catch (Exception ignored) {}
            mainHandler.post(() -> callback.onResults(out));
        });
    }

    public void detectCityAsync(CitySearchCallback callback) {
        executor.execute(() -> {
            List<CityResult> out = new ArrayList<>();
            CityResult r = detectLocationByIp();
            if (r != null) out.add(r);
            mainHandler.post(() -> callback.onResults(out));
        });
    }

    public void runNetworkDiagAsync(DiagCallback callback) {
        executor.execute(() -> {
            CityResult geo = detectLocationByIp();
            String ip = geo != null ? geo.ip : "";
            if (ip.isEmpty()) {
                String plain = httpGet("https://api.ipify.org");
                if (plain != null) ip = plain.trim();
            }
            boolean ytOk = checkUrlReachable("https://www.youtube.com/generate_204", 3000);
            NetworkDiagResult res = new NetworkDiagResult(
                    ip,
                    geo != null ? geo.name : "",
                    geo != null ? geo.subtitle : "",
                    ytOk);
            mainHandler.post(() -> callback.onResult(res));
        });
    }

    private boolean checkUrlReachable(String urlStr, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestMethod("HEAD");
            conn.setInstanceFollowRedirects(false);
            int code = conn.getResponseCode();
            return code >= 200 && code < 400;
        } catch (Exception e) {
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private CityResult detectLocationByIp() {
        // Prefer ipwho.is first in Russian locale so Russian/CIS cities arrive in Cyrillic
        if (I18n.isRu()) {
            CityResult ru = fetchIpWhoIs("ru");
            if (ru != null) return ru;
        }
        CityResult geo = fetchGeoJs();
        if (geo != null) return geo;
        return fetchIpWhoIs(I18n.isRu() ? "ru" : "en");
    }

    private CityResult fetchIpWhoIs(String lang) {
        try {
            String body = httpGet("https://ipwho.is/?lang=" + lang);
            if (body != null) {
                JSONObject o = new JSONObject(body);
                if (o.optBoolean("success", false)) {
                    String city = o.optString("city", "");
                    String country = o.optString("country", "");
                    String ip = o.optString("ip", "");
                    return new CityResult(
                            city.isEmpty() ? I18n.t("Мой город", "My city") : city,
                            country,
                            o.getDouble("latitude"),
                            o.getDouble("longitude"),
                            ip);
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private CityResult fetchGeoJs() {
        try {
            String body = httpGet("https://get.geojs.io/v1/ip/geo.json");
            if (body != null) {
                JSONObject o = new JSONObject(body);
                double lat = Double.parseDouble(o.optString("latitude", "NaN"));
                double lon = Double.parseDouble(o.optString("longitude", "NaN"));
                String city = o.optString("city", "");
                String country = o.optString("country", "");
                String ip = o.optString("ip", "");
                if (!Double.isNaN(lat) && !Double.isNaN(lon)) {
                    return new CityResult(
                            city.isEmpty() ? I18n.t("Мой город", "My city") : city,
                            country, lat, lon, ip);
                }
            }
        } catch (Exception ignored) {}
        return null;
    }

    private WeatherData parseWeatherJson(String json, String city) {
        try {
            JSONObject root = new JSONObject(json);
            JSONObject cur = root.getJSONObject("current");
            int temp = (int) Math.round(cur.getDouble("temperature_2m"));
            int feels = (int) Math.round(cur.optDouble("apparent_temperature", temp));
            int hum = cur.optInt("relative_humidity_2m", 0);
            int wind = (int) Math.round(cur.optDouble("wind_speed_10m", 0));
            int code = cur.optInt("weather_code", 0);

            String curTimeIso = cur.optString("time", "");
            List<HourForecast> hours = new ArrayList<>();
            JSONObject hourly = root.optJSONObject("hourly");
            if (hourly != null) {
                JSONArray hTimes = hourly.optJSONArray("time");
                JSONArray hCodes = hourly.optJSONArray("weather_code");
                JSONArray hTemps = hourly.optJSONArray("temperature_2m");
                if (hTimes != null && hCodes != null && hTemps != null) {
                    int startIdx = 0;
                    if (curTimeIso.length() >= 13) {
                        String curHourPrefix = curTimeIso.substring(0, 13);
                        for (int i = 0; i < hTimes.length(); i++) {
                            if (hTimes.optString(i, "").startsWith(curHourPrefix)) {
                                startIdx = i + 2;
                                break;
                            }
                        }
                    }
                    for (int k = 0; k < 6; k++) {
                        int idx = startIdx + k * 3;
                        if (idx >= hTimes.length()) break;
                        String iso = hTimes.optString(idx, "");
                        String hh = iso.length() >= 16 ? iso.substring(11, 16) : iso;
                        hours.add(new HourForecast(hh, hCodes.optInt(idx, 0),
                                (int) Math.round(hTemps.optDouble(idx, temp))));
                    }
                }
            }

            List<DayForecast> days = new ArrayList<>();
            JSONObject daily = root.optJSONObject("daily");
            if (daily != null) {
                JSONArray times = daily.optJSONArray("time");
                JSONArray codes = daily.optJSONArray("weather_code");
                JSONArray maxs = daily.optJSONArray("temperature_2m_max");
                JSONArray mins = daily.optJSONArray("temperature_2m_min");
                if (times != null && codes != null && maxs != null && mins != null) {
                    int n = Math.min(5, times.length());
                    for (int i = 0; i < n; i++) {
                        days.add(new DayForecast(
                                times.getString(i),
                                codes.getInt(i),
                                (int) Math.round(maxs.getDouble(i)),
                                (int) Math.round(mins.getDouble(i))));
                    }
                }
            }
            return new WeatherData(city != null && !city.isEmpty() ? city : I18n.t("Погода", "Weather"),
                    temp, feels, hum, wind, code, hours, days);
        } catch (Exception e) {
            return null;
        }
    }

    private String httpGet(String urlStr) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(6000);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", "AirTVLauncher/1.0");
            if (conn.getResponseCode() != 200) return null;
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                return sb.toString();
            }
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    public static int formatTemp(int tempC, boolean fahrenheit) {
        return fahrenheit ? (int) Math.round(tempC * 9.0 / 5.0 + 32.0) : tempC;
    }

    public static String tempUnit(boolean fahrenheit) {
        return fahrenheit ? "°F" : "°C";
    }

    public static int iconForWmoCode(int code) {
        if (code == 0) return Ui.GlyphView.ICON_SUN;
        if (code <= 2) return Ui.GlyphView.ICON_PARTLY_CLOUDY;
        if (code == 3) return Ui.GlyphView.ICON_CLOUD;
        if (code == 45 || code == 48) return Ui.GlyphView.ICON_FOG;
        if ((code >= 51 && code <= 67) || (code >= 80 && code <= 82)) return Ui.GlyphView.ICON_RAIN;
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return Ui.GlyphView.ICON_SNOW;
        if (code >= 95) return Ui.GlyphView.ICON_STORM;
        return Ui.GlyphView.ICON_CLOUD;
    }

    public static String descriptionForWmoCode(int code) {
        if (code == 0) return I18n.t("Ясно", "Clear sky");
        if (code == 1) return I18n.t("Малооблачно", "Mostly clear");
        if (code == 2) return I18n.t("Переменная облачность", "Partly cloudy");
        if (code == 3) return I18n.t("Пасмурно", "Overcast");
        if (code == 45 || code == 48) return I18n.t("Туман", "Fog");
        if (code >= 51 && code <= 57) return I18n.t("Морось", "Drizzle");
        if (code >= 61 && code <= 67) return I18n.t("Дождь", "Rain");
        if (code >= 71 && code <= 77) return I18n.t("Снег", "Snow");
        if (code >= 80 && code <= 82) return I18n.t("Ливень", "Rain showers");
        if (code == 85 || code == 86) return I18n.t("Снегопад", "Snow showers");
        if (code >= 95) return I18n.t("Гроза", "Thunderstorm");
        return I18n.t("Облачно", "Cloudy");
    }

    public void shutdown() {
        executor.shutdownNow();
    }
}
