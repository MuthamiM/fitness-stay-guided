package com.buddyapps.habittracker.data;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.buddyapps.habittracker.core.Db;
import com.buddyapps.habittracker.core.DateUtils;

/** Body-movement events detected from the accelerometer during sleep. */
public class SleepMoveDao {
    private final Db db;

    public SleepMoveDao(Db db) { this.db = db; }

    public void insert(String day, long ts, double magnitude) {
        if (!DateUtils.isValidDay(day)) return;
        try {
            ContentValues cv = new ContentValues();
            cv.put("day", day);
            cv.put("ts", ts);
            cv.put("magnitude", Math.max(0d, magnitude));
            db.getWritableDatabase().insert("sleep_moves", null, cv);
        } catch (Exception ignored) { }
    }

    public int countForDay(String day) {
        if (!DateUtils.isValidDay(day)) return 0;
        Cursor c = null;
        try {
            c = db.getReadableDatabase().rawQuery(
                    "SELECT COUNT(*) FROM sleep_moves WHERE day=?", new String[] { day });
            if (c.moveToFirst() && !c.isNull(0)) return c.getInt(0);
        } catch (Exception ignored) {
        } finally {
            if (c != null) try { c.close(); } catch (Exception ignored) { }
        }
        return 0;
    }

    public double maxMagnitudeForDay(String day) {
        if (!DateUtils.isValidDay(day)) return 0d;
        Cursor c = null;
        try {
            c = db.getReadableDatabase().rawQuery(
                    "SELECT MAX(magnitude) FROM sleep_moves WHERE day=?", new String[] { day });
            if (c.moveToFirst() && !c.isNull(0)) return c.getDouble(0);
        } catch (Exception ignored) {
        } finally {
            if (c != null) try { c.close(); } catch (Exception ignored) { }
        }
        return 0d;
    }
}
