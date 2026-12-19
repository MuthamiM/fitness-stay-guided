package com.buddyapps.habittracker.data;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.sqlite.SQLiteDatabase;

import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.core.Db;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * One-time import from legacy SharedPreferences into SQLite.
 * Runs inside a transaction; old prefs are left untouched.
 */
public final class Migrator {
    private static final String FLAG = "migrated_prefs";
    private static final String SEED_CLEANUP_FLAG = "seedCleanup";

    private Migrator() {}

    public static void run(Context context, Db dbHelper) {
        SettingsDao settings = new SettingsDao(dbHelper);
        SQLiteDatabase db = dbHelper.getWritableDatabase();

        if (!"1".equals(settings.get(FLAG, "0"))) {
            db.beginTransaction();
            try {
                boolean anySource = false;
                anySource |= migrateHabits(context, db);
                anySource |= migrateSleep(context, db);
                anySource |= migrateReminderSettings(context, db);
                anySource |= migrateLastSeenDay(context, db);

                // Set flag only when at least one legacy source was parsed/stored.
                // On parse errors we leave it unset so migration can retry on next run.
                if (anySource) {
                    ContentValues flag = new ContentValues();
                    flag.put("key", FLAG);
                    flag.put("value", "1");
                    db.insertWithOnConflict("settings", null, flag, SQLiteDatabase.CONFLICT_REPLACE);
                }
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }

        // One-time cleanup of v1-v9 seeded demo habits (guarded). Safe for existing user data.
        if (!"1".equals(settings.get(SEED_CLEANUP_FLAG, "0"))) {
            db.beginTransaction();
            try {
                cleanupSeededHabits(db);
                ContentValues flag = new ContentValues();
                flag.put("key", SEED_CLEANUP_FLAG);
                flag.put("value", "1");
                db.insertWithOnConflict("settings", null, flag, SQLiteDatabase.CONFLICT_REPLACE);
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }
    }

    /**
     * Deletes only the original demo habits seeded by old versions. Matches by exact id+name.
     * Progress rows are removed by FK cascade. User-created or renamed habits are untouched.
     */
    private static void cleanupSeededHabits(SQLiteDatabase db) {
        deleteSeedIfNameMatches(db, 1001L, "Morning Exercise");
        deleteSeedIfNameMatches(db, 1002L, "Meditation");
        deleteSeedIfNameMatches(db, 1003L, "Reading");
        deleteSeedIfNameMatches(db, 1004L, "Drink Water");
    }

    private static void deleteSeedIfNameMatches(SQLiteDatabase db, long id, String expectedName) {
        android.database.Cursor c = db.rawQuery("SELECT name FROM habits WHERE id=? LIMIT 1",
                new String[] { String.valueOf(id) });
        try {
            if (!c.moveToFirst()) return;
            String name = c.getString(0);
            if (expectedName.equals(name)) {
                db.delete("habits", "id=?", new String[] { String.valueOf(id) });
                // progress cascades via FK; explicit delete as safety for DBs without FK enforced historically.
                db.delete("progress", "habit_id=?", new String[] { String.valueOf(id) });
            }
        } finally {
            c.close();
        }
    }

    private static boolean migrateHabits(Context context, SQLiteDatabase db) {
        SharedPreferences prefs = context.getSharedPreferences("habits", Context.MODE_PRIVATE);
        String raw = prefs.getString("habits", null);
        if (raw == null) return false; // nothing to migrate
        try {
            JSONArray arr = new JSONArray(raw);
            boolean any = false;
            for (int i = 0; i < arr.length(); i++) {
                try {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String name = o.optString("name", "").trim();
                    if (name.isEmpty()) continue;
                    long id = o.optLong("id", 0);
                    int target = o.optInt("target", 1);
                    if (target <= 0) target = 1;
                    String unit = o.optString("unit", "");
                    int chart = o.optInt("chart", 0);
                    if (chart < 0 || chart > 2) chart = 0;
                    String createdAt = DateUtils.today();

                    ContentValues cv = new ContentValues();
                    if (id > 0) cv.put("id", id);
                    cv.put("name", name);
                    cv.put("target", target);
                    cv.put("unit", unit == null ? "" : unit);
                    cv.put("chart", chart);
                    cv.put("sort", i);
                    cv.put("created_at", createdAt);
                    long rowId = db.insertWithOnConflict("habits", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
                    if (rowId == -1) {
                        // id conflict; let autoincrement assign
                        cv.remove("id");
                        rowId = db.insert("habits", null, cv);
                    }
                    if (rowId <= 0) continue;
                    any = true;

                    // progress object
                    JSONObject progress = o.optJSONObject("progress");
                    if (progress != null) {
                        JSONArray keys = progress.names();
                        if (keys != null) {
                            for (int k = 0; k < keys.length(); k++) {
                                String day = keys.optString(k, null);
                                if (!DateUtils.isValidDay(day)) continue;
                                int count = progress.optInt(day, 0);
                                if (count <= 0) continue;
                                if (count > target) count = target;
                                insertProgress(db, rowId, day, count);
                            }
                        }
                    } else {
                        // legacy "dates" array
                        JSONArray dates = o.optJSONArray("dates");
                        if (dates != null) {
                            for (int j = 0; j < dates.length(); j++) {
                                String day = dates.optString(j, null);
                                if (!DateUtils.isValidDay(day)) continue;
                                insertProgress(db, rowId, day, target);
                            }
                        }
                    }
                } catch (Exception e) {
                    // skip corrupt entry, continue
                }
            }
            // Parsed successfully (even if empty array) => source was readable.
            return true;
        } catch (JSONException e) {
            // corrupt JSON: leave flag unset so it can retry.
            return false;
        }
    }

    private static void insertProgress(SQLiteDatabase db, long habitId, String day, int count) {
        ContentValues cv = new ContentValues();
        cv.put("habit_id", habitId);
        cv.put("day", day);
        cv.put("count", count);
        db.insertWithOnConflict("progress", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    private static boolean migrateSleep(Context context, SQLiteDatabase db) {
        SharedPreferences prefs = context.getSharedPreferences("sleep", Context.MODE_PRIVATE);
        String raw = prefs.getString("records", null);
        if (raw == null) return false;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                try {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String date = o.optString("date", "");
                    if (!DateUtils.isValidDay(date)) continue;
                    int bed = clampMinutes(o.optInt("bedMinutes", 23 * 60));
                    int wake = clampMinutes(o.optInt("wakeMinutes", 7 * 60));
                    int minutes = o.optInt("durationMinutes", duration(bed, wake));
                    if (minutes <= 0 || minutes > 24 * 60) minutes = duration(bed, wake);
                    ContentValues cv = new ContentValues();
                    cv.put("day", date);
                    cv.put("bed", bed);
                    cv.put("wake", wake);
                    cv.put("minutes", minutes);
                    db.insertWithOnConflict("sleep", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
                } catch (Exception e) {
                    // skip
                }
            }
            return true; // parsed successfully
        } catch (JSONException e) {
            return false; // leave flag unset so retry is possible
        }
    }

    private static boolean migrateReminderSettings(Context context, SQLiteDatabase db) {
        SharedPreferences prefs = context.getSharedPreferences("reminders", Context.MODE_PRIVATE);
        // Only migrate if it looks like it was set (has any key)
        if (!prefs.contains("enabled") && !prefs.contains("hour") && !prefs.contains("minute")) {
            return false;
        }
        putSetting(db, "reminder_enabled", prefs.getString("enabled", "0"));
        putSetting(db, "reminder_hour", prefs.getString("hour", "21"));
        putSetting(db, "reminder_minute", prefs.getString("minute", "0"));
        return true;
    }

    private static boolean migrateLastSeenDay(Context context, SQLiteDatabase db) {
        SharedPreferences prefs = context.getSharedPreferences("habits", Context.MODE_PRIVATE);
        String last = prefs.getString("lastSeenDay", null);
        if (last != null && DateUtils.isValidDay(last)) {
            putSetting(db, "last_seen_day", last);
            return true;
        }
        return false;
    }

    private static void putSetting(SQLiteDatabase db, String key, String value) {
        ContentValues cv = new ContentValues();
        cv.put("key", key);
        cv.put("value", value);
        db.insertWithOnConflict("settings", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    private static int clampMinutes(int m) {
        if (m < 0) return 0;
        if (m > 23 * 60 + 59) return 23 * 60 + 59;
        return m;
    }

    private static int duration(int bedMinutes, int wakeMinutes) {
        int d = wakeMinutes - bedMinutes;
        if (d <= 0) d += 24 * 60;
        return d;
    }
}
