package com.buddyapps.habittracker.core;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

/** App database (version 8). Upgrades are additive and never destructive. */
public class Db extends SQLiteOpenHelper {
    private static final String NAME = "habits.db";
    private static final int VERSION = 8;

    private static Db instance;

    public static synchronized Db get(Context context) {
        if (instance == null) {
            instance = new Db(context.getApplicationContext());
        }
        return instance;
    }

    private Db(Context context) {
        super(context, NAME, null, VERSION);
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        db.setForeignKeyConstraintsEnabled(true);
        // WAL for safer concurrent reads/writes.
        db.enableWriteAheadLogging();
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE habits(" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "name TEXT NOT NULL," +
                "target INTEGER NOT NULL DEFAULT 1," +
                "unit TEXT NOT NULL DEFAULT ''," +
                "chart INTEGER NOT NULL DEFAULT 0," +
                "sort INTEGER NOT NULL DEFAULT 0," +
                "created_at TEXT NOT NULL)");
        db.execSQL("CREATE TABLE progress(" +
                "habit_id INTEGER NOT NULL REFERENCES habits(id) ON DELETE CASCADE," +
                "day TEXT NOT NULL," +
                "count INTEGER NOT NULL DEFAULT 0," +
                "PRIMARY KEY(habit_id,day))");
        db.execSQL("CREATE INDEX idx_progress_day ON progress(day)");
        db.execSQL("CREATE TABLE sleep(" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "day TEXT NOT NULL UNIQUE," +
                "bed INTEGER NOT NULL," +
                "wake INTEGER NOT NULL," +
                "minutes INTEGER NOT NULL," +
                "source INTEGER NOT NULL DEFAULT 0," +
                "snore_count INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE settings(" +
                "key TEXT PRIMARY KEY," +
                "value TEXT NOT NULL)");
        createV2Tables(db);
        createV3Tables(db);
        createV4Columns(db);
        createV5Columns(db);
        createV6Tables(db);
        createV7Tables(db);
        createV7Columns(db);
        createV8Columns(db);
    }

    private void createV8Columns(SQLiteDatabase db) {
        // Additive: precise place addresses for locations, coordinates + precise place for walks.
        try { db.execSQL("ALTER TABLE locations ADD COLUMN place_address TEXT NOT NULL DEFAULT ''"); } catch (Exception ignored) { }
        try { db.execSQL("ALTER TABLE walks ADD COLUMN start_lat REAL NOT NULL DEFAULT 0"); } catch (Exception ignored) { }
        try { db.execSQL("ALTER TABLE walks ADD COLUMN start_lon REAL NOT NULL DEFAULT 0"); } catch (Exception ignored) { }
        try { db.execSQL("ALTER TABLE walks ADD COLUMN end_lat REAL NOT NULL DEFAULT 0"); } catch (Exception ignored) { }
        try { db.execSQL("ALTER TABLE walks ADD COLUMN end_lon REAL NOT NULL DEFAULT 0"); } catch (Exception ignored) { }
        try { db.execSQL("ALTER TABLE walks ADD COLUMN place_name TEXT NOT NULL DEFAULT ''"); } catch (Exception ignored) { }
        try { db.execSQL("ALTER TABLE walks ADD COLUMN place_address TEXT NOT NULL DEFAULT ''"); } catch (Exception ignored) { }
    }

    private void createV7Tables(SQLiteDatabase db) {
        // Additive: walks recorded near home + sleep body-movement events.
        db.execSQL("CREATE TABLE IF NOT EXISTS walks(" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "day TEXT NOT NULL," +
                "start_ts INTEGER NOT NULL," +
                "end_ts INTEGER NOT NULL," +
                "distance_m REAL NOT NULL DEFAULT 0," +
                "home_dist_m REAL NOT NULL DEFAULT 0," +
                "label TEXT NOT NULL DEFAULT '')");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_walks_day ON walks(day)");
        db.execSQL("CREATE TABLE IF NOT EXISTS sleep_moves(" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "day TEXT NOT NULL," +
                "ts INTEGER NOT NULL," +
                "magnitude REAL NOT NULL DEFAULT 0)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_sleep_moves_day ON sleep_moves(day)");
    }

