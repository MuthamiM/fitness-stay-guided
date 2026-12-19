package com.buddyapps.habittracker.features.habits;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;

import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.core.Theme;
import com.buddyapps.habittracker.core.Ui;
import com.buddyapps.habittracker.features.habits.ui.HabitCardView;
import com.buddyapps.habittracker.features.location.LocationCardView;
import com.buddyapps.habittracker.features.location.LocationTracker;
import com.buddyapps.habittracker.features.reminders.ReminderScheduler;
import com.buddyapps.habittracker.features.reminders.ReminderStore;
import com.buddyapps.habittracker.features.sleep.SleepCardView;
import com.buddyapps.habittracker.features.sleep.SleepRepository;
import com.buddyapps.habittracker.features.steps.StepsCardView;
import com.buddyapps.habittracker.features.steps.StepTracker;
import com.buddyapps.habittracker.data.LocationDao;
import com.buddyapps.habittracker.data.StepsDao;

import java.util.List;

/** Fitness feature UI: mock-matched cards, toolbar, FAB, add/delete dialogs. */
public class HabitsView {
    private final Context context;
    private final HabitRepository repository;
    private final List<Habit> habits;
    private final SleepRepository sleepRepository;
    private final ReminderStore reminderStore;

    private LinearLayout cardsContainer;
    private TextView emptyTitle;
    private TextView emptySubtitle;
    private LinearLayout emptyState;
    private SleepCardView sleepCardView;
    private StepsCardView stepsCardView;
    private LocationCardView locationCardView;
    private StepTracker stepTracker;
    private LocationTracker locationTracker;
    private StepsDao stepsDao;
    private LocationDao locationDao;
    private boolean compact = false;

    public HabitsView(Context context, HabitRepository repository, List<Habit> habits) {
        this.context = context;
        this.repository = repository;
        this.habits = habits;
        this.sleepRepository = new SleepRepository(context);
        this.reminderStore = new ReminderStore(context);
        this.stepsDao = new StepsDao(repository.db());
        this.locationDao = new LocationDao(repository.db());
        this.stepTracker = new StepTracker(context, stepsDao, repository.settings());
        this.locationTracker = new LocationTracker(context, locationDao);
    }

