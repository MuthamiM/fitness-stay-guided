package com.buddyapps.habittracker.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.text.Spannable;
import android.text.Spanned;
import android.text.style.MetricAffectingSpan;
import android.text.TextPaint;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.buddyapps.habittracker.auth.LockActivity;
import com.buddyapps.habittracker.core.Avatar;
import com.buddyapps.habittracker.core.Db;
import com.buddyapps.habittracker.core.Session;
import com.buddyapps.habittracker.core.Emoji;
import com.buddyapps.habittracker.core.EmojiData;
import com.buddyapps.habittracker.core.MessageBackup;
import com.buddyapps.habittracker.core.Theme;
import com.buddyapps.habittracker.data.DmDao;
import com.buddyapps.habittracker.data.LocationDao;
import com.buddyapps.habittracker.data.Migrator;
import com.buddyapps.habittracker.data.SettingsDao;
import com.buddyapps.habittracker.features.track.TripDetector;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Set;

/** Private in-app chat between two accepted contacts. */
public class ChatActivity extends Activity {
    private String server;
    private String token;
    private long withId;
    private String withName;
    private long channelId;
    private DmDao dmDao;
    private LinearLayout messagesBox;
    private ScrollView scrollView;
    private LinearLayout sharedBox;
    private EditText input;
    private LinearLayout emojiBar;
    private ScrollView emojiScrollView;
    private LinearLayout emojiGrid;
    private EditText emojiSearch;
    private String[] emojiData;
    private String[] emojiWords;
    private int[] emojiCats;
    private int emojiCategory = -1;
    private TextView[] emojiCatViews;
    private SettingsDao settingsDao;
    private String lastText = "";
    private FrameLayout avatarBox;
    private static final int PICK_AVATAR = 7001;

    private String avatarKey() {
        return channelId > 0L ? "chan_" + channelId : "me";
    }
    private final Handler handler = new Handler();
    private long since = 0L;
    private final Set<String> seenKeys = new HashSet<String>();
    private boolean open = false;
    private long myId = 0L;
    private final Runnable poller = new Runnable() {
        @Override public void run() {
            if (!open) return;
            load(false);
            loadShared();
            handler.postDelayed(this, 5000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        server = getIntent().getStringExtra("server");
        token = getIntent().getStringExtra("token");
        withId = getIntent().getLongExtra("with_id", 0L);
        withName = getIntent().getStringExtra("with_name");
        channelId = getIntent().getLongExtra("channel_id", 0L);
        if (withName == null || withName.trim().length() == 0) {
            withName = getIntent().getStringExtra("channel_name");
        }
        Db db = Db.get(this);
        Migrator.run(this, db);
        settingsDao = new SettingsDao(db);
        String themeMode = settingsDao.get("theme_mode", null);
        if (themeMode == null) themeMode = settingsDao.getBool("light_mode", true) ? Theme.MODE_LIGHT : Theme.MODE_DARK;
        Theme.applyThemeMode(this, themeMode);
        Theme.applyAccent(settingsDao.get("accent_theme", Theme.ACCENT_BLUE));
        if (channelId > 0L && (withName == null || withName.trim().length() == 0)) {
            withName = settingsDao.get("comm_channel_name", "");
        }
        if (withName == null || withName.trim().length() == 0) withName = channelId > 0L ? "Channel" : "Contact";
        try { myId = Long.parseLong(settingsDao.get("comm_my_id", "0")); } catch (Exception ignored) { myId = 0L; }
        dmDao = new DmDao(db);

        if (!Session.isUnlocked(settingsDao)) {
            goToLock();
            return;
        }

        View ui = buildUi();
        setContentView(ui);
        ui.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets insets) {
                int top = insets.getSystemWindowInsetTop();
                int bottom = insets.getSystemWindowInsetBottom();
                v.setPadding(0, top, 0, bottom);
                return insets;
            }
        });
        if (channelId > 0L && getIntent() != null && getIntent().getBooleanExtra("open_settings", false)) {
            ui.post(new Runnable() {
                @Override public void run() { showChannelSettings(); }
            });
        }

