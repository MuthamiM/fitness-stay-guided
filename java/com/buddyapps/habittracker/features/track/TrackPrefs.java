package com.buddyapps.habittracker.features.track;

import android.content.Context;

import com.buddyapps.habittracker.data.SettingsDao;

/** Settings keys for background tracking. */
public final class TrackPrefs {
    public static final String KEY_TRACK_ENABLED = "track_enabled";
    public static final String KEY_SNORE_ENABLED = "snore_enabled";
    public static final String KEY_SNORE_ARMED = "snore_armed"; // user granted + opted in; mic only active during sleep window
    public static final String KEY_SLEEP_STATE = "sleep_state";
    public static final String KEY_SLEEP_CANDIDATE_TS = "sleep_candidate_ts";
    public static final String KEY_SLEEP_START_TS = "sleep_start_ts";
    public static final String KEY_SLEEP_START_DAY = "sleep_start_day";
    public static final String KEY_SLEEP_START_MIN = "sleep_start_min";
    public static final String KEY_LAST_SCREEN_OFF_TS = "sleep_last_screen_off_ts";
    public static final String KEY_SLEEP_STEPS_BASE = "sleep_steps_base";
    public static final String KEY_SLEEP_WAKE_CANDIDATE_TS = "sleep_wake_candidate_ts";
    public static final String KEY_SLEEP_WAKE_ACTIVE = "sleep_wake_active";

    public static final String KEY_TRIP_ENABLED = "trip_enabled"; // detect vehicle trips + arrivals -> place prompt
    public static final String KEY_TRIP_STATE = "trip_state"; // still | walk | vehicle
    public static final String KEY_TRIP_WAS_VEHICLE = "trip_was_vehicle";
    public static final String KEY_TRIP_VEHICLE_TS = "trip_vehicle_ts";
    public static final String KEY_TRIP_VEHICLE_DIST = "trip_vehicle_dist";
    public static final String KEY_TRIP_FAST_STREAK = "trip_fast_streak";
    public static final String KEY_TRIP_STILL_TS = "trip_still_ts";
    public static final String KEY_TRIP_STILL_LAT = "trip_still_lat";
    public static final String KEY_TRIP_STILL_LON = "trip_still_lon";
    public static final String KEY_TRIP_LAST_TS = "trip_last_ts";
    public static final String KEY_TRIP_LAST_LAT = "trip_last_lat";
    public static final String KEY_TRIP_LAST_LON = "trip_last_lon";
    public static final String KEY_TRIP_LAST_ARRIVAL_TS = "trip_last_arrival_ts";
    public static final String KEY_HOME_SET = "home_set";
    public static final String KEY_HOME_LAT = "home_lat";
    public static final String KEY_HOME_LON = "home_lon";

    // Walk near home (area) session state
    public static final String KEY_WALK_START_TS = "walk_start_ts";
    public static final String KEY_WALK_LAST_TS = "walk_last_ts";
    public static final String KEY_WALK_LAST_LAT = "walk_last_lat";
    public static final String KEY_WALK_LAST_LON = "walk_last_lon";
    public static final String KEY_WALK_DIST_M = "walk_dist_m";
    public static final String KEY_WALK_HOME_DIST_M = "walk_home_dist_m";
    public static final String KEY_WALK_DAY = "walk_day";
    public static final String KEY_WALK_LABEL = "walk_label";
    public static final String KEY_WALK_START_LAT = "walk_start_lat";
    public static final String KEY_WALK_START_LON = "walk_start_lon";
    public static final String KEY_WALK_END_LAT = "walk_end_lat";
    public static final String KEY_WALK_END_LON = "walk_end_lon";

    private TrackPrefs() {}

    public static boolean isTrackEnabled(SettingsDao s) { return s.getBool(KEY_TRACK_ENABLED, false); }
    /** Trip/place detection defaults ON (the user asked for it), still gated by background tracking + location permission. */
    public static boolean isTripEnabled(SettingsDao s) { return s.getBool(KEY_TRIP_ENABLED, true); }
    public static boolean isSnoreEnabled(SettingsDao s) { return s.getBool(KEY_SNORE_ENABLED, false); }
    public static boolean isSnoreArmed(SettingsDao s) { return s.getBool(KEY_SNORE_ARMED, false); }

    public static void setTrackEnabled(SettingsDao s, boolean v) { s.putBool(KEY_TRACK_ENABLED, v); }
    public static void setTripEnabled(SettingsDao s, boolean v) { s.putBool(KEY_TRIP_ENABLED, v); }
    public static void setSnoreEnabled(SettingsDao s, boolean v) { s.putBool(KEY_SNORE_ENABLED, v); }
    public static void setSnoreArmed(SettingsDao s, boolean v) { s.putBool(KEY_SNORE_ARMED, v); }
}
