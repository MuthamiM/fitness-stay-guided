package com.buddyapps.habittracker.app;

import android.app.DatePickerDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.DatePicker;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.core.Theme;

import java.util.Calendar;

/**
 * A simple day switcher:  ‹  Today  ›  (tap the label to pick any date).
 * No range dialogs. One selected day drives the screen.
 */
public class DayNavView extends LinearLayout {
    public interface OnDayChanged { void onDay(String day); }

    private final TextView prev;
    private final TextView next;
    private final TextView label;
    private String day = DateUtils.today();
    private OnDayChanged listener;

    public DayNavView(Context c) {
        super(c);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(dp(6), dp(6), dp(6), dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.SURFACE_HI);
        bg.setCornerRadius(dp(16));
        setBackground(bg);

        prev = arrow("\u2039");
        next = arrow("\u203A");

        label = new TextView(c);
        label.setTextColor(Theme.TEXT_PRIMARY);
        label.setTextSize(15f);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setGravity(Gravity.CENTER);
        label.setPadding(dp(8), dp(6), dp(8), dp(6));
        label.setBackground(clickableBg());
        label.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { openPicker(); }
        });

        addView(prev, new LinearLayout.LayoutParams(dp(40), dp(40)));
        addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        addView(next, new LinearLayout.LayoutParams(dp(40), dp(40)));

        prev.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { shift(-1); }
        });
        next.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { shift(1); }
        });

        refresh();
    }

    private TextView arrow(String glyph) {
        TextView t = new TextView(getContext());
        t.setText(glyph);
        t.setTextColor(Theme.TEXT_PRIMARY);
        t.setTextSize(24f);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private GradientDrawable clickableBg() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Theme.SURFACE);
        g.setCornerRadius(dp(12));
        return g;
    }

    public String getDay() { return day; }

    public void setDay(String d) {
        if (d == null) return;
        if (!DateUtils.isValidDay(d)) return;
        String today = DateUtils.today();
        if (d.compareTo(today) > 0) d = today;
        day = d;
        refresh();
    }

    public void setOnDayChanged(OnDayChanged l) { this.listener = l; }

    private void shift(int delta) {
        String d = DateUtils.addDays(day, delta);
        String today = DateUtils.today();
        if (d.compareTo(today) > 0) d = today;
        day = d;
        refresh();
        if (listener != null) listener.onDay(day);
    }

    private void openPicker() {
        final Calendar cal = Calendar.getInstance();
        try {
            cal.setTime(new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(day));
        } catch (Exception ignored) { }
        DatePickerDialog dlg = new DatePickerDialog(getContext(),
                android.R.style.Theme_Material_Dialog_Alert,
                new DatePickerDialog.OnDateSetListener() {
                    @Override public void onDateSet(DatePicker view, int year, int month, int dayOfMonth) {
                        Calendar picked = Calendar.getInstance();
                        picked.set(year, month, dayOfMonth, 12, 0, 0);
                        String d = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                                .format(picked.getTime());
                        setDay(d);
                        if (listener != null) listener.onDay(day);
                    }
                }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH));
        dlg.getDatePicker().setMaxDate(System.currentTimeMillis());
        dlg.show();
    }

    private void refresh() {
        String today = DateUtils.today();
        String yesterday = DateUtils.addDays(today, -1);
        if (day.equals(today)) {
            label.setText("Today");
        } else if (day.equals(yesterday)) {
            label.setText("Yesterday");
        } else {
            label.setText(FormatUtils.shortDate(day));
        }
        boolean atToday = day.equals(today);
        next.setEnabled(!atToday);
        next.setAlpha(atToday ? 0.25f : 1f);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
