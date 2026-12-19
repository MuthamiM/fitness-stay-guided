package com.buddyapps.habittracker.features.track;

import android.content.Context;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;

import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.core.Db;
import com.buddyapps.habittracker.core.Notifier;
import com.buddyapps.habittracker.data.LocationDao;
import com.buddyapps.habittracker.data.SettingsDao;
import com.buddyapps.habittracker.data.WalksDao;
import com.buddyapps.habittracker.features.location.LocationTracker;

/**
 * Trip + arrival detection from location speed (best effort, on-device only).
 *
 * - Boarding a vehicle (matatu, Uber, bus, car): sustained speed at or above
 *   ~14 km/h with little stepping reads as "in vehicle".
 * - Getting off / arriving: after a vehicle trip, speed falls and the user
 *   rests (still for ~3 minutes within a small radius). That rest point is
 *   saved as a place and the user is asked "What were you doing here?" —
 *   the existing Places reason prompt picks it up when the app is opened,
 *   and an arrival notification invites them straight there.
 * - Home: arrivals within ~180 m of the saved home place are labelled
 *   "Home" instead of prompting. Home is set by long-pressing a place in
 *   Places → tap a place → long-press it. Until home is set nothing is
 *   treated as home.
 *
 * Runs only while background tracking is on and location permission is
 * granted; all state lives in settings so a service restart resumes safely.
 * Coordinates are never shown in the UI — only place names (as everywhere
 * else in this app).
 */
public class TripDetector {
    public static final String STATE_STILL = "still";
    public static final String STATE_WALK = "walk";
    public static final String STATE_VEHICLE = "vehicle";

    private static final float VEHICLE_SPEED_MS = 4f;   // ~14 km/h
    private static final float WALK_MAX_MS = 3f;        // ~11 km/h brisk walk ceiling
    private static final float STILL_SPEED_MS = 1f;
    private static final long STILL_CONFIRM_MS = 3L * 60L * 1000L;
    private static final float STILL_RADIUS_M = 90f;
    private static final long MIN_TRIP_MS = 2L * 60L * 1000L;
    private static final float MIN_TRIP_DIST_M = 250f;
    private static final long ARRIVAL_DEBOUNCE_MS = 20L * 60L * 1000L;
    private static final long WALK_EXPIRE_MS = 30L * 60L * 1000L;
    public static final float HOME_RADIUS_M = 180f;
    private static final float MAX_ACCURACY_M = 120f;
    private static final long DWELL_SAMPLE_MS = 5L * 60L * 1000L;
    private static final long DWELL_INSERT_MS = 15L * 60L * 1000L;
    // Walk near home area
    private static final float HOME_AREA_M = 600f;
    private static final long WALK_END_STILL_MS = 5L * 60L * 1000L;
    private static final float WALK_MAX_ACCURACY_M = 60f;

    private final Context context;
    private final SettingsDao settings;
    private final LocationDao locationDao;
    private final LocationTracker tracker;
    private final WalksDao walksDao;
    private final Looper looper;
    private final android.os.Handler handler;
    private final LocationListener listener;
    private LocationManager locationManager;
    private boolean listening = false;

    public TripDetector(Context context, Looper looper) {
        this.context = context.getApplicationContext();
        Db db = Db.get(this.context);
        this.settings = new SettingsDao(db);
        this.locationDao = new LocationDao(db);
        this.walksDao = new WalksDao(db);
        this.tracker = new LocationTracker(this.context, locationDao);
        this.looper = looper;
        this.handler = new android.os.Handler(looper);
        this.listener = new LocationListener() {
            @Override public void onLocationChanged(Location location) {
                if (location != null) onFix(location);
            }
            @Override public void onStatusChanged(String p, int s, Bundle e) { }
            @Override public void onProviderEnabled(String p) { }
            @Override public void onProviderDisabled(String p) { }
        };
    }

    public boolean isListening() { return listening; }

