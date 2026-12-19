package com.buddyapps.habittracker.core;

import android.app.Application;
import android.content.Context;

/**
 * Keeps the application context for pieces that have no activity at hand,
 * so the channels served by this phone can also be answered in-process.
 */
public class AppCtx extends Application {
    private static Context app;

    @Override
    public void onCreate() {
        super.onCreate();
        app = this;
        com.buddyapps.habittracker.app.HostService.prepare(this);
    }

    public static Context get() {
        return app;
    }
}
