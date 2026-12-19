package com.buddyapps.habittracker.app;

import android.content.Context;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.buddyapps.habittracker.core.Theme;

/** One value + label column in a metric row (DESIGN-V3 section 3). */
public class MetricTileView extends LinearLayout {
    private final TextView value;
    private final TextView label;

    public MetricTileView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        setMinimumHeight(dp(56));

        value = new TextView(context);
        value.setTextColor(Theme.TEXT_PRIMARY);
        value.setTextSize(Theme.T_BODY + 2f); // 17sp
        value.setTypeface(Typeface.DEFAULT_BOLD);
        value.setGravity(Gravity.CENTER);
        value.setSingleLine(true);
        addView(value);

        label = new TextView(context);
        label.setTextColor(Theme.TEXT_SECONDARY);
        label.setTextSize(12f);
        label.setGravity(Gravity.CENTER);
        label.setSingleLine(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(3);
        label.setLayoutParams(lp);
        addView(label);
    }

    public void set(String valueText, String labelText) {
        value.setText(valueText);
        label.setText(labelText);
    }

    public void setValue(String valueText) {
        value.setText(valueText);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
