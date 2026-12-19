package com.buddyapps.habittracker.core;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;

/** Plain Notification.Builder helpers (no NotificationCompat). */
public final class Notifier {
    public static final String CHANNEL_TRACK = "background_track";
    public static final String CHANNEL_PLACES = "places_from_trips";
    public static final int NOTIF_TRACKING = 4101;
    public static final int NOTIF_ARRIVAL = 4103;

    private Notifier() {}

    public static void ensureChannels(Context context) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL_TRACK, "Background tracking", NotificationManager.IMPORTANCE_LOW);
        ch.setDescription("Shows when fitness tracking is running");
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
        NotificationChannel places = new NotificationChannel(CHANNEL_PLACES, "Places from trips", NotificationManager.IMPORTANCE_DEFAULT);
        places.setDescription("Asks what you were doing when you arrive somewhere after a trip");
        places.setShowBadge(true);
        nm.createNotificationChannel(places);
    }

    /** Arrival after a vehicle trip: tap opens the app, where the "what were you doing here?" prompt waits. */
    public static void notifyArrival(Context context) {
        try {
            ensureChannels(context);
            android.content.Intent i = new android.content.Intent(context, com.buddyapps.habittracker.app.MainActivity.class);
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= android.app.PendingIntent.FLAG_IMMUTABLE;
            android.app.PendingIntent pi = android.app.PendingIntent.getActivity(context, 4103, i, flags);
            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= 26) {
                b = new Notification.Builder(context, CHANNEL_PLACES);
            } else {
                b = new Notification.Builder(context);
            }
            b.setContentTitle("You arrived");
            b.setContentText("Tap to mark what you were doing here.");
            b.setSmallIcon(context.getApplicationInfo().icon);
            b.setContentIntent(pi);
            b.setAutoCancel(true);
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ARRIVAL, b.build());
        } catch (Exception ignored) { }
    }

    /** Same-place-same-time match with another app user. */
    public static void notifyMatch(Context context, String withName, String place) {
        try {
            ensureChannels(context);
            android.content.Intent i = new android.content.Intent(context, com.buddyapps.habittracker.app.PlacesActivity.class);
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= android.app.PendingIntent.FLAG_IMMUTABLE;
            android.app.PendingIntent pi = android.app.PendingIntent.getActivity(context, 4104, i, flags);
            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= 26) {
                b = new Notification.Builder(context, CHANNEL_PLACES);
            } else {
                b = new Notification.Builder(context);
            }
            b.setContentTitle("Same place, same time");
            b.setContentText("You and " + (withName == null ? "someone" : withName) + " were both at " + (place == null ? "the same place" : place) + ". Open Places to connect.");
            b.setSmallIcon(context.getApplicationInfo().icon);
            b.setContentIntent(pi);
            b.setAutoCancel(true);
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ARRIVAL + 1, b.build());
        } catch (Exception ignored) { }
    }

    /** Home auto-detected from overnight dwell. */
    public static void notifyHome(Context context, String placeName) {
        try {
            ensureChannels(context);
            android.content.Intent i = new android.content.Intent(context, com.buddyapps.habittracker.app.PlacesActivity.class);
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= android.app.PendingIntent.FLAG_IMMUTABLE;
            android.app.PendingIntent pi = android.app.PendingIntent.getActivity(context, 4105, i, flags);
            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= 26) {
                b = new Notification.Builder(context, CHANNEL_PLACES);
            } else {
                b = new Notification.Builder(context);
            }
            b.setContentTitle("Home detected");
            b.setContentText("We marked " + (placeName == null ? "a place" : placeName) + " as home because you spend your nights there. Open Places to undo.");
            b.setSmallIcon(context.getApplicationInfo().icon);
            b.setContentIntent(pi);
            b.setAutoCancel(true);
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ARRIVAL + 2, b.build());
        } catch (Exception ignored) { }
    }

    public static Notification buildTracking(Context context, boolean micActive) {
        ensureChannels(context);
        String text = micActive
                ? "Tracking steps and sleep. Microphone is on for snore detection."
                : "Tracking steps and sleep in the background.";
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(context, CHANNEL_TRACK);
        } else {
            b = new Notification.Builder(context);
        }
        b.setContentTitle("Fitness tracking active");
        b.setContentText(text);
        b.setSmallIcon(context.getApplicationInfo().icon);
        b.setOngoing(true);
        b.setOnlyAlertOnce(true);
        if (Build.VERSION.SDK_INT >= 31) {
            b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        return b.build();
    }
}
