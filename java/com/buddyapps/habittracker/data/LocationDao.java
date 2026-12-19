package com.buddyapps.habittracker.data;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.buddyapps.habittracker.core.Db;

import java.util.ArrayList;
import java.util.List;

public class LocationDao {
    public static class Sample {
        public long id;
        public long ts;
        public double lat;
        public double lon;
        public float accuracy;
        public String placeName = "";
        public String placeAddress = "";
        public boolean placePending;
        public String reason = "";
        public boolean reasonPending;
    }

    private final Db db;

    public LocationDao(Db db) { this.db = db; }

    public long insert(long ts, double lat, double lon, float accuracy, String placeName, boolean pending) {
        ContentValues cv = new ContentValues();
        cv.put("ts", ts);
        cv.put("lat", lat);
        cv.put("lon", lon);
        cv.put("accuracy", accuracy);
        cv.put("place_name", placeName == null ? "" : placeName);
        cv.put("place_address", "");
        cv.put("place_pending", pending ? 1 : 0);
        cv.put("reason", "");
        cv.put("reason_pending", 0);
        return db.getWritableDatabase().insert("locations", null, cv);
    }

    /** New stored location: reason is unknown, so prompt is pending. */
    public long insertNew(long ts, double lat, double lon, float accuracy) {
        ContentValues cv = new ContentValues();
        cv.put("ts", ts);
        cv.put("lat", lat);
        cv.put("lon", lon);
        cv.put("accuracy", accuracy);
        cv.put("place_name", "");
        cv.put("place_address", "");
        cv.put("place_pending", 1);
        cv.put("reason", "");
        cv.put("reason_pending", 1);
        return db.getWritableDatabase().insert("locations", null, cv);
    }

    public void insert(long ts, double lat, double lon, float accuracy) {
        insert(ts, lat, lon, accuracy, "", true);
    }

    public void updatePlace(long id, String placeName, boolean pending) {
        ContentValues cv = new ContentValues();
        cv.put("place_name", placeName == null ? "" : placeName);
        cv.put("place_pending", pending ? 1 : 0);
        db.getWritableDatabase().update("locations", cv, "id=?", new String[] { String.valueOf(id) });
    }

    public void updatePlace(long id, String placeName, String placeAddress, boolean pending) {
        ContentValues cv = new ContentValues();
        cv.put("place_name", placeName == null ? "" : placeName);
        cv.put("place_address", placeAddress == null ? "" : placeAddress);
        cv.put("place_pending", pending ? 1 : 0);
        db.getWritableDatabase().update("locations", cv, "id=?", new String[] { String.valueOf(id) });
    }

    public void updateAddress(long id, String placeAddress) {
        ContentValues cv = new ContentValues();
        cv.put("place_address", placeAddress == null ? "" : placeAddress);
        db.getWritableDatabase().update("locations", cv, "id=?", new String[] { String.valueOf(id) });
    }

    public void updateReason(long id, String reason, boolean pending) {
        ContentValues cv = new ContentValues();
        cv.put("reason", reason == null ? "" : reason.trim());
        cv.put("reason_pending", pending ? 1 : 0);
        db.getWritableDatabase().update("locations", cv, "id=?", new String[] { String.valueOf(id) });
    }

    public void markReasonPending(long id, boolean pending) {
        ContentValues cv = new ContentValues();
        cv.put("reason_pending", pending ? 1 : 0);
        db.getWritableDatabase().update("locations", cv, "id=?", new String[] { String.valueOf(id) });
    }

    public List<Sample> pendingReasons(int limit) {
        ArrayList<Sample> out = new ArrayList<Sample>();
        Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT id,ts,lat,lon,accuracy,place_name,place_pending,reason,reason_pending,place_address FROM locations WHERE reason_pending=1 ORDER BY ts DESC, id DESC LIMIT ?",
                new String[] { String.valueOf(limit) });
        try {
            while (c.moveToNext()) out.add(read(c));
        } finally {
            c.close();
        }
        return out;
    }

    public List<Sample> between(long fromTs, long toTs, int limit) {
        ArrayList<Sample> out = new ArrayList<Sample>();
        Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT id,ts,lat,lon,accuracy,place_name,place_pending,reason,reason_pending,place_address FROM locations WHERE ts>=? AND ts<=? ORDER BY ts DESC, id DESC LIMIT ?",
                new String[] { String.valueOf(fromTs), String.valueOf(toTs), String.valueOf(limit) });
        try {
            while (c.moveToNext()) out.add(read(c));
        } finally {
            c.close();
        }
        return out;
    }

    public Sample getById(long id) {
        Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT id,ts,lat,lon,accuracy,place_name,place_pending,reason,reason_pending,place_address FROM locations WHERE id=? LIMIT 1",
                new String[] { String.valueOf(id) });
        try {
            if (c.moveToFirst()) return read(c);
            return null;
        } finally {
            c.close();
        }
    }

    public Sample latest() {
        Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT id,ts,lat,lon,accuracy,place_name,place_pending,reason,reason_pending,place_address FROM locations ORDER BY ts DESC, id DESC LIMIT 1", null);
        try {
            if (c.moveToFirst()) return read(c);
            return null;
        } finally {
            c.close();
        }
    }

    public List<Sample> lastN(int n) {
        ArrayList<Sample> out = new ArrayList<Sample>();
        Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT id,ts,lat,lon,accuracy,place_name,place_pending,reason,reason_pending,place_address FROM locations ORDER BY ts DESC, id DESC LIMIT ?",
                new String[] { String.valueOf(n) });
        try {
            while (c.moveToNext()) out.add(read(c));
        } finally {
            c.close();
        }
        return out;
    }

    public List<Sample> since(long sinceTs, int limit) {
        ArrayList<Sample> out = new ArrayList<Sample>();
        Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT id,ts,lat,lon,accuracy,place_name,place_pending,reason,reason_pending,place_address FROM locations WHERE ts>=? ORDER BY ts DESC, id DESC LIMIT ?",
                new String[] { String.valueOf(sinceTs), String.valueOf(limit) });
        try {
            while (c.moveToNext()) out.add(read(c));
        } finally {
            c.close();
        }
        return out;
    }

    public List<Sample> pendingNames(int limit) {
        ArrayList<Sample> out = new ArrayList<Sample>();
        Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT id,ts,lat,lon,accuracy,place_name,place_pending,reason,reason_pending,place_address FROM locations WHERE place_pending=1 OR place_name='' ORDER BY ts DESC LIMIT ?",
                new String[] { String.valueOf(limit) });
        try {
            while (c.moveToNext()) out.add(read(c));
        } finally {
            c.close();
        }
        return out;
    }

    private Sample read(Cursor c) {
        Sample s = new Sample();
        s.id = c.getLong(0);
        s.ts = c.getLong(1);
        s.lat = c.getDouble(2);
        s.lon = c.getDouble(3);
        s.accuracy = c.getFloat(4);
        s.placeName = c.getString(5);
        if (s.placeName == null) s.placeName = "";
        s.placePending = c.getInt(6) != 0;
        if (c.getColumnCount() > 7) {
            s.reason = c.getString(7);
            if (s.reason == null) s.reason = "";
            s.reasonPending = c.getInt(8) != 0;
        }
        int addrIdx = -1;
        try { addrIdx = c.getColumnIndex("place_address"); } catch (Exception ignored) { }
        if (addrIdx >= 0 && !c.isNull(addrIdx)) {
            s.placeAddress = c.getString(addrIdx);
            if (s.placeAddress == null) s.placeAddress = "";
        }
        return s;
    }
}
