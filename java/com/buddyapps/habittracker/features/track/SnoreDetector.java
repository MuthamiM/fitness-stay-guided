package com.buddyapps.habittracker.features.track;

import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;

import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.data.SettingsDao;
import com.buddyapps.habittracker.data.SleepDao;
import com.buddyapps.habittracker.data.SnoreDao;

public class SnoreDetector {
    private static final int SAMPLE_RATE = 16000;
    private static final int FRAME_MS = 20;
    private static final int FRAME_SAMPLES = SAMPLE_RATE * FRAME_MS / 1000; // 320
    private static final double ZCR_THRESHOLD = 0.15;
    private static final double RMS_MULTIPLIER = 2.5;
    private static final long REFRACTORY_MS = 1000L;
    private static final long BATCH_FLUSH_MS = 60000L;

    private final Context context;
    private final SleepDao sleepDao;
    private final SnoreDao snoreDao;
    private final SettingsDao settings;
    private final Handler handler;
    private final Runnable flushRunnable = new Runnable() {
        @Override
        public void run() {
            flush();
            if (running) handler.postDelayed(this, BATCH_FLUSH_MS);
        }
    };

    private volatile boolean running = false;
    private Thread thread;
    private AudioRecord audioRecord;

    private int pendingEvents = 0;
    private String pendingDay = null;
    private double pendingLoudSum = 0d;
    private double pendingPeakDb = 0d;
    private double eventLoudSum = 0d;
    private double eventPeakDb = 0d;
    private int eventFrames = 0;

    public SnoreDetector(Context context, SleepDao sleepDao, SnoreDao snoreDao, SettingsDao settings, Handler handler) {
        this.context = context.getApplicationContext();
        this.sleepDao = sleepDao;
        this.snoreDao = snoreDao;
        this.settings = settings;
        this.handler = handler;
    }

    public static boolean hasPermission(Context context) {
        if (Build.VERSION.SDK_INT < 23) return true;
        return context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    public synchronized void start() {
        if (running) return;
        if (!hasPermission(context)) return;
        running = true;
        handler.removeCallbacks(flushRunnable);
        handler.postDelayed(flushRunnable, BATCH_FLUSH_MS);
        thread = new Thread(new Runnable() {
            @Override
            public void run() { loop(); }
        }, "snore-detector");
        thread.start();
    }

    public synchronized void stop() {
        running = false;
        handler.removeCallbacks(flushRunnable);
        AudioRecord ar = audioRecord;
        audioRecord = null;
        if (ar != null) {
            try { ar.stop(); } catch (Exception ignored) { }
            try { ar.release(); } catch (Exception ignored) { }
        }
        if (thread != null) {
            try { thread.join(800); } catch (Exception ignored) { }
            thread = null;
        }
        flush();
    }

    public synchronized boolean isRunning() { return running; }

    private void loop() {
        int minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        int bufSize = Math.max(minBuf, FRAME_SAMPLES * 4);
        try {
            audioRecord = new AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize);
        } catch (Exception e) {
            running = false;
            return;
        }
        if (audioRecord.getState() != AudioRecord.STATE_INITIALIZED) {
            try { audioRecord.release(); } catch (Exception ignored) { }
            audioRecord = null;
            running = false;
            return;
        }
        try {
            audioRecord.startRecording();
        } catch (Exception e) {
            try { audioRecord.release(); } catch (Exception ignored) { }
            audioRecord = null;
            running = false;
            return;
        }

        short[] buf = new short[FRAME_SAMPLES];
        double ambientEma = 0d;
        boolean ambientInit = false;
        int aboveCount = 0;
        long lastEventMs = 0L;

        while (running) {
            int read = 0;
            try {
                read = audioRecord.read(buf, 0, FRAME_SAMPLES);
            } catch (Exception e) {
                break;
            }
            if (read <= 0) continue;

            double sumSq = 0d;
            int zeroCross = 0;
            int prev = 0;
            for (int i = 0; i < read; i++) {
                int s = buf[i];
                sumSq += (double) s * (double) s;
                if (i > 0 && ((prev >= 0 && s < 0) || (prev < 0 && s >= 0))) {
                    zeroCross++;
                }
                prev = s;
            }
            double rms = Math.sqrt(sumSq / (double) read);
            double zcr = (double) zeroCross / (double) read;

            if (!ambientInit) {
                ambientEma = Math.max(100d, rms);
                ambientInit = true;
                continue;
            }

            // Slow baseline update when frame is not loud.
            if (rms < ambientEma * 1.5d) {
                ambientEma = (ambientEma * 0.98d) + (rms * 0.02d);
                if (ambientEma < 80d) ambientEma = 80d;
            }

            // Approximate loudness in dB (rough phone-mic scale; relative is what matters).
            double levelDb = 100d + 20d * Math.log10(Math.max(1d, rms) / 32768d);

            boolean loud = rms > ambientEma * RMS_MULTIPLIER;
            boolean snoreLike = zcr < ZCR_THRESHOLD;
            if (loud && snoreLike) {
                aboveCount++;
                eventLoudSum += levelDb;
                eventFrames++;
                if (levelDb > eventPeakDb) eventPeakDb = levelDb;
            } else {
                aboveCount = 0;
                eventLoudSum = 0d;
                eventPeakDb = 0d;
                eventFrames = 0;
            }

            long now = System.currentTimeMillis();
            if (aboveCount >= 3 && (now - lastEventMs) >= REFRACTORY_MS) {
                lastEventMs = now;
                aboveCount = 0;
                double avgDb = eventFrames > 0 ? eventLoudSum / eventFrames : eventPeakDb;
                onSnoreEvent(now, avgDb, eventPeakDb);
                eventLoudSum = 0d;
                eventPeakDb = 0d;
                eventFrames = 0;
            }
        }

        // never keep audio; buffers are local and released
        try {
            if (audioRecord != null) audioRecord.stop();
        } catch (Exception ignored) { }
        try {
            if (audioRecord != null) audioRecord.release();
        } catch (Exception ignored) { }
        audioRecord = null;
    }

    private synchronized void onSnoreEvent(long ts, double avgDb, double peakDb) {
        String day = settings.get("sleep_start_day", DateUtils.today());
        if (day == null || day.length() == 0) day = DateUtils.today();
        if (pendingDay == null || !pendingDay.equals(day)) {
            flushLocked();
            pendingDay = day;
        }
        pendingEvents++;
        pendingLoudSum += Math.max(0d, avgDb);
        if (peakDb > pendingPeakDb) pendingPeakDb = peakDb;
    }

    public synchronized void flush() {
        flushLocked();
    }

    private void flushLocked() {
        if (pendingEvents <= 0 || pendingDay == null) {
            pendingEvents = 0;
            pendingDay = null;
            pendingLoudSum = 0d;
            pendingPeakDb = 0d;
            return;
        }
        String day = pendingDay;
        int count = pendingEvents;
        double avgDb = pendingLoudSum / count;
        double peakDb = pendingPeakDb;
        pendingEvents = 0;
        pendingDay = null;
        pendingLoudSum = 0d;
        pendingPeakDb = 0d;
        try {
            snoreDao.insertEvent(day, System.currentTimeMillis(), count, avgDb, peakDb);
            int total = snoreDao.countForDay(day);
            sleepDao.updateSnoreCount(day, total);
        } catch (Exception ignored) { }
    }
}
