package com.buddyapps.habittracker.auth;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.buddyapps.habittracker.core.Theme;
import com.buddyapps.habittracker.core.Ui;

/** 6-digit passcode pad, Apple-style. */
public class PinPadView extends LinearLayout {
    public interface Listener {
        void onSubmit(String pin);
    }

    private static final int DOT_COUNT = 6;

    // Explicit per-mode colors, so the pad always stays readable whatever
    // moment the theme is applied (it has been built before the theme in the
    // past, which left dark keys with dark digits).
    private static final int L_KEY = 0xFFE4E4EA;
    private static final int L_KEY_PRESSED = 0xFFD2D2DA;
    private static final int L_DIGIT = 0xFF111114;
    private static final int L_DOT_EMPTY = 0xFFC4C4CB;
    private static final int L_DOT_FULL = 0xFF111114;
    private static final int D_KEY = 0xFF2C2C2E;
    private static final int D_KEY_PRESSED = 0xFF48484A;
    private static final int D_DIGIT = 0xFFFFFFFF;
    private static final int D_DOT_EMPTY = 0xFF5A5A61;
    private static final int D_DOT_FULL = 0xFFFFFFFF;

    private final StringBuilder pin = new StringBuilder();
    private final TextView message;
    private final View[] dots = new View[DOT_COUNT];
    private final TextView[] keys = new TextView[11];
    private final String[] labels = new String[11];
    private int keyCount = 0;
    private Listener listener;

    public PinPadView(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Ui.pxInt(context, 16);
        setPadding(pad, 0, pad, pad);

        message = new TextView(context);
        message.setTextColor(Theme.TEXT_SECONDARY);
        message.setTextSize(Theme.T_CAPTION);
        message.setGravity(Gravity.CENTER);
        message.setMinHeight(Ui.pxInt(context, 20));
        addView(message);

        LinearLayout dotsRow = new LinearLayout(context);
        dotsRow.setOrientation(HORIZONTAL);
        dotsRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams drlp = new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        drlp.topMargin = Ui.pxInt(context, 18);
        drlp.bottomMargin = Ui.pxInt(context, 36);
        dotsRow.setLayoutParams(drlp);
        for (int i = 0; i < DOT_COUNT; i++) {
            View dot = new View(context);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    Ui.pxInt(context, 14), Ui.pxInt(context, 14));
            dlp.leftMargin = Ui.pxInt(context, 10);
            dlp.rightMargin = Ui.pxInt(context, 10);
            dot.setLayoutParams(dlp);
            dotsRow.addView(dot);
            dots[i] = dot;
        }
        addView(dotsRow);

        addView(row(context, "1", "2", "3"));
        addView(row(context, "4", "5", "6"));
        addView(row(context, "7", "8", "9"));
        addView(row(context, "", "0", "Delete"));

        restyle();
    }

    public void setListener(Listener l) { this.listener = l; }

    public void setMessage(String text) {
        message.setText(text == null ? "" : text);
        message.setTextColor(Theme.TEXT_SECONDARY);
    }

    public void setError(String text) {
        message.setText(text == null ? "" : text);
        message.setTextColor(Theme.BAD);
    }

    public String getMessageTextSafe() { return message.getText() == null ? "" : message.getText().toString(); }

    public void clear() { pin.setLength(0); renderDots(); }

    public String getPin() { return pin.toString(); }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        // Re-apply colors once the window (and the theme) is certainly in place.
        restyle();
    }

    private LinearLayout row(Context c, String a, String b, String d) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(HORIZONTAL);
        r.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.pxInt(c, 10);
        r.setLayoutParams(lp);
        r.addView(key(c, a));
        r.addView(key(c, b));
        r.addView(key(c, d));
        return r;
    }

    private View key(Context c, final String label) {
        TextView b = new TextView(c);
        b.setText(label);
        boolean empty = label == null || label.length() == 0;
        boolean action = "Delete".equals(label);
        b.setTextSize(action ? 16 : 28);
        b.setTypeface(action ? Typeface.create("sans-serif", Typeface.NORMAL)
                : Typeface.create("sans-serif-light", Typeface.NORMAL));
        b.setGravity(Gravity.CENTER);
        b.setClickable(!empty);
        b.setFocusable(!empty);
        b.setVisibility(empty ? INVISIBLE : VISIBLE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                Ui.pxInt(c, 76), Ui.pxInt(c, 76));
        lp.leftMargin = Ui.pxInt(c, 13);
        lp.rightMargin = Ui.pxInt(c, 13);
        b.setLayoutParams(lp);
        b.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                handle(label);
            }
        });
        if (keyCount < keys.length) {
            keys[keyCount] = b;
            labels[keyCount] = label;
            keyCount++;
        }
        return b;
    }

    /** Applies text and background colors for the current light/dark mode. */
    private void restyle() {
        boolean light = !Theme.isDark();
        for (int i = 0; i < keyCount; i++) {
            TextView k = keys[i];
            String label = labels[i];
            if (k == null) continue;
            boolean action = "Delete".equals(label);
            k.setTextColor(action ? Theme.TEXT_SECONDARY : (light ? L_DIGIT : D_DIGIT));
            k.setBackground(keyBackground(light, action));
        }
        message.setTextColor(Theme.TEXT_SECONDARY);
        renderDots();
    }

    private Drawable keyBackground(boolean light, boolean action) {
        Context c = getContext();
        if (action) {
            // "Delete" is plain text, no circle, with a light press tint.
            StateListDrawable states = new StateListDrawable();
            GradientDrawable pressed = new GradientDrawable();
            pressed.setColor(light ? 0x14000000 : 0x1AFFFFFF);
            pressed.setCornerRadius(Ui.pxInt(c, 12));
            states.addState(new int[] { android.R.attr.state_pressed }, pressed);
            states.addState(new int[0], new ColorDrawable(0x00000000));
            return states;
        }
        GradientDrawable normal = new GradientDrawable();
        normal.setShape(GradientDrawable.OVAL);
        normal.setColor(light ? L_KEY : D_KEY);

        GradientDrawable pressed = new GradientDrawable();
        pressed.setShape(GradientDrawable.OVAL);
        pressed.setColor(light ? L_KEY_PRESSED : D_KEY_PRESSED);

        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] { android.R.attr.state_pressed }, pressed);
        states.addState(new int[0], normal);
        return states;
    }

    private GradientDrawable dotBg(boolean filled) {
        boolean light = !Theme.isDark();
        int color = light ? (filled ? L_DOT_FULL : L_DOT_EMPTY) : (filled ? D_DOT_FULL : D_DOT_EMPTY);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(filled ? color : 0x00000000);
        d.setStroke(Ui.pxInt(getContext(), filled ? 0f : 1.2f), color);
        return d;
    }

    private void handle(String label) {
        if (label == null || label.length() == 0) return;
        if ("Delete".equals(label)) {
            if (pin.length() > 0) pin.deleteCharAt(pin.length() - 1);
        } else {
            if (pin.length() < PinStore.MAX_LEN) pin.append(label);
        }
        renderDots();
        // 6 digits: submit automatically, Apple style.
        if (pin.length() == PinStore.MAX_LEN && listener != null) {
            post(new Runnable() {
                @Override public void run() {
                    if (listener != null && pin.length() == PinStore.MAX_LEN) {
                        listener.onSubmit(pin.toString());
                    }
                }
            });
        }
    }

    private void renderDots() {
        for (int i = 0; i < DOT_COUNT; i++) {
            dots[i].setBackground(dotBg(i < pin.length()));
        }
    }
}
