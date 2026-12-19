package com.buddyapps.habittracker.features.weather;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import com.buddyapps.habittracker.core.Db;
import com.buddyapps.habittracker.data.LocationDao;
import com.buddyapps.habittracker.data.SettingsDao;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Current weather for the user's place, from Open-Meteo (free, no key).
 * Cached in settings so screens show something instantly and only refetch
 * when the reading is old. Also turns the weather plus what the user marked
 * doing into one short line ("Perfect weather for a walk to buy cigs.").
 */
public final class Weather {
    private static final long FRESH_MS = 30L * 60L * 1000L;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Weather() {}

    /** One weather reading. */
    public static class Now {
        public double temp;
        public double wind;
        public double max;
        public double min;
        public double rainChance;
        public int code;
        public long ts;
    }

    public static Now cached(SettingsDao s) {
        if (s == null) return null;
        long ts = s.getLong("weather_ts", 0L);
        if (ts == 0L) return null;
        Now w = new Now();
        w.ts = ts;
        w.temp = s.getInt("weather_temp", 0);
        w.code = s.getInt("weather_code", 0);
        w.wind = s.getInt("weather_wind", 0);
        w.max = s.getInt("weather_max", 0);
        w.min = s.getInt("weather_min", 0);
        w.rainChance = s.getInt("weather_rain", 0);
        return w;
    }

    public static boolean isFresh(Now w) {
        return w != null && System.currentTimeMillis() - w.ts < FRESH_MS;
    }

