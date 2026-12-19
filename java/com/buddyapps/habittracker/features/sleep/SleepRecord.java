package com.buddyapps.habittracker.features.sleep;

/** One sleep record (for the wake day). */
public class SleepRecord {
    public static final int SOURCE_MANUAL = 0;
    public static final int SOURCE_AUTO = 1;

    public String date; // yyyy-MM-dd (wake day)
    public int bedMinutes;  // minutes since midnight (0-1439), may be previous evening
    public int wakeMinutes; // minutes since midnight (0-1439)
    public int durationMinutes;
    public int source; // 0 manual, 1 auto
    public int snoreCount;

    public SleepRecord(String date, int bedMinutes, int wakeMinutes, int durationMinutes) {
        this(date, bedMinutes, wakeMinutes, durationMinutes, SOURCE_MANUAL, 0);
    }

    public SleepRecord(String date, int bedMinutes, int wakeMinutes, int durationMinutes, int source, int snoreCount) {
        this.date = date;
        this.bedMinutes = bedMinutes;
        this.wakeMinutes = wakeMinutes;
        this.durationMinutes = durationMinutes;
        this.source = source;
        this.snoreCount = Math.max(0, snoreCount);
    }

    public static int duration(int bedMinutes, int wakeMinutes) {
        int d = wakeMinutes - bedMinutes;
        if (d <= 0) d += 24 * 60; // crossed midnight
        return d;
    }

    public String durationLabel() {
        int h = durationMinutes / 60;
        int m = durationMinutes % 60;
        if (h <= 0) return m + "m";
        if (m == 0) return h + "h";
        return h + "h " + m + "m";
    }
}
