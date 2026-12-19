package com.buddyapps.habittracker.data;

import android.content.ContentValues;
import android.database.Cursor;

import com.buddyapps.habittracker.core.Db;

import java.util.ArrayList;
import java.util.List;

/** Per-phone DM archive. Lives in SQLite, so clearing cache never touches it;
 *  MessageBackup mirrors it to Downloads so it can be restored after a data clear. */
public class DmDao {
    public static class Msg {
        public long serverId;
        public long withId;
        public long fromId;
        public String text = "";
        public long ts;
    }

    private final Db db;

    public DmDao(Db db) { this.db = db; }

    public long insertIfAbsent(long serverId, long withId, long fromId, String text, long ts) {
        if (serverId == 0) return -1L;
        ContentValues cv = new ContentValues();
        cv.put("server_id", serverId);
        cv.put("with_id", withId);
        cv.put("from_id", fromId);
        cv.put("text", text == null ? "" : text);
        cv.put("ts", ts);
        try {
            return db.getWritableDatabase().insertWithOnConflict("dm_messages", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE);
        } catch (Exception e) {
            return -1L;
        }
    }

    public List<Msg> listWith(long withId) {
        ArrayList<Msg> out = new ArrayList<Msg>();
        Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT server_id,with_id,from_id,text,ts FROM dm_messages WHERE with_id=? ORDER BY ts ASC, server_id ASC",
                new String[] { String.valueOf(withId) });
        try {
            while (c.moveToNext()) out.add(read(c));
        } finally {
            c.close();
        }
        return out;
    }

    public List<Msg> all() {
        ArrayList<Msg> out = new ArrayList<Msg>();
        Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT server_id,with_id,from_id,text,ts FROM dm_messages ORDER BY ts ASC, server_id ASC", null);
        try {
            while (c.moveToNext()) out.add(read(c));
        } finally {
            c.close();
        }
        return out;
    }

    public int countWith(long withId) {
        Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM dm_messages WHERE with_id=?",
                new String[] { String.valueOf(withId) });
        try {
            return c.moveToFirst() ? c.getInt(0) : 0;
        } finally {
            c.close();
        }
    }

    private Msg read(Cursor c) {
        Msg m = new Msg();
        m.serverId = c.getLong(0);
        m.withId = c.getLong(1);
        m.fromId = c.getLong(2);
        m.text = c.getString(3);
        if (m.text == null) m.text = "";
        m.ts = c.getLong(4);
        return m;
    }
}
