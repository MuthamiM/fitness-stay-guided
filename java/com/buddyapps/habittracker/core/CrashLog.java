package com.buddyapps.habittracker.core;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;

/** Records the last crash stack trace to Downloads/Buddy/Fitness crash.txt for diagnosis. */
public final class CrashLog {
    private static boolean installed = false;

    private CrashLog() {}

    public static synchronized void install(final Context context) {
        if (installed) return;
        installed = true;
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        final Context app = context.getApplicationContext();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                try {
                    StringWriter sw = new StringWriter();
                    e.printStackTrace(new PrintWriter(sw));
                    String text = "Fitness - Stay Guided crash " + new java.util.Date() + "\n\n" + sw.toString();
                    write(app, text);
                } catch (Exception ignored) { }
                if (prev != null) {
                    prev.uncaughtException(t, e);
                } else {
                    android.os.Process.killProcess(android.os.Process.myPid());
                }
            }
        });
    }

    private static void write(Context ctx, String text) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME, "Fitness crash.txt");
            cv.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/Buddy");
            Uri uri = ctx.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) return;
            OutputStream os = ctx.getContentResolver().openOutputStream(uri);
            if (os == null) return;
            os.write(text.getBytes("UTF-8"));
            os.close();
        } else {
            File dir = new File(ctx.getExternalFilesDir(null), "Buddy");
            if (!dir.exists()) dir.mkdirs();
            FileOutputStream fos = new FileOutputStream(new File(dir, "Fitness crash.txt"));
            fos.write(text.getBytes("UTF-8"));
            fos.close();
        }
    }
}
