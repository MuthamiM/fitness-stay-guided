package com.buddyapps.habittracker.app;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.core.Db;
import com.buddyapps.habittracker.data.LocationDao;
import com.buddyapps.habittracker.data.SettingsDao;
import com.buddyapps.habittracker.data.StepsDao;
import com.buddyapps.habittracker.features.steps.StepTracker;
import com.buddyapps.habittracker.features.weather.Weather;

public final class WidgetUtils {
    private WidgetUtils() {}

    static PendingIntent openApp(Context ctx) {
        Intent i = new Intent(ctx, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getActivity(ctx, 1001, i, flags);
    }

    static int stepsToday(Context ctx) {
        try {
            Context appCtx = ctx.getApplicationContext();
            return StepTracker.getStoredToday(new StepsDao(Db.get(appCtx)), new SettingsDao(Db.get(appCtx)), DateUtils.today());
        } catch (Throwable ignored) {
            return 0;
        }
    }

    static Weather.Now cachedWeather(Context ctx) {
        try {
            Context appCtx = ctx.getApplicationContext();
            return Weather.cached(new SettingsDao(Db.get(appCtx)));
        } catch (Throwable ignored) {
            return null;
        }
    }

    static void maybeRefreshWeather(Context ctx, final Runnable onRefreshed) {
        try {
            final Context appCtx = ctx.getApplicationContext();
            Weather.Now cached = Weather.cached(new SettingsDao(Db.get(appCtx)));
            LocationDao.Sample loc = new LocationDao(Db.get(appCtx)).latest();
            if (loc != null && !Weather.isFresh(cached)) {
                Weather.refresh(appCtx, loc.lat, loc.lon, new Runnable() {
                    @Override public void run() {
                        try {
                            if (onRefreshed != null) onRefreshed.run();
                        } catch (Throwable ignored) { }
                    }
                });
            }
        } catch (Throwable ignored) { }
    }
}
