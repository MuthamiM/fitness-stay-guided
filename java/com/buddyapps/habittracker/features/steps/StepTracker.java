package com.buddyapps.habittracker.features.steps;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;

import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.data.SettingsDao;
import com.buddyapps.habittracker.data.StepsDao;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Reads TYPE_STEP_COUNTER. Cumulative since boot, so we keep a per-day baseline.
 * Sensor read runs on a worker thread (never blocks UI). Math is shared with TrackService.
 */
public class StepTracker {
    public static final String STATUS_OK = "ok";
    public static final String STATUS_NO_SENSOR = "no_sensor";
    public static final String STATUS_NO_PERMISSION = "no_permission";

    public interface Callback {
        void onResult(Result result);
    }

    public static class Result {
        public final String status;
        public final int stepsToday;
        public Result(String status, int stepsToday) { this.status = status; this.stepsToday = stepsToday; }
    }

    private final Context context;
    private final StepsDao stepsDao;
    private final SettingsDao settings;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public StepTracker(Context context, StepsDao stepsDao, SettingsDao settings) {
        this.context = context.getApplicationContext();
        this.stepsDao = stepsDao;
        this.settings = settings;
    }

    public static boolean needsRuntimePermission() {
        return Build.VERSION.SDK_INT >= 29; // Q
    }

    public static boolean hasPermission(Context context) {
        if (!needsRuntimePermission()) return true;
        return context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED;
    }

    public static void requestPermission(Activity activity, int requestCode) {
        if (Build.VERSION.SDK_INT >= 23 && needsRuntimePermission()) {
            activity.requestPermissions(new String[] { Manifest.permission.ACTIVITY_RECOGNITION }, requestCode);
        }
    }

    public boolean hasSensor() {
        SensorManager sm = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        if (sm == null) return false;
        return sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null;
    }

    /**
     * Async read: never blocks the UI thread. Posts result to main looper.
     */
    public void readAndUpdateAsync(final Callback cb) {
        // Quick checks on caller thread are fine (no sleep).
        if (!hasPermission(context)) {
            postResult(cb, new Result(STATUS_NO_PERMISSION, getStoredToday(stepsDao, settings, DateUtils.today())));
            return;
        }
        final SensorManager sm = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        if (sm == null) {
            postResult(cb, new Result(STATUS_NO_SENSOR, getStoredToday(stepsDao, settings, DateUtils.today())));
            return;
        }
        final Sensor sensor = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER);
        if (sensor == null) {
            postResult(cb, new Result(STATUS_NO_SENSOR, getStoredToday(stepsDao, settings, DateUtils.today())));
            return;
        }

