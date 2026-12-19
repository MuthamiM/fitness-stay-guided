package com.buddyapps.habittracker.core;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Shader;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/** Profile pictures: stored as PNG files in the app's own folder, shown as circles. */
public final class Avatar {
    private Avatar() {}

    public static File file(Context c, String key) {
        String safe = key == null ? "me" : key.replaceAll("[^a-zA-Z0-9_-]", "_");
        return new File(c.getFilesDir(), "avatar_" + safe + ".png");
    }

    public static Bitmap load(Context c, String key) {
        try {
            File f = file(c, key);
            if (!f.exists()) return null;
            Bitmap b = BitmapFactory.decodeFile(f.getAbsolutePath());
            return b == null ? null : circle(b);
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean save(Context c, String key, Uri uri) {
        try {
            InputStream in = c.getContentResolver().openInputStream(uri);
            if (in == null) return false;
            Bitmap bmp = BitmapFactory.decodeStream(in);
            in.close();
            if (bmp == null) return false;
            int max = 512;
            if (bmp.getWidth() > max || bmp.getHeight() > max) {
                float scale = Math.min(max / (float) bmp.getWidth(), max / (float) bmp.getHeight());
                bmp = Bitmap.createScaledBitmap(bmp, Math.round(bmp.getWidth() * scale), Math.round(bmp.getHeight() * scale), true);
            }
            FileOutputStream out = new FileOutputStream(file(c, key));
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
            out.close();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static void clear(Context c, String key) {
        try { file(c, key).delete(); } catch (Exception ignored) { }
    }

    /** Crops to a square and masks it into a circle. */
    public static Bitmap circle(Bitmap src) {
        try {
            int size = Math.min(src.getWidth(), src.getHeight());
            Bitmap squared = Bitmap.createScaledBitmap(src, size, size, true);
            Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(out);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setShader(new BitmapShader(squared, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            float r = size / 2f;
            canvas.drawCircle(r, r, r, paint);
            return out;
        } catch (Exception e) {
            return src;
        }
    }
}
