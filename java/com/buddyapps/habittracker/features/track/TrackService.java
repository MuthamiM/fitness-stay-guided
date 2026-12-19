package com.buddyapps.habittracker.features.track;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;

import com.buddyapps.habittracker.app.TelemetrySync;
import com.buddyapps.habittracker.core.Db;
import com.buddyapps.habittracker.core.Notifier;
import com.buddyapps.habittracker.data.SettingsDao;
import com.buddyapps.habittracker.data.SleepDao;
import com.buddyapps.habittracker.data.SleepMoveDao;
import com.buddyapps.habittracker.data.SnoreDao;
import com.buddyapps.habittracker.data.StepsDao;
import com.buddyapps.habittracker.features.sleep.SleepRecord;

public class TrackService extends Service {
    public static final String ACTION_START = "com.buddyapps.habittracker.action.TRACK_START";
    public static final String ACTION_UPDATE = "com.buddyapps.habittracker.action.TRACK_UPDATE";
    public static final String ACTION_STOP = "com.buddyapps.habittracker.action.TRACK_STOP";

    private static final long TICK_MS = 60L * 1000L;

    private HandlerThread thread;
    private Handler handler;
    private SettingsDao settings;
    private StepsDao stepsDao;
    private SleepDao sleepDao;
    private SnoreDao snoreDao;
    private SleepMoveDao sleepMoveDao;
    private StepsMonitor stepsMonitor;
    private SleepDetector sleepDetector;
    private SnoreDetector snoreDetector;
    private MovementDetector movementDetector;
    private TripDetector tripDetector;
    private boolean running = false;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            try { stepsMonitor.flush(); } catch (Exception ignored) { }
            try { sleepDetector.evaluate(); } catch (Exception ignored) { }
            try { if (tripDetector != null) tripDetector.poll(); } catch (Exception ignored) { }
            updateSnoreState();
            updateMovementState();
            try { TelemetrySync.maybeSyncAsync(TrackService.this); } catch (Exception ignored) { }
            scheduleNextTick();
        }
    };

    public static void start(Context context) {
        if (context == null) return;
        Intent i = new Intent(context, TrackService.class);
        i.setAction(ACTION_START);
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i);
            else context.startService(i);
        } catch (Exception ignored) {
            // Android 14/15 may block FGS starts from restricted contexts; UI will retry.
        }
    }

    public static void update(Context context) {
        if (context == null) return;
        Intent i = new Intent(context, TrackService.class);
        i.setAction(ACTION_UPDATE);
        try {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i);
            else context.startService(i);
        } catch (Exception ignored) { }
    }

    public static void stop(Context context) {
        if (context == null) return;
        // stopService does not require the foreground-promotion contract that startService has.
        try { context.stopService(new Intent(context, TrackService.class)); } catch (Exception ignored) { }
        try { context.stopService(new Intent(context, TrackService.class)); } catch (Exception ignored) { }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        Db db = Db.get(this);
        settings = new SettingsDao(db);
        stepsDao = new StepsDao(db);
        sleepDao = new SleepDao(db);
        snoreDao = new SnoreDao(db);
        sleepMoveDao = new SleepMoveDao(db);
        thread = new HandlerThread("track-service");
        thread.start();
        handler = new Handler(thread.getLooper());

        stepsMonitor = new StepsMonitor(this, stepsDao, settings, new StepsMonitor.Listener() {
            @Override
            public void onStepsUpdated(int todaySteps) {
                if (sleepDetector != null) sleepDetector.onStepsUpdated(todaySteps);
            }
        });
        sleepDetector = new SleepDetector(this, sleepDao, settings, stepsMonitor, handler, new SleepDetector.Listener() {
            @Override
            public void onSleepStateChanged(boolean sleeping) {
                updateSnoreState();
                updateMovementState();
                refreshNotification();
            }

            @Override
            public void onAutoSleepSaved(SleepRecord record) {
                refreshNotification();
                try { TelemetrySync.maybeSyncAsync(TrackService.this); } catch (Exception ignored) { }
            }
        });
        snoreDetector = new SnoreDetector(this, sleepDao, snoreDao, settings, handler);
        movementDetector = new MovementDetector(this, sleepMoveDao, settings, handler);
        tripDetector = new TripDetector(this, thread.getLooper());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_STOP.equals(action)) {
            // A service started with startForegroundService must post a notification
            // before stopping, otherwise Android kills it with an ANR.
            ensureForeground(false);
            shutdown();
            return START_NOT_STICKY;
        }

        // Re-check pref on every start/restart (including START_STICKY restart).
        if (settings == null) settings = new SettingsDao(Db.get(this));
        if (!TrackPrefs.isTrackEnabled(settings)) {
            ensureForeground(false);
            shutdown();
            return START_NOT_STICKY;
        }

        ensureForeground(false);
        if (!running) {
            running = true;
            stepsMonitor.start();
            sleepDetector.start();
            try { if (tripDetector != null) tripDetector.start(); } catch (Exception ignored) { }
            updateSnoreState();
            updateMovementState();
            scheduleNextTick();
        } else {
            // idempotent update (snore arm/unarm, notification refresh, trip toggle)
            try {
                if (tripDetector != null) {
                    if (TrackPrefs.isTripEnabled(settings)) tripDetector.start();
                    else tripDetector.stop();
                }
            } catch (Exception ignored) { }
            updateSnoreState();
            updateMovementState();
            refreshNotification();
        }
        return START_STICKY;
    }

    private void scheduleNextTick() {
        handler.removeCallbacks(tick);
        handler.postDelayed(tick, TICK_MS);
        // AlarmManager backup for cadence when process is alive but handler is delayed; best-effort.
        try {
            AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(this, TrackService.class);
            i.setAction(ACTION_UPDATE);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getService(this, 4102, i, flags);
            long when = System.currentTimeMillis() + TICK_MS;
            if (Build.VERSION.SDK_INT >= 23) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
            } else {
                am.set(AlarmManager.RTC_WAKEUP, when, pi);
            }
        } catch (Exception ignored) { }
    }

    private void cancelAlarm() {
        try {
            AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(this, TrackService.class);
            i.setAction(ACTION_UPDATE);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getService(this, 4102, i, flags);
            am.cancel(pi);
        } catch (Exception ignored) { }
    }

    private void updateSnoreState() {
        if (snoreDetector == null || settings == null) return;
        boolean shouldRun = TrackPrefs.isTrackEnabled(settings)
                && TrackPrefs.isSnoreEnabled(settings)
                && TrackPrefs.isSnoreArmed(settings)
                && SnoreDetector.hasPermission(this)
                && sleepDetector != null && sleepDetector.isSleeping();
        if (shouldRun) {
            if (!snoreDetector.isRunning()) {
                ensureForeground(true); // promote to mic foreground type before recording
                snoreDetector.start();
                refreshNotification();
            }
        } else {
            if (snoreDetector.isRunning()) {
                snoreDetector.stop();
                refreshNotification();
            }
        }
    }

    private void updateMovementState() {
        if (movementDetector == null || settings == null) return;
        boolean shouldRun = TrackPrefs.isTrackEnabled(settings)
                && sleepDetector != null && sleepDetector.isSleeping();
        if (shouldRun) {
            if (!movementDetector.isRunning()) movementDetector.start();
        } else {
            if (movementDetector.isRunning()) movementDetector.stop();
        }
    }

    private void ensureForeground(boolean micActive) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                int type = 0;
                // specialUse
                type |= 1 << 30; // FOREGROUND_SERVICE_TYPE_SPECIAL_USE constant value 1073741824
                if (micActive && Build.VERSION.SDK_INT >= 34) {
                    type |= 128; // FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
                // Trip detection needs the location type while this service runs;
                // only add it when location permission is actually granted.
                try {
                    if (com.buddyapps.habittracker.features.location.LocationTracker.hasPermission(this)) {
                        type |= 8; // FOREGROUND_SERVICE_TYPE_LOCATION
                    }
                } catch (Exception ignored) { }
                startForeground(Notifier.NOTIF_TRACKING, Notifier.buildTracking(this, micActive), type);
            } else {
                startForeground(Notifier.NOTIF_TRACKING, Notifier.buildTracking(this, micActive));
            }
        } catch (Exception e) {
            try {
                startForeground(Notifier.NOTIF_TRACKING, Notifier.buildTracking(this, false));
            } catch (Exception ignored) { }
        }
    }

    private void refreshNotification() {
        boolean micActive = snoreDetector != null && snoreDetector.isRunning();
        try {
            android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(Notifier.NOTIF_TRACKING, Notifier.buildTracking(this, micActive));
        } catch (Exception ignored) { }
    }

    private void shutdown() {
        running = false;
        cancelAlarm();
        if (handler != null) handler.removeCallbacks(tick);
        try { if (stepsMonitor != null) stepsMonitor.flush(); } catch (Exception ignored) { }
        try { if (stepsMonitor != null) stepsMonitor.stop(); } catch (Exception ignored) { }
        try { if (sleepDetector != null) sleepDetector.stop(); } catch (Exception ignored) { }
        try { if (snoreDetector != null) snoreDetector.stop(); } catch (Exception ignored) { }
        try { if (movementDetector != null) movementDetector.stop(); } catch (Exception ignored) { }
        try { if (tripDetector != null) tripDetector.stop(); } catch (Exception ignored) { }
        try { stopForeground(true); } catch (Exception ignored) { }
        stopSelf();
    }

    @Override
    public void onDestroy() {
        running = false;
        cancelAlarm();
        if (handler != null) handler.removeCallbacks(tick);
        try { if (stepsMonitor != null) stepsMonitor.flush(); } catch (Exception ignored) { }
        try { if (stepsMonitor != null) stepsMonitor.stop(); } catch (Exception ignored) { }
        try { if (sleepDetector != null) sleepDetector.stop(); } catch (Exception ignored) { }
        try { if (snoreDetector != null) snoreDetector.stop(); } catch (Exception ignored) { }
        try { if (movementDetector != null) movementDetector.stop(); } catch (Exception ignored) { }
        try { if (tripDetector != null) tripDetector.stop(); } catch (Exception ignored) { }
        if (thread != null) {
            try { thread.quitSafely(); } catch (Exception ignored) { }
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