        final int storedBefore = getStoredToday(stepsDao, settings, DateUtils.today());
        new Thread(new Runnable() {
            @Override
            public void run() {
                Result r = readBlocking(sm, sensor, storedBefore);
                postResult(cb, r);
            }
        }, "step-read").start();
    }

    private void postResult(final Callback cb, final Result r) {
        if (cb == null) return;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                cb.onResult(r);
            }
        });
    }

    /**
     * Worker-thread blocking read. Registers sensor on a HandlerThread looper so callback can fire.
     */
    private Result readBlocking(SensorManager sm, Sensor sensor, int storedBefore) {
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<Float> valueRef = new AtomicReference<Float>(null);
        final AtomicBoolean got = new AtomicBoolean(false);

        HandlerThread ht = new HandlerThread("step-sensor");
        ht.start();
        Handler workerHandler = new Handler(ht.getLooper());

        final SensorEventListener listener = new SensorEventListener() {
            @Override
            public void onSensorChanged(SensorEvent event) {
                if (event == null || event.values == null || event.values.length == 0) return;
                if (got.compareAndSet(false, true)) {
                    valueRef.set(Float.valueOf(event.values[0]));
                    latch.countDown();
                }
            }

            @Override
            public void onAccuracyChanged(Sensor s, int a) { }
        };

        boolean registered = sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL, workerHandler);
        if (!registered) {
            ht.quitSafely();
            return new Result(STATUS_NO_SENSOR, storedBefore);
        }
        try {
            // Wait on worker thread only (never UI thread).
            latch.await(1200, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        } finally {
            try { sm.unregisterListener(listener); } catch (Exception ignored) { }
            ht.quitSafely();
        }

        Float v = valueRef.get();
        if (v == null || v.floatValue() < 0f) {
            // No event delivered (some OEMs). Keep stored value.
            return new Result(STATUS_OK, storedBefore);
        }

        long counter = (long) v.floatValue();
        int todaySteps = applyCounter(settings, stepsDao, DateUtils.today(), counter, System.currentTimeMillis());
        return new Result(STATUS_OK, todaySteps);
    }

    /**
     * Shared step math: compute/store today's steps from a cumulative TYPE_STEP_COUNTER value.
     * One baseline per day in settings; never double-counts because delta is (counter-baseline).
     */
    public static synchronized int applyCounter(SettingsDao settings, StepsDao stepsDao, String today, long counterNow, long nowMs) {
        int storedToday = getStoredToday(stepsDao, settings, today);
        String stepsDay = settings.get("stepsDay", "");
        boolean hasBaseline = settings.get("stepsBaseline", null) != null;
        long baseline = parseLong(settings.get("stepsBaseline", "0"), 0L);
        int stored = Math.max(0, storedToday);

        // Persist last seen counter so day rollover can start from the real midnight value.
        settings.put("stepsLastCounter", String.valueOf(counterNow));
        settings.putLong("stepsLastCounterTs", nowMs);
        settings.put("stepsLastCounterDay", today);

        if (!today.equals(stepsDay)) {
            // New day: prefer the last counter seen on the previous day (closest to midnight)
            // so steps taken since midnight are not dropped. Fall back to counterNow only when
            // there is no prior counter sample.
            long prevCounter = parseLong(settings.get("stepsPrevDayLastCounter", String.valueOf(counterNow)), counterNow);
            long prevTs = settings.getLong("stepsPrevDayLastCounterTs", 0L);
            String prevDay = settings.get("stepsPrevDayLastCounterDay", "");
            long newBaseline = counterNow;
            if (prevDay != null && prevDay.length() > 0 && !today.equals(prevDay) && prevTs > 0L) {
                // Only trust it if it looks like the same boot counter sequence.
                if (prevCounter <= counterNow && (counterNow - prevCounter) < 200000L) {
                    newBaseline = prevCounter;
                }
            }
            // Keep yesterday's stored total as-is (already in DB/settings from previous day).
            settings.put("stepsDay", today);
            settings.put("stepsBaseline", String.valueOf(newBaseline));
            settings.put("stepsToday", "0");
            settings.put("stepsDetectorExtra", "0");
            settings.put("stepsDetectorDay", today);
            baseline = newBaseline;
            stored = 0;
            // reset hourly tracking for the new day
            settings.put("stepsHourEpoch", "");
            settings.put("stepsHourBase", "0");
        } else if (!hasBaseline) {
            // Missing baseline: rebase from stored count (keep signed baseline).
            baseline = counterNow - (long) stored;
            settings.put("stepsBaseline", String.valueOf(baseline));
        } else if (counterNow < baseline) {
            // Reboot / counter reset: keep stored count and rebase so deltas continue.
            baseline = counterNow - (long) stored;
            settings.put("stepsBaseline", String.valueOf(baseline));
        }

        // Always remember the most recent counter as "previous day" candidate for next rollover.
        settings.put("stepsPrevDayLastCounter", String.valueOf(counterNow));
        settings.putLong("stepsPrevDayLastCounterTs", nowMs);
        settings.put("stepsPrevDayLastCounterDay", today);

        long delta = counterNow - baseline;
        int result;
        if (delta <= 0L) {
            result = 0;
        } else if (delta > (long) Integer.MAX_VALUE) {
            result = Integer.MAX_VALUE;
        } else {
            result = (int) delta;
        }
        // Clamp result for display/storage floor only; signed baseline remains persisted above.
        if (result < stored) result = stored;
        if (result < 0) result = 0;

        // Add detector fallback extra only when explicitly enabled for today (set by monitor
        // when the hardware counter is unavailable/stale). Default is 0 so no double counting.
        int extra = 0;
        if (today.equals(settings.get("stepsDetectorDay", ""))) {
            extra = parseInt(settings.get("stepsDetectorExtra", "0"), 0);
            if (extra < 0) extra = 0;
        }
        int total = result + extra;
        if (total < stored) total = stored;
        if (total < 0) total = 0;

        // Persist count + baseline atomically in this synchronized method.
        stepsDao.upsert(today, total);
        settings.put("stepsToday", String.valueOf(total));
        settings.put("stepsBaseline", String.valueOf(baseline));
        updateHourly(settings, stepsDao, today, total, nowMs);
        return total;
    }

    private static void updateHourly(SettingsDao settings, StepsDao stepsDao, String today, int todaySteps, long nowMs) {
        long hourEpoch = nowMs / 3600000L;
        String hourKey = String.valueOf(hourEpoch);
        String storedHour = settings.get("stepsHourEpoch", "");
        int hourBase = parseInt(settings.get("stepsHourBase", "0"), 0);
        String hourDay = settings.get("stepsHourDay", "");
        if (!today.equals(hourDay) || storedHour == null || storedHour.length() == 0) {
            // initialize hourly bucket
            settings.put("stepsHourEpoch", hourKey);
            settings.put("stepsHourDay", today);
            settings.put("stepsHourBase", String.valueOf(todaySteps));
            hourBase = todaySteps;
            storedHour = hourKey;
        } else if (!hourKey.equals(storedHour)) {
            // finalize previous bucket
            long prevHour = parseLong(storedHour, hourEpoch);
            int prevSteps = Math.max(0, todaySteps - hourBase);
            stepsDao.upsertHourly(prevHour, prevSteps);
            // start new bucket
            settings.put("stepsHourEpoch", hourKey);
            settings.put("stepsHourDay", today);
            settings.put("stepsHourBase", String.valueOf(todaySteps));
            hourBase = todaySteps;
        }
        int bucketSteps = Math.max(0, todaySteps - hourBase);
        stepsDao.upsertHourly(hourEpoch, bucketSteps);
    }

    public static int getStoredToday(StepsDao stepsDao, SettingsDao settings, String today) {
        int fromDb = stepsDao.getCount(today);
        int fromSettings = parseInt(settings.get("stepsToday", "0"), 0);
        if (fromDb > 0) return fromDb;
        if (today.equals(settings.get("stepsDay", ""))) return fromSettings;
        return 0;
    }

    public int getStoredToday() {
        return getStoredToday(stepsDao, settings, DateUtils.today());
    }

    public List<StepsDao.DayCount> last7(String today) {
        return stepsDao.lastNDays(today, 7);
    }

    public int avg30(String today) {
        int sum = stepsDao.sumLastNDays(today, 30);
        return sum / 30;
    }

    private static long parseLong(String s, long def) {
        try { return Long.parseLong(s); } catch (Exception e) { return def; }
    }
    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s); } catch (Exception e) { return def; }
    }
}
