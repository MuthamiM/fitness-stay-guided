package com.buddyapps.habittracker.app;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

public final class FormatUtils {
    private FormatUtils() {}

    public static String greeting() {
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (h < 12) return "Good morning";
        if (h < 18) return "Good afternoon";
        return "Good evening";
    }

    public static String dateLabel() {
        return new SimpleDateFormat("EEEE, MMM d", Locale.getDefault()).format(new Date());
    }

    public static String shortDate(String ymd) {
        try {
            Date d = new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(ymd);
            if (d == null) return ymd;
            return new SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(d);
        } catch (Exception e) {
            return ymd;
        }
    }

    public static String timeHM(long ts) {
        try { return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(ts)); }
        catch (Exception e) { return "--:--"; }
    }

    public static String dateTime(long ts) {
        try { return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(new Date(ts)); }
        catch (Exception e) { return String.valueOf(ts); }
    }

    public static String durationLabel(int minutes) {
        int h = minutes / 60;
        int m = minutes % 60;
        if (h <= 0) return m + " min";
        if (m == 0) return h + " h";
        return h + " h " + m + " min";
    }

    public static String formatMinutes(int mins) {
        int h = (mins / 60) % 24;
        int m = mins % 60;
        return String.format(Locale.US, "%02d:%02d", h, m);
    }

    public static String distanceKm(int steps) {
        double km = (steps * 0.72d) / 1000d;
        if (km < 10) return String.format(Locale.US, "%.2f km", km);
        return String.format(Locale.US, "%.1f km", km);
    }

    public static String calories(int steps) {
        int kcal = (int) Math.round(steps * 0.04d);
        return String.valueOf(kcal);
    }

    /** 420 -> "420 m"; 1230 -> "1.23 km". */
    public static String distanceM(double meters) {
        if (meters < 1000d) return Math.round(meters) + " m";
        return String.format(Locale.US, "%.2f km", meters / 1000d);
    }

    /** 7240 -> "7,240". */
    public static String grouped(int value) {
        return String.format(Locale.US, "%,d", value);
    }

    /** 492 -> "8 h 12 m"; 45 -> "45 m"; 480 -> "8 h". */
    public static String durationHM(int minutes) {
        int h = minutes / 60;
        int m = minutes % 60;
        if (h <= 0) return m + " m";
        if (m == 0) return h + " h";
        return h + " h " + m + " m";
    }

    /** 2026-12-12 -> "Dec 12". */
    public static String monthDay(String ymd) {
        try {
            Date d = new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(ymd);
            if (d == null) return ymd;
            return new SimpleDateFormat("MMM d", Locale.getDefault()).format(d);
        } catch (Exception e) {
            return ymd;
        }
    }

    public static String stepsShort(int v) {
        if (v >= 10000) return String.format(Locale.US, "%.1fk", v / 1000f);
        if (v >= 1000) return String.format(Locale.US, "%.1fk", v / 1000f);
        return String.valueOf(v);
    }

    public static int activeDays7(java.util.List<com.buddyapps.habittracker.data.StepsDao.DayCount> days) {
        int c = 0;
        if (days == null) return 0;
        for (com.buddyapps.habittracker.data.StepsDao.DayCount d : days) {
            if (d != null && d.count > 0) c++;
        }
        return c;
    }
}
