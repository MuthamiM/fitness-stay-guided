package com.buddyapps.habittracker.core;

import android.content.Context;
import android.content.SharedPreferences;

/** Small wrapper around SharedPreferences. */
public class Prefs {
    private final SharedPreferences prefs;

    public Prefs(Context context, String name) {
        this.prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE);
    }

    public String getString(String key, String def) {
        return prefs.getString(key, def);
    }

    public void putString(String key, String value) {
        prefs.edit().putString(key, value).apply();
    }
}
