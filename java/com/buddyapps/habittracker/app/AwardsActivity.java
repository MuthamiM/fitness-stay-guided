package com.buddyapps.habittracker.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.buddyapps.habittracker.auth.LockActivity;
import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.core.Db;
import com.buddyapps.habittracker.core.Session;
import com.buddyapps.habittracker.core.Theme;
import com.buddyapps.habittracker.data.Migrator;
import com.buddyapps.habittracker.data.SettingsDao;
import com.buddyapps.habittracker.data.StepsDao;
import com.buddyapps.habittracker.features.sleep.SleepRecord;
import com.buddyapps.habittracker.features.sleep.SleepRepository;

import java.util.List;

/** Full awards list, opened from "Show More" on the Summary Awards card. All milestones use real tracked data. */
public class AwardsActivity extends Activity {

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
        SettingsDao s = new SettingsDao(Db.get(this));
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
        Session.onPaused(new SettingsDao(Db.get(this)));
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
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Theme.BG);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        content.setPadding(pad, dp(16), pad, dp(32));
        scroll.addView(content);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = dp(16);
        header.setLayoutParams(hlp);

        GlassBackButton back = new GlassBackButton(this);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        header.addView(back);

        TextView title = new TextView(this);
        title.setText("Awards");
        title.setTextColor(Theme.TEXT_PRIMARY);
        title.setTextSize(34f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLetterSpacing(-0.02f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(12);
        header.addView(title, tlp);
        content.addView(header);

        StepsDao stepsDao = new StepsDao(Db.get(this));
        SleepRepository sleepRepo = new SleepRepository(this);
        String today = DateUtils.today();

        List<StepsDao.DayCount> last7 = stepsDao.lastNDays(today, 7);
        int moveDays = 0;
        int activeDays = 0;
        long sum7 = 0;
        for (StepsDao.DayCount d : last7) {
            if (d == null) continue;
            sum7 += d.count;
            if (Math.round(d.count * 0.045f) >= 300) moveDays++;
            if (d.count >= 2000) activeDays++;
        }
        int avgSteps = last7.isEmpty() ? 0 : (int) Math.round(sum7 / (double) last7.size());
        StepsDao.AllTime all = stepsDao.allTime();
        int best = all != null ? all.bestCount : 0;

        int active30 = 0;
        for (StepsDao.DayCount d : stepsDao.betweenDays(DateUtils.addDays(today, -29), today)) {
            if (d != null && d.count >= 2000) active30++;
        }

        int totalSteps = stepsDao.sumBetween("0000-01-01", today);
        float totalKm = totalSteps * 0.72f / 1000f;

        List<SleepRecord> sleeps = sleepRepo.lastN(30);
        int sleepNights = sleeps == null ? 0 : Math.min(sleeps.size(), 7);

        Object[][] awards = new Object[][] {
                { "Move Goal", "300 kcal or more on 7 days in the last week", moveDays + " of 7 days", moveDays / 7f, Theme.MOVE },
                { "Perfect Week", "2,000 steps or more every day this week", activeDays + " of 7 days", activeDays / 7f, Theme.EXERCISE },
                { "Step Record", "Reach 10,000 steps in one day", FormatUtils.grouped(best) + " of 10,000", best / 10000f, Theme.STAND },
                { "Marathon Week", "Average 8,000 steps a day this week", FormatUtils.grouped(avgSteps) + " avg/day", avgSteps / 8000f, Theme.ACCENT },
                { "Active Month", "20 active days (2,000+ steps) in 30 days", active30 + " of 20 days", active30 / 20f, Theme.GOOD },
                { "Distance Club", "Walk 100 km in total", String.format(java.util.Locale.US, "%.1f", totalKm) + " of 100 km", totalKm / 100f, Theme.STAND },
                { "Sleep Regular", "Log sleep on 7 nights", sleepNights + " of 7 nights", sleepNights / 7f, Theme.SLEEP },
        };

        int done = 0;
        for (Object[] aw : awards) {
            if (((Float) aw[3]) >= 1f) done++;
        }

        TextView sub = new TextView(this);
        sub.setText(done + " of " + awards.length + " complete");
        sub.setTextColor(Theme.TEXT_SECONDARY);
        sub.setTextSize(13f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.bottomMargin = dp(14);
        sub.setLayoutParams(slp);
        content.addView(sub);

        for (Object[] aw : awards) {
            content.addView(awardRow((String) aw[0], (String) aw[1], (String) aw[2], (Float) aw[3], (Integer) aw[4]));
        }

        TextView note = new TextView(this);
        note.setText("Awards come from your own tracked days, sleep records and totals. Nothing is added by hand.");
        note.setTextColor(Theme.TEXT_TERTIARY);
        note.setTextSize(12f);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = dp(14);
        note.setLayoutParams(nlp);
        content.addView(note);

        return root;
    }

    private View awardRow(String name, String criteria, String progress, float ratio, int color) {
        float r = ratio < 0f ? 0f : (ratio > 1f ? 1f : ratio);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(14), dp(13), dp(14), dp(13));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.SURFACE);
        bg.setCornerRadius(dp(Theme.R_CARD));
        card.setBackground(bg);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = dp(10);
        card.setLayoutParams(clp);

        AwardBadgeView badge = new AwardBadgeView(this);
        badge.setAward(color, r);
        card.addView(badge, new LinearLayout.LayoutParams(dp(54), dp(54)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams colp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        colp.leftMargin = dp(12);
        col.setLayoutParams(colp);

        TextView nameView = new TextView(this);
        nameView.setText(name);
        nameView.setTextColor(Theme.TEXT_PRIMARY);
        nameView.setTextSize(16f);
        nameView.setTypeface(Typeface.DEFAULT_BOLD);
        nameView.setLetterSpacing(-0.01f);
        col.addView(nameView);

        TextView crit = new TextView(this);
        crit.setText(criteria);
        crit.setTextColor(Theme.TEXT_SECONDARY);
        crit.setTextSize(12f);
        LinearLayout.LayoutParams crlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        crlp.topMargin = dp(1);
        crit.setLayoutParams(crlp);
        col.addView(crit);

        TextView prog = new TextView(this);
        prog.setText(r >= 1f ? progress + " \u00B7 Done" : progress);
        prog.setTextColor(Theme.readable(color));
        prog.setTextSize(12f);
        prog.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = dp(3);
        prog.setLayoutParams(plp);
        col.addView(prog);
        card.addView(col);

        TextView pct = new TextView(this);
        pct.setText(Math.round(r * 100f) + "%");
        pct.setTextColor(Theme.TEXT_TERTIARY);
        pct.setTextSize(12f);
        pct.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(pct);
        return card;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
