package com.buddyapps.habittracker.features.track;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;

import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.data.SettingsDao;
import com.buddyapps.habittracker.data.SleepMoveDao;

/**
 * Detects body movements during sleep from the accelerometer.
 * No permission needed, no audio/raw data stored: only an event timestamp and strength.
 */
public class MovementDetector {
    private static final float MOTION_THRESHOLD = 1.4f; // m/s^2 deviation from gravity
    private static final int MIN_RUN_SAMPLES = 3;
    private static final long REFRACTORY_MS = 20000L;

    private final Context context;
    private final SleepMoveDao moveDao;
    private final SettingsDao settings;
    private final Handler handler;

    private SensorManager sensorManager;
    private Sensor sensor;
    private boolean running = false;
    private int runCount = 0;
    private float runPeak = 0f;
    private long lastEventMs = 0L;
    private int sessionCount = 0;

    private final SensorEventListener listener = new SensorEventListener() {
        @Override
        public void onSensorChanged(SensorEvent event) {
            if (event == null || event.values == null || event.values.length < 3) return;
            float x = event.values[0], y = event.values[1], z = event.values[2];
            double g = Math.sqrt((double) x * x + (double) y * y + (double) z * z);
            float dev = (float) Math.abs(g - 9.81d);
            if (dev > MOTION_THRESHOLD) {
                runCount++;
                if (dev > runPeak) runPeak = dev;
            } else {
                runCount = 0;
                runPeak = 0f;
            }
            long now = System.currentTimeMillis();
            if (runCount >= MIN_RUN_SAMPLES && now - lastEventMs >= REFRACTORY_MS) {
                lastEventMs = now;
                float peak = runPeak;
                runCount = 0;
                runPeak = 0f;
                recordMove(now, peak);
            }
        }

        @Override
        public void onAccuracyChanged(Sensor sensor, int accuracy) { }
    };

    public MovementDetector(Context context, SleepMoveDao moveDao, SettingsDao settings, Handler handler) {
        this.context = context.getApplicationContext();
        this.moveDao = moveDao;
        this.settings = settings;
        this.handler = handler;
    }

    public synchronized boolean isRunning() { return running; }

    public synchronized int sessionCount() { return sessionCount; }

    public synchronized void start() {
        if (running) return;
        try {
            sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
            if (sensorManager == null) return;
            sensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (sensor == null) return;
            boolean ok = sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL, handler);
            running = ok;
            runCount = 0;
            runPeak = 0f;
            lastEventMs = 0L;
            sessionCount = 0;
        } catch (Exception ignored) {
            running = false;
        }
    }

    public synchronized void stop() {
        if (!running) return;
        running = false;
        try {
            if (sensorManager != null) sensorManager.unregisterListener(listener);
        } catch (Exception ignored) { }
        sensorManager = null;
        sensor = null;
    }

    private synchronized void recordMove(long ts, float magnitude) {
        try {
            String day = settings.get("sleep_start_day", "");
            if (day == null || day.length() == 0) day = DateUtils.today();
            moveDao.insert(day, ts, magnitude);
            sessionCount++;
            int total = moveDao.countForDay(day);
            settings.putInt("sleep_move_count_" + day, total);
        } catch (Exception ignored) { }
    }
}
