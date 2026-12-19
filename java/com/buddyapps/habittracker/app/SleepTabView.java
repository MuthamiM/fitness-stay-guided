package com.buddyapps.habittracker.app;

import android.app.AlertDialog;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.TimePicker;

import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.core.Db;
import com.buddyapps.habittracker.core.Theme;
import com.buddyapps.habittracker.core.Ui;
import com.buddyapps.habittracker.data.SleepMoveDao;
import com.buddyapps.habittracker.data.SnoreDao;
import com.buddyapps.habittracker.features.sleep.SleepRecord;
import com.buddyapps.habittracker.features.track.TrackPrefs;

import java.util.List;

public class SleepTabView {
    private final MainActivity a;

    public SleepTabView(MainActivity a) { this.a = a; }

    public View build() {
        ScrollView scroll = new ScrollView(a);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(8), dp(16), dp(24));
        scroll.addView(root);

        LinearLayout header = new LinearLayout(a);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = dp(12);
        header.setLayoutParams(hlp);
        root.addView(header);

        GlassBackButton back = new GlassBackButton(a);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.openTab(MainActivity.TAB_HOME); }
        });
        header.addView(back);

        TextView title = new TextView(a);
        title.setText("Sleep");
        title.setTextColor(Theme.TEXT_PRIMARY);
        title.setTextSize(34f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLetterSpacing(-0.02f);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = dp(12);
        header.addView(title, titleLp);

        final DayNavView dayNav = new DayNavView(a);
        LinearLayout.LayoutParams dnlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dnlp.bottomMargin = dp(12);
        dayNav.setLayoutParams(dnlp);
        root.addView(dayNav);

        TextView log = new TextView(a);
        log.setText("Log \u203A");
        log.setTextColor(Theme.TEXT_SECONDARY);
        log.setTextSize(Theme.T_CAPTION);
        log.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        log.setPadding(dp(8), dp(4), dp(0), dp(4));
        log.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showLogDialog(dayNav.getDay()); }
        });
        header.addView(log);

        // Selected day card
        LinearLayout top = card();
        root.addView(top);
        final TextView topTitle = section("Sleep");
        top.addView(topTitle);

        LinearLayout durRow = new LinearLayout(a);
        durRow.setOrientation(LinearLayout.HORIZONTAL);
        durRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams drlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        drlp.topMargin = dp(8);
        durRow.setLayoutParams(drlp);
        top.addView(durRow);

        final TextView dur = new TextView(a);
        dur.setTextColor(Theme.TEXT_PRIMARY);
        dur.setTextSize(Theme.T_H1);
        dur.setTypeface(Typeface.DEFAULT_BOLD);
        durRow.addView(dur);

        final TextView detail = new TextView(a);
        detail.setTextColor(Theme.TEXT_SECONDARY);
        detail.setTextSize(Theme.T_CAPTION);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(2);
        detail.setLayoutParams(dlp);
        top.addView(detail);

        final HomeTabView.MiniBarsView dayBars = new HomeTabView.MiniBarsView(a, Theme.SLEEP, Theme.SURFACE_HI);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(36));
        blp.topMargin = dp(14);
        dayBars.setLayoutParams(blp);
        top.addView(dayBars);

        final LinearLayout snoreRow = new LinearLayout(a);
        snoreRow.setOrientation(LinearLayout.HORIZONTAL);
        snoreRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams srlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srlp.topMargin = dp(12);
        snoreRow.setLayoutParams(srlp);
        top.addView(snoreRow);

        final TextView snoreLabel = new TextView(a);
        snoreLabel.setText("Snore events");
        snoreLabel.setTextColor(Theme.TEXT_SECONDARY);
        snoreLabel.setTextSize(Theme.T_CAPTION);
        snoreRow.addView(snoreLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView snoreValue = new TextView(a);
        snoreValue.setTextSize(Theme.T_CAPTION);
        snoreValue.setTypeface(Typeface.DEFAULT_BOLD);
        snoreRow.addView(snoreValue);

        final LinearLayout moveRow = new LinearLayout(a);
        moveRow.setOrientation(LinearLayout.HORIZONTAL);
        moveRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams mrlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mrlp.topMargin = dp(6);
        moveRow.setLayoutParams(mrlp);
        top.addView(moveRow);

        final TextView moveLabel = new TextView(a);
        moveLabel.setText("Body movements");
        moveLabel.setTextColor(Theme.TEXT_SECONDARY);
        moveLabel.setTextSize(Theme.T_CAPTION);
        moveRow.addView(moveLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView moveValue = new TextView(a);
        moveValue.setTextSize(Theme.T_CAPTION);
        moveValue.setTypeface(Typeface.DEFAULT_BOLD);
        moveRow.addView(moveValue);

        final TextView micNote = new TextView(a);
        micNote.setText("Microphone was on only while sleep was detected.");
        micNote.setTextColor(Theme.TEXT_TERTIARY);
        micNote.setTextSize(Theme.T_MICRO);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = dp(6);
        micNote.setLayoutParams(mlp);
        top.addView(micNote);

        // 7-night chart ending on the selected day
        LinearLayout chart = card();
        root.addView(chart);
        final TextView chartTitle = section("Last 7 nights");
        chart.addView(chartTitle);
        final HomeTabView.MiniBarsView weekBars = new HomeTabView.MiniBarsView(a, Theme.SLEEP, Theme.SURFACE_HI);
        LinearLayout.LayoutParams wblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(90));
        wblp.topMargin = dp(12);
        weekBars.setLayoutParams(wblp);
        chart.addView(weekBars);

        final TextView avgText = new TextView(a);
        avgText.setTextColor(Theme.TEXT_SECONDARY);
        avgText.setTextSize(Theme.T_CAPTION);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        alp.topMargin = dp(10);
        avgText.setLayoutParams(alp);
        chart.addView(avgText);

        // History (recent nights, newest first)
        LinearLayout history = card();
        root.addView(history);
        history.addView(section("History"));

        List<SleepRecord> rows = a.sleepRepo().lastN(30);
        if (rows.isEmpty()) {
            TextView empty = new TextView(a);
            empty.setText("No history yet.");
            empty.setTextColor(Theme.TEXT_SECONDARY);
            empty.setTextSize(Theme.T_CAPTION);
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            elp.topMargin = dp(10);
            empty.setLayoutParams(elp);
            history.addView(empty);
        } else {
            for (int i = rows.size() - 1; i >= 0; i--) {
                SleepRecord r = rows.get(i);
                if (i < rows.size() - 1) {
                    View div = new View(a);
                    div.setBackgroundColor(Theme.DIVIDER);
                    div.setLayoutParams(new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
                    history.addView(div);
                }
                history.addView(historyRow(r));
            }
        }

        final Runnable doRender = new Runnable() {
            @Override public void run() {
                renderDay(dayNav.getDay(), topTitle, dur, detail, dayBars, snoreRow, snoreLabel,
                        snoreValue, moveRow, moveValue, micNote, chartTitle, weekBars, avgText);
            }
        };

        dayNav.setOnDayChanged(new DayNavView.OnDayChanged() {
            @Override public void onDay(String day) { doRender.run(); }
        });

        doRender.run();

        Ui.mergeIntoSheet(a, root, 1);
        return scroll;
    }

    private void renderDay(String day, TextView topTitle, TextView dur, TextView detail,
                           HomeTabView.MiniBarsView dayBars, LinearLayout snoreRow, TextView snoreLabel,
                           TextView snoreValue, LinearLayout moveRow, TextView moveValue, TextView micNote, TextView chartTitle,
                           HomeTabView.MiniBarsView weekBars, TextView avgText) {
        boolean isToday = day.equals(DateUtils.today());
        SleepRecord rec = a.sleepRepo().getByDay(day);
        topTitle.setText(isToday ? "Last night" : FormatUtils.shortDate(day));

        int[] vals = new int[7];
        int max = 600;
        int sum = 0;
        int nights = 0;
        for (int i = 0; i < 7; i++) {
            String d = DateUtils.addDays(day, -(6 - i));
            SleepRecord r = a.sleepRepo().getByDay(d);
            if (r != null) {
                vals[i] = r.durationMinutes;
                sum += r.durationMinutes;
                nights++;
                if (r.durationMinutes > max) max = r.durationMinutes;
            }
        }

        if (rec == null) {
            dur.setText("--");
            detail.setText("No sleep logged for this day. Tap Log to record bedtime and wake time.");
            dayBars.setValues(new int[7], 600);
            snoreRow.setVisibility(View.GONE);
            moveRow.setVisibility(View.GONE);
            micNote.setVisibility(View.GONE);
        } else {
            dur.setText(FormatUtils.durationHM(rec.durationMinutes));
            detail.setText(FormatUtils.formatMinutes(rec.bedMinutes) + " - "
                    + FormatUtils.formatMinutes(rec.wakeMinutes) + " \u00b7 "
                    + FormatUtils.monthDay(rec.date));
            dayBars.setValues(vals, max);

            snoreRow.setVisibility(View.VISIBLE);
            double maxDb = 0d;
            double avgDb = 0d;
            int moves = 0;
            try {
                SnoreDao sn = new SnoreDao(Db.get(a));
                maxDb = sn.maxLoudForDay(day);
                avgDb = sn.avgLoudForDay(day);
                moves = new SleepMoveDao(Db.get(a)).countForDay(day);
            } catch (Exception ignored) { }
            String st = String.valueOf(rec.snoreCount);
            if (rec.snoreCount > 0 && maxDb > 0d) {
                st += " \u00b7 up to " + Math.round(maxDb) + " dB";
                if (avgDb > 0d) st += " (avg " + Math.round(avgDb) + ")";
            }
            snoreValue.setText(st);
            snoreValue.setTextColor(rec.snoreCount > 0 ? Theme.WARN : Theme.TEXT_PRIMARY);
            moveRow.setVisibility(View.VISIBLE);
            moveValue.setText(String.valueOf(moves));
            moveValue.setTextColor(moves > 0 ? Theme.TEXT_PRIMARY : Theme.TEXT_SECONDARY);
            micNote.setVisibility(TrackPrefs.isSnoreArmed(a.settings())
                    ? View.VISIBLE : View.GONE);
        }

        chartTitle.setText(isToday ? "Last 7 nights" : "7 nights to " + FormatUtils.monthDay(day));
        weekBars.setValues(vals, max);
        avgText.setText(nights > 0
                ? "Average: " + FormatUtils.durationHM(sum / nights) + " (" + nights + " nights)"
                : "No sleep in the last 7 nights.");
    }

    private View historyRow(SleepRecord r) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64)));

        TextView date = new TextView(a);
        date.setText(FormatUtils.shortDate(r.date));
        date.setTextColor(Theme.TEXT_PRIMARY);
        date.setTextSize(Theme.T_BODY);
        date.setSingleLine(true);
        row.addView(date);

        if (r.source == SleepRecord.SOURCE_AUTO) {
            LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            chipLp.leftMargin = dp(8);
            TextView chip = badge("auto", Theme.SLEEP);
            chip.setTextSize(10);
            chip.setLayoutParams(chipLp);
            row.addView(chip);
        }

        TextView right = new TextView(a);
        right.setText(FormatUtils.durationHM(r.durationMinutes));
        right.setTextColor(r.snoreCount > 0 ? Theme.WARN : Theme.TEXT_SECONDARY);
        right.setTextSize(Theme.T_BODY);
        right.setGravity(Gravity.END);
        row.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private void showLogDialog(final String day) {
        LinearLayout container = new LinearLayout(a);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        container.setPadding(pad, dp(12), pad, dp(4));
        TextView bedLabel = new TextView(a); bedLabel.setText("Bedtime"); container.addView(bedLabel);
        final TimePicker bedPicker = new TimePicker(a);
        bedPicker.setIs24HourView(true); bedPicker.setHour(23); bedPicker.setMinute(0);
        container.addView(bedPicker);
        TextView wakeLabel = new TextView(a); wakeLabel.setText("Wake time");
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wl.topMargin = dp(8); wakeLabel.setLayoutParams(wl); container.addView(wakeLabel);
        final TimePicker wakePicker = new TimePicker(a);
        wakePicker.setIs24HourView(true); wakePicker.setHour(7); wakePicker.setMinute(0);
        container.addView(wakePicker);

        new AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Log sleep \u00b7 " + (day.equals(DateUtils.today()) ? "Today" : FormatUtils.shortDate(day)))
                .setView(container)
                .setPositiveButton("Save", (dialog, which) -> {
                    int bed = bedPicker.getHour() * 60 + bedPicker.getMinute();
                    int wake = wakePicker.getHour() * 60 + wakePicker.getMinute();
                    int duration = SleepRecord.duration(bed, wake);
                    SleepRecord rec = new SleepRecord(day, bed, wake, duration);
                    a.sleepRepo().upsert(rec);
                    a.refreshCurrentTab(false);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private TextView badge(String text, int color) {
        TextView b = new TextView(a);
        b.setText(text);
        b.setTextColor(color);
        b.setTextSize(Theme.T_MICRO);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(6), dp(2), dp(6), dp(2));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.blend(Theme.SURFACE, color, 0.14f));
        bg.setCornerRadius(dp(10));
        b.setBackground(bg);
        return b;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(16), dp(16), dp(18));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.SURFACE);
        bg.setCornerRadius(dp(Theme.R_CARD));
        c.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        c.setLayoutParams(lp);
        return c;
    }

    private TextView section(String t) {
        TextView v = new TextView(a);
        v.setText(t);
        v.setTextColor(Theme.TEXT_PRIMARY);
        v.setTextSize(17f);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setLetterSpacing(-0.01f);
        return v;
    }

    private int dp(int value) {
        return Math.round(value * a.getResources().getDisplayMetrics().density);
    }
}
