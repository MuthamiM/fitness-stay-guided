package com.buddyapps.habittracker.core;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;

import com.buddyapps.habittracker.data.DmDao;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.List;

/**
 * Backup of the per-phone DM archive to Downloads/Buddy, so messages survive
 * clearing app data: clearing cache never touches the database, and after a
 * full data clear the backup file in public Downloads is read back and
 * restored into the database on next chat open. Only this phone's own
 * copies are stored — other people never see this file.
 */
public final class MessageBackup {
    public static final String FILE_NAME = "Fitness - Stay Guided messages.json";
    private static final String RELATIVE_DIR = "Download/Buddy";
    private static long lastExportMs = 0;

    private MessageBackup() {}

    /** Debounced export (at most once per 10 s, plus on demand). */
    public static synchronized void exportAsync(final Context context) {
        long now = System.currentTimeMillis();
        if (now - lastExportMs < 10000L) return;
        lastExportMs = now;
        final Context app = context.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    DmDao dao = new DmDao(Db.get(app));
                    List<DmDao.Msg> all = dao.all();
                    JSONArray arr = new JSONArray();
                    for (DmDao.Msg m : all) {
                        JSONObject o = new JSONObject();
                        o.put("server_id", m.serverId);
                        o.put("with_id", m.withId);
                        o.put("from_id", m.fromId);
                        o.put("text", m.text);
                        o.put("ts", m.ts);
                        arr.put(o);
                    }
                    JSONObject root = new JSONObject();
                    root.put("app", "Fitness - Stay Guided");
                    root.put("kind", "dm-backup");
                    root.put("messages", arr);
                    writeAll(app, root.toString());
                } catch (Exception ignored) { }
            }
        }).start();
    }

    /** If this conversation has no local rows, restore from the Downloads backup. Returns restored count via callback. */
    public static void restoreIfEmpty(final Context context, final long withId, final Runnable onDone) {
        final Context app = context.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    DmDao dao = new DmDao(Db.get(app));
                    if (dao.countWith(withId) == 0) {
                        String text = readAll(app);
                        if (text != null && text.length() > 0) {
                            JSONObject root = new JSONObject(text);
                            JSONArray arr = root.optJSONArray("messages");
                            if (arr != null) {
                                for (int i = 0; i < arr.length(); i++) {
                                    JSONObject o = arr.optJSONObject(i);
                                    if (o == null) continue;
                                    dao.insertIfAbsent(o.optLong("server_id", 0), o.optLong("with_id", 0),
                                            o.optLong("from_id", 0), o.optString("text", ""), o.optLong("ts", 0));
                                }
                            }
                        }
                    }
                } catch (Exception ignored) { }
                if (onDone != null) {
                    new Handler(Looper.getMainLooper()).post(onDone);
                }
            }
        }).start();
    }

    private static void writeAll(Context ctx, String content) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentResolver cr = ctx.getContentResolver();
            Uri collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
            // remove previous backup with same name in our folder
            try {
                cr.delete(collection, MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + MediaStore.MediaColumns.RELATIVE_PATH + "=?",
                        new String[] { FILE_NAME, RELATIVE_DIR + "/" });
            } catch (Exception ignored) { }
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME, FILE_NAME);
            cv.put(MediaStore.MediaColumns.MIME_TYPE, "application/json");
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH, RELATIVE_DIR);
            Uri uri = cr.insert(collection, cv);
            if (uri == null) return;
            OutputStream os = cr.openOutputStream(uri);
            if (os == null) return;
            os.write(content.getBytes("UTF-8"));
            os.close();
        } else {
            File dir = new File(ctx.getExternalFilesDir(null), "Buddy");
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, FILE_NAME);
            FileOutputStream fos = new FileOutputStream(f);
            fos.write(content.getBytes("UTF-8"));
            fos.close();
        }
    }

    private static String readAll(Context ctx) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentResolver cr = ctx.getContentResolver();
            Uri collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
            Cursor c = cr.query(collection,
                    new String[] { MediaStore.MediaColumns._ID },
                    MediaStore.MediaColumns.DISPLAY_NAME + "=?",
                    new String[] { FILE_NAME }, "_id DESC");
            if (c == null) return null;
            try {
                if (!c.moveToFirst()) return null;
                long id = c.getLong(0);
                Uri uri = ContentUris.withAppendedId(collection, id);
                InputStream is = cr.openInputStream(uri);
                if (is == null) return null;
                return readStream(is);
            } finally {
                c.close();
            }
        } else {
            File f = new File(new File(ctx.getExternalFilesDir(null), "Buddy"), FILE_NAME);
            if (!f.exists()) return null;
            return readStream(new FileInputStream(f));
        }
    }

    private static String readStream(InputStream is) throws Exception {
        BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) sb.append(line);
        br.close();
        return sb.toString();
    }
}
