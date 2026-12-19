package com.buddyapps.habittracker.app;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.buddyapps.habittracker.core.Theme;

/** Small reusable filter row: [Filter] summary ... [Clear]. */
public class FilterBarView extends LinearLayout {
    private final TextView filterBtn;
    private final TextView summary;
    private final TextView clearBtn;

    public FilterBarView(Context context) {
        super(context);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        int padV = dp(6);
        setPadding(0, padV, 0, padV);

        filterBtn = chip(context, "Filter", true);
        addView(filterBtn, new LayoutParams(LayoutParams.WRAP_CONTENT, dp(34)));

        summary = new TextView(context);
        summary.setTextColor(Theme.TEXT_SECONDARY);
        summary.setTextSize(Theme.T_CAPTION);
        summary.setSingleLine(true);
        summary.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LayoutParams slp = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        slp.leftMargin = dp(10);
        slp.rightMargin = dp(10);
        addView(summary, slp);

        clearBtn = new TextView(context);
        clearBtn.setText("Clear");
        clearBtn.setTextColor(Theme.ACCENT);
        clearBtn.setTextSize(Theme.T_CAPTION);
        clearBtn.setTypeface(Typeface.DEFAULT_BOLD);
        clearBtn.setPadding(dp(8), dp(6), dp(4), dp(6));
        clearBtn.setVisibility(View.GONE);
        addView(clearBtn, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
    }

    public void setSummary(String text) {
        summary.setText(text == null ? "" : text);
    }

    public void setClearVisible(boolean visible) {
        clearBtn.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    public void setOnFilterClick(OnClickListener l) { filterBtn.setOnClickListener(l); }
    public void setOnClearClick(OnClickListener l) { clearBtn.setOnClickListener(l); }

    private TextView chip(Context context, String label, boolean accent) {
        TextView t = new TextView(context);
        t.setText(label);
        t.setTextColor(accent ? Theme.ACCENT : Theme.TEXT_SECONDARY);
        t.setTextSize(Theme.T_CAPTION);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), 0, dp(14), 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.SURFACE_HI);
        bg.setCornerRadius(dp(17));
        bg.setStroke(dp(1), Theme.DIVIDER);
        t.setBackground(bg);
        return t;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
