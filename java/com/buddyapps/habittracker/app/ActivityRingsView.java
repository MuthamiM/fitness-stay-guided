package com.buddyapps.habittracker.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import com.buddyapps.habittracker.core.Theme;

/**
 * Apple-Fitness style triple activity ring (Move / Exercise / Stand).
 *
 * Geometry follows the iOS Fitness app: three thin, evenly spaced rings with a
 * wide center hole, rounded caps, an arc that starts at 12 o'clock and runs
 * clockwise, and a very light tint of each ring's own color as its track.
 */
public class ActivityRingsView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF();
    private final RectF bounds = new RectF();
    private final float[] ratios = new float[] { 0f, 0f, 0f };
    private final int[] colors = new int[] { Theme.MOVE, Theme.EXERCISE, Theme.STAND };

    // iOS proportions: ring band is about 9% of the diameter, gaps about a third
    // of a band, which leaves a center hole roughly a third of the diameter.
    private static final float STROKE_RATIO = 0.092f;
    private static final float GAP_RATIO = 0.34f;

    public ActivityRingsView(Context context) {
        super(context);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    public void setValues(float move, float exercise, float stand) {
        ratios[0] = clamp(move);
        ratios[1] = clamp(exercise);
        ratios[2] = clamp(stand);
        invalidate();
    }

    private float clamp(float v) {
        if (v < 0f) return 0f;
        if (v > 1f) return 1f;
        return v;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        float size = Math.min(w, h);
        if (size <= 0f) return;
        float stroke = size * STROKE_RATIO;
        float gap = stroke * GAP_RATIO;
        float cx = w / 2f;
        float cy = h / 2f;
        boolean light = !Theme.isDark();

        paint.setStrokeWidth(stroke);
        for (int i = 0; i < 3; i++) {
            float radius = size / 2f - stroke / 2f - i * (stroke + gap);
            if (radius <= 0f) continue;

            // Track: a faint tint of the ring's own color, like iOS (never a
            // flat gray disc and never a saturated pastel blob).
            paint.setShader(null);
            paint.setColor(Theme.blend(colors[i], Theme.SURFACE, light ? 0.79f : 0.80f));
            canvas.drawCircle(cx, cy, radius, paint);

            // Progress, clockwise from 12 o'clock with a soft vertical sheen:
            // brighter at the top, deeper at the bottom, as in iOS Fitness.
            bounds.set(cx - radius, cy - radius, cx + radius, cy + radius);
            int top = Theme.blend(colors[i], 0xFFFFFFFF, light ? 0.06f : 0.16f);
            int bottom = Theme.blend(colors[i], 0xFF000000, light ? 0.16f : 0.18f);
            paint.setShader(new LinearGradient(cx, cy - radius, cx, cy + radius,
                    top, bottom, Shader.TileMode.CLAMP));
            canvas.drawArc(bounds, -90f, 360f * ratios[i], false, paint);
            paint.setShader(null);
        }
    }
}
