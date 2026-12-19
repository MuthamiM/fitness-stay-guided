package com.buddyapps.habittracker.features.weather;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import com.buddyapps.habittracker.app.MainActivity;
import com.buddyapps.habittracker.core.Db;
import com.buddyapps.habittracker.data.LocationDao;
import com.buddyapps.habittracker.data.SettingsDao;

/** Each morning: today's weather and what it means for what you usually go do. */
public class MorningWeatherReceiver extends BroadcastReceiver {
    public static final String CHANNEL_ID = "morning_weather";
    private static final int NOTIF_ID = 2002;

    @Override
    public void onReceive(final Context context, Intent intent) {
        if (context == null) return;
        MorningWeatherScheduler.schedule(context);
        final Context app = context.getApplicationContext();
        final LocationDao dao = new LocationDao(Db.get(app));
        LocationDao.Sample latest = dao.latest();
        if (latest == null) return;

        final PendingResult result = goAsync();
        Weather.refresh(app, latest.lat, latest.lon, new Runnable() {
            @Override public void run() {
                try {
                    SettingsDao settings = new SettingsDao(Db.get(app));
                    Weather.Now w = Weather.cached(settings);
                    if (w != null) show(app, w, Weather.recentActivity(dao));
                } finally {
                    result.finish();
                }
            }
        });
    }

    private static void show(Context context, Weather.Now w, String activity) {
        ensureChannel(context);
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        Intent open = new Intent(context, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pi = PendingIntent.getActivity(context, 0, open, flags);

        String title = "Good morning \u2014 " + Math.round(w.temp) + "\u00B0 " + Weather.label(w.code);
        StringBuilder body = new StringBuilder();
        String advice = Weather.advice(activity, w);
        if (advice != null) body.append(advice);
        if (w.max != 0 || w.min != 0) {
            if (body.length() > 0) body.append(" ");
            body.append("H ").append(Math.round(w.max)).append("\u00B0 L ").append(Math.round(w.min)).append("\u00B0");
        }
        if (w.rainChance > 0) body.append(" \u00B7 ").append(Math.round(w.rainChance)).append("% rain");

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            b = new Notification.Builder(context, CHANNEL_ID);
        } else {
            b = new Notification.Builder(context);
        }
        b.setContentTitle(title)
                .setContentText(body.toString())
                .setStyle(new Notification.BigTextStyle().bigText(body.toString()))
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setContentIntent(pi)
                .setAutoCancel(true);
        nm.notify(NOTIF_ID, b.build());
    }

    public static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Morning weather",
                NotificationManager.IMPORTANCE_DEFAULT);
        ch.setDescription("Weather each morning, with what it means for your day");
        nm.createNotificationChannel(ch);
    }
}
