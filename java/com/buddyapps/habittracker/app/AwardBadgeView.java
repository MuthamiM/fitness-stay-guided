package com.buddyapps.habittracker.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import com.buddyapps.habittracker.core.Theme;

/** Small medal-style badge: a tinted disc with a progress arc and an inner mark. */
public class AwardBadgeView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF();
    private float ratio = 0f;
    private int color = Theme.MOVE;

    public AwardBadgeView(Context c) {
        super(c);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    public void setAward(int color, float ratio) {
        this.color = color;
        this.ratio = ratio < 0f ? 0f : (ratio > 1f ? 1f : ratio);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float s = Math.min(getWidth(), getHeight());
        if (s <= 0f) return;
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float r = s * 0.5f - s * 0.06f;

        boolean light = !Theme.isDark();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Theme.blend(Theme.SURFACE_HI, color, light ? 0.32f : 0.18f));
        canvas.drawCircle(cx, cy, r, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2f, s * 0.075f));
        paint.setColor(Theme.blend(Theme.SURFACE_HI, color, light ? 0.52f : 0.30f));
        canvas.drawCircle(cx, cy, r, paint);

        if (ratio > 0f) {
            paint.setColor(Theme.readable(color));
            arc.set(cx - r, cy - r, cx + r, cy + r);
            canvas.drawArc(arc, -90f, 360f * ratio, false, paint);
        }

        // center mark: a small star-like diamond
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Theme.readable(color));
        float d = s * 0.16f;
        android.graphics.Path p = new android.graphics.Path();
        p.moveTo(cx, cy - d);
        p.lineTo(cx + d * 0.72f, cy);
        p.lineTo(cx, cy + d);
        p.lineTo(cx - d * 0.72f, cy);
        p.close();
        canvas.drawPath(p, paint);
    }
}
