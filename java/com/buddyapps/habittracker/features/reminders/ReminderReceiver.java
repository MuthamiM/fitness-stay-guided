package com.buddyapps.habittracker.features.reminders;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import com.buddyapps.habittracker.app.MainActivity;

/** Shows the daily habit reminder notification. */
public class ReminderReceiver extends BroadcastReceiver {
    public static final String CHANNEL_ID = "habit_reminders";
    private static final int NOTIF_ID = 2001;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null) return;
        showNotification(context);
        // Re-schedule to keep daily cadence (also covers reboot edge cases).
        ReminderScheduler.rescheduleIfEnabled(context);
    }

    public static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            NotificationChannel existing = nm.getNotificationChannel(CHANNEL_ID);
            if (existing != null) return;
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Activity reminders", NotificationManager.IMPORTANCE_DEFAULT);
            ch.setDescription("Daily reminders to check in on your activities");
            nm.createNotificationChannel(ch);
        }
    }

    public static void showNotification(Context context) {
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

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            b = new Notification.Builder(context, CHANNEL_ID);
        } else {
            b = new Notification.Builder(context);
        }
        b.setContentTitle("Daily check-in")
                .setContentText("Time to review your activities and log your progress.")
                .setSmallIcon(android.R.drawable.ic_popup_reminder)
                .setContentIntent(pi)
                .setAutoCancel(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN) {
            nm.notify(NOTIF_ID, b.build());
        } else {
            nm.notify(NOTIF_ID, b.getNotification());
        }
    }
}
