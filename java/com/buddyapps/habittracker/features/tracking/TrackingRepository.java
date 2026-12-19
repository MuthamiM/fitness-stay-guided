package com.buddyapps.habittracker.features.tracking;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.core.Db;
import com.buddyapps.habittracker.data.LocationDao;
import com.buddyapps.habittracker.data.StepsDao;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Computes tracking stats from SQL. */
public class TrackingRepository {
    public static class HabitStats {
        public long habitId;
        public String name;
        public int target;
        public String createdAt;
        public boolean[] last7 = new boolean[7]; // index 0 = 6 days ago, 6 = today
        public int completedLast30;
        public int windowDays30;
        public int currentStreak;
        public int totalCompleted;
    }

    public static class Totals {
        public int doneToday;
        public int totalHabits;
        public int bestStreak;
        public int avg30; // percent
    }

    public static class StepStats {
        public int today;
        public int[] last7 = new int[7]; // oldest->today
        public int avg30;
    }

    private final Db db;

    public TrackingRepository(Db db) {
        this.db = db;
    }

    public StepStats loadStepStats(String today) {
        StepStats s = new StepStats();
        StepsDao dao = new StepsDao(db);
        s.today = dao.getCount(today);
        java.util.List<StepsDao.DayCount> days = dao.lastNDays(today, 7);
        for (int i = 0; i < days.size() && i < 7; i++) {
            s.last7[i] = days.get(i).count;
        }
        s.avg30 = dao.sumLastNDays(today, 30) / 30;
        return s;
    }

    public java.util.List<LocationDao.Sample> loadRecentLocations(int limit) {
        return new LocationDao(db).lastN(limit);
    }

    public List<HabitStats> loadStats(String today) {
        String since30 = DateUtils.addDays(today, -29);
        String since7 = DateUtils.addDays(today, -6);

        List<HabitStats> stats = new ArrayList<HabitStats>();
        Map<Long, HabitStats> byId = new HashMap<Long, HabitStats>();

        SQLiteDatabase r = db.getReadableDatabase();
        Cursor hc = r.rawQuery("SELECT id,name,target,created_at FROM habits ORDER BY sort ASC, id ASC", null);
        try {
            while (hc.moveToNext()) {
                HabitStats s = new HabitStats();
                s.habitId = hc.getLong(0);
                s.name = hc.getString(1);
                s.target = hc.getInt(2);
                s.createdAt = hc.getString(3);
                stats.add(s);
                byId.put(Long.valueOf(s.habitId), s);
            }
        } finally {
            hc.close();
        }

        // One range query for the 30-day window (also covers 7-day window).
        Cursor pc = r.rawQuery(
                "SELECT habit_id, day, count FROM progress WHERE day>=? ORDER BY habit_id ASC, day ASC",
                new String[] { since30 });
        Map<Long, Map<String, Integer>> progressByHabit = new HashMap<Long, Map<String, Integer>>();
        try {
            while (pc.moveToNext()) {
                long hid = pc.getLong(0);
                String day = pc.getString(1);
                int count = pc.getInt(2);
                Map<String, Integer> m = progressByHabit.get(Long.valueOf(hid));
                if (m == null) {
                    m = new HashMap<String, Integer>();
                    progressByHabit.put(Long.valueOf(hid), m);
                }
                m.put(day, Integer.valueOf(count));
            }
        } finally {
            pc.close();
        }

        // Also need totals completed all-time and streaks (streak may go beyond 30 days).
        // Streak: walk back from today until miss; uses targeted point queries only when needed.
        // To keep it simple/robust, query all-time done count per habit with one query.
        Map<Long, Integer> totalDone = new HashMap<Long, Integer>();
        Cursor tc = r.rawQuery("SELECT habit_id, COUNT(*) FROM progress p JOIN habits h ON h.id=p.habit_id WHERE p.count>=h.target GROUP BY habit_id", null);
        try {
            while (tc.moveToNext()) {
                totalDone.put(Long.valueOf(tc.getLong(0)), Integer.valueOf(tc.getInt(1)));
            }
        } finally {
            tc.close();
        }

        for (HabitStats s : stats) {
            Map<String, Integer> map = progressByHabit.get(Long.valueOf(s.habitId));
            if (map == null) map = new HashMap<String, Integer>();

            // last 7 days chips
            for (int i = 0; i < 7; i++) {
                String day = DateUtils.addDays(today, -(6 - i));
                s.last7[i] = isDone(map, s.target, day);
            }

            // 30-day rate
            int windowDays = windowDaysSince(s.createdAt, today, 30);
            s.windowDays30 = windowDays;
            int done30 = 0;
            for (int i = 0; i < 30; i++) {
                String day = DateUtils.addDays(today, -i);
                if (i >= windowDays) break;
                if (isDone(map, s.target, day)) done30++;
            }
            s.completedLast30 = done30;

            // current streak (can go beyond 30 days) - step back day by day.
            s.currentStreak = computeStreak(r, s.habitId, s.target, today, map);

            Integer td = totalDone.get(Long.valueOf(s.habitId));
            s.totalCompleted = td == null ? 0 : td.intValue();
        }

        return stats;
    }

