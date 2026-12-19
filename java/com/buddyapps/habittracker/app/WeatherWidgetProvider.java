package com.buddyapps.habittracker.app;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.widget.RemoteViews;

import com.buddyapps.habittracker.R;
import com.buddyapps.habittracker.features.weather.Weather;

public class WeatherWidgetProvider extends AppWidgetProvider {

    public static void updateAll(Context ctx) {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
            int[] ids = mgr.getAppWidgetIds(new ComponentName(ctx, WeatherWidgetProvider.class));
            for (int i = 0; i < ids.length; i++) {
                render(ctx, mgr, ids[i]);
            }
        } catch (Throwable ignored) { }
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        if (appWidgetIds == null) return;
        for (int i = 0; i < appWidgetIds.length; i++) {
            try {
                render(context, appWidgetManager, appWidgetIds[i]);
            } catch (Throwable ignored) { }
        }
        // After pushing cached view, refresh in background then re-render.
        final Context appCtx = context.getApplicationContext();
        WidgetUtils.maybeRefreshWeather(appCtx, new Runnable() {
            @Override public void run() {
                updateAll(appCtx);
            }
        });
    }

    private static void render(Context context, AppWidgetManager mgr, int widgetId) {
        try {
            Weather.Now w = WidgetUtils.cachedWeather(context);
            RemoteViews rv = new RemoteViews(context.getPackageName(), R.layout.widget_weather);
            rv.setTextViewText(R.id.widget_kicker, "WEATHER");
            rv.setTextViewText(R.id.widget_weather_temp, w != null ? (Math.round(w.temp) + "\u00B0") : "--\u00B0");
            rv.setTextViewText(R.id.widget_weather_label, w != null ? Weather.label(w.code) : "No weather yet");
            rv.setTextViewText(R.id.widget_weather_detail, w != null
                    ? ("H " + Math.round(w.max) + "\u00B0  L " + Math.round(w.min) + "\u00B0")
                    : "Open app to refresh");
            rv.setTextViewText(R.id.widget_weather_hint, "Tap to open");
            rv.setOnClickPendingIntent(R.id.widget_root, WidgetUtils.openApp(context));
            mgr.updateAppWidget(widgetId, rv);
        } catch (Throwable ignored) { }
    }
}
