package com.buddyapps.habittracker.data;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.core.Db;

import java.util.ArrayList;
import java.util.List;

public class StepsDao {
    public static class DayCount {
        public final String day;
        public final int count;
        public DayCount(String day, int count) { this.day = day; this.count = count; }
    }

    private final Db db;

    public StepsDao(Db db) { this.db = db; }

    public void upsert(String day, int count) {
        if (!DateUtils.isValidDay(day)) return;
        if (count < 0) count = 0;
        ContentValues cv = new ContentValues();
        cv.put("day", day);
        cv.put("count", count);
        db.getWritableDatabase().insertWithOnConflict("steps", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public int getCount(String day) {
        if (!DateUtils.isValidDay(day)) return 0;
        Cursor c = db.getReadableDatabase().rawQuery("SELECT count FROM steps WHERE day=? LIMIT 1", new String[] { day });
        try {
            if (c.moveToFirst()) return c.getInt(0);
            return 0;
        } finally {
            c.close();
        }
    }

    /** Returns last N days ending today, oldest first. Missing days return 0. */
    public List<DayCount> lastNDays(String today, int n) {
        ArrayList<DayCount> out = new ArrayList<DayCount>();
        for (int i = n - 1; i >= 0; i--) {
            String day = DateUtils.addDays(today, -i);
            out.add(new DayCount(day, getCount(day)));
        }
        return out;
    }

    /** Step counts for an inclusive day range, keyed by day. One query, for the dot grid. */
    public java.util.HashMap<String, Integer> countsBetween(String since, String until) {
        java.util.HashMap<String, Integer> out = new java.util.HashMap<String, Integer>();
        Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT day, count FROM steps WHERE day>=? AND day<=?",
                new String[] { since, until });
        try {
            while (c.moveToNext()) {
                out.put(c.getString(0), Integer.valueOf(c.getInt(1)));
            }
        } finally {
            c.close();
        }
        return out;
    }

    public int sumLastNDays(String today, int n) {
        String since = DateUtils.addDays(today, -(n - 1));
        return sumBetween(since, today);
    }

    /** Inclusive day range sum. */
    public int sumBetween(String fromDay, String toDay) {
        Cursor c = db.getReadableDatabase().rawQuery("SELECT SUM(count) FROM steps WHERE day>=? AND day<=?",
                new String[] { fromDay, toDay });
        try {
            if (c.moveToFirst() && !c.isNull(0)) return c.getInt(0);
            return 0;
        } finally {
            c.close();
        }
    }

    /** Oldest-first day counts in an inclusive range, missing days zero-filled. */
    public List<DayCount> betweenDays(String fromDay, String toDay) {
        ArrayList<DayCount> out = new ArrayList<DayCount>();
        if (fromDay == null || toDay == null) return out;
        String d = fromDay;
        // guard: max 366 days to avoid runaway loops on bad input
        for (int i = 0; i < 366 && d.compareTo(toDay) <= 0; i++) {
            out.add(new DayCount(d, getCount(d)));
            d = DateUtils.addDays(d, 1);
        }
        return out;
    }

    /** Totals since tracking began (first recorded day, not install date). */
    public static class AllTime {
        public final String firstDay;
        public final String bestDay;
        public final int total;
        public final int days;
        public final int bestCount;
        public AllTime(String firstDay, String bestDay, int total, int days, int bestCount) {
            this.firstDay = firstDay;
            this.bestDay = bestDay;
            this.total = total;
            this.days = days;
            this.bestCount = bestCount;
        }
    }

    public AllTime allTime() {
        return allTimeBetween(null, null);
    }

    /** Totals over an inclusive day range (nulls = no bound). */
    public AllTime allTimeBetween(String fromDay, String toDay) {
        String where = "WHERE count>0";
        ArrayList<String> args = new ArrayList<String>();
        if (fromDay != null) { where += " AND day>=?"; args.add(fromDay); }
        if (toDay != null) { where += " AND day<=?"; args.add(toDay); }
        String[] a = args.toArray(new String[0]);
        String first = null;
        int total = 0;
        int days = 0;
        Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT MIN(day), SUM(count), COUNT(*) FROM steps " + where, a);
        try {
            if (c.moveToFirst()) {
                if (!c.isNull(0)) first = c.getString(0);
                if (!c.isNull(1)) total = c.getInt(1);
                days = c.getInt(2);
            }
        } finally {
            c.close();
        }
        String bestDay = null;
        int bestCount = 0;
        Cursor b = db.getReadableDatabase().rawQuery(
                "SELECT day, count FROM steps " + where + " ORDER BY count DESC, day ASC LIMIT 1", a);
        try {
            if (b.moveToFirst()) {
                bestDay = b.getString(0);
                bestCount = b.getInt(1);
            }
        } finally {
            b.close();
        }
        return new AllTime(first, bestDay, total, days, bestCount);
    }

    /** Upsert hourly bucket (epoch-hour key). */
    public void upsertHourly(long hourEpoch, int steps) {
        if (steps < 0) steps = 0;
        ContentValues cv = new ContentValues();
        cv.put("hour", hourEpoch);
        cv.put("steps", steps);
        db.getWritableDatabase().insertWithOnConflict("steps_hourly", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    /** Steps per hour for today, index 0 = 00:00 .. 23. */
    public int[] hourlyToday() {
        return hourlyForDay(DateUtils.today());
    }

    /** Steps per hour for a given day, index 0 = 00:00 .. 23. */
    public int[] hourlyForDay(String day) {
        int[] out = new int[24];
        if (day == null || !DateUtils.isValidDay(day)) return out;
        java.util.Calendar c = java.util.Calendar.getInstance();
        try {
            java.util.Date d = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(day);
            if (d == null) return out;
            c.setTime(d);
        } catch (Exception e) { return out; }
        c.set(java.util.Calendar.HOUR_OF_DAY, 0);
        c.set(java.util.Calendar.MINUTE, 0);
        c.set(java.util.Calendar.SECOND, 0);
        c.set(java.util.Calendar.MILLISECOND, 0);
        long base = c.getTimeInMillis() / 3600000L;
        Cursor cur = db.getReadableDatabase().rawQuery(
                "SELECT hour, steps FROM steps_hourly WHERE hour >= ? AND hour < ?",
                new String[] { String.valueOf(base), String.valueOf(base + 24) });
        try {
            while (cur.moveToNext()) {
                int idx = (int) (cur.getLong(0) - base);
                if (idx >= 0 && idx < 24) out[idx] = cur.getInt(1);
            }
        } finally {
            cur.close();
        }
        return out;
    }

    /** Hourly steps for a day, zeroing hours outside the inclusive window. */
    public int[] hourlyForDayFiltered(String day, int startHour, int endHour) {
        int[] all = hourlyForDay(day);
        int[] out = new int[24];
        int s = Math.max(0, Math.min(23, startHour));
        int e = Math.max(0, Math.min(23, endHour));
        if (s <= e) {
            for (int i = s; i <= e; i++) out[i] = all[i];
        } else {
            // window crosses midnight: keep s..23 and 0..e
            for (int i = s; i < 24; i++) out[i] = all[i];
            for (int i = 0; i <= e; i++) out[i] = all[i];
        }
        return out;
    }

    public int getHourly(long hourEpoch) {
        Cursor c = db.getReadableDatabase().rawQuery("SELECT steps FROM steps_hourly WHERE hour=? LIMIT 1", new String[] { String.valueOf(hourEpoch) });
        try {
            if (c.moveToFirst()) return c.getInt(0);
            return 0;
        } finally {
            c.close();
        }
    }
}
