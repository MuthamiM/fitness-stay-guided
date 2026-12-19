package com.buddyapps.habittracker.app;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.widget.RemoteViews;

import com.buddyapps.habittracker.R;
import com.buddyapps.habittracker.features.weather.Weather;

public class FitnessWidgetProvider extends AppWidgetProvider {

    public static void updateAll(Context ctx) {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
            int[] ids = mgr.getAppWidgetIds(new ComponentName(ctx, FitnessWidgetProvider.class));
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
        final Context appCtx = context.getApplicationContext();
        WidgetUtils.maybeRefreshWeather(appCtx, new Runnable() {
            @Override public void run() {
                updateAll(appCtx);
            }
        });
    }

    private static void render(Context context, AppWidgetManager mgr, int widgetId) {
        try {
            int steps = WidgetUtils.stepsToday(context);
            int goal = 6000;
            Weather.Now w = WidgetUtils.cachedWeather(context);

            RemoteViews rv = new RemoteViews(context.getPackageName(), R.layout.widget_fitness);
            rv.setTextViewText(R.id.widget_title, "Fitness");
            rv.setTextViewText(R.id.widget_day, "Today");
            rv.setTextViewText(R.id.widget_steps_value, FormatUtils.grouped(steps));
            rv.setTextViewText(R.id.widget_steps_goal, "of 6,000 steps");
            rv.setProgressBar(R.id.widget_steps_progress, goal, Math.min(steps, goal), false);

            rv.setTextViewText(R.id.widget_weather_temp, w != null ? (Math.round(w.temp) + "\u00B0") : "--\u00B0");
            rv.setTextViewText(R.id.widget_weather_label, w != null ? Weather.label(w.code) : "No weather yet");
            rv.setTextViewText(R.id.widget_weather_detail, w != null
                    ? ("H " + Math.round(w.max) + "\u00B0  L " + Math.round(w.min) + "\u00B0")
                    : "Open app to refresh");

            rv.setOnClickPendingIntent(R.id.widget_root, WidgetUtils.openApp(context));
            mgr.updateAppWidget(widgetId, rv);
        } catch (Throwable ignored) { }
    }
}
