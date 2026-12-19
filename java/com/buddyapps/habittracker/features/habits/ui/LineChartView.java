package com.buddyapps.habittracker.features.habits.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

import com.buddyapps.habittracker.core.Theme;
import com.buddyapps.habittracker.core.Ui;

/** Line chart matching the mock: 19 dots on a light panel. */
public class LineChartView extends View {

    private static final float PANEL_RADIUS = 12f;
    private static final float[] VALUES = new float[] {
            1.00f, 0.70f, 0.99f, 0.56f, 0.70f, 0.71f, 0.20f, 0.58f, 0.58f, 0.58f,
            0.56f, 0.85f, 0.20f, 0.72f, 0.85f, 0.70f, 0.85f, 1.00f, 0.25f
    };

    private final int panelColor;
    private final Paint panelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path linePath = new Path();
    private final Path fillPath = new Path();
    private final Path clip = new Path();
    private final RectF rect = new RectF();
    private final float s;

    public LineChartView(Context context, int index) {
        super(context);
        this.s = Ui.scale(context);
        this.panelColor = Theme.panelColor(index);

        panelPaint.setStyle(Paint.Style.FILL);
        panelPaint.setColor(panelColor);

        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setColor(Theme.LINE_TINT);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);

        dotPaint.setStyle(Paint.Style.FILL);
        dotPaint.setColor(Theme.LINE_TINT);

        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(0x1AFFFFFF); // white 10%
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

        float padX = 6f * s;
        float top = 12f * s;
        float usableH = 56f * s;
        float step = (w - padX * 2f) / (VALUES.length - 1);
        float baseline = top + usableH;

        linePath.reset();
        fillPath.reset();
        for (int i = 0; i < VALUES.length; i++) {
            float x = padX + step * i;
            float y = top + usableH * (1f - VALUES[i]);
            if (i == 0) {
                linePath.moveTo(x, y);
                fillPath.moveTo(x, baseline);
                fillPath.lineTo(x, y);
            } else {
                linePath.lineTo(x, y);
                fillPath.lineTo(x, y);
            }
        }
        fillPath.lineTo(padX + step * (VALUES.length - 1), baseline);
        fillPath.close();

        clip.reset();
        rect.set(0, 0, w, h);
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clip);

        canvas.drawPath(fillPath, fillPaint);
        linePaint.setStrokeWidth(2.5f * s);
        canvas.drawPath(linePath, linePaint);
        float dotR = 4f * s;
        for (int i = 0; i < VALUES.length; i++) {
            float x = padX + step * i;
            float y = top + usableH * (1f - VALUES[i]);
            canvas.drawCircle(x, y, dotR, dotPaint);
        }
        canvas.restore();
    }
}
