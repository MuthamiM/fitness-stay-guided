package com.buddyapps.habittracker.features.habits;

import android.content.Context;

import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.core.Db;
import com.buddyapps.habittracker.data.HabitDao;
import com.buddyapps.habittracker.data.Migrator;
import com.buddyapps.habittracker.data.ProgressDao;
import com.buddyapps.habittracker.data.SettingsDao;

import java.util.List;

/**
 * Persistence for habits (SQLite-backed). Public API kept for UI compatibility.
 * v10: no mock/seed data. Fresh install starts empty.
 */
public class HabitRepository {
    private static final int MAX_DATES = 400;

    private final Context context;
    private final Db db;
    private final HabitDao habitDao;
    private final ProgressDao progressDao;
    private final SettingsDao settings;

    public HabitRepository(Context context) {
        this.context = context.getApplicationContext();
        this.db = Db.get(context);
        Migrator.run(context, this.db);
        this.habitDao = new HabitDao(this.db);
        this.progressDao = new ProgressDao(this.db);
        this.settings = new SettingsDao(this.db);
    }

    public List<Habit> load() {
        // Fresh install / migrated install: return what DB has (may be empty). No demo seeding.
        return habitDao.loadAll();
    }

    /**
     * Persists current in-memory state of all habits.
     * Called by UI after mutations. Also inserts any new habits (id==0 or not in DB).
     */
    public void save(List<Habit> habits) {
        android.database.sqlite.SQLiteDatabase w = db.getWritableDatabase();
        w.beginTransaction();
        try {
            // Ensure each habit exists and persist progress.
            List<Habit> existing = habitDao.loadAll();
            java.util.HashSet<Long> existingIds = new java.util.HashSet<Long>();
            for (Habit e : existing) existingIds.add(Long.valueOf(e.id));

            for (int i = 0; i < habits.size(); i++) {
                Habit h = habits.get(i);
                if (h.id <= 0 || !existingIds.contains(Long.valueOf(h.id))) {
                    habitDao.insert(h, DateUtils.today(), i);
                } else {
                    // update metadata
                    habitDao.update(h);
                }
                habitDao.replaceProgress(h.id, h.progressByDate, MAX_DATES);
            }

            // Delete removed habits
            java.util.HashSet<Long> currentIds = new java.util.HashSet<Long>();
            for (Habit h : habits) currentIds.add(Long.valueOf(h.id));
            for (Habit e : existing) {
                if (!currentIds.contains(Long.valueOf(e.id))) {
                    habitDao.delete(e.id);
                }
            }
            w.setTransactionSuccessful();
        } finally {
            w.endTransaction();
        }
    }

    /** Persist a single habit's progress change immediately (used by toggle). */
    public void saveHabit(Habit habit) {
        android.database.sqlite.SQLiteDatabase w = db.getWritableDatabase();
        w.beginTransaction();
        try {
            if (habit.id <= 0) {
                habitDao.insert(habit, DateUtils.today(), 0);
            } else {
                habitDao.update(habit);
            }
            habitDao.replaceProgress(habit.id, habit.progressByDate, MAX_DATES);
            w.setTransactionSuccessful();
        } finally {
            w.endTransaction();
        }
    }

    public void deleteHabit(Habit habit) {
        if (habit.id > 0) {
            habitDao.delete(habit.id);
        }
    }

    public String getLastSeenDay() {
        String v = settings.get("last_seen_day", "");
        return v == null ? "" : v;
    }

    public void setLastSeenDay(String day) {
        settings.put("last_seen_day", day == null ? "" : day);
    }

    public SettingsDao settings() {
        return settings;
    }

    public HabitDao habitDao() {
        return habitDao;
    }

    public ProgressDao progressDao() {
        return progressDao;
    }

    public Db db() {
        return db;
    }
}
