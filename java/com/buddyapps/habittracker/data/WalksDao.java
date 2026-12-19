package com.buddyapps.habittracker.data;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.buddyapps.habittracker.core.Db;

import java.util.ArrayList;
import java.util.List;

/** Walks recorded near the saved home area (local only). */
public class WalksDao {
    public static class Walk {
        public long id;
        public String day;
        public long startTs;
        public long endTs;
        public double distanceM;
        public double homeDistM;
        public String label;
        public double startLat;
        public double startLon;
        public double endLat;
        public double endLon;
        public String placeName = "";
        public String placeAddress = "";

        public long durationMin() {
            long ms = Math.max(0L, endTs - startTs);
            return Math.max(1L, Math.round(ms / 60000d));
        }
    }

    private static final String COLS = "id, day, start_ts, end_ts, distance_m, home_dist_m, label, " +
            "start_lat, start_lon, end_lat, end_lon, place_name, place_address";

    private final Db db;

    public WalksDao(Db db) { this.db = db; }

    /** Adds a walk, merging into the day's existing row so repeat walks don't duplicate. */
    public synchronized void addOrMerge(String day, long startTs, long endTs, double distanceM, double homeDistM, String label) {
        addOrMerge(day, startTs, endTs, distanceM, homeDistM, label, 0d, 0d, 0d, 0d);
    }

    public synchronized void addOrMerge(String day, long startTs, long endTs, double distanceM, double homeDistM,
                                        String label, double startLat, double startLon, double endLat, double endLon) {
        if (day == null || day.length() == 0) return;
        if (endTs <= startTs) endTs = startTs + 1000L;
        double dist = Math.max(0d, distanceM);
        double home = Math.max(0d, homeDistM);
        String lbl = label == null ? "" : label.trim();
        SQLiteDatabase w = db.getWritableDatabase();
        Walk existing = latestForDay(day);
        // Only merge when the new session is contiguous with the latest row (same walk);
        // separate walks on the same day stay separate with their own duration.
        boolean contiguous = existing != null
                && startTs <= existing.endTs + 120000L
                && startTs >= existing.startTs - 60000L;
        try {
            if (contiguous) {
                ContentValues cv = new ContentValues();
                cv.put("start_ts", Math.min(existing.startTs, startTs));
                cv.put("end_ts", Math.max(existing.endTs, endTs));
                cv.put("distance_m", existing.distanceM + dist);
                cv.put("home_dist_m", Math.max(existing.homeDistM, home));
                if (lbl.length() > 0) cv.put("label", lbl);
                if ((existing.startLat == 0d && existing.startLon == 0d) && (startLat != 0d || startLon != 0d)) {
                    cv.put("start_lat", startLat);
                    cv.put("start_lon", startLon);
                }
                if (endLat != 0d || endLon != 0d) {
                    cv.put("end_lat", endLat);
                    cv.put("end_lon", endLon);
                }
                w.update("walks", cv, "id=?", new String[] { String.valueOf(existing.id) });
                return;
            }
            ContentValues cv = new ContentValues();
            cv.put("day", day);
            cv.put("start_ts", startTs);
            cv.put("end_ts", endTs);
            cv.put("distance_m", dist);
            cv.put("home_dist_m", home);
            cv.put("label", lbl);
            cv.put("start_lat", startLat);
            cv.put("start_lon", startLon);
            cv.put("end_lat", endLat);
            cv.put("end_lon", endLon);
            w.insert("walks", null, cv);
        } catch (Exception ignored) { }
    }

    public List<Walk> all() {
        List<Walk> out = new ArrayList<Walk>();
        Cursor c = null;
        try {
            c = db.getReadableDatabase().rawQuery("SELECT " + COLS + " FROM walks ORDER BY start_ts ASC, id ASC", null);
            while (c.moveToNext()) out.add(row(c));
        } catch (Exception ignored) {
        } finally {
            if (c != null) try { c.close(); } catch (Exception ignored) { }
        }
        return out;
    }

    public void updatePlace(long id, String placeName, String placeAddress) {
        try {
            ContentValues cv = new ContentValues();
            cv.put("place_name", placeName == null ? "" : placeName.trim());
            cv.put("place_address", placeAddress == null ? "" : placeAddress.trim());
            db.getWritableDatabase().update("walks", cv, "id=?", new String[] { String.valueOf(id) });
        } catch (Exception ignored) { }
    }

    public List<Walk> forDay(String day) {
        List<Walk> out = new ArrayList<Walk>();
        if (day == null || day.length() == 0) return out;
        Cursor c = null;
        try {
            c = db.getReadableDatabase().rawQuery(
                    "SELECT " + COLS + " FROM walks WHERE day=? ORDER BY start_ts ASC",
                    new String[] { day });
            while (c.moveToNext()) out.add(row(c));
        } catch (Exception ignored) {
        } finally {
            if (c != null) try { c.close(); } catch (Exception ignored) { }
        }
        return out;
    }

    public Walk latestForDay(String day) {
        Walk w = null;
        if (day == null || day.length() == 0) return null;
        Cursor c = null;
        try {
            c = db.getReadableDatabase().rawQuery(
                    "SELECT " + COLS + " FROM walks WHERE day=? ORDER BY start_ts DESC LIMIT 1",
                    new String[] { day });
            if (c.moveToFirst()) w = row(c);
        } catch (Exception ignored) {
        } finally {
            if (c != null) try { c.close(); } catch (Exception ignored) { }
        }
        return w;
    }

    public Walk latest() {
        Walk w = null;
        Cursor c = null;
        try {
            c = db.getReadableDatabase().rawQuery("SELECT " + COLS + " FROM walks ORDER BY start_ts DESC LIMIT 1", null);
            if (c.moveToFirst()) w = row(c);
        } catch (Exception ignored) {
        } finally {
            if (c != null) try { c.close(); } catch (Exception ignored) { }
        }
        return w;
    }

    public double sumDistanceDay(String day) {
        if (day == null || day.length() == 0) return 0d;
        Cursor c = null;
        try {
            c = db.getReadableDatabase().rawQuery(
                    "SELECT SUM(distance_m) FROM walks WHERE day=?", new String[] { day });
            if (c.moveToFirst() && !c.isNull(0)) return c.getDouble(0);
        } catch (Exception ignored) {
        } finally {
            if (c != null) try { c.close(); } catch (Exception ignored) { }
        }
        return 0d;
    }

    private Walk row(Cursor c) {
        Walk w = new Walk();
        w.id = c.getLong(0);
        w.day = c.getString(1);
        w.startTs = c.getLong(2);
        w.endTs = c.getLong(3);
        w.distanceM = c.getDouble(4);
        w.homeDistM = c.getDouble(5);
        w.label = c.getString(6) == null ? "" : c.getString(6);
        w.startLat = c.getColumnCount() > 7 ? c.getDouble(7) : 0d;
        w.startLon = c.getColumnCount() > 8 ? c.getDouble(8) : 0d;
        w.endLat = c.getColumnCount() > 9 ? c.getDouble(9) : 0d;
        w.endLon = c.getColumnCount() > 10 ? c.getDouble(10) : 0d;
        w.placeName = c.getColumnCount() > 11 && c.getString(11) != null ? c.getString(11) : "";
        w.placeAddress = c.getColumnCount() > 12 && c.getString(12) != null ? c.getString(12) : "";
        return w;
    }
}
