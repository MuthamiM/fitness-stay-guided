package com.buddyapps.habittracker.auth;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.buddyapps.habittracker.app.MainActivity;
import com.buddyapps.habittracker.core.Db;
import com.buddyapps.habittracker.core.Session;
import com.buddyapps.habittracker.core.Theme;
import com.buddyapps.habittracker.core.Ui;
import com.buddyapps.habittracker.data.Migrator;
import com.buddyapps.habittracker.data.SettingsDao;

/** PIN setup / unlock gate. No back door. */
public class LockActivity extends Activity {
    private PinStore pinStore;
    private PinPadView pad;
    private TextView title;
    private TextView subtitle;
    private LinearLayout card;

    private boolean creating = false;
    private String firstPin = null;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            updateLockout();
            if (pinStore != null && pinStore.lockoutRemainingMs() > 0) {
                handler.postDelayed(this, 250);
            }
        }
    };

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
        pinStore = new PinStore(settings);

        // Session token persists in settings (SQLite), so cache clear does not log out.
        if (pinStore.hasPin() && Session.isUnlocked(settings)) {
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            finish();
            return;
        }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Theme.BG);

        card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        int padPx = Ui.pxInt(this, 24);
        card.setPadding(padPx, Ui.pxInt(this, 40), padPx, padPx);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        clp.gravity = Gravity.CENTER;
        root.addView(card, clp);

        title = new TextView(this);
        title.setTextColor(Theme.TEXT_PRIMARY);
        title.setTextSize(Theme.T_H1);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setLetterSpacing(-0.01f);
        title.setGravity(Gravity.CENTER);
        card.addView(title);

        subtitle = new TextView(this);
        subtitle.setTextColor(Theme.TEXT_SECONDARY);
        subtitle.setTextSize(Theme.T_CAPTION);
        subtitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.pxInt(this, 8);
        slp.bottomMargin = Ui.pxInt(this, 8);
        subtitle.setLayoutParams(slp);
        card.addView(subtitle);

        pad = new PinPadView(this);
        pad.setListener(new PinPadView.Listener() {
            @Override
            public void onSubmit(String pin) {
                onPin(pin);
            }
        });
        card.addView(pad);

        setContentView(root);
        setupMode();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Session.onResumed();
        updateLockout();
    }

    @Override
    protected void onPause() {
        Session.onPaused(new SettingsDao(Db.get(this)));
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(tick);
    }

    @Override
    public void onBackPressed() {
        // No back door.
        moveTaskToBack(true);
    }

    private void setupMode() {
        if (!pinStore.hasPin()) {
            creating = true;
            firstPin = null;
            title.setText("Set Passcode");
            subtitle.setTextColor(Theme.TEXT_SECONDARY);
            subtitle.setText("Enter a 6-digit passcode.");
            pad.setMessage("");
            pad.clear();
        } else {
            creating = false;
            title.setText("Enter Passcode");
            subtitle.setTextColor(Theme.TEXT_SECONDARY);
            subtitle.setText("");
            pad.setMessage("");
            pad.clear();
            updateLockout();
        }
    }

    private void onPin(String pin) {
        if (pinStore.lockoutRemainingMs() > 0) {
            updateLockout();
            pad.clear();
            return;
        }

        if (creating) {
            if (!pinStore.isValidPinFormat(pin)) {
                showError("Passcode must be 6 digits.");
                pad.clear();
                return;
            }
            if (firstPin == null) {
                firstPin = pin;
                pad.clear();
                pad.setMessage("");
                subtitle.setText("Enter your passcode again.");
                return;
            }
            if (!firstPin.equals(pin)) {
                firstPin = null;
                pad.clear();
                pad.setMessage("");
                subtitle.setText("Passcodes didn't match. Try again.");
                shake();
                return;
            }
            boolean ok = pinStore.createPin(pin);
            if (!ok) {
                firstPin = null;
                showError("Could not save passcode. Try again.");
                pad.clear();
                return;
            }
            unlockAndEnter();
            return;
        }

        PinStore.VerifyResult r = pinStore.verify(pin);
        if (r.ok) {
            unlockAndEnter();
            return;
        }
        if (r.noPin || r.corrupt) {
            pinStore.clearForRecovery();
            setupMode();
            subtitle.setText("Passcode was reset. Please set a new one.");
            return;
        }
        if (r.locked) {
            pad.clear();
            updateLockout();
            shake();
            return;
        }
        // wrong
        pad.clear();
        showError("Wrong passcode. " + r.attemptsLeft + " tries left.");
        pad.setMessage("");
    }

    private void updateLockout() {
        long rem = pinStore.lockoutRemainingMs();
        if (rem > 0) {
            long sec = (rem + 999) / 1000;
            subtitle.setTextColor(Theme.BAD);
            subtitle.setText("Try again in " + sec + " seconds.");
            pad.setMessage("");
            pad.setAlpha(0.5f);
            handler.removeCallbacks(tick);
            handler.postDelayed(tick, 250);
        } else {
            pad.setAlpha(1f);
            if (!creating && pinStore.hasPin() && "Locked".contentEquals(pad.getMessageTextSafe())) {
                subtitle.setTextColor(Theme.TEXT_SECONDARY);
                subtitle.setText("Enter your 6-digit passcode.");
                pad.setMessage("");
            }
        }
    }

    private void showError(String msg) {
        subtitle.setTextColor(Theme.BAD);
        subtitle.setText(msg);
        shake();
    }

    private void shake() {
        ObjectAnimator a = ObjectAnimator.ofFloat(card, "translationX", 0f, -24f, 24f, -16f, 16f, -8f, 8f, 0f);
        a.setDuration(280);
        a.start();
    }

    private void unlockAndEnter() {
        Session.markUnlocked(new SettingsDao(Db.get(this)));
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        finish();
    }
}
