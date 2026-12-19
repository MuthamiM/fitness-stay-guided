package com.buddyapps.habittracker.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.buddyapps.habittracker.core.Theme;

/**
 * Liquid-glass circular back button: a translucent frosted disc with a light
 * border, a soft shadow and a press ripple. Sizes itself to 38dp.
 */
public class GlassBackButton extends FrameLayout {
    private final TextView glyph;

    public GlassBackButton(Context c) {
        super(c);
        float d = c.getResources().getDisplayMetrics().density;
        int size = Math.round(38 * d);
        boolean light = !Theme.isDark();

        int top = light ? 0xF5FFFFFF : 0x2EFFFFFF;
        int bottom = light ? 0xDDE2E8F0 : 0x14FFFFFF;
        GradientDrawable glass = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, new int[] { top, bottom });
        glass.setShape(GradientDrawable.OVAL);
        glass.setStroke(Math.max(1, Math.round(1f * d)), light ? 0xFFC6C6D1 : 0x33FFFFFF);

        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.OVAL);
        mask.setColor(0xFFFFFFFF);
        RippleDrawable ripple = new RippleDrawable(
                ColorStateList.valueOf(light ? 0x1A000000 : 0x22FFFFFF), glass, mask);
        setBackground(ripple);
        setElevation((light ? 4f : 3f) * d);
        setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
        setClipToOutline(false);
        setClickable(true);
        setFocusable(true);
        setHapticFeedbackEnabled(true);

        glyph = new TextView(c);
        glyph.setText("\u2039");
        glyph.setTextColor(Theme.TEXT_PRIMARY);
        glyph.setTextSize(24f);
        glyph.setTypeface(android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL));
        glyph.setGravity(Gravity.CENTER);
        glyph.setIncludeFontPadding(false);
        FrameLayout.LayoutParams glp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
        // optical centering of the chevron
        glp.topMargin = Math.round(2 * d);
        addView(glyph, glp);

        setLayoutParams(new android.widget.LinearLayout.LayoutParams(size, size));
    }

    /** Overrides the default (empty) tap handler with the real navigation action. */
    @Override
    public void setOnClickListener(final OnClickListener l) {
        super.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                if (l != null) l.onClick(v);
            }
        });
    }
}
