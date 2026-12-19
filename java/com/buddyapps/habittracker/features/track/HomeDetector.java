package com.buddyapps.habittracker.features.track;

import android.content.Context;
import android.location.Location;

import com.buddyapps.habittracker.core.Notifier;
import com.buddyapps.habittracker.data.LocationDao;
import com.buddyapps.habittracker.data.SettingsDao;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Learns "home" from real location history: the cluster of recorded places
 * where the user spends the most overnight time (22:00-06:00) over the last
 * 14 days. A place only becomes home on strong evidence (at least 120
 * overnight minutes across at least 3 nights). If no home is set, the
 * winner is marked automatically and the user is notified (undoable in
 * Places). If home is already set manually, a clearly stronger candidate
 * is stored as a suggestion for Places to offer — never silently swapped.
 * All other visited places stay ordinary visited places.
 */
public class HomeDetector {
    public static final String KEY_LAST_CHECK = "home_detect_last_check";
    public static final String KEY_SUGGEST_NAME = "home_suggest_name";
    public static final String KEY_SUGGEST_LAT = "home_suggest_lat";
    public static final String KEY_SUGGEST_LON = "home_suggest_lon";
    public static final String KEY_SUGGEST_TS = "home_suggest_ts";
    public static final String KEY_SUGGEST_DISMISSED_TS = "home_suggest_dismissed_ts";

    private static final long CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L;
    private static final long WINDOW_MS = 14L * 24L * 60L * 60L * 1000L;
    private static final float CLUSTER_M = 150f;
    private static final long MIN_OVERNIGHT_MIN = 120L;
    private static final int MIN_NIGHTS = 3;

    private static class Cluster {
        double lat;
        double lon;
        final List<LocationDao.Sample> samples = new ArrayList<LocationDao.Sample>();
        long overnightMin = 0;
        final Set<String> nights = new HashSet<String>();
    }

    public static void runIfDue(Context context, SettingsDao settings, LocationDao dao) {
        try {
            long now = System.currentTimeMillis();
            if (now - settings.getLong(KEY_LAST_CHECK, 0L) < CHECK_INTERVAL_MS) return;
            settings.putLong(KEY_LAST_CHECK, now);

            List<LocationDao.Sample> recent = dao.since(now - WINDOW_MS, 1000);
            if (recent == null || recent.size() < 5) return;
            Collections.sort(recent, new java.util.Comparator<LocationDao.Sample>() {
                @Override public int compare(LocationDao.Sample a, LocationDao.Sample b) {
                    return Long.compare(a.ts, b.ts);
                }
            });

            List<Cluster> clusters = new ArrayList<Cluster>();
            for (LocationDao.Sample s : recent) {
                Cluster hit = null;
                for (Cluster c : clusters) {
                    float[] d = new float[1];
                    Location.distanceBetween(c.lat, c.lon, s.lat, s.lon, d);
                    if (d[0] <= CLUSTER_M) { hit = c; break; }
                }
                if (hit == null) {
                    hit = new Cluster();
                    hit.lat = s.lat;
                    hit.lon = s.lon;
                    clusters.add(hit);
                }
                hit.samples.add(s);
            }

            Cluster best = null;
            for (Cluster c : clusters) {
                scoreOvernight(c);
                if (c.overnightMin < MIN_OVERNIGHT_MIN || c.nights.size() < MIN_NIGHTS) continue;
                if (best == null || c.overnightMin > best.overnightMin) best = c;
            }
            if (best == null) return;

            LocationDao.Sample latest = best.samples.get(best.samples.size() - 1);
            String label = latest.placeName != null && latest.placeName.trim().length() > 0
                    ? latest.placeName.trim() : "Saved location";

            boolean homeSet = settings.getBool(TrackPrefs.KEY_HOME_SET, false);
            if (!homeSet) {
                TripDetector.setHome(settings, best.lat, best.lon);
                dao.updateReason(latest.id, "Home", false);
                Notifier.notifyHome(context, label);
                settings.put(KEY_SUGGEST_NAME, "");
                return;
            }

            double hLat = parseD(settings.get(TrackPrefs.KEY_HOME_LAT, "0"));
            double hLon = parseD(settings.get(TrackPrefs.KEY_HOME_LON, "0"));
            float[] d = new float[1];
            Location.distanceBetween(hLat, hLon, best.lat, best.lon, d);
            if (d[0] > TripDetector.HOME_RADIUS_M) {
                long dismissed = settings.getLong(KEY_SUGGEST_DISMISSED_TS, 0L);
                String prevName = settings.get(KEY_SUGGEST_NAME, "");
                if (now - dismissed < 30L * 24L * 60L * 60L * 1000L && label.equals(prevName)) return;
                settings.put(KEY_SUGGEST_NAME, label);
                settings.put(KEY_SUGGEST_LAT, String.valueOf(best.lat));
                settings.put(KEY_SUGGEST_LON, String.valueOf(best.lon));
                settings.putLong(KEY_SUGGEST_TS, now);
            }
        } catch (Exception ignored) { }
    }

    private static void scoreOvernight(Cluster c) {
        Map<String, Long> perNight = new HashMap<String, Long>();
        for (int i = 1; i < c.samples.size(); i++) {
            LocationDao.Sample prev = c.samples.get(i - 1);
            LocationDao.Sample cur = c.samples.get(i);
            long gapMin = (cur.ts - prev.ts) / 60000L;
            if (gapMin <= 0 || gapMin > 30) continue;
            if (!isOvernight(prev.ts) && !isOvernight(cur.ts)) continue;
            String night = nightKey(cur.ts);
            Long was = perNight.get(night);
            perNight.put(night, (was == null ? 0L : was) + gapMin);
        }
        long total = 0;
        for (Long v : perNight.values()) total += v;
        c.nights.clear();
        for (Map.Entry<String, Long> e : perNight.entrySet()) {
            if (e.getValue() >= 30L) c.nights.add(e.getKey());
        }
        c.overnightMin = total;
    }

    private static boolean isOvernight(long ts) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(ts);
        int h = cal.get(Calendar.HOUR_OF_DAY);
        return h >= 22 || h < 6;
    }

    private static String nightKey(long ts) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(ts - 6L * 60L * 60L * 1000L);
        return cal.get(Calendar.YEAR) + "-" + (cal.get(Calendar.MONTH) + 1) + "-" + cal.get(Calendar.DAY_OF_MONTH);
    }

    public static String suggestionName(SettingsDao s) {
        if (s == null) return "";
        return s.get(KEY_SUGGEST_NAME, "");
    }

    public static double suggestionLat(SettingsDao s) { return parseD(s.get(KEY_SUGGEST_LAT, "0")); }
    public static double suggestionLon(SettingsDao s) { return parseD(s.get(KEY_SUGGEST_LON, "0")); }

    public static void dismissSuggestion(SettingsDao s) {
        s.putLong(KEY_SUGGEST_DISMISSED_TS, System.currentTimeMillis());
        s.put(KEY_SUGGEST_NAME, "");
    }

    private static double parseD(String v) {
        try { return Double.parseDouble(v); } catch (Exception e) { return 0d; }
    }
}
