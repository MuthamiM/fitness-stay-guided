package com.buddyapps.habittracker.features.track;

import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;

import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.data.SettingsDao;
import com.buddyapps.habittracker.data.SleepDao;
import com.buddyapps.habittracker.features.sleep.SleepRecord;

import java.util.Calendar;

public class SleepDetector {
    public interface Listener {
        void onSleepStateChanged(boolean sleeping);
        void onAutoSleepSaved(SleepRecord record);
    }

    private static final int STATE_IDLE = 0;
    private static final int STATE_CANDIDATE = 1;
    private static final int STATE_SLEEPING = 2;

    private static final long CANDIDATE_MS = 15L * 60L * 1000L;
    private static final long SLEEP_CONFIRM_MS = 30L * 60L * 1000L;
    private static final int MAX_STEPS_MOVEMENT = 20;
    // Brief night unlocks (e.g. pausing music) must not end sleep; require this long.
    private static final long WAKE_GRACE_MS = 15L * 60L * 1000L;

    private final Context context;
    private final SleepDao sleepDao;
    private final SettingsDao settings;
    private final StepsMonitor stepsMonitor;
    private final Listener listener;
    private final Handler handler;

    private boolean registered = false;
    private boolean sleeping = false;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) return;
            String action = intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                onScreenOff();
            } else if (Intent.ACTION_SCREEN_ON.equals(action) || Intent.ACTION_USER_PRESENT.equals(action)) {
                onScreenOnOrUnlock(action);
            }
        }
    };

    private final Runnable candidateCheck = new Runnable() {
        @Override
        public void run() { evaluate(); }
    };

    public SleepDetector(Context context, SleepDao sleepDao, SettingsDao settings, StepsMonitor stepsMonitor, Handler handler, Listener listener) {
        this.context = context.getApplicationContext();
        this.sleepDao = sleepDao;
        this.settings = settings;
        this.stepsMonitor = stepsMonitor;
        this.handler = handler;
        this.listener = listener;
    }

    public synchronized void start() {
        if (registered) return;
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        try {
            context.registerReceiver(receiver, f);
            registered = true;
        } catch (Exception ignored) {
            registered = false;
        }
        loadState();
        scheduleCheck();
    }

    public synchronized void stop() {
        handler.removeCallbacks(candidateCheck);
        if (registered) {
            try { context.unregisterReceiver(receiver); } catch (Exception ignored) { }
            registered = false;
        }
    }

    public synchronized boolean isSleeping() {
        return sleeping;
    }

    public synchronized void onStepsUpdated(int todaySteps) {
        // If in candidate/sleep, movement can cancel/end.
        evaluate();
    }

    public synchronized void evaluate() {
        handler.removeCallbacks(candidateCheck);
        long now = System.currentTimeMillis();
        int state = settings.getInt(TrackPrefs.KEY_SLEEP_STATE, STATE_IDLE);
        long candidateTs = settings.getLong(TrackPrefs.KEY_SLEEP_CANDIDATE_TS, 0L);
        long startTs = settings.getLong(TrackPrefs.KEY_SLEEP_START_TS, 0L);
        long screenOffTs = settings.getLong(TrackPrefs.KEY_LAST_SCREEN_OFF_TS, 0L);
        int baseSteps = settings.getInt(TrackPrefs.KEY_SLEEP_STEPS_BASE, stepsMonitor.getCurrentSteps());
        int stepsNow = stepsMonitor.getCurrentSteps();
        boolean screenOff = isScreenOff();
        boolean inWindow = isInSleepWindow(now);
        int moved = Math.max(0, stepsNow - baseSteps);

        if (state == STATE_SLEEPING) {
            sleeping = true;
            boolean wakeActive = settings.getBool(TrackPrefs.KEY_SLEEP_WAKE_ACTIVE, false);
            long wakeTs = settings.getLong(TrackPrefs.KEY_SLEEP_WAKE_CANDIDATE_TS, 0L);
            boolean wakeNow = !screenOff || moved > MAX_STEPS_MOVEMENT;
            if (wakeNow) {
                if (!wakeActive || wakeTs <= 0L) {
                    wakeActive = true;
                    wakeTs = now;
                    settings.putBool(TrackPrefs.KEY_SLEEP_WAKE_ACTIVE, true);
                    settings.putLong(TrackPrefs.KEY_SLEEP_WAKE_CANDIDATE_TS, wakeTs);
                }
                long wakeFor = now - wakeTs;
                boolean sustained = wakeFor >= WAKE_GRACE_MS;
                boolean waking = !inWindow || moved > MAX_STEPS_MOVEMENT;
                if (sustained && waking) {
                    endSleep(now, "sustained_wake");
                    return;
                }
                long delay = (wakeTs + WAKE_GRACE_MS) - now;
                if (delay < 5000L) delay = 5000L;
                handler.postDelayed(candidateCheck, delay);
                return;
            }
            // Screen is off again and still resting: resume the same session.
            if (wakeActive) clearWakeCandidate();
            scheduleCheck();
            return;
        }

        if (state == STATE_CANDIDATE) {
            if (!screenOff) {
                clearCandidate();
                return;
            }
            if (!inWindow) {
                clearCandidate();
                return;
            }
            if (moved > MAX_STEPS_MOVEMENT) {
                clearCandidate();
                return;
            }
            if (candidateTs <= 0L) {
                candidateTs = screenOffTs > 0L ? screenOffTs : now;
                settings.putLong(TrackPrefs.KEY_SLEEP_CANDIDATE_TS, candidateTs);
            }
            if (now - candidateTs >= SLEEP_CONFIRM_MS) {
                // Confirm sleep (must have been >=30 min and still screen off, low movement)
                beginSleep(candidateTs);
                return;
            }
            long delay = (candidateTs + SLEEP_CONFIRM_MS) - now;
            if (delay < 5000L) delay = 5000L;
            handler.postDelayed(candidateCheck, delay);
            return;
        }

        // IDLE
        sleeping = false;
        if (screenOff && inWindow && screenOffTs > 0L && now - screenOffTs >= CANDIDATE_MS && moved <= MAX_STEPS_MOVEMENT) {
            settings.putInt(TrackPrefs.KEY_SLEEP_STATE, STATE_CANDIDATE);
            settings.putLong(TrackPrefs.KEY_SLEEP_CANDIDATE_TS, screenOffTs);
            settings.putInt(TrackPrefs.KEY_SLEEP_STEPS_BASE, stepsNow);
            long delay = (screenOffTs + SLEEP_CONFIRM_MS) - now;
            if (delay < 5000L) delay = 5000L;
            handler.postDelayed(candidateCheck, delay);
        } else if (screenOff && inWindow) {
            long target = (screenOffTs > 0L ? screenOffTs : now) + CANDIDATE_MS;
            long delay = target - now;
            if (delay < 5000L) delay = 5000L;
            handler.postDelayed(candidateCheck, delay);
        }
    }

    private void onScreenOff() {
        long now = System.currentTimeMillis();
        settings.putLong(TrackPrefs.KEY_LAST_SCREEN_OFF_TS, now);
        // Wake candidate is evaluated in evaluate(): if screen off and still resting it is
        // cleared and the same sleep session resumes; sustained movement keeps the grace.
        // Capture step baseline at screen off for movement check.
        if (settings.getInt(TrackPrefs.KEY_SLEEP_STATE, STATE_IDLE) == STATE_IDLE) {
            settings.putInt(TrackPrefs.KEY_SLEEP_STEPS_BASE, stepsMonitor.getCurrentSteps());
        }
        evaluate();
    }

    private void onScreenOnOrUnlock(String action) {
        int state = settings.getInt(TrackPrefs.KEY_SLEEP_STATE, STATE_IDLE);
        if (state == STATE_SLEEPING) {
            // Do not end sleep on a brief unlock (e.g. pausing music at midnight).
            // Start a wake candidate and only end after WAKE_GRACE_MS of sustained wake.
            long now = System.currentTimeMillis();
            if (!settings.getBool(TrackPrefs.KEY_SLEEP_WAKE_ACTIVE, false)) {
                settings.putBool(TrackPrefs.KEY_SLEEP_WAKE_ACTIVE, true);
                settings.putLong(TrackPrefs.KEY_SLEEP_WAKE_CANDIDATE_TS, now);
            }
            handler.removeCallbacks(candidateCheck);
            handler.postDelayed(candidateCheck, WAKE_GRACE_MS);
        } else {
            // If we were only a candidate, cancel.
            clearCandidate();
        }
    }

    private void clearWakeCandidate() {
        settings.putBool(TrackPrefs.KEY_SLEEP_WAKE_ACTIVE, false);
        settings.putLong(TrackPrefs.KEY_SLEEP_WAKE_CANDIDATE_TS, 0L);
    }

    private void beginSleep(long startTs) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(startTs);
        String day = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(c.getTime()); // start date
        int startMin = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
        settings.putInt(TrackPrefs.KEY_SLEEP_STATE, STATE_SLEEPING);
        settings.putLong(TrackPrefs.KEY_SLEEP_START_TS, startTs);
        settings.put("sleep_start_day", day);
        settings.putInt(TrackPrefs.KEY_SLEEP_START_MIN, startMin);
        settings.putInt(TrackPrefs.KEY_SLEEP_STEPS_BASE, stepsMonitor.getCurrentSteps());
        clearWakeCandidate();
        sleeping = true;
        if (listener != null) listener.onSleepStateChanged(true);
        scheduleCheck();
    }

    private void endSleep(long endTs, String reason) {
        long startTs = settings.getLong(TrackPrefs.KEY_SLEEP_START_TS, 0L);
        String day = settings.get("sleep_start_day", "");
        int startMin = settings.getInt(TrackPrefs.KEY_SLEEP_START_MIN, 0);
        if (startTs <= 0L) {
            // recover
            startTs = endTs - SLEEP_CONFIRM_MS;
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(startTs);
            day = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(c.getTime());
            startMin = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
        }
        Calendar end = Calendar.getInstance();
        end.setTimeInMillis(endTs);
        int endMin = end.get(Calendar.HOUR_OF_DAY) * 60 + end.get(Calendar.MINUTE);
        int duration = SleepRecord.duration(startMin, endMin);
        // Ignore absurdly short/negative (should not happen given confirm window)
        if (duration >= 30 && day != null && day.length() > 0) {
            SleepRecord existing = sleepDao.getByDay(day);
            if (existing == null) {
                SleepRecord rec = new SleepRecord(day, startMin, endMin, duration, SleepRecord.SOURCE_AUTO, 0);
                boolean inserted = sleepDao.insertIfAbsent(rec);
                if (inserted && listener != null) listener.onAutoSleepSaved(rec);
            } else {
                // Manual row exists or auto exists; never overwrite manual row.
                // If existing is auto and this is longer? keep existing to avoid churn.
            }
        }
        clearSleepState();
    }

    private void cancelSleepSession() {
        // Do not write a sleep record.
        clearSleepState();
    }

    private void clearCandidate() {
        clearWakeCandidate();
        settings.putInt(TrackPrefs.KEY_SLEEP_STATE, STATE_IDLE);
        settings.putLong(TrackPrefs.KEY_SLEEP_CANDIDATE_TS, 0L);
        settings.putLong(TrackPrefs.KEY_SLEEP_START_TS, 0L);
        settings.put("sleep_start_day", "");
        settings.putInt(TrackPrefs.KEY_SLEEP_START_MIN, 0);
        sleeping = false;
    }

    private void clearSleepState() {
        clearCandidate();
        if (listener != null) listener.onSleepStateChanged(false);
    }

    private void loadState() {
        sleeping = settings.getInt(TrackPrefs.KEY_SLEEP_STATE, STATE_IDLE) == STATE_SLEEPING;
    }

    private void scheduleCheck() {
        handler.removeCallbacks(candidateCheck);
        handler.postDelayed(candidateCheck, 5 * 60 * 1000L);
    }

    private boolean isScreenOff() {
        // Keyguard/interactive checks are best-effort; screen-off is tracked by receiver state.
        // If last event was screen off and no screen on received, treat as off.
        // Also check display state via power manager.
        try {
            android.os.PowerManager pm = (android.os.PowerManager) context.getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                if (android.os.Build.VERSION.SDK_INT >= 20) {
                    return !pm.isInteractive();
                }
                return !pm.isScreenOn();
            }
        } catch (Exception ignored) { }
        // fallback: infer from state timestamps
        long off = settings.getLong(TrackPrefs.KEY_LAST_SCREEN_OFF_TS, 0L);
        int state = settings.getInt(TrackPrefs.KEY_SLEEP_STATE, STATE_IDLE);
        return state != STATE_IDLE && off > 0L;
    }

    private boolean isInSleepWindow(long nowMs) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(nowMs);
        int hour = c.get(Calendar.HOUR_OF_DAY);
        // 20:00-23:59 or 00:00-10:59
        return hour >= 20 || hour < 11;
    }
}
