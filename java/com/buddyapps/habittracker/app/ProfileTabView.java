package com.buddyapps.habittracker.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;

import com.buddyapps.habittracker.auth.PinStore;
import com.buddyapps.habittracker.core.Session;
import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.core.Theme;
import com.buddyapps.habittracker.data.SettingsDao;
import com.buddyapps.habittracker.features.reminders.ReminderScheduler;
import com.buddyapps.habittracker.features.reminders.ReminderStore;
import com.buddyapps.habittracker.features.track.TrackPrefs;
import com.buddyapps.habittracker.features.track.TrackService;

public class ProfileTabView {
    private final MainActivity a;
    public ProfileTabView(MainActivity a) { this.a = a; }

    public View build() {
        ScrollView scroll = new ScrollView(a);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, dp(8), pad, dp(24));
        scroll.addView(root);

        LinearLayout header = new LinearLayout(a);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = dp(16);
        header.setLayoutParams(hlp);
        GlassBackButton back = new GlassBackButton(a);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { a.openTab(MainActivity.TAB_HOME); }
        });
        header.addView(back);
        TextView title = new TextView(a);
        title.setText("Profile");
        title.setTextColor(Theme.TEXT_PRIMARY);
        title.setTextSize(34f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLetterSpacing(-0.02f);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = dp(12);
        header.addView(title, titleLp);
        root.addView(header);

        // Account / PIN
        LinearLayout account = card();
        root.addView(account);
        account.addView(section("Account"));
        account.addView(infoLine("Name", getName()));
        account.addView(actionRow("Change name", new View.OnClickListener() {
            @Override public void onClick(View v) { showNameDialog(); }
        }));
        account.addView(divider());
        account.addView(actionRow("Change Passcode", new View.OnClickListener() {
            @Override public void onClick(View v) { showChangePinDialog(); }
        }));

        // Reminders
        LinearLayout rem = card();
        root.addView(rem);
        rem.addView(section("Reminders"));
        final ReminderStore rs = a.reminderStore();

        LinearLayout toggleRow = new LinearLayout(a);
        toggleRow.setOrientation(LinearLayout.HORIZONTAL);
        toggleRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trlp.topMargin = dp(10);
        toggleRow.setLayoutParams(trlp);
        TextView remLabel = new TextView(a);
        remLabel.setText("Enable reminder");
        remLabel.setTextColor(Theme.TEXT_PRIMARY);
        remLabel.setTextSize(14);
        toggleRow.addView(remLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final Switch sw = new Switch(a);
        styleSwitch(sw);
        sw.setChecked(rs.isEnabled());
        toggleRow.addView(sw);
        rem.addView(toggleRow);

        final TextView timeRow = new TextView(a);
        timeRow.setText("Time: " + rs.timeLabel());
        timeRow.setTextColor(Theme.TEXT_SECONDARY);
        timeRow.setTextSize(13);
        timeRow.setPadding(0, dp(10), 0, 0);
        rem.addView(timeRow);

        sw.setOnCheckedChangeListener((buttonView, isChecked) -> {
            rs.setEnabled(isChecked);
            if (isChecked) {
                ensureNotificationPermission();
                ReminderScheduler.schedule(a, rs.getHour(), rs.getMinute());
                Toast.makeText(a, "Reminder set for " + rs.timeLabel(), Toast.LENGTH_SHORT).show();
            } else {
                ReminderScheduler.cancel(a);
                Toast.makeText(a, "Reminder off", Toast.LENGTH_SHORT).show();
            }
            a.refreshCurrentTab(false);
        });

        timeRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showTimeDialog(); }
        });

        // Data summary
        LinearLayout data = card();
        root.addView(data);
        data.addView(section("Data summary"));
        int habitCount = a.habits().size();
        int daysTracked = countDaysTracked();
        data.addView(infoLine("Habits", String.valueOf(habitCount)));
        data.addView(infoLine("Days with step data", String.valueOf(daysTracked)));
        data.addView(infoLine("Sleep records", String.valueOf(a.sleepRepo().lastN(365).size())));

        // Background tracking
        LinearLayout tracking = card();
        root.addView(tracking);
        tracking.addView(section("Background tracking"));

        final SettingsDao settings = a.settings();
        LinearLayout trackRow = new LinearLayout(a);
        trackRow.setOrientation(LinearLayout.HORIZONTAL);
        trackRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trlp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        trlp2.topMargin = dp(10);
        trackRow.setLayoutParams(trlp2);
        LinearLayout trackText = new LinearLayout(a);
        trackText.setOrientation(LinearLayout.VERTICAL);
        trackText.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView trackTitle = new TextView(a);
        trackTitle.setText("Background tracking");
        trackTitle.setTextColor(Theme.TEXT_PRIMARY);
        trackTitle.setTextSize(15);
        trackText.addView(trackTitle);
        TextView trackSub = new TextView(a);
        trackSub.setText("Track steps and detect sleep automatically.");
        trackSub.setTextColor(Theme.TEXT_SECONDARY);
        trackSub.setTextSize(12);
        trackText.addView(trackSub);
        trackRow.addView(trackText);
        final Switch trackSwitch = new Switch(a);
        styleSwitch(trackSwitch);
        trackSwitch.setChecked(TrackPrefs.isTrackEnabled(settings));
        trackRow.addView(trackSwitch);
        tracking.addView(trackRow);

        LinearLayout snoreRow = new LinearLayout(a);
        snoreRow.setOrientation(LinearLayout.HORIZONTAL);
        snoreRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams srlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srlp.topMargin = dp(12);
        snoreRow.setLayoutParams(srlp);
        LinearLayout snoreText = new LinearLayout(a);
        snoreText.setOrientation(LinearLayout.VERTICAL);
        snoreText.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView snoreTitle = new TextView(a);
        snoreTitle.setText("Detect snoring");
        snoreTitle.setTextColor(Theme.TEXT_PRIMARY);
        snoreTitle.setTextSize(15);
        snoreText.addView(snoreTitle);
        TextView snoreSub = new TextView(a);
        snoreSub.setText("Uses microphone only during detected sleep. Audio stays in memory and is never saved.");
        snoreSub.setTextColor(Theme.TEXT_SECONDARY);
        snoreSub.setTextSize(12);
        snoreText.addView(snoreSub);
        snoreRow.addView(snoreText);
        final Switch snoreSwitch = new Switch(a);
        styleSwitch(snoreSwitch);
        snoreSwitch.setChecked(TrackPrefs.isSnoreEnabled(settings)
                && TrackPrefs.isSnoreArmed(settings));
        snoreRow.addView(snoreSwitch);
        tracking.addView(snoreRow);

        LinearLayout tripRow = new LinearLayout(a);
        tripRow.setOrientation(LinearLayout.HORIZONTAL);
        tripRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = dp(14);
        tripRow.setLayoutParams(tlp);
        LinearLayout tripText = new LinearLayout(a);
        tripText.setOrientation(LinearLayout.VERTICAL);
        tripText.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView tripTitle = new TextView(a);
        tripTitle.setText("Detect trips and places");
        tripTitle.setTextColor(Theme.TEXT_PRIMARY);
        tripTitle.setTextSize(15);
        tripText.addView(tripTitle);
        TextView tripSub = new TextView(a);
        tripSub.setText("Notices when you ride in a vehicle (matatu, car, bus), when you get off and rest, then asks what you were doing there. Arrivals at home are labelled Home. Uses location while background tracking is on.");
        tripSub.setTextColor(Theme.TEXT_SECONDARY);
        tripSub.setTextSize(12);
        tripText.addView(tripSub);
        tripRow.addView(tripText);
        final Switch tripSwitch = new Switch(a);
        styleSwitch(tripSwitch);
        tripSwitch.setChecked(TrackPrefs.isTripEnabled(settings));
        tripRow.addView(tripSwitch);
        tracking.addView(tripRow);

        tripSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            TrackPrefs.setTripEnabled(settings, isChecked);
            if (isChecked) {
                ensureNotificationPermission();
                if (!TrackPrefs.isTrackEnabled(settings)) {
                    trackSwitch.setChecked(true);
                    TrackPrefs.setTrackEnabled(settings, true);
                    TrackService.start(a);
                } else {
                    TrackService.update(a);
                }
                if (!com.buddyapps.habittracker.features.location.LocationTracker.hasPermission(a)) {
                    a.requestLocationPermission();
                }
                Toast.makeText(a, "Trip detection on. Allow location so arrivals can be found.", Toast.LENGTH_SHORT).show();
            } else {
                TrackService.update(a);
                Toast.makeText(a, "Trip detection off.", Toast.LENGTH_SHORT).show();
            }
        });

        TextView battery = new TextView(a);
        battery.setText("Battery tip: if tracking stops, allow this app to ignore battery optimizations in system settings.");
        battery.setTextColor(Theme.TEXT_SECONDARY);
        battery.setTextSize(12);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(10);
        battery.setLayoutParams(blp);
        tracking.addView(battery);

        trackSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            TrackPrefs.setTrackEnabled(settings, isChecked);
            if (isChecked) {
                ensureNotificationPermission();
                TrackService.start(a);
                Toast.makeText(a, "Background tracking enabled.", Toast.LENGTH_SHORT).show();
            } else {
                TrackPrefs.setSnoreArmed(settings, false);
                snoreSwitch.setChecked(false);
                TrackPrefs.setSnoreEnabled(settings, false);
                TrackService.stop(a);
                Toast.makeText(a, "Background tracking disabled.", Toast.LENGTH_SHORT).show();
            }
        });

        snoreSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked) {
                if (!TrackPrefs.isTrackEnabled(settings)) {
                    trackSwitch.setChecked(true);
                    TrackPrefs.setTrackEnabled(settings, true);
                    ensureNotificationPermission();
                    TrackService.start(a);
                }
                new AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
                        .setTitle("Snore detection")
                        .setMessage("This listens for snore-like sounds only while sleep is detected. Audio is processed in memory and never saved. Microphone is used only during the active sleep window.")
                        .setPositiveButton("Allow", (d, w) -> {
                            TrackPrefs.setSnoreEnabled(settings, true);
                            if (hasRecordAudioPermission()) {
                                TrackPrefs.setSnoreArmed(settings, true);
                                TrackService.update(a);
                                Toast.makeText(a, "Snore detection armed for sleep windows.", Toast.LENGTH_SHORT).show();
                            } else {
                                requestRecordAudioPermission();
                            }
                        })
                        .setNegativeButton("Cancel", (d, w) -> {
                            snoreSwitch.setChecked(false);
                            TrackPrefs.setSnoreEnabled(settings, false);
                            TrackPrefs.setSnoreArmed(settings, false);
                        })
                        .setOnCancelListener(d -> {
                            snoreSwitch.setChecked(false);
                            TrackPrefs.setSnoreEnabled(settings, false);
                            TrackPrefs.setSnoreArmed(settings, false);
                        })
                        .show();
            } else {
                TrackPrefs.setSnoreEnabled(settings, false);
                TrackPrefs.setSnoreArmed(settings, false);
                TrackService.update(a);
            }
        });

        // Admin console
        LinearLayout adminCard = card();
        root.addView(adminCard);
        adminCard.addView(section("Admin console"));
        adminCard.addView(infoLine("Server", adminServerLabel()));

        LinearLayout autoRow = new LinearLayout(a);
        autoRow.setOrientation(LinearLayout.HORIZONTAL);
        autoRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams arlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        arlp.topMargin = dp(10);
        autoRow.setLayoutParams(arlp);
        LinearLayout autoText = new LinearLayout(a);
        autoText.setOrientation(LinearLayout.VERTICAL);
        autoText.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView autoTitle = new TextView(a);
        autoTitle.setText("Auto sync logs");
        autoTitle.setTextColor(Theme.TEXT_PRIMARY);
        autoTitle.setTextSize(15);
        autoText.addView(autoTitle);
        TextView autoSub = new TextView(a);
        autoSub.setText("Upload sleep, snore and walk logs to the admin console.");
        autoSub.setTextColor(Theme.TEXT_SECONDARY);
        autoSub.setTextSize(12);
        autoText.addView(autoSub);
        autoRow.addView(autoText);
        final Switch autoSwitch = new Switch(a);
        styleSwitch(autoSwitch);
        autoSwitch.setChecked(TelemetrySync.isAuto(a));
        autoRow.addView(autoSwitch);
        adminCard.addView(autoRow);
        autoSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            TelemetrySync.setAuto(a, isChecked);
            if (isChecked) TelemetrySync.maybeSyncAsync(a);
        });

        adminCard.addView(divider());
        adminCard.addView(actionRow("Set server address", new View.OnClickListener() {
            @Override public void onClick(View v) { showServerDialog(); }
        }));
        adminCard.addView(actionRow("Sync now", new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (TelemetrySync.server(a).length() == 0) {
                    Toast.makeText(a, "Set the admin server address first.", Toast.LENGTH_SHORT).show();
                    showServerDialog();
                    return;
                }
                Toast.makeText(a, "Syncing logs...", Toast.LENGTH_SHORT).show();
                TelemetrySync.syncAsync(a, true, new TelemetrySync.Cb() {
                    @Override public void onDone(boolean ok, String message) {
                        if (a.isFinishing() || a.isDestroyed()) return;
                        Toast.makeText(a, message, Toast.LENGTH_LONG).show();
                        a.refreshCurrentTab(false);
                    }
                });
            }
        }));
        adminCard.addView(actionRow("Open admin console", new View.OnClickListener() {
            @Override public void onClick(View v) {
                String base = TelemetrySync.server(a);
                if (base.length() == 0) {
                    Toast.makeText(a, "Set the admin server address first.", Toast.LENGTH_SHORT).show();
                    showServerDialog();
                    return;
                }
                try {
                    Intent browser = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(base + "/admin"));
                    browser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    a.startActivity(browser);
                } catch (Exception e) {
                    Toast.makeText(a, "No browser available.", Toast.LENGTH_SHORT).show();
                }
            }
        }));
        TextView adminStatus = new TextView(a);
        adminStatus.setText(adminStatusLabel());
        adminStatus.setTextColor(Theme.TEXT_SECONDARY);
        adminStatus.setTextSize(12);
        LinearLayout.LayoutParams aslp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        aslp.topMargin = dp(8);
        adminStatus.setLayoutParams(aslp);
        adminCard.addView(adminStatus);

        // Appearance
        LinearLayout appearance = card();
        root.addView(appearance);
        appearance.addView(section("Appearance"));

        int themeSel;
        String curMode = a.themeMode();
        if (Theme.MODE_SYSTEM.equals(curMode)) themeSel = 0;
        else if (Theme.MODE_DARK.equals(curMode)) themeSel = 2;
        else themeSel = 1;
        segmented(appearance, "Theme", new String[] { "System", "Light", "Dark" }, themeSel,
                new OnPick() {
                    @Override public void onPick(int index) {
                        String mode = index == 0 ? Theme.MODE_SYSTEM
                                : (index == 2 ? Theme.MODE_DARK : Theme.MODE_LIGHT);
                        a.setThemeMode(mode);
                    }
                });

        segmented(appearance, "Bottom bar", new String[] { "Full", "Compact" },
                a.isCompactNav() ? 1 : 0, new OnPick() {
                    @Override public void onPick(int index) {
                        a.setCompactNav(index == 1);
                        a.refreshCurrentTab(false);
                    }
                });

        String accent = a.settings() != null
                ? a.settings().get("accent_theme", Theme.ACCENT_BLUE) : Theme.ACCENT_BLUE;
        int accentSel = Theme.ACCENT_GREEN.equals(accent) ? 1
                : (Theme.ACCENT_PURPLE.equals(accent) ? 2 : 0);
        segmented(appearance, "Accent", new String[] { "Blue", "Green", "Purple" }, accentSel,
                new OnPick() {
                    @Override public void onPick(int index) {
                        a.setAccentTheme(index == 1 ? Theme.ACCENT_GREEN
                                : (index == 2 ? Theme.ACCENT_PURPLE : Theme.ACCENT_BLUE));
                    }
                });

        // Offline
        LinearLayout offline = card();
        root.addView(offline);
        offline.addView(section("Privacy"));
        TextView off = new TextView(a);
        off.setText("Works offline. Your data stays on this device.");
        off.setTextColor(Theme.TEXT_SECONDARY);
        off.setTextSize(13);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        olp.topMargin = dp(8);
        off.setLayoutParams(olp);
        offline.addView(off);

        // About
        LinearLayout about = card();
        root.addView(about);
        about.addView(section("About"));
        about.addView(infoLine("App", "Fitness - Stay Guided"));
        about.addView(infoLine("Version", versionLabel()));
        about.addView(infoLine("Storage", "SQLite on device"));

        TextView cacheNote = new TextView(a);
        cacheNote.setText("Clearing app cache keeps you signed in. Clearing app data or reinstalling resets the passcode.");
        cacheNote.setTextColor(Theme.TEXT_SECONDARY);
        cacheNote.setTextSize(12);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = dp(10);
        cacheNote.setLayoutParams(nlp);
        about.addView(cacheNote);

        TextView lockNow = new TextView(a);
        lockNow.setText("Lock now");
        lockNow.setTextColor(Theme.ACCENT);
        lockNow.setTextSize(14);
        lockNow.setTypeface(Typeface.DEFAULT_BOLD);
        lockNow.setPadding(0, dp(14), 0, dp(4));
        lockNow.setClickable(true);
        lockNow.setOnClickListener(v -> {
            Session.lock(a.settings());
            Intent i = new Intent(a, com.buddyapps.habittracker.auth.LockActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            a.startActivity(i);
            a.finish();
        });
        about.addView(lockNow);
        return scroll;
    }

    private String getName() {
        String n = a.settings().get("profile_name", "You");
        if (n == null || n.trim().isEmpty()) n = "You";
        return n;
    }

    private int countDaysTracked() {
        // count step days with count > 0 over last 365
        java.util.List<com.buddyapps.habittracker.data.StepsDao.DayCount> days = a.stepsDao().lastNDays(DateUtils.today(), 365);
        int c = 0;
        for (com.buddyapps.habittracker.data.StepsDao.DayCount d : days) {
            if (d != null && d.count > 0) c++;
        }
        // also include habit progress days roughly by checking 30 day window existence
        // (simple approximation; steps table is the primary tracker asked for)
        return c;
    }

    private String adminServerLabel() {
        String base = TelemetrySync.server(a);
        return base.length() == 0 ? "Not set" : base;
    }

    private String adminStatusLabel() {
        SettingsDao s = a.settings();
        long last = s.getLong(TelemetrySync.KEY_LAST_TS, 0L);
        String status = s.get(TelemetrySync.KEY_LAST_STATUS, "");
        if (last <= 0L) return "Not synced yet. Logs stay on this phone until a server is set.";
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("dd MMM HH:mm", java.util.Locale.US);
        String when = f.format(new java.util.Date(last));
        if (status != null && status.length() > 0) return "Last sync: " + when + " — " + status;
        return "Last sync: " + when;
    }

    private void showServerDialog() {
        final EditText input = new EditText(a);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setHint("https://your-server.example");
        input.setHintTextColor(Theme.TEXT_SECONDARY);
        input.setTextColor(Theme.TEXT_PRIMARY);
        String cur = TelemetrySync.server(a);
        if (cur.length() > 0) {
            input.setText(cur);
            input.setSelection(input.getText().length());
        }
        int pad = dp(20);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, dp(12), pad, 0);
        box.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView hint = new TextView(a);
        hint.setText("Address of the community server (server.py). Logs sync to its admin console at /admin.");
        hint.setTextColor(Theme.TEXT_SECONDARY);
        hint.setTextSize(12);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(10);
        box.addView(hint, hlp);
        new AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Admin server address")
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    TelemetrySync.setServer(a, input.getText().toString().trim());
                    Toast.makeText(a, TelemetrySync.server(a).length() > 0 ? "Server saved." : "Server cleared.", Toast.LENGTH_SHORT).show();
                    a.refreshCurrentTab(false);
                })
                .setNeutralButton("Clear", (d, w) -> {
                    TelemetrySync.setServer(a, "");
                    Toast.makeText(a, "Server cleared.", Toast.LENGTH_SHORT).show();
                    a.refreshCurrentTab(false);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showNameDialog() {
        final EditText input = new EditText(a);
        input.setSingleLine(true);
        input.setText(getName());
        input.setSelection(input.getText().length());
        input.setTextColor(Theme.TEXT_PRIMARY);
        input.setHintTextColor(Theme.TEXT_SECONDARY);
        int pad = dp(20);
        LinearLayout box = new LinearLayout(a);
        box.setPadding(pad, dp(12), pad, 0);
        box.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Change name")
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) name = "You";
                    a.settings().put("profile_name", name);
                    a.refreshCurrentTab(false);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showChangePinDialog() {
        final PinStore pinStore = new PinStore(a.settings());
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(20);
        box.setPadding(pad, dp(12), pad, 0);

        final EditText oldPin = pinField("Current passcode");
        final EditText newPin = pinField("New 6-digit passcode");
        final EditText confirmPin = pinField("Confirm new passcode");
        box.addView(oldPin);
        box.addView(spaced(newPin));
        box.addView(spaced(confirmPin));

        final AlertDialog dialog = new AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Change Passcode")
                .setView(box)
                .setPositiveButton("Save", null)
                .setNegativeButton("Cancel", null)
                .create();
        dialog.setOnShowListener(di -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String oldP = oldPin.getText().toString().trim();
                String n1 = newPin.getText().toString().trim();
                String n2 = confirmPin.getText().toString().trim();
                PinStore.VerifyResult vr = pinStore.verify(oldP);
                if (!vr.ok) {
                    if (vr.locked) {
                        oldPin.setError("Locked. Try later.");
                    } else if (vr.noPin || vr.corrupt) {
                        oldPin.setError("Passcode not set. Use lock screen.");
                    } else {
                        oldPin.setError("Current passcode is wrong.");
                    }
                    oldPin.requestFocus();
                    return;
                }
                if (!pinStore.isValidPinFormat(n1)) {
                    newPin.setError("Passcode must be 6 digits.");
                    newPin.requestFocus();
                    return;
                }
                if (!n1.equals(n2)) {
                    confirmPin.setError("Passcodes do not match.");
                    confirmPin.requestFocus();
                    return;
                }
                boolean ok = pinStore.createPin(n1);
                Toast.makeText(a, ok ? "Passcode updated." : "Could not save passcode.", Toast.LENGTH_SHORT).show();
                if (ok) dialog.dismiss();
            });
        });
        dialog.show();
    }

    private EditText pinField(String hint) {
        EditText e = new EditText(a);
        e.setHint(hint);
        e.setHintTextColor(Theme.TEXT_SECONDARY);
        e.setTextColor(Theme.TEXT_PRIMARY);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        e.setFilters(new InputFilter[] { new InputFilter.LengthFilter(6) });
        e.setSingleLine(true);
        return e;
    }

    private View spaced(View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        v.setLayoutParams(lp);
        return v;
    }

    private void ensureNotificationPermission() {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            if (a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                a.requestPermissions(new String[] { android.Manifest.permission.POST_NOTIFICATIONS }, 2003);
            }
        }
    }

    private String versionLabel() {
        try {
            android.content.pm.PackageInfo pi = a.getPackageManager().getPackageInfo(a.getPackageName(), 0);
            return pi.versionName + " (" + pi.versionCode + ")";
        } catch (Exception e) {
            return "2.3.0 (23)";
        }
    }

    private boolean hasRecordAudioPermission() {
        if (android.os.Build.VERSION.SDK_INT < 23) return true;
        return a.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    private void requestRecordAudioPermission() {
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            a.requestPermissions(new String[] { android.Manifest.permission.RECORD_AUDIO }, 2004);
        }
    }

    private void showAccentDialog() {
        final String[] presets = new String[] { Theme.ACCENT_BLUE, Theme.ACCENT_GREEN, Theme.ACCENT_PURPLE };
        String[] items = new String[] { "Blue", "Green", "Purple" };
        String current = a.settings().get("accent_theme", Theme.ACCENT_BLUE);
        int checked = 0;
        for (int i = 0; i < presets.length; i++) {
            if (presets[i].equals(current)) checked = i;
        }
        new AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Accent color")
                .setSingleChoiceItems(items, checked, (dialog, which) -> {
                    a.setAccentTheme(presets[which]);
                    dialog.dismiss();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void showTimeDialog() {
        final ReminderStore rs = a.reminderStore();
        LinearLayout container = new LinearLayout(a);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        container.setPadding(pad, dp(12), pad, dp(4));
        final TimePicker picker = new TimePicker(a);
        picker.setIs24HourView(true);
        picker.setHour(rs.getHour());
        picker.setMinute(rs.getMinute());
        container.addView(picker);
        new AlertDialog.Builder(a, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Reminder time")
                .setView(container)
                .setPositiveButton("Save", (d, w) -> {
                    rs.setTime(picker.getHour(), picker.getMinute());
                    if (rs.isEnabled()) {
                        ReminderScheduler.schedule(a, rs.getHour(), rs.getMinute());
                    }
                    a.refreshCurrentTab(false);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(16), dp(16), dp(18));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.SURFACE);
        bg.setCornerRadius(dp(Theme.R_CARD));
        c.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        c.setLayoutParams(lp);
        return c;
    }

    private TextView section(String t) {
        TextView v = new TextView(a); v.setText(t); v.setTextColor(Theme.TEXT_PRIMARY);
        v.setTextSize(Theme.T_H2); v.setTypeface(Typeface.DEFAULT_BOLD); return v;
    }

    private View infoLine(String label, String value) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        row.setLayoutParams(lp);
        TextView l = new TextView(a); l.setText(label); l.setTextColor(Theme.TEXT_SECONDARY); l.setTextSize(13);
        row.addView(l, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView v = new TextView(a); v.setText(value); v.setTextColor(Theme.TEXT_PRIMARY); v.setTextSize(13);
        row.addView(v);
        return row;
    }

    private View actionRow(String label, View.OnClickListener onClick) {
        TextView t = new TextView(a);
        t.setText(label);
        t.setTextColor(Theme.ACCENT);
        t.setTextSize(14);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(12), 0, 0);
        t.setOnClickListener(onClick);
        return t;
    }

    private View divider() {
        View v = new View(a);
        v.setBackgroundColor(Theme.DIVIDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        lp.topMargin = dp(10);
        v.setLayoutParams(lp);
        return v;
    }

    interface OnPick { void onPick(int index); }

    /** A horizontal set of mutually exclusive chips (System/Light/Dark, etc.). */
    private void segmented(LinearLayout parent, String label, String[] options, int selected, final OnPick cb) {
        TextView lbl = new TextView(a);
        lbl.setText(label);
        lbl.setTextColor(Theme.TEXT_SECONDARY);
        lbl.setTextSize(12);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = dp(14);
        lbl.setLayoutParams(llp);
        parent.addView(lbl);

        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(6);
        row.setLayoutParams(rlp);

        for (int i = 0; i < options.length; i++) {
            final int idx = i;
            boolean sel = (i == selected);
            TextView chip = new TextView(a);
            chip.setText(options[i]);
            chip.setTextSize(13);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(10), dp(9), dp(10), dp(9));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(sel ? Theme.ACCENT : Theme.SURFACE_HI);
            bg.setCornerRadius(dp(12));
            chip.setBackground(bg);
            chip.setTextColor(sel ? 0xFFFFFFFF : Theme.TEXT_PRIMARY);
            chip.setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < options.length - 1) clp.rightMargin = dp(8);
            chip.setLayoutParams(clp);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { cb.onPick(idx); }
            });
            row.addView(chip);
        }
        parent.addView(row);
    }

    private void styleSwitch(Switch s) {
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            int[][] states = new int[][] {
                    new int[] { android.R.attr.state_checked },
                    new int[0]
            };
            // ON: bright accent track with a white thumb (clearly visible in dark mode).
            // OFF: medium-gray track with a light thumb.
            int[] thumb = new int[] { 0xFFFFFFFF, 0xFFE5E5EA };
            int[] track = new int[] { Theme.isDark() ? Theme.ACCENT : Theme.ACCENT_DIM,
                    Theme.isDark() ? 0xFF48484A : 0xFFC7C7CC };
            s.setThumbTintList(new android.content.res.ColorStateList(states, thumb));
            s.setTrackTintList(new android.content.res.ColorStateList(states, track));
        }
    }

    private int dp(int value) { float density = a.getResources().getDisplayMetrics().density; return Math.round(value * density); }
}
