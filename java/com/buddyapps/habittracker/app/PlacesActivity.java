package com.buddyapps.habittracker.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.buddyapps.habittracker.auth.LockActivity;
import com.buddyapps.habittracker.core.DateUtils;
import com.buddyapps.habittracker.core.Db;
import com.buddyapps.habittracker.core.Session;
import com.buddyapps.habittracker.core.Emoji;
import com.buddyapps.habittracker.core.Avatar;
import com.buddyapps.habittracker.core.CrashLog;
import com.buddyapps.habittracker.core.Theme;
import com.buddyapps.habittracker.data.LocationDao;
import com.buddyapps.habittracker.data.Migrator;
import com.buddyapps.habittracker.data.SettingsDao;
import com.buddyapps.habittracker.features.location.LocationTracker;
import com.buddyapps.habittracker.features.track.HomeDetector;
import com.buddyapps.habittracker.features.track.TripDetector;
import com.buddyapps.habittracker.features.weather.Weather;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Full-page Places: every visited place with what you were doing there,
 * filter chips + search, an inline detail editor, maps/home actions, and the
 * optional community section (same-destination people, requests you accept,
 * chat only with accepted contacts). Place names only — coordinates are
 * never shown or shared with the community.
 */
public class PlacesActivity extends Activity {
    /** Opens straight into the full-screen Channels page. */
    public static final String EXTRA_CHANNELS = "channels_only";
    private static final String EXTRA_JOIN_SERVER = "join_server";
    private static final String EXTRA_JOIN_CHANNEL = "join_channel";
    private static final String EXTRA_JOIN_CODE = "join_code";

    private boolean channelsOnly = false;
    private LinearLayout channelsEntryBox;

    private SettingsDao settings;
    private LocationDao locationDao;
    private ScrollView scrollView;

    private int mode = 0; // 0 today, 1 yesterday, 2 last7, 3 all, 4 custom day
    private String customDay = null;
    private String query = "";
    private final TextView[] chips = new TextView[4];
    private LinearLayout listBox;
    private TextView emptyView;
    private DayNavView dayNav;

    private LinearLayout detailCard;
    private TextView detailName;
    private TextView detailWhen;
    private EditText detailReason;
    private TextView detailHomeBtn;
    private LocationDao.Sample selected = null;

    private LinearLayout communityBox;
    private LinearLayout hostBox;
    private android.net.nsd.NsdManager nsdManager;
    private android.net.nsd.NsdManager.DiscoveryListener discoveryListener;
    private WifiManager.MulticastLock multicastLock;
    private java.util.ArrayList<org.json.JSONObject> discEntries;
    private LinearLayout discList;
    private TextView nowView;
    private TextView weatherView;
    private LinearLayout suggestCard;
    private final Handler tickerHandler = new Handler();
    private boolean tickerRunning = false;
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (!tickerRunning) return;
            updateNow();
            tickerHandler.postDelayed(this, 20000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLog.install(this);
        Db db = Db.get(this);
        Migrator.run(this, db);
        settings = new SettingsDao(db);
        String themeMode = settings.get("theme_mode", null);
        if (themeMode == null) themeMode = settings.getBool("light_mode", true) ? Theme.MODE_LIGHT : Theme.MODE_DARK;
        Theme.applyThemeMode(this, themeMode);
        Theme.applyAccent(settings.get("accent_theme", Theme.ACCENT_BLUE));
        locationDao = new LocationDao(db);
        channelsOnly = getIntent().getBooleanExtra(EXTRA_CHANNELS, false);
        if (!Session.isUnlocked(settings)) {
            goToLock();
            return;
        }
        View ui = buildUi();
        setContentView(ui);
        applyWindowInsets(ui);
    }

    @Override
    protected void onStart() {
        super.onStart();
        SettingsDao s = new SettingsDao(Db.get(this));
        Session.onForeground(s);
        if (!Session.isUnlocked(s)) {
            goToLock();
            return;
        }
        try { if (locationDao != null) HomeDetector.runIfDue(this, s, locationDao); } catch (Exception ignored) { }
        setContentView(buildUi());
    }

    @Override
    protected void onResume() {
        super.onResume();
        Session.onResumed();
        if (!channelsOnly) renderChannelsEntry();
        tickerRunning = true;
        tickerHandler.removeCallbacks(ticker);
        tickerHandler.post(ticker);
    }

    @Override
    protected void onPause() {
        stopDiscovery();
        Session.onPaused(settings);
        tickerRunning = false;
        tickerHandler.removeCallbacks(ticker);
        super.onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Background timing is handled by onPause counting (internal navigation is not backgrounding).
    }

