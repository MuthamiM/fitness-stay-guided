package com.buddyapps.habittracker.features.sleep;

import android.content.Context;

import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.core.Db;
import com.buddyapps.habittracker.data.Migrator;
import com.buddyapps.habittracker.data.SleepDao;

import java.util.List;

/** Stores sleep records (SQLite-backed). Public API kept for UI compatibility. */
public class SleepRepository {
    private final SleepDao dao;

    public SleepRepository(Context context) {
        Db db = Db.get(context);
        Migrator.run(context, db);
        this.dao = new SleepDao(db);
    }

    public List<SleepRecord> load() {
        return dao.loadAll();
    }

    public void save(List<SleepRecord> records) {
        // For compatibility; upsert each. (Not used by current UI.)
        for (SleepRecord r : records) {
            if (r != null && DateUtils.isValidDay(r.date)) {
                dao.upsert(r);
            }
        }
    }

    public void upsert(SleepRecord record) {
        if (record == null || !DateUtils.isValidDay(record.date)) return;
        dao.upsert(record);
    }

    public SleepRecord latest() {
        return dao.latest();
    }

    public SleepRecord getByDay(String day) {
        return dao.getByDay(day);
    }

    public List<SleepRecord> lastN(int n) {
        return dao.lastN(n);
    }

    public List<SleepRecord> betweenDays(String fromDay, String toDay) {
        return dao.betweenDays(fromDay, toDay);
    }

    public List<SleepRecord> betweenDaysFiltered(String fromDay, String toDay, int startMin, int endMin, boolean useTime) {
        return dao.betweenDaysFiltered(fromDay, toDay, startMin, endMin, useTime);
    }
}
