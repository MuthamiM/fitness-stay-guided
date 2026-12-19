package com.buddyapps.habittracker.app;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import com.buddyapps.habittracker.core.Db;
import com.buddyapps.habittracker.data.LocationDao;
import com.buddyapps.habittracker.data.SettingsDao;
import com.buddyapps.habittracker.data.SleepDao;
import com.buddyapps.habittracker.data.SleepMoveDao;
import com.buddyapps.habittracker.data.SnoreDao;
import com.buddyapps.habittracker.data.WalksDao;
import com.buddyapps.habittracker.features.location.LocationTracker;
import com.buddyapps.habittracker.features.sleep.SleepRecord;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Optional admin-console sync: uploads this phone's sleep logs (snore loudness,
 * body movements, sleep place) and walk logs (duration, distance, distance from
 * home, precise location name) to the community/admin server at /sync.
 *
 * Nothing is uploaded until an admin server address is configured in
 * Profile -> Admin console. The device id, IP and model are stored on that
 * server so the admin console can list users/devices and their IP location.
 */
public final class TelemetrySync {
    public static final String KEY_SERVER = "sync_server";
    public static final String KEY_AUTO = "sync_auto";
    public static final String KEY_LAST_TS = "sync_last_ts";
    public static final String KEY_LAST_STATUS = "sync_last_status";
    public static final String KEY_DEVICE_ID = "sync_device_id";
    private static final long MIN_INTERVAL_MS = 5L * 60L * 1000L;

    private static volatile boolean running = false;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public interface Cb {
        void onDone(boolean ok, String message);
    }

    public static class Status {
        public boolean ok;
        public String message = "";
        public int sleepCount;
        public int walkCount;
    }

    private TelemetrySync() { }

    /** Configured admin/community server base URL, or "" when not set. */
    public static String server(Context ctx) {
        try {
            SettingsDao s = new SettingsDao(Db.get(ctx));
            String url = CommunityClient.base(cleanInput(s.get(KEY_SERVER, "")));
            if (url.length() == 0) {
                String comm = CommunityClient.base(s.get("comm_server", ""));
                if (comm.length() > 0 && !isLocalHost(comm)) url = comm;
            }
            return url;
        } catch (Exception e) {
            return "";
        }
    }

