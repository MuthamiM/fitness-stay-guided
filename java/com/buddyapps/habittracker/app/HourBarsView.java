package com.buddyapps.habittracker.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import com.buddyapps.habittracker.core.Theme;

/** Tiny 24-hour histogram used under the Step Count / Step Distance tiles. */
public class HourBarsView extends View {
    private static final int HOURS = 24;
    private static final String[] AXIS = new String[] { "6AM", "12PM", "6PM" };
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bar = new RectF();
    private final float[] values = new float[HOURS];
    private int color = Theme.ACCENT;
    private boolean empty = true;
    private final float density;

    public HourBarsView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        paint.setStyle(Paint.Style.FILL);
        label.setColor(Theme.TEXT_TERTIARY);
        label.setTextSize(8.5f * density);
        label.setAntiAlias(true);
        label.setTextAlign(Paint.Align.CENTER);
    }

    public void setColor(int color) {
        this.color = color;
        invalidate();
    }

    public void setValues(int[] hourly) {
        float max = 0f;
        for (int i = 0; i < HOURS; i++) {
            values[i] = hourly != null && i < hourly.length ? Math.max(0, hourly[i]) : 0f;
            if (values[i] > max) max = values[i];
        }
        empty = max <= 0f;
        if (!empty) {
            for (int i = 0; i < HOURS; i++) values[i] = values[i] / max;
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) return;

        float labelZone = 13f * density;
        float barsBottom = h - labelZone;
        float baseline = barsBottom - 0.5f * density;

        // hairline baseline, like the Fitness hourly chart
        paint.setColor(0xFF2C2C31);
        canvas.drawRect(0f, baseline, w, baseline + Math.max(1f, density * 0.7f), paint);

        if (!empty) {
            float slot = w / HOURS;
            float barW = Math.max(1.5f * density, slot - Math.max(1f, slot * 0.30f));
            float radius = barW / 2f;
            paint.setColor(color);
            for (int i = 0; i < HOURS; i++) {
                float v = values[i];
                if (v <= 0.001f) continue;
                float barH = Math.max(h * 0.05f, (barsBottom - 2f * density) * v);
                bar.set(i * slot + (slot - barW) / 2f, barsBottom - barH,
                        i * slot + (slot + barW) / 2f, barsBottom);
                canvas.drawRoundRect(bar, radius, radius, paint);
            }
        }

        // 6AM / 12PM / 6PM axis, centered under the matching hour slot
        float baseY = h - 1.5f * density;
        float[] hours = new float[] { 6f, 12f, 18f };
        for (int i = 0; i < AXIS.length; i++) {
            float x = (hours[i] + 0.5f) * (w / HOURS);
            canvas.drawText(AXIS[i], x, baseY, label);
        }
    }
}