    public void start() {
        if (listening) return;
        if (!TrackPrefs.isTripEnabled(settings)) return;
        if (!LocationTracker.hasPermission(context)) return;
        try {
            locationManager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
            if (locationManager == null) return;
            if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 15000L, 20f, listener, looper);
            }
            if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 20000L, 25f, listener, looper);
            }
            listening = true;
        } catch (Exception ignored) { }
    }

    public void stop() {
        if (!listening) return;
        try {
            if (locationManager != null) locationManager.removeUpdates(listener);
        } catch (Exception ignored) { }
        listening = false;
    }

    /** Fallback used by the 60 s service tick: process the newest last-known fix if it is fresh. */
    public void poll() {
        if (!TrackPrefs.isTripEnabled(settings)) return;
        if (!LocationTracker.hasPermission(context)) return;
        if (!listening) start();
        try {
            LocationManager lm = locationManager != null ? locationManager
                    : (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return;
            Location best = null;
            String[] providers = new String[] { LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER };
            for (String p : providers) {
                try {
                    Location l = lm.getLastKnownLocation(p);
                    if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
                } catch (Exception ignored) { }
            }
            if (best != null && best.getTime() > settings.getLong(TrackPrefs.KEY_TRIP_LAST_TS, 0L)) {
                onFix(best);
            }
            finalizeWalkIfStale(System.currentTimeMillis());
            HomeDetector.runIfDue(context, settings, locationDao);
        } catch (Exception ignored) { }
    }

    /** Record where the user is resting right now (real-time dwell), throttle to ~15 min. */
    private void recordDwell(long now, double lat, double lon) {
        try {
            long lastDwell = settings.getLong("trip_last_dwell_ts", 0L);
            if (now - lastDwell < DWELL_INSERT_MS) return;
            settings.putLong("trip_last_dwell_ts", now);

            LocationDao.Sample prev = locationDao.latest();
            if (prev != null && now - prev.ts < 2L * 60L * 60L * 1000L) {
                float[] d = new float[1];
                Location.distanceBetween(prev.lat, prev.lon, lat, lon, d);
                if (d[0] <= 150f) return;
            }

            boolean firstVisit = true;
            for (LocationDao.Sample s : locationDao.lastN(200)) {
                float[] d = new float[1];
                Location.distanceBetween(s.lat, s.lon, lat, lon, d);
                if (d[0] <= 300f) { firstVisit = false; break; }
            }

            long id = locationDao.insertNew(now, lat, lon, 0f);
            if (id <= 0) return;
            tracker.resolvePendingNamesAsync();
            if (firstVisit) {
                // New place: ask what they were doing there (same arrival flow).
                Notifier.notifyArrival(context);
            }
            schedulePublish(id);
        } catch (Exception ignored) { }
    }

    /** After the place name resolves, share this real visit with the connected community (if any). */
    private void schedulePublish(final long sampleId) {
        try {
            handler.postDelayed(new Runnable() {
                @Override public void run() {
                    try {
                        if (!settings.getBool("comm_auto_share", true)) return;
                        String server = settings.get("comm_server", "");
                        String token = settings.get("comm_token", "");
                        if (server == null || server.length() == 0 || token == null || token.length() == 0) return;
                        LocationDao.Sample s = locationDao.getById(sampleId);
                        if (s == null || s.placeName == null || s.placeName.trim().length() == 0) return;
                        String name = s.placeName.trim();
                        boolean home = isHome(settings, s.lat, s.lon);
                        String reason = s.reason == null ? "" : s.reason.trim();
                        long chId = 0;
                        try { chId = Long.parseLong(settings.get("comm_channel_id", "0")); } catch (Exception ignored) { }
                        boolean shareHome = settings.getBool("comm_share_home", true);
                        com.buddyapps.habittracker.app.CommunityClient.publish(server, token, name, (home && shareHome) ? "Home" : reason, home && shareHome, chId, null);
                    } catch (Exception ignored) { }
                }
            }, 45000L);
        } catch (Exception ignored) { }
    }

    private void onFix(Location loc) {
        try {
            if (loc.hasAccuracy() && loc.getAccuracy() > MAX_ACCURACY_M) return;
            long now = loc.getTime() > 0 ? loc.getTime() : System.currentTimeMillis();
            long lastTs = settings.getLong(TrackPrefs.KEY_TRIP_LAST_TS, 0L);
            if (lastTs > 0 && now <= lastTs) return;
            double lat = loc.getLatitude();
            double lon = loc.getLongitude();

            float speed;
            if (loc.hasSpeed()) {
                speed = loc.getSpeed();
            } else if (lastTs > 0) {
                float[] d = new float[1];
                Location.distanceBetween(settingsLat(TrackPrefs.KEY_TRIP_LAST_LAT), settingsLon(TrackPrefs.KEY_TRIP_LAST_LON), lat, lon, d);
                float dt = (now - lastTs) / 1000f;
                speed = dt > 0 ? d[0] / dt : 0f;
            } else {
                speed = 0f;
            }

            String state = settings.get(TrackPrefs.KEY_TRIP_STATE, STATE_STILL);
            boolean wasVehicle = settings.getBool(TrackPrefs.KEY_TRIP_WAS_VEHICLE, false);
            int fastStreak = settings.getInt(TrackPrefs.KEY_TRIP_FAST_STREAK, 0);

            if (speed >= VEHICLE_SPEED_MS) {
                fastStreak++;
                if (!STATE_VEHICLE.equals(state) && fastStreak >= 2) {
                    state = STATE_VEHICLE;
                    wasVehicle = true;
                    settings.putLong(TrackPrefs.KEY_TRIP_VEHICLE_TS, now);
                    settings.put(TrackPrefs.KEY_TRIP_VEHICLE_DIST, "0");
                }
            } else {
                fastStreak = 0;
            }

            if (STATE_VEHICLE.equals(state)) {
                if (lastTs > 0) {
                    float[] d = new float[1];
                    Location.distanceBetween(settingsLat(TrackPrefs.KEY_TRIP_LAST_LAT), settingsLon(TrackPrefs.KEY_TRIP_LAST_LON), lat, lon, d);
                    float total = settingsFloat(TrackPrefs.KEY_TRIP_VEHICLE_DIST) + d[0];
                    settings.put(TrackPrefs.KEY_TRIP_VEHICLE_DIST, String.valueOf(total));
                }
                if (speed < WALK_MAX_MS) {
                    // Slowed down: candidate arrival, confirm once resting.
                    state = STATE_WALK;
                }
            } else if (speed >= 0.8f && speed < WALK_MAX_MS) {
                state = STATE_WALK;
                if (wasVehicle && now - settings.getLong(TrackPrefs.KEY_TRIP_VEHICLE_TS, now) > WALK_EXPIRE_MS) {
                    wasVehicle = false;
                }
            }

            // Still / resting detection.
            long stillSince = settings.getLong(TrackPrefs.KEY_TRIP_STILL_TS, 0L);
            double anchorLat = settingsD(TrackPrefs.KEY_TRIP_STILL_LAT);
            double anchorLon = settingsD(TrackPrefs.KEY_TRIP_STILL_LON);
            boolean still = speed < STILL_SPEED_MS;
            if (still) {
                if (stillSince <= 0L) {
                    stillSince = now;
                    anchorLat = lat;
                    anchorLon = lon;
                } else {
                    float[] d = new float[1];
                    Location.distanceBetween(anchorLat, anchorLon, lat, lon, d);
                    if (d[0] > STILL_RADIUS_M) {
                        stillSince = now;
                        anchorLat = lat;
                        anchorLon = lon;
                    }
                }
            } else {
                stillSince = 0L;
            }

            settings.put(TrackPrefs.KEY_TRIP_STATE, state);
            settings.putBool(TrackPrefs.KEY_TRIP_WAS_VEHICLE, wasVehicle);
            settings.putInt(TrackPrefs.KEY_TRIP_FAST_STREAK, fastStreak);
            settings.putLong(TrackPrefs.KEY_TRIP_STILL_TS, stillSince);
            settings.put(TrackPrefs.KEY_TRIP_STILL_LAT, String.valueOf(anchorLat));
            settings.put(TrackPrefs.KEY_TRIP_STILL_LON, String.valueOf(anchorLon));
            settings.putLong(TrackPrefs.KEY_TRIP_LAST_TS, now);
            settings.put(TrackPrefs.KEY_TRIP_LAST_LAT, String.valueOf(lat));
            settings.put(TrackPrefs.KEY_TRIP_LAST_LON, String.valueOf(lon));

            if (still && stillSince > 0L && now - stillSince >= DWELL_SAMPLE_MS) {
                recordDwell(now, anchorLat, anchorLon);
            }
            if (still && stillSince > 0L && now - stillSince >= STILL_CONFIRM_MS) {
                onArrival(now, anchorLat, anchorLon, wasVehicle);
            }
            trackWalk(now, lat, lon, speed, loc.hasAccuracy() ? loc.getAccuracy() : 0f);
        } catch (Exception ignored) { }
    }

    // --- Walk near home (e.g. Umoja): distance, time and far-from-home ---

    private void trackWalk(long now, double lat, double lon, float speed, float accuracy) {
        try {
            long startTs = settings.getLong(TrackPrefs.KEY_WALK_START_TS, 0L);
            long lastTs = settings.getLong(TrackPrefs.KEY_WALK_LAST_TS, 0L);
            if (startTs > 0L && lastTs > 0L && now - lastTs >= WALK_END_STILL_MS) {
                finalizeWalk();
                startTs = 0L;
            }
            boolean nearArea = isNearHomeArea(lat, lon);
            boolean walking = nearArea && speed >= 0.8f && speed < WALK_MAX_MS;
            if (!walking) {
                if (startTs > 0L && !nearArea) finalizeWalk();
                return;
            }
            if (startTs <= 0L) {
                String day = DateUtils.today();
                settings.putLong(TrackPrefs.KEY_WALK_START_TS, now);
                settings.putLong(TrackPrefs.KEY_WALK_LAST_TS, now);
                settings.put(TrackPrefs.KEY_WALK_LAST_LAT, String.valueOf(lat));
                settings.put(TrackPrefs.KEY_WALK_LAST_LON, String.valueOf(lon));
                settings.put(TrackPrefs.KEY_WALK_DIST_M, "0");
                settings.put(TrackPrefs.KEY_WALK_HOME_DIST_M, String.valueOf(homeDistance(lat, lon)));
                settings.put(TrackPrefs.KEY_WALK_DAY, day);
                settings.put(TrackPrefs.KEY_WALK_LABEL, homeLabel());
                settings.put(TrackPrefs.KEY_WALK_START_LAT, String.valueOf(lat));
                settings.put(TrackPrefs.KEY_WALK_START_LON, String.valueOf(lon));
                settings.put(TrackPrefs.KEY_WALK_END_LAT, String.valueOf(lat));
                settings.put(TrackPrefs.KEY_WALK_END_LON, String.valueOf(lon));
                return;
            }
            if (accuracy <= 0f || accuracy <= WALK_MAX_ACCURACY_M) {
                double lastLat = settingsD(TrackPrefs.KEY_WALK_LAST_LAT);
                double lastLon = settingsD(TrackPrefs.KEY_WALK_LAST_LON);
                float[] d = new float[1];
                Location.distanceBetween(lastLat, lastLon, lat, lon, d);
                if (d[0] <= 200f) {
                    float prev = settingsFloat(TrackPrefs.KEY_WALK_DIST_M);
                    settings.put(TrackPrefs.KEY_WALK_DIST_M, String.valueOf(prev + d[0]));
                }
                settings.putLong(TrackPrefs.KEY_WALK_LAST_TS, now);
                settings.put(TrackPrefs.KEY_WALK_LAST_LAT, String.valueOf(lat));
                settings.put(TrackPrefs.KEY_WALK_LAST_LON, String.valueOf(lon));
                settings.put(TrackPrefs.KEY_WALK_END_LAT, String.valueOf(lat));
                settings.put(TrackPrefs.KEY_WALK_END_LON, String.valueOf(lon));
                float hd = homeDistance(lat, lon);
                if (hd > settingsFloat(TrackPrefs.KEY_WALK_HOME_DIST_M)) {
                    settings.put(TrackPrefs.KEY_WALK_HOME_DIST_M, String.valueOf(hd));
                }
            } else {
                // Poor accuracy: keep the session alive but don't add distance.
                settings.putLong(TrackPrefs.KEY_WALK_LAST_TS, now);
            }
        } catch (Exception ignored) { }
    }

    private void finalizeWalkIfStale(long now) {
        try {
            long startTs = settings.getLong(TrackPrefs.KEY_WALK_START_TS, 0L);
            long lastTs = settings.getLong(TrackPrefs.KEY_WALK_LAST_TS, 0L);
            if (startTs > 0L && lastTs > 0L && now - lastTs >= WALK_END_STILL_MS) {
                finalizeWalk();
            }
        } catch (Exception ignored) { }
    }

    private void finalizeWalk() {
        try {
            long startTs = settings.getLong(TrackPrefs.KEY_WALK_START_TS, 0L);
            long lastTs = settings.getLong(TrackPrefs.KEY_WALK_LAST_TS, 0L);
            float dist = settingsFloat(TrackPrefs.KEY_WALK_DIST_M);
            float homeDist = settingsFloat(TrackPrefs.KEY_WALK_HOME_DIST_M);
            String day = settings.get(TrackPrefs.KEY_WALK_DAY, "");
            String label = settings.get(TrackPrefs.KEY_WALK_LABEL, "");
            double startLat = settingsD(TrackPrefs.KEY_WALK_START_LAT);
            double startLon = settingsD(TrackPrefs.KEY_WALK_START_LON);
            double endLat = settingsD(TrackPrefs.KEY_WALK_END_LAT);
            double endLon = settingsD(TrackPrefs.KEY_WALK_END_LON);
            clearWalk();
            if (startTs <= 0L || lastTs <= startTs) return;
            if (lastTs - startTs < 60L * 1000L || dist < 30f) return;
            if (day == null || day.length() == 0) day = DateUtils.today();
            walksDao.addOrMerge(day, startTs, lastTs, dist, homeDist, label, startLat, startLon, endLat, endLon);
            try { com.buddyapps.habittracker.app.TelemetrySync.maybeSyncAsync(context); } catch (Exception ignored) { }
        } catch (Exception ignored) { }
    }

    private void clearWalk() {
        settings.putLong(TrackPrefs.KEY_WALK_START_TS, 0L);
        settings.putLong(TrackPrefs.KEY_WALK_LAST_TS, 0L);
        settings.put(TrackPrefs.KEY_WALK_LAST_LAT, "0");
        settings.put(TrackPrefs.KEY_WALK_LAST_LON, "0");
        settings.put(TrackPrefs.KEY_WALK_DIST_M, "0");
        settings.put(TrackPrefs.KEY_WALK_HOME_DIST_M, "0");
        settings.put(TrackPrefs.KEY_WALK_DAY, "");
        settings.put(TrackPrefs.KEY_WALK_LABEL, "");
        settings.put(TrackPrefs.KEY_WALK_START_LAT, "0");
        settings.put(TrackPrefs.KEY_WALK_START_LON, "0");
        settings.put(TrackPrefs.KEY_WALK_END_LAT, "0");
        settings.put(TrackPrefs.KEY_WALK_END_LON, "0");
    }

    private boolean isNearHomeArea(double lat, double lon) {
        if (settings.getBool(TrackPrefs.KEY_HOME_SET, false)) {
            double hLat = parseD(settings.get(TrackPrefs.KEY_HOME_LAT, "0"));
            double hLon = parseD(settings.get(TrackPrefs.KEY_HOME_LON, "0"));
            if (hLat != 0d || hLon != 0d) {
                float[] d = new float[1];
                Location.distanceBetween(hLat, hLon, lat, lon, d);
                if (d[0] <= HOME_AREA_M) return true;
            }
        }
        // Fallback: latest known sample near here named "Umoja".
        try {
            for (LocationDao.Sample s : locationDao.lastN(10)) {
                if (s.placeName != null && s.placeName.toLowerCase().contains("umoja")) {
                    float[] d = new float[1];
                    Location.distanceBetween(s.lat, s.lon, lat, lon, d);
                    if (d[0] <= HOME_AREA_M) return true;
                }
            }
        } catch (Exception ignored) { }
        return false;
    }

    private float homeDistance(double lat, double lon) {
        if (!settings.getBool(TrackPrefs.KEY_HOME_SET, false)) return 0f;
        double hLat = parseD(settings.get(TrackPrefs.KEY_HOME_LAT, "0"));
        double hLon = parseD(settings.get(TrackPrefs.KEY_HOME_LON, "0"));
        if (hLat == 0d && hLon == 0d) return 0f;
        float[] d = new float[1];
        Location.distanceBetween(hLat, hLon, lat, lon, d);
        return d[0];
    }

    private String homeLabel() {
        try {
            for (LocationDao.Sample s : locationDao.lastN(50)) {
                if (s.placeName != null && s.placeName.toLowerCase().contains("umoja")
                        && isNearHomeArea(s.lat, s.lon)) {
                    String n = s.placeName.trim();
                    int sep = n.indexOf(" \u00B7 ");
                    if (sep > 0) n = n.substring(0, sep).trim();
                    if (n.length() > 0) return n;
                }
            }
        } catch (Exception ignored) { }
        return "Home";
    }

    private void onArrival(long now, double lat, double lon, boolean wasVehicle) {
        try {
            long lastArrival = settings.getLong(TrackPrefs.KEY_TRIP_LAST_ARRIVAL_TS, 0L);
            if (now - lastArrival < ARRIVAL_DEBOUNCE_MS) return;

            LocationDao.Sample prev = locationDao.latest();
            long vehicleTs = settings.getLong(TrackPrefs.KEY_TRIP_VEHICLE_TS, 0L);
            float tripDist = settingsFloat(TrackPrefs.KEY_TRIP_VEHICLE_DIST);
            boolean realTrip = wasVehicle && vehicleTs > 0
                    && (now - vehicleTs >= MIN_TRIP_MS || tripDist >= MIN_TRIP_DIST_M);

            // Already recorded this rest stop recently? Don't duplicate.
            if (prev != null && now - prev.ts < 2L * 60L * 60L * 1000L) {
                float[] d = new float[1];
                Location.distanceBetween(prev.lat, prev.lon, lat, lon, d);
                if (d[0] <= 150f) {
                    settings.putLong(TrackPrefs.KEY_TRIP_LAST_ARRIVAL_TS, now);
                    settings.putBool(TrackPrefs.KEY_TRIP_WAS_VEHICLE, false);
                    settings.put(TrackPrefs.KEY_TRIP_STATE, STATE_STILL);
                    return;
                }
            }

            settings.putLong(TrackPrefs.KEY_TRIP_LAST_ARRIVAL_TS, now);
            settings.putBool(TrackPrefs.KEY_TRIP_WAS_VEHICLE, false);
            settings.put(TrackPrefs.KEY_TRIP_STATE, STATE_STILL);
            settings.putInt(TrackPrefs.KEY_TRIP_FAST_STREAK, 0);

            if (isHome(settings, lat, lon)) {
                long id = locationDao.insertNew(now, lat, lon, 0f);
                if (id > 0) locationDao.updateReason(id, "Home", false);
                tracker.resolvePendingNamesAsync();
                return;
            }
            if (!realTrip) return; // plain rest without a vehicle trip: no prompt spam

            long id = locationDao.insertNew(now, lat, lon, 0f);
            if (id > 0) {
                tracker.resolvePendingNamesAsync();
                Notifier.notifyArrival(context);
                schedulePublish(id);
            }
        } catch (Exception ignored) { }
    }

    // --- home helpers (used by the Places UI) ---

    public static boolean isHome(SettingsDao s, double lat, double lon) {
        if (s == null || !s.getBool(TrackPrefs.KEY_HOME_SET, false)) return false;
        double hLat = parseD(s.get(TrackPrefs.KEY_HOME_LAT, "0"));
        double hLon = parseD(s.get(TrackPrefs.KEY_HOME_LON, "0"));
        if (hLat == 0d && hLon == 0d) return false;
        float[] d = new float[1];
        Location.distanceBetween(hLat, hLon, lat, lon, d);
        return d[0] <= HOME_RADIUS_M;
    }

    public static void setHome(SettingsDao s, double lat, double lon) {
        s.put(TrackPrefs.KEY_HOME_LAT, String.valueOf(lat));
        s.put(TrackPrefs.KEY_HOME_LON, String.valueOf(lon));
        s.putBool(TrackPrefs.KEY_HOME_SET, true);
    }

    public static void clearHome(SettingsDao s) {
        s.putBool(TrackPrefs.KEY_HOME_SET, false);
    }

    private double settingsLat(String key) { return settingsD(key); }
    private double settingsLon(String key) { return settingsD(key); }
    private double settingsD(String key) { return parseD(settings.get(key, "0")); }
    private float settingsFloat(String key) {
        try { return Float.parseFloat(settings.get(key, "0")); } catch (Exception e) { return 0f; }
    }
    private static double parseD(String v) {
        try { return Double.parseDouble(v); } catch (Exception e) { return 0d; }
    }
}
