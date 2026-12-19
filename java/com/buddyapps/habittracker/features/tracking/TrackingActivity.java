package com.buddyapps.habittracker.features.tracking;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.buddyapps.habittracker.auth.LockActivity;
import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.core.Db;
import com.buddyapps.habittracker.core.Session;
import com.buddyapps.habittracker.core.Theme;
import com.buddyapps.habittracker.core.Ui;
import com.buddyapps.habittracker.data.LocationDao;
import com.buddyapps.habittracker.data.Migrator;
import com.buddyapps.habittracker.data.SettingsDao;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Tracking/overview screen. Dark, no emoji. */
public class TrackingActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Db db = Db.get(this);
        Migrator.run(this, db);
        SettingsDao settings = new SettingsDao(db);
        String themeMode = settings.get("theme_mode", null);
        if (themeMode == null) themeMode = settings.getBool("light_mode", true) ? Theme.MODE_LIGHT : Theme.MODE_DARK;
        Theme.applyThemeMode(this, themeMode);
        Theme.applyAccent(settings.get("accent_theme", Theme.ACCENT_BLUE));
        if (!Session.isUnlocked(settings)) {
            goToLock();
            return;
        }
        setContentView(buildUi());
    }

    @Override
    protected void onStart() {
        super.onStart();
        com.buddyapps.habittracker.data.SettingsDao s = new com.buddyapps.habittracker.data.SettingsDao(Db.get(this));
        Session.onForeground(s);
        if (!Session.isUnlocked(s)) {
            goToLock();
            return;
        }
        setContentView(buildUi());
    }

    @Override
    protected void onResume() {
        super.onResume();
        Session.onResumed();
    }

    @Override
    protected void onPause() {
        Session.onPaused(new com.buddyapps.habittracker.data.SettingsDao(Db.get(this)));
        super.onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();
    }

    private void goToLock() {
        Intent i = new Intent(this, LockActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        finish();
    }

    private View buildUi() {
        final FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Theme.BG);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int padH = Ui.pxInt(this, 16);
        content.setPadding(padH, Ui.pxInt(this, 16), padH, Ui.pxInt(this, 24));
        root.addView(content, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Top bar
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        content.addView(top, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.pxInt(this, 48)));

        com.buddyapps.habittracker.app.GlassBackButton back =
                new com.buddyapps.habittracker.app.GlassBackButton(this);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { finish(); }
        });
        top.addView(back);

        TextView title = new TextView(this);
        title.setText("Tracking");
        title.setTextColor(Theme.TEXT_PRIMARY);
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        titleLp.leftMargin = Ui.pxInt(this, 12);
        top.addView(title, titleLp);

        final ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        content.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(inner);

        TrackingRepository repo = new TrackingRepository(Db.get(this));
        String today = DateUtils.today();
        List<TrackingRepository.HabitStats> stats = repo.loadStats(today);
        TrackingRepository.Totals totals = repo.computeTotals(stats, today);
        TrackingRepository.StepStats stepStats = repo.loadStepStats(today);
        List<LocationDao.Sample> locations = repo.loadRecentLocations(20);

        inner.addView(summaryCard(totals));

        TextView hint = new TextView(this);
        hint.setText("Tip: long-press the list icon on the home screen to open Tracking.");
        hint.setTextColor(Theme.TEXT_MUTED_2);
        hint.setTextSize(12);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = Ui.pxInt(this, 10);
        hint.setLayoutParams(hlp);
        inner.addView(hint);

        inner.addView(stepsCard(stepStats));
        final View locationHeader = sectionHeader("Locations");
        inner.addView(locationHeader);
        inner.addView(locationsCard(locations));

        inner.addView(sectionHeader("Activities"));
        for (int i = 0; i < stats.size(); i++) {
            inner.addView(habitCard(stats.get(i), i));
        }

        if (stats.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No activities yet.");
            empty.setTextColor(Theme.TEXT_MUTED);
            empty.setTextSize(15);
            empty.setPadding(0, Ui.pxInt(this, 12), 0, Ui.pxInt(this, 8));
            inner.addView(empty);
        }

        final boolean focusLocations = "locations".equals(getIntent().getStringExtra("focus"));
        if (focusLocations) {
            scroll.post(new Runnable() {
                @Override
                public void run() {
                    scroll.smoothScrollTo(0, locationHeader.getTop());
                }
            });
        }

        return root;
    }

    private View summaryCard(TrackingRepository.Totals totals) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.pxInt(this, 14), Ui.pxInt(this, 14), Ui.pxInt(this, 14), Ui.pxInt(this, 14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF1F1F1F);
        bg.setCornerRadius(Ui.pxInt(this, 12));
        card.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.pxInt(this, 12);
        card.setLayoutParams(lp);

        TextView t = new TextView(this);
        t.setText("Overview");
        t.setTextColor(Theme.TEXT_PRIMARY);
        t.setTextSize(16);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(t);

        card.addView(statLine("Done today", totals.doneToday + " / " + totals.totalHabits));
        card.addView(statLine("Best streak", totals.bestStreak + " days"));
        card.addView(statLine("30-day average", totals.avg30 + "%"));
        return card;
    }

    private View stepsCard(TrackingRepository.StepStats s) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.pxInt(this, 14), Ui.pxInt(this, 14), Ui.pxInt(this, 14), Ui.pxInt(this, 14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF2D5D45);
        bg.setCornerRadius(Ui.pxInt(this, 12));
        card.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.pxInt(this, 12);
        card.setLayoutParams(lp);

        TextView t = new TextView(this);
        t.setText("Steps");
        t.setTextColor(Theme.TEXT_PRIMARY);
        t.setTextSize(16);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(t);

        card.addView(statLine("Today", String.valueOf(s.today)));
        card.addView(statLine("30-day average", s.avg30 + " / day"));

        // 7-day bars
        LinearLayout bars = new LinearLayout(this);
        bars.setOrientation(LinearLayout.HORIZONTAL);
        bars.setGravity(Gravity.BOTTOM);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.pxInt(this, 72));
        blp.topMargin = Ui.pxInt(this, 12);
        bars.setLayoutParams(blp);

        int max = 1;
        for (int v : s.last7) if (v > max) max = v;
        String[] labels = last7Labels();
        for (int i = 0; i < 7; i++) {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            colLp.rightMargin = i < 6 ? Ui.pxInt(this, 6) : 0;
            col.setLayoutParams(colLp);

            TextView val = new TextView(this);
            val.setText(shortSteps(s.last7[i]));
            val.setTextColor(0xCCFFFFFF);
            val.setTextSize(9);
            val.setGravity(Gravity.CENTER);
            col.addView(val);

            View bar = new View(this);
            int barH = Ui.pxInt(this, 8) + (int) ((Ui.pxInt(this, 36)) * ((float) s.last7[i] / (float) max));
            GradientDrawable bbg = new GradientDrawable();
            bbg.setColor(0xFFD9F2E3);
            bbg.setCornerRadius(Ui.pxInt(this, 4));
            bar.setBackground(bbg);
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, barH);
            barLp.topMargin = Ui.pxInt(this, 2);
            bar.setLayoutParams(barLp);
            col.addView(bar);

            TextView day = new TextView(this);
            day.setText(labels[i]);
            day.setTextColor(0xCCFFFFFF);
            day.setTextSize(10);
            day.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            dlp.topMargin = Ui.pxInt(this, 4);
            day.setLayoutParams(dlp);
            col.addView(day);

            bars.addView(col);
        }
        card.addView(bars);
        return card;
    }

    private View locationsCard(List<LocationDao.Sample> locations) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.pxInt(this, 14), Ui.pxInt(this, 12), Ui.pxInt(this, 14), Ui.pxInt(this, 12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF3D3426);
        bg.setCornerRadius(Ui.pxInt(this, 12));
        card.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.pxInt(this, 12);
        card.setLayoutParams(lp);

        if (locations == null || locations.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No location samples yet.");
            empty.setTextColor(0xDDEEE7DA);
            empty.setTextSize(13);
            card.addView(empty);
            return card;
        }

        for (int i = 0; i < locations.size(); i++) {
            LocationDao.Sample s = locations.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0, Ui.pxInt(this, 6), 0, Ui.pxInt(this, 6));

            TextView coords = new TextView(this);
            coords.setText(formatCoord(s.lat) + ", " + formatCoord(s.lon));
            coords.setTextColor(Theme.TEXT_PRIMARY);
            coords.setTextSize(13);
            coords.setTypeface(Typeface.DEFAULT_BOLD);
            row.addView(coords);

            String acc = s.accuracy > 0 ? (Math.round(s.accuracy) + " m") : "unknown accuracy";
            TextView meta = new TextView(this);
            meta.setText(formatDateTime(s.ts) + "  |  " + acc);
            meta.setTextColor(0xCCEEE7DA);
            meta.setTextSize(11);
            row.addView(meta);

            card.addView(row);

            if (i < locations.size() - 1) {
                View div = new View(this);
                div.setBackgroundColor(0x33FFFFFF);
                card.addView(div, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.pxInt(this, 1)));
            }
        }
        return card;
    }

    private View habitCard(TrackingRepository.HabitStats s, int index) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.pxInt(this, 14), Ui.pxInt(this, 12), Ui.pxInt(this, 14), Ui.pxInt(this, 12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.cardColor(index));
        bg.setCornerRadius(Ui.pxInt(this, 10));
        card.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.pxInt(this, 10);
        card.setLayoutParams(lp);

        TextView name = new TextView(this);
        name.setText(s.name);
        name.setTextColor(Color.WHITE);
        name.setTextSize(15);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(name);

        // 7-day chips
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.topMargin = Ui.pxInt(this, 10);
        clp.bottomMargin = Ui.pxInt(this, 8);
        chips.setLayoutParams(clp);

        String[] labels = last7Labels();
        for (int i = 0; i < 7; i++) {
            TextView chip = new TextView(this);
            chip.setText(labels[i]);
            chip.setTextSize(10);
            chip.setGravity(Gravity.CENTER);
            chip.setTextColor(s.last7[i] ? Theme.cardColor(index) : Color.WHITE);
            GradientDrawable cbg = new GradientDrawable();
            cbg.setCornerRadius(Ui.pxInt(this, 8));
            cbg.setColor(s.last7[i] ? 0xFFF9F5F0 : 0x33FFFFFF);
            chip.setBackground(cbg);
            LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(0, Ui.pxInt(this, 24), 1f);
            chipLp.rightMargin = i < 6 ? Ui.pxInt(this, 4) : 0;
            chip.setLayoutParams(chipLp);
            chips.addView(chip);
        }
        card.addView(chips);

        int rate = s.windowDays30 <= 0 ? 0 : (s.completedLast30 * 100 / s.windowDays30);
        card.addView(smallLine("30-day rate: " + rate + "% (" + s.completedLast30 + "/" + s.windowDays30 + " days)"));
        card.addView(smallLine("Current streak: " + s.currentStreak + " days"));
        card.addView(smallLine("Total completed: " + s.totalCompleted + " days"));
        return card;
    }

    private View sectionHeader(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(Theme.TEXT_PRIMARY);
        t.setTextSize(15);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.pxInt(this, 8);
        lp.topMargin = Ui.pxInt(this, 4);
        t.setLayoutParams(lp);
        return t;
    }

    private String[] last7Labels() {
        // Show M T W T F S S style based on actual last 7 days ending today.
        String[] names = new String[] { "S", "M", "T", "W", "T", "F", "S" };
        String[] out = new String[7];
        java.util.Calendar cal = java.util.Calendar.getInstance();
        // start 6 days ago
        cal.add(java.util.Calendar.DAY_OF_YEAR, -6);
        for (int i = 0; i < 7; i++) {
            int dow = cal.get(java.util.Calendar.DAY_OF_WEEK); // Sun=1
            out[i] = names[dow - 1];
            cal.add(java.util.Calendar.DAY_OF_YEAR, 1);
        }
        return out;
    }

    private View statLine(String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.pxInt(this, 8);
        row.setLayoutParams(lp);

        TextView l = new TextView(this);
        l.setText(label);
        l.setTextColor(Theme.TEXT_MUTED);
        l.setTextSize(13);
        row.addView(l, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView v = new TextView(this);
        v.setText(value);
        v.setTextColor(Theme.TEXT_PRIMARY);
        v.setTextSize(13);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(v);
        return row;
    }

    private View smallLine(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(0xEEFFFFFF);
        t.setTextSize(12);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.pxInt(this, 2);
        t.setLayoutParams(lp);
        return t;
    }

    private static String formatCoord(double v) {
        return String.format(Locale.US, "%.5f", v);
    }

    private static String formatDateTime(long ts) {
        try {
            return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(new Date(ts));
        } catch (Exception e) {
            return String.valueOf(ts);
        }
    }

    private static String shortSteps(int v) {
        if (v >= 10000) return (v / 1000) + "k";
        if (v >= 1000) return String.format(Locale.US, "%.1fk", v / 1000f);
        return String.valueOf(v);
    }
}
