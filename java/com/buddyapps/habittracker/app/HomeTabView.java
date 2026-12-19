package com.buddyapps.habittracker.app;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;

import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.core.Theme;
import com.buddyapps.habittracker.core.Ui;
import com.buddyapps.habittracker.core.Db;
import com.buddyapps.habittracker.data.LocationDao;
import com.buddyapps.habittracker.data.SleepMoveDao;
import com.buddyapps.habittracker.data.SnoreDao;
import com.buddyapps.habittracker.data.WalksDao;
import com.buddyapps.habittracker.data.StepsDao;
import com.buddyapps.habittracker.features.habits.Habit;
import com.buddyapps.habittracker.features.habits.HabitStreaks;
import com.buddyapps.habittracker.features.location.LocationTracker;
import com.buddyapps.habittracker.features.sleep.SleepRecord;
import com.buddyapps.habittracker.features.steps.StepTracker;
import com.buddyapps.habittracker.features.track.TripDetector;
import com.buddyapps.habittracker.features.weather.Weather;

import java.util.List;

public class HomeTabView {
    private final MainActivity a;
    // guard so "do it later" doesn't loop within the same Home render
    private long lastPromptedReasonId = -1L;

    public HomeTabView(MainActivity a) { this.a = a; }

    public View build(boolean readSensors) {
        ScrollView scroll = new ScrollView(a);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(8), dp(16), dp(24));
        scroll.addView(root);

