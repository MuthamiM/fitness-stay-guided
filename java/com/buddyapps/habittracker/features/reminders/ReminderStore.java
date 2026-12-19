package com.buddyapps.habittracker.features.reminders;

import android.content.Context;

import com.buddyapps.habittracker.core.Db;
import com.buddyapps.habittracker.data.Migrator;
import com.buddyapps.habittracker.data.SettingsDao;

/** Stores reminder settings (SQLite-backed). Public API kept. */
public class ReminderStore {
    private static final String KEY_ENABLED = "reminder_enabled";
    private static final String KEY_HOUR = "reminder_hour";
    private static final String KEY_MINUTE = "reminder_minute";

    private final SettingsDao settings;

    public ReminderStore(Context context) {
        Db db = Db.get(context);
        Migrator.run(context, db);
        this.settings = new SettingsDao(db);
    }

    public boolean isEnabled() {
        return "1".equals(settings.get(KEY_ENABLED, "0"));
    }

    public void setEnabled(boolean enabled) {
        settings.put(KEY_ENABLED, enabled ? "1" : "0");
    }

    public int getHour() {
        return settings.getInt(KEY_HOUR, 21);
    }

    public int getMinute() {
        return settings.getInt(KEY_MINUTE, 0);
    }

    public void setTime(int hour, int minute) {
        settings.putInt(KEY_HOUR, hour);
        settings.putInt(KEY_MINUTE, minute);
    }

    public String timeLabel() {
        return formatTime(getHour(), getMinute());
    }

    public static String formatTime(int hour, int minute) {
        String h = String.valueOf(hour);
        String m = String.valueOf(minute);
        if (h.length() == 1) h = "0" + h;
        if (m.length() == 1) m = "0" + m;
        return h + ":" + m;
    }
}
