package com.buddyapps.habittracker.app;

import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.widget.RemoteViews;

import com.buddyapps.habittracker.R;

public class StepsWidgetProvider extends AppWidgetProvider {

    public static void updateAll(Context ctx) {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
            int[] ids = mgr.getAppWidgetIds(new ComponentName(ctx, StepsWidgetProvider.class));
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
    }

    private static void render(Context context, AppWidgetManager mgr, int widgetId) {
        try {
            int steps = WidgetUtils.stepsToday(context);
            int goal = 6000;
            RemoteViews rv = new RemoteViews(context.getPackageName(), R.layout.widget_steps);
            rv.setTextViewText(R.id.widget_kicker, "STEPS");
            rv.setTextViewText(R.id.widget_steps_value, FormatUtils.grouped(steps));
            rv.setTextViewText(R.id.widget_steps_goal, "of 6,000 steps");
            rv.setProgressBar(R.id.widget_steps_progress, goal, Math.min(steps, goal), false);
            rv.setTextViewText(R.id.widget_steps_sub, "Today");
            rv.setOnClickPendingIntent(R.id.widget_root, WidgetUtils.openApp(context));
            mgr.updateAppWidget(widgetId, rv);
        } catch (Throwable ignored) { }
    }
}