        root.addView(header());
        root.addView(summaryCard(readSensors));
        root.addView(workoutsCard());
        root.addView(trendsCard());
        root.addView(awardsCard());
        root.addView(stepTiles());
        root.addView(sleepCard());
        root.addView(placesCard());
        root.addView(habitsCard());
        root.addView(contributionCard());
        // "Do it later" re-prompts on next Home open.
        checkPendingReasonPrompt();
        return scroll;
    }

    private View header() {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(16);
        row.setLayoutParams(lp);

        LinearLayout textCol = new LinearLayout(a);
        textCol.setOrientation(LinearLayout.VERTICAL);
        row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView date = new TextView(a);
        date.setText(FormatUtils.dateLabel().toUpperCase(java.util.Locale.getDefault()));
        date.setTextColor(Theme.TEXT_TERTIARY);
        date.setTextSize(11f);
        date.setLetterSpacing(0.08f);
        date.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        textCol.addView(date);

        TextView greet = new TextView(a);
        greet.setText("Summary");
        greet.setTextColor(Theme.TEXT_PRIMARY);
        greet.setTextSize(34f);
        greet.setTypeface(Typeface.DEFAULT_BOLD);
        greet.setLetterSpacing(-0.02f);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = dp(1);
        greet.setLayoutParams(glp);
        textCol.addView(greet);

        TextView avatar = new TextView(a);
        String name = a.settings().get("profile_name", "You");
        if (name == null || name.trim().isEmpty()) name = "You";
        avatar.setText(name.substring(0, 1).toUpperCase());
        avatar.setTextColor(Theme.BG);
        avatar.setTextSize(16);
        avatar.setTypeface(Typeface.DEFAULT_BOLD);
        avatar.setGravity(Gravity.CENTER);
        GradientDrawable abg = new GradientDrawable();
        abg.setShape(GradientDrawable.OVAL);
        abg.setColor(Theme.ACCENT);
        avatar.setBackground(abg);
        avatar.setContentDescription("Profile");
        avatar.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.openTab(MainActivity.TAB_PROFILE); }
        });
        row.addView(avatar, new LinearLayout.LayoutParams(dp(40), dp(40)));
        return row;
    }

    // ---- Apple-Fitness style summary ----
    private View summaryCard(boolean readSensors) {
        LinearLayout card = card();
        card.addView(sectionTitle("Activity"));

        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(10);
        row.setLayoutParams(rowLp);

        final ActivityRingsView rings = new ActivityRingsView(a);
        row.addView(rings, new LinearLayout.LayoutParams(dp(120), dp(120)));

        LinearLayout legend = new LinearLayout(a);
        legend.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        llp.leftMargin = dp(18);
        legend.setLayoutParams(llp);

        final TextView[] ringNumbers = new TextView[3];
        final TextView[] ringTargets = new TextView[3];
        final TextView[] ringUnits = new TextView[3];
        String[] names = new String[] { "Move", "Exercise", "Stand" };
        String[] units = new String[] { "CAL", "MIN", "HRS" };
        String[] targets = new String[] { "/800", "/30", "/12" };
        int[] colors = new int[] { Theme.MOVE, Theme.EXERCISE, Theme.STAND };
        for (int i = 0; i < 3; i++) {
            LinearLayout line = new LinearLayout(a);
            line.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lineLp.bottomMargin = dp(13);
            line.setLayoutParams(lineLp);

            TextView name = new TextView(a);
            name.setText(names[i]);
            name.setTextColor(Theme.TEXT_PRIMARY);
            name.setTextSize(12.5f);
            name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            line.addView(name);

            LinearLayout valueRow = new LinearLayout(a);
            valueRow.setOrientation(LinearLayout.HORIZONTAL);
            valueRow.setGravity(Gravity.BOTTOM);
            line.addView(valueRow);

            TextView value = new TextView(a);
            value.setTextColor(Theme.TEXT_PRIMARY);
            value.setTextSize(24f);
            value.setTypeface(Typeface.DEFAULT_BOLD);
            value.setLetterSpacing(-0.03f);
            value.setText("0");
            valueRow.addView(value);

            TextView target = new TextView(a);
            target.setText(targets[i]);
            target.setTextColor(Theme.readable(colors[i]));
            target.setTextSize(15f);
            target.setTypeface(Typeface.DEFAULT_BOLD);
            target.setLetterSpacing(-0.01f);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.bottomMargin = dp(2);
            target.setLayoutParams(tlp);
            valueRow.addView(target);

            TextView unit = new TextView(a);
            unit.setText(units[i]);
            unit.setTextColor(Theme.readable(colors[i]));
            unit.setTextSize(9f);
            unit.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ulp.leftMargin = dp(2);
            ulp.bottomMargin = dp(4);
            unit.setLayoutParams(ulp);
            valueRow.addView(unit);

            line.setTag("ring-line-" + i);
            legend.addView(line);
            ringNumbers[i] = value;
            ringTargets[i] = target;
            ringUnits[i] = unit;
        }
        row.addView(legend);
        card.addView(row);

        final TextView note = new TextView(a);
        note.setTextColor(Theme.TEXT_SECONDARY);
        note.setTextSize(Theme.T_CAPTION);
        note.setVisibility(View.GONE);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = dp(8);
        note.setLayoutParams(nlp);
        card.addView(note);

        final TextView allow = actionButton("Allow activity access");
        allow.setVisibility(View.GONE);
        allow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.requestStepPermission(); }
        });
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(34));
        alp.topMargin = dp(8);
        allow.setLayoutParams(alp);
        card.addView(allow);

        if (readSensors) {
            renderRings(a.stepTracker().getStoredToday(), stepStatus(), rings, ringNumbers, ringTargets, note, allow);
            a.stepTracker().readAndUpdateAsync(new StepTracker.Callback() {
                @Override public void onResult(StepTracker.Result r) {
                    int steps = r != null ? r.stepsToday : a.stepTracker().getStoredToday();
                    String st = r != null ? r.status : stepStatus();
                    renderRings(steps, st, rings, ringNumbers, ringTargets, note, allow);
                }
            });
        } else {
            renderRings(a.stepTracker().getStoredToday(), stepStatus(), rings, ringNumbers, ringTargets, note, allow);
        }
        Ui.tapFeedback(a, card, Theme.R_CARD);
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.openTab(MainActivity.TAB_ACTIVITY); }
        });
        return card;
    }

    private void renderRings(int steps, String status, ActivityRingsView rings, TextView[] values,
                             TextView[] targets, TextView note, TextView allow) {
        int moveKcal = Math.round(steps * 0.045f);
        int exerciseMin = steps / 110;
        int[] hourly = a.stepsDao().hourlyToday();
        int standHours = 0;
        for (int i = 0; i < hourly.length; i++) if (hourly[i] > 40) standHours++;
        rings.setValues(moveKcal / 800f, exerciseMin / 30f, standHours / 12f);
        values[0].setText(moveKcal + "");
        values[1].setText(exerciseMin + "");
        values[2].setText(standHours + "");
        targets[0].setText("/800");
        targets[1].setText("/30");
        targets[2].setText("/12");

        boolean noPermission = StepTracker.STATUS_NO_PERMISSION.equals(status);
        boolean noSensor = StepTracker.STATUS_NO_SENSOR.equals(status);
        allow.setVisibility(noPermission ? View.VISIBLE : View.GONE);
        if (noPermission) {
            note.setText("Activity access is needed to count steps.");
            note.setVisibility(View.VISIBLE);
        } else if (noSensor) {
            note.setText("This phone has no step counter sensor.");
            note.setVisibility(View.VISIBLE);
        } else {
            note.setVisibility(View.GONE);
        }
    }

    // ---- Workouts (auto-detected walks from today's step bursts) ----
    private View workoutsCard() {
        LinearLayout card = card();
        card.addView(sectionHeader("Workouts", new View.OnClickListener() {
            @Override public void onClick(View v) { a.openTab(MainActivity.TAB_ACTIVITY); }
        }));

        List<WalksDao.Walk> walks = new java.util.ArrayList<WalksDao.Walk>();
        try { walks = new WalksDao(Db.get(a)).forDay(DateUtils.today()); } catch (Exception ignored) { }
        List<int[]> sessions = todayWalks();
        if (walks.isEmpty() && sessions.isEmpty()) {
            TextView empty = new TextView(a);
            empty.setText("No workouts yet today");
            empty.setTextColor(Theme.TEXT_PRIMARY);
            empty.setTextSize(15f);
            empty.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            elp.topMargin = dp(12);
            empty.setLayoutParams(elp);
            card.addView(empty);

            TextView hint = new TextView(a);
            hint.setText("A walk of a few minutes shows up here.");
            hint.setTextColor(Theme.TEXT_SECONDARY);
            hint.setTextSize(12f);
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hlp.topMargin = dp(2);
            hint.setLayoutParams(hlp);
            card.addView(hint);
        } else {
            int shown = 0;
            for (int i = 0; i < walks.size() && shown < 3; i++) {
                if (shown > 0) card.addView(divider(dp(48)));
                card.addView(walkRow(walks.get(i)));
                shown++;
            }
            for (int i = 0; i < sessions.size() && shown < 3; i++) {
                if (shown > 0) card.addView(divider(dp(48)));
                card.addView(workoutRow(sessions.get(i)));
                shown++;
            }
        }
        Ui.tapFeedback(a, card, Theme.R_CARD);
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.openTab(MainActivity.TAB_ACTIVITY); }
        });
        return card;
    }

    /** Hour blocks of today with real walking; each entry is {startHour, endHour, steps}. */
    private List<int[]> todayWalks() {
        List<int[]> out = new java.util.ArrayList<int[]>();
        try {
            int[] hourly = a.stepsDao().hourlyToday();
            int start = -1;
            int sum = 0;
            for (int h = 0; h <= 24; h++) {
                int v = h < 24 ? hourly[h] : 0;
                if (v >= 250) {
                    if (start < 0) { start = h; sum = 0; }
                    sum += v;
                } else if (start >= 0) {
                    if (sum >= 500) out.add(new int[] { start, h, sum });
                    start = -1;
                    sum = 0;
                }
            }
        } catch (Exception ignored) { }
        return out;
    }

    private View walkRow(WalksDao.Walk w) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(11);
        row.setLayoutParams(rlp);

        FrameLayout iconBox = new FrameLayout(a);
        GradientDrawable ibg = new GradientDrawable();
        ibg.setShape(GradientDrawable.OVAL);
        ibg.setColor(Theme.blend(Theme.SURFACE, Theme.GOOD, 0.16f));
        iconBox.setBackground(ibg);
        GlyphView glyph = new GlyphView(a);
        glyph.setGlyph(GlyphView.WALK, Theme.GOOD);
        iconBox.addView(glyph, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        row.addView(iconBox, new LinearLayout.LayoutParams(dp(34), dp(34)));

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = dp(11);
        col.setLayoutParams(clp);

        String label = w.label == null ? "" : w.label.trim();
        if (label.length() == 0) label = "Home";
        TextView title = new TextView(a);
        title.setText("Walk near " + label);
        title.setTextColor(Theme.TEXT_PRIMARY);
        title.setTextSize(14f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        col.addView(title);

        TextView sub = new TextView(a);
        sub.setText(FormatUtils.distanceM(w.distanceM) + "  \u00B7  "
                + FormatUtils.durationHM((int) w.durationMin()) + "  \u00B7  "
                + Math.round(w.homeDistM) + " m from home");
        sub.setTextColor(Theme.TEXT_SECONDARY);
        sub.setTextSize(11f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(1);
        sub.setLayoutParams(slp);
        col.addView(sub);
        row.addView(col);

        TextView when = new TextView(a);
        when.setText(FormatUtils.timeHM(w.startTs));
        when.setTextColor(Theme.TEXT_TERTIARY);
        when.setTextSize(10f);
        row.addView(when);
        return row;
    }

    private View workoutRow(int[] session) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(11);
        row.setLayoutParams(rlp);

        FrameLayout iconBox = new FrameLayout(a);
        GradientDrawable ibg = new GradientDrawable();
        ibg.setShape(GradientDrawable.OVAL);
        ibg.setColor(Theme.blend(Theme.SURFACE, Theme.GOOD, 0.16f));
        iconBox.setBackground(ibg);
        GlyphView glyph = new GlyphView(a);
        glyph.setGlyph(GlyphView.WALK, Theme.GOOD);
        iconBox.addView(glyph, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        row.addView(iconBox, new LinearLayout.LayoutParams(dp(34), dp(34)));

        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = dp(11);
        col.setLayoutParams(clp);

        TextView title = new TextView(a);
        title.setText("Walking");
        title.setTextColor(Theme.TEXT_PRIMARY);
        title.setTextSize(14f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        col.addView(title);

        int startH = session[0];
        int endH = session[1];
        TextView sub = new TextView(a);
        sub.setText(hourLabel(startH) + " \u2013 " + hourLabel(endH) + "  \u00B7  "
                + FormatUtils.grouped(session[2]) + " steps");
        sub.setTextColor(Theme.TEXT_SECONDARY);
        sub.setTextSize(11f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(1);
        sub.setLayoutParams(slp);
        col.addView(sub);
        row.addView(col);

        LinearLayout right = new LinearLayout(a);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.END);

        LinearLayout kcalRow = new LinearLayout(a);
        kcalRow.setOrientation(LinearLayout.HORIZONTAL);
        kcalRow.setGravity(Gravity.BOTTOM);
        TextView kcal = new TextView(a);
        kcal.setText(String.valueOf(Math.round(session[2] * 0.045f)));
        kcal.setTextColor(Theme.TEXT_PRIMARY);
        kcal.setTextSize(17f);
        kcal.setTypeface(Typeface.DEFAULT_BOLD);
        kcal.setLetterSpacing(-0.02f);
        kcalRow.addView(kcal);
        TextView unit = new TextView(a);
        unit.setText("CAL");
        unit.setTextColor(Theme.GOOD);
        unit.setTextSize(8.5f);
        unit.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ulp.leftMargin = dp(2);
        ulp.bottomMargin = dp(3);
        unit.setLayoutParams(ulp);
        kcalRow.addView(unit);
        right.addView(kcalRow);

        TextView when = new TextView(a);
        when.setText("Today");
        when.setTextColor(Theme.TEXT_TERTIARY);
        when.setTextSize(10f);
        right.addView(when);
        row.addView(right);
        return row;
    }

    /** 8 -> "8 AM", 13 -> "1 PM", 0 -> "12 AM". */
    private String hourLabel(int hour) {
        int h = hour % 24;
        int display = h % 12 == 0 ? 12 : h % 12;
        return display + (h < 12 ? " AM" : " PM");
    }

    private View divider(int leftInset) {
        View v = new View(a);
        v.setBackgroundColor(Theme.DIVIDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                Math.max(1, Math.round(0.6f * a.getResources().getDisplayMetrics().density)));
        lp.leftMargin = leftInset;
        lp.topMargin = dp(10);
        v.setLayoutParams(lp);
        return v;
    }

    // ---- Trends (7-day averages from real step and sleep data) ----
    private View trendsCard() {
        LinearLayout card = card();
        card.addView(sectionHeader("Trends", new View.OnClickListener() {
            @Override public void onClick(View v) { a.openTab(MainActivity.TAB_ACTIVITY); }
        }));

        String today = DateUtils.today();
        List<StepsDao.DayCount> last7 = a.stepsDao().lastNDays(today, 7);
        List<StepsDao.DayCount> prev7 = a.stepsDao().betweenDays(
                DateUtils.addDays(today, -13), DateUtils.addDays(today, -7));

        int stepsAvg = avgSteps(last7);
        int stepsPrev = avgSteps(prev7);
        int standAvg = standHoursAvg(last7);
        int standPrev = standHoursAvg(prev7);
        float sleepAvg = sleepHoursAvg(7);

        int exercise = stepsAvg / 110;
        int exercisePrev = stepsPrev / 110;
        int move = Math.round(stepsAvg * 0.045f);
        int movePrev = Math.round(stepsPrev * 0.045f);
        float distance = stepsAvg * 0.72f / 1000f;
        float distancePrev = stepsPrev * 0.72f / 1000f;

        LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);

        LinearLayout row1 = trendRow();
        LinearLayout c1 = trendCell(GlyphView.WALK, Theme.EXERCISE, "Exercise",
                exercise + "MIN/DAY", trend(exercise, exercisePrev));
        c1.setLayoutParams(cellLp);
        row1.addView(c1);
        LinearLayout c2 = trendCell(GlyphView.PERSON, Theme.STAND, "Stand",
                standAvg + "HR/DAY", trend(standAvg, standPrev));
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp2.leftMargin = dp(14);
        c2.setLayoutParams(lp2);
        row1.addView(c2);
        card.addView(row1);

        LinearLayout row2 = trendRow();
        LinearLayout c3 = trendCell(GlyphView.FLAME, Theme.MOVE, "Move",
                move + "CAL/DAY", trend(move, movePrev));
        c3.setLayoutParams(cellLp);
        row2.addView(c3);
        LinearLayout c4 = trendCell(GlyphView.PIN, Theme.ACCENT, "Distance",
                String.format(java.util.Locale.US, "%.1f", distance) + "KM/DAY",
                trend(distance, distancePrev));
        c4.setLayoutParams(lp2);
        row2.addView(c4);
        card.addView(row2);

        LinearLayout row3 = trendRow();
        LinearLayout c5 = trendCell(GlyphView.WALK, Theme.ACCENT, "Steps",
                FormatUtils.stepsShort(stepsAvg) + "/DAY", trend(stepsAvg, stepsPrev));
        c5.setLayoutParams(cellLp);
        row3.addView(c5);
        LinearLayout c6 = trendCell(GlyphView.MOON, Theme.SLEEP, "Sleep",
                String.format(java.util.Locale.US, "%.1f", sleepAvg) + "H/DAY", 0f);
        c6.setLayoutParams(lp2);
        row3.addView(c6);
        card.addView(row3);
        return card;
    }

    private LinearLayout trendRow() {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        row.setLayoutParams(lp);
        return row;
    }

    private LinearLayout trendCell(int glyphType, int color, String label, String value, float change) {
        LinearLayout cell = new LinearLayout(a);
        cell.setOrientation(LinearLayout.VERTICAL);

        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        GlyphView glyph = new GlyphView(a);
        glyph.setGlyph(glyphType, Theme.readable(color));
        head.addView(glyph, new LinearLayout.LayoutParams(dp(15), dp(15)));

        TextView name = new TextView(a);
        name.setText(label.toUpperCase(java.util.Locale.getDefault()));
        name.setTextColor(Theme.TEXT_SECONDARY);
        name.setTextSize(9.5f);
        name.setLetterSpacing(0.06f);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.leftMargin = dp(6);
        name.setLayoutParams(nlp);
        head.addView(name);
        cell.addView(head);

        LinearLayout valRow = new LinearLayout(a);
        valRow.setOrientation(LinearLayout.HORIZONTAL);
        valRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = dp(3);
        valRow.setLayoutParams(vlp);

        if (change != 0f) {
            TextView arrow = new TextView(a);
            boolean up = change > 0f;
            arrow.setText(up ? "\u25B2" : "\u25BC");
            arrow.setTextColor(up ? Theme.GOOD : Theme.BAD);
            arrow.setTextSize(8.5f);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            alp.rightMargin = dp(3);
            arrow.setLayoutParams(alp);
            valRow.addView(arrow);
        }

        TextView val = new TextView(a);
        val.setText(value);
        val.setTextColor(Theme.TEXT_PRIMARY);
        val.setTextSize(13f);
        val.setTypeface(Typeface.DEFAULT_BOLD);
        val.setSingleLine(true);
        valRow.addView(val);
        cell.addView(valRow);
        return cell;
    }

    private float trend(float now, float before) {
        if (before <= 0f) return 0f;
        float delta = (now - before) / before;
        if (delta > 0.05f) return 1f;
        if (delta < -0.05f) return -1f;
        return 0f;
    }

    private int avgSteps(List<StepsDao.DayCount> days) {
        if (days == null || days.isEmpty()) return 0;
        int sum = 0;
        for (StepsDao.DayCount d : days) if (d != null) sum += d.count;
        return Math.round(sum / (float) days.size());
    }

    private int standHoursAvg(List<StepsDao.DayCount> days) {
        if (days == null || days.isEmpty()) return 0;
        int total = 0;
        for (StepsDao.DayCount d : days) {
            if (d == null) continue;
            int[] hourly = a.stepsDao().hourlyForDay(d.day);
            for (int i = 0; i < hourly.length; i++) if (hourly[i] > 40) total++;
        }
        return Math.round(total / (float) days.size());
    }

    private float sleepHoursAvg(int n) {
        List<SleepRecord> records = a.sleepRepo().lastN(n);
        if (records == null || records.isEmpty()) return 0f;
        int sum = 0;
        int count = 0;
        for (SleepRecord r : records) {
            if (r == null) continue;
            sum += r.durationMinutes;
            count++;
        }
        if (count == 0) return 0f;
        return (sum / (float) count) / 60f;
    }

    // ---- Awards (real milestones from tracked days) ----
    private View awardsCard() {
        LinearLayout card = card();
        card.addView(sectionHeader("Awards", new View.OnClickListener() {
            @Override public void onClick(View v) { a.startActivity(new Intent(a, AwardsActivity.class)); }
        }));

        String today = DateUtils.today();
        List<StepsDao.DayCount> last7 = a.stepsDao().lastNDays(today, 7);
        int moveDays = 0;
        int activeDays = 0;
        for (StepsDao.DayCount d : last7) {
            if (d == null) continue;
            if (Math.round(d.count * 0.045f) >= 300) moveDays++;
            if (d.count >= 2000) activeDays++;
        }
        StepsDao.AllTime all = a.stepsDao().allTime();
        int best = all != null ? all.bestCount : 0;

        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(14);
        row.setLayoutParams(rlp);

        row.addView(awardTile("Move Goal", moveDays + " of 7 days", Theme.MOVE, moveDays / 7f), 0, weightWithRight(8));
        row.addView(awardTile("Perfect Week", activeDays + " of 7 days", Theme.EXERCISE, activeDays / 7f), 1, weightWithRight(8));
        row.addView(awardTile("Step Record", FormatUtils.grouped(best) + " of 10,000", Theme.STAND, best / 10000f), 2, weightWithRight(0));
        card.addView(row);
        return card;
    }

    private LinearLayout.LayoutParams weightWithRight(int margin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = dp(margin);
        return lp;
    }

    private View awardTile(String title, String progress, int color, float ratio) {
        LinearLayout tile = new LinearLayout(a);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER_HORIZONTAL);
        tile.setPadding(dp(6), dp(10), dp(6), dp(9));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.SURFACE_HI);
        bg.setCornerRadius(dp(14));
        tile.setBackground(bg);

        AwardBadgeView badge = new AwardBadgeView(a);
        badge.setAward(color, ratio);
        tile.addView(badge, new LinearLayout.LayoutParams(dp(52), dp(52)));

        TextView name = new TextView(a);
        name.setText(title.toUpperCase(java.util.Locale.getDefault()));
        name.setTextColor(Theme.TEXT_SECONDARY);
        name.setTextSize(8f);
        name.setLetterSpacing(0.05f);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = dp(6);
        name.setLayoutParams(nlp);
        tile.addView(name);

        TextView prog = new TextView(a);
        prog.setText(progress);
        prog.setTextColor(Theme.TEXT_TERTIARY);
        prog.setTextSize(8.5f);
        prog.setGravity(Gravity.CENTER);
        prog.setSingleLine(true);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = dp(1);
        prog.setLayoutParams(plp);
        tile.addView(prog);
        return tile;
    }

    private void showAwardsInfo() {
        new AlertDialog.Builder(a)
                .setTitle("Awards")
                .setMessage("Awards come from your own tracked days.\n\n"
                        + "Move Goal: 7 days of 300 kcal or more.\n"
                        + "Perfect Week: 7 days with 2,000 steps or more.\n"
                        + "Step Record: your best day against 10,000 steps.")
                .setPositiveButton("OK", null)
                .show();
    }

    private View stepTiles() {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.bottomMargin = dp(12);
        row.setLayoutParams(rlp);

        int steps = a.stepTracker().getStoredToday();
        int[] hourly = a.stepsDao().hourlyToday();
        String dist = FormatUtils.distanceKm(steps);

        View left = stepTile("Step Count", steps + "", Theme.ACCENT, hourly);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        llp.rightMargin = dp(6);
        left.setLayoutParams(llp);
        Ui.tapFeedback(a, left, 20);
        left.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.openTab(MainActivity.TAB_ACTIVITY); }
        });
        row.addView(left);

        View right = stepTile("Step Distance", dist, Theme.STAND, hourly);
        LinearLayout.LayoutParams rrp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        rrp.leftMargin = dp(6);
        right.setLayoutParams(rrp);
        Ui.tapFeedback(a, right, 20);
        right.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.openTab(MainActivity.TAB_ACTIVITY); }
        });
        row.addView(right);
        return row;
    }

    private View stepTile(String title, String value, int color, int[] hourly) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(14), dp(13), dp(14), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.SURFACE);
        bg.setCornerRadius(dp(20));
        c.setBackground(bg);

        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = new TextView(a);
        t.setText(title);
        t.setTextColor(Theme.TEXT_PRIMARY);
        t.setTextSize(13);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout chevBox = new FrameLayout(a);
        GradientDrawable chevBg = new GradientDrawable();
        chevBg.setShape(GradientDrawable.OVAL);
        chevBg.setColor(Theme.SURFACE_HI);
        chevBox.setBackground(chevBg);
        TextView chev = new TextView(a);
        chev.setText("\u203A");
        chev.setTextColor(Theme.TEXT_SECONDARY);
        chev.setTextSize(12);
        chev.setGravity(Gravity.CENTER);
        chevBox.addView(chev, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams chlp = new LinearLayout.LayoutParams(dp(22), dp(22));
        chevBox.setLayoutParams(chlp);
        head.addView(chevBox);
        c.addView(head);

        TextView sub = new TextView(a);
        sub.setText("Today");
        sub.setTextColor(Theme.TEXT_SECONDARY);
        sub.setTextSize(11);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(3);
        sub.setLayoutParams(slp);
        c.addView(sub);

        TextView v = new TextView(a);
        v.setText(value);
        v.setTextColor(Theme.readable(color));
        v.setTextSize(26);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setLetterSpacing(-0.02f);
        v.setSingleLine(true);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = dp(6);
        vlp.bottomMargin = dp(6);
        v.setLayoutParams(vlp);
        c.addView(v);

        HourBarsView bars = new HourBarsView(a);
        bars.setColor(color);
        bars.setValues(hourly);
        c.addView(bars, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));
        return c;
    }

    private View activityCard(boolean readSensors) {
        LinearLayout card = card();
        card.addView(sectionTitle("Today"));

        final RingProgressView ring = new RingProgressView(a);
        ring.setColors(Theme.SURFACE_HI, Theme.ACCENT);
        ring.setGradient(Theme.ACCENT_DIM, Theme.ACCENT);
        FrameLayout ringBox = new FrameLayout(a);
        LinearLayout.LayoutParams rblp = new LinearLayout.LayoutParams(dp(200), dp(200));
        rblp.gravity = Gravity.CENTER_HORIZONTAL;
        rblp.topMargin = dp(6);
        ringBox.setLayoutParams(rblp);
        ringBox.addView(ring, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout center = new LinearLayout(a);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);
        center.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        ringBox.addView(center);

        final TextView stepsNum = new TextView(a);
        stepsNum.setTextColor(Theme.TEXT_PRIMARY);
        stepsNum.setTextSize(Theme.T_DISPLAY);
        stepsNum.setTypeface(Typeface.DEFAULT_BOLD);
        stepsNum.setGravity(Gravity.CENTER);
        stepsNum.setLetterSpacing(-0.02f);
        center.addView(stepsNum);
        final TextView stepsSub = new TextView(a);
        stepsSub.setTextColor(Theme.TEXT_SECONDARY);
        stepsSub.setTextSize(Theme.T_CAPTION);
        stepsSub.setGravity(Gravity.CENTER);
        center.addView(stepsSub);

        card.addView(ringBox);

        final TextView statusNote = new TextView(a);
        statusNote.setTextColor(Theme.TEXT_SECONDARY);
        statusNote.setTextSize(Theme.T_CAPTION);
        statusNote.setGravity(Gravity.CENTER);
        statusNote.setVisibility(View.GONE);
        card.addView(statusNote);

        final TextView allowBtn = actionButton("Allow activity access");
        allowBtn.setVisibility(View.GONE);
        allowBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.requestStepPermission(); }
        });
        LinearLayout.LayoutParams ablp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
        ablp.gravity = Gravity.CENTER_HORIZONTAL;
        ablp.topMargin = dp(6);
        allowBtn.setLayoutParams(ablp);
        card.addView(allowBtn);

        View divider = new View(a);
        divider.setBackgroundColor(Theme.DIVIDER);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        divLp.topMargin = dp(12);
        divider.setLayoutParams(divLp);
        card.addView(divider);

        final LinearLayout statsRow = new LinearLayout(a);
        statsRow.setOrientation(LinearLayout.HORIZONTAL);
        statsRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams srlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56));
        statsRow.setLayoutParams(srlp);
        card.addView(statsRow);

        final MetricTileView[] tiles = new MetricTileView[3];
        String[] labels = new String[] { "Distance", "Calories", "Active days" };
        for (int i = 0; i < 3; i++) {
            MetricTileView tile = new MetricTileView(a);
            tile.set("0", labels[i]);
            statsRow.addView(tile, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            tiles[i] = tile;
        }

        if (readSensors) {
            renderStepsUi(a.stepTracker().getStoredToday(), stepStatus(), ring, stepsNum, stepsSub,
                    statusNote, allowBtn, tiles);
            a.stepTracker().readAndUpdateAsync(new StepTracker.Callback() {
                @Override
                public void onResult(StepTracker.Result result) {
                    StepTracker.Result r = result == null
                            ? new StepTracker.Result(StepTracker.STATUS_NO_SENSOR, a.stepTracker().getStoredToday())
                            : result;
                    renderStepsUi(r.stepsToday, r.status, ring, stepsNum, stepsSub, statusNote, allowBtn, tiles);
                }
            });
        } else {
            renderStepsUi(a.stepTracker().getStoredToday(), stepStatus(), ring, stepsNum, stepsSub,
                    statusNote, allowBtn, tiles);
        }

        return card;
    }

    private String stepStatus() {
        if (!StepTracker.hasPermission(a)) return StepTracker.STATUS_NO_PERMISSION;
        return a.stepTracker().hasSensor() ? StepTracker.STATUS_OK : StepTracker.STATUS_NO_SENSOR;
    }

    private void renderStepsUi(int steps, String status, RingProgressView ring, TextView stepsNum,
                               TextView stepsSub, TextView statusNote, TextView allowBtn, MetricTileView[] tiles) {
        final int goal = 6000;
        if (StepTracker.STATUS_NO_PERMISSION.equals(status)) {
            ring.setRatio(0f);
            stepsNum.setText("--");
            stepsSub.setText("of " + FormatUtils.grouped(goal) + " steps");
            statusNote.setVisibility(View.VISIBLE);
            statusNote.setText("Activity access is needed to count steps.");
            allowBtn.setVisibility(View.VISIBLE);
        } else if (StepTracker.STATUS_NO_SENSOR.equals(status)) {
            ring.setRatio(0f);
            stepsNum.setText("--");
            stepsSub.setText("step counter unavailable");
            statusNote.setVisibility(View.VISIBLE);
            statusNote.setText("This device has no step counter sensor. Distance and calories stay 0 until steps are available.");
            allowBtn.setVisibility(View.GONE);
        } else {
            ring.animateRatio(Math.max(0f, Math.min(1f, steps / (float) goal)));
            stepsNum.setText(FormatUtils.grouped(steps));
            stepsSub.setText("of " + FormatUtils.grouped(goal) + " steps");
            statusNote.setVisibility(View.GONE);
            allowBtn.setVisibility(View.GONE);
        }
        List<StepsDao.DayCount> last7 = a.stepsDao().lastNDays(DateUtils.today(), 7);
        tiles[0].set(FormatUtils.distanceKm(steps), "Distance");
        tiles[1].set(FormatUtils.calories(steps) + " kcal", "Calories");
        tiles[2].set(String.valueOf(FormatUtils.activeDays7(last7)), "Active days");
    }

    private View sleepCard() {
        LinearLayout card = card();
        LinearLayout head = rowHead("Sleep", "Log");
        ((TextView) head.getChildAt(1)).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showLogDialog(); }
        });
        card.addView(head);

        SleepRecord last = a.sleepRepo().latest();

        LinearLayout titleRow = new LinearLayout(a);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trlp.topMargin = dp(10);
        titleRow.setLayoutParams(trlp);
        card.addView(titleRow);

        TextView main = new TextView(a);
        main.setTextColor(Theme.TEXT_PRIMARY);
        main.setTextSize(Theme.T_H2);
        main.setTypeface(Typeface.DEFAULT_BOLD);
        titleRow.addView(main);

        TextView sub = new TextView(a);
        sub.setTextColor(Theme.TEXT_SECONDARY);
        sub.setTextSize(Theme.T_CAPTION);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = dp(2);
        sub.setLayoutParams(slp);
        card.addView(sub);

        MiniBarsView bars = new MiniBarsView(a, Theme.SLEEP, Theme.SURFACE_HI);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(36));
        blp.topMargin = dp(12);
        bars.setLayoutParams(blp);
        card.addView(bars);

        if (last == null) {
            main.setText("No sleep logged");
            sub.setText("Log bedtime and wake time to see trends.");
            bars.setValues(new int[7], 1);
        } else {
            main.setText(FormatUtils.durationHM(last.durationMinutes));
            if (last.source == SleepRecord.SOURCE_AUTO) {
                LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                badgeLp.leftMargin = dp(8);
                TextView badge = badge("auto", Theme.SLEEP);
                badge.setLayoutParams(badgeLp);
                titleRow.addView(badge);
            }
            sub.setText(FormatUtils.formatMinutes(last.bedMinutes) + " - "
                    + FormatUtils.formatMinutes(last.wakeMinutes) + " \u00b7 "
                    + FormatUtils.monthDay(last.date));
            List<SleepRecord> recent = a.sleepRepo().lastN(7);
            int[] vals = new int[7];
            int n = Math.min(7, recent.size());
            int offset = 7 - n;
            for (int i = 0; i < n; i++) {
                vals[offset + i] = recent.get(i).durationMinutes;
            }
            bars.setValues(vals, 600);
            double maxDb = 0d;
            int moves = 0;
            try {
                maxDb = new SnoreDao(Db.get(a)).maxLoudForDay(last.date);
                moves = new SleepMoveDao(Db.get(a)).countForDay(last.date);
            } catch (Exception ignored) { }
            if (last.snoreCount > 0) {
                TextView snore = new TextView(a);
                String st = last.snoreCount + (last.snoreCount == 1 ? " snore" : " snores");
                if (maxDb > 0d) st += " \u00B7 up to " + Math.round(maxDb) + " dB";
                snore.setText(st);
                snore.setTextColor(Theme.WARN);
                snore.setTextSize(Theme.T_CAPTION);
                LinearLayout.LayoutParams snlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                snlp.topMargin = dp(8);
                snore.setLayoutParams(snlp);
                card.addView(snore);
            }
            if (moves > 0) {
                TextView mv = new TextView(a);
                mv.setText(moves + (moves == 1 ? " body movement" : " body movements"));
                mv.setTextColor(Theme.TEXT_SECONDARY);
                mv.setTextSize(Theme.T_CAPTION);
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                mlp.topMargin = dp(4);
                mv.setLayoutParams(mlp);
                card.addView(mv);
            }
        }
        Ui.tapFeedback(a, card, Theme.R_CARD);
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.openTab(MainActivity.TAB_SLEEP); }
        });
        return card;
    }

    private View placesCard() {
        LinearLayout card = card();
        LinearLayout head = rowHead("Your Favourite Place", "Update");
        final TextView update = (TextView) head.getChildAt(1);
        card.addView(head);

        final TextView title = new TextView(a);
        title.setTextColor(Theme.TEXT_PRIMARY);
        title.setTextSize(Theme.T_H2);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(10);
        title.setLayoutParams(tlp);
        card.addView(title);

        final TextView detail = new TextView(a);
        detail.setTextColor(Theme.TEXT_SECONDARY);
        detail.setTextSize(Theme.T_CAPTION);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(2);
        detail.setLayoutParams(dlp);
        card.addView(detail);

        final TextView weatherView = new TextView(a);
        weatherView.setTextColor(Theme.TEXT_SECONDARY);
        weatherView.setTextSize(Theme.T_CAPTION);
        weatherView.setVisibility(View.GONE);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wlp.topMargin = dp(2);
        weatherView.setLayoutParams(wlp);
        card.addView(weatherView);

        final LinearLayout previous = new LinearLayout(a);
        previous.setOrientation(LinearLayout.VERTICAL);
        card.addView(previous);

        final Runnable render = new Runnable() {
            @Override public void run() {
                previous.removeAllViews();
                weatherView.setVisibility(View.GONE);
                if (!LocationTracker.hasPermission(a)) {
                    title.setText("Location off");
                    detail.setText("Allow location access, then tap Update.");
                    return;
                }
                List<LocationDao.Sample> samples = a.locationDao().lastN(5);
                if (samples.isEmpty()) {
                    title.setText("No places yet");
                    detail.setText("Tap Update to save where you are.");
                    return;
                }
                LocationDao.Sample latest = samples.get(0);
                title.setText(placeLabel(latest));
                detail.setText("Last update " + FormatUtils.timeHM(latest.ts));

                // Today's weather for this place, from the cached reading;
                // refresh in the background when it is missing or stale.
                Weather.Now wNow = a.settings() == null ? null : Weather.cached(a.settings());
                if (wNow != null) {
                    String line = Weather.cardLine(wNow);
                    if (line.length() > 0) {
                        weatherView.setText(line);
                        weatherView.setVisibility(View.VISIBLE);
                    }
                }
                if (wNow == null || !Weather.isFresh(wNow)) {
                    Weather.refresh(a, latest.lat, latest.lon, new Runnable() {
                        @Override public void run() {
                            if (a.settings() == null) return;
                            if (!weatherView.isAttachedToWindow()) return;
                            Weather.Now nw = Weather.cached(a.settings());
                            if (nw == null) return;
                            String line = Weather.cardLine(nw);
                            if (line.length() > 0) {
                                weatherView.setText(line);
                                weatherView.setVisibility(View.VISIBLE);
                            }
                        }
                    });
                }

                // "Places you went today" (names only; no coordinates)
                java.util.Calendar cal = java.util.Calendar.getInstance();
                cal.set(java.util.Calendar.HOUR_OF_DAY, 0);
                cal.set(java.util.Calendar.MINUTE, 0);
                cal.set(java.util.Calendar.SECOND, 0);
                cal.set(java.util.Calendar.MILLISECOND, 0);
                List<LocationDao.Sample> today = a.locationDao().since(cal.getTimeInMillis(), 40);
                java.util.ArrayList<String> names = new java.util.ArrayList<String>();
                for (LocationDao.Sample s : today) {
                    String n = placeLabel(s);
                    if ("Saved location".equals(n) || "Finding place name...".equals(n)) continue;
                    boolean seen = false;
                    for (String x : names) { if (x.equals(n)) { seen = true; break; } }
                    if (!seen) names.add(n);
                }
                if (!names.isEmpty()) {
                    TextView todayLabel = new TextView(a);
                    todayLabel.setText("Today");
                    todayLabel.setTextColor(Theme.TEXT_SECONDARY);
                    todayLabel.setTextSize(12);
                    LinearLayout.LayoutParams tlp2 = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    tlp2.topMargin = dp(10);
                    todayLabel.setLayoutParams(tlp2);
                    previous.addView(todayLabel);
                    for (String n : names) {
                        TextView p = new TextView(a);
                        p.setText("\u2022  " + n);
                        p.setTextColor(Theme.TEXT_PRIMARY);
                        p.setTextSize(13);
                        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        plp.topMargin = dp(4);
                        p.setLayoutParams(plp);
                        previous.addView(p);
                    }
                }

                // Yesterday's visited places (names only), so recent days stay visible on Home.
                java.util.ArrayList<String> yNames = new java.util.ArrayList<String>();
                try {
                    String yDay = DateUtils.addDays(DateUtils.today(), -1);
                    for (LocationDao.Sample s : loadPlacesForDay(yDay)) {
                        String n = placeLabel(s);
                        if ("Saved location".equals(n) || "Finding place name...".equals(n)) continue;
                        boolean seen = false;
                        for (String x : yNames) { if (x.equals(n)) { seen = true; break; } }
                        if (!seen) yNames.add(n);
                    }
                } catch (Exception ignored) { }
                if (!yNames.isEmpty()) {
                    TextView yLabel = new TextView(a);
                    yLabel.setText("Yesterday");
                    yLabel.setTextColor(Theme.TEXT_SECONDARY);
                    yLabel.setTextSize(12);
                    LinearLayout.LayoutParams ylp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    ylp.topMargin = dp(10);
                    yLabel.setLayoutParams(ylp);
                    previous.addView(yLabel);
                    for (String n : yNames) {
                        TextView p = new TextView(a);
                        p.setText("\u2022  " + n);
                        p.setTextColor(Theme.TEXT_PRIMARY);
                        p.setTextSize(13);
                        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        plp.topMargin = dp(4);
                        p.setLayoutParams(plp);
                        previous.addView(p);
                    }
                }

                if (names.isEmpty() && yNames.isEmpty()) {
                    TextView hint = new TextView(a);
                    hint.setText("Tap Update to record this place. Names appear when online.");
                    hint.setTextColor(Theme.TEXT_TERTIARY);
                    hint.setTextSize(12);
                    LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    hlp.topMargin = dp(8);
                    hint.setLayoutParams(hlp);
                    previous.addView(hint);
                }
            }
        };
        render.run();

        update.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!LocationTracker.hasPermission(a)) {
                    a.requestLocationPermission();
                    return;
                }
                detail.setText("Updating...");
                a.locationTracker().fetchOneFix(new LocationTracker.Callback() {
                    @Override
                    public void onResult(String status, LocationDao.Sample sample, long newLocationId) {
                        render.run();
                        if (LocationTracker.STATUS_TIMEOUT.equals(status)) {
                            Toast.makeText(a, "Location timeout. Try again.", Toast.LENGTH_SHORT).show();
                        } else if (LocationTracker.STATUS_UNAVAILABLE.equals(status)) {
                            Toast.makeText(a, "Location unavailable.", Toast.LENGTH_SHORT).show();
                        } else if (LocationTracker.STATUS_OK.equals(status) && newLocationId != -1L) {
                            String label = sample == null ? "this place" : placeLabel(sample);
                            if (sample != null && TripDetector.isHome(a.settings(), sample.lat, sample.lon)) {
                                a.locationDao().updateReason(newLocationId, "Home", false);
                                render.run();
                            } else {
                                showReasonPrompt(newLocationId, label);
                            }
                        }
                    }
                });
            }
        });
        Ui.tapFeedback(a, card, Theme.R_CARD);
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.startActivity(new Intent(a, PlacesActivity.class)); }
        });
        return card;
    }

    private String placeLabel(LocationDao.Sample s) {
        if (s == null) return "Unknown place";
        boolean home = false;
        try { home = a.settings() != null && TripDetector.isHome(a.settings(), s.lat, s.lon); } catch (Exception ignored) { }
        if (s.placeName != null && s.placeName.trim().length() > 0) {
            return home ? s.placeName.trim() + " \u00B7 Home" : s.placeName.trim();
        }
        if (home) return "Home";
        if (s.placePending) return "Finding place name...";
        return "Saved location";
    }

    private void showMarkHomeConfirm(final LocationDao.Sample s, final Runnable onDone) {
        new AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Mark as home?")
                .setMessage(placeLabel(s) + "\n\nArrivals here after a trip will be labelled Home instead of asking what you were doing.")
                .setPositiveButton("Mark as home", (d, w) -> {
                    try {
                        TripDetector.setHome(a.settings(), s.lat, s.lon);
                        a.locationDao().updateReason(s.id, "Home", false);
                    } catch (Exception ignored) { }
                    Toast.makeText(a, "Marked as home.", Toast.LENGTH_SHORT).show();
                    if (onDone != null) onDone.run();
                    a.refreshCurrentTab(false);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showPlacesDialog() {
        final LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, dp(8), pad, 0);

        // Quick ranges: Today / Yesterday / Last 7 days / All. Picking a day in
        // the pager below switches to that single day.
        final int[] mode = new int[] { 0 }; // 0 today, 1 yesterday, 2 last7, 3 all, 4 custom day
        final String[] customDay = new String[] { null };
        final String[] query = new String[] { "" };
        final Runnable[] populate = new Runnable[1];
        final String[] chipLabels = new String[] { "Today", "Yesterday", "Last 7 days", "All" };
        final TextView[] chips = new TextView[4];

        LinearLayout chipRow = new LinearLayout(a);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView chip = new TextView(a);
            chip.setText(chipLabels[i]);
            chip.setTextSize(12.5f);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setPadding(dp(6), dp(8), dp(6), dp(8));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) clp.leftMargin = dp(6);
            chip.setLayoutParams(clp);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    mode[0] = idx;
                    populate[0].run();
                }
            });
            chips[i] = chip;
            chipRow.addView(chip);
        }
        root.addView(chipRow);

        final EditText search = new EditText(a);
        search.setHint("Search places\u2026");
        search.setSingleLine(true);
        search.setTextSize(14f);
        search.setTextColor(Theme.TEXT_PRIMARY);
        search.setHintTextColor(Theme.TEXT_TERTIARY);
        LinearLayout.LayoutParams selp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        selp.topMargin = dp(8);
        search.setLayoutParams(selp);
        root.addView(search);

        final DayNavView dayNav = new DayNavView(a);
        LinearLayout.LayoutParams dnlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dnlp.topMargin = dp(6);
        dnlp.bottomMargin = dp(4);
        dayNav.setLayoutParams(dnlp);
        root.addView(dayNav);

        TextView placesHint = new TextView(a);
        placesHint.setText("Tap a place to add what you were doing, or open it in maps. Long-press a place to mark it as home.");
        placesHint.setTextColor(Theme.TEXT_TERTIARY);
        placesHint.setTextSize(11f);
        LinearLayout.LayoutParams phlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        phlp.topMargin = dp(2);
        phlp.bottomMargin = dp(4);
        placesHint.setLayoutParams(phlp);
        root.addView(placesHint);

        final TextView empty = new TextView(a);
        empty.setTextColor(Theme.TEXT_SECONDARY);
        empty.setTextSize(Theme.T_CAPTION);
        empty.setPadding(0, dp(16), 0, dp(16));
        root.addView(empty);

        final ScrollView sv = new ScrollView(a);
        final LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        LinearLayout.LayoutParams svlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(330));
        svlp.topMargin = dp(4);
        sv.setLayoutParams(svlp);
        root.addView(sv);

        final AlertDialog dlg = new AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Places")
                .setView(root)
                .setNegativeButton("Close", null)
                .create();

        populate[0] = new Runnable() {
            @Override public void run() {
                for (int i = 0; i < chips.length; i++) {
                    GradientDrawable bg = new GradientDrawable();
                    boolean sel = mode[0] == i;
                    bg.setColor(sel ? Theme.ACCENT : Theme.SURFACE_HI);
                    bg.setCornerRadius(dp(12));
                    chips[i].setBackground(bg);
                    chips[i].setTextColor(sel ? 0xFFFFFFFF : Theme.TEXT_PRIMARY);
                    chips[i].setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                }

                String today = DateUtils.today();
                List<LocationDao.Sample> samples;
                boolean grouped = false;
                switch (mode[0]) {
                    case 1:
                        samples = loadPlacesForDay(DateUtils.addDays(today, -1));
                        break;
                    case 2:
                        samples = a.locationDao().since(System.currentTimeMillis() - 7L * 24L * 60L * 60L * 1000L, 500);
                        grouped = true;
                        break;
                    case 3:
                        samples = a.locationDao().since(1L, 500);
                        grouped = true;
                        break;
                    case 4:
                        samples = loadPlacesForDay(customDay[0] != null ? customDay[0] : dayNav.getDay());
                        break;
                    default:
                        samples = loadPlacesForDay(today);
                        break;
                }

                String q = query[0] == null ? "" : query[0].trim().toLowerCase(java.util.Locale.getDefault());
                java.util.ArrayList<LocationDao.Sample> shown = new java.util.ArrayList<LocationDao.Sample>();
                for (LocationDao.Sample s : samples) {
                    if (q.length() == 0) {
                        shown.add(s);
                    } else {
                        String hay = (placeLabel(s) + " " + (s.reason == null ? "" : s.reason)).toLowerCase(java.util.Locale.getDefault());
                        if (hay.contains(q)) shown.add(s);
                    }
                }

                list.removeAllViews();
                if (shown.isEmpty()) {
                    empty.setVisibility(View.VISIBLE);
                    if (q.length() > 0) {
                        empty.setText("No places match \u201C" + query[0] + "\u201D.");
                    } else if (mode[0] == 3) {
                        empty.setText("No places recorded yet. Tap Update on Home to save where you are.");
                    } else if (mode[0] == 2) {
                        empty.setText("No places in the last 7 days.");
                    } else if (mode[0] == 1) {
                        empty.setText("No places recorded yesterday.");
                    } else {
                        empty.setText("No places recorded on this day.");
                    }
                } else {
                    empty.setVisibility(View.GONE);
                }

                String lastDay = null;
                java.text.SimpleDateFormat dayFmt = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US);
                for (int i = 0; i < shown.size(); i++) {
                    final LocationDao.Sample s = shown.get(i);
                    if (grouped) {
                        String dayKey = dayFmt.format(new java.util.Date(s.ts));
                        if (!dayKey.equals(lastDay)) {
                            lastDay = dayKey;
                            TextView head = new TextView(a);
                            head.setText(FormatUtils.shortDate(dayKey));
                            head.setTextColor(Theme.TEXT_SECONDARY);
                            head.setTextSize(12f);
                            head.setTypeface(Typeface.DEFAULT_BOLD);
                            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                            hlp.topMargin = dp(i == 0 ? 2 : 14);
                            hlp.bottomMargin = dp(2);
                            head.setLayoutParams(hlp);
                            list.addView(head);
                        }
                    } else if (i > 0) {
                        View div = new View(a);
                        div.setBackgroundColor(Theme.DIVIDER);
                        list.addView(div, new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
                    }
                    TextView row = new TextView(a);
                    row.setText(placeRowText(s));
                    row.setTextColor(Theme.TEXT_PRIMARY);
                    row.setTextSize(Theme.T_BODY - 1f);
                    row.setPadding(0, dp(12), 0, dp(12));
                    row.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) { showEditReasonDialog(s, populate[0]); }
                    });
                    row.setOnLongClickListener(new View.OnLongClickListener() {
                        @Override public boolean onLongClick(View v) {
                            showMarkHomeConfirm(s, populate[0]);
                            return true;
                        }
                    });
                    list.addView(row);
                }
            }
        };

        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(android.text.Editable s) {
                query[0] = s == null ? "" : s.toString();
                populate[0].run();
            }
        });

        dayNav.setOnDayChanged(new DayNavView.OnDayChanged() {
            @Override public void onDay(String day) {
                mode[0] = 4;
                customDay[0] = day;
                populate[0].run();
            }
        });
        populate[0].run();
        dlg.show();
    }


    private List<LocationDao.Sample> loadPlacesForDay(String day) {
        long fromTs = dayStartMs(day);
        long toTs = dayEndMs(day);
        List<LocationDao.Sample> base = a.locationDao().between(fromTs, toTs, 500);
        java.util.ArrayList<LocationDao.Sample> out = new java.util.ArrayList<LocationDao.Sample>();
        for (LocationDao.Sample s : base) {
            if (s.ts >= fromTs && s.ts <= toTs) out.add(s);
        }
        return out;
    }

    private long dayStartMs(String day) {
        try {
            java.util.Date d = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(day);
            if (d == null) return 0L;
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.setTime(d); c.set(java.util.Calendar.HOUR_OF_DAY,0); c.set(java.util.Calendar.MINUTE,0); c.set(java.util.Calendar.SECOND,0); c.set(java.util.Calendar.MILLISECOND,0);
            return c.getTimeInMillis();
        } catch (Exception e) { return 0L; }
    }

    private long dayEndMs(String day) {
        try {
            java.util.Date d = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(day);
            if (d == null) return Long.MAX_VALUE;
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.setTime(d); c.set(java.util.Calendar.HOUR_OF_DAY,23); c.set(java.util.Calendar.MINUTE,59); c.set(java.util.Calendar.SECOND,59); c.set(java.util.Calendar.MILLISECOND,999);
            return c.getTimeInMillis();
        } catch (Exception e) { return Long.MAX_VALUE; }
    }

    private String placeRowText(LocationDao.Sample s) {
        String t = FormatUtils.timeHM(s.ts) + "  \u00b7  " + placeLabel(s);
        if (s.reason != null && s.reason.trim().length() > 0) t += "\n" + s.reason.trim();
        else if (s.reasonPending) t += "\nReason: not added yet (tap to add)";
        return t;
    }

    private void showEditReasonDialog(final LocationDao.Sample s, final Runnable onDone) {
        final EditText input = new EditText(a);
        input.setHint("What were you doing here?");
        input.setSingleLine(false);
        input.setMinLines(2);
        input.setTextColor(Theme.TEXT_PRIMARY);
        input.setHintTextColor(Theme.TEXT_TERTIARY);
        if (s.reason != null) input.setText(s.reason);
        int pad = dp(16);
        LinearLayout box = new LinearLayout(a); box.setPadding(pad, dp(8), pad, 0); box.addView(input,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(placeLabel(s))
                .setMessage(FormatUtils.dateTime(s.ts))
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    String reason = input.getText() == null ? "" : input.getText().toString().trim();
                    a.locationDao().updateReason(s.id, reason, false);
                    com.buddyapps.habittracker.features.weather.Weather.adviceToast(a, reason);
                    if (onDone != null) onDone.run();
                    a.refreshCurrentTab(false);
                })
                .setNeutralButton("Open in maps", (d, w) -> {
                    try {
                        String label = placeLabel(s);
                        String uri = "geo:" + s.lat + "," + s.lon + "?q=" + android.net.Uri.encode(label);
                        android.content.Intent map = new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(uri));
                        map.setPackage("com.google.android.apps.maps");
                        try { a.startActivity(map); }
                        catch (Exception e1) {
                            map.setPackage(null);
                            a.startActivity(map);
                        }
                    } catch (Exception e) {
                        Toast.makeText(a, "No maps app found.", Toast.LENGTH_SHORT).show();
                    }
                    a.refreshCurrentTab(false);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showReasonPrompt(final long locationId, final String placeLabel) {
        if (locationId <= 0) return;
        lastPromptedReasonId = locationId;
        new AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("What were you doing here?")
                .setMessage(placeLabel)
                .setPositiveButton("Add reason now", (d, w) -> showReasonInput(locationId, placeLabel))
                .setNeutralButton("Do it later", (d, w) -> {
                    a.locationDao().markReasonPending(locationId, true);
                    Toast.makeText(a, "You can add it later from Your Favourite Place.", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Skip", (d, w) -> {
                    a.locationDao().markReasonPending(locationId, false);
                })
                .show();
    }

    private void showReasonInput(final long locationId, final String placeLabel) {
        final EditText input = new EditText(a);
        input.setHint("e.g. Gym, groceries, work");
        input.setTextColor(Theme.TEXT_PRIMARY);
        input.setHintTextColor(Theme.TEXT_TERTIARY);
        int pad = dp(16);
        LinearLayout box = new LinearLayout(a); box.setPadding(pad, dp(8), pad, 0); box.addView(input,
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(placeLabel)
                .setMessage("Add a reason for this visit")
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    String reason = input.getText() == null ? "" : input.getText().toString().trim();
                    a.locationDao().updateReason(locationId, reason, false);
                    Toast.makeText(a, reason.length() > 0 ? "Reason saved." : "Saved.", Toast.LENGTH_SHORT).show();
                    a.refreshCurrentTab(false);
                })
                .setNegativeButton("Cancel", (d, w) -> {
                    // keep pending so it can be asked later
                    a.locationDao().markReasonPending(locationId, true);
                })
                .show();
    }

    private void checkPendingReasonPrompt() {
        try {
            List<LocationDao.Sample> pending = a.locationDao().pendingReasons(1);
            if (pending.isEmpty()) return;
            final LocationDao.Sample s = pending.get(0);
            if (s.id == lastPromptedReasonId) return;
            // post so it doesn't stack on top of build
            View v = a.findViewById(android.R.id.content);
            if (v == null) return;
            v.post(new Runnable() {
                @Override public void run() {
                    if (a.isFinishing()) return;
                    showReasonPrompt(s.id, placeLabel(s));
                }
            });
        } catch (Exception ignored) { }
    }

    private View habitsCard() {
        LinearLayout card = card();
        LinearLayout head = rowHead("Your activities", "Add");
        ((TextView) head.getChildAt(1)).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showAddDialog(); }
        });
        card.addView(head);

        if (a.habits().isEmpty()) {
            TextView empty = new TextView(a);
            empty.setText("No activities yet. Tap Add to create one.");
            empty.setTextColor(Theme.TEXT_SECONDARY);
            empty.setTextSize(Theme.T_BODY - 1f);
            LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            elp.topMargin = dp(12);
            empty.setLayoutParams(elp);
            card.addView(empty);
            return card;
        }

        for (int i = 0; i < a.habits().size(); i++) {
            final Habit h = a.habits().get(i);
            if (i > 0) {
                View div = new View(a);
                div.setBackgroundColor(Theme.DIVIDER);
                div.setLayoutParams(new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
                card.addView(div);
            }
            card.addView(habitRow(h, i));
        }
        return card;
    }

    private View habitRow(final Habit habit, int index) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        View dot = new View(a);
        GradientDrawable dbg = new GradientDrawable();
        dbg.setShape(GradientDrawable.OVAL);
        dbg.setColor(dotColor(index));
        dot.setBackground(dbg);
        row.addView(dot, new LinearLayout.LayoutParams(dp(10), dp(10)));

        LinearLayout text = new LinearLayout(a);
        text.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(12);
        tlp.rightMargin = dp(12);
        text.setLayoutParams(tlp);
        row.addView(text);

        TextView name = new TextView(a);
        name.setText(habit.name);
        name.setTextColor(Theme.TEXT_PRIMARY);
        name.setTextSize(Theme.T_BODY);
        name.setSingleLine(true);
        text.addView(name);

        final TextView meta = new TextView(a);
        meta.setText(habitMeta(habit));
        meta.setTextColor(Theme.TEXT_SECONDARY);
        meta.setTextSize(Theme.T_CAPTION);
        text.addView(meta);

        final CheckCircleView check = new CheckCircleView(a);
        check.setDone(habit.isDoneOn(DateUtils.today()));
        check.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                habit.toggleOrIncrement(DateUtils.today());
                a.repo().saveHabit(habit);
                check.setDone(habit.isDoneOn(DateUtils.today()));
                meta.setText(habitMeta(habit));
            }
        });
        row.addView(check, new LinearLayout.LayoutParams(dp(26), dp(26)));

        row.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                showHabitActions(habit);
                return true;
            }
        });
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showHabitActions(habit); }
        });
        return row;
    }

    private String habitMeta(Habit habit) {
        int streak = HabitStreaks.streak(habit, DateUtils.today());
        String unit = (habit.unit == null || habit.unit.trim().isEmpty()) ? "" : (" " + habit.unit.trim());
        String target = habit.target > 1 ? ("Target " + habit.target + unit + "  \u00b7  ") : "";
        return target + streak + " day streak";
    }

    private int dotColor(int index) {
        switch (Math.abs(index) % 4) {
            case 1: return Theme.SLEEP;
            case 2: return Theme.GOOD;
            case 3: return Theme.WARN;
            default: return Theme.ACCENT;
        }
    }

    private View contributionCard() {
        int widthDp = Math.round(a.getResources().getDisplayMetrics().widthPixels
                / a.getResources().getDisplayMetrics().density);
        int weeks = widthDp < 360 ? 16 : 20;

        LinearLayout card = fullBleedCard();
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(dp(16), 0, dp(16), 0);
        card.addView(head);

        TextView title = sectionTitle("Last " + weeks + " weeks");
        head.addView(title);

        int total = a.stepsDao().sumLastNDays(DateUtils.today(), weeks * 7);
        TextView caption = new TextView(a);
        caption.setText(FormatUtils.grouped(total) + " steps");
        caption.setTextColor(Theme.TEXT_SECONDARY);
        caption.setTextSize(Theme.T_CAPTION);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(2);
        caption.setLayoutParams(clp);
        head.addView(caption);

        ContributionGridView grid = new ContributionGridView(a);
        grid.setData(a.stepsDao(), DateUtils.today());
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.topMargin = dp(10);
        grid.setLayoutParams(glp);
        card.addView(grid);
        Ui.tapFeedback(a, card, Theme.R_CARD);
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.openTab(MainActivity.TAB_ACTIVITY); }
        });
        return card;
    }

    private void showHabitActions(final Habit habit) {
        String[] items = new String[] { "Details", "Delete" };
        new AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(habit.name)
                .setItems(items, (d, which) -> {
                    if (which == 0) showHabitDetails(habit);
                    else if (which == 1) confirmDelete(habit);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showHabitDetails(final Habit habit) {
        int streak = HabitStreaks.streak(habit, DateUtils.today());
        int completed = HabitStreaks.completedDays(habit);
        String unit = (habit.unit == null || habit.unit.trim().isEmpty()) ? "" : (" " + habit.unit.trim());
        String target = habit.target > 1 ? ("Target: " + habit.target + unit + "\n") : "";
        String msg = target
                + "Streak: " + streak + " day(s)\n"
                + "Completed days: " + completed;
        new AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(habit.name)
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .show();
    }

    private void confirmDelete(final Habit habit) {
        new AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Delete activity")
                .setMessage("Delete \"" + habit.name + "\" and its progress?")
                .setPositiveButton("Delete", (d, w) -> {
                    a.repo().deleteHabit(habit);
                    a.habits().remove(habit);
                    a.refreshCurrentTab(false);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showAddDialog() {
        LinearLayout container = new LinearLayout(a);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        container.setPadding(pad, dp(12), pad, dp(4));
        final EditText nameInput = new EditText(a);
        nameInput.setHint("Activity name");
        nameInput.setSingleLine(true);
        container.addView(nameInput);
        final EditText unitInput = new EditText(a);
        unitInput.setHint("Unit (optional, e.g. pages)");
        unitInput.setSingleLine(true);
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ulp.topMargin = dp(8);
        unitInput.setLayoutParams(ulp);
        container.addView(unitInput);

        new AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Add activity")
                .setView(container)
                .setPositiveButton("Add", (dialog, which) -> {
                    String name = nameInput.getText().toString().trim();
                    if (name.isEmpty()) {
                        Toast.makeText(a, "Name is required", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String unit = unitInput.getText().toString().trim();
                    Habit h = new Habit(0, name, 1, unit, Habit.CHART_HEATMAP);
                    a.habits().add(h);
                    a.repo().save(a.habits());
                    a.refreshCurrentTab(false);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showLogDialog() {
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
                .setTitle("Log sleep")
                .setView(container)
                .setPositiveButton("Save", (dialog, which) -> {
                    int bed = bedPicker.getHour() * 60 + bedPicker.getMinute();
                    int wake = wakePicker.getHour() * 60 + wakePicker.getMinute();
                    int duration = SleepRecord.duration(bed, wake);
                    SleepRecord rec = new SleepRecord(DateUtils.today(), bed, wake, duration);
                    a.sleepRepo().upsert(rec);
                    a.refreshCurrentTab(false);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // UI helpers
    /** Strip a section's own card look so it can live inside the single sheet. */
    private void foldIntoSingleCard(View v) {
        v.setBackground(null);
        if (v.getLayoutParams() instanceof LinearLayout.LayoutParams) {
            ((LinearLayout.LayoutParams) v.getLayoutParams()).bottomMargin = 0;
        }
        if (v instanceof LinearLayout) {
            ((LinearLayout) v).setPadding(dp(16), dp(16), dp(16), dp(18));
        }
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

    private LinearLayout fullBleedCard() {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(0, dp(16), 0, dp(12));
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

    private TextView sectionTitle(String t) {
        TextView v = new TextView(a);
        v.setText(t);
        v.setTextColor(Theme.TEXT_PRIMARY);
        v.setTextSize(17f);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setLetterSpacing(-0.01f);
        return v;
    }

    private LinearLayout rowHead(String title, String action) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView t = sectionTitle(title);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView b = actionButton(action);
        row.addView(b);
        return row;
    }

    private TextView actionButton(String label) {
        TextView b = new TextView(a);
        b.setText(label + " \u203A");
        b.setTextColor(Theme.TEXT_SECONDARY);
        b.setTextSize(Theme.T_CAPTION);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setPadding(dp(8), dp(4), dp(0), dp(4));
        return b;
    }

    /** "Section title ......... Show More ›" row used by the Summary cards. */
    private View sectionHeader(String title, View.OnClickListener onMore) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView t = sectionTitle(title);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView more = new TextView(a);
        more.setText("Show More \u203A");
        more.setTextColor(Theme.ACCENT);
        more.setTextSize(12f);
        more.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        more.setPadding(dp(8), dp(2), 0, dp(2));
        if (onMore != null) {
            more.setOnClickListener(onMore);
            Ui.tapFeedback(a, more, 8);
        }
        row.addView(more);
        return row;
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

    private int dp(int value) {
        float density = a.getResources().getDisplayMetrics().density;
        return Math.round(value * density);
    }

    /** Small check circle: outline when pending, filled GOOD with a drawn tick when done. */
    static class CheckCircleView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean done;
        private final float density;

        CheckCircleView(Context c) {
            super(c);
            density = c.getResources().getDisplayMetrics().density;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.5f * density);
            tick.setStyle(Paint.Style.STROKE);
            tick.setStrokeWidth(2f * density);
            tick.setStrokeCap(Paint.Cap.ROUND);
            tick.setColor(0xFFFFFFFF);
            setClickable(true);
            setFocusable(true);
        }

        void setDone(boolean value) {
            done = value;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float r = Math.min(getWidth(), getHeight()) / 2f - 1.5f * density;
            if (done) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Theme.GOOD);
                canvas.drawCircle(cx, cy, r, paint);
                canvas.drawLine(cx - r * 0.45f, cy, cx - r * 0.1f, cy + r * 0.35f, tick);
                canvas.drawLine(cx - r * 0.1f, cy + r * 0.35f, cx + r * 0.5f, cy - r * 0.4f, tick);
            } else {
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(Theme.DIVIDER);
                canvas.drawCircle(cx, cy, r, paint);
            }
        }
    }

    /** Small stage/trend bars; optional empty track. */
    static class MiniBarsView extends View {
        private int[] values = new int[0];
        private int max = 1;
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final int baseColor;
        private int emptyColor = 0;

        MiniBarsView(Context c, int color) {
            this(c, color, 0);
        }

        MiniBarsView(Context c, int color, int emptyColor) {
            super(c);
            baseColor = color;
            paint.setColor(color);
            this.emptyColor = emptyColor;
        }

        void setEmptyColor(int color) { emptyColor = color; }

        void setValues(int[] v, int maxHint) {
            values = v == null ? new int[0] : v;
            max = Math.max(1, maxHint);
            for (int x : values) if (x > max) max = x;
            invalidate();
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            if (values.length == 0) return;
            float d = getResources().getDisplayMetrics().density;
            float h = getHeight();

            // Hairline baseline so an empty week still reads as a chart, not a broken one.
            paint.setColor(emptyColor != 0 ? emptyColor : Theme.DIVIDER);
            canvas.drawRect(0, h - Math.max(1f, d * 0.7f), getWidth(), h, paint);

            float gap = 6f * d;
            float barW = (getWidth() - gap * (values.length - 1)) / values.length;
            float radius = 4f * d;
            paint.setColor(baseColor);
            for (int i = 0; i < values.length; i++) {
                if (values[i] <= 0) continue;
                float left = i * (barW + gap);
                float t = Math.max(0f, Math.min(1f, values[i] / (float) max));
                float bh = Math.max(4f * d, h * t);
                canvas.drawRoundRect(left, h - bh, left + barW, h, radius, radius, paint);
            }
        }
    }
}
