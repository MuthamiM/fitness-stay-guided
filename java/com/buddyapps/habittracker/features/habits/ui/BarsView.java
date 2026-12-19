package com.buddyapps.habittracker.features.habits.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

import com.buddyapps.habittracker.core.Theme;
import com.buddyapps.habittracker.core.Ui;

/** Bar chart matching the mock: 13 bars on a light panel. */
public class BarsView extends View {

    private static final float PANEL_RADIUS = 12f;
    private static final float BAR_WIDTH = 18f;
    private static final float BAR_PITCH = 28.07f;
    private static final float FIRST_CENTER = 14.5f; // card x 22.5 minus the 8 panel margin
    private static final float BASELINE = 68f;       // card y 128 minus panel top 60
    private static final float TRACK_TOP = 11.5f;    // card y 71.5 minus panel top 60
    private static final float TRACK_HEIGHT = 56.5f;

    private static final float[] HEIGHTS = new float[] {
            38.8f, 38.8f, 48.2f, 48.2f, 0f, 48.2f, 38.9f,
            43.6f, 51.0f, 50.9f, 46.1f, 45.9f, 48.6f
    };

    private final int cardColor;
    private final int panelColor;
    private final Paint panelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path clip = new Path();
    private final float s;

    public BarsView(Context context, int index) {
        super(context);
        this.s = Ui.scale(context);
        this.cardColor = Theme.cardColor(index);
        this.panelColor = Theme.panelColor(index);
        panelPaint.setStyle(Paint.Style.FILL);
        panelPaint.setColor(panelColor);
        trackPaint.setStyle(Paint.Style.FILL);
        trackPaint.setColor(cardColor);
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(0xF2FFFFFF); // white 95%
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        float radius = PANEL_RADIUS * s;
        rect.set(0, 0, w, h);
        canvas.drawRoundRect(rect, radius, radius, panelPaint);

        float barW = BAR_WIDTH * s;
        float baseline = BASELINE * s;
        float trackTop = TRACK_TOP * s;
        float trackH = TRACK_HEIGHT * s;
        float barRadius = 3f * s;

        clip.reset();
        rect.set(0, 0, w, h);
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clip);

        for (int i = 0; i < HEIGHTS.length; i++) {
            float cx = (FIRST_CENTER + i * BAR_PITCH) * s;
            float left = cx - barW / 2f;
            float right = cx + barW / 2f;
            rect.set(left, trackTop, right, trackTop + trackH);
            canvas.drawRoundRect(rect, barRadius, barRadius, trackPaint);

            float barH = HEIGHTS[i] * s;
            if (barH > 0) {
                rect.set(left, baseline - barH, right, baseline);
                canvas.drawRoundRect(rect, barRadius, barRadius, fillPaint);
            }
        }
        canvas.restore();
    }
}