    public View build() {
        final FrameLayout root = new FrameLayout(context);
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        root.setBackgroundColor(Theme.BG);

        final LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        final int padH = 0;
        final int padTop = 0;
        final int padBottom = unit(24);
        content.setPadding(padH, padTop, padH, padBottom);
        content.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        root.addView(content);

        // Insets handling on root content container
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT_WATCH) {
            content.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override
                public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        android.graphics.Insets sys = insets.getInsets(WindowInsets.Type.systemBars());
                        content.setPadding(padH + sys.left, padTop + sys.top, padH + sys.right, padBottom + sys.bottom);
                    } else {
                        content.setPadding(padH + insets.getSystemWindowInsetLeft(),
                                padTop + insets.getSystemWindowInsetTop(),
                                padH + insets.getSystemWindowInsetRight(),
                                padBottom + insets.getSystemWindowInsetBottom());
                    }
                    return insets;
                }
            });
            content.requestApplyInsets();
        }

        content.addView(buildToolbar());

        ScrollView scroll = new ScrollView(context);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        content.addView(scroll);

        LinearLayout scrollInner = new LinearLayout(context);
        scrollInner.setOrientation(LinearLayout.VERTICAL);
        scrollInner.setPadding(unit(8), 0, unit(8), 0);
        scrollInner.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.addView(scrollInner);

        // Steps card (above habits)
        stepsCardView = new StepsCardView(context, new StepsCardView.Listener() {
            @Override
            public void onRequestPermission() {
                if (context instanceof Activity) {
                    StepTracker.requestPermission((Activity) context, 2001);
                }
            }
        });
        LinearLayout.LayoutParams stepsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, unit(108));
        stepsLp.bottomMargin = unit(10);
        stepsCardView.setLayoutParams(stepsLp);
        scrollInner.addView(stepsCardView);

        // Location card (under steps)
        locationCardView = new LocationCardView(context, new LocationCardView.Listener() {
            @Override
            public void onUpdateRequested() {
                requestLocationUpdate();
            }

            @Override
            public void onOpenTracking() {
                openTracking(true);
            }
        });
        LinearLayout.LayoutParams locLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, unit(118));
        locLp.bottomMargin = unit(10);
        locationCardView.setLayoutParams(locLp);
        scrollInner.addView(locationCardView);

        // Sleep card
        sleepCardView = new SleepCardView(context, sleepRepository);
        LinearLayout.LayoutParams sleepLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, unit(108));
        sleepLp.bottomMargin = unit(10);
        sleepCardView.setLayoutParams(sleepLp);
        scrollInner.addView(sleepCardView);

        cardsContainer = new LinearLayout(context);
        cardsContainer.setOrientation(LinearLayout.VERTICAL);
        cardsContainer.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        scrollInner.addView(cardsContainer);

        emptyState = new LinearLayout(context);
        emptyState.setOrientation(LinearLayout.VERTICAL);
        emptyState.setGravity(Gravity.CENTER);
        emptyState.setPadding(dp(16), dp(80), dp(16), dp(40));
        emptyState.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        emptyTitle = new TextView(context);
        emptyTitle.setText("No activities yet");
        emptyTitle.setTextColor(Theme.TEXT_MUTED);
        emptyTitle.setTextSize(15);
        emptyTitle.setGravity(Gravity.CENTER);
        emptyState.addView(emptyTitle);

        emptySubtitle = new TextView(context);
        emptySubtitle.setText("Tap + to add one");
        emptySubtitle.setTextColor(Theme.TEXT_MUTED_2);
        emptySubtitle.setTextSize(13);
        emptySubtitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(6);
        emptySubtitle.setLayoutParams(subLp);
        emptyState.addView(emptySubtitle);

        scrollInner.addView(emptyState);

        // FAB
        TextView fab = new TextView(context);
        fab.setText("+");
        fab.setTextColor(Color.WHITE);
        fab.setTextSize(24);
        fab.setGravity(Gravity.CENTER);
        GradientDrawable fabBg = new GradientDrawable();
        fabBg.setShape(GradientDrawable.OVAL);
        fabBg.setColor(Theme.FAB_BG);
        fab.setBackground(fabBg);
        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(dp(52), dp(52));
        fabLp.gravity = Gravity.BOTTOM | Gravity.END;
        fabLp.rightMargin = dp(16);
        fabLp.bottomMargin = dp(16);
        fab.setLayoutParams(fabLp);
        fab.setClickable(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            fab.setElevation(dp(6));
        }
        fab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showAddDialog();
            }
        });
        root.addView(fab);

        return root;
    }

    private View buildToolbar() {
        FrameLayout bar = new FrameLayout(context);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, unit(58));
        bar.setLayoutParams(barLp);

        View grid = makeToolbarIcon(IconType.GRID, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (compact) {
                    compact = false;
                    render();
                }
            }
        });
        FrameLayout.LayoutParams gridLp = new FrameLayout.LayoutParams(unit(24), unit(24));
        gridLp.leftMargin = unit(24.4f);
        gridLp.topMargin = unit(17f);
        bar.addView(grid, gridLp);

        View divider = new View(context);
        divider.setBackgroundColor(0x33FFFFFF);
        FrameLayout.LayoutParams divLp = new FrameLayout.LayoutParams(unit(1), unit(24));
        divLp.leftMargin = unit(60f);
        divLp.topMargin = unit(17f);
        bar.addView(divider, divLp);

        View list = makeToolbarIcon(IconType.LIST, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!compact) {
                    compact = true;
                    render();
                }
            }
        });
        list.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                openTracking(false);
                return true;
            }
        });
        FrameLayout.LayoutParams listLp = new FrameLayout.LayoutParams(unit(24), unit(24));
        listLp.leftMargin = unit(71.4f);
        listLp.topMargin = unit(17f);
        bar.addView(list, listLp);

        View bell = makeToolbarIcon(IconType.BELL, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showReminderDialog();
            }
        });
        FrameLayout.LayoutParams bellLp = new FrameLayout.LayoutParams(unit(24), unit(24));
        bellLp.gravity = Gravity.TOP | Gravity.END;
        bellLp.rightMargin = unit(68f);
        bellLp.topMargin = unit(17f);
        bar.addView(bell, bellLp);

        View gear = makeToolbarIcon(IconType.GEAR, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (sleepCardView != null) {
                    sleepCardView.showLogDialogPublic();
                }
            }
        });
        FrameLayout.LayoutParams gearLp = new FrameLayout.LayoutParams(unit(24), unit(24));
        gearLp.gravity = Gravity.TOP | Gravity.END;
        gearLp.rightMargin = unit(26f);
        gearLp.topMargin = unit(17f);
        bar.addView(gear, gearLp);
        return bar;
    }

    private enum IconType { GRID, LIST, BELL, GEAR }

    private View makeToolbarIcon(final IconType type, View.OnClickListener listener) {
        ToolbarIconView v = new ToolbarIconView(context, type);
        if (listener != null) {
            v.setClickable(true);
            v.setOnClickListener(listener);
        }
        return v;
    }

    public void refresh() {
        refreshStepsCard();
        refreshLocationCard();
        if (sleepCardView != null) {
            sleepCardView.refresh();
        }
        render();
    }

    /** Called from Activity.onResume to read sensors/location and re-check permissions. */
    public void onResumeRefresh() {
        refreshStepsCard(true);
        refreshLocationCard(true);
        if (sleepCardView != null) sleepCardView.refresh();
        render();
    }

    public void onRequestPermissionsResult(int requestCode) {
        if (requestCode == 2001) {
            refreshStepsCard(true);
        } else if (requestCode == 2002) {
            refreshLocationCard(true);
        }
    }

    private void refreshStepsCard() { refreshStepsCard(false); }

    private void refreshStepsCard(boolean readSensor) {
        if (stepsCardView == null) return;
        if (readSensor) {
            // Async: never block UI thread.
            stepTracker.readAndUpdateAsync(new StepTracker.Callback() {
                @Override
                public void onResult(StepTracker.Result r) {
                    if (stepsCardView == null) return;
                    StepTracker.Result safe = r == null ? new StepTracker.Result(StepTracker.STATUS_NO_SENSOR, stepTracker.getStoredToday()) : r;
                    stepsCardView.render(safe.stepsToday, stepTracker.last7(DateUtils.today()), safe.status);
                }
            });
            return;
        }
        // Show stored state; no permission prompt side effects.
        StepTracker.Result r;
        if (!StepTracker.hasPermission(context)) {
            r = new StepTracker.Result(StepTracker.STATUS_NO_PERMISSION, stepTracker.getStoredToday());
        } else if (!stepTracker.hasSensor()) {
            r = new StepTracker.Result(StepTracker.STATUS_NO_SENSOR, stepTracker.getStoredToday());
        } else {
            r = new StepTracker.Result(StepTracker.STATUS_OK, stepTracker.getStoredToday());
        }
        stepsCardView.render(r.stepsToday, stepTracker.last7(DateUtils.today()), r.status);
    }

    private void refreshLocationCard() { refreshLocationCard(false); }

    private void refreshLocationCard(boolean fetch) {
        if (locationCardView == null) return;
        if (!LocationTracker.hasPermission(context)) {
            locationCardView.render(locationDao.latest(), LocationTracker.STATUS_NO_PERMISSION);
            return;
        }
        if (fetch) {
            locationTracker.fetchOneFix(new LocationTracker.Callback() {
                @Override
                public void onResult(String status, LocationDao.Sample sample, long newLocationId) {
                    if (locationCardView != null) {
                        locationCardView.render(sample, status);
                    }
                }
            });
        } else {
            locationCardView.render(locationDao.latest(), LocationTracker.STATUS_OK);
        }
    }

    private void requestLocationUpdate() {
        if (!LocationTracker.hasPermission(context)) {
            if (context instanceof Activity) {
                LocationTracker.requestPermission((Activity) context, 2002);
            } else {
                locationCardView.render(locationDao.latest(), LocationTracker.STATUS_NO_PERMISSION);
            }
            return;
        }
        locationTracker.fetchOneFix(new LocationTracker.Callback() {
            @Override
            public void onResult(String status, LocationDao.Sample sample, long newLocationId) {
                if (locationCardView != null) {
                    locationCardView.render(sample, status);
                    if (LocationTracker.STATUS_NO_PERMISSION.equals(status)) {
                        Toast.makeText(context, "Location permission required", Toast.LENGTH_SHORT).show();
                    } else if (LocationTracker.STATUS_TIMEOUT.equals(status)) {
                        Toast.makeText(context, "Location timeout. Try again.", Toast.LENGTH_SHORT).show();
                    } else if (LocationTracker.STATUS_UNAVAILABLE.equals(status)) {
                        Toast.makeText(context, "Location unavailable", Toast.LENGTH_SHORT).show();
                    }
                }
            }
        });
    }

    private void openTracking(boolean focusLocations) {
        android.content.Intent i = new android.content.Intent(context, com.buddyapps.habittracker.features.tracking.TrackingActivity.class);
        if (focusLocations) i.putExtra("focus", "locations");
        context.startActivity(i);
    }

    private void render() {
        cardsContainer.removeAllViews();
        for (int i = 0; i < habits.size(); i++) {
            final Habit habit = habits.get(i);
            HabitCardView card = new HabitCardView(context, habit, i, new HabitCardView.Listener() {
                @Override
                public void onHabitChanged(Habit h) {
                    repository.save(habits);
                    // update only this card (already refreshed by card) - nothing else needed
                }

                @Override
                public void onRequestDelete(Habit h) {
                    confirmDelete(h);
                }
            }, compact);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i < habits.size() - 1) {
                lp.bottomMargin = unit(10);
            }
            card.setLayoutParams(lp);
            cardsContainer.addView(card);
        }
        emptyState.setVisibility(habits.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void showAddDialog() {
        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        container.setPadding(pad, dp(12), pad, dp(4));

        final EditText nameInput = new EditText(context);
        nameInput.setHint("Activity name");
        nameInput.setSingleLine(true);
        container.addView(nameInput);

        final EditText unitInput = new EditText(context);
        unitInput.setHint("Unit (optional, e.g. pages)");
        unitInput.setSingleLine(true);
        LinearLayout.LayoutParams unitLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        unitLp.topMargin = dp(8);
        unitInput.setLayoutParams(unitLp);
        container.addView(unitInput);

        final EditText targetInput = new EditText(context);
        targetInput.setHint("Target (number, default 1)");
        targetInput.setSingleLine(true);
        targetInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        LinearLayout.LayoutParams targetLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        targetLp.topMargin = dp(8);
        targetInput.setLayoutParams(targetLp);
        container.addView(targetInput);

        final AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle("New activity")
                .setView(container)
                .setPositiveButton("Save", null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String name = nameInput.getText().toString().trim();
                if (name.isEmpty()) {
                    nameInput.setError("Required");
                    return;
                }
                String unit = unitInput.getText().toString().trim();
                int target = 1;
                String targetStr = targetInput.getText().toString().trim();
                if (!targetStr.isEmpty()) {
                    try {
                        target = Integer.parseInt(targetStr);
                    } catch (NumberFormatException e) {
                        target = 1;
                    }
                    if (target <= 0) target = 1;
                }
                Habit h = new Habit(System.currentTimeMillis(), name, target, unit, Habit.CHART_HEATMAP);
                habits.add(h);
                repository.save(habits);
                render();
                dialog.dismiss();
            }
        });
    }

    private void showReminderDialog() {
        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        container.setPadding(pad, dp(12), pad, dp(4));

        final Switch enabledSwitch = new Switch(context);
        enabledSwitch.setText("Daily reminder");
        enabledSwitch.setChecked(reminderStore.isEnabled());
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            int[][] st = new int[][] { new int[] { android.R.attr.state_checked }, new int[0] };
            enabledSwitch.setThumbTintList(new android.content.res.ColorStateList(st, new int[] { 0xFFFFFFFF, 0xFFE5E5EA }));
            enabledSwitch.setTrackTintList(new android.content.res.ColorStateList(st, new int[] { Theme.ACCENT, 0xFF48484A }));
        }
        container.addView(enabledSwitch);

        TextView timeLabel = new TextView(context);
        timeLabel.setText("Reminder time");
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(12);
        timeLabel.setLayoutParams(tlp);
        container.addView(timeLabel);

        final TimePicker timePicker = new TimePicker(context);
        timePicker.setIs24HourView(true);
        timePicker.setHour(reminderStore.getHour());
        timePicker.setMinute(reminderStore.getMinute());
        container.addView(timePicker);

        final AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle("Reminders")
                .setView(container)
                .setPositiveButton("Save", null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean enabled = enabledSwitch.isChecked();
                int hour = timePicker.getHour();
                int minute = timePicker.getMinute();
                reminderStore.setEnabled(enabled);
                reminderStore.setTime(hour, minute);

                if (enabled) {
                    maybeRequestNotificationPermission();
                    ReminderScheduler.schedule(context, hour, minute);
                    Toast.makeText(context, "Reminder set for " + ReminderStore.formatTime(hour, minute), Toast.LENGTH_SHORT).show();
                } else {
                    ReminderScheduler.cancel(context);
                    Toast.makeText(context, "Reminder off", Toast.LENGTH_SHORT).show();
                }
                dialog.dismiss();
            }
        });
    }

    private void maybeRequestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (context instanceof Activity) {
                Activity a = (Activity) context;
                if (a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    a.requestPermissions(new String[] { Manifest.permission.POST_NOTIFICATIONS }, 1001);
                }
            }
        }
    }

    private void confirmDelete(final Habit habit) {
        new AlertDialog.Builder(context)
                .setTitle("Delete activity")
                .setMessage("Delete \"" + habit.name + "\"? This removes its history too.")
                .setPositiveButton("Delete", (dialog, which) -> {
                    habits.remove(habit);
                    repository.save(habits);
                    render();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private int dp(int value) {
        float density = context.getResources().getDisplayMetrics().density;
        return Math.round(value * density);
    }

    private int unit(float ref) {
        return Ui.pxInt(context, ref);
    }

    /** Simple toolbar icon drawing. */
    static class ToolbarIconView extends View {
        private final IconType type;
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        ToolbarIconView(Context context, IconType type) {
            super(context);
            this.type = type;
            float d = context.getResources().getDisplayMetrics().density;
            setLayoutParams(new LinearLayout.LayoutParams(Math.round(24 * d), Math.round(24 * d)));
            paint.setColor(Theme.TEXT_SECONDARY);
            paint.setStyle(android.graphics.Paint.Style.STROKE);
            paint.setStrokeWidth(1.8f * d);
            paint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float d = getResources().getDisplayMetrics().density;
            float p = 3f * d;
            if (type == IconType.GRID) {
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                float gap = 3f * d;
                float box = (w - p * 2 - gap) / 2f;
                drawBox(canvas, p, p, box);
                drawBox(canvas, p + box + gap, p, box);
                drawBox(canvas, p, p + box + gap, box);
                drawBox(canvas, p + box + gap, p + box + gap, box);
            } else if (type == IconType.LIST) {
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                float x0 = p + 1f * d;
                float x1 = w - p - 1f * d;
                for (int i = 0; i < 3; i++) {
                    float y = p + 4f * d + i * 5f * d;
                    canvas.drawLine(x0, y, x1, y, paint);
                }
            } else if (type == IconType.BELL) {
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                float cx = w / 2f;
                canvas.drawLine(cx, p + 1f * d, cx, p + 3f * d, paint);
                android.graphics.Path bell = new android.graphics.Path();
                bell.moveTo(cx - 5f * d, h - 6f * d);
                bell.lineTo(cx - 5f * d, h - 10f * d);
                bell.quadTo(cx - 5f * d, p + 4f * d, cx, p + 4f * d);
                bell.quadTo(cx + 5f * d, p + 4f * d, cx + 5f * d, h - 10f * d);
                bell.lineTo(cx + 5f * d, h - 6f * d);
                bell.close();
                canvas.drawPath(bell, paint);
                canvas.drawLine(p + 2f * d, h - 6f * d, w - p - 2f * d, h - 6f * d, paint);
                canvas.drawLine(cx - 2f * d, h - 4f * d, cx + 2f * d, h - 4f * d, paint);
            } else if (type == IconType.GEAR) {
                paint.setStyle(android.graphics.Paint.Style.STROKE);
                float cx = w / 2f;
                float cy = h / 2f;
                canvas.drawCircle(cx, cy, 3.2f * d, paint);
                for (int i = 0; i < 6; i++) {
                    double a = Math.toRadians(i * 60);
                    float x1 = cx + (float) Math.cos(a) * 5.2f * d;
                    float y1 = cy + (float) Math.sin(a) * 5.2f * d;
                    float x2 = cx + (float) Math.cos(a) * 7.2f * d;
                    float y2 = cy + (float) Math.sin(a) * 7.2f * d;
                    canvas.drawLine(x1, y1, x2, y2, paint);
                }
            }
        }

        private void drawBox(android.graphics.Canvas canvas, float x, float y, float s) {
            float r = 1.5f * getResources().getDisplayMetrics().density;
            canvas.drawRoundRect(new android.graphics.RectF(x, y, x + s, y + s), r, r, paint);
        }
    }
}