    /** Adds the status bar's height to the page, so titles sit below the clock. */
    private void applyWindowInsets(View root) {
        if (root == null) return;
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets insets) {
                int top = insets.getSystemWindowInsetTop();
                v.setPadding(0, top, 0, 0);
                return insets;
            }
        });
    }

    private void goToLock() {
        Intent i = new Intent(this, LockActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        finish();
    }

    private View buildUi() {
        if (channelsOnly) return buildChannelsUi();
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Theme.BG);

        scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        scrollView.setVerticalScrollBarEnabled(false);
        root.addView(scrollView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        content.setPadding(pad, dp(16), pad, dp(32));
        scrollView.addView(content);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = dp(4);
        header.setLayoutParams(hlp);

        GlassBackButton back = new GlassBackButton(this);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        header.addView(back);

        TextView title = new TextView(this);
        title.setText("Places");
        title.setTextColor(Theme.TEXT_PRIMARY);
        title.setTextSize(26f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLetterSpacing(-0.02f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(12);
        header.addView(title, tlp);
        content.addView(header);

        TextView sub = new TextView(this);
        sub.setText("Where you've been, and what you were doing there.");
        sub.setTextColor(Theme.TEXT_SECONDARY);
        sub.setTextSize(12.5f);
        LinearLayout.LayoutParams sublp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sublp.bottomMargin = dp(10);
        sub.setLayoutParams(sublp);
        content.addView(sub);

        // Channels sits right under the title so it's one tap away from full screen.
        channelsEntryBox = new LinearLayout(this);
        channelsEntryBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams celp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        celp.bottomMargin = dp(10);
        channelsEntryBox.setLayoutParams(celp);
        content.addView(channelsEntryBox);

        buildNowCard(content);
        buildSuggestCard(content);
        buildDetailCard(content);
        buildFilters(content);

        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(listBox);

        emptyView = new TextView(this);
        emptyView.setTextColor(Theme.TEXT_SECONDARY);
        emptyView.setTextSize(Theme.T_CAPTION);
        emptyView.setPadding(0, dp(16), 0, dp(16));
        content.addView(emptyView);

        renderList();
        renderChannelsEntry();
        return root;
    }

    /** One compact row that opens the full-screen Channels page. */
    private void renderChannelsEntry() {
        if (channelsEntryBox == null) return;
        channelsEntryBox.removeAllViews();
        String chName = settings.get("comm_channel_name", "");
        String chCode = settings.get("comm_channel_code", "");
        String sub;
        if (commOnline()) {
            sub = "Signed in"
                    + (chName != null && chName.length() > 0 ? " · " + chName + (chCode != null && chCode.length() > 0 ? " (" + chCode + ")" : "") : "")
                    + ". Tap to open.";
        } else {
            sub = "Join a place channel and chat.";
        }
        LinearLayout row = personRow("Channels", sub);
        final TextView open = actionPill("Open", true, 0.3f);
        open.setLayoutParams(new LinearLayout.LayoutParams(dp(84), ViewGroup.LayoutParams.WRAP_CONTENT));
        open.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openChannels(); }
        });
        row.addView(open);
        rowCardTap(row, new View.OnClickListener() {
            @Override public void onClick(View v) { openChannels(); }
        });
        channelsEntryBox.addView(row);
    }

    private void openChannels() {
        Intent i = new Intent(this, PlacesActivity.class);
        i.putExtra(EXTRA_CHANNELS, true);
        startActivity(i);
    }

    /** Full-screen Channels page with the app's floating pill navigation. */
    private View buildChannelsUi() {
        String joinServer = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_JOIN_SERVER);
        String joinChannel = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_JOIN_CHANNEL);
        String joinCode = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_JOIN_CODE);
        final boolean joinMode = channelsOnly && joinServer != null && joinServer.length() > 0;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Theme.BG);

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        root.addView(sv, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(14), dp(16), dp(36));
        sv.addView(content);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        GlassBackButton back = new GlassBackButton(this);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        header.addView(back);
        TextView title = new TextView(this);
        title.setText(joinMode ? "Join channel" : "Channels");
        title.setTextColor(Theme.TEXT_PRIMARY);
        title.setTextSize(26f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLetterSpacing(-0.02f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(10);
        header.addView(title, tlp);
        content.addView(header);

        TextView sub = bodyText(joinMode
                ? "One step to join this place channel."
                : "Place channels near you. Names only, never coordinates.");
        sub.setTextSize(12f);
        content.addView(sub);

        communityBox = new LinearLayout(this);
        communityBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(communityBox);

        ensureHosting();
        if (joinMode) {
            renderJoinScreen(joinServer, joinChannel == null ? "" : joinChannel, joinCode == null ? "" : joinCode);
        } else {
            refreshSession();
            renderCommunity();
        }

        return root;
    }


    private void buildNowCard(LinearLayout content) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(14), dp(11), dp(14), dp(11));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.SURFACE);
        bg.setCornerRadius(dp(Theme.R_CARD));
        card.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        card.setLayoutParams(lp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams colp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        colp.rightMargin = dp(10);
        col.setLayoutParams(colp);
        TextView nowLabel = new TextView(this);
        nowLabel.setText("NOW");
        nowLabel.setTextColor(Theme.TEXT_TERTIARY);
        nowLabel.setTextSize(10f);
        nowLabel.setLetterSpacing(0.08f);
        nowLabel.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(nowLabel);
        nowView = new TextView(this);
        nowView.setTextColor(Theme.TEXT_PRIMARY);
        nowView.setTextSize(15f);
        nowView.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams nvlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nvlp.topMargin = dp(2);
        nowView.setLayoutParams(nvlp);
        col.addView(nowView);
        weatherView = new TextView(this);
        weatherView.setTextColor(Theme.TEXT_SECONDARY);
        weatherView.setTextSize(12f);
        LinearLayout.LayoutParams wvlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wvlp.topMargin = dp(3);
        weatherView.setLayoutParams(wvlp);
        weatherView.setVisibility(View.GONE);
        col.addView(weatherView);
        card.addView(col);

        TextView updateBtn = actionPill("Update", true, 0f);
        updateBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(92), ViewGroup.LayoutParams.WRAP_CONTENT));
        updateBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!LocationTracker.hasPermission(PlacesActivity.this)) {
                    requestPermissions(new String[] {
                            android.Manifest.permission.ACCESS_COARSE_LOCATION,
                            android.Manifest.permission.ACCESS_FINE_LOCATION
                    }, 2002);
                    Toast.makeText(PlacesActivity.this, "Allow location, then tap Update again.", Toast.LENGTH_SHORT).show();
                    return;
                }
                updateLocationNow();
            }
        });
        card.addView(updateBtn);
        content.addView(card);
        updateNow();
        updateWeather();
    }

    /** Shows the cached weather at once, then refreshes it for the latest place. */
    private void updateWeather() {
        if (weatherView == null) return;
        final SettingsDao st = settings;
        Weather.Now w = Weather.cached(st);
        if (w != null) {
            weatherView.setText(Weather.cardLine(w));
            weatherView.setVisibility(View.VISIBLE);
        }
        LocationDao.Sample latest = locationDao.latest();
        if (latest == null) return;
        Weather.refresh(this, latest.lat, latest.lon, new Runnable() {
            @Override public void run() {
                Weather.Now nw = Weather.cached(st);
                if (nw != null && weatherView != null) {
                    weatherView.setText(Weather.cardLine(nw));
                    weatherView.setVisibility(View.VISIBLE);
                }
            }
        });
    }

    private void updateLocationNow() {
        nowView.setText("Finding you\u2026");
        new LocationTracker(this, locationDao).fetchOneFix(new LocationTracker.Callback() {
            @Override public void onResult(String status, LocationDao.Sample sample, long newLocationId) {
                updateNow();
                updateWeather();
                renderList();
                if (LocationTracker.STATUS_TIMEOUT.equals(status)) {
                    Toast.makeText(PlacesActivity.this, "Location timeout. Try again.", Toast.LENGTH_SHORT).show();
                } else if (LocationTracker.STATUS_OK.equals(status) && newLocationId > 0 && sample != null && !isHome(sample)) {
                    showDetail(sample);
                }
            }
        });
    }

    private void updateNow() {
        if (nowView == null) return;
        try {
            LocationDao.Sample latest = locationDao.latest();
            if (latest == null) {
                nowView.setText("No location yet \u2014 tap Update.");
                return;
            }
            String text = placeLabel(latest) + " \u00B7 updated " + FormatUtils.timeHM(latest.ts);
            long stillSince = settings.getLong("trip_still_ts", 0L);
            if (stillSince > 0 && System.currentTimeMillis() - stillSince < 6L * 60L * 60L * 1000L) {
                text += " \u00B7 resting since " + FormatUtils.timeHM(stillSince);
            }
            nowView.setText(text);
        } catch (Exception ignored) { }
    }

    private void buildSuggestCard(LinearLayout content) {
        suggestCard = new LinearLayout(this);
        suggestCard.setOrientation(LinearLayout.VERTICAL);
        suggestCard.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.blend(Theme.SURFACE, Theme.ACCENT, 0.12f));
        bg.setCornerRadius(dp(Theme.R_CARD));
        suggestCard.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        suggestCard.setLayoutParams(lp);

        final TextView title = new TextView(this);
        title.setTextColor(Theme.TEXT_PRIMARY);
        title.setTextSize(15f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        suggestCard.addView(title);

        final TextView body = new TextView(this);
        body.setTextColor(Theme.TEXT_SECONDARY);
        body.setTextSize(12.5f);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(2);
        body.setLayoutParams(blp);
        suggestCard.addView(body);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brlp.topMargin = dp(10);
        btnRow.setLayoutParams(brlp);

        TextView markBtn = actionPill("Mark as home", true, 1f);
        markBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                double lat = HomeDetector.suggestionLat(settings);
                double lon = HomeDetector.suggestionLon(settings);
                TripDetector.setHome(settings, lat, lon);
                settings.put(HomeDetector.KEY_SUGGEST_NAME, "");
                try {
                    for (LocationDao.Sample sm : locationDao.lastN(50)) {
                        float[] d = new float[1];
                        android.location.Location.distanceBetween(lat, lon, sm.lat, sm.lon, d);
                        if (d[0] <= TripDetector.HOME_RADIUS_M) {
                            locationDao.updateReason(sm.id, "Home", false);
                            break;
                        }
                    }
                } catch (Exception ignored) { }
                Toast.makeText(PlacesActivity.this, "Marked as home.", Toast.LENGTH_SHORT).show();
                suggestCard.setVisibility(View.GONE);
                renderList();
                updateNow();
            }
        });
        btnRow.addView(markBtn);

        TextView notBtn = actionPill("Not home", false, 1f);
        notBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                HomeDetector.dismissSuggestion(settings);
                suggestCard.setVisibility(View.GONE);
            }
        });
        btnRow.addView(notBtn);
        suggestCard.addView(btnRow);

        String suggName = HomeDetector.suggestionName(settings);
        if (suggName == null || suggName.length() == 0) {
            suggestCard.setVisibility(View.GONE);
        } else {
            title.setText(suggName + " looks like home");
            body.setText("You spend most nights there. Mark it as home, or tell us it's not home and we won't ask again for a while.");
            suggestCard.setVisibility(View.VISIBLE);
        }
        content.addView(suggestCard);
    }

    private void buildDetailCard(LinearLayout content) {
        detailCard = new LinearLayout(this);
        detailCard.setOrientation(LinearLayout.VERTICAL);
        detailCard.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.SURFACE);
        bg.setCornerRadius(dp(Theme.R_CARD));
        detailCard.setBackground(bg);
        detailCard.setVisibility(View.GONE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(14);
        detailCard.setLayoutParams(lp);

        detailName = new TextView(this);
        detailName.setTextColor(Theme.TEXT_PRIMARY);
        detailName.setTextSize(20f);
        detailName.setTypeface(Typeface.DEFAULT_BOLD);
        detailName.setLetterSpacing(-0.01f);
        detailCard.addView(detailName);

        detailWhen = new TextView(this);
        detailWhen.setTextColor(Theme.TEXT_SECONDARY);
        detailWhen.setTextSize(12f);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wlp.topMargin = dp(2);
        detailWhen.setLayoutParams(wlp);
        detailCard.addView(detailWhen);

        detailReason = new EditText(this);
        detailReason.setHint("What were you doing here?");
        detailReason.setHintTextColor(Theme.TEXT_TERTIARY);
        detailReason.setTextColor(Theme.TEXT_PRIMARY);
        detailReason.setMinLines(2);
        detailReason.setTextSize(15f);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(6);
        detailReason.setLayoutParams(rlp);
        detailCard.addView(detailReason);
        detailReason.setBackground(pillBg());
        detailReason.setTypeface(Emoji.typeface(this));
        detailReason.setPadding(dp(14), dp(10), dp(14), dp(10));

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams brlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        brlp.topMargin = dp(10);
        btnRow.setLayoutParams(brlp);

        TextView saveBtn = actionPill("Save", true, 1f);
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (selected == null) return;
                String reason = detailReason.getText() == null ? "" : detailReason.getText().toString().trim();
                boolean home = isHome(selected);
                locationDao.updateReason(selected.id, home && reason.length() == 0 ? "Home" : reason, false);
                Toast.makeText(PlacesActivity.this, "Saved.", Toast.LENGTH_SHORT).show();
                com.buddyapps.habittracker.features.weather.Weather.adviceToast(PlacesActivity.this, reason);
                renderList();
                renderCommunityPeopleOnly();
            }
        });
        btnRow.addView(saveBtn);

        TextView mapsBtn = actionPill("Open in maps", false, 1f);
        mapsBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (selected == null) return;
                try {
                    String label = placeLabel(selected);
                    String uri = "geo:" + selected.lat + "," + selected.lon + "?q=" + Uri.encode(label);
                    Intent map = new Intent(Intent.ACTION_VIEW, Uri.parse(uri));
                    map.setPackage("com.google.android.apps.maps");
                    try { startActivity(map); }
                    catch (Exception e1) {
                        map.setPackage(null);
                        startActivity(map);
                    }
                } catch (Exception e) {
                    Toast.makeText(PlacesActivity.this, "No maps app found.", Toast.LENGTH_SHORT).show();
                }
            }
        });
        btnRow.addView(mapsBtn);

        detailHomeBtn = actionPill("Mark as home", false, 1f);
        detailHomeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (selected == null) return;
                TripDetector.setHome(settings, selected.lat, selected.lon);
                locationDao.updateReason(selected.id, "Home", false);
                Toast.makeText(PlacesActivity.this, "Marked as home.", Toast.LENGTH_SHORT).show();
                renderList();
                showDetail(selected);
            }
        });
        btnRow.addView(detailHomeBtn);
        detailCard.addView(btnRow);

        TextView detailHint = new TextView(this);
        detailHint.setText("Tap a place below to edit it. Long-press also opens it here.");
        detailHint.setTextColor(Theme.TEXT_TERTIARY);
        detailHint.setTextSize(11f);
        LinearLayout.LayoutParams dhlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dhlp.topMargin = dp(8);
        detailHint.setLayoutParams(dhlp);
        detailCard.addView(detailHint);

        content.addView(detailCard);
    }

    /** Translucent frosted fill with a hairline border, like the floating nav. */
    private GradientDrawable glassDrawable(int radius, boolean tinted) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(tinted ? Theme.blend(Theme.GLASS, Theme.ACCENT, 0.18f) : Theme.GLASS);
        bg.setCornerRadius(dp(radius));
        bg.setStroke(1, Theme.isDark() ? 0x33FFFFFF : 0x22000000);
        return bg;
    }

    private TextView actionPill(String label, boolean primary, float weight) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setGravity(Gravity.CENTER);
        b.setTextSize(13f);
        b.setSingleLine(true);
        b.setPadding(dp(8), dp(9), dp(8), dp(9));
        GradientDrawable bg = primary ? glassDrawable(13, true) : glassDrawable(13, false);
        b.setBackground(bg);
        b.setTextColor(primary ? Theme.readable(Theme.ACCENT) : Theme.TEXT_PRIMARY);
        b.setTypeface(primary ? Typeface.DEFAULT_BOLD : Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
        lp.leftMargin = dp(4);
        lp.rightMargin = dp(4);
        b.setLayoutParams(lp);
        return b;
    }

    private void buildFilters(LinearLayout content) {
        String[] labels = new String[] { "Today", "Yesterday", "Last 7 days", "All" };
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView chip = new TextView(this);
            chip.setText(labels[i]);
            chip.setTextSize(12f);
            chip.setGravity(Gravity.CENTER);
            chip.setSingleLine(true);
            chip.setPadding(dp(4), dp(7), dp(4), dp(7));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) clp.leftMargin = dp(6);
            chip.setLayoutParams(clp);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    mode = idx;
                    renderList();
                }
            });
            chips[i] = chip;
            chipRow.addView(chip);
        }
        content.addView(chipRow);

        final EditText search = new EditText(this);
        search.setHint("Search places\u2026");
        search.setSingleLine(true);
        search.setTextSize(14f);
        search.setTextColor(Theme.TEXT_PRIMARY);
        search.setHintTextColor(Theme.TEXT_TERTIARY);
        LinearLayout.LayoutParams selp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        selp.topMargin = dp(10);
        search.setLayoutParams(selp);
        search.setBackground(pillBg());
        search.setTypeface(Emoji.typeface(this));
        search.setPadding(dp(16), dp(10), dp(16), dp(10));
        search.setText(query);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) {
                query = s == null ? "" : s.toString();
                renderList();
            }
        });
        content.addView(search);

        dayNav = new DayNavView(this);
        LinearLayout.LayoutParams dnlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dnlp.topMargin = dp(8);
        dnlp.bottomMargin = dp(6);
        dayNav.setLayoutParams(dnlp);
        dayNav.setOnDayChanged(new DayNavView.OnDayChanged() {
            @Override public void onDay(String day) {
                mode = 4;
                customDay = day;
                renderList();
            }
        });
        content.addView(dayNav);
    }

    private void renderList() {
        if (listBox == null || emptyView == null) return;
        for (int i = 0; i < chips.length; i++) {
            if (chips[i] == null) continue;
            GradientDrawable bg = new GradientDrawable();
            boolean sel = mode == i;
            bg.setColor(sel ? Theme.ACCENT : Theme.SURFACE_HI);
            bg.setCornerRadius(dp(12));
            chips[i].setBackground(bg);
            chips[i].setTextColor(sel ? 0xFFFFFFFF : Theme.TEXT_PRIMARY);
            chips[i].setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }

        String today = DateUtils.today();
        List<LocationDao.Sample> samples;
        boolean grouped = false;
        switch (mode) {
            case 1:
                samples = loadPlacesForDay(DateUtils.addDays(today, -1));
                break;
            case 2:
                samples = locationDao.since(System.currentTimeMillis() - 7L * 24L * 60L * 60L * 1000L, 500);
                grouped = true;
                break;
            case 3:
                samples = locationDao.since(1L, 500);
                grouped = true;
                break;
            case 4:
                samples = loadPlacesForDay(customDay != null ? customDay : dayNav.getDay());
                break;
            default:
                samples = loadPlacesForDay(today);
                break;
        }

        String q = query == null ? "" : query.trim().toLowerCase(Locale.getDefault());
        ArrayList<LocationDao.Sample> shown = new ArrayList<LocationDao.Sample>();
        for (LocationDao.Sample s : samples) {
            if (q.length() == 0) {
                shown.add(s);
            } else {
                String hay = (placeLabel(s) + " " + (s.reason == null ? "" : s.reason)).toLowerCase(Locale.getDefault());
                if (hay.contains(q)) shown.add(s);
            }
        }

        listBox.removeAllViews();
        if (shown.isEmpty()) {
            emptyView.setVisibility(View.VISIBLE);
            if (q.length() > 0) {
                emptyView.setText("No places match \u201C" + query + "\u201D.");
            } else if (mode == 3) {
                emptyView.setText("No places recorded yet. Tap Update on Home to save where you are, or ride somewhere with trip detection on.");
            } else if (mode == 2) {
                emptyView.setText("No places in the last 7 days.");
            } else if (mode == 1) {
                emptyView.setText("No places recorded yesterday.");
            } else {
                emptyView.setText("No places recorded on this day.");
            }
            return;
        }
        emptyView.setVisibility(View.GONE);

        String lastDay = null;
        java.text.SimpleDateFormat dayFmt = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US);

        if (grouped) {
            for (int i = 0; i < shown.size(); i++) {
                final LocationDao.Sample s = shown.get(i);
                String dayKey = dayFmt.format(new java.util.Date(s.ts));
                if (!dayKey.equals(lastDay)) {
                    lastDay = dayKey;
                    listBox.addView(dayHeader(FormatUtils.shortDate(dayKey), i == 0));
                }
                listBox.addView(placeCard(s, FormatUtils.timeHM(s.ts) + "  \u00B7  " + FormatUtils.shortDate(dayKey), 6, false));
            }
            return;
        }

        // One compact row per place: repeated visits to the same place fold underneath.
        java.util.LinkedHashMap<String, ArrayList<LocationDao.Sample>> byPlace =
                new java.util.LinkedHashMap<String, ArrayList<LocationDao.Sample>>();
        for (LocationDao.Sample s : shown) {
            String key = placeLabel(s).toLowerCase(Locale.getDefault());
            ArrayList<LocationDao.Sample> list = byPlace.get(key);
            if (list == null) {
                list = new ArrayList<LocationDao.Sample>();
                byPlace.put(key, list);
            }
            list.add(s);
        }

        int rowIndex = 0;
        for (java.util.Map.Entry<String, ArrayList<LocationDao.Sample>> entry : byPlace.entrySet()) {
            final ArrayList<LocationDao.Sample> visits = entry.getValue();
            final LocationDao.Sample latest = visits.get(0);
            int count = visits.size();
            String whenText;
            if (count == 1) {
                whenText = FormatUtils.timeHM(latest.ts);
            } else {
                String first = FormatUtils.timeHM(visits.get(visits.size() - 1).ts);
                String last = FormatUtils.timeHM(latest.ts);
                whenText = count + " visits  \u00B7  " + first + " \u2013 " + last;
            }
            LinearLayout card = placeCard(latest, whenText, rowIndex == 0 ? 10 : 6, true);
            if (count > 1) {
                TextView hint = new TextView(this);
                hint.setText("Tap to see each visit");
                hint.setTextColor(Theme.TEXT_TERTIARY);
                hint.setTextSize(11f);
                hint.setPadding(0, dp(6), 0, 0);
                card.addView(hint);

                final LinearLayout visitsBox = new LinearLayout(this);
                visitsBox.setOrientation(LinearLayout.VERTICAL);
                visitsBox.setVisibility(View.GONE);
                for (int k = 0; k < visits.size(); k++) {
                    final LocationDao.Sample v = visits.get(k);
                    TextView line = new TextView(this);
                    String r = v.reason == null ? "" : v.reason.trim();
                    line.setText(FormatUtils.timeHM(v.ts) + (r.length() > 0 ? "  \u00B7  " + r : ""));
                    line.setTextColor(Theme.TEXT_SECONDARY);
                    line.setTextSize(12f);
                    line.setPadding(0, dp(7), 0, 7);
                    line.setClickable(true);
                    line.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View view) { showDetail(v); }
                    });
                    visitsBox.addView(line);
                }
                card.addView(visitsBox);
                card.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        visitsBox.setVisibility(visitsBox.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
                    }
                });
            } else {
                card.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { showDetail(latest); }
                });
            }
            listBox.addView(card);
            rowIndex++;
        }
    }

    private TextView dayHeader(String label, boolean first) {
        TextView head = new TextView(this);
        head.setText(label);
        head.setTextColor(Theme.TEXT_SECONDARY);
        head.setTextSize(12f);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.topMargin = dp(first ? 10 : 16);
        hlp.bottomMargin = dp(2);
        head.setLayoutParams(hlp);
        return head;
    }

    /** One place row: name, when, reason. The caller adds its own tap behaviour. */
    private LinearLayout placeCard(LocationDao.Sample s, String whenText, int topMargin, boolean selectable) {
        LinearLayout rowCard = new LinearLayout(this);
        rowCard.setOrientation(LinearLayout.VERTICAL);
        rowCard.setPadding(dp(14), dp(10), dp(14), dp(10));
        GradientDrawable rbg = new GradientDrawable();
        boolean isSel = selectable && selected != null && selected.id == s.id;
        rbg.setColor(isSel ? Theme.blend(Theme.SURFACE, Theme.ACCENT, 0.14f) : Theme.SURFACE);
        rbg.setCornerRadius(dp(16));
        rowCard.setBackground(rbg);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(topMargin);
        rowCard.setLayoutParams(rlp);
        rowCard.setClickable(true);

        TextView name = new TextView(this);
        name.setText(placeLabel(s));
        name.setTextColor(Theme.TEXT_PRIMARY);
        name.setTextSize(15f);
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        setSingle(name);
        rowCard.addView(name);

        TextView when = new TextView(this);
        when.setText(whenText);
        when.setTextColor(Theme.TEXT_SECONDARY);
        when.setTextSize(12f);
        rowCard.addView(when);

        if (s.reason != null && s.reason.trim().length() > 0) {
            TextView reason = new TextView(this);
            reason.setText(s.reason.trim());
            reason.setTextColor(Theme.TEXT_PRIMARY);
            reason.setTextSize(13f);
            LinearLayout.LayoutParams relp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            relp.topMargin = dp(3);
            reason.setLayoutParams(relp);
            rowCard.addView(reason);
        } else if (s.reasonPending && selectable) {
            TextView reason = new TextView(this);
            reason.setText("Tap to add what you were doing here");
            reason.setTextColor(Theme.readable(Theme.ACCENT));
            reason.setTextSize(12f);
            LinearLayout.LayoutParams relp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            relp.topMargin = dp(3);
            reason.setLayoutParams(relp);
            rowCard.addView(reason);
        }
        return rowCard;
    }

    private void showDetail(LocationDao.Sample s) {
        selected = s;
        detailCard.setVisibility(View.VISIBLE);
        detailName.setText(placeLabel(s));
        detailWhen.setText(FormatUtils.dateTime(s.ts) + (isHome(s) ? " \u00B7 Home" : ""));
        detailReason.setText(s.reason == null ? "" : s.reason);
        detailHomeBtn.setText(isHome(s) ? "Home" : "Mark as home");
        renderList();
        if (scrollView != null) scrollView.smoothScrollTo(0, 0);
    }

    private void setSingle(TextView v) {
        v.setSingleLine(true);
        v.setMaxLines(1);
    }

    private boolean isHome(LocationDao.Sample s) {
        try { return s != null && TripDetector.isHome(settings, s.lat, s.lon); } catch (Exception e) { return false; }
    }

    private String placeLabel(LocationDao.Sample s) {
        if (s == null) return "Unknown place";
        boolean home = isHome(s);
        if (s.placeName != null && s.placeName.trim().length() > 0) {
            return home ? s.placeName.trim() + " \u00B7 Home" : s.placeName.trim();
        }
        if (home) return "Home";
        if (s.placePending) return "Finding place name...";
        return "Saved location";
    }

    // --- community ---

    private String commServer() { return settings.get("comm_server", ""); }
    private String commToken() { return settings.get("comm_token", ""); }
    private long commChannelId() {
        try { return Long.parseLong(settings.get("comm_channel_id", "0")); } catch (Exception e) { return 0L; }
    }

    private static String slugOf(String name) {
        if (name == null) return "";
        return name.trim().replaceAll("\\s+", " ").toLowerCase(java.util.Locale.US);
    }

    /** My primary real place: home first, then most-visited, then latest. Raw recorded name only. */
    private String primaryPlaceName() {
        try {
            List<LocationDao.Sample> samples = locationDao.lastN(200);
            String latestNamed = "";
            String homeNamed = "";
            java.util.Map<String, Integer> counts = new java.util.HashMap<String, Integer>();
            java.util.Map<String, String> display = new java.util.HashMap<String, String>();
            for (LocationDao.Sample sm : samples) {
                if (sm.placeName == null || sm.placeName.trim().length() == 0) continue;
                String clean = sm.placeName.trim();
                String slug = slugOf(clean);
                if (latestNamed.length() == 0) latestNamed = clean;
                if (isHome(sm) && homeNamed.length() == 0) homeNamed = clean;
                Integer c = counts.get(slug);
                counts.put(slug, c == null ? 1 : c + 1);
                if (!display.containsKey(slug)) display.put(slug, clean);
            }
            if (homeNamed.length() > 0) return homeNamed;
            String best = "";
            int bestCount = 0;
            for (java.util.Map.Entry<String, Integer> e : counts.entrySet()) {
                if (e.getValue() > bestCount) { bestCount = e.getValue(); best = display.get(e.getKey()); }
            }
            if (best != null && best.length() > 0) return best;
            return latestNamed;
        } catch (Exception e) {
            return "";
        }
    }

    /** Create (once) the channel for my primary location. Server dedupes by slug — never recreated. */
    private void ensureMyChannel() {
        if (!commOnline()) return;
        final String name = primaryPlaceName();
        if (name == null || name.trim().length() == 0) return;
        final String slug = slugOf(name);
        String storedKey = settings.get("comm_channel_key", "");
        if (slug.equals(storedKey) && commChannelId() > 0) return;
        CommunityClient.ensureChannel(commServer(), commToken(), name, new CommunityClient.Cb() {
            @Override public void onDone(boolean ok, String message, JSONObject data) {
                if (!ok || data == null) return;
                JSONObject ch = data.optJSONObject("channel");
                if (ch == null) return;
                long id = ch.optLong("id", 0);
                String chName = ch.optString("name", name);
                String chSlug = ch.optString("slug", slug);
                if (id <= 0) return;
                settings.put("comm_channel_id", String.valueOf(id));
                settings.put("comm_channel_key", chSlug);
                settings.put("comm_channel_name", chName);
                settings.put("comm_channel_code", ch.optString("code", ""));
                if (data.optBoolean("created", false)) {
                    Toast.makeText(PlacesActivity.this, "Channel created for " + chName + ".", Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(PlacesActivity.this, "Joined " + chName + " channel.", Toast.LENGTH_SHORT).show();
                }
                renderCommunityPeopleOnly();
            }
        });
    }
    private boolean commOnline() { return commServer() != null && commServer().trim().length() > 0 && commToken() != null && commToken().length() > 0; }

    private void renderCommunity() {
        if (!channelsOnly || communityBox == null) { renderChannelsEntry(); return; }
        communityBox.removeAllViews();
        communityBox.addView(sectionCardTitle("Channels"));

        if (!commOnline()) {
            // My own location channel preview (real recorded place, creator = me).
            String myPlace = primaryPlaceName();
            LinearLayout myChannelCard = new LinearLayout(this);
            myChannelCard.setOrientation(LinearLayout.VERTICAL);
            myChannelCard.setPadding(dp(14), dp(10), dp(14), dp(12));
            GradientDrawable mcBg = new GradientDrawable();
            mcBg.setColor(Theme.SURFACE);
            mcBg.setCornerRadius(dp(Theme.R_CARD));
            myChannelCard.setBackground(mcBg);
            LinearLayout.LayoutParams mcLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mcLp.topMargin = dp(6);
            mcLp.bottomMargin = dp(10);
            myChannelCard.setLayoutParams(mcLp);
            TextView mcTitle = new TextView(this);
            mcTitle.setText("Your place channel");
            mcTitle.setTextColor(Theme.TEXT_PRIMARY);
            mcTitle.setTextSize(16f);
            mcTitle.setTypeface(Typeface.DEFAULT_BOLD);
            myChannelCard.addView(mcTitle);
            TextView mcSub = bodyText(myPlace.length() > 0 ? myPlace : "Shows after you visit a place.");
            myChannelCard.addView(mcSub);
            communityBox.addView(myChannelCard);

            communityBox.addView(bodyText("Pick a place channel to join."));

            final LinearLayout commList = new LinearLayout(this);
            commList.setOrientation(LinearLayout.VERTICAL);
            communityBox.addView(commList);

            loadCommunities(commList);
            return;
        }

        String myName = settings.get("comm_name", "");
        String channelName = settings.get("comm_channel_name", "");
        String channelCode = settings.get("comm_channel_code", "");

        // iOS-style profile header card
        LinearLayout profileCard = new LinearLayout(this);
        profileCard.setOrientation(LinearLayout.VERTICAL);
        profileCard.setPadding(dp(16), dp(16), dp(16), dp(16));
        GradientDrawable pcBg = new GradientDrawable();
        pcBg.setColor(Theme.SURFACE);
        pcBg.setCornerRadius(dp(Theme.R_CARD));
        profileCard.setBackground(pcBg);
        LinearLayout.LayoutParams pcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pcLp.topMargin = dp(8);
        profileCard.setLayoutParams(pcLp);

        LinearLayout profileRow = new LinearLayout(this);
        profileRow.setOrientation(LinearLayout.HORIZONTAL);
        profileRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView avatar = new TextView(this);
        avatar.setText("CH");
        avatar.setTextSize(18f);
        avatar.setTextSize(28f);
        avatar.setGravity(Gravity.CENTER);
        avatar.setTextColor(0xFFFFFFFF);
        GradientDrawable avBg = new GradientDrawable();
        avBg.setShape(GradientDrawable.OVAL);
        avBg.setColor(0xFF0A84FF);
        avatar.setBackground(avBg);
        LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(dp(64), dp(64));
        avLp.rightMargin = dp(12);
        profileRow.addView(avatar, avLp);

        LinearLayout profileInfo = new LinearLayout(this);
        profileInfo.setOrientation(LinearLayout.VERTICAL);
        TextView chNameTv = new TextView(this);
        chNameTv.setText(channelName != null && channelName.length() > 0 ? channelName : "My channel");
        chNameTv.setTextColor(Theme.TEXT_PRIMARY);
        chNameTv.setTextSize(20f);
        chNameTv.setTypeface(Typeface.DEFAULT_BOLD);
        profileInfo.addView(chNameTv);
        TextView signedTv = new TextView(this);
        signedTv.setText("Signed in as " + myName + (channelCode != null && channelCode.length() > 0 ? " \u00B7 #" + channelCode : ""));
        signedTv.setTextColor(Theme.TEXT_SECONDARY);
        signedTv.setTextSize(13f);
        profileInfo.addView(signedTv);
        TextView statusTv = new TextView(this);
        statusTv.setText("Place channel \u00B7 names only");
        statusTv.setTextColor(Theme.TEXT_TERTIARY);
        statusTv.setTextSize(12f);
        profileInfo.addView(statusTv);
        profileRow.addView(profileInfo, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        profileCard.addView(profileRow);
        communityBox.addView(profileCard);

        // Make sure a channel exists for this user's current/main location.
        ensureMyChannel();
        if (commChannelId() > 0) {
            final long openId = commChannelId();
            final String openName = settings.get("comm_channel_name", "Channel");
            TextView openChat = bigButton("Open " + openName + " chat");
            openChat.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Intent ci = new Intent(PlacesActivity.this, ChatActivity.class);
                    ci.putExtra("server", commServer());
                    ci.putExtra("token", commToken());
                    ci.putExtra("channel_id", openId);
                    ci.putExtra("channel_name", openName);
                    startActivity(ci);
                }
            });
            communityBox.addView(openChat);
        }
        final String myPlaceNow = primaryPlaceName();
        if ((channelName == null || channelName.length() == 0) && myPlaceNow != null && myPlaceNow.length() > 0) {
            TextView makeCh = bigButton("Create channel for " + myPlaceNow);
            makeCh.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    ensureMyChannel();
                    Toast.makeText(PlacesActivity.this, "Creating your location channel\u2026", Toast.LENGTH_SHORT).show();
                    renderCommunityPeopleOnly();
                }
            });
            communityBox.addView(makeCh);
        }

        TextView shareBtn = bigButton("Share latest place");
        shareBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                LocationDao.Sample latest = locationDao.latest();
                if (latest == null) {
                    Toast.makeText(PlacesActivity.this, "No place saved yet. Tap Update on Home first.", Toast.LENGTH_LONG).show();
                    return;
                }
                String place = placeLabel(latest);
                String reason = latest.reason == null ? "" : latest.reason.trim();
                boolean myHome = isHome(latest);
                CommunityClient.publish(commServer(), commToken(), place, reason, myHome && settings.getBool("comm_share_home", true), commChannelId(), new CommunityClient.Cb() {
                    @Override public void onDone(boolean ok, String message, JSONObject data) {
                        if (ok) {
                            JSONArray found = CommunityClient.arr(data, "matches");
                            if (found.length() > 0) {
                                JSONObject fm = found.optJSONObject(0);
                                String fname = fm != null ? fm.optString("with_name", "Someone") : "Someone";
                                String fplace = fm != null ? fm.optString("place", "") : "";
                                com.buddyapps.habittracker.core.Notifier.notifyMatch(PlacesActivity.this, fname, fplace);
                                Toast.makeText(PlacesActivity.this, "Matched with " + fname + " at " + fplace + " at the same time. See New matches below.", Toast.LENGTH_LONG).show();
                            } else {
                                Toast.makeText(PlacesActivity.this, "Destination shared.", Toast.LENGTH_LONG).show();
                            }
                            renderCommunityPeopleOnly();
                        } else {
                            Toast.makeText(PlacesActivity.this, message, Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        });
        communityBox.addView(shareBtn);

        TextView refreshBtn = smallButton("Refresh");
        refreshBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                renderCommunityPeopleOnly();
                Toast.makeText(PlacesActivity.this, "Refreshing\u2026", Toast.LENGTH_SHORT).show();
            }
        });
        communityBox.addView(refreshBtn);

        communityBox.addView(sectionCardTitle("Channel settings"));
        LinearLayout chCard = new LinearLayout(this);
        chCard.setOrientation(LinearLayout.VERTICAL);
        chCard.setPadding(dp(14), dp(4), dp(14), dp(4));
        GradientDrawable chBg = new GradientDrawable();
        chBg.setColor(Theme.SURFACE_HI);
        chBg.setCornerRadius(dp(20));
        chCard.setBackground(chBg);
        LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        chLp.topMargin = dp(6);
        chCard.setLayoutParams(chLp);
        String chNameNow = settings.get("comm_channel_name", "");
        String chCodeNow = settings.get("comm_channel_code", "");
        TextView chInfo = new TextView(this);
        chInfo.setText((chNameNow != null && chNameNow.length() > 0
                ? chNameNow + (chCodeNow != null && chCodeNow.length() > 0 ? " (" + chCodeNow + ")" : "")
                : "Your main place channel"));
        chInfo.setTextColor(Theme.TEXT_SECONDARY);
        chInfo.setTextSize(13f);
        chInfo.setPadding(0, dp(10), 0, dp(10));
        chCard.addView(chInfo);
        View div1 = new View(this);
        div1.setBackgroundColor(Theme.DIVIDER);
        chCard.addView(div1, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        chCard.addView(settingSwitchRow("Share my visits", "Share new places you visit.", "comm_auto_share", true));
        View div2 = new View(this);
        div2.setBackgroundColor(Theme.DIVIDER);
        chCard.addView(div2, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        chCard.addView(settingSwitchRow("Share home place", "Share when you mark a place as home.", "comm_share_home", true));
        communityBox.addView(chCard);

        TextView leaveBtn = new TextView(this);
        leaveBtn.setText("Leave channel");
        leaveBtn.setTextColor(0xFFFF3B30);
        leaveBtn.setTextSize(15f);
        leaveBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        leaveBtn.setGravity(Gravity.CENTER);
        leaveBtn.setPadding(0, dp(14), 0, dp(14));
        GradientDrawable leaveBg = new GradientDrawable();
        leaveBg.setColor(Theme.SURFACE);
        leaveBg.setCornerRadius(dp(14));
        leaveBtn.setBackground(leaveBg);
        leaveBtn.setClickable(true);
        LinearLayout.LayoutParams lbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lbLp.topMargin = dp(10);
        leaveBtn.setLayoutParams(lbLp);
        leaveBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                settings.put("comm_token", "");
                settings.put("comm_my_id", "0");
                settings.put("comm_channel_id", "0");
                settings.put("comm_channel_key", "");
                settings.put("comm_channel_name", "");
                settings.put("comm_channel_code", "");
                Toast.makeText(PlacesActivity.this, "Left channel.", Toast.LENGTH_SHORT).show();
                renderCommunity();
            }
        });
        communityBox.addView(leaveBtn);

        LinearLayout channelsBox = new LinearLayout(this);
        channelsBox.setTag("comm_mychannels");
        channelsBox.setOrientation(LinearLayout.VERTICAL);
        communityBox.addView(channelsBox);

        LinearLayout matchesBox = new LinearLayout(this);
        matchesBox.setTag("comm_matches");
        matchesBox.setOrientation(LinearLayout.VERTICAL);
        communityBox.addView(matchesBox);

        LinearLayout peopleBox = new LinearLayout(this);
        peopleBox.setTag("comm_people");
        peopleBox.setOrientation(LinearLayout.VERTICAL);
        communityBox.addView(peopleBox);

        LinearLayout requestsBox = new LinearLayout(this);
        requestsBox.setTag("comm_requests");
        requestsBox.setOrientation(LinearLayout.VERTICAL);
        communityBox.addView(requestsBox);

        LinearLayout contactsBox = new LinearLayout(this);
        contactsBox.setTag("comm_contacts");
        contactsBox.setOrientation(LinearLayout.VERTICAL);
        communityBox.addView(contactsBox);


        renderCommunityPeopleOnly();
    }

    /** Re-issues the saved account's sign-in on this phone, no password prompt. */
    private void refreshSession() {
        if (isJoinScreen()) return;
        final String server = commServer();
        final String name = settings.get("comm_name", "");
        if (server == null || server.length() == 0 || name == null || name.length() == 0) return;
        CommunityClient.claimSession(server, name, new CommunityClient.Cb() {
            @Override public void onDone(boolean ok, String message, JSONObject data) {
                if (!ok || data == null) return;
                String token = data.optString("token", "");
                if (token.length() == 0) return;
                settings.put("comm_token", token);
                settings.put("comm_my_id", String.valueOf(data.optLong("user_id", 0)));
                renderCommunity();
            }
        });
    }

    /** The app hosts its own channels: start the server quietly, no switch to press. */
    private void ensureHosting() {
        if (!channelsOnly || HostService.isRunning()) return;
        HostService.start(this);
    }

    private boolean isJoinScreen() {
        String js = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_JOIN_SERVER);
        return channelsOnly && js != null && js.length() > 0;
    }

    private void renderJoinScreen(final String server, final String channel, final String code) {
        if (communityBox == null) return;
        communityBox.removeAllViews();

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.SURFACE);
        bg.setCornerRadius(dp(Theme.R_CARD));
        card.setBackground(bg);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(10);
        card.setLayoutParams(clp);

        String label = (channel == null ? "" : channel.trim());
        if (code != null && code.trim().length() > 0) label += " (" + code.trim() + ")";
        if (label.length() == 0) label = "Channel";
        TextView chTitle = new TextView(this);
        chTitle.setText(label);
        chTitle.setTextColor(Theme.TEXT_PRIMARY);
        chTitle.setTextSize(18f);
        chTitle.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(chTitle);

        TextView hint = bodyText("Pick a name and password to join.");
        card.addView(hint);

        String savedName = settings.get("comm_name", "");
        if (savedName.length() == 0) savedName = settings.get("comm_display_name", "");
        final EditText nameField = field(savedName, "Display name");
        final EditText passField = field("", "Password (4+ chars)");
        passField.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        card.addView(nameField);
        card.addView(passField);

        final TextView joinBtn = bigButton("Join");
        final boolean[] joining = new boolean[] { false };
        joinBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (joining[0]) return;
                String serverUse = server;
                final String name = nameField.getText() == null ? "" : nameField.getText().toString().trim();
                final String pass = passField.getText() == null ? "" : passField.getText().toString();
                if (name.length() == 0 || pass.length() < 4) {
                    Toast.makeText(PlacesActivity.this, "Enter a name and a password (4+ characters).", Toast.LENGTH_LONG).show();
                    return;
                }
                if (serverUse == null || serverUse.length() == 0) {
                    Toast.makeText(PlacesActivity.this, "This channel is not available.", Toast.LENGTH_LONG).show();
                    return;
                }
                if (serverUse.startsWith("http://127.0.0.1:") || serverUse.startsWith("http://localhost:")) {
                    serverUse = "http://127.0.0.1:" + HostService.activePort();
                }
                joining[0] = true;
                joinBtn.setEnabled(false);
                final String server2 = serverUse;
                Toast.makeText(PlacesActivity.this, "Connecting\u2026", Toast.LENGTH_SHORT).show();
                final boolean[] nameTaken = new boolean[] { false };
                CommunityClient.register(server2, name, pass, new CommunityClient.Cb() {
                    @Override public void onDone(boolean ok, String message, JSONObject data) {
                        nameTaken[0] = data != null && data.optBoolean("exists", false);
                        if (ok || nameTaken[0]) {
                            CommunityClient.login(server2, name, pass, new CommunityClient.Cb() {
                                @Override public void onDone(boolean ok2, String m2, JSONObject d2) {
                                    if (!ok2 && nameTaken[0]) {
                                        joining[0] = false;
                                        joinBtn.setEnabled(true);
                                        Toast.makeText(PlacesActivity.this,
                                                "\"" + name + "\" is taken. Pick another name.",
                                                Toast.LENGTH_LONG).show();
                                        return;
                                    }
                                    if (!ok2 || d2 == null || d2.optString("token", "").length() == 0) {
                                        joining[0] = false;
                                        joinBtn.setEnabled(true);
                                    }
                                    finishLogin(server2, name, channel, ok2, m2, d2);
                                }
                            });
                        } else {
                            joining[0] = false;
                            joinBtn.setEnabled(true);
                            Toast.makeText(PlacesActivity.this, message, Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
        });
        card.addView(joinBtn);
        communityBox.addView(card);
    }


    private void startDiscovery() {
        try {
            if (discoveryListener != null) return;
            if (nsdManager == null) {
                nsdManager = (NsdManager) getSystemService(NSD_SERVICE);
                if (nsdManager == null) return;
            }
            try {
                WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
                if (wm != null && multicastLock == null) {
                    multicastLock = wm.createMulticastLock("fitness-discover");
                    multicastLock.setReferenceCounted(true);
                }
                if (multicastLock != null && !multicastLock.isHeld()) multicastLock.acquire();
            } catch (Exception ignored) { }
            discoveryListener = new NsdManager.DiscoveryListener() {
                @Override public void onDiscoveryStarted(String type) { }
                @Override public void onServiceFound(final NsdServiceInfo service) {
                    try {
                        nsdManager.resolveService(service, new NsdManager.ResolveListener() {
                            @Override public void onResolveFailed(NsdServiceInfo s, int e) { }
                            @Override public void onServiceResolved(final NsdServiceInfo resolved) {
                                tickerHandler.post(new Runnable() {
                                    @Override public void run() {
                                        try {
                                            if (resolved.getHost() == null || discEntries == null || discList == null) return;
                                            final String addr = CommunityClient.base("http://" + resolved.getHost().getHostAddress() + ":" + resolved.getPort());
                                            for (org.json.JSONObject have : discEntries) {
                                                if (addr.equals(CommunityClient.base(have.optString("address", "")))) return;
                                            }
                                            org.json.JSONObject e = new org.json.JSONObject();
                                            e.put("name", resolved.getServiceName());
                                            e.put("address", addr);
                                            e.put("places", "");
                                            discEntries.add(e);
                                            renderCommEntries(discList, discEntries);
                                        } catch (Exception ignored) { }
                                    }
                                });
                            }
                        });
                    } catch (Exception ignored) { }
                }
                @Override public void onServiceLost(NsdServiceInfo s) { }
                @Override public void onDiscoveryStopped(String type) { }
                @Override public void onStartDiscoveryFailed(String type, int e) { stopDiscovery(); }
                @Override public void onStopDiscoveryFailed(String type, int e) { }
            };
            nsdManager.discoverServices("_fitness._tcp.", NsdManager.PROTOCOL_DNS_SD, discoveryListener);
        } catch (Exception ignored) { }
    }

    private void stopDiscovery() {
        try {
            if (nsdManager != null && discoveryListener != null) nsdManager.stopServiceDiscovery(discoveryListener);
        } catch (Exception ignored) { }
        discoveryListener = null;
        try {
            if (multicastLock != null && multicastLock.isHeld()) multicastLock.release();
        } catch (Exception ignored) { }
    }

    private void loadCommunities(final LinearLayout list) {
        final ArrayList<JSONObject> entries = new ArrayList<JSONObject>();

        // Always make this phone's own channel server available, so there is
        // something to join even when no other phone is on the Wi-Fi.
        try {
            JSONObject local = new JSONObject();
            local.put("name", "This phone");
            local.put("address", "http://127.0.0.1:" + (HostService.isRunning() ? HostService.activePort() : HostService.PORT));
            local.put("places", "");
            entries.add(local);
        } catch (Exception ignored) { }

        String saved = commServer();
        if (saved != null && saved.trim().length() > 0) {
            JSONObject e = new JSONObject();
            try {
                e.put("name", "Saved channel");
                e.put("address", saved);
                e.put("places", "");
                entries.add(e);
            } catch (Exception ignored) { }
        }
        renderCommEntries(list, entries);
        discEntries = entries;
        discList = list;
        startDiscovery();

        final String main = CommunityClient.MAIN_SERVER_URL;
        if (main != null && main.trim().length() > 0) {
            CommunityClient.directory(main, new CommunityClient.Cb() {
                @Override public void onDone(boolean ok, String message, JSONObject data) {
                    if (!ok || data == null) return;
                    JSONArray arr = CommunityClient.arr(data, "communities");
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject e = arr.optJSONObject(i);
                        if (e == null) continue;
                        String addr = CommunityClient.base(e.optString("address", ""));
                        boolean dup = false;
                        for (JSONObject have : entries) {
                            if (addr.equals(CommunityClient.base(have.optString("address", "")))) { dup = true; break; }
                        }
                        if (!dup && addr.length() > 0) entries.add(e);
                    }
                    renderCommEntries(list, entries);
                }
            });
        }
    }

    private void renderCommEntries(LinearLayout list, List<JSONObject> entries) {
        list.removeAllViews();
        java.util.Set<String> myPlaces = new java.util.HashSet<String>();
        try {
            for (LocationDao.Sample sm : locationDao.lastN(100)) {
                if (sm.placeName != null && sm.placeName.trim().length() > 0) {
                    myPlaces.add(sm.placeName.trim().toLowerCase(Locale.getDefault()));
                }
                String label = placeLabel(sm);
                if (label != null && label.length() > 0) myPlaces.add(label.toLowerCase(Locale.getDefault()));
            }
        } catch (Exception ignored) { }

        if (entries.isEmpty()) {
            list.addView(bodyText("No channels found. Turn on hosting to show this phone."));
            return;
        }

        for (JSONObject e : entries) {
            final String name = e.optString("name", "Channel");
            final String code = e.optString("code", "");
            final String displayName = code != null && code.length() > 0 ? name + " (" + code + ")" : name;
            final String address = CommunityClient.base(e.optString("address", ""));
            String placesStr = e.optString("places", "");
            String matched = "";
            if (placesStr != null && placesStr.length() > 0) {
                ArrayList<String> hits = new ArrayList<String>();
                for (String part : placesStr.split(",")) {
                    String t = part.trim();
                    if (t.length() > 0 && myPlaces.contains(t.toLowerCase(Locale.getDefault()))) hits.add(t);
                }
                if (!hits.isEmpty()) {
                    StringBuilder sb = new StringBuilder();
                    for (int k = 0; k < hits.size(); k++) {
                        if (k > 0) sb.append(", ");
                        sb.append(hits.get(k));
                    }
                    matched = "Matches your places: " + sb.toString();
                }
            }
            String sub = matched.length() > 0 ? matched : "Join a place channel and chat.";
            int members = e.optInt("members", 0);
            if (members > 0) sub += " \u00B7 " + members + (members == 1 ? " member" : " members");
            final boolean eligible = placesStr == null || placesStr.trim().length() == 0 || matched.length() > 0;
            LinearLayout row = personRow(displayName, sub);
            final TextView joinPill = actionPill(eligible ? "Join" : "Visit first", eligible, 0.35f);
            joinPill.setLayoutParams(new LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.WRAP_CONTENT));
            joinPill.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (!eligible) {
                        Toast.makeText(PlacesActivity.this, "Visit this place first to join.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    Intent i = new Intent(PlacesActivity.this, PlacesActivity.class);
                    i.putExtra(EXTRA_CHANNELS, true);
                    i.putExtra(EXTRA_JOIN_SERVER, address);
                    i.putExtra(EXTRA_JOIN_CHANNEL, name);
                    i.putExtra(EXTRA_JOIN_CODE, code == null ? "" : code);
                    startActivity(i);
                }
            });
            row.addView(joinPill);
            rowCardTap(row, new View.OnClickListener() {
                @Override public void onClick(View v) { joinPill.performClick(); }
            });
            list.addView(row);
        }
    }

    private void finishLogin(String server, String name, String channelName, boolean ok, String message, JSONObject data) {
        if (!ok || data == null) {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            return;
        }
        String token = data.optString("token", "");
        long id = data.optLong("user_id", 0);
        if (token.length() == 0) {
            Toast.makeText(this, "Server did not return a login token.", Toast.LENGTH_LONG).show();
            return;
        }
        settings.put("comm_server", CommunityClient.base(server));
        settings.put("comm_token", token);
        settings.put("comm_my_id", String.valueOf(id));
        settings.put("comm_name", name);
        settings.put("comm_display_name", name);
        settings.put("comm_channel_name", channelName == null ? "" : channelName);
        Toast.makeText(this, "Connected as " + name + ".", Toast.LENGTH_SHORT).show();
        finish();
    }

    private void renderCommunityPeopleOnly() {
        if (!channelsOnly || communityBox == null) { renderChannelsEntry(); return; }
        if (!commOnline()) {
            renderCommunity();
            return;
        }
        LinearLayout peopleBox = (LinearLayout) communityBox.findViewWithTag("comm_people");
        LinearLayout requestsBox = (LinearLayout) communityBox.findViewWithTag("comm_requests");
        LinearLayout contactsBox = (LinearLayout) communityBox.findViewWithTag("comm_contacts");
        final LinearLayout matchesBox = (LinearLayout) communityBox.findViewWithTag("comm_matches");
        final LinearLayout channelsBox = (LinearLayout) communityBox.findViewWithTag("comm_mychannels");
        if (peopleBox == null) {
            renderCommunity();
            return;
        }

        ensureMyChannel();

        if (channelsBox != null) {
            channelsBox.removeAllViews();
            CommunityClient.myChannels(commServer(), commToken(), new CommunityClient.Cb() {
                @Override public void onDone(boolean ok, String message, JSONObject data) {
                    if (!ok || data == null) return;
                    JSONArray arr = CommunityClient.arr(data, "channels");
                    if (arr.length() == 0) return;
                    channelsBox.addView(sectionCardTitle("Your channels"));
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject ch = arr.optJSONObject(i);
                        if (ch == null) continue;
                        final long cid = ch.optLong("id", 0);
                        final String cname = ch.optString("name", "Channel");
                        final String cslug = ch.optString("slug", slugOf(cname));
                        int members = ch.optInt("members", 0);
                        boolean active = cid == commChannelId() && cid > 0;
                        String ccode = ch.optString("code", "");
                        LinearLayout row = personRow(ccode.length() > 0 ? cname + " (" + ccode + ")" : cname, members + (members == 1 ? " member" : " members") + (active ? " \u00B7 active" : ""));
                        TextView chatPill = actionPill("Chat", true, 0.35f);
                        chatPill.setLayoutParams(new LinearLayout.LayoutParams(dp(62), ViewGroup.LayoutParams.WRAP_CONTENT));
                        chatPill.setOnClickListener(new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                Intent ci = new Intent(PlacesActivity.this, ChatActivity.class);
                                ci.putExtra("server", commServer());
                                ci.putExtra("token", commToken());
                                ci.putExtra("channel_id", cid);
                                ci.putExtra("channel_name", cname);
                                startActivity(ci);
                            }
                        });
                        row.addView(chatPill);
                        rowCardTap(row, new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                settings.put("comm_channel_id", String.valueOf(cid));
                                settings.put("comm_channel_key", cslug);
                                settings.put("comm_channel_name", cname);
                                renderCommunityPeopleOnly();
                            }
                        });
                        channelsBox.addView(row);
                    }
                }
            });
        }

        LocationDao.Sample latest = locationDao.latest();
        String place = latest == null ? "" : placeLabel(latest);
        peopleBox.removeAllViews();
        String chTitleName = settings.get("comm_channel_name", "");
        String chTitleCode = settings.get("comm_channel_code", "");
        peopleBox.addView(sectionCardTitle(chTitleName != null && chTitleName.length() > 0 ? "Members · " + chTitleName + (chTitleCode != null && chTitleCode.length() > 0 ? " (" + chTitleCode + ")" : "") : "Members"));
        requestsBox.removeAllViews();
        requestsBox.addView(sectionCardTitle("Requests for you"));
        contactsBox.removeAllViews();
        contactsBox.addView(sectionCardTitle("Messages (tap a contact to open chat)"));
        TextView hint = bodyText("Incoming and outgoing messages appear in the chat bubble screen.");
        hint.setPadding(0,0,0,dp(6));
        contactsBox.addView(hint);

        if (matchesBox != null) {
            matchesBox.removeAllViews();
            CommunityClient.matches(commServer(), commToken(), new CommunityClient.Cb() {
                @Override public void onDone(boolean ok, String message, JSONObject data) {
                    if (!ok || data == null) return;
                    JSONArray arr = CommunityClient.arr(data, "matches");
                    if (arr.length() == 0) return;
                    matchesBox.addView(sectionCardTitle("New matches \u2014 same place, same time"));
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject m = arr.optJSONObject(i);
                        if (m == null) continue;
                        final long mid = m.optLong("id", 0);
                        final long withId = m.optLong("with_id", 0);
                        final String withName = m.optString("with_name", "Someone");
                        final String mPlace = m.optString("place", "");
                        com.buddyapps.habittracker.core.Notifier.notifyMatch(PlacesActivity.this, withName, mPlace);
                        LinearLayout row = personRow(withName, "You were both at " + mPlace + " at the same time");
                        TextView connect = actionPill("Connect", true, 0.4f);
                        connect.setOnClickListener(new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                CommunityClient.sendRequest(commServer(), commToken(), withId, new CommunityClient.Cb() {
                                    @Override public void onDone(boolean ok2, String m2, JSONObject d2) {
                                        CommunityClient.ackMatch(commServer(), commToken(), mid, null);
                                        Toast.makeText(PlacesActivity.this, ok2 ? "Request sent to " + withName + "." : m2, Toast.LENGTH_LONG).show();
                                        renderCommunityPeopleOnly();
                                    }
                                });
                            }
                        });
                        TextView dismiss = actionPill("Dismiss", false, 0.4f);
                        dismiss.setOnClickListener(new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                CommunityClient.ackMatch(commServer(), commToken(), mid, new CommunityClient.Cb() {
                                    @Override public void onDone(boolean ok2, String m2, JSONObject d2) {
                                        renderCommunityPeopleOnly();
                                    }
                                });
                            }
                        });
                        row.addView(connect);
                        row.addView(dismiss);
                        matchesBox.addView(row);
                    }
                }
            });
        }

        if (place.length() == 0) {
            peopleBox.addView(bodyText("Save a place first (Home \u2192 Places \u2192 Update), then people who've been there will show here."));
        } else {
            final boolean myHomeLatest = latest != null && isHome(latest);
            peopleBox.addView(bodyText("Members who\u2019ve been to " + place + ". Tap Share above so other members can find you too."));
            CommunityClient.people(commServer(), commToken(), place, commChannelId(), new CommunityClient.Cb() {
                @Override public void onDone(boolean ok, String message, JSONObject data) {
                    if (!ok) {
                        peopleBox.addView(bodyText(message));
                        return;
                    }
                    JSONArray arr = CommunityClient.arr(data, "people");
                    if (arr.length() == 0) {
                        peopleBox.addView(bodyText("No one else has shared this destination yet."));
                        return;
                    }
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject p = arr.optJSONObject(i);
                        if (p == null) continue;
                        final long pid = p.optLong("id", 0);
                        String pname = p.optString("name", "Someone");
                        String preason = p.optString("reason", "");
                        int sharedCount = p.optInt("shared_count", 0);
                        boolean theirHome = p.optBoolean("is_home", false);
                        String sub = preason;
                        if (sharedCount > 0) {
                            sub = (sub.length() > 0 ? sub + " \u00B7 " : "") + "You and " + pname + " have been to " + sharedCount + (sharedCount == 1 ? " same place" : " same places");
                        }
                        if (theirHome && myHomeLatest) {
                            sub = (sub.length() > 0 ? sub + " \u00B7 " : "") + "Home for both of you";
                        }
                        if (p.optBoolean("same_time", false)) {
                            sub = (sub.length() > 0 ? sub + " \u00B7 " : "") + "Here at the same time";
                        }
                        LinearLayout row = personRow(pname, sub);
                        TextView btn = actionPill("Connect", false, 0.4f);
                        btn.setLayoutParams(new LinearLayout.LayoutParams(dp(92), ViewGroup.LayoutParams.WRAP_CONTENT));
                        btn.setOnClickListener(new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                CommunityClient.sendRequest(commServer(), commToken(), pid, new CommunityClient.Cb() {
                                    @Override public void onDone(boolean ok2, String m2, JSONObject d2) {
                                        Toast.makeText(PlacesActivity.this, ok2 ? "Request sent. They decide if you chat." : m2, Toast.LENGTH_LONG).show();
                                    }
                                });
                            }
                        });
                        row.addView(btn);
                        peopleBox.addView(row);
                    }
                }
            });
        }

        CommunityClient.myRequests(commServer(), commToken(), new CommunityClient.Cb() {
            @Override public void onDone(boolean ok, String message, JSONObject data) {
                if (!ok) {
                    requestsBox.addView(bodyText(message));
                    return;
                }
                JSONArray arr = CommunityClient.arr(data, "requests");
                if (arr.length() == 0) {
                    requestsBox.addView(bodyText("No pending requests."));
                    return;
                }
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject r = arr.optJSONObject(i);
                    if (r == null) continue;
                    final long rid = r.optLong("id", 0);
                    String from = r.optString("from_name", "Someone");
                    LinearLayout row = personRow(from, "Wants to connect with you");
                    TextView accept = actionPill("Accept", true, 0.4f);
                    accept.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            CommunityClient.respond(commServer(), commToken(), rid, true, new CommunityClient.Cb() {
                                @Override public void onDone(boolean ok2, String m2, JSONObject d2) {
                                    Toast.makeText(PlacesActivity.this, ok2 ? "Accepted. You can now chat." : m2, Toast.LENGTH_LONG).show();
                                    if (ok2) renderCommunityPeopleOnly();
                                }
                            });
                        }
                    });
                    TextView decline = actionPill("Decline", false, 0.4f);
                    decline.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            CommunityClient.respond(commServer(), commToken(), rid, false, new CommunityClient.Cb() {
                                @Override public void onDone(boolean ok2, String m2, JSONObject d2) {
                                    if (ok2) renderCommunityPeopleOnly();
                                    else Toast.makeText(PlacesActivity.this, m2, Toast.LENGTH_LONG).show();
                                }
                            });
                        }
                    });
                    row.addView(accept);
                    row.addView(decline);
                    requestsBox.addView(row);
                }
            }
        });

        CommunityClient.contacts(commServer(), commToken(), new CommunityClient.Cb() {
            @Override public void onDone(boolean ok, String message, JSONObject data) {
                if (!ok) {
                    contactsBox.addView(bodyText(message));
                    return;
                }
                JSONArray arr = CommunityClient.arr(data, "contacts");
                if (arr.length() == 0) {
                    contactsBox.addView(bodyText("No contacts yet. Accept a request above to start chatting."));
                    return;
                }
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject c = arr.optJSONObject(i);
                    if (c == null) continue;
                    final long cid = c.optLong("id", 0);
                    String cname = c.optString("name", "Someone");
                    LinearLayout row = personRow(cname, "Tap to message");
                    TextView msg = actionPill("Message", true, 0.4f);
                    msg.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            Intent chat = new Intent(PlacesActivity.this, ChatActivity.class);
                            chat.putExtra("server", commServer());
                            chat.putExtra("token", commToken());
                            chat.putExtra("with_id", cid);
                            chat.putExtra("with_name", cname);
                            startActivity(chat);
                        }
                    });
                    row.addView(msg);
                    rowCardTap(row, new View.OnClickListener() {
                        @Override public void onClick(View v) { msg.performClick(); }
                    });
                    contactsBox.addView(row);
                }
            }
        });
    }

    private void rowCardTap(View row, View.OnClickListener l) {
        row.setClickable(true);
        row.setOnClickListener(l);
    }

    private LinearLayout personRow(String name, String sub) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.SURFACE);
        bg.setCornerRadius(dp(16));
        row.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(6);
        row.setLayoutParams(lp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams colp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        colp.rightMargin = dp(8);
        col.setLayoutParams(colp);
        TextView n = new TextView(this);
        n.setText(name);
        n.setTextColor(Theme.TEXT_PRIMARY);
        n.setTextSize(14f);
        n.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        setSingle(n);
        col.addView(n);
        if (sub != null && sub.length() > 0) {
            TextView s = new TextView(this);
            s.setText(sub);
            s.setTextColor(Theme.TEXT_SECONDARY);
            s.setTextSize(12f);
            col.addView(s);
        }
        row.addView(col);
        return row;
    }

    /** iMessage-style pill input background. */
    private GradientDrawable pillBg() {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.SURFACE);
        bg.setCornerRadius(dp(20));
        bg.setStroke(1, Theme.DIVIDER);
        return bg;
    }

    private void styleSwitch(Switch sw) {
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            int[][] states = new int[][] {
                    new int[] { android.R.attr.state_checked },
                    new int[0]
            };
            int[] thumb = new int[] { 0xFFFFFFFF, 0xFFE5E5EA };
            int[] track = new int[] { Theme.isDark() ? Theme.ACCENT : Theme.ACCENT_DIM,
                    Theme.isDark() ? 0xFF48484A : 0xFFC7C7CC };
            sw.setThumbTintList(new android.content.res.ColorStateList(states, thumb));
            sw.setTrackTintList(new android.content.res.ColorStateList(states, track));
        }
    }

    private LinearLayout settingSwitchRow(String titleText, String subText, final String key, boolean def) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(12);
        row.setLayoutParams(rlp);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams colp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        colp.rightMargin = dp(8);
        col.setLayoutParams(colp);
        TextView t = new TextView(this);
        t.setText(titleText);
        t.setTextColor(Theme.TEXT_PRIMARY);
        t.setTextSize(14f);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        col.addView(t);
        if (subText != null && subText.length() > 0) {
            TextView sub = new TextView(this);
            sub.setText(subText);
            sub.setTextColor(Theme.TEXT_SECONDARY);
            sub.setTextSize(12f);
            col.addView(sub);
        }
        row.addView(col);
        Switch sw = new Switch(this);
        styleSwitch(sw);
        sw.setChecked(settings.getBool(key, def));
        sw.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                settings.putBool(key, checked);
            }
        });
        row.addView(sw);
        return row;
    }

    private TextView sectionCardTitle(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextColor(Theme.TEXT_PRIMARY);
        v.setTextSize(17f);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        v.setLetterSpacing(-0.01f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        lp.bottomMargin = dp(4);
        v.setLayoutParams(lp);
        return v;
    }

    private TextView bodyText(String t) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextColor(Theme.TEXT_SECONDARY);
        v.setTextSize(13f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        lp.bottomMargin = dp(4);
        v.setLayoutParams(lp);
        return v;
    }

    private EditText field(String value, String hint) {
        EditText f = new EditText(this);
        f.setHint(hint);
        f.setSingleLine(true);
        f.setTextSize(14f);
        f.setTextColor(Theme.TEXT_PRIMARY);
        f.setHintTextColor(Theme.TEXT_TERTIARY);
        if (value != null && value.length() > 0) f.setText(value);
        f.setBackground(pillBg());
        f.setTypeface(Emoji.typeface(this));
        f.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        f.setLayoutParams(lp);
        return f;
    }

    private TextView bigButton(String label) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setGravity(Gravity.CENTER);
        b.setTextSize(14f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(0xFFFFFFFF);
        b.setPadding(dp(12), dp(11), dp(12), dp(11));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Theme.ACCENT);
        bg.setCornerRadius(dp(14));
        b.setBackground(bg);
        b.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        return b;
    }

    private TextView smallButton(String label) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setGravity(Gravity.CENTER);
        b.setTextSize(13f);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setTextColor(Theme.TEXT_PRIMARY);
        b.setPadding(dp(10), dp(9), dp(10), dp(9));
        b.setBackground(glassDrawable(13, false));
        b.setClickable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        b.setLayoutParams(lp);
        return b;
    }

    private List<LocationDao.Sample> loadPlacesForDay(String day) {
        long fromTs = dayStartMs(day);
        long toTs = dayEndMs(day);
        List<LocationDao.Sample> base = locationDao.between(fromTs, toTs, 500);
        ArrayList<LocationDao.Sample> out = new ArrayList<LocationDao.Sample>();
        for (LocationDao.Sample s : base) {
            if (s.ts >= fromTs && s.ts <= toTs) out.add(s);
        }
        return out;
    }

    private long dayStartMs(String day) {
        try {
            java.util.Date d = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(day);
            if (d == null) return 0L;
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.setTime(d);
            c.set(java.util.Calendar.HOUR_OF_DAY, 0);
            c.set(java.util.Calendar.MINUTE, 0);
            c.set(java.util.Calendar.SECOND, 0);
            c.set(java.util.Calendar.MILLISECOND, 0);
            return c.getTimeInMillis();
        } catch (Exception e) {
            return 0L;
        }
    }

    private long dayEndMs(String day) {
        try {
            java.util.Date d = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(day);
            if (d == null) return Long.MAX_VALUE;
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.setTime(d);
            c.set(java.util.Calendar.HOUR_OF_DAY, 23);
            c.set(java.util.Calendar.MINUTE, 59);
            c.set(java.util.Calendar.SECOND, 59);
            c.set(java.util.Calendar.MILLISECOND, 999);
            return c.getTimeInMillis();
        } catch (Exception e) {
            return Long.MAX_VALUE;
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
