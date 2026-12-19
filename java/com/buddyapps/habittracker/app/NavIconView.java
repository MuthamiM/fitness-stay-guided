package com.buddyapps.habittracker.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Simple canvas icons for bottom nav (no emoji/assets). */
public class NavIconView extends View {
    public static final int ICON_HOME = 0;
    public static final int ICON_ACTIVITY = 1;
    public static final int ICON_SLEEP = 2;
    public static final int ICON_PROFILE = 3;
    public static final int ICON_PLACES = 4;
    public static final int ICON_CHANNELS = 5;

    private final int kind;
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int color = com.buddyapps.habittracker.core.Theme.TEXT_TERTIARY;

    public NavIconView(Context context, int kind) {
        super(context);
        this.kind = kind;
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        fill.setStyle(Paint.Style.FILL);
    }

    public void setSelected(boolean selected, int color) {
        this.color = color;
        stroke.setColor(color);
        fill.setColor(color);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth();
        float h = getHeight();
        float p = w * 0.18f;
        float sw = dp(1.8f);
        stroke.setStrokeWidth(sw);
        stroke.setColor(color);
        fill.setColor(color);
        float cx = w / 2f;
        float cy = h / 2f;

        switch (kind) {
            case ICON_HOME:
                drawHome(c, w, h, p, sw);
                break;
            case ICON_ACTIVITY:
                drawActivity(c, w, h, p, sw);
                break;
            case ICON_SLEEP:
                drawSleep(c, w, h, p, sw, cx, cy);
                break;
            case ICON_PLACES:
                drawPin(c, w, h, p, sw);
                break;
            case ICON_CHANNELS:
                drawBubble(c, w, h, p, sw);
                break;
            case ICON_PROFILE:
            default:
                drawProfile(c, w, h, p, sw, cx, cy);
                break;
        }
    }

    private void drawHome(Canvas c, float w, float h, float p, float sw) {
        Path roof = new Path();
        roof.moveTo(p, h * 0.48f);
        roof.lineTo(w / 2f, p);
        roof.lineTo(w - p, h * 0.48f);
        c.drawPath(roof, stroke);
        RectF body = new RectF(p + sw * 0.8f, h * 0.44f, w - p - sw * 0.8f, h - p);
        c.drawRoundRect(body, sw, sw, stroke);
        float dw = w * 0.18f;
        float dh = h * 0.22f;
        c.drawRoundRect(new RectF(w / 2f - dw / 2f, h - p - dh, w / 2f + dw / 2f, h - p), sw / 2f, sw / 2f, stroke);
    }

    private void drawActivity(Canvas c, float w, float h, float p, float sw) {
        // Bar chart (steps/activity)
        float base = h - p;
        float left = p + sw * 0.2f;
        float right = w - p - sw * 0.2f;
        float gap = (right - left) * 0.12f;
        float barW = ((right - left) - gap * 2f) / 3f;
        float[] heights = new float[] { 0.38f, 0.68f, 0.50f };
        for (int i = 0; i < 3; i++) {
            float x = left + i * (barW + gap);
            float top = base - (h - p * 2f) * heights[i];
            RectF r = new RectF(x, top, x + barW, base);
            c.drawRoundRect(r, sw, sw, stroke);
        }
    }

    private void drawSleep(Canvas c, float w, float h, float p, float sw, float cx, float cy) {
        RectF outer = new RectF(p, p, w - p, h - p);
        Paint moon = new Paint(Paint.ANTI_ALIAS_FLAG);
        moon.setStyle(Paint.Style.STROKE);
        moon.setStrokeWidth(sw);
        moon.setColor(color);
        moon.setStrokeCap(Paint.Cap.ROUND);
        moon.setStrokeJoin(Paint.Join.ROUND);
        c.drawArc(outer, 40f, 240f, false, moon);
        RectF inner = new RectF(p + w * 0.18f, p - h * 0.05f, w - p + w * 0.18f, h - p - h * 0.05f);
        c.drawArc(inner, 70f, 160f, false, moon);
        fill.setColor(color);
        c.drawCircle(w * 0.76f, h * 0.30f, sw * 0.55f, fill);
    }

    private void drawPin(Canvas c, float w, float h, float p, float sw) {
        float cx = w / 2f;
        float r = w * 0.24f;
        float cy = h * 0.38f;
        c.drawCircle(cx, cy, r, stroke);
        Path tail = new Path();
        tail.moveTo(cx - r * 0.62f, cy + r * 0.72f);
        tail.lineTo(cx, h - p);
        tail.lineTo(cx + r * 0.62f, cy + r * 0.72f);
        c.drawPath(tail, stroke);
        c.drawCircle(cx, cy, r * 0.32f, fill);
    }

    private void drawBubble(Canvas c, float w, float h, float p, float sw) {
        RectF box = new RectF(p, p + h * 0.06f, w - p, h - p - h * 0.18f);
        c.drawRoundRect(box, w * 0.22f, w * 0.22f, stroke);
        Path tail = new Path();
        tail.moveTo(p + w * 0.26f, box.bottom - sw * 0.4f);
        tail.lineTo(p + w * 0.20f, h - p);
        tail.lineTo(p + w * 0.44f, box.bottom - sw * 0.4f);
        tail.close();
        c.drawPath(tail, fill);
    }

    private void drawProfile(Canvas c, float w, float h, float p, float sw, float cx, float cy) {
        float headR = w * 0.16f;
        c.drawCircle(cx, h * 0.35f, headR, stroke);
        RectF shoulders = new RectF(p, h * 0.58f, w - p, h + h * 0.18f);
        c.drawArc(shoulders, 200f, 140f, false, stroke);
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
