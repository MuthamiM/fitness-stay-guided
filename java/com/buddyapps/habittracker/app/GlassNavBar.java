package com.buddyapps.habittracker.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.buddyapps.habittracker.core.Theme;

/** Floating liquid-glass bottom nav bar with pill items. */
public class GlassNavBar extends FrameLayout {
    public interface Listener {
        void onTabSelected(int tab);
    }

    private static final int TAB_COUNT = 4;
    private final FrameLayout[] cells = new FrameLayout[TAB_COUNT];
    private final FrameLayout[] pills = new FrameLayout[TAB_COUNT];
    private final NavIconView[] icons = new NavIconView[TAB_COUNT];
    private final TextView[] labels = new TextView[TAB_COUNT];
    private final LinearLayout row;

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private int selected = 0;
    private boolean compact = false;
    private Listener listener;

    public GlassNavBar(Context context) {
        super(context);
        setWillNotDraw(false);
        setClipToPadding(false);
        setClipChildren(false);

        bgPaint.setStyle(Paint.Style.FILL);
        bgPaint.setColor(Theme.GLASS);

        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(dp(1));
        // Border reads as a subtle light edge on dark glass, dark edge on light glass.
        borderPaint.setColor(Theme.isDark() ? Color.argb(51, 255, 255, 255) : Color.argb(38, 0, 0, 0));

        // soft shadow
        setLayerType(LAYER_TYPE_SOFTWARE, null);

        row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL | Gravity.CENTER_HORIZONTAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        FrameLayout.LayoutParams rowLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
        rowLp.gravity = Gravity.CENTER;
        // No gap: the pills sit flush inside the outer glass shell.
        rowLp.leftMargin = 0;
        rowLp.rightMargin = 0;
        row.setLayoutParams(rowLp);
        addView(row);

        String[] names = new String[] { "Home", "Steps", "Sleep", "Profile" };
        int[] kinds = new int[] { NavIconView.ICON_HOME, NavIconView.ICON_ACTIVITY, NavIconView.ICON_SLEEP, NavIconView.ICON_PROFILE };
        for (int i = 0; i < TAB_COUNT; i++) {
            final int tab = i;
            FrameLayout cell = new FrameLayout(context);
            cell.setClipChildren(false);
            cell.setClipToPadding(false);
            LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
            if (i > 0) {
                cellLp.leftMargin = dp(2);
            }
            cell.setLayoutParams(cellLp);

            final FrameLayout pill = new FrameLayout(context);
            FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(dp(44), dp(38));
            pillLp.gravity = Gravity.CENTER;
            pill.setLayoutParams(pillLp);
            pill.setClickable(true);
            pill.setFocusable(true);
            pill.setClipChildren(true);
            pill.setClipToPadding(true);

            LinearLayout inner = new LinearLayout(context);
            inner.setOrientation(LinearLayout.HORIZONTAL);
            inner.setGravity(Gravity.CENTER);
            inner.setClipChildren(true);
            inner.setClipToPadding(true);
            FrameLayout.LayoutParams innerLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            inner.setLayoutParams(innerLp);
            pill.addView(inner);

            NavIconView icon = new NavIconView(context, kinds[i]);
            LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(19), dp(19));
            icon.setLayoutParams(iconLp);
            icon.setPivotX(dpF(9.5f));
            icon.setPivotY(dpF(9.5f));
            inner.addView(icon);
            icons[i] = icon;

            TextView label = new TextView(context);
            label.setText(names[i]);
            label.setTextSize(10.5f);
            label.setSingleLine(true);
            label.setGravity(Gravity.CENTER_VERTICAL);
            label.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            llp.leftMargin = dp(5);
            label.setLayoutParams(llp);
            label.setAlpha(0f);
            label.setScaleX(0.85f);
            label.setScaleY(0.85f);
            label.setVisibility(View.GONE);
            inner.addView(label);
            labels[i] = label;

            pill.setOnTouchListener(new OnTouchListener() {
                @Override
                public boolean onTouch(View v, MotionEvent e) {
                    switch (e.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            v.animate().cancel();
                            v.animate().scaleX(0.94f).scaleY(0.94f)
                                    .setDuration(90).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
                            v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
                            break;
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            v.animate().cancel();
                            v.animate().scaleX(1f).scaleY(1f)
                                    .setDuration(260).setInterpolator(new OvershootInterpolator(2.4f)).start();
                            break;
                        default:
                            break;
                    }
                    return false;
                }
            });
            pill.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectTab(tab, true);
                }
            });
            pill.setOnLongClickListener(new OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    if (compact) {
                        Toast.makeText(getContext(), names[tab], Toast.LENGTH_SHORT).show();
                        return true;
                    }
                    return false;
                }
            });

            cell.addView(pill);
            cells[i] = cell;
            pills[i] = pill;
            row.addView(cell);
        }

        post(new Runnable() {
            @Override
            public void run() {
                applySelection(selected, false);
            }
        });
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public int getSelected() {
        return selected;
    }

    public void setSelected(int tab) {
        selectTab(tab, false);
    }

    public void setCompact(boolean compact, boolean animate) {
        if (this.compact == compact) {
            // Still ensure visuals match current selection/mode.
            applySelection(selected, false);
            return;
        }
        this.compact = compact;
        applySelection(selected, animate);
    }

    public boolean isCompact() {
        return compact;
    }

    private void selectTab(int tab, boolean notify) {
        if (tab < 0 || tab >= TAB_COUNT) return;
        selected = tab;
        applySelection(tab, true);
        if (notify && listener != null) {
            listener.onTabSelected(tab);
        }
    }

    private void applySelection(int tab, boolean animate) {
        selected = tab;
        for (int i = 0; i < TAB_COUNT; i++) {
            boolean sel = (i == tab);
            stylePill(i, sel, animate);
        }
    }

    private void stylePill(final int index, boolean sel, boolean animate) {
        final FrameLayout pill = pills[index];
        final TextView label = labels[index];
        final NavIconView icon = icons[index];

        int targetWidth;
        int targetHeight = dp(38);
        float targetLabelAlpha;
        float targetLabelScale;
        int iconColor = sel ? Theme.ACCENT : Theme.TEXT_TERTIARY;

        if (compact) {
            targetWidth = dp(34);
            targetHeight = dp(34);
            targetLabelAlpha = 0f;
            targetLabelScale = 0.85f;
            label.setVisibility(View.GONE);
            pill.setBackground(makePillBg(sel, true));
        } else {
            targetWidth = dp(sel ? 92 : 44);
            targetLabelAlpha = sel ? 1f : 0f;
            targetLabelScale = sel ? 1f : 0.85f;
            pill.setBackground(makePillBg(sel, false));
            if (sel) {
                label.setVisibility(View.VISIBLE);
            }
        }

        icon.setSelected(sel, iconColor);
        label.setTextColor(sel ? Theme.ACCENT : Theme.TEXT_TERTIARY);
        // Unselected labels hidden in standard mode; selected uses the accent colour.
        float iconScale = sel ? 1.08f : 1f;
        if (animate) {
            animateWidth(pill, targetWidth, targetHeight);
            icon.animate().scaleX(iconScale).scaleY(iconScale).setDuration(180).start();
            if (!compact) {
                if (sel) {
                    label.setVisibility(View.VISIBLE);
                    label.animate().alpha(targetLabelAlpha).scaleX(targetLabelScale).scaleY(targetLabelScale).setDuration(220).start();
                } else {
                    label.animate().alpha(0f).scaleX(0.85f).scaleY(0.85f).setDuration(110).withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            if (selected != index && !compact) {
                                label.setVisibility(View.GONE);
                            }
                        }
                    }).start();
                }
            } else {
                label.animate().cancel();
                label.setAlpha(0f);
                label.setVisibility(View.GONE);
            }
        } else {
            ViewGroup.LayoutParams lp = pill.getLayoutParams();
            lp.width = targetWidth;
            lp.height = targetHeight;
            pill.setLayoutParams(lp);
            icon.setScaleX(iconScale);
            icon.setScaleY(iconScale);
            label.animate().cancel();
            label.setAlpha(targetLabelAlpha);
            label.setScaleX(targetLabelScale);
            label.setScaleY(targetLabelScale);
            label.setVisibility((!compact && sel) ? View.VISIBLE : View.GONE);
        }
    }

    private void animateWidth(final View view, final int targetWidth, final int targetHeight) {
        final ViewGroup.LayoutParams lp = view.getLayoutParams();
        final int startWidth = lp.width > 0 ? lp.width : targetWidth;
        if (startWidth == targetWidth) {
            lp.height = targetHeight;
            view.setLayoutParams(lp);
            return;
        }
        ValueAnimator a = ValueAnimator.ofInt(startWidth, targetWidth);
        a.setDuration(230);
        // Decelerate: an overshooting width briefly grew past the bar edge.
        a.setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f));
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                int w = (int) animation.getAnimatedValue();
                if (targetWidth >= startWidth) {
                    w = Math.min(w, targetWidth);
                } else {
                    w = Math.max(w, targetWidth);
                }
                lp.width = w;
                lp.height = targetHeight;
                view.setLayoutParams(lp);
            }
        });
        a.start();
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        float r = dp(19);
        RectF rect = new RectF(dp(1), dp(1), getWidth() - dp(1), getHeight() - dp(1));

        // shadow (software layer)
        bgPaint.setShadowLayer(dp(8), 0, dp(3), Color.argb(90, 0, 0, 0));
        canvas.drawRoundRect(rect, r, r, bgPaint);
        bgPaint.clearShadowLayer();

        // base fill
        bgPaint.setColor(Theme.GLASS);
        canvas.drawRoundRect(rect, r, r, bgPaint);

        // top gradient white 14% -> 6%
        Paint grad = new Paint(Paint.ANTI_ALIAS_FLAG);
        grad.setShader(new LinearGradient(0, 0, 0, getHeight(),
                Color.argb(44, 255, 255, 255), Color.argb(10, 255, 255, 255), Shader.TileMode.CLAMP));
        canvas.drawRoundRect(rect, r, r, grad);

        // border
        canvas.drawRoundRect(rect, r, r, borderPaint);

        // iOS "liquid glass": broad specular sheen across the upper half
        Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG);
        sheen.setShader(new LinearGradient(rect.left, rect.top, rect.right, rect.top + getHeight() * 0.7f,
                new int[] { Color.argb(70, 255, 255, 255), Color.argb(18, 255, 255, 255), Color.TRANSPARENT },
                new float[] { 0f, 0.45f, 1f }, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(rect, r, r, sheen);

        // refraction rim: a soft dark edge at the bottom inside the glass
        Paint inner = new Paint(Paint.ANTI_ALIAS_FLAG);
        inner.setStyle(Paint.Style.STROKE);
        inner.setStrokeWidth(dp(2));
        inner.setShader(new LinearGradient(0, rect.bottom - getHeight() * 0.5f, 0, rect.bottom,
                Color.TRANSPARENT, Color.argb(90, 0, 0, 0), Shader.TileMode.CLAMP));
        canvas.drawRoundRect(new RectF(rect.left + dp(1), rect.top + dp(1), rect.right - dp(1), rect.bottom - dp(1)), r, r, inner);

        // inner top highlight (1px)
        Paint topHl = new Paint(Paint.ANTI_ALIAS_FLAG);
        topHl.setStyle(Paint.Style.STROKE);
        topHl.setStrokeWidth(dp(1));
        topHl.setColor(Theme.isDark() ? Color.argb(77, 255, 255, 255) : Color.argb(40, 0, 0, 0));
        canvas.drawLine(rect.left + r * 0.6f, rect.top + dpF(1.5f), rect.right - r * 0.6f, rect.top + dpF(1.5f), topHl);

        super.dispatchDraw(canvas);
    }

    private GradientDrawable makePillBg(boolean selected, boolean compactMode) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(compactMode ? dp(17) : dp(19));
        if (!selected) {
            d.setColor(Color.TRANSPARENT);
            d.setStroke(0, Color.TRANSPARENT);
        } else {
            // ACCENT at 18% fill + 1dp ACCENT at 45% border (DESIGN-V3 section 2).
            int fill = (Theme.ACCENT & 0x00FFFFFF) | 0x2E000000; // 18% alpha
            int border = (Theme.ACCENT & 0x00FFFFFF) | 0x73000000; // 45% alpha
            d.setColor(fill);
            d.setStroke(dp(1), border);
        }
        return d;
    }

    private int dp(int value) {
        float density = getResources().getDisplayMetrics().density;
        return Math.round(value * density);
    }

    private float dpF(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
