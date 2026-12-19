package com.buddyapps.habittracker.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.ScrollView;
import android.widget.LinearLayout;

import com.buddyapps.habittracker.auth.LockActivity;
import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.core.Db;
import com.buddyapps.habittracker.core.Session;
import com.buddyapps.habittracker.core.CrashLog;
import com.buddyapps.habittracker.core.Theme;
import com.buddyapps.habittracker.data.LocationDao;
import com.buddyapps.habittracker.data.Migrator;
import com.buddyapps.habittracker.data.SettingsDao;
import com.buddyapps.habittracker.data.StepsDao;
import com.buddyapps.habittracker.features.habits.Habit;
import com.buddyapps.habittracker.features.habits.HabitRepository;
import com.buddyapps.habittracker.features.location.LocationTracker;
import com.buddyapps.habittracker.features.reminders.ReminderScheduler;
import com.buddyapps.habittracker.features.reminders.ReminderStore;
import com.buddyapps.habittracker.features.sleep.SleepRepository;
import com.buddyapps.habittracker.features.steps.StepTracker;

import java.util.List;

/** v17 app shell with floating liquid-glass bottom navigation. */
public class MainActivity extends Activity {
    public static final int TAB_HOME = 0;
    public static final int TAB_ACTIVITY = 1;
    public static final int TAB_SLEEP = 2;
    public static final int TAB_PROFILE = 3;

    private HabitRepository repository;
    private List<Habit> habits;
    private SleepRepository sleepRepository;
    private ReminderStore reminderStore;
    private SettingsDao settings;
    private StepTracker stepTracker;
    private LocationTracker locationTracker;
    private StepsDao stepsDao;
    private LocationDao locationDao;

    private FrameLayout rootFrame;
    private FrameLayout contentHost;
    private GlassNavBar navBar;
    private int selectedTab = TAB_HOME;
    private int navInsetBottom = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLog.install(this);
        Db db = Db.get(this);
        Migrator.run(this, db);
        SettingsDao bootSettings = new SettingsDao(db);
        String bootMode = bootSettings.get("theme_mode", null);
        if (bootMode == null) bootMode = bootSettings.getBool("light_mode", true) ? Theme.MODE_LIGHT : Theme.MODE_DARK;
        Theme.applyThemeMode(this, bootMode);
        Theme.applyAccent(bootSettings.get("accent_theme", Theme.ACCENT_BLUE));
        if (!Session.isUnlocked(bootSettings)) {
            goToLock();
            return;
        }

        repository = new HabitRepository(this);
        habits = repository.load();
        sleepRepository = new SleepRepository(this);
        reminderStore = new ReminderStore(this);
        settings = repository.settings();
        stepsDao = new StepsDao(repository.db());
        locationDao = new LocationDao(repository.db());
        stepTracker = new StepTracker(this, stepsDao, settings);
        locationTracker = new LocationTracker(this, locationDao);

