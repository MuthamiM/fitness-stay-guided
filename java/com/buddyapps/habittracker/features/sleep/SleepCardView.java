package com.buddyapps.habittracker.features.sleep;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.TimePicker;

import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.core.Theme;

import java.util.List;

/** Sleep tracking card shown above habit cards. */
public class SleepCardView extends FrameLayout {
    private final Context context;
    private final SleepRepository repository;
    private final TextView summaryText;
    private final TextView detailText;
    private final SleepBarsView barsView;

    public SleepCardView(Context context, SleepRepository repository) {
        super(context);
        this.context = context;
        this.repository = repository;

        setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(108)));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF2D6A8F);
        bg.setCornerRadius(com.buddyapps.habittracker.core.Ui.pxInt(context, 10f));
        setBackground(bg);
        int pad = dp(12);
        setPadding(pad, pad, pad, pad);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        addView(root);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(24)));
        root.addView(header);

        // icon badge
        TextView icon = new TextView(context);
        icon.setText("Zz");
        icon.setTextColor(0xFFFFFFFF);
        icon.setTextSize(10);
        icon.setTypeface(Typeface.DEFAULT_BOLD);
        icon.setGravity(Gravity.CENTER);
        GradientDrawable iconBg = new GradientDrawable();
        iconBg.setColor(0x38FFFFFF);
        iconBg.setCornerRadius(dp(8));
        icon.setBackground(iconBg);
        header.addView(icon, new LinearLayout.LayoutParams(dp(24), dp(24)));

        TextView title = new TextView(context);
        title.setText("Sleep");
        title.setTextColor(Theme.TEXT_PRIMARY);
        title.setTextSize(15);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = dp(10);
        header.addView(title, titleLp);

        TextView logBtn = new TextView(context);
        logBtn.setText("Log");
        logBtn.setTextColor(Theme.TEXT_PRIMARY);
        logBtn.setTextSize(12);
        logBtn.setGravity(Gravity.CENTER);
        logBtn.setPadding(dp(12), 0, dp(12), 0);
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(0x33FFFFFF);
        btnBg.setCornerRadius(dp(12));
        logBtn.setBackground(btnBg);
        header.addView(logBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(24)));
        logBtn.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                showLogDialog();
            }
        });

        summaryText = new TextView(context);
        summaryText.setTextColor(Theme.TEXT_PRIMARY);
        summaryText.setTextSize(12);
        LinearLayout.LayoutParams sumLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sumLp.topMargin = dp(6);
        summaryText.setLayoutParams(sumLp);
        root.addView(summaryText);

        detailText = new TextView(context);
        detailText.setTextColor(0xCCFFFFFF);
        detailText.setTextSize(11);
        root.addView(detailText);

        barsView = new SleepBarsView(context);
        LinearLayout.LayoutParams barsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        barsLp.topMargin = dp(4);
        barsView.setLayoutParams(barsLp);
        root.addView(barsView);

        refresh();
    }

    public void refresh() {
        SleepRecord last = repository.latest();
        if (last == null) {
            summaryText.setText("No sleep logged yet");
            detailText.setText("Tap Log to record bedtime and wake time");
            barsView.setDurations(new int[0]);
        } else {
            summaryText.setText("Last: " + last.durationLabel() + " (" + formatMinutes(last.bedMinutes) + " - " + formatMinutes(last.wakeMinutes) + ")");
            detailText.setText("Logged for " + last.date);
            List<SleepRecord> recent = repository.lastN(7);
            int[] durs = new int[recent.size()];
            for (int i = 0; i < recent.size(); i++) durs[i] = recent.get(i).durationMinutes;
            barsView.setDurations(durs);
        }
        barsView.invalidate();
    }

    public void showLogDialogPublic() {
        showLogDialog();
    }

    private void showLogDialog() {
        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        container.setPadding(pad, dp(12), pad, dp(4));

        TextView bedLabel = new TextView(context);
        bedLabel.setText("Bedtime");
        container.addView(bedLabel);
        final TimePicker bedPicker = new TimePicker(context);
        bedPicker.setIs24HourView(true);
        bedPicker.setHour(23);
        bedPicker.setMinute(0);
        container.addView(bedPicker);

        TextView wakeLabel = new TextView(context);
        wakeLabel.setText("Wake time");
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        wl.topMargin = dp(8);
        wakeLabel.setLayoutParams(wl);
        container.addView(wakeLabel);
        final TimePicker wakePicker = new TimePicker(context);
        wakePicker.setIs24HourView(true);
        wakePicker.setHour(7);
        wakePicker.setMinute(0);
        container.addView(wakePicker);

        new AlertDialog.Builder(context)
                .setTitle("Log sleep")
                .setView(container)
                .setPositiveButton("Save", (dialog, which) -> {
                    int bed = bedPicker.getHour() * 60 + bedPicker.getMinute();
                    int wake = wakePicker.getHour() * 60 + wakePicker.getMinute();
                    int duration = SleepRecord.duration(bed, wake);
                    String date = DateUtils.today();
                    SleepRecord rec = new SleepRecord(date, bed, wake, duration);
                    repository.upsert(rec);
                    refresh();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private static String formatMinutes(int mins) {
        int h = mins / 60;
        int m = mins % 60;
        String hh = String.valueOf(h);
        String mm = String.valueOf(m);
        if (hh.length() == 1) hh = "0" + hh;
        if (mm.length() == 1) mm = "0" + mm;
        return hh + ":" + mm;
    }

    private int dp(int value) {
        float density = getResources().getDisplayMetrics().density;
        return Math.round(value * density);
    }

    /** Tiny bar chart for recent sleep durations. */
    static class SleepBarsView extends View {
        private int[] durations = new int[0];
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        SleepBarsView(Context context) {
            super(context);
            paint.setColor(0xFFD6ECFB);
            paint.setStyle(Paint.Style.FILL);
        }

        void setDurations(int[] durations) {
            this.durations = durations == null ? new int[0] : durations;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (durations.length == 0) return;
            float d = getResources().getDisplayMetrics().density;
            float barW = 8f * d;
            float gap = 4f * d;
            float radius = 2f * d;
            float w = getWidth();
            float h = getHeight();
            float total = durations.length * barW + (durations.length - 1) * gap;
            float startX = w - total; // align right
            if (startX < 0) startX = 0;
            int max = 1;
            for (int v : durations) if (v > max) max = v;
            float minH = 4f * d;
            for (int i = 0; i < durations.length; i++) {
                float t = (float) durations[i] / (float) max;
                float bh = minH + (h - minH) * t;
                float left = startX + i * (barW + gap);
                canvas.drawRoundRect(left, h - bh, left + barW, h, radius, radius, paint);
            }
        }
    }
}
