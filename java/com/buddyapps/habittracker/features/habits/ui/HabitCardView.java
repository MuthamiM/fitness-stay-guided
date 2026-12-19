package com.buddyapps.habittracker.features.habits.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.core.Theme;
import com.buddyapps.habittracker.core.Ui;
import com.buddyapps.habittracker.features.habits.Habit;
import com.buddyapps.habittracker.features.habits.HabitStreaks;

/** One habit card matching the mock (402-unit reference design). */
public class HabitCardView extends FrameLayout {

    public interface Listener {
        void onHabitChanged(Habit habit);
        void onRequestDelete(Habit habit);
    }

    private final Habit habit;
    private final int index;
    private final Listener listener;
    private final PillView pill;
    private final CheckCircleView checkCircle;
    private final boolean compact;
    private final float unit;

    public HabitCardView(Context context, final Habit habit, int index, Listener listener) {
        this(context, habit, index, listener, false);
    }

    public HabitCardView(Context context, final Habit habit, int index, Listener listener, boolean compact) {
        super(context);
        this.habit = habit;
        this.index = index;
        this.listener = listener;
        this.compact = compact;
        this.unit = Ui.px(context, 1f);

        float cardHeight = compact ? 64f : (habit.chart == Habit.CHART_HEATMAP ? 160.5f : 166.5f);
        setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.round(cardHeight * unit)));

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.cardColor(index));
        bg.setCornerRadius(10f * unit);
        setBackground(bg);

        float tileTop = compact ? 14f : 8f;

        IconBadgeView icon = new IconBadgeView(context, index);
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(
                Math.round(36f * unit), Math.round(36f * unit));
        iconLp.leftMargin = Math.round(10f * unit);
        iconLp.topMargin = Math.round(tileTop * unit);
        addView(icon, iconLp);

        TextView nameTv = new TextView(context);
        nameTv.setText(habit.name);
        nameTv.setTextColor(Theme.TEXT_PRIMARY);
        nameTv.setTextSize(Ui.sp(context, 15f));
        nameTv.setTypeface(Typeface.DEFAULT_BOLD);
        nameTv.setSingleLine(true);
        nameTv.setEllipsize(TextUtils.TruncateAt.END);
        nameTv.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout.LayoutParams nameLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, Math.round(36f * unit));
        nameLp.leftMargin = Math.round(56f * unit);
        nameLp.topMargin = Math.round(tileTop * unit);
        addView(nameTv, nameLp);

        pill = new PillView(context);
        checkCircle = new CheckCircleView(context);

        if (habit.target > 1) {
            float pillWidth = 153f;
            FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(
                    Math.round(pillWidth * unit), Math.round(43f * unit));
            pillLp.gravity = Gravity.TOP | Gravity.END;
            pillLp.rightMargin = Math.round(10f * unit);
            pillLp.topMargin = Math.round(8f * unit);
            addView(pill, pillLp);
            nameLp.rightMargin = Math.round(175f * unit);
            pill.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggleToday();
                }
            });
        } else {
            FrameLayout.LayoutParams checkLp = new FrameLayout.LayoutParams(
                    Math.round(32f * unit), Math.round(32f * unit));
            checkLp.gravity = Gravity.TOP | Gravity.END;
            checkLp.rightMargin = Math.round(10f * unit);
            checkLp.topMargin = Math.round((tileTop + 2f) * unit);
            addView(checkCircle, checkLp);
            nameLp.rightMargin = Math.round(52f * unit);
            checkCircle.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    toggleToday();
                }
            });
        }
        nameTv.setLayoutParams(nameLp);

        if (!compact) {
            View chart;
            FrameLayout.LayoutParams chartLp;
            if (habit.chart == Habit.CHART_BARS) {
                chart = new BarsView(context, index);
                chartLp = new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, Math.round(93f * unit));
                chartLp.leftMargin = Math.round(8f * unit);
                chartLp.rightMargin = Math.round(8f * unit);
                chartLp.topMargin = Math.round(60f * unit);
            } else if (habit.chart == Habit.CHART_LINE) {
                chart = new LineChartView(context, index);
                chartLp = new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, Math.round(93f * unit));
                chartLp.leftMargin = Math.round(8f * unit);
                chartLp.rightMargin = Math.round(8f * unit);
                chartLp.topMargin = Math.round(60f * unit);
            } else {
                chart = new HeatmapView(context, habit, index);
                chartLp = new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, Math.round(82f * unit));
                chartLp.topMargin = Math.round(57f * unit);
            }
            addView(chart, chartLp);
        }

        setOnLongClickListener(new OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                showDetailsDialog();
                return true;
            }
        });

        refresh();
    }

    public void refresh() {
        String today = DateUtils.today();
        if (habit.target > 1) {
            int count = habit.getCount(today);
            String unitText = habit.unit == null ? "" : habit.unit.trim();
            String label = count + "/" + habit.target;
            if (!unitText.isEmpty()) {
                label = label + " " + unitText;
            }
            pill.setText(label);
        } else {
            checkCircle.setDone(habit.isDoneOn(today), Theme.cardColor(index));
        }
        invalidate();
    }

    private void toggleToday() {
        String today = DateUtils.today();
        if (habit.target > 1) {
            habit.toggleOrIncrement(today);
        } else {
            habit.setDoneOn(today, !habit.isDoneOn(today));
        }
        refresh();
        if (listener != null) {
            listener.onHabitChanged(habit);
        }
    }

    public Habit getHabit() {
        return habit;
    }

    private void showDetailsDialog() {
        String today = DateUtils.today();
        int streak = HabitStreaks.streak(habit, today);
        int completed = HabitStreaks.completedDays(habit);
        String msg = "Current streak: " + streak + " days\nCompleted: " + completed + " days";
        final AlertDialog dialog = new AlertDialog.Builder(getContext())
                .setTitle(habit.name)
                .setMessage(msg)
                .setPositiveButton("Close", null)
                .setNegativeButton("Delete", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                confirmDelete();
            }
        });
    }

    private void confirmDelete() {
        new AlertDialog.Builder(getContext())
                .setTitle("Delete activity")
                .setMessage("Delete \"" + habit.name + "\"? This removes its history too.")
                .setPositiveButton("Delete", (d, w) -> {
                    if (listener != null) listener.onRequestDelete(habit);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Small rounded-square icon badge with a simple glyph. */
    static class IconBadgeView extends View {
        private final int index;
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float unit;

        IconBadgeView(Context context, int index) {
            super(context);
            this.index = index;
            this.unit = Ui.px(context, 1f);
            bgPaint.setColor(0x38FFFFFF); // white 22%
            bgPaint.setStyle(Paint.Style.FILL);
            fgPaint.setColor(0xFFFFFFFF);
            fgPaint.setStyle(Paint.Style.STROKE);
            fgPaint.setStrokeCap(Paint.Cap.ROUND);
            fgPaint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float r = 10f * unit;
            canvas.drawRoundRect(new RectF(0, 0, w, h), r, r, bgPaint);
            fgPaint.setStrokeWidth(1.6f * unit);
            float cx = w / 2f;
            float cy = h / 2f;
            float g = 5f * unit; // glyph half-size
            int kind = Math.abs(index) % 4;
            if (kind == 0) {
                canvas.drawLine(cx - g, cy, cx + g, cy, fgPaint);
                fgPaint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(cx - g, cy, 2.2f * unit, fgPaint);
                canvas.drawCircle(cx + g, cy, 2.2f * unit, fgPaint);
                fgPaint.setStyle(Paint.Style.STROKE);
            } else if (kind == 1) {
                canvas.drawCircle(cx, cy - 1f * unit, 2.5f * unit, fgPaint);
                canvas.drawCircle(cx - 3f * unit, cy + 1.5f * unit, 2.2f * unit, fgPaint);
                canvas.drawCircle(cx + 3f * unit, cy + 1.5f * unit, 2.2f * unit, fgPaint);
            } else if (kind == 2) {
                RectF b = new RectF(cx - g, cy - 4f * unit, cx + g, cy + 4f * unit);
                canvas.drawRoundRect(b, 1.5f * unit, 1.5f * unit, fgPaint);
                canvas.drawLine(cx, cy - 4f * unit, cx, cy + 4f * unit, fgPaint);
            } else {
                Path p = new Path();
                p.moveTo(cx, cy - g);
                p.quadTo(cx + 4.5f * unit, cy + 1f * unit, cx, cy + g);
                p.quadTo(cx - 4.5f * unit, cy + 1f * unit, cx, cy - g);
                p.close();
                canvas.drawPath(p, fgPaint);
            }
        }
    }

    /** Check circle for target==1 habits. */
    static class CheckCircleView extends View {
        private boolean done = false;
        private int cardColor = 0xFFEC3204;
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float unit;

        CheckCircleView(Context context) {
            super(context);
            this.unit = Ui.px(context, 1f);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeCap(Paint.Cap.ROUND);
            strokePaint.setStrokeJoin(Paint.Join.ROUND);
        }

        void setDone(boolean done, int cardColor) {
            this.done = done;
            this.cardColor = cardColor;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float cx = w / 2f;
            float cy = h / 2f;
            float r = Math.min(w, h) / 2f;

            if (done) {
                fillPaint.setStyle(Paint.Style.FILL);
                fillPaint.setColor(0xFFFFFFFF);
                canvas.drawCircle(cx, cy, r, fillPaint);
                strokePaint.setColor(cardColor);
            } else {
                fillPaint.setStyle(Paint.Style.FILL);
                fillPaint.setColor(0x38FFFFFF);
                canvas.drawCircle(cx, cy, r, fillPaint);
                strokePaint.setColor(0x99FFFFFF);
            }
            strokePaint.setStrokeWidth(2f * unit);
            canvas.drawLine(cx - 4.5f * unit, cy + 0.5f * unit, cx - 1.5f * unit, cy + 3.5f * unit, strokePaint);
            canvas.drawLine(cx - 1.5f * unit, cy + 3.5f * unit, cx + 5f * unit, cy - 3.5f * unit, strokePaint);
        }
    }

    /** Pill with progress text and a small pencil badge, as in the mock. */
    static class PillView extends View {
        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pencilBg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pencilPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float unit;
        private String text = "";

        PillView(Context context) {
            super(context);
            this.unit = Ui.px(context, 1f);
            bgPaint.setStyle(Paint.Style.FILL);
            bgPaint.setColor(0x33FFFFFF); // white 20%
            textPaint.setColor(0xFFFFFFFF);
            textPaint.setTextSize(Ui.sp(context, 13f));
            textPaint.setTypeface(Typeface.DEFAULT_BOLD);
            textPaint.setAntiAlias(true);
            pencilBg.setStyle(Paint.Style.FILL);
            pencilBg.setColor(0x33FFFFFF);
            pencilPaint.setStyle(Paint.Style.STROKE);
            pencilPaint.setColor(0xE6FFFFFF);
            pencilPaint.setStrokeCap(Paint.Cap.ROUND);
            pencilPaint.setStrokeWidth(1.6f * unit);
        }

        void setText(String text) {
            this.text = text;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float radius = h / 2f;
            canvas.drawRoundRect(new RectF(0, 0, w, h), radius, radius, bgPaint);

            float pencilCx = w - 23f * unit;
            float pencilCy = h / 2f;
            float pencilR = 13f * unit;
            canvas.drawCircle(pencilCx, pencilCy, pencilR, pencilBg);

            // pencil glyph inside the badge
            float px = pencilCx;
            float py = pencilCy;
            canvas.drawLine(px - 4f * unit, py + 4f * unit, px + 3.5f * unit, py - 3.5f * unit, pencilPaint);
            canvas.drawLine(px - 5f * unit, py + 5f * unit, px - 3f * unit, py + 5f * unit, pencilPaint);

            float textLeft = 14f * unit;
            float textRight = pencilCx - pencilR - 6f * unit;
            float available = textRight - textLeft;
            String shown = text;
            if (textPaint.measureText(shown) > available && available > 0) {
                while (shown.length() > 1 && textPaint.measureText(shown + "..") > available) {
                    shown = shown.substring(0, shown.length() - 1);
                }
                shown = shown + "..";
            }
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float baseline = h / 2f - (fm.ascent + fm.descent) / 2f;
            canvas.drawText(shown, textLeft, baseline, textPaint);
        }
    }
}