        setupWindow();
        setContentView(buildRoot());
        if (navBar != null) {
            navBar.setCompact(isCompactNav(), false);
            navBar.setSelected(TAB_HOME);
        }
        showTab(TAB_HOME, false);
        ReminderScheduler.rescheduleIfEnabled(this);
        com.buddyapps.habittracker.features.weather.MorningWeatherScheduler.schedule(this);
        if (com.buddyapps.habittracker.features.track.TrackPrefs.isTrackEnabled(settings)) {
            com.buddyapps.habittracker.features.track.TrackService.start(this);
        }
        // Channels are hosted by the app itself, for every user, with no switch.
        HostService.start(this);
    }

    @Override
    protected void onStart() {
        super.onStart();
        Session.onForeground(settings != null ? settings : new SettingsDao(Db.get(this)));
        if (!Session.isUnlocked(settings != null ? settings : new SettingsDao(Db.get(this)))) {
            goToLock();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        Session.onResumed();
        if (!Session.isUnlocked(settings != null ? settings : new SettingsDao(Db.get(this)))) return;
        if (repository == null) return;
        String today = DateUtils.today();
        String lastSeen = repository.getLastSeenDay();
        if (!today.equals(lastSeen)) {
            repository.setLastSeenDay(today);
        }
        // Re-register / restart tracking so a killed service comes back.
        com.buddyapps.habittracker.features.track.TrackService.update(this);
        if (stepTracker != null) {
            stepTracker.readAndUpdateAsync(new StepTracker.Callback() {
                @Override public void onResult(StepTracker.Result result) { /* UI refresh happens below */ }
            });
        }
        refreshCurrentTab(true, false);
    }

    @Override
    protected void onPause() {
        Session.onPaused(settings != null ? settings : new SettingsDao(Db.get(this)));
        super.onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!isChangingConfigurations()) {
            // Mic must not remain armed outside active profile window.
            if (settings != null && com.buddyapps.habittracker.features.track.TrackPrefs.isSnoreArmed(settings)) {
                com.buddyapps.habittracker.features.track.TrackPrefs.setSnoreArmed(settings, false);
                com.buddyapps.habittracker.features.track.TrackService.update(this);
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 2004) {
            boolean granted = grantResults != null && grantResults.length > 0 && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
            if (settings != null) {
                if (granted) {
                    com.buddyapps.habittracker.features.track.TrackPrefs.setSnoreArmed(settings, true);
                    com.buddyapps.habittracker.features.track.TrackPrefs.setSnoreEnabled(settings, true);
                    com.buddyapps.habittracker.features.track.TrackService.update(this);
                } else {
                    com.buddyapps.habittracker.features.track.TrackPrefs.setSnoreArmed(settings, false);
                    com.buddyapps.habittracker.features.track.TrackPrefs.setSnoreEnabled(settings, false);
                    com.buddyapps.habittracker.features.track.TrackService.update(this);
                    android.widget.Toast.makeText(this, "Microphone permission denied. Snore detection stays off.", android.widget.Toast.LENGTH_SHORT).show();
                }
            }
        }
        refreshCurrentTab(true, false);
    }

    @Override
    public void onBackPressed() {
        if (selectedTab != TAB_HOME) {
            showTab(TAB_HOME, true);
            return;
        }
        super.onBackPressed();
    }


    private void setupWindow() {
        Window w = getWindow();
        if (w != null) {
            w.setStatusBarColor(Theme.BG);
            w.setNavigationBarColor(Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                int ui = View.SYSTEM_UI_FLAG_LAYOUT_STABLE;
                if (!Theme.isDark() && Build.VERSION.SDK_INT >= 23) {
                    ui |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                }
                w.getDecorView().setSystemUiVisibility(ui);
            }
            // API 31+: request window background blur for liquid-glass effect (best effort).
            if (Build.VERSION.SDK_INT >= 31) {
                try {
                    android.view.WindowManager.LayoutParams lp = w.getAttributes();
                    // FLAG_BLUR_BEHIND requires WindowManager.LayoutParams.FLAG_BLUR_BEHIND (value 4) on API 31.
                    try {
                        java.lang.reflect.Field f = android.view.WindowManager.LayoutParams.class.getField("FLAG_BLUR_BEHIND");
                        int flag = f.getInt(null);
                        w.addFlags(flag);
                    } catch (Throwable ignored) { }
                    java.lang.reflect.Method m = w.getClass().getMethod("setBackgroundBlurRadius", int.class);
                    m.invoke(w, dp(24));
                    // Some devices need a small dim/blur-behind attributes update.
                    w.setAttributes(lp);
                } catch (Throwable ignored) {
                    // Fallback: translucent glass colors already provide readable look without blur.
                }
            }
        }
    }

    private View buildRoot() {
        rootFrame = new FrameLayout(this);
        rootFrame.setBackgroundColor(Theme.BG);
        rootFrame.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        contentHost = new FrameLayout(this);
        FrameLayout.LayoutParams contentLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
        contentHost.setLayoutParams(contentLp);
        contentHost.setClipToPadding(false);
        rootFrame.addView(contentHost);

        navBar = new GlassNavBar(this);
        FrameLayout.LayoutParams navLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, dp(38));
        navLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        navLp.bottomMargin = dp(10);
        navBar.setLayoutParams(navLp);
        navBar.setListener(new GlassNavBar.Listener() {
            @Override
            public void onTabSelected(int tab) {
                showTab(tab, true);
            }
        });
        rootFrame.addView(navBar);

        // Insets: API 30+ explicitly edge-to-edge and consume once. Older versions use single status-bar padding.
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            rootFrame.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override
                public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                    android.graphics.Insets sys = insets.getInsets(WindowInsets.Type.systemBars());
                    navInsetBottom = sys.bottom;
                    applyInsets(sys.top);
                    return WindowInsets.CONSUMED;
                }
            });
            rootFrame.requestApplyInsets();
        } else {
            // API 26-29: window already fits system bars; avoid double top gap.
            navInsetBottom = 0;
            applyInsets(0);
        }
        return rootFrame;
    }

    private void applyInsets(int topInset) {
        // Content scrolls under floating nav: bottom padding >= 88dp plus gesture inset.
        int bottomPad = dp(60) + navInsetBottom;
        contentHost.setPadding(0, topInset, 0, bottomPad);
        FrameLayout.LayoutParams navLp = (FrameLayout.LayoutParams) navBar.getLayoutParams();
        navLp.width = FrameLayout.LayoutParams.WRAP_CONTENT;
        navLp.bottomMargin = dp(10) + navInsetBottom;
        navLp.height = dp(38);
        navBar.setLayoutParams(navLp);
    }

    private void showTab(int tab, boolean animate) {
        if (tab < 0 || tab > TAB_PROFILE) tab = TAB_HOME;
        int previous = selectedTab;
        selectedTab = tab;
        // Always drive selection from the selected tab index (fixes stale highlight after switch/rotation).
        if (navBar != null) {
            navBar.setCompact(isCompactNav(), false);
            navBar.setSelected(selectedTab);
        }
        syncSnoreArmingForTab();
        refreshCurrentTab(false, animate && previous != tab);
    }

    private void syncSnoreArmingForTab() {
        if (settings == null) return;
        boolean wants = com.buddyapps.habittracker.features.track.TrackPrefs.isTrackEnabled(settings)
                && com.buddyapps.habittracker.features.track.TrackPrefs.isSnoreEnabled(settings)
                && selectedTab == TAB_PROFILE
                && hasRecordAudioPermission();
        boolean armed = com.buddyapps.habittracker.features.track.TrackPrefs.isSnoreArmed(settings);
        if (wants && !armed) {
            com.buddyapps.habittracker.features.track.TrackPrefs.setSnoreArmed(settings, true);
            com.buddyapps.habittracker.features.track.TrackService.update(this);
        } else if (!wants && armed) {
            com.buddyapps.habittracker.features.track.TrackPrefs.setSnoreArmed(settings, false);
            com.buddyapps.habittracker.features.track.TrackService.update(this);
        }
    }

    private boolean hasRecordAudioPermission() {
        if (android.os.Build.VERSION.SDK_INT < 23) return true;
        return checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    // --- bottom bar auto-hide while scrolling ---
    private int lastScrollY = 0;
    private boolean navHidden = false;

    private void attachNavAutoHide(View root) {
        ScrollView sv = findScrollView(root);
        lastScrollY = 0;
        if (navBar != null) {
            navBar.setTranslationY(0f);
            navBar.setAlpha(1f);
        }
        navHidden = false;
        if (sv == null) return;
        sv.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            @Override
            public void onScrollChange(View v, int scrollX, int scrollY, int oldX, int oldY) {
                if (scrollY <= 0) {
                    lastScrollY = 0;
                    showNavBar();
                    return;
                }
                int dy = scrollY - lastScrollY;
                lastScrollY = scrollY;
                if (dy > dp(8)) {
                    hideNavBar();
                } else if (dy < -dp(8)) {
                    showNavBar();
                }
            }
        });
    }

    private ScrollView findScrollView(View v) {
        if (v instanceof ScrollView) return (ScrollView) v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                ScrollView found = findScrollView(g.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private void hideNavBar() {
        if (navHidden || navBar == null) return;
        navHidden = true;
        navBar.animate().translationY(dp(38 + 16)).alpha(0f).setDuration(180).start();
    }

    private void showNavBar() {
        if (!navHidden || navBar == null) return;
        navHidden = false;
        navBar.animate().translationY(0f).alpha(1f).setDuration(180).start();
    }

    public boolean isCompactNav() {
        return settings != null && "1".equals(settings.get("nav_compact", "0"));
    }

    /** Lets a card jump to another tab (e.g. Step Count -> Activity). */
    public void openTab(int tab) {
        showTab(tab, true);
    }

    public void setCompactNav(boolean compact) {
        if (settings != null) settings.put("nav_compact", compact ? "1" : "0");
        if (navBar != null) navBar.setCompact(compact, true);
    }

    public void setAccentTheme(String preset) {
        if (settings != null) settings.put("accent_theme", preset);
        Theme.applyAccent(preset);
        if (navBar != null) {
            navBar.setCompact(isCompactNav(), false);
            navBar.setSelected(selectedTab);
            navBar.invalidate();
        }
        refreshCurrentTab(false, false);
    }

    public String themeMode() {
        String mode = settings != null ? settings.get("theme_mode", null) : null;
        if (mode == null) {
            return settings != null && settings.getBool("light_mode", true) ? Theme.MODE_LIGHT : Theme.MODE_DARK;
        }
        return mode;
    }

    /** Switches the whole app palette (system/light/dark) and rebuilds the screen. */
    public void setThemeMode(String mode) {
        if (settings != null) settings.put("theme_mode", mode);
        Theme.applyThemeMode(this, mode);
        setupWindow();
        setContentView(buildRoot());
        if (navBar != null) {
            navBar.setCompact(isCompactNav(), false);
            navBar.setSelected(selectedTab);
        }
        showTab(selectedTab, false);
    }

    public void refreshCurrentTab(boolean readSensors, boolean animate) {
        if (contentHost == null) return;
        final View v;
        switch (selectedTab) {
            case TAB_ACTIVITY:
                v = buildActivityTab(readSensors);
                break;
            case TAB_SLEEP:
                v = buildSleepTab();
                break;
            case TAB_PROFILE:
                v = buildProfileTab();
                break;
            case TAB_HOME:
            default:
                v = buildHomeTab(readSensors);
                break;
        }
        if (animate) {
            final View old = contentHost.getChildCount() > 0 ? contentHost.getChildAt(0) : null;
            v.setAlpha(0f);
            v.setTranslationY(dp(8));
            contentHost.addView(v);
            attachNavAutoHide(v);
            v.animate().alpha(1f).translationY(0f).setDuration(180).start();
            if (old != null) {
                old.animate().alpha(0f).translationY(-dp(4)).setDuration(150).setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        try { contentHost.removeView(old); } catch (Exception ignored) { }
                    }
                }).start();
            }
        } else {
            contentHost.removeAllViews();
            contentHost.addView(v);
            attachNavAutoHide(v);
        }
    }

    public void refreshCurrentTab(boolean readSensors) {
        refreshCurrentTab(readSensors, false);
    }

    // Accessors for tab builders in same package via helper class.
    HabitRepository repo() { return repository; }
    List<Habit> habits() { return habits; }
    SleepRepository sleepRepo() { return sleepRepository; }
    ReminderStore reminderStore() { return reminderStore; }
    SettingsDao settings() { return settings; }
    StepTracker stepTracker() { return stepTracker; }
    LocationTracker locationTracker() { return locationTracker; }
    StepsDao stepsDao() { return stepsDao; }
    LocationDao locationDao() { return locationDao; }
    Activity activity() { return this; }

    private View buildHomeTab(boolean readSensors) {
        return new HomeTabView(this).build(readSensors);
    }
    private View buildActivityTab(boolean readSensors) {
        return new ActivityTabView(this).build(readSensors);
    }
    private View buildSleepTab() {
        return new SleepTabView(this).build();
    }
    private View buildProfileTab() {
        return new ProfileTabView(this).build();
    }

    public void requestStepPermission() {
        StepTracker.requestPermission(this, 2001);
    }
    public void requestLocationPermission() {
        LocationTracker.requestPermission(this, 2002);
    }

    private void goToLock() {
        Intent i = new Intent(this, LockActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        finish();
    }

    private int dp(int value) {
        float density = getResources().getDisplayMetrics().density;
        return Math.round(value * density);
    }
}
