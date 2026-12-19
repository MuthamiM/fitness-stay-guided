package com.buddyapps.habittracker.features.track;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.HandlerThread;

import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.data.SettingsDao;
import com.buddyapps.habittracker.data.StepsDao;
import com.buddyapps.habittracker.features.steps.StepTracker;

public class StepsMonitor {
    public interface Listener {
        void onStepsUpdated(int todaySteps);
    }

    private static final long COUNTER_STALE_MS = 15L * 60L * 1000L;

    private final Context context;
    private final StepsDao stepsDao;
    private final SettingsDao settings;
    private final Listener listener;
    private HandlerThread thread;
    private Handler handler;
    private SensorManager sm;
    private Sensor sensor;
    private Sensor detectorSensor;
    private boolean running = false;
    private long lastPersistMs = 0L;
    private int lastPersistedSteps = -1;
    private long lastCounter = -1L;
    private long lastCounterEventMs = 0L;
    private boolean detectorRegistered = false;
    private int detectorSessionSteps = 0;

    private final SensorEventListener sensorListener = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent event) {
            if (event == null || event.values == null || event.values.length == 0) return;
            long counter = (long) event.values[0];
            lastCounter = counter;
            lastCounterEventMs = System.currentTimeMillis();
            // Counter is authoritative; drop any detector fallback extra to avoid double counting.
            String today = DateUtils.today();
            if (today.equals(settings.get("stepsDetectorDay", ""))) {
                settings.put("stepsDetectorExtra", "0");
            }
            maybePersist(false);
        }

        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) { }
    };

    private final SensorEventListener detectorListener = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent event) {
            if (event == null || event.values == null || event.values.length == 0) return;
            // Each TYPE_STEP_DETECTOR event is ~1 step. Only count when counter is unavailable/stale.
            if (lastCounter >= 0 && lastCounterEventMs > 0L && (System.currentTimeMillis() - lastCounterEventMs) <= COUNTER_STALE_MS) {
                return;
            }
            int add = Math.max(1, Math.round(event.values[0]));
            detectorSessionSteps += add;
            String today = DateUtils.today();
            String day = settings.get("stepsDetectorDay", "");
            int extra = today.equals(day) ? parseInt(settings.get("stepsDetectorExtra", "0"), 0) : 0;
            extra = Math.max(0, extra) + add;
            settings.put("stepsDetectorDay", today);
            settings.put("stepsDetectorExtra", String.valueOf(extra));
            // Persist through normal path so DB/UI update.
            if (lastCounter >= 0) {
                persistNow();
            } else {
                // No counter at all: store extra as today's total.
                int stored = StepTracker.getStoredToday(stepsDao, settings, today);
                int total = Math.max(stored, extra);
                stepsDao.upsert(today, total);
                settings.put("stepsToday", String.valueOf(total));
                settings.put("stepsDay", today);
                lastPersistMs = System.currentTimeMillis();
                lastPersistedSteps = total;
                if (listener != null) listener.onStepsUpdated(total);
            }
        }

        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) { }
    };

    public StepsMonitor(Context context, StepsDao stepsDao, SettingsDao settings, Listener listener) {
        this.context = context.getApplicationContext();
        this.stepsDao = stepsDao;
        this.settings = settings;
        this.listener = listener;
    }

    public synchronized void start() {
        if (running) return;
        sm = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        if (sm == null) return;
        if (!StepTracker.hasPermission(context)) return;
        sensor = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER);
        detectorSensor = sm.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR);
        thread = new HandlerThread("steps-monitor");
        thread.start();
        handler = new Handler(thread.getLooper());
        boolean registered = false;
        if (sensor != null) {
            registered = sm.registerListener(sensorListener, sensor, SensorManager.SENSOR_DELAY_NORMAL, handler);
        }
        // Detector fallback is registered when counter is missing/stale; safe to register now too,
        // handler filters to avoid double counting.
        if (detectorSensor != null) {
            detectorRegistered = sm.registerListener(detectorListener, detectorSensor, SensorManager.SENSOR_DELAY_NORMAL, handler);
        }
        running = registered || detectorRegistered;
        if (!running) {
            stop();
        }
    }

    public synchronized void flush() {
        if (lastCounter >= 0) {
            persistNow();
        } else {
            // No counter sensor: persist detector-only total if any.
            String today = DateUtils.today();
            String day = settings.get("stepsDetectorDay", "");
            int extra = today.equals(day) ? parseInt(settings.get("stepsDetectorExtra", "0"), 0) : 0;
            if (extra > 0) {
                int stored = StepTracker.getStoredToday(stepsDao, settings, today);
                int total = Math.max(stored, extra);
                stepsDao.upsert(today, total);
                settings.put("stepsToday", String.valueOf(total));
                settings.put("stepsDay", today);
                lastPersistedSteps = total;
                lastPersistMs = System.currentTimeMillis();
                if (listener != null) listener.onStepsUpdated(total);
            }
        }
    }

    public synchronized void stop() {
        running = false;
        if (sm != null && sensorListener != null) {
            try { sm.unregisterListener(sensorListener); } catch (Exception ignored) { }
        }
        if (sm != null && detectorListener != null) {
            try { sm.unregisterListener(detectorListener); } catch (Exception ignored) { }
        }
        detectorRegistered = false;
        if (thread != null) {
            try { thread.quitSafely(); } catch (Exception ignored) { }
            thread = null;
        }
        handler = null;
    }

    public synchronized int getCurrentSteps() {
        return StepTracker.getStoredToday(stepsDao, settings, DateUtils.today());
    }

    public synchronized boolean hasSensor() {
        SensorManager m = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        return m != null && m.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null;
    }

    private void maybePersist(boolean force) {
        if (lastCounter < 0) return;
        long now = System.currentTimeMillis();
        int stored = StepTracker.getStoredToday(stepsDao, settings, DateUtils.today());
        long elapsed = now - lastPersistMs;
        boolean byTime = elapsed >= 60000L;
        // compute projected value for delta gate (includes detector extra already in settings)
        int projected = projectedSteps();
        boolean byDelta = (lastPersistedSteps < 0) || (Math.abs(projected - lastPersistedSteps) >= 250);
        if (force || byTime || lastPersistedSteps < 0 || byDelta) {
            persistNow();
        }
    }

    private int projectedSteps() {
        try {
            String today = DateUtils.today();
            long baseline = parseLong(settings.get("stepsBaseline", String.valueOf(lastCounter)), lastCounter);
            long delta = lastCounter - baseline;
            int base = delta <= 0 ? 0 : (delta > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) delta);
            int stored = StepTracker.getStoredToday(stepsDao, settings, today);
            if (base < stored) base = stored;
            int extra = today.equals(settings.get("stepsDetectorDay", "")) ? parseInt(settings.get("stepsDetectorExtra", "0"), 0) : 0;
            if (extra < 0) extra = 0;
            return Math.max(stored, base + extra);
        } catch (Exception e) {
            return StepTracker.getStoredToday(stepsDao, settings, DateUtils.today());
        }
    }

    private synchronized void persistNow() {
        if (lastCounter < 0) return;
        int steps = StepTracker.applyCounter(settings, stepsDao, DateUtils.today(), lastCounter, System.currentTimeMillis());
        lastPersistMs = System.currentTimeMillis();
        lastPersistedSteps = steps;
        if (listener != null) listener.onStepsUpdated(steps);
    }

    private static long parseLong(String s, long def) {
        try { return Long.parseLong(s); } catch (Exception e) { return def; }
    }
    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s); } catch (Exception e) { return def; }
    }
}
