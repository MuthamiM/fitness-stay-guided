package com.buddyapps.habittracker.data;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.buddyapps.habittracker.core.Db;
import com.buddyapps.habittracker.features.habits.Habit;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** DAO for habits + their progress. */
public class HabitDao {
    private final Db db;
    private final ProgressDao progressDao;

    public HabitDao(Db db) {
        this.db = db;
        this.progressDao = new ProgressDao(db);
    }

    public List<Habit> loadAll() {
        List<Habit> out = new ArrayList<Habit>();
        SQLiteDatabase r = db.getReadableDatabase();
        Cursor c = r.rawQuery("SELECT id,name,target,unit,chart,sort,created_at FROM habits ORDER BY sort ASC, id ASC", null);
        try {
            while (c.moveToNext()) {
                Habit h = new Habit(c.getLong(0), c.getString(1), c.getInt(2), c.getString(3), c.getInt(4));
                h.id = c.getLong(0);
                // load progress
                Map<String, Integer> p = progressDao.loadForHabit(h.id);
                h.progressByDate.clear();
                h.progressByDate.putAll(p);
                out.add(h);
            }
        } finally {
            c.close();
        }
        return out;
    }

    public long insert(Habit h, String createdAt, int sort) {
        SQLiteDatabase w = db.getWritableDatabase();
        ContentValues cv = new ContentValues();
        if (h.id > 0) cv.put("id", h.id);
        cv.put("name", h.name);
        cv.put("target", h.target);
        cv.put("unit", h.unit == null ? "" : h.unit);
        cv.put("chart", h.chart);
        cv.put("sort", sort);
        cv.put("created_at", createdAt);
        long id = w.insertWithOnConflict("habits", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
        if (id > 0) h.id = id;
        return id;
    }

    public void update(Habit h) {
        SQLiteDatabase w = db.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("name", h.name);
        cv.put("target", h.target);
        cv.put("unit", h.unit == null ? "" : h.unit);
        cv.put("chart", h.chart);
        w.update("habits", cv, "id=?", new String[] { String.valueOf(h.id) });
    }

    public void delete(long habitId) {
        SQLiteDatabase w = db.getWritableDatabase();
        w.delete("habits", "id=?", new String[] { String.valueOf(habitId) });
        // progress cascades via FK; but also delete manually for safety on older sqlite configs
        w.delete("progress", "habit_id=?", new String[] { String.valueOf(habitId) });
    }

    public void upsertProgress(long habitId, String day, int count) {
        progressDao.upsert(habitId, day, count);
    }

    public void replaceProgress(long habitId, Map<String, Integer> progressByDate, int maxDates) {
        SQLiteDatabase w = db.getWritableDatabase();
        boolean ownTx = !w.inTransaction();
        if (ownTx) w.beginTransaction();
        try {
            // Persist only current map entries; remove missing ones.
            // Simpler: delete all for habit then insert. It's small (<=400).
            w.delete("progress", "habit_id=?", new String[] { String.valueOf(habitId) });
            // insert limited by keeping all (caller already limits) - keep maxDates most recent
            List<String> days = new ArrayList<String>(progressByDate.keySet());
            java.util.Collections.sort(days);
            if (days.size() > maxDates) {
                days = days.subList(days.size() - maxDates, days.size());
            }
            for (String day : days) {
                Integer c = progressByDate.get(day);
                if (c != null && c.intValue() > 0) {
                    ContentValues cv = new ContentValues();
                    cv.put("habit_id", habitId);
                    cv.put("day", day);
                    cv.put("count", c.intValue());
                    w.insertWithOnConflict("progress", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
                }
            }
            if (ownTx) w.setTransactionSuccessful();
        } finally {
            if (ownTx) w.endTransaction();
        }
    }

    public boolean isEmpty() {
        SQLiteDatabase r = db.getReadableDatabase();
        Cursor c = r.rawQuery("SELECT COUNT(*) FROM habits", null);
        try {
            return !c.moveToFirst() || c.getInt(0) == 0;
        } finally {
            c.close();
        }
    }

    public ProgressDao progress() {
        return progressDao;
    }
}
