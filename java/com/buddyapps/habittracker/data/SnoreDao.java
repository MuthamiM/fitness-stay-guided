package com.buddyapps.habittracker.data;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.core.Db;

public class SnoreDao {
    private final Db db;

    public SnoreDao(Db db) { this.db = db; }

    public void insertEvent(String day, long ts, int events) {
        insertEvent(day, ts, events, 0d, 0d);
    }

    /** events: count in this batch; loudDb/peakDb: approximate dB level (0 = unknown). */
    public void insertEvent(String day, long ts, int events, double loudDb, double peakDb) {
        if (!DateUtils.isValidDay(day) || events <= 0) return;
        try {
            ContentValues cv = new ContentValues();
            cv.put("day", day);
            cv.put("ts", ts);
            cv.put("events", events);
            cv.put("loud_db", Math.max(0d, loudDb));
            cv.put("peak_db", Math.max(0d, peakDb));
            db.getWritableDatabase().insert("snore_events", null, cv);
        } catch (Exception ignored) { }
    }

    public int countForDay(String day) {
        if (!DateUtils.isValidDay(day)) return 0;
        Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT SUM(events) FROM snore_events WHERE day=?", new String[] { day });
        try {
            if (c.moveToFirst() && !c.isNull(0)) return c.getInt(0);
            return 0;
        } finally {
            c.close();
        }
    }

    /** Loudest snore sample for the day (approximate dB), 0 when none recorded. */
    public double maxLoudForDay(String day) {
        if (!DateUtils.isValidDay(day)) return 0d;
        Cursor c = null;
        try {
            c = db.getReadableDatabase().rawQuery(
                    "SELECT MAX(loud_db) FROM snore_events WHERE day=?", new String[] { day });
            if (c.moveToFirst() && !c.isNull(0)) return c.getDouble(0);
        } catch (Exception ignored) {
        } finally {
            if (c != null) try { c.close(); } catch (Exception ignored) { }
        }
        return 0d;
    }

    /** Average snore loudness for the day, weighted by events. */
    public double avgLoudForDay(String day) {
        if (!DateUtils.isValidDay(day)) return 0d;
        Cursor c = null;
        try {
            c = db.getReadableDatabase().rawQuery(
                    "SELECT SUM(loud_db * events) / SUM(events) FROM snore_events WHERE day=? AND loud_db > 0",
                    new String[] { day });
            if (c.moveToFirst() && !c.isNull(0)) return c.getDouble(0);
        } catch (Exception ignored) {
        } finally {
            if (c != null) try { c.close(); } catch (Exception ignored) { }
        }
        return 0d;
    }
}