    /** Fetches weather for a point and stores it. onDone always runs, on the UI thread. */
    public static void refresh(final Context context, final double lat, final double lon, final Runnable onDone) {
        if (context == null) { if (onDone != null) onDone.run(); return; }
        final Context app = context.getApplicationContext();
        if (isFresh(cached(new SettingsDao(Db.get(app))))) {
            if (onDone != null) MAIN.post(onDone);
            return;
        }
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    String urlStr = String.format(Locale.US,
                            "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f"
                                    + "&current=temperature_2m,weather_code,wind_speed_10m"
                                    + "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max"
                                    + "&timezone=auto&forecast_days=1", lat, lon);
                    HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
                    conn.setConnectTimeout(8000);
                    conn.setReadTimeout(8000);
                    conn.setRequestProperty("User-Agent", "FitnessStayGuided/1.0 (Android)");
                    conn.setRequestProperty("Accept", "application/json");
                    if (conn.getResponseCode() == 200) {
                        BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                        br.close();
                        save(app, new JSONObject(sb.toString()));
                    }
                    conn.disconnect();
                } catch (Exception ignored) { }
                if (onDone != null) MAIN.post(onDone);
            }
        }).start();
    }

    private static void save(Context app, JSONObject root) {
        try {
            JSONObject cur = root.optJSONObject("current");
            JSONObject daily = root.optJSONObject("daily");
            if (cur == null) return;
            SettingsDao s = new SettingsDao(Db.get(app));
            s.putLong("weather_ts", System.currentTimeMillis());
            s.putInt("weather_temp", (int) Math.round(cur.optDouble("temperature_2m", 0)));
            s.putInt("weather_code", cur.optInt("weather_code", 0));
            s.putInt("weather_wind", (int) Math.round(cur.optDouble("wind_speed_10m", 0)));
            if (daily != null) {
                JSONArray hi = daily.optJSONArray("temperature_2m_max");
                JSONArray lo = daily.optJSONArray("temperature_2m_min");
                JSONArray rain = daily.optJSONArray("precipitation_probability_max");
                if (hi != null && hi.length() > 0) s.putInt("weather_max", (int) Math.round(hi.optDouble(0, 0)));
                if (lo != null && lo.length() > 0) s.putInt("weather_min", (int) Math.round(lo.optDouble(0, 0)));
                if (rain != null && rain.length() > 0) s.putInt("weather_rain", (int) Math.round(rain.optDouble(0, 0)));
            }
        } catch (Exception ignored) { }
    }

    /** Short name of a WMO weather code. */
    public static String label(int code) {
        if (code == 0) return "Clear";
        if (code == 1) return "Mostly clear";
        if (code == 2) return "Partly cloudy";
        if (code == 3) return "Cloudy";
        if (code == 45 || code == 48) return "Fog";
        if (code >= 51 && code <= 57) return "Drizzle";
        if (code >= 61 && code <= 67) return "Rain";
        if (code >= 71 && code <= 77) return "Snow";
        if (code >= 80 && code <= 82) return "Showers";
        if (code == 85 || code == 86) return "Snow showers";
        if (code >= 95) return "Thunderstorm";
        return "Weather";
    }

    public static String emoji(int code) {
        return "";
    }

    /** 0 = great, 1 = okay, 2 = bad, for being outside. */
    public static int severity(Now w) {
        if (w == null) return 0;
        int sev = 0;
        int code = w.code;
        if (code >= 95) sev = 2;
        else if ((code >= 51 && code <= 67) || (code >= 71 && code <= 77) || (code >= 80 && code <= 86)) sev = 2;
        else if (code == 45 || code == 48) sev = 1;
        else if (code >= 2) sev = 1;
        if (w.temp >= 35) sev = Math.max(sev, 2);
        else if (w.temp >= 31) sev = Math.max(sev, 1);
        if (w.temp <= 8) sev = Math.max(sev, 2);
        else if (w.temp <= 14) sev = Math.max(sev, 1);
        if (w.wind >= 40) sev = Math.max(sev, 2);
        else if (w.wind >= 25) sev = Math.max(sev, 1);
        if (w.rainChance >= 70) sev = Math.max(sev, 2);
        else if (w.rainChance >= 40) sev = Math.max(sev, 1);
        return sev;
    }

    /** One line for the Places card: "24\u00B0 Clear \u00B7 great for a walk". */
    public static String cardLine(Now w) {
        if (w == null) return "";
        int sev = severity(w);
        String tail = sev >= 2 ? "not great outside" : (sev == 1 ? "okay for a walk" : "great for a walk");
        String e = emoji(w.code);
        String prefix = (e != null && e.length() > 0) ? (e + " ") : "";
        return prefix + Math.round(w.temp) + "\u00B0 " + label(w.code) + " \u00B7 " + tail;
    }

    /**
     * Advice for what the user marked doing, given the weather:
     * "Perfect weather for a walk to buy cigs.", "Oops, today's weather isn't
     * perfect for a walk to buy cigs.", "Don't miss today's class. Perfect
     * weather for class." or "Bad weather for class today."
     */
    public static String advice(String reason, Now w) {
        if (w == null) return null;
        String r = reason == null ? "" : reason.trim();
        String low = r.toLowerCase(Locale.getDefault());
        boolean classy = low.contains("class") || low.contains("school") || low.contains("college")
                || low.contains("lesson") || low.contains("lecture") || low.contains("study")
                || low.contains("exam") || low.contains("university");
        int sev = severity(w);
        String what = classy ? "class" : (r.length() > 0 ? "a walk to " + r : "a walk");
        if (sev >= 2) {
            return classy
                    ? "Bad weather for class today \u2014 go prepared, don't miss it."
                    : "Oops, today's weather isn't perfect for " + what + ".";
        }
        if (sev == 1) {
            return classy
                    ? "Don't miss today's class \u2014 weather's okay, take a light jacket."
                    : "Weather's okay for " + what + " \u2014 take a light jacket.";
        }
        return classy
                ? "Don't miss today's class. Perfect weather for class."
                : "Perfect weather for " + what + ".";
    }

    /** Shows the advice for a just-marked reason, fetching weather first if needed. */
    public static void adviceToast(final Context context, final String reason) {
        if (context == null) return;
        final Context app = context.getApplicationContext();
        Now w = cached(new SettingsDao(Db.get(app)));
        if (isFresh(w)) {
            String line = advice(reason, w);
            if (line != null) Toast.makeText(app, line, Toast.LENGTH_LONG).show();
            return;
        }
        LocationDao.Sample latest = new LocationDao(Db.get(app)).latest();
        if (latest == null) return;
        refresh(app, latest.lat, latest.lon, new Runnable() {
            @Override public void run() {
                Now nw = cached(new SettingsDao(Db.get(app)));
                String line = advice(reason, nw);
                if (line != null) Toast.makeText(app, line, Toast.LENGTH_LONG).show();
            }
        });
    }

    /** The user's most recent activity that repeated, so a morning note can name it. */
    public static String recentActivity(LocationDao dao) {
        if (dao == null) return "";
        try {
            java.util.List<LocationDao.Sample> all = dao.lastN(300);
            Map<String, Integer> counts = new HashMap<String, Integer>();
            for (LocationDao.Sample sm : all) {
                String r = sm.reason == null ? "" : sm.reason.trim();
                if (r.length() == 0 || r.equalsIgnoreCase("Home")) continue;
                Integer c = counts.get(r);
                counts.put(r, c == null ? 1 : c + 1);
            }
            for (LocationDao.Sample sm : all) {
                String r = sm.reason == null ? "" : sm.reason.trim();
                if (r.length() == 0 || r.equalsIgnoreCase("Home")) continue;
                Integer c = counts.get(r);
                if (c != null && c >= 2) return r;
            }
        } catch (Exception ignored) { }
        return "";
    }
}
