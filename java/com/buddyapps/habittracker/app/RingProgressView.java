package com.buddyapps.habittracker.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import com.buddyapps.habittracker.core.Theme;

/** Circular progress ring with optional two-stop gradient. */
public class RingProgressView extends View {
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint progress = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF();

    private float ratio = 0f;
    private int startColor = Theme.ACCENT;
    private int endColor = Theme.ACCENT_DIM;
    private boolean gradient = false;
    private ValueAnimator animator;

    public RingProgressView(Context context) {
        super(context);
        track.setStyle(Paint.Style.STROKE);
        track.setColor(Theme.SURFACE_HI);
        track.setStrokeCap(Paint.Cap.ROUND);
        progress.setStyle(Paint.Style.STROKE);
        progress.setColor(Theme.ACCENT);
        progress.setStrokeCap(Paint.Cap.ROUND);
    }

    public void setColors(int trackColor, int progressColor) {
        track.setColor(trackColor);
        progress.setColor(progressColor);
        gradient = false;
        invalidate();
    }

    /** Gradient runs ACCENT_DIM -> ACCENT across the ring. */
    public void setGradient(int start, int end) {
        startColor = start;
        endColor = end;
        gradient = true;
        rebuildShader();
        invalidate();
    }

    public void setRatio(float ratio) {
        if (animator != null) animator.cancel();
        this.ratio = clamp(ratio);
        invalidate();
    }

    /** Animates from the current value to the target in 600 ms. */
    public void animateRatio(float target) {
        final float to = clamp(target);
        final float from = ratio;
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(from, to);
        animator.setDuration(600);
        animator.setInterpolator(new DecelerateInterpolator(1.4f));
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                ratio = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        animator.start();
    }

    private float clamp(float value) {
        if (value < 0f) return 0f;
        if (value > 1f) return 1f;
        return value;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        rebuildShader();
    }

    private void rebuildShader() {
        int w = getWidth();
        int h = getHeight();
        if (!gradient || w <= 0 || h <= 0) {
            progress.setShader(null);
            return;
        }
        progress.setShader(new LinearGradient(0, 0, w, h,
                new int[] { startColor, endColor }, null, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float size = Math.min(w, h);
        float stroke = dp(10);
        float pad = stroke / 2f + dp(2);
        float left = (w - size) / 2f + pad;
        float top = (h - size) / 2f + pad;
        arc.set(left, top, left + size - pad * 2, top + size - pad * 2);
        track.setStrokeWidth(stroke);
        progress.setStrokeWidth(stroke);
        canvas.drawArc(arc, -90f, 360f, false, track);
        if (ratio > 0f) {
            canvas.drawArc(arc, -90f, 360f * ratio, false, progress);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }
}
