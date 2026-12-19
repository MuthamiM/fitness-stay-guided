package com.buddyapps.habittracker.core;

import android.content.Context;
import android.util.DisplayMetrics;

/**
 * Design-unit helpers. The reference design is 402 units wide (iPhone 16 Pro points),
 * so every measured value is multiplied by screenWidthDp / 402.
 */
public final class Ui {
    public static final float REFERENCE_WIDTH = 402f;

    private Ui() {}

    public static float scale(Context c) {
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        float widthDp = dm.widthPixels / dm.density;
        return widthDp / REFERENCE_WIDTH;
    }

    /** Converts a reference unit to pixels for this screen. */
    public static float px(Context c, float ref) {
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        return ref * scale(c) * dm.density;
    }

    /** Converts a reference unit to whole pixels. */
    public static int pxInt(Context c, float ref) {
        return Math.round(px(c, ref));
    }

    /**
     * Folds every child of [root] from [startIndex] on into one continuous surface card,
     * separated by hairlines, instead of floating cards.
     */
    public static void mergeIntoSheet(Context c, android.widget.LinearLayout root, int startIndex) {
        if (root == null || root.getChildCount() <= startIndex) return;
        android.widget.LinearLayout sheet = new android.widget.LinearLayout(c);
        sheet.setOrientation(android.widget.LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setColor(Theme.SURFACE);
        bg.setCornerRadius(pxInt(c, Theme.R_CARD));
        sheet.setBackground(bg);
        sheet.setClipToOutline(true);
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = pxInt(c, 12);
        sheet.setLayoutParams(lp);

        java.util.List<android.view.View> moved = new java.util.ArrayList<>();
        for (int i = root.getChildCount() - 1; i >= startIndex; i--) {
            moved.add(0, root.getChildAt(i));
            root.removeViewAt(i);
        }
        for (int i = 0; i < moved.size(); i++) {
            android.view.View v = moved.get(i);
            if (i > 0) {
                android.view.View div = new android.view.View(c);
                div.setBackgroundColor(Theme.DIVIDER);
                android.widget.LinearLayout.LayoutParams dlp = new android.widget.LinearLayout.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, pxInt(c, 0.6f)));
                dlp.leftMargin = pxInt(c, 16);
                dlp.rightMargin = pxInt(c, 16);
                div.setLayoutParams(dlp);
                sheet.addView(div);
            }
            v.setBackground(null);
            if (v.getLayoutParams() instanceof android.widget.LinearLayout.LayoutParams) {
                ((android.widget.LinearLayout.LayoutParams) v.getLayoutParams()).bottomMargin = 0;
            }
            if (v instanceof android.widget.LinearLayout) {
                ((android.widget.LinearLayout) v).setPadding(
                        pxInt(c, 16), pxInt(c, 16), pxInt(c, 16), pxInt(c, 18));
            }
            sheet.addView(v);
        }
        root.addView(sheet);
    }

    /** Text size in scaled points. */
    public static float sp(Context c, float ref) {
        return ref * scale(c);
    }

    /** Round ripple over an existing card background, so a whole card feels tappable. */
    public static void tapFeedback(Context c, android.view.View v, float cornerDp) {
        if (v == null) return;
        v.setClickable(true);
        v.setFocusable(true);
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            android.graphics.drawable.Drawable content = v.getBackground();
            android.graphics.drawable.GradientDrawable mask = new android.graphics.drawable.GradientDrawable();
            mask.setColor(0xFFFFFFFF);
            mask.setCornerRadius(cornerDp * c.getResources().getDisplayMetrics().density);
            android.content.res.ColorStateList tint =
                    android.content.res.ColorStateList.valueOf(0x1FFFFFFF);
            v.setBackground(new android.graphics.drawable.RippleDrawable(tint, content, mask));
        }
    }
}
