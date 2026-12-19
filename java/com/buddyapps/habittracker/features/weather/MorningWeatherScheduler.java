package com.buddyapps.habittracker.features.weather;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import java.util.Calendar;

/** Daily 7:00 morning weather note. Inexact, like the habit reminder. */
public final class MorningWeatherScheduler {
    public static final String ACTION_MORNING_WEATHER = "com.buddyapps.habittracker.ACTION_MORNING_WEATHER";
    private static final int REQ_CODE = 1002;
    public static final int HOUR = 7;
    public static final int MINUTE = 0;

    private MorningWeatherScheduler() {}

    public static void schedule(Context context) {
        if (context == null) return;
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = pendingIntent(context);
        am.cancel(pi);
        am.setInexactRepeating(AlarmManager.RTC_WAKEUP, nextTriggerMillis(), AlarmManager.INTERVAL_DAY, pi);
    }

    public static void cancel(Context context) {
        if (context == null) return;
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        am.cancel(pendingIntent(context));
    }

    private static PendingIntent pendingIntent(Context context) {
        Intent intent = new Intent(context, MorningWeatherReceiver.class);
        intent.setAction(ACTION_MORNING_WEATHER);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getBroadcast(context, REQ_CODE, intent, flags);
    }

    private static long nextTriggerMillis() {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        cal.set(Calendar.HOUR_OF_DAY, HOUR);
        cal.set(Calendar.MINUTE, MINUTE);
        long now = System.currentTimeMillis();
        if (cal.getTimeInMillis() <= now) cal.add(Calendar.DAY_OF_YEAR, 1);
        return cal.getTimeInMillis();
    }
}
