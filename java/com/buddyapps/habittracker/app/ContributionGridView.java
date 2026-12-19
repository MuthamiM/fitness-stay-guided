package com.buddyapps.habittracker.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Toast;

import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.core.Theme;
import com.buddyapps.habittracker.data.StepsDao;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;

/**
 * GitHub-style contribution dot grid: weeks x 7 rows, Monday first.
 * All layout and colour work happens on data/size changes; onDraw allocates nothing.
 */
public class ContributionGridView extends View {
    private static final int ROWS = 7;

    private final Paint cellPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint monthPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint weekdayPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint captionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final int[] bucketColors = new int[5];
    private int[] monthLabelAt = new int[0];
    private String[] monthLabelText = new String[0];
    private float[] monthLabelX = new float[0];

    private String[] dates;
    private int[] steps;
    private boolean[] future;
    private int todayIndex = -1;
    private int weeks = 20;
    private boolean hasData = false;

    private float cell;
    private float gap;
    private float gridLeft;
    private float gridTop;
    private float labelBand;
    private float captionBand;
    private float[] colX = new float[0];
    private float[] rowY = new float[ROWS];
    private float leftGutter;
    private boolean geometryReady = false;

    private final SimpleDateFormat monthFormat = new SimpleDateFormat("MMM", Locale.getDefault());
    private final SimpleDateFormat dayFormat = new SimpleDateFormat("MMM d", Locale.getDefault());
    private final SimpleDateFormat parseFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
    private final String emptyText = "No step data yet";
    private final String[] weekdayText = new String[] { "M", "", "W", "", "F", "", "" };

    public ContributionGridView(Context context) {
        super(context);
        setWillNotDraw(false);

        float density = context.getResources().getDisplayMetrics().density;
        gap = 3f * density;
        labelBand = 16f * density;
        captionBand = 0f;
        leftGutter = 6f * density;

        monthPaint.setColor(Theme.TEXT_TERTIARY);
        monthPaint.setTextSize(11f * density);
        monthPaint.setTypeface(Typeface.DEFAULT);
        monthPaint.setTextAlign(Paint.Align.LEFT);

        weekdayPaint.setColor(Theme.TEXT_TERTIARY);
        weekdayPaint.setTextSize(11f * density);
        weekdayPaint.setTypeface(Typeface.DEFAULT);
        weekdayPaint.setTextAlign(Paint.Align.LEFT);
        leftGutter = 6f * density + weekdayPaint.measureText("M");

        captionPaint.setColor(Theme.TEXT_TERTIARY);
        captionPaint.setTextSize(11f * density);
        captionPaint.setTypeface(Typeface.DEFAULT);
        captionPaint.setTextAlign(Paint.Align.LEFT);

        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(1f * density);
        ringPaint.setColor(0x66FFFFFF); // TEXT_PRIMARY 40%

        cellPaint.setStyle(Paint.Style.FILL);
        rebuildBuckets();
    }

    private void rebuildBuckets() {
        bucketColors[0] = Theme.SURFACE_HI;
        bucketColors[1] = Theme.blend(Theme.SURFACE, Theme.ACCENT, 0.20f);
        bucketColors[2] = Theme.blend(Theme.SURFACE, Theme.ACCENT, 0.40f);
        bucketColors[3] = Theme.blend(Theme.SURFACE, Theme.ACCENT, 0.65f);
        bucketColors[4] = Theme.ACCENT;
    }

