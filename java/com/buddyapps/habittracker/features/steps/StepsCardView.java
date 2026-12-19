package com.buddyapps.habittracker.features.steps;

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

import com.buddyapps.habittracker.core.Theme;
import com.buddyapps.habittracker.data.StepsDao;

import java.util.List;

/** Steps card shown above habit cards. */
public class StepsCardView extends FrameLayout {
    public interface Listener {
        void onRequestPermission();
    }

    private final TextView valueText;
    private final TextView statusText;
    private final BarsView barsView;
    private final Listener listener;
    private String status = StepTracker.STATUS_OK;

    public StepsCardView(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(108)));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF3E7D5A);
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

        TextView icon = new TextView(context);
        icon.setText("S");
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
        title.setText("Steps");
        title.setTextColor(Theme.TEXT_PRIMARY);
        title.setTextSize(15);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = dp(10);
        header.addView(title, titleLp);

        TextView hint = new TextView(context);
        hint.setText("Today");
        hint.setTextColor(0xCCFFFFFF);
        hint.setTextSize(12);
        header.addView(hint);

        valueText = new TextView(context);
        valueText.setTextColor(Theme.TEXT_PRIMARY);
        valueText.setTextSize(28);
        valueText.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = dp(4);
        valueText.setLayoutParams(vlp);
        root.addView(valueText);

        statusText = new TextView(context);
        statusText.setTextColor(0xCCFFFFFF);
        statusText.setTextSize(11);
        root.addView(statusText);

        barsView = new BarsView(context);
        LinearLayout.LayoutParams barsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        barsLp.topMargin = dp(4);
        barsView.setLayoutParams(barsLp);
        root.addView(barsView);

        setClickable(true);
        setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (StepTracker.STATUS_NO_PERMISSION.equals(status) && listener != null) {
                    listener.onRequestPermission();
                }
            }
        });

        render(0, null, StepTracker.STATUS_OK);
    }

    public void render(int stepsToday, List<StepsDao.DayCount> last7, String status) {
        this.status = status == null ? StepTracker.STATUS_OK : status;
        if (StepTracker.STATUS_NO_PERMISSION.equals(this.status)) {
            valueText.setText("--");
            statusText.setText("Allow activity access");
        } else if (StepTracker.STATUS_NO_SENSOR.equals(this.status)) {
            valueText.setText("--");
            statusText.setText("Not available");
        } else {
            valueText.setText(String.valueOf(stepsToday));
            statusText.setText("steps today");
        }
        barsView.setValues(last7);
        barsView.invalidate();
    }

    private int dp(int value) {
        float density = getResources().getDisplayMetrics().density;
        return Math.round(value * density);
    }

    static class BarsView extends View {
        private int[] values = new int[0];
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        BarsView(Context context) {
            super(context);
            paint.setColor(0xFFD9F2E3);
            paint.setStyle(Paint.Style.FILL);
        }

        void setValues(List<StepsDao.DayCount> days) {
            if (days == null || days.isEmpty()) { values = new int[0]; return; }
            values = new int[days.size()];
            for (int i = 0; i < days.size(); i++) values[i] = days.get(i).count;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (values.length == 0) return;
            float d = getResources().getDisplayMetrics().density;
            float barW = 8f * d;
            float gap = 4f * d;
            float radius = 2f * d;
            float w = getWidth();
            float h = getHeight();
            float total = values.length * barW + (values.length - 1) * gap;
            float startX = w - total;
            if (startX < 0) startX = 0;
            int max = 1;
            for (int v : values) if (v > max) max = v;
            float minH = 4f * d;
            for (int i = 0; i < values.length; i++) {
                float t = (float) values[i] / (float) max;
                float bh = minH + (h - minH) * t;
                float left = startX + i * (barW + gap);
                canvas.drawRoundRect(left, h - bh, left + barW, h, radius, radius, paint);
            }
        }
    }
}
