package com.buddyapps.habittracker.data;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.buddyapps.habittracker.core.Db;
import com.buddyapps.habittracker.features.sleep.SleepRecord;

import java.util.ArrayList;
import java.util.List;

/** DAO for sleep records. */
public class SleepDao {
    private final Db db;

    public SleepDao(Db db) {
        this.db = db;
    }

    public List<SleepRecord> loadAll() {
        List<SleepRecord> out = new ArrayList<SleepRecord>();
        SQLiteDatabase r = db.getReadableDatabase();
        Cursor c = r.rawQuery("SELECT day, bed, wake, minutes, source, snore_count FROM sleep ORDER BY day ASC", null);
        try {
            while (c.moveToNext()) {
                out.add(row(c));
            }
        } finally {
            c.close();
        }
        return out;
    }

    public void upsert(SleepRecord record) {
        SQLiteDatabase w = db.getWritableDatabase();
        ContentValues cv = values(record);
        w.insertWithOnConflict("sleep", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    /** Insert only if no row exists for the day. Returns true if inserted. */
    public boolean insertIfAbsent(SleepRecord record) {
        SQLiteDatabase w = db.getWritableDatabase();
        ContentValues cv = values(record);
        long id = w.insertWithOnConflict("sleep", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
        return id != -1L;
    }

    public SleepRecord getByDay(String day) {
        SQLiteDatabase r = db.getReadableDatabase();
        Cursor c = r.rawQuery("SELECT day, bed, wake, minutes, source, snore_count FROM sleep WHERE day=? LIMIT 1", new String[] { day });
        try {
            if (c.moveToFirst()) return row(c);
            return null;
        } finally {
            c.close();
        }
    }

    public SleepRecord latest() {
        SQLiteDatabase r = db.getReadableDatabase();
        Cursor c = r.rawQuery("SELECT day, bed, wake, minutes, source, snore_count FROM sleep ORDER BY day DESC LIMIT 1", null);
        try {
            if (c.moveToFirst()) {
                return row(c);
            }
            return null;
        } finally {
            c.close();
        }
    }

    public List<SleepRecord> lastN(int n) {
        List<SleepRecord> out = new ArrayList<SleepRecord>();
        SQLiteDatabase r = db.getReadableDatabase();
        Cursor c = r.rawQuery("SELECT day, bed, wake, minutes, source, snore_count FROM sleep ORDER BY day DESC LIMIT ?", new String[] { String.valueOf(n) });
        try {
            while (c.moveToNext()) {
                out.add(row(c));
            }
        } finally {
            c.close();
        }
        // reverse to ascending
        java.util.Collections.reverse(out);
        return out;
    }

    public void updateSnoreCount(String day, int snoreCount) {
        if (day == null) return;
        SQLiteDatabase w = db.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("snore_count", Math.max(0, snoreCount));
        w.update("sleep", cv, "day=?", new String[] { day });
    }

    /** Inclusive day range, oldest first. */
    public List<SleepRecord> betweenDays(String fromDay, String toDay) {
        List<SleepRecord> out = new ArrayList<SleepRecord>();
        SQLiteDatabase r = db.getReadableDatabase();
        Cursor c = r.rawQuery(
                "SELECT day, bed, wake, minutes, source, snore_count FROM sleep WHERE day>=? AND day<=? ORDER BY day ASC",
                new String[] { fromDay, toDay });
        try {
            while (c.moveToNext()) out.add(row(c));
        } finally {
            c.close();
        }
        return out;
    }

    /**
     * Inclusive day range filtered by time-of-day window.
     * Midnight handling: if startMin <= endMin the window is same-day [start,end].
     * If startMin > endMin the window crosses midnight (e.g. 22:00-08:00) and a record
     * matches when its bed OR wake falls inside either side of midnight.
     * When useTime is false this behaves like betweenDays.
     */
    public List<SleepRecord> betweenDaysFiltered(String fromDay, String toDay, int startMin, int endMin, boolean useTime) {
        List<SleepRecord> base = betweenDays(fromDay, toDay);
        if (!useTime) return base;
        List<SleepRecord> out = new ArrayList<SleepRecord>();
        for (SleepRecord r : base) {
            if (matchesTimeWindow(r, startMin, endMin)) out.add(r);
        }
        return out;
    }

    private boolean matchesTimeWindow(SleepRecord r, int startMin, int endMin) {
        if (startMin <= endMin) {
            return inRange(r.bedMinutes, startMin, endMin) || inRange(r.wakeMinutes, startMin, endMin);
        }
        // crosses midnight: valid if in [start, 24h) OR [0, end]
        return inRangeWrap(r.bedMinutes, startMin, endMin) || inRangeWrap(r.wakeMinutes, startMin, endMin);
    }

    private boolean inRange(int v, int a, int b) { return v >= a && v <= b; }
    private boolean inRangeWrap(int v, int start, int end) { return v >= start || v <= end; }

    private ContentValues values(SleepRecord record) {
        ContentValues cv = new ContentValues();
        cv.put("day", record.date);
        cv.put("bed", record.bedMinutes);
        cv.put("wake", record.wakeMinutes);
        cv.put("minutes", record.durationMinutes);
        cv.put("source", record.source);
        cv.put("snore_count", record.snoreCount);
        return cv;
    }

    private SleepRecord row(Cursor c) {
        return new SleepRecord(c.getString(0), c.getInt(1), c.getInt(2), c.getInt(3), c.getInt(4), c.getInt(5));
    }
}
