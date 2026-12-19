package com.buddyapps.habittracker.features.reminders;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.buddyapps.habittracker.core.Db;
import com.buddyapps.habittracker.data.SettingsDao;
import com.buddyapps.habittracker.features.track.TrackPrefs;
import com.buddyapps.habittracker.features.track.TrackService;

/** Re-schedules reminders after reboot. Also restarts background tracking (no mic arming). */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null) return;
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent != null ? intent.getAction() : null)) {
            ReminderScheduler.rescheduleIfEnabled(context);
            com.buddyapps.habittracker.features.weather.MorningWeatherScheduler.schedule(context);
            try {
                SettingsDao settings = new SettingsDao(Db.get(context));
                // Mic is never armed from boot (Android 14/15 restriction); steps/sleep only.
                TrackPrefs.setSnoreArmed(settings, false);
                if (TrackPrefs.isTrackEnabled(settings)) {
                    TrackService.start(context);
                }
            } catch (Exception ignored) { }
        }
    }
}
