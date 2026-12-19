package com.buddyapps.habittracker.features.location;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.buddyapps.habittracker.core.Theme;
import com.buddyapps.habittracker.data.LocationDao;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Location card shown under Steps card. */
public class LocationCardView extends FrameLayout {
    public interface Listener {
        void onUpdateRequested();
        void onOpenTracking();
    }

    private final TextView coordsText;
    private final TextView detailText;
    private final TextView updateBtn;
    private final Listener listener;

    public LocationCardView(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(118)));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF6A5A3A);
        bg.setCornerRadius(com.buddyapps.habittracker.core.Ui.pxInt(context, 10f));
        setBackground(bg);
        int pad = dp(12);
        setPadding(pad, pad, pad, pad);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        addView(root);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(24)));
        root.addView(header);

        TextView icon = new TextView(context);
        icon.setText("L");
        icon.setTextColor(0xFFFFFFFF);
        icon.setTextSize(10);
        icon.setTypeface(Typeface.DEFAULT_BOLD);
        icon.setGravity(Gravity.CENTER);
        GradientDrawable iconBg = new GradientDrawable();
        iconBg.setColor(0x38FFFFFF);
        iconBg.setCornerRadius(dp(8));
        icon.setBackground(iconBg);
        header.addView(icon, new LinearLayout.LayoutParams(dp(24), dp(24)));

        TextView title = new TextView(context);
        title.setText("Location");
        title.setTextColor(Theme.TEXT_PRIMARY);
        title.setTextSize(15);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleLp.leftMargin = dp(10);
        header.addView(title, titleLp);

        updateBtn = new TextView(context);
        updateBtn.setText("Update");
        updateBtn.setTextColor(Theme.TEXT_PRIMARY);
        updateBtn.setTextSize(12);
        updateBtn.setGravity(Gravity.CENTER);
        updateBtn.setPadding(dp(12), 0, dp(12), 0);
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(0x33FFFFFF);
        btnBg.setCornerRadius(dp(12));
        updateBtn.setBackground(btnBg);
        header.addView(updateBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(24)));
        updateBtn.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) listener.onUpdateRequested();
            }
        });

        coordsText = new TextView(context);
        coordsText.setTextColor(Theme.TEXT_PRIMARY);
        coordsText.setTextSize(16);
        coordsText.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.topMargin = dp(10);
        coordsText.setLayoutParams(clp);
        root.addView(coordsText);

        detailText = new TextView(context);
        detailText.setTextColor(0xCCFFFFFF);
        detailText.setTextSize(11);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = dp(4);
        detailText.setLayoutParams(dlp);
        root.addView(detailText);

        TextView footer = new TextView(context);
        footer.setText("Tap card for location history");
        footer.setTextColor(0xAAFFFFFF);
        footer.setTextSize(10);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        flp.topMargin = dp(8);
        footer.setLayoutParams(flp);
        root.addView(footer);

        setClickable(true);
        setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) listener.onOpenTracking();
            }
        });

        render(null, null);
    }

    public void render(LocationDao.Sample sample, String status) {
        if (LocationTracker.STATUS_NO_PERMISSION.equals(status)) {
            coordsText.setText("Location off");
            detailText.setText("Allow location access, then tap Update");
            return;
        }
        if (sample == null) {
            if (LocationTracker.STATUS_TIMEOUT.equals(status)) {
                coordsText.setText("No fix yet");
                detailText.setText("Timed out. Try Update again.");
            } else if (LocationTracker.STATUS_UNAVAILABLE.equals(status)) {
                coordsText.setText("Not available");
                detailText.setText("Location services unavailable");
            } else {
                coordsText.setText("No location yet");
                detailText.setText("Tap Update to get a location fix");
            }
            return;
        }
        coordsText.setText(formatCoord(sample.lat) + ", " + formatCoord(sample.lon));
        String acc = sample.accuracy > 0 ? ("Accuracy " + Math.round(sample.accuracy) + " m") : "Accuracy unknown";
        detailText.setText(acc + "  |  Updated " + formatTime(sample.ts));
    }

    private static String formatCoord(double v) {
        return String.format(Locale.US, "%.5f", v);
    }

    private static String formatTime(long ts) {
        try {
            return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(ts));
        } catch (Exception e) {
            return "--:--";
        }
    }

    private int dp(int value) {
        float density = getResources().getDisplayMetrics().density;
        return Math.round(value * density);
    }
}
