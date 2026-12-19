package com.buddyapps.habittracker.data;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.buddyapps.habittracker.core.Db;

/** Simple key/value settings stored in SQLite. */
public class SettingsDao {
    private final Db db;

    public SettingsDao(Db db) {
        this.db = db;
    }

    public String get(String key, String def) {
        SQLiteDatabase r = db.getReadableDatabase();
        Cursor c = r.rawQuery("SELECT value FROM settings WHERE key=?", new String[] { key });
        try {
            if (c.moveToFirst()) {
                return c.getString(0);
            }
            return def;
        } finally {
            c.close();
        }
    }

    public void put(String key, String value) {
        SQLiteDatabase w = db.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("key", key);
        cv.put("value", value);
        w.insertWithOnConflict("settings", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public boolean getBool(String key, boolean def) {
        String v = get(key, null);
        if (v == null) return def;
        return "1".equals(v) || "true".equalsIgnoreCase(v);
    }

    public void putBool(String key, boolean value) {
        put(key, value ? "1" : "0");
    }

    public int getInt(String key, int def) {
        String v = get(key, null);
        if (v == null) return def;
        try {
            return Integer.parseInt(v);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public void putInt(String key, int value) {
        put(key, String.valueOf(value));
    }

    public long getLong(String key, long def) {
        String v = get(key, null);
        if (v == null) return def;
        try {
            return Long.parseLong(v);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public void putLong(String key, long value) {
        put(key, String.valueOf(value));
    }
}