        loadLocal();
        load(false);
        loadShared();
    }

    @Override
    protected void onResume() {
        super.onResume();
        open = true;
        handler.removeCallbacks(poller);
        handler.post(poller);
    }

    @Override
    protected void onPause() {
        super.onPause();
        open = false;
        handler.removeCallbacks(poller);
    }

    private void goToLock() {
        Intent i = new Intent(this, LockActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        finish();
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.BG);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(12), dp(10), dp(12), dp(10));
        top.setBackgroundColor(Theme.SURFACE);

        TextView back = new TextView(this);
        back.setText("\u2039");
        back.setTextSize(28f);
        back.setTextColor(Theme.TEXT_PRIMARY);
        back.setPadding(dp(6), 0, dp(10), 0);
        back.setClickable(true);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        top.addView(back);

        avatarBox = new FrameLayout(this);
        LinearLayout.LayoutParams ablp = new LinearLayout.LayoutParams(dp(36), dp(36));
        ablp.rightMargin = dp(10);
        avatarBox.setLayoutParams(ablp);
        renderAvatar();
        avatarBox.setClickable(true);
        avatarBox.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (channelId > 0L) showChannelSettings(); else pickPicture();
            }
        });
        top.addView(avatarBox);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText(withName);
        title.setTextSize(17f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Theme.TEXT_PRIMARY);
        titleCol.addView(title);
        TextView sub = new TextView(this);
        sub.setText(channelId > 0L ? "Channel" : "Direct message");
        sub.setTextSize(12f);
        sub.setTextColor(Theme.TEXT_SECONDARY);
        titleCol.addView(sub);
        top.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (channelId > 0L) {
            TextView gear = new TextView(this);
            gear.setText("Settings");
            gear.setTextSize(20f);
            gear.setPadding(dp(8), dp(4), dp(4), dp(4));
            gear.setClickable(true);
            gear.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showChannelSettings(); }
            });
            top.addView(gear);
        }
        root.addView(top);

        View divider = new View(this);
        divider.setBackgroundColor(Theme.DIVIDER);
        root.addView(divider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));

        scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        LinearLayout.LayoutParams svlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        scrollView.setLayoutParams(svlp);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(12), dp(10), dp(12), dp(10));
        scrollView.addView(content);

        messagesBox = new LinearLayout(this);
        messagesBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(messagesBox);

        sharedBox = new LinearLayout(this);
        sharedBox.setOrientation(LinearLayout.VERTICAL);
        content.addView(sharedBox);

        root.addView(scrollView);

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        inputRow.setPadding(dp(10), dp(8), dp(10), dp(8));
        inputRow.setBackgroundColor(Theme.BG);

        TextView plus = new TextView(this);
        plus.setText("+");
        plus.setGravity(Gravity.CENTER);
        plus.setTextSize(26f);
        plus.setTextColor(Theme.TEXT_SECONDARY);
        GradientDrawable pbg = new GradientDrawable();
        pbg.setShape(GradientDrawable.OVAL);
        pbg.setColor(Theme.SURFACE_HI);
        plus.setBackground(pbg);
        plus.setClickable(true);
        plus.setFocusable(true);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(dp(34), dp(34));
        plp.rightMargin = dp(8);
        plus.setLayoutParams(plp);
        plus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showAttachMenu(); }
        });
        inputRow.addView(plus);

        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable ibg = new GradientDrawable();
        ibg.setColor(Theme.SURFACE);
        ibg.setCornerRadius(dp(18));
        ibg.setStroke(1, Theme.DIVIDER);
        pill.setBackground(ibg);
        pill.setPadding(dp(14), dp(2), dp(6), dp(2));
        LinearLayout.LayoutParams pilllp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        pill.setLayoutParams(pilllp);

        input = new EditText(this);
        input.setHint("ifitness");
        input.setLetterSpacing(0f);
        input.setSingleLine(false);
        input.setMaxLines(4);
        input.setTextSize(17f);
        input.setTextColor(Theme.TEXT_PRIMARY);
        input.setHintTextColor(Theme.TEXT_TERTIARY);
        input.setBackgroundColor(0x00000000);
        input.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        input.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(android.text.Editable s) { applyEmojiTypefaces(s); }
        });
        input.setPadding(dp(2), dp(8), dp(2), dp(8));
        input.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        input.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (emojiBar != null && emojiBar.getVisibility() == View.VISIBLE) {
                    emojiBar.setVisibility(View.GONE);
                    showKeyboard();
                }
            }
        });
        pill.addView(input);

        TextView smiley = new TextView(this);
        smiley.setText(":)");
        smiley.setTextSize(20f);
        smiley.setTypeface(Emoji.typeface(this));
        smiley.setGravity(Gravity.CENTER);
        smiley.setPadding(dp(6), dp(4), dp(6), dp(4));
        smiley.setClickable(true);
        smiley.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleEmoji(); }
        });
        pill.addView(smiley);
        inputRow.addView(pill);

        // Send button from iOS Messages: a blue circle with a white up arrow.
        TextView send = new TextView(this);
        send.setText("\u2191");
        send.setGravity(Gravity.CENTER);
        send.setTextSize(16f);
        send.setTypeface(Typeface.DEFAULT_BOLD);
        send.setTextColor(0xFFFFFFFF);
        send.setIncludeFontPadding(false);
        send.setPadding(0, 0, 0, dp(1));
        float sendDensity = getResources().getDisplayMetrics().density;
        GradientDrawable sglass = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, new int[] { 0xFF3FA9FF, 0xFF0A84FF });
        sglass.setCornerRadius(dp(18));
        sglass.setStroke(Math.max(1, Math.round(1f * sendDensity)), 0x66FFFFFF);
        GradientDrawable smask = new GradientDrawable();
        smask.setCornerRadius(dp(18));
        smask.setColor(0xFFFFFFFF);
        send.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33FFFFFF), sglass, smask));
        send.setElevation(2f * sendDensity);
        send.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
        send.setClipToOutline(false);
        send.setClickable(true);
        send.setFocusable(true);
        send.setHapticFeedbackEnabled(true);
        LinearLayout.LayoutParams sendlp = new LinearLayout.LayoutParams(dp(36), dp(36));
        sendlp.leftMargin = dp(8);
        send.setLayoutParams(sendlp);
        send.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { sendNow(); }
        });
        inputRow.addView(send);
        root.addView(inputRow);

        // iOS-style emoji keyboard panel: search row, scrolling grid, category tabs.
        emojiBar = new LinearLayout(this);
        emojiBar.setOrientation(LinearLayout.VERTICAL);
        emojiBar.setVisibility(View.GONE);
        GradientDrawable epanel = new GradientDrawable();
        epanel.setColor(Theme.SURFACE);
        epanel.setCornerRadius(dp(18));
        emojiBar.setBackground(epanel);
        emojiBar.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams eblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        eblp.topMargin = dp(6);
        eblp.leftMargin = dp(8);
        eblp.rightMargin = dp(8);
        eblp.bottomMargin = dp(6);
        emojiBar.setLayoutParams(eblp);
        emojiBar.setClipToOutline(true);

        emojiSearch = new EditText(this);
        emojiSearch.setHint("Search emoji");
        emojiSearch.setSingleLine(true);
        emojiSearch.setTextSize(14f);
        emojiSearch.setTextColor(Theme.TEXT_PRIMARY);
        emojiSearch.setHintTextColor(Theme.TEXT_TERTIARY);
        GradientDrawable esbg = new GradientDrawable();
        esbg.setColor(Theme.SURFACE_HI);
        esbg.setCornerRadius(dp(12));
        esbg.setStroke(1, Theme.DIVIDER);
        emojiSearch.setBackground(esbg);
        emojiSearch.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        emojiSearch.setPadding(dp(12), dp(8), dp(12), dp(8));
        emojiSearch.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        emojiSearch.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { rebuildEmojiGrid(); }
            @Override public void afterTextChanged(android.text.Editable s) { }
        });
        emojiBar.addView(emojiSearch);

        ScrollView emojiScroll = new ScrollView(this);
        emojiScroll.setVerticalScrollBarEnabled(false);
        emojiScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout.LayoutParams eslp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(230));
        eslp.topMargin = dp(8);
        emojiScroll.setLayoutParams(eslp);
        emojiGrid = new LinearLayout(this);
        emojiGrid.setOrientation(LinearLayout.VERTICAL);
        emojiScroll.addView(emojiGrid);
        emojiBar.addView(emojiScroll);
        emojiScrollView = emojiScroll;

        LinearLayout emojiCatsRow = new LinearLayout(this);
        emojiCatsRow.setOrientation(LinearLayout.HORIZONTAL);
        emojiCatsRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams eclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        eclp.topMargin = dp(6);
        emojiCatsRow.setLayoutParams(eclp);
        String[] catGlyphs = new String[] { ":-)", "Hi", "Pet", "Food", "Fun", "Go", "<3", "!" };
        emojiCatViews = new TextView[catGlyphs.length];
        for (int ci = 0; ci < catGlyphs.length; ci++) {
            TextView cv = new TextView(this);
            cv.setText(catGlyphs[ci]);
            cv.setTextSize(18f);
            cv.setTypeface(Emoji.typeface(this));
            cv.setGravity(Gravity.CENTER);
            cv.setPadding(dp(4), dp(6), dp(4), dp(6));
            cv.setClickable(true);
            final int cat = ci;
            cv.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    emojiCategory = (emojiCategory == cat) ? -1 : cat;
                    rebuildEmojiGrid();
                    highlightEmojiCategory();
                }
            });
            emojiCatViews[ci] = cv;
            emojiCatsRow.addView(cv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        emojiBar.addView(emojiCatsRow);
        root.addView(emojiBar);

        buildEmojiStrip();
        rebuildEmojiGrid();
        highlightEmojiCategory();

        return root;
    }

    private void loadLocal() {
        if (messagesBox == null || dmDao == null) return;
        messagesBox.removeAllViews();
        seenKeys.clear();
        java.util.List<DmDao.Msg> local = dmDao.listWith(withId);
        int start = Math.max(0, local.size() - 200);
        for (int i = start; i < local.size(); i++) {
            DmDao.Msg mm = local.get(i);
            org.json.JSONObject m = new org.json.JSONObject();
            try {
                m.put("id", mm.serverId);
                m.put("from_id", mm.fromId);
                m.put("text", mm.text);
                m.put("ts", mm.ts);
            } catch (Exception ignored) { }
            appendMessage(m);
        }
        if (scrollView != null) scrollView.post(new Runnable() { @Override public void run() { scrollView.fullScroll(View.FOCUS_DOWN); } });
    }

    private void load(final boolean silent) {
        final String s = server; final String t = token; final long w = withId; final long c = channelId; final long since0 = since;
        CommunityClient.Cb cb = new CommunityClient.Cb() {
            @Override public void onDone(boolean ok, String message, JSONObject data) {
                if (!ok || data == null) {
                    if (!silent) Toast.makeText(ChatActivity.this, "Could not load messages.", Toast.LENGTH_SHORT).show();
                    return;
                }
                JSONArray arr = CommunityClient.arr(data, "messages");
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject m = arr.optJSONObject(i);
                    if (m == null) continue;
                    appendMessage(m);
                    if (dmDao != null) {
                        dmDao.insertIfAbsent(m.optLong("id", 0), withId, m.optLong("from_id", 0), m.optString("text", ""), m.optLong("ts", System.currentTimeMillis()));
                    }
                }
                if (arr.length() > 0) {
                    MessageBackup.exportAsync(ChatActivity.this);
                    if (scrollView != null) scrollView.post(new Runnable() { @Override public void run() { scrollView.fullScroll(View.FOCUS_DOWN); } });
                }
            }
        };
        if (channelId > 0L) {
            CommunityClient.channelMessages(s, t, c, since0, cb);
        } else {
            CommunityClient.messages(s, t, w, since0, cb);
        }
    }

    private void loadShared() {
        if (sharedBox == null || server == null || token == null || channelId > 0L) return;
        final String s = server; final String t = token; final long w = withId;
        CommunityClient.shared(s, t, w, new CommunityClient.Cb() {
            @Override public void onDone(boolean ok, String message, JSONObject data) {
                if (!ok || data == null) return;
                JSONArray arr = CommunityClient.arr(data, "places");
                sharedBox.removeAllViews();
                if (arr.length() == 0) return;
                TextView h = new TextView(ChatActivity.this);
                h.setText("Shared places");
                h.setTextColor(Theme.TEXT_SECONDARY);
                h.setTextSize(13f);
                h.setTypeface(Typeface.DEFAULT_BOLD);
                h.setPadding(0, dp(10), 0, dp(4));
                sharedBox.addView(h);
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject p = arr.optJSONObject(i);
                    if (p == null) continue;
                    TextView tv = new TextView(ChatActivity.this);
                    String place = p.optString("place", "Place");
                    String reason = p.optString("reason", "");
                    tv.setText(place + (reason.length() > 0 ? "  \u2014  " + reason : ""));
                    tv.setTextColor(Theme.TEXT_PRIMARY);
                    tv.setTextSize(14f);
                    tv.setPadding(dp(4), dp(6), dp(4), dp(6));
                    sharedBox.addView(tv);
                }
            }
        });
    }

    private void sendNow() {
        if (input == null) return;
        final String text = input.getText() == null ? "" : input.getText().toString().trim();
        if (text.length() == 0) return;
        input.setText("");
        final String s = server; final String t = token; final long w = withId; final long c = channelId;
        CommunityClient.Cb cb = new CommunityClient.Cb() {
            @Override public void onDone(boolean ok, String message, JSONObject data) {
                if (!ok || data == null) {
                    Toast.makeText(ChatActivity.this, "Could not send message.", Toast.LENGTH_SHORT).show();
                    return;
                }
                load(false);
            }
        };
        if (channelId > 0L) {
            CommunityClient.sendChannelMessage(s, t, c, text, cb);
        } else {
            CommunityClient.sendMessage(s, t, w, text, cb);
        }
    }

    private boolean isEmojiOnly(String t) {
        if (t == null) return false;
        String s = t.trim();
        if (s.length() == 0) return false;
        boolean has = false;
        int i = 0;
        while (i < s.length()) {
            int cp = Character.codePointAt(s, i);
            // Allow keycap base (digit, #, *) only when followed by FE0F and/or 20E3
            if (isKeycapBase(cp)) {
                int j = i + Character.charCount(cp);
                boolean keycapSeq = false;
                while (j < s.length()) {
                    int ncp = Character.codePointAt(s, j);
                    if (ncp == 0xFE0F || ncp == 0x20E3) {
                        keycapSeq = true;
                        j += Character.charCount(ncp);
                    } else break;
                }
                if (keycapSeq) {
                    has = true;
                    i = j;
                    continue;
                }
                return false;
            }
            if (Character.isLetterOrDigit(cp)) return false;
            if (cp != 32 && cp != 10 && cp < 0x2000) return false;
            if (cp >= 0x2000) has = true;
            i += Character.charCount(cp);
        }
        return has;
    }

    private boolean isKeycapBase(int cp) {
        return (cp >= '0' && cp <= '9') || cp == '#' || cp == '*';
    }

    private boolean isRegionalIndicator(int cp) {
        return cp >= 0x1F1E6 && cp <= 0x1F1FF;
    }

    private int countEmoji(String t) {
        if (t == null) return 0;
        int n = 0;
        int i = 0;
        while (i < t.length()) {
            int cp = t.codePointAt(i);
            int count = Character.charCount(cp);
            // Skip skin tone modifiers
            if (cp >= 0x1F3FB && cp <= 0x1F3FF) {
                i += count;
                continue;
            }
            // Skip variation selectors and ZWJ (they don't count as separate emoji)
            if (cp == 0xFE0F || cp == 0x200D) {
                i += count;
                continue;
            }
            // Regional indicator pairs count as one emoji (flag)
            if (isRegionalIndicator(cp)) {
                n++;
                i += count;
                // skip the second RI in the pair
                if (i < t.length()) {
                    int next = t.codePointAt(i);
                    if (isRegionalIndicator(next)) {
                        i += Character.charCount(next);
                    }
                }
                continue;
            }
            if (cp >= 0x2000) n++;
            i += count;
        }
        return n;
    }

    // Apply the bundled emoji font to emoji runs only, so letters and digits
    // keep the normal font (the emoji font has no digits) while emoji render
    // in the same iOS-like style in the field and in sent bubbles.
    private void applyEmojiTypefaces(Spannable s) {
        if (s == null || s.length() == 0) return;
        EmojiTypefaceSpan[] spans = s.getSpans(0, s.length(), EmojiTypefaceSpan.class);
        for (int k = 0; k < spans.length; k++) s.removeSpan(spans[k]);
        Typeface emojiFace = Emoji.typeface(this);
        int i = 0;
        while (i < s.length()) {
            int cp = Character.codePointAt(s, i);
            if (cp >= 0x2000) {
                int start = i;
                i += Character.charCount(cp);
                while (i < s.length()) {
                    int ncp = Character.codePointAt(s, i);
                    if (ncp == 0xFE0F || (ncp >= 0x1F3FB && ncp <= 0x1F3FF)) {
                        i += Character.charCount(ncp);
                    } else if (ncp == 0x200D) {
                        i += Character.charCount(ncp);
                        if (i < s.length()) i += Character.charCount(Character.codePointAt(s, i));
                    } else break;
                }
                s.setSpan(new EmojiTypefaceSpan(emojiFace), start, i, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else {
                i += Character.charCount(cp);
            }
        }
    }

    private static class EmojiTypefaceSpan extends MetricAffectingSpan {
        private final Typeface face;
        EmojiTypefaceSpan(Typeface face) { this.face = face; }
        @Override public void updateDrawState(TextPaint tp) { apply(tp); }
        @Override public void updateMeasureState(TextPaint tp) { apply(tp); }
        private void apply(TextPaint tp) {
            if (face != null) tp.setTypeface(face);
        }
    }

    private void appendMessage(JSONObject m) {
        if (messagesBox == null || m == null) return;
        long id = m.optLong("id", 0);
        long from = m.optLong("from_id", 0);
        long ts = m.optLong("ts", 0);
        String text = m.optString("text", "");
        lastText = text;
        boolean mine = from == myId;
        String key = id > 0 ? ("id:" + id) : ("t:" + from + ":" + ts + ":" + text);
        if (!seenKeys.add(key)) return;
        if (ts > since) since = ts;

        // Horizontal row aligned to one side; the bubble column wraps its
        // content so bubbles hug the text instead of stretching full width.
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(3);
        rlp.bottomMargin = dp(3);
        row.setLayoutParams(rlp);
        row.setGravity(mine ? Gravity.END : Gravity.START);

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(mine ? Gravity.END : Gravity.START);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.gravity = mine ? Gravity.END : Gravity.START;
        column.setLayoutParams(clp);
        row.addView(column);

        if (channelId > 0L && !mine) {
            TextView who = new TextView(this);
            String wn = m.optString("from_name", "");
            who.setText(wn.length() > 0 ? wn : "Member");
            who.setTextColor(Theme.TEXT_TERTIARY);
            who.setTextSize(10f);
            who.setPadding(dp(8), 0, dp(8), dp(2));
            column.addView(who, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        boolean emojiOnly = isEmojiOnly(text);
        int emojiCount = emojiOnly ? countEmoji(text) : 0;
        // iMessage style: 1 emoji renders largest, 2-3 large, all with no
        // bubble; 4 or more go back inside a normal bubble.
        boolean bigEmoji = emojiOnly && emojiCount >= 1 && emojiCount <= 3;
        TextView bubble = new TextView(this);
        bubble.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        bubble.setTextSize(emojiCount == 1 ? 42f : (bigEmoji ? 34f : 16f));
        android.text.SpannableString bubbleText = new android.text.SpannableString(text);
        applyEmojiTypefaces(bubbleText);
        bubble.setText(bubbleText);
        bubble.setPadding(bigEmoji ? dp(4) : dp(14), bigEmoji ? dp(2) : dp(9), bigEmoji ? dp(4) : dp(14), bigEmoji ? dp(2) : dp(9));
        bubble.setTextColor(mine ? 0xFFFFFFFF : Theme.TEXT_PRIMARY);
        if (!bigEmoji) {
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadii(new float[] { dp(18), dp(18), dp(18), dp(18), dp(18), dp(18), mine ? dp(4) : dp(18), mine ? dp(4) : dp(18) });
            bg.setColor(mine ? 0xFF0A84FF : (Theme.isDark() ? 0xFF262628 : 0xFFE9E9EB));
            bubble.setBackground(bg);
        }
        bubble.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.72f));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.gravity = mine ? Gravity.END : Gravity.START;
        column.addView(bubble, blp);

        if (ts > 0L) {
            TextView caption = new TextView(this);
            String time = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                    .format(new java.util.Date(ts));
            caption.setText(mine ? time + "  Delivered" : time);
            caption.setTextColor(Theme.TEXT_TERTIARY);
            caption.setTextSize(10f);
            caption.setPadding(dp(8), dp(2), dp(8), 0);
            LinearLayout.LayoutParams capLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            capLp.gravity = mine ? Gravity.END : Gravity.START;
            column.addView(caption, capLp);
        }

        messagesBox.addView(row);
    }

    private void buildEmojiStrip() {
        emojiData = EmojiData.EMOJI;
        emojiWords = EmojiData.WORDS;
        emojiCats = EmojiData.CATS;
    }

    private void toggleEmoji() {
        if (emojiBar == null) return;
        boolean showing = emojiBar.getVisibility() == View.VISIBLE;
        if (showing) {
            emojiBar.setVisibility(View.GONE);
            showKeyboard();
        } else {
            // Hide the keyboard first so the emoji panel never draws over it.
            try {
                android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager)
                        getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null && input != null) {
                    imm.hideSoftInputFromWindow(input.getWindowToken(), 0);
                }
            } catch (Exception ignored) { }
            emojiBar.setVisibility(View.VISIBLE);
            if (emojiScrollView != null) {
                emojiScrollView.post(new Runnable() {
                    @Override public void run() { emojiScrollView.scrollTo(0, 0); }
                });
            }
        }
        if (scrollView != null) {
            scrollView.post(new Runnable() {
                @Override public void run() { scrollView.fullScroll(View.FOCUS_DOWN); }
            });
        }
    }

    private void showKeyboard() {
        try {
            if (input == null) return;
            input.requestFocus();
            android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager)
                    getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        } catch (Exception ignored) { }
    }

    private void highlightEmojiCategory() {
        if (emojiCatViews == null) return;
        for (int i = 0; i < emojiCatViews.length; i++) {
            if (emojiCatViews[i] == null) continue;
            emojiCatViews[i].setAlpha(emojiCategory == -1 || emojiCategory == i ? 1f : 0.35f);
        }
    }

    private void rebuildEmojiGrid() {
        if (emojiGrid == null || emojiData == null) return;
        emojiGrid.removeAllViews();
        String q = "";
        if (emojiSearch != null && emojiSearch.getText() != null) {
            q = emojiSearch.getText().toString().trim().toLowerCase(java.util.Locale.getDefault());
        }
        if (q.length() > 0) {
            LinearLayout row = null;
            int col = 0;
            for (int i = 0; i < emojiData.length; i++) {
                if (!emojiWords[i].contains(q)) continue;
                if (row == null || col == 8) { row = makeEmojiRow(); emojiGrid.addView(row); col = 0; }
                addEmojiCellTo(row, emojiData[i]);
                col++;
            }
            return;
        }
        LinearLayout row = null;
        int col = 0;
        for (int i = 0; i < emojiData.length; i++) {
            if (emojiCategory >= 0 && emojiCats[i] != emojiCategory) continue;
            if (row == null || col == 8) { row = makeEmojiRow(); emojiGrid.addView(row); col = 0; }
            addEmojiCellTo(row, emojiData[i]);
            col++;
        }
    }

    private LinearLayout makeEmojiRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private void addEmojiCell(final String em) {
        if (emojiGrid == null) return;
        int count = emojiGrid.getChildCount();
        LinearLayout row = count > 0 ? (LinearLayout) emojiGrid.getChildAt(count - 1) : null;
        if (row == null || row.getChildCount() >= 8) {
            row = makeEmojiRow();
            emojiGrid.addView(row);
        }
        addEmojiCellTo(row, em);
    }

    private void addEmojiCellTo(LinearLayout row, final String em) {
        TextView tv = new TextView(this);
        tv.setText(em);
        tv.setTextSize(24f);
        tv.setTypeface(Emoji.typeface(this));
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(dp(2), dp(6), dp(2), dp(6));
        tv.setClickable(true);
        tv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (input == null) return;
                int start = Math.max(0, input.getSelectionStart());
                int end = Math.max(0, input.getSelectionEnd());
                input.getText().replace(Math.min(start, end), Math.max(start, end), em);
            }
        });
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }

    private void addEmojiRange(int from, int to, int cols) {
        LinearLayout row = null;
        int col = 0;
        for (int i = from; i < to && i < emojiData.length; i++) {
            if (row == null || col == cols) { row = makeEmojiRow(); emojiGrid.addView(row); col = 0; }
            addEmojiCellTo(row, emojiData[i]);
            col++;
        }
    }

    private void renderAvatar() {
        if (avatarBox == null) return;
        avatarBox.removeAllViews();
        TextView tv = new TextView(this);
        String label = withName == null || withName.length() == 0 ? "?" : withName.trim().substring(0, 1).toUpperCase();
        tv.setText(label);
        tv.setGravity(Gravity.CENTER);
        tv.setTextColor(0xFFFFFFFF);
        tv.setTextSize(16f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0xFF34C759);
        tv.setBackground(bg);
        avatarBox.addView(tv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void pickPicture() {
        try {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("image/*");
            startActivityForResult(Intent.createChooser(i, "Choose picture"), PICK_AVATAR);
        } catch (Exception e) {
            Toast.makeText(this, "Could not open pictures.", Toast.LENGTH_SHORT).show();
        }
    }

    private void showAttachMenu() {
        // Minimal safe attachment menu.
        CharSequence[] items = new CharSequence[] { "Send place update", "Cancel" };
        android.app.AlertDialog.Builder b = new android.app.AlertDialog.Builder(this);
        b.setTitle("Attach");
        b.setItems(items, new android.content.DialogInterface.OnClickListener() {
            @Override public void onClick(android.content.DialogInterface d, int which) {
                if (which == 0) {
                    Toast.makeText(ChatActivity.this, "Open Places to share a location update.", Toast.LENGTH_SHORT).show();
                }
                d.dismiss();
            }
        });
        b.show();
    }

    private void showChannelSettings() {
        final android.app.Dialog dialog = new android.app.Dialog(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(20), dp(20), dp(20));
        root.setBackgroundColor(Theme.SURFACE);

        TextView title = new TextView(this);
        title.setText("Channel settings");
        title.setTextColor(Theme.TEXT_PRIMARY);
        title.setTextSize(20f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView hint = new TextView(this);
        hint.setText("Channel for this place");
        hint.setTextColor(Theme.TEXT_SECONDARY);
        hint.setTextSize(13f);
        hint.setPadding(0, dp(6), 0, dp(12));
        root.addView(hint);

        TextView name = new TextView(this);
        name.setText(withName == null ? "Channel" : withName);
        name.setTextColor(Theme.TEXT_PRIMARY);
        name.setTextSize(16f);
        root.addView(name);

        TextView close = new TextView(this);
        close.setText("Close");
        close.setTextColor(0xFF0A84FF);
        close.setTextSize(15f);
        close.setTypeface(Typeface.DEFAULT_BOLD);
        close.setGravity(Gravity.END);
        close.setPadding(0, dp(18), 0, 0);
        close.setClickable(true);
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dialog.dismiss(); }
        });
        root.addView(close);

        dialog.setContentView(root);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(0x00000000));
        }
        dialog.show();
    }

    private int dp(int value) {
        float d = getResources().getDisplayMetrics().density;
        return Math.round(value * d);
    }
}