    public static String cleanInput(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.length() == 0) return "";
        s = CommunityClient.base(s);
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        if (s.endsWith("/admin")) s = s.substring(0, s.length() - 6);
        return s;
    }

    private static boolean isLocalHost(String url) {
        try {
            String h = new java.net.URI(url).getHost();
            return h != null && (h.equals("127.0.0.1") || h.equals("::1") || h.equalsIgnoreCase("localhost"));
        } catch (Exception e) {
            return false;
        }
    }

    public static void setServer(Context ctx, String raw) {
        SettingsDao s = new SettingsDao(Db.get(ctx));
        s.put(KEY_SERVER, cleanInput(raw));
    }

    public static boolean isAuto(Context ctx) {
        return new SettingsDao(Db.get(ctx)).getBool(KEY_AUTO, true);
    }

    public static void setAuto(Context ctx, boolean on) {
        new SettingsDao(Db.get(ctx)).putBool(KEY_AUTO, on);
    }

    public static String deviceId(Context ctx) {
        SettingsDao s = new SettingsDao(Db.get(ctx));
        String id = s.get(KEY_DEVICE_ID, "");
        if (id == null || id.trim().length() < 6) {
            id = "and-" + UUID.randomUUID().toString();
            s.put(KEY_DEVICE_ID, id);
        }
        return id;
    }

    /** Called from the tracking service tick and when a walk is saved. */
    public static void maybeSyncAsync(Context ctx) {
        if (ctx == null) return;
        try {
            final Context app = ctx.getApplicationContext();
            SettingsDao s = new SettingsDao(Db.get(app));
            if (!s.getBool(KEY_AUTO, true)) return;
            if (server(app).length() == 0) return;
            long last = s.getLong(KEY_LAST_TS, 0L);
            if (System.currentTimeMillis() - last < MIN_INTERVAL_MS) return;
            syncAsync(app, false, null);
        } catch (Exception ignored) { }
    }

    public static void syncAsync(Context ctx, boolean manual, final Cb cb) {
        if (ctx == null) return;
        final Context app = ctx.getApplicationContext();
        if (running) {
            if (cb != null) MAIN.post(new Runnable() {
                @Override public void run() { cb.onDone(false, "Sync is already running."); }
            });
            return;
        }
        running = true;
        new Thread(new Runnable() {
            @Override public void run() {
                Status st;
                try {
                    st = syncNow(app, manual);
                } catch (Exception e) {
                    st = new Status();
                    st.ok = false;
                    st.message = e.getMessage() != null ? e.getMessage() : "Sync failed.";
                    try {
                        SettingsDao s = new SettingsDao(Db.get(app));
                        s.putLong(KEY_LAST_TS, System.currentTimeMillis());
                        s.put(KEY_LAST_STATUS, "Failed: " + st.message);
                    } catch (Exception ignored) { }
                } finally {
                    running = false;
                }
                final Status fs = st;
                if (cb != null) MAIN.post(new Runnable() {
                    @Override public void run() { cb.onDone(fs.ok, fs.message); }
                });
            }
        }, "telemetry-sync").start();
    }

    /** Blocking sync; call from a background thread. */
    public static Status syncNow(Context ctx, boolean manual) {
        Status st = new Status();
        Db db = Db.get(ctx);
        SettingsDao settings = new SettingsDao(db);
        String base = server(ctx);
        if (base.length() == 0) {
            st.ok = false;
            st.message = "Set the admin server address first.";
            return st;
        }
        try {
            // 1) Resolve precise place names for walks that don't have them yet.
            LocationDao locationDao = new LocationDao(db);
            WalksDao walksDao = new WalksDao(db);
            resolveWalkPlaces(ctx, db, walksDao, locationDao);
            String home = homePlace(db);

            // 2) Build payload.
            JSONObject body = new JSONObject();
            body.put("device_id", deviceId(ctx));
            body.put("name", settings.get("profile_name", ""));
            body.put("model", Build.MODEL == null ? "" : Build.MODEL);
            body.put("manufacturer", Build.MANUFACTURER == null ? "" : Build.MANUFACTURER);
            body.put("android", Build.VERSION.RELEASE == null ? "" : Build.VERSION.RELEASE);
            body.put("app_version", versionName(ctx));
            body.put("home_place", home);
            String commServer = CommunityClient.base(settings.get("comm_server", ""));
            String token = settings.get("comm_token", "");
            if (token != null && token.length() > 0 && base.equals(commServer)) {
                body.put("token", token);
            }

            SleepDao sleepDao = new SleepDao(db);
            SnoreDao snoreDao = new SnoreDao(db);
            SleepMoveDao moveDao = new SleepMoveDao(db);
            List<SleepRecord> sleeps = sleepDao.loadAll();
            JSONArray sleepArr = new JSONArray();
            int sleepStart = Math.max(0, sleeps.size() - 400);
            for (int i = sleepStart; i < sleeps.size(); i++) {
                SleepRecord r = sleeps.get(i);
                SleepPlace sp = sleepPlace(db, r, home);
                JSONObject o = new JSONObject();
                o.put("day", r.date);
                o.put("bed", r.bedMinutes);
                o.put("wake", r.wakeMinutes);
                o.put("minutes", r.durationMinutes);
                o.put("source", r.source);
                int snoreCount = snoreDao.countForDay(r.date);
                if (snoreCount <= 0) snoreCount = r.snoreCount;
                o.put("snore_count", snoreCount);
                o.put("snore_max_db", round(snoreDao.maxLoudForDay(r.date), 2));
                o.put("snore_avg_db", round(snoreDao.avgLoudForDay(r.date), 2));
                o.put("body_moves", moveDao.countForDay(r.date));
                o.put("body_move_max", round(moveDao.maxMagnitudeForDay(r.date), 3));
                o.put("place_name", sp.name);
                o.put("place_address", sp.address);
                o.put("lat", sp.lat);
                o.put("lon", sp.lon);
                sleepArr.put(o);
            }
            body.put("sleep", sleepArr);

            List<WalksDao.Walk> walks = walksDao.all();
            JSONArray walkArr = new JSONArray();
            int walkStart = Math.max(0, walks.size() - 500);
            for (int i = walkStart; i < walks.size(); i++) {
                WalksDao.Walk w = walks.get(i);
                JSONObject o = new JSONObject();
                o.put("day", w.day);
                o.put("start_ts", w.startTs);
                o.put("end_ts", w.endTs);
                o.put("duration_min", w.durationMin());
                o.put("distance_m", round(w.distanceM, 1));
                o.put("home_dist_m", round(w.homeDistM, 1));
                o.put("label", w.label == null ? "" : w.label);
                String name = w.placeName == null ? "" : w.placeName.trim();
                String addr = w.placeAddress == null ? "" : w.placeAddress.trim();
                if (name.length() == 0 && w.label != null && w.label.trim().length() > 0) name = w.label.trim();
                o.put("place_name", name);
                o.put("place_address", addr);
                o.put("start_lat", w.startLat);
                o.put("start_lon", w.startLon);
                o.put("end_lat", w.endLat);
                o.put("end_lon", w.endLon);
                walkArr.put(o);
            }
            body.put("walks", walkArr);
            st.sleepCount = sleepArr.length();
            st.walkCount = walkArr.length();

            // 3) POST to /sync.
            HttpURLConnection conn = (HttpURLConnection) new URL(base + "/sync").openConnection();
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(30000);
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Accept", "application/json");
            conn.setDoOutput(true);
            byte[] payload = body.toString().getBytes("UTF-8");
            conn.setFixedLengthStreamingMode(payload.length);
            OutputStream os = conn.getOutputStream();
            os.write(payload);
            os.close();
            int code = conn.getResponseCode();
            InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();
            conn.disconnect();
            JSONObject resp;
            try {
                resp = new JSONObject(sb.toString());
            } catch (Exception e) {
                throw new Exception("Server error (" + code + ")");
            }
            if (resp.optBoolean("ok", false)) {
                st.ok = true;
                st.message = "Synced " + st.sleepCount + " sleep and " + st.walkCount + " walk logs.";
            } else {
                st.ok = false;
                st.message = resp.optString("message", "Sync was refused.");
            }
        } catch (Exception e) {
            st.ok = false;
            st.message = e.getMessage() != null ? e.getMessage() : "Could not reach the admin server.";
        }
        settings.putLong(KEY_LAST_TS, System.currentTimeMillis());
        settings.put(KEY_LAST_STATUS, (st.ok ? "" : "Failed: ") + st.message);
        return st;
    }

    private static double round(double v, int decimals) {
        double f = Math.pow(10, decimals);
        return Math.round(v * f) / f;
    }

    private static String versionName(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return pi.versionName == null ? "" : pi.versionName;
        } catch (Exception e) {
            return "";
        }
    }

    private static String cleanName(String name) {
        if (name == null) return "";
        String n = name.trim();
        int sep = n.indexOf(" \u00B7 ");
        if (sep > 0) n = n.substring(0, sep).trim();
        return n;
    }

    private static String shortFromAddress(String addr) {
        if (addr == null) return "";
        String a = addr.trim();
        int comma = a.indexOf(',');
        String first = comma > 0 ? a.substring(0, comma).trim() : a;
        if (first.length() == 0) first = a;
        return first.length() > 80 ? first.substring(0, 80) : first;
    }

    private static String homePlace(Db db) {
        try {
            LocationDao dao = new LocationDao(db);
            for (LocationDao.Sample s : dao.lastN(300)) {
                if (s.placeName != null && s.placeName.trim().length() > 0) {
                    String n = cleanName(s.placeName);
                    if (n.length() > 0) return n;
                }
            }
        } catch (Exception ignored) { }
        return "";
    }

    private static long parseDayStart(String day) {
        if (day == null || day.length() < 10) return 0L;
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            f.setLenient(false);
            Date d = f.parse(day.substring(0, 10));
            return d != null ? d.getTime() : 0L;
        } catch (Exception e) {
            return 0L;
        }
    }

    private static class SleepPlace {
        String name = "";
        String address = "";
        double lat = 0d;
        double lon = 0d;
    }

    /** Where the phone was around wake-up time, with the full street address when known. */
    private static SleepPlace sleepPlace(Db db, SleepRecord r, String home) {
        SleepPlace p = new SleepPlace();
        long dayStart = parseDayStart(r.date);
        if (dayStart <= 0L) {
            p.name = home == null ? "" : home;
            return p;
        }
        long wakeTs = dayStart + r.wakeMinutes * 60000L;
        long bedTs = dayStart + r.bedMinutes * 60000L;
        if (r.bedMinutes > r.wakeMinutes) bedTs -= 24L * 3600000L;
        long from = Math.min(bedTs, wakeTs) - 6L * 3600000L;
        long to = wakeTs + 3L * 3600000L;
        LocationDao.Sample withAddr = null;
        LocationDao.Sample withName = null;
        try {
            LocationDao dao = new LocationDao(db);
            List<LocationDao.Sample> samples = dao.between(from, to, 200);
            for (LocationDao.Sample s : samples) {
                boolean hasAddr = s.placeAddress != null && s.placeAddress.trim().length() > 0;
                boolean hasName = s.placeName != null && s.placeName.trim().length() > 0;
                if (hasAddr && withAddr == null) withAddr = s;
                if (hasName && withName == null) withName = s;
                if (withAddr != null) break;
            }
        } catch (Exception ignored) { }
        LocationDao.Sample chosen = withAddr != null ? withAddr : withName;
        if (chosen == null) {
            p.name = home == null ? "" : home;
            return p;
        }
        p.name = cleanName(chosen.placeName);
        p.address = chosen.placeAddress == null ? "" : chosen.placeAddress.trim();
        if (p.name.length() == 0 && p.address.length() > 0) p.name = shortFromAddress(p.address);
        if (p.name.length() == 0 && home != null) p.name = home;
        p.lat = chosen.lat;
        p.lon = chosen.lon;
        return p;
    }

    /** Fill in walk place names / precise addresses (max 3 reverse geocodes per sync). */
    private static void resolveWalkPlaces(Context ctx, Db db, WalksDao walksDao, LocationDao locationDao) {
        List<WalksDao.Walk> walks = walksDao.all();
        int geocodesLeft = 3;
        for (WalksDao.Walk w : walks) {
            String name = w.placeName == null ? "" : w.placeName.trim();
            String addr = w.placeAddress == null ? "" : w.placeAddress.trim();
            if (name.length() > 0 && addr.length() > 0) continue;
            boolean changed = false;
            double lat = (w.startLat != 0d || w.startLon != 0d) ? w.startLat : w.endLat;
            double lon = (w.startLat != 0d || w.startLon != 0d) ? w.startLon : w.endLon;

            LocationDao.Sample near = null;
            try {
                List<LocationDao.Sample> list = locationDao.between(
                        w.startTs - 30L * 60000L, w.endTs + 30L * 60000L, 30);
                for (LocationDao.Sample s : list) {
                    if (s.placeAddress != null && s.placeAddress.trim().length() > 0) { near = s; break; }
                    if (near == null && s.placeName != null && s.placeName.trim().length() > 0) near = s;
                }
            } catch (Exception ignored) { }

            if (addr.length() == 0 && near != null && near.placeAddress != null && near.placeAddress.trim().length() > 0) {
                addr = near.placeAddress.trim();
                changed = true;
            }
            if (name.length() == 0 && near != null && near.placeName != null && near.placeName.trim().length() > 0) {
                name = cleanName(near.placeName);
                if (name.length() > 0) changed = true;
            }
            if (addr.length() == 0 && geocodesLeft > 0 && (lat != 0d || lon != 0d)) {
                String resolved = LocationTracker.preciseAddress(ctx, lat, lon);
                geocodesLeft--;
                if (resolved != null && resolved.trim().length() > 0) {
                    addr = resolved.trim();
                    changed = true;
                }
            }
            if (name.length() == 0) {
                String lbl = w.label == null ? "" : w.label.trim();
                if (lbl.length() > 0 && !"Home".equalsIgnoreCase(lbl)) {
                    name = cleanName(lbl);
                } else if (addr.length() > 0) {
                    name = shortFromAddress(addr);
                } else if (lbl.length() > 0) {
                    name = lbl;
                }
                if (name.length() > 0) changed = true;
            }
            if (changed) walksDao.updatePlace(w.id, name, addr);
        }
    }
}