    private void createV7Columns(SQLiteDatabase db) {
        // Additive: snore loudness (approximate dB) per event batch.
        try { db.execSQL("ALTER TABLE snore_events ADD COLUMN loud_db REAL NOT NULL DEFAULT 0"); } catch (Exception ignored) { }
        try { db.execSQL("ALTER TABLE snore_events ADD COLUMN peak_db REAL NOT NULL DEFAULT 0"); } catch (Exception ignored) { }
    }

    private void createV6Tables(SQLiteDatabase db) {
        // Additive: per-phone DM archive (survives cache clears; also backed up to Downloads).
        db.execSQL("CREATE TABLE IF NOT EXISTS dm_messages(" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "server_id INTEGER NOT NULL," +
                "with_id INTEGER NOT NULL," +
                "from_id INTEGER NOT NULL," +
                "text TEXT NOT NULL," +
                "ts INTEGER NOT NULL," +
                "UNIQUE(server_id, from_id))");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_dm_with ON dm_messages(with_id, ts)");
    }

    private void createV2Tables(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS steps(" +
                "day TEXT PRIMARY KEY," +
                "count INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE IF NOT EXISTS locations(" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "ts INTEGER NOT NULL," +
                "lat REAL NOT NULL," +
                "lon REAL NOT NULL," +
                "accuracy REAL NOT NULL DEFAULT 0)");
    }

    private void createV3Tables(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS steps_hourly(" +
                "hour INTEGER PRIMARY KEY," +
                "steps INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE IF NOT EXISTS snore_events(" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "day TEXT NOT NULL," +
                "ts INTEGER NOT NULL," +
                "events INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_snore_day ON snore_events(day)");
    }

    private void createV4Columns(SQLiteDatabase db) {
        try { db.execSQL("ALTER TABLE locations ADD COLUMN place_name TEXT NOT NULL DEFAULT ''"); } catch (Exception ignored) { }
        try { db.execSQL("ALTER TABLE locations ADD COLUMN place_pending INTEGER NOT NULL DEFAULT 0"); } catch (Exception ignored) { }
    }

    private void createV5Columns(SQLiteDatabase db) {
        // Additive: reason text + pending flag for "what were you doing here?" prompt.
        try { db.execSQL("ALTER TABLE locations ADD COLUMN reason TEXT NOT NULL DEFAULT ''"); } catch (Exception ignored) { }
        try { db.execSQL("ALTER TABLE locations ADD COLUMN reason_pending INTEGER NOT NULL DEFAULT 0"); } catch (Exception ignored) { }
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // Versioned upgrades only; never destructive. Preserves existing user data.
        int v = oldVersion;
        if (v < 1) {
            onCreate(db);
            return;
        }
        if (v < 2) {
            createV2Tables(db);
            v = 2;
        }
        if (v < 3) {
            // Additive columns for existing installs.
            try { db.execSQL("ALTER TABLE sleep ADD COLUMN source INTEGER NOT NULL DEFAULT 0"); } catch (Exception ignored) { }
            try { db.execSQL("ALTER TABLE sleep ADD COLUMN snore_count INTEGER NOT NULL DEFAULT 0"); } catch (Exception ignored) { }
            createV3Tables(db);
            v = 3;
        }
        if (v < 4) {
            createV4Columns(db);
            v = 4;
        }
        if (v < 5) {
            createV5Columns(db);
            v = 5;
        }
        if (v < 6) {
            createV6Tables(db);
            v = 6;
        }
        if (v < 7) {
            createV7Tables(db);
            createV7Columns(db);
            v = 7;
        }
        if (v < 8) {
            createV8Columns(db);
            v = 8;
        }
    }
}
