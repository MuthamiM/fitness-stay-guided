package com.buddyapps.habittracker.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.core.Db;
import com.buddyapps.habittracker.core.Theme;
import com.buddyapps.habittracker.core.Ui;
import com.buddyapps.habittracker.data.StepsDao;
import com.buddyapps.habittracker.data.WalksDao;
import com.buddyapps.habittracker.features.steps.StepTracker;

import java.util.ArrayList;
import java.util.List;

public class ActivityTabView {
    private final MainActivity a;

    public ActivityTabView(MainActivity a) { this.a = a; }

    public View build(boolean readSensors) {
        ScrollView scroll = new ScrollView(a);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(8), dp(16), dp(24));
        scroll.addView(root);

        // Header: back + title
        LinearLayout header = new LinearLayout(a);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = dp(12);
        header.setLayoutParams(hlp);

        GlassBackButton back = new GlassBackButton(a);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.openTab(MainActivity.TAB_HOME); }
        });
        header.addView(back);

        TextView title = new TextView(a);
        title.setText("Steps");
        title.setTextColor(Theme.TEXT_PRIMARY);
        title.setTextSize(34f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLetterSpacing(-0.02f);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = dp(12);
        header.addView(title, titleLp);
        root.addView(header);

        // Day switcher
        final DayNavView dayNav = new DayNavView(a);
        LinearLayout.LayoutParams dnlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dnlp.bottomMargin = dp(12);
        dayNav.setLayoutParams(dnlp);
        root.addView(dayNav);

        // Big steps card
        LinearLayout card = card();
        root.addView(card);

        final TextView big = new TextView(a);
        big.setTextColor(Theme.TEXT_PRIMARY);
        big.setTextSize(Theme.T_DISPLAY);
        big.setTypeface(Typeface.DEFAULT_BOLD);
        big.setLetterSpacing(-0.02f);
        card.addView(big);

        final TextView goalText = new TextView(a);
        goalText.setTextColor(Theme.TEXT_SECONDARY);
        goalText.setTextSize(Theme.T_CAPTION);
        goalText.setText("Goal: " + FormatUtils.grouped(6000) + " steps");
        card.addView(goalText);

        final LinearLayout progressTrack = new LinearLayout(a);
        progressTrack.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable tbg = new GradientDrawable();
        tbg.setColor(Theme.SURFACE_HI);
        tbg.setCornerRadius(dp(4));
        progressTrack.setBackground(tbg);
        LinearLayout.LayoutParams ptlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(8));
        ptlp.topMargin = dp(14);
        progressTrack.setLayoutParams(ptlp);
        card.addView(progressTrack);
        final View progressFill = new View(a);
        GradientDrawable pbg = new GradientDrawable();
        pbg.setColor(Theme.ACCENT);
        pbg.setCornerRadius(dp(4));
        progressFill.setBackground(pbg);
        progressTrack.addView(progressFill, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));

        final TextView statusNote = new TextView(a);
        statusNote.setTextColor(Theme.TEXT_SECONDARY);
        statusNote.setTextSize(Theme.T_CAPTION);
        statusNote.setVisibility(View.GONE);
        LinearLayout.LayoutParams snlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        snlp.topMargin = dp(10);
        statusNote.setLayoutParams(snlp);
        card.addView(statusNote);

        final TextView allowBtn = makeAction("Allow activity access");
        allowBtn.setVisibility(View.GONE);
        allowBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.requestStepPermission(); }
        });
        card.addView(allowBtn);

        View divider = new View(a);
        divider.setBackgroundColor(Theme.DIVIDER);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        divLp.topMargin = dp(12);
        divider.setLayoutParams(divLp);
        card.addView(divider);

        LinearLayout statsRow = new LinearLayout(a);
        statsRow.setOrientation(LinearLayout.HORIZONTAL);
        statsRow.setGravity(Gravity.CENTER_VERTICAL);
        statsRow.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));
        card.addView(statsRow);
        final MetricTileView[] tiles = new MetricTileView[3];
        String[] labels = new String[] { "Distance", "Calories", "Of goal" };
        for (int i = 0; i < 3; i++) {
            MetricTileView tile = new MetricTileView(a);
            tile.set("0", labels[i]);
            statsRow.addView(tile, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
            tiles[i] = tile;
        }

        // Walks near home (selected day)
        LinearLayout walkCard = card();
        root.addView(walkCard);
        walkCard.addView(section("Walks near home"));
        final LinearLayout walkContainer = new LinearLayout(a);
        walkContainer.setOrientation(LinearLayout.VERTICAL);
        walkContainer.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        walkCard.addView(walkContainer);

        // Hourly card for the selected day
        LinearLayout hourlyCard = card();
        root.addView(hourlyCard);
        final TextView hourlyTitle = section("Hourly");
        hourlyCard.addView(hourlyTitle);
        final TextView hourlySub = new TextView(a);
        hourlySub.setTextColor(Theme.TEXT_SECONDARY);
        hourlySub.setTextSize(Theme.T_CAPTION);
        LinearLayout.LayoutParams hslp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hslp.topMargin = dp(2);
        hourlySub.setLayoutParams(hslp);
        hourlyCard.addView(hourlySub);
        final SevenDayBarsView hourlyBars = new SevenDayBarsView(a);
        LinearLayout.LayoutParams hblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(100));
        hblp.topMargin = dp(12);
        hourlyBars.setLayoutParams(hblp);
        hourlyCard.addView(hourlyBars);
        final LinearLayout hourlyLabels = new LinearLayout(a);
        hourlyLabels.setOrientation(LinearLayout.HORIZONTAL);
        hourlyLabels.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        hourlyCard.addView(hourlyLabels);

        // Last 7 days ending on the selected day
        LinearLayout barsCard = card();
        root.addView(barsCard);
        final TextView barsTitle = section("Last 7 days");
        barsCard.addView(barsTitle);
        final SevenDayBarsView bars = new SevenDayBarsView(a);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(120));
        blp.topMargin = dp(12);
        bars.setLayoutParams(blp);
        barsCard.addView(bars);

        final LinearLayout barsLabels = new LinearLayout(a);
        barsLabels.setOrientation(LinearLayout.HORIZONTAL);
        barsLabels.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        barsCard.addView(barsLabels);

        final TextView avgText = new TextView(a);
        avgText.setTextColor(Theme.TEXT_SECONDARY);
        avgText.setTextSize(Theme.T_CAPTION);
        LinearLayout.LayoutParams avglp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        avglp.topMargin = dp(10);
        avgText.setLayoutParams(avglp);
        barsCard.addView(avgText);

        // All time card (overall context, not day-specific)
        LinearLayout all = card();
        root.addView(all);
        all.addView(section("All time"));
        final TextView since = new TextView(a);
        since.setTextColor(Theme.TEXT_SECONDARY);
        since.setTextSize(Theme.T_CAPTION);
        LinearLayout.LayoutParams sinceLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sinceLp.topMargin = dp(2);
        since.setLayoutParams(sinceLp);
        all.addView(since);

        final TextView allTotal = statRow(all, "Total steps");
        final TextView allAvg = statRow(all, "Daily average");
        final TextView allBest = statRow(all, "Best day");
        final TextView allDays = statRow(all, "Days tracked");

        StepsDao.AllTime at = a.stepsDao().allTime();
        if (at.firstDay == null) {
            since.setText("No steps recorded yet");
            allTotal.setText("0");
            allAvg.setText("0");
            allBest.setText("--");
            allDays.setText("0");
        } else {
            since.setText("Since " + FormatUtils.shortDate(at.firstDay));
            allTotal.setText(FormatUtils.grouped(at.total));
            allAvg.setText(at.days > 0 ? FormatUtils.grouped(at.total / at.days) : "0");
            allBest.setText(at.bestDay == null ? "--"
                    : FormatUtils.grouped(at.bestCount) + "  \u00b7  " + FormatUtils.monthDay(at.bestDay));
            allDays.setText(String.valueOf(at.days));
        }

        // Full-width contribution grid (all time)
        root.addView(contributionCard());

        final Runnable doRender = new Runnable() {
            @Override public void run() { renderDay(dayNav.getDay(), big, goalText, progressTrack, progressFill,
                    statusNote, allowBtn, tiles, walkContainer, hourlyTitle, hourlySub, hourlyBars, hourlyLabels,
                    barsTitle, bars, barsLabels, avgText); }
        };

        dayNav.setOnDayChanged(new DayNavView.OnDayChanged() {
            @Override public void onDay(String day) { doRender.run(); }
        });

        doRender.run();

        if (readSensors) {
            a.stepTracker().readAndUpdateAsync(new StepTracker.Callback() {
                @Override public void onResult(StepTracker.Result result) {
                    // Live-update only when the selected day is today.
                    if (dayNav.getDay().equals(DateUtils.today())) doRender.run();
                }
            });
        }

        // Notes card
        LinearLayout noteCard = card();
        root.addView(noteCard);
        noteCard.addView(section("About steps"));
        TextView note = new TextView(a);
        note.setText("Steps come from your phone's built-in step counter. With background tracking on, they keep counting while the app is closed. Everything stays on this device; there is no internet access. If permission is missing or the sensor is unavailable, the app shows that clearly.");
        note.setTextColor(Theme.TEXT_SECONDARY);
        note.setTextSize(Theme.T_CAPTION);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = dp(8);
        note.setLayoutParams(nlp);
        noteCard.addView(note);

        Ui.mergeIntoSheet(a, root, 1);
        return scroll;
    }

    private void renderDay(String day, TextView big, TextView goalText, LinearLayout progressTrack,
                           View progressFill, TextView statusNote, TextView allowBtn, MetricTileView[] tiles,
                           LinearLayout walkContainer, TextView hourlyTitle, TextView hourlySub, SevenDayBarsView hourlyBars,
                           LinearLayout hourlyLabels, TextView barsTitle, SevenDayBarsView bars,
                           LinearLayout barsLabels, TextView avgText) {
        boolean isToday = day.equals(DateUtils.today());
        int stored = isToday ? a.stepTracker().getStoredToday() : a.stepsDao().getCount(day);

        if (isToday && !StepTracker.hasPermission(a)) {
            big.setText("--");
            statusNote.setVisibility(View.VISIBLE);
            statusNote.setText("Activity access is needed to count steps. Tap below to allow.");
            allowBtn.setVisibility(View.VISIBLE);
        } else if (isToday && !a.stepTracker().hasSensor()) {
            big.setText("--");
            statusNote.setVisibility(View.VISIBLE);
            statusNote.setText("This device has no step counter sensor (TYPE_STEP_COUNTER unavailable). Steps cannot be counted automatically on this phone.");
            allowBtn.setVisibility(View.GONE);
        } else {
            big.setText(FormatUtils.grouped(stored));
            statusNote.setVisibility(View.GONE);
            allowBtn.setVisibility(View.GONE);
        }

        int goal = 6000;
        final float ratio = Math.max(0f, Math.min(1f, stored / (float) goal));
        progressTrack.post(new Runnable() {
            @Override public void run() {
                int w = progressTrack.getWidth();
                ViewGroup.LayoutParams lp = progressFill.getLayoutParams();
                lp.width = Math.round(w * ratio);
                progressFill.setLayoutParams(lp);
            }
        });

        // Metric tiles for the selected day
        tiles[0].set(FormatUtils.distanceKm(stored), "Distance");
        tiles[1].set(FormatUtils.calories(stored) + " kcal", "Calories");
        int pct = Math.round(stored * 100f / goal);
        tiles[2].set(pct + "%", "Of goal");

        // Walks near home for the selected day
        walkContainer.removeAllViews();
        List<WalksDao.Walk> walks = new ArrayList<WalksDao.Walk>();
        try { walks = new WalksDao(Db.get(a)).forDay(day); } catch (Exception ignored) { }
        if (walks.isEmpty()) {
            TextView none = new TextView(a);
            none.setText("No walk recorded near home on this day.");
            none.setTextColor(Theme.TEXT_SECONDARY);
            none.setTextSize(12f);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nlp.topMargin = dp(6);
            none.setLayoutParams(nlp);
            walkContainer.addView(none);
        } else {
            for (int i = 0; i < walks.size(); i++) {
                WalksDao.Walk w = walks.get(i);
                String label = (w.label == null || w.label.trim().length() == 0) ? "Home" : w.label.trim();
                TextView title = new TextView(a);
                title.setText("Walk near " + label);
                title.setTextColor(Theme.TEXT_PRIMARY);
                title.setTextSize(14f);
                title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tlp.topMargin = i == 0 ? dp(6) : dp(12);
                title.setLayoutParams(tlp);
                walkContainer.addView(title);

                TextView sub = new TextView(a);
                sub.setText(FormatUtils.distanceM(w.distanceM) + "  \u00B7  "
                        + FormatUtils.durationHM((int) w.durationMin()) + "  \u00B7  "
                        + Math.round(w.homeDistM) + " m from home  \u00B7  "
                        + FormatUtils.timeHM(w.startTs) + " - " + FormatUtils.timeHM(w.endTs));
                sub.setTextColor(Theme.TEXT_SECONDARY);
                sub.setTextSize(11f);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                slp.topMargin = dp(2);
                sub.setLayoutParams(slp);
                walkContainer.addView(sub);
            }
        }

        // Hourly bars for the selected day
        int[] hourly = a.stepsDao().hourlyForDay(day);
        hourlySub.setText(isToday ? "Today" : FormatUtils.shortDate(day));
        hourlyBars.setValues(hourly, hourLabels());
        hourlyLabels.removeAllViews();
        String[] hl = hourLabels();
        for (int i = 0; i < hl.length; i++) {
            TextView lab = new TextView(a);
            lab.setText(hl[i]);
            lab.setTextColor(Theme.TEXT_TERTIARY);
            lab.setTextSize(9f);
            lab.setGravity(Gravity.CENTER);
            hourlyLabels.addView(lab, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }

        // Last 7 days ending on the selected day
        int[] vals = new int[7];
        String[] names = new String[7];
        int sum = 0;
        for (int i = 0; i < 7; i++) {
            String d = DateUtils.addDays(day, -(6 - i));
            int c = a.stepsDao().getCount(d);
            vals[i] = c;
            sum += c;
            names[i] = shortDayLabel(d);
        }
        bars.setValues(vals, names);
        barsLabels.removeAllViews();
        for (int i = 0; i < names.length; i++) {
            TextView lab = new TextView(a);
            lab.setText(names[i]);
            lab.setTextColor(Theme.TEXT_TERTIARY);
            lab.setTextSize(Theme.T_MICRO);
            lab.setGravity(Gravity.CENTER);
            barsLabels.addView(lab, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        barsTitle.setText(isToday ? "Last 7 days" : "7 days to " + FormatUtils.monthDay(day));
        avgText.setText("Daily average: " + FormatUtils.grouped(sum / 7) + " steps");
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

        head.addView(section("Last " + weeks + " weeks"));
        TextView caption = new TextView(a);
        caption.setText(FormatUtils.grouped(a.stepsDao().sumLastNDays(DateUtils.today(), weeks * 7)) + " steps");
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
        return card;
    }

    private String shortDayLabel(String ymd) {
        try {
            java.util.Date d = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(ymd);
            if (d == null) return ymd;
            return new java.text.SimpleDateFormat("EE", java.util.Locale.getDefault()).format(d).substring(0, 1);
        } catch (Exception e) { return "?"; }
    }

    private String[] hourLabels() {
        // 24 labels but show only every 6h to avoid clutter
        String[] out = new String[24];
        for (int i = 0; i < 24; i++) out[i] = (i % 6 == 0) ? String.valueOf(i) : "";
        return out;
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

    private TextView section(String t) {
        TextView v = new TextView(a);
        v.setText(t);
        v.setTextColor(Theme.TEXT_PRIMARY);
        v.setTextSize(17f);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setLetterSpacing(-0.01f);
        return v;
    }

    private TextView statRow(LinearLayout parent, String label) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(2);
        row.setLayoutParams(rlp);

        TextView l = new TextView(a);
        l.setText(label);
        l.setTextColor(Theme.TEXT_SECONDARY);
        l.setTextSize(Theme.T_BODY);
        row.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView v = new TextView(a);
        v.setTextColor(Theme.TEXT_PRIMARY);
        v.setTextSize(Theme.T_BODY);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setGravity(Gravity.END);
        row.addView(v);
        parent.addView(row);
        return v;
    }

    private TextView makeAction(String t) {
        TextView b = new TextView(a);
        b.setText(t);
        b.setTextColor(Theme.ACCENT);
        b.setTextSize(Theme.T_CAPTION);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setPadding(0, dp(8), 0, 0);
        return b;
    }

    private int dp(int value) {
        return Math.round(value * a.getResources().getDisplayMetrics().density);
    }

    /** Vertical bars; the last bar is full ACCENT, older bars dimmed. Tap shows the value. */
    static class SevenDayBarsView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int[] values = new int[7];
        private String[] labels = new String[7];
        private int max = 1;
        private final int baseColor;
        private final float density;

        SevenDayBarsView(Context c) {
            super(c);
            density = c.getResources().getDisplayMetrics().density;
            baseColor = Theme.ACCENT;
            setClickable(true);
        }

        void setValues(int[] v, String[] dayLabels) {
            values = v == null ? new int[7] : v;
            labels = dayLabels == null ? new String[7] : dayLabels;
            max = 1;
            for (int x : values) if (x > max) max = x;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (values.length == 0) return;
            float slot = getWidth() / (float) values.length;
            float barW = Math.min(28f * density, slot * 0.6f);
            float h = getHeight();
            float radius = 4f * density;
            for (int i = 0; i < values.length; i++) {
                float left = i * slot + (slot - barW) / 2f;
                float t = Math.max(0f, Math.min(1f, values[i] / (float) max));
                float bh = Math.max(4f * density, h * t);
                paint.setColor(baseColor);
                paint.setAlpha(i == values.length - 1 ? 255 : 140);
                canvas.drawRoundRect(left, h - bh, left + barW, h, radius, radius, paint);
            }
            paint.setAlpha(255);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (event.getAction() != MotionEvent.ACTION_UP) {
                return event.getAction() == MotionEvent.ACTION_DOWN;
            }
            if (values.length == 0) return false;
            int index = (int) (event.getX() / (getWidth() / (float) values.length));
            if (index < 0 || index >= values.length) return false;
            performClick();
            String label = labels[index] == null ? "" : labels[index];
            Toast.makeText(getContext(), label + " \u00b7 " + FormatUtils.grouped(values[index]) + " steps",
                    Toast.LENGTH_SHORT).show();
            return true;
        }

        @Override
        public boolean performClick() {
            return super.performClick();
        }
    }
}