    /** Loads the last 20 (or 16 on narrow screens) weeks ending this week. */
    public void setData(StepsDao dao, String today) {
        int widthDp = Math.round(getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density);
        weeks = widthDp < 360 ? 16 : 20;
        int totalDays = weeks * ROWS;

        int daysSinceMonday = 0;
        try {
            Date d = parseFormat.parse(today);
            if (d != null) {
                java.util.Calendar cal = java.util.Calendar.getInstance();
                cal.setTime(d);
                int dow = cal.get(java.util.Calendar.DAY_OF_WEEK); // Sunday = 1
                daysSinceMonday = (dow + 5) % 7; // Monday = 0
            }
        } catch (Exception ignored) { }
        int futureCount = 6 - daysSinceMonday;
        todayIndex = totalDays - 1 - futureCount;

        dates = new String[totalDays];
        steps = new int[totalDays];
        future = new boolean[totalDays];

        String start = DateUtils.addDays(today, -todayIndex);
        HashMap<String, Integer> counts = dao.countsBetween(start, today);
        hasData = false;
        for (int i = 0; i < totalDays; i++) {
            String day = DateUtils.addDays(start, i);
            dates[i] = day;
            future[i] = i > todayIndex;
            if (!future[i]) {
                Integer v = counts.get(day);
                steps[i] = v == null ? 0 : v.intValue();
                if (steps[i] > 0) hasData = true;
            }
        }
        cell = 0f;
        geometryReady = false;
        requestLayout();
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            width = Math.round(weeks * (12f * getResources().getDisplayMetrics().density)
                    + (weeks - 1) * gap + leftGutter);
        }
        measureGeometry(width);
        int height = Math.round(labelBand + gridHeight() + captionBand + dp(2));
        setMeasuredDimension(width, height);
    }

    private float gridHeight() {
        return ROWS * cell + (ROWS - 1) * gap;
    }

    private void measureGeometry(int width) {
        if (dates == null) return;
        float maxCell = 12f * getResources().getDisplayMetrics().density;
        float usable = width - leftGutter - (weeks - 1) * gap;
        float computed = usable / weeks;
        if (computed > maxCell) computed = maxCell;
        if (computed < 1f) computed = 1f;
        cell = computed;
        captionBand = hasData ? 0f : 16f * getResources().getDisplayMetrics().density;

        gridLeft = leftGutter;
        gridTop = labelBand;
        if (colX.length != weeks) colX = new float[weeks];
        for (int i = 0; i < weeks; i++) {
            colX[i] = gridLeft + i * (cell + gap);
        }
        for (int r = 0; r < ROWS; r++) {
            rowY[r] = gridTop + r * (cell + gap);
        }
        buildMonthLabels(width);
        geometryReady = true;
    }

    private void buildMonthLabels(int width) {
        if (dates == null) return;
        monthLabelAt = new int[5];
        monthLabelText = new String[5];
        monthLabelX = new float[5];
        int count = 0;
        int previousMonth = -1;
        float lastRight = -10000f;
        for (int i = 0; i < weeks && count < 5; i++) {
            String day = dates[i * ROWS];
            if (day == null) continue;
            int month = monthOf(day);
            if (month == previousMonth) continue;
            previousMonth = month;
            String label = monthFormat.format(parse(day));
            float x = colX[i];
            float textWidth = monthPaint.measureText(label);
            if (x + textWidth > width) continue;
            if (x < lastRight + dp(4)) continue;
            monthLabelAt[count] = i;
            monthLabelText[count] = label;
            monthLabelX[count] = x;
            lastRight = x + textWidth;
            count++;
        }
    }

    private int monthOf(String day) {
        Date d = parse(day);
        if (d == null) return -1;
        java.util.Calendar cal = java.util.Calendar.getInstance();
        cal.setTime(d);
        return cal.get(java.util.Calendar.MONTH);
    }

    private Date parse(String day) {
        try { return parseFormat.parse(day); } catch (Exception e) { return null; }
    }

    private int bucket(int value) {
        if (value <= 0) return 0;
        if (value < 3000) return 1;
        if (value < 6000) return 2;
        if (value < 10000) return 3;
        return 4;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!geometryReady || dates == null) return;
        float radius = 3f * getResources().getDisplayMetrics().density;

        for (int i = 0; i < dates.length; i++) {
            if (future[i]) continue;
            float left = colX[i / ROWS];
            float top = rowY[i % ROWS];
            cellPaint.setColor(bucketColors[bucket(steps[i])]);
            canvas.drawRoundRect(left, top, left + cell, top + cell, radius, radius, cellPaint);
            if (i == todayIndex) {
                float inset = ringPaint.getStrokeWidth() / 2f;
                canvas.drawRoundRect(left + inset, top + inset,
                        left + cell - inset, top + cell - inset, radius, radius, ringPaint);
            }
        }

        float monthBaseline = monthPaint.getTextSize();
        for (int i = 0; i < monthLabelText.length; i++) {
            if (monthLabelText[i] == null) continue;
            canvas.drawText(monthLabelText[i], monthLabelX[i], monthBaseline, monthPaint);
        }

        for (int r = 0; r < ROWS; r++) {
            if (weekdayText[r].length() == 0) continue;
            float baseline = rowY[r] + cell / 2f + weekdayPaint.getTextSize() * 0.36f;
            canvas.drawText(weekdayText[r], dp(0), baseline, weekdayPaint);
        }

        if (!hasData) {
            float baseline = gridTop + gridHeight() + dp(11);
            canvas.drawText(emptyText, gridLeft, baseline, captionPaint);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() != MotionEvent.ACTION_UP) {
            return event.getAction() == MotionEvent.ACTION_DOWN;
        }
        if (!geometryReady || dates == null) return false;
        float x = event.getX();
        float y = event.getY();
        if (x < gridLeft || y < gridTop) return false;
        int col = (int) ((x - gridLeft) / (cell + gap));
        int row = (int) ((y - gridTop) / (cell + gap));
        if (col < 0 || col >= weeks || row < 0 || row >= ROWS) return false;
        float cellLeft = colX[col];
        float cellTop = rowY[row];
        if (x > cellLeft + cell || y > cellTop + cell) return false;
        int index = col * ROWS + row;
        if (index >= dates.length || future[index]) return false;
        performClick();
        String label = dayFormat.format(parse(dates[index]));
        Toast.makeText(getContext(), label + " \u00b7 " + FormatUtils.grouped(steps[index]) + " steps",
                Toast.LENGTH_SHORT).show();
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        setAlpha(0f);
        animate().alpha(1f).setDuration(80).start();
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
