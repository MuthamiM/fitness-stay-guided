package com.buddyapps.habittracker.data;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.buddyapps.habittracker.core.Db;

import java.util.HashMap;
import java.util.Map;

/** Progress persistence (per habit/day). */
public class ProgressDao {
    private final Db db;

    public ProgressDao(Db db) {
        this.db = db;
    }

    public Map<String, Integer> loadForHabit(long habitId) {
        Map<String, Integer> out = new HashMap<String, Integer>();
        SQLiteDatabase r = db.getReadableDatabase();
        Cursor c = r.rawQuery("SELECT day, count FROM progress WHERE habit_id=? ORDER BY day ASC",
                new String[] { String.valueOf(habitId) });
        try {
            while (c.moveToNext()) {
                String day = c.getString(0);
                int count = c.getInt(1);
                if (day != null && count > 0) {
                    out.put(day, Integer.valueOf(count));
                }
            }
        } finally {
            c.close();
        }
        return out;
    }

    public void upsert(long habitId, String day, int count) {
        SQLiteDatabase w = db.getWritableDatabase();
        if (count <= 0) {
            w.delete("progress", "habit_id=? AND day=?", new String[] { String.valueOf(habitId), day });
            return;
        }
        ContentValues cv = new ContentValues();
        cv.put("habit_id", habitId);
        cv.put("day", day);
        cv.put("count", count);
        w.insertWithOnConflict("progress", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public int countDoneSince(long habitId, int target, String sinceDay) {
        SQLiteDatabase r = db.getReadableDatabase();
        Cursor c = r.rawQuery(
                "SELECT COUNT(*) FROM progress WHERE habit_id=? AND day>=? AND count>=?",
                new String[] { String.valueOf(habitId), sinceDay, String.valueOf(target) });
        try {
            if (c.moveToFirst()) return c.getInt(0);
            return 0;
        } finally {
            c.close();
        }
    }

    public int totalDone(long habitId, int target) {
        SQLiteDatabase r = db.getReadableDatabase();
        Cursor c = r.rawQuery(
                "SELECT COUNT(*) FROM progress WHERE habit_id=? AND count>=?",
                new String[] { String.valueOf(habitId), String.valueOf(target) });
        try {
            if (c.moveToFirst()) return c.getInt(0);
            return 0;
        } finally {
            c.close();
        }
    }

    public int loadCount(long habitId, String day) {
        SQLiteDatabase r = db.getReadableDatabase();
        Cursor c = r.rawQuery("SELECT count FROM progress WHERE habit_id=? AND day=?",
                new String[] { String.valueOf(habitId), day });
        try {
            if (c.moveToFirst()) return c.getInt(0);
            return 0;
        } finally {
            c.close();
        }
    }

    /** Returns day->count for habit since sinceDay (inclusive). */
    public Map<String, Integer> loadSince(long habitId, String sinceDay) {
        Map<String, Integer> out = new HashMap<String, Integer>();
        SQLiteDatabase r = db.getReadableDatabase();
        Cursor c = r.rawQuery("SELECT day, count FROM progress WHERE habit_id=? AND day>=? ORDER BY day ASC",
                new String[] { String.valueOf(habitId), sinceDay });
        try {
            while (c.moveToNext()) {
                out.put(c.getString(0), Integer.valueOf(c.getInt(1)));
            }
        } finally {
            c.close();
        }
        return out;
    }
}
