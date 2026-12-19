package com.buddyapps.habittracker.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/** Small line icons used by the Summary cards (no emoji, drawn with paths). */
public class GlyphView extends View {
    public static final int WALK = 0;
    public static final int FLAME = 1;
    public static final int CLOCK = 2;
    public static final int PIN = 3;
    public static final int MOON = 4;
    public static final int HEART = 5;
    public static final int BADGE = 6;
    public static final int PERSON = 7;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF oval = new RectF();
    private int type = WALK;
    private int color = 0xFFFFFFFF;

    public GlyphView(Context c) {
        super(c);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
    }

    public void setGlyph(int type, int color) {
        this.type = type;
        this.color = color;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float s = Math.min(getWidth(), getHeight());
        if (s <= 0f) return;
        float l = (getWidth() - s) / 2f;
        float t = (getHeight() - s) / 2f;
        paint.setColor(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.2f, s * 0.095f));
        float cx = l + s / 2f;
        float cy = t + s / 2f;
        float r = s * 0.5f;

        switch (type) {
            case FLAME: {
                path.reset();
                path.moveTo(cx, t + s * 0.10f);
                path.cubicTo(cx + s * 0.30f, t + s * 0.34f, cx + s * 0.34f, t + s * 0.52f, cx + s * 0.26f, t + s * 0.68f);
                path.cubicTo(cx + s * 0.38f, t + s * 0.64f, cx + s * 0.40f, t + s * 0.56f, cx + s * 0.40f, t + s * 0.56f);
                path.cubicTo(cx + s * 0.48f, t + s * 0.74f, cx + s * 0.30f, t + s * 0.92f, cx, t + s * 0.92f);
                path.cubicTo(cx - s * 0.30f, t + s * 0.92f, cx - s * 0.34f, t + s * 0.62f, cx - s * 0.16f, t + s * 0.46f);
                path.cubicTo(cx - s * 0.10f, t + s * 0.40f, cx - s * 0.06f, t + s * 0.26f, cx, t + s * 0.10f);
                canvas.drawPath(path, paint);
                break;
            }
            case CLOCK: {
                oval.set(cx - r * 0.78f, cy - r * 0.78f, cx + r * 0.78f, cy + r * 0.78f);
                canvas.drawOval(oval, paint);
                canvas.drawLine(cx, cy - r * 0.40f, cx, cy, paint);
                canvas.drawLine(cx, cy, cx + r * 0.42f, cy + r * 0.10f, paint);
                break;
            }
            case PIN: {
                path.reset();
                path.moveTo(cx, t + s * 0.96f);
                path.cubicTo(cx, t + s * 0.96f, cx - s * 0.36f, t + s * 0.56f, cx - s * 0.36f, t + s * 0.38f);
                path.cubicTo(cx - s * 0.36f, t + s * 0.16f, cx - s * 0.20f, t + s * 0.04f, cx, t + s * 0.04f);
                path.cubicTo(cx + s * 0.20f, t + s * 0.04f, cx + s * 0.36f, t + s * 0.16f, cx + s * 0.36f, t + s * 0.38f);
                path.cubicTo(cx + s * 0.36f, t + s * 0.56f, cx, t + s * 0.96f, cx, t + s * 0.96f);
                canvas.drawPath(path, paint);
                canvas.drawCircle(cx, t + s * 0.38f, s * 0.11f, paint);
                break;
            }
            case MOON: {
                int layer = canvas.saveLayer(0, 0, getWidth(), getHeight(), null);
                oval.set(cx - r * 0.72f, cy - r * 0.72f, cx + r * 0.72f, cy + r * 0.72f);
                canvas.drawOval(oval, paint);
                Paint cutter = new Paint(Paint.ANTI_ALIAS_FLAG);
                cutter.setStyle(Paint.Style.FILL);
                cutter.setColor(color);
                cutter.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR));
                oval.set(cx - r * 0.30f, cy - r * 0.86f, cx + r * 0.90f, cy + r * 0.40f);
                canvas.drawOval(oval, cutter);
                canvas.restoreToCount(layer);
                break;
            }
            case HEART: {
                path.reset();
                path.moveTo(cx, t + s * 0.85f);
                path.cubicTo(cx - s * 0.52f, t + s * 0.50f, cx - s * 0.34f, t + s * 0.14f, cx, t + s * 0.34f);
                path.cubicTo(cx + s * 0.34f, t + s * 0.14f, cx + s * 0.52f, t + s * 0.50f, cx, t + s * 0.85f);
                canvas.drawPath(path, paint);
                break;
            }
            case BADGE: {
                oval.set(cx - r * 0.70f, cy - r * 0.70f, cx + r * 0.70f, cy + r * 0.70f);
                canvas.drawOval(oval, paint);
                oval.set(cx - r * 0.38f, cy - r * 0.38f, cx + r * 0.38f, cy + r * 0.38f);
                canvas.drawOval(oval, paint);
                canvas.drawLine(cx - r * 0.22f, cy, cx, cy - r * 0.24f, paint);
                canvas.drawLine(cx, cy - r * 0.24f, cx + r * 0.22f, cy, paint);
                break;
            }
            case PERSON:
            case WALK:
            default: {
                float headR = s * 0.10f;
                canvas.drawCircle(cx - s * 0.02f, t + s * 0.16f, headR, paint);
                // torso
                canvas.drawLine(cx - s * 0.02f, t + s * 0.27f, cx - s * 0.06f, t + s * 0.56f, paint);
                if (type == PERSON) {
                    // standing, arms straight down
                    canvas.drawLine(cx - s * 0.16f, t + s * 0.36f, cx - s * 0.14f, t + s * 0.60f, paint);
                    canvas.drawLine(cx + s * 0.10f, t + s * 0.36f, cx + s * 0.08f, t + s * 0.60f, paint);
                    canvas.drawLine(cx - s * 0.06f, t + s * 0.56f, cx - s * 0.16f, t + s * 0.90f, paint);
                    canvas.drawLine(cx - s * 0.06f, t + s * 0.56f, cx + s * 0.06f, t + s * 0.90f, paint);
                } else {
                    canvas.drawLine(cx - s * 0.02f, t + s * 0.36f, cx - s * 0.20f, t + s * 0.48f, paint);
                    canvas.drawLine(cx - s * 0.02f, t + s * 0.36f, cx + s * 0.16f, t + s * 0.44f, paint);
                    canvas.drawLine(cx - s * 0.06f, t + s * 0.56f, cx - s * 0.24f, t + s * 0.88f, paint);
                    canvas.drawLine(cx - s * 0.06f, t + s * 0.56f, cx + s * 0.14f, t + s * 0.82f, paint);
                }
                break;
            }
        }
    }
}