    public Totals computeTotals(List<HabitStats> stats, String today) {
        Totals t = new Totals();
        t.totalHabits = stats.size();
        int sumRate = 0;
        for (HabitStats s : stats) {
            if (s.last7[6]) t.doneToday++;
            if (s.currentStreak > t.bestStreak) t.bestStreak = s.currentStreak;
            int rate = s.windowDays30 <= 0 ? 0 : (s.completedLast30 * 100 / s.windowDays30);
            sumRate += rate;
        }
        t.avg30 = stats.isEmpty() ? 0 : (sumRate / stats.size());
        return t;
    }

    private static boolean isDone(Map<String, Integer> map, int target, String day) {
        Integer v = map.get(day);
        return v != null && v.intValue() >= target;
    }

    private static int windowDaysSince(String createdAt, String today, int max) {
        // days since createdAt inclusive up to today, capped at max.
        if (createdAt == null || !DateUtils.isValidDay(createdAt)) return max;
        // count days from createdAt to today inclusive
        int days = daysBetween(createdAt, today) + 1;
        if (days < 1) days = 1;
        if (days > max) days = max;
        return days;
    }

    private static int daysBetween(String start, String end) {
        // simple step forward/backward bounded; dates are close (<= years) but we only need up to 30.
        // For safety just step.
        if (start.equals(end)) return 0;
        // if start after end, clamp
        if (start.compareTo(end) > 0) return 0;
        int d = 0;
        String cur = start;
        for (int i = 0; i < 4000 && !cur.equals(end); i++) {
            cur = DateUtils.addDays(cur, 1);
            d++;
        }
        return d;
    }

    private int computeStreak(SQLiteDatabase r, long habitId, int target, String today, Map<String, Integer> windowMap) {
        String cursor = today;
        if (!isDoneLookup(r, habitId, target, cursor, windowMap)) {
            cursor = DateUtils.prevDay(cursor);
        }
        int count = 0;
        for (int i = 0; i < 4000; i++) {
            if (isDoneLookup(r, habitId, target, cursor, windowMap)) {
                count++;
                cursor = DateUtils.prevDay(cursor);
            } else {
                break;
            }
        }
        return count;
    }

    private boolean isDoneLookup(SQLiteDatabase r, long habitId, int target, String day, Map<String, Integer> windowMap) {
        Integer v = windowMap.get(day);
        if (v != null) return v.intValue() >= target;
        // outside 30-day window: query point
        Cursor c = r.rawQuery("SELECT count FROM progress WHERE habit_id=? AND day=? LIMIT 1",
                new String[] { String.valueOf(habitId), day });
        try {
            if (c.moveToFirst()) {
                return c.getInt(0) >= target;
            }
            return false;
        } finally {
            c.close();
        }
    }
}
