package com.buddyapps.habittracker.app;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.core.Theme;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/** Date + optional time window filter dialog (dark themed, no XML). */
public final class DateTimeFilterDialog {
    private DateTimeFilterDialog() {}

    public static class Config {
        public String fromDay;
        public String toDay;
        public int startMinute = 0;   // 0..1439
        public int endMinute = 23 * 60 + 59;
        public boolean useTime = false;
        /** "date" (steps/sleep day range) or "datetime" (places by ts). */
        public String mode = "date";

        public static Config defaults() {
            Config c = new Config();
            c.toDay = DateUtils.today();
            c.fromDay = DateUtils.addDays(c.toDay, -29);
            c.startMinute = 0;
            c.endMinute = 23 * 60 + 59;
            c.useTime = false;
            c.mode = "date";
            return c;
        }
    }

    public interface Callback {
        void onApply(Config config);
        void onClear();
    }

    public static void show(final Context ctx, final Config initial, final Callback cb) {
        final Config c = new Config();
        Config src = initial == null ? Config.defaults() : initial;
        c.fromDay = src.fromDay;
        c.toDay = src.toDay;
        c.startMinute = src.startMinute;
        c.endMinute = src.endMinute;
        c.useTime = src.useTime;
        c.mode = src.mode;
        if (c.fromDay == null || c.fromDay.isEmpty()) c.fromDay = DateUtils.addDays(DateUtils.today(), -29);
        if (c.toDay == null || c.toDay.isEmpty()) c.toDay = DateUtils.today();

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(ctx, 16);
        root.setPadding(pad, dp(ctx, 8), pad, dp(ctx, 4));
        scroll.addView(root);

        final TextView fromValue = valueRow(ctx, root, "From date");
        final TextView toValue = valueRow(ctx, root, "To date");
        bindDate(fromValue, c.fromDay);
        bindDate(toValue, c.toDay);

        fromValue.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                pickDate(ctx, c.fromDay, new DatePick() {
                    @Override public void onPicked(String day) { c.fromDay = day; bindDate(fromValue, day); }
                });
            }
        });
        toValue.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                pickDate(ctx, c.toDay, new DatePick() {
                    @Override public void onPicked(String day) { c.toDay = day; bindDate(toValue, day); }
                });
            }
        });

        final CheckBox useTime = new CheckBox(ctx);
        useTime.setText("Apply time window");
        useTime.setTextColor(Theme.TEXT_PRIMARY);
        useTime.setChecked(c.useTime);
        LinearLayout.LayoutParams cblp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cblp.topMargin = dp(ctx, 14);
        useTime.setLayoutParams(cblp);
        root.addView(useTime);

        final LinearLayout timeBox = new LinearLayout(ctx);
        timeBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(timeBox);

        final TextView startValue = valueRow(ctx, timeBox, "Start time");
        final TextView endValue = valueRow(ctx, timeBox, "End time");
        bindTime(startValue, c.startMinute);
        bindTime(endValue, c.endMinute);
        startValue.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                pickTime(ctx, c.startMinute, new TimePick() {
                    @Override public void onPicked(int minute) { c.startMinute = minute; bindTime(startValue, minute); }
                });
            }
        });
        endValue.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                pickTime(ctx, c.endMinute, new TimePick() {
                    @Override public void onPicked(int minute) { c.endMinute = minute; bindTime(endValue, minute); }
                });
            }
        });

        timeBox.setVisibility(c.useTime ? View.VISIBLE : View.GONE);
        useTime.setOnCheckedChangeListener((buttonView, isChecked) -> {
            c.useTime = isChecked;
            timeBox.setVisibility(isChecked ? View.VISIBLE : View.GONE);
        });

        TextView hint = new TextView(ctx);
        hint.setText("Tip: if start is later than end, the window crosses midnight.");
        hint.setTextColor(Theme.TEXT_TERTIARY);
        hint.setTextSize(Theme.T_MICRO);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(ctx, 10);
        hint.setLayoutParams(hlp);
        root.addView(hint);

        new AlertDialog.Builder(ctx, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Filter")
                .setView(scroll)
                .setPositiveButton("Apply", (d, w) -> {
                    // normalize: from <= to
                    if (c.fromDay != null && c.toDay != null && c.fromDay.compareTo(c.toDay) > 0) {
                        String tmp = c.fromDay; c.fromDay = c.toDay; c.toDay = tmp;
                    }
                    if (cb != null) cb.onApply(c);
                })
                .setNeutralButton("Clear", (d, w) -> { if (cb != null) cb.onClear(); })
                .setNegativeButton("Cancel", null)
                .show();
    }

    public static String summary(Config c) {
        if (c == null) return "All";
        String range = safeDay(c.fromDay) + " to " + safeDay(c.toDay);
        if (c.useTime) {
            range += "  " + fmtTime(c.startMinute) + "-" + fmtTime(c.endMinute);
        }
        return range;
    }

    public static boolean isActive(Config c) { return c != null; }

    private interface DatePick { void onPicked(String day); }
    private interface TimePick { void onPicked(int minute); }

    private static void pickDate(Context ctx, String current, final DatePick pick) {
        Calendar cal = dayToCal(current);
        new DatePickerDialog(ctx, (view, year, month, dayOfMonth) -> {
            String day = String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, dayOfMonth);
            pick.onPicked(day);
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show();
    }

    private static void pickTime(Context ctx, int minute, final TimePick pick) {
        int h = Math.max(0, Math.min(23, minute / 60));
        int m = Math.max(0, Math.min(59, minute % 60));
        new TimePickerDialog(ctx, (view, hourOfDay, minute1) -> pick.onPicked(hourOfDay * 60 + minute1), h, m, true).show();
    }

    private static TextView valueRow(Context ctx, LinearLayout root, String label) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 48));
        rlp.topMargin = dp(ctx, 6);
        row.setLayoutParams(rlp);
        root.addView(row);

        TextView l = new TextView(ctx);
        l.setText(label);
        l.setTextColor(Theme.TEXT_SECONDARY);
        l.setTextSize(Theme.T_CAPTION);
        row.addView(l, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView v = new TextView(ctx);
        v.setTextColor(Theme.TEXT_PRIMARY);
        v.setTextSize(Theme.T_BODY);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setGravity(Gravity.END);
        v.setPadding(dp(ctx, 10), dp(ctx, 8), dp(ctx, 10), dp(ctx, 8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.SURFACE_HI);
        bg.setCornerRadius(dp(ctx, 10));
        v.setBackground(bg);
        row.addView(v, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return v;
    }

    private static void bindDate(TextView v, String day) { v.setText(safeDay(day)); }
    private static void bindTime(TextView v, int minute) { v.setText(fmtTime(minute)); }

    private static String safeDay(String day) {
        if (day == null || day.isEmpty()) return DateUtils.today();
        return day;
    }

    private static String fmtTime(int minute) {
        int m = Math.max(0, Math.min(24 * 60 - 1, minute));
        return String.format(Locale.US, "%02d:%02d", m / 60, m % 60);
    }

    private static Calendar dayToCal(String day) {
        Calendar cal = Calendar.getInstance();
        try {
            Date d = new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(day);
            if (d != null) cal.setTime(d);
        } catch (Exception ignored) { }
        return cal;
    }

    private static int dp(Context ctx, int value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }
}
