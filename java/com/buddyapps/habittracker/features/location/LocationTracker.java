package com.buddyapps.habittracker.features.location;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import com.buddyapps.habittracker.data.LocationDao;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import java.util.Locale;

/**
 * One-shot location fix (no background service). Stores samples with movement/time gating.
 * Place names are resolved when online (Geocoder, then OSM fallback) and stored locally.
 */
public class LocationTracker {
    public static final String STATUS_OK = "ok";
    public static final String STATUS_NO_PERMISSION = "no_permission";
    public static final String STATUS_UNAVAILABLE = "unavailable";
    public static final String STATUS_TIMEOUT = "timeout";

    public static final float MIN_DISTANCE_M = 50f;
    public static final long MIN_INTERVAL_MS = 15L * 60L * 1000L;
    private static final long TIMEOUT_MS = 30_000L;

    public interface Callback {
        void onResult(String status, LocationDao.Sample sample, long newLocationId);
    }

    private final Context context;
    private final LocationDao dao;

    public LocationTracker(Context context, LocationDao dao) {
        this.context = context.getApplicationContext();
        this.dao = dao;
    }

    public static boolean hasPermission(Context context) {
        if (Build.VERSION.SDK_INT < 23) return true;
        boolean coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        boolean fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
        return coarse || fine;
    }

    public static boolean hasFinePermission(Context context) {
        if (Build.VERSION.SDK_INT < 23) return true;
        return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    public static void requestPermission(Activity activity, int requestCode) {
        if (Build.VERSION.SDK_INT >= 23) {
            activity.requestPermissions(new String[] {
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                    Manifest.permission.ACCESS_FINE_LOCATION
            }, requestCode);
        }
    }

    public LocationDao.Sample latest() { return dao.latest(); }

    /**
     * Get one fix: try last known first, then request a single update (30s timeout).
     * Stores to DB only if moved >50m or older than 15 min (or no previous sample).
     */
    public void fetchOneFix(final Callback cb) {
        if (!hasPermission(context)) {
            cb.onResult(STATUS_NO_PERMISSION, dao.latest(), -1L);
            return;
        }
        final LocationManager lm = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) {
            cb.onResult(STATUS_UNAVAILABLE, dao.latest(), -1L);
            return;
        }

        // Try to get a fresh fix first (lastKnown can be stale/wrong for "today").
        String provider = pickProvider(lm);
        if (provider == null) {
            Location last = bestLastKnown(lm);
            if (last != null) {
                long newId = maybeStore(last);
                resolvePendingNamesAsync();
                cb.onResult(STATUS_OK, dao.latest(), newId);
            } else {
                cb.onResult(STATUS_UNAVAILABLE, dao.latest(), -1L);
            }
            return;
        }

        final Handler handler = new Handler(Looper.getMainLooper());
        final boolean[] done = new boolean[] { false };
        final LocationListener listener = new LocationListener() {
            @Override public void onLocationChanged(Location location) {
                if (done[0]) return;
                done[0] = true;
                try { lm.removeUpdates(this); } catch (Exception ignored) {}
                if (location != null) {
                    long newId = maybeStore(location);
                    resolvePendingNamesAsync();
                    cb.onResult(STATUS_OK, dao.latest(), newId);
                } else {
                    Location last = bestLastKnown(lm);
                    if (last != null) { long newId = maybeStore(last); resolvePendingNamesAsync(); cb.onResult(STATUS_OK, dao.latest(), newId); }
                    else cb.onResult(STATUS_UNAVAILABLE, dao.latest(), -1L);
                }
            }
            @Override public void onStatusChanged(String p, int s, Bundle e) { }
            @Override public void onProviderEnabled(String p) { }
            @Override public void onProviderDisabled(String p) { }
        };

        try {
            lm.requestSingleUpdate(provider, listener, Looper.getMainLooper());
        } catch (SecurityException se) {
            cb.onResult(STATUS_NO_PERMISSION, dao.latest(), -1L);
            return;
        } catch (Exception e) {
            Location last = bestLastKnown(lm);
            if (last != null) { long newId = maybeStore(last); resolvePendingNamesAsync(); cb.onResult(STATUS_OK, dao.latest(), newId); }
            else cb.onResult(STATUS_UNAVAILABLE, dao.latest(), -1L);
            return;
        }

        handler.postDelayed(new Runnable() {
            @Override public void run() {
                if (done[0]) return;
                done[0] = true;
                try { lm.removeUpdates(listener); } catch (Exception ignored) {}
                Location last2 = bestLastKnown(lm);
                if (last2 != null) {
                    long newId = maybeStore(last2);
                    resolvePendingNamesAsync();
                    cb.onResult(STATUS_OK, dao.latest(), newId);
                } else {
                    cb.onResult(STATUS_TIMEOUT, dao.latest(), -1L);
                }
            }
        }, TIMEOUT_MS);
    }

    /** Stores a new sample when moved enough or old enough. Returns new row id, or -1 if not stored. */
    private long maybeStore(Location loc) {
        if (loc == null) return -1L;
        LocationDao.Sample prev = dao.latest();
        long now = System.currentTimeMillis();
        boolean store = false;
        if (prev == null) {
            store = true;
        } else {
            long age = now - prev.ts;
            if (age >= MIN_INTERVAL_MS) {
                store = true;
            } else {
                float[] dist = new float[1];
                Location.distanceBetween(prev.lat, prev.lon, loc.getLatitude(), loc.getLongitude(), dist);
                if (dist[0] > MIN_DISTANCE_M) store = true;
            }
        }
        if (store) {
            float acc = loc.hasAccuracy() ? loc.getAccuracy() : 0f;
            return dao.insertNew(now, loc.getLatitude(), loc.getLongitude(), acc);
        }
        return -1L;
    }

    public void resolvePendingNamesAsync() {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    List<LocationDao.Sample> pending = dao.pendingNames(12);
                    for (LocationDao.Sample s : pending) {
                        String name = resolveName(s.lat, s.lon);
                        String addr = preciseAddress(context, s.lat, s.lon);
                        if ((name != null && name.trim().length() > 0) || (addr != null && addr.trim().length() > 0)) {
                            String keepName = (name != null && name.trim().length() > 0) ? name.trim() : s.placeName;
                            dao.updatePlace(s.id, keepName, addr == null ? "" : addr.trim(), false);
                        }
                    }
                } catch (Exception ignored) { }
            }
        }).start();
    }

    /**
     * Full street-level address for logs (admin console). Tries Android Geocoder
     * first, then OSM Nominatim. Blocking: call from a background thread.
     */
    public static String preciseAddress(Context context, double lat, double lon) {
        if (context == null || (lat == 0d && lon == 0d)) return "";
        try {
            if (Geocoder.isPresent()) {
                Geocoder g = new Geocoder(context.getApplicationContext(), Locale.getDefault());
                List<Address> list = g.getFromLocation(lat, lon, 1);
                if (list != null && !list.isEmpty()) {
                    Address a = list.get(0);
                    String line = a.getAddressLine(0);
                    if (line != null && line.trim().length() > 0) return line.trim();
                    StringBuilder sb = new StringBuilder();
                    appendPart(sb, a.getThoroughfare());
                    appendPart(sb, a.getSubThoroughfare());
                    appendPart(sb, a.getSubLocality());
                    appendPart(sb, a.getLocality());
                    appendPart(sb, a.getAdminArea());
                    appendPart(sb, a.getCountryName());
                    if (sb.length() > 0) return sb.toString();
                }
            }
        } catch (Exception ignored) { }
        try {
            String urlStr = "https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat="
                    + lat + "&lon=" + lon + "&zoom=18&addressdetails=1";
            HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", "FitnessStayGuided/1.0 (Android)");
            conn.setRequestProperty("Accept", "application/json");
            if (conn.getResponseCode() == 200) {
                BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                br.close();
                JSONObject root = new JSONObject(sb.toString());
                String dn = root.optString("display_name", "").trim();
                if (dn.length() > 0) return dn;
            }
            conn.disconnect();
        } catch (Exception ignored) { }
        return "";
    }

    private static void appendPart(StringBuilder sb, String part) {
        if (part == null) return;
        String t = part.trim();
        if (t.length() == 0) return;
        if (sb.length() > 0) sb.append(", ");
        sb.append(t);
    }

    private String resolveName(double lat, double lon) {
        // 1) Android Geocoder (may use network/backend on device)
        try {
            if (Geocoder.isPresent()) {
                Geocoder g = new Geocoder(context, Locale.getDefault());
                List<Address> list = g.getFromLocation(lat, lon, 1);
                if (list != null && !list.isEmpty()) {
                    String name = pickAddressName(list.get(0));
                    if (name != null && name.trim().length() > 0) return name.trim();
                }
            }
        } catch (Exception ignored) { }

        // 2) OSM Nominatim fallback (needs internet; user approved)
        try {
            String urlStr = "https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat="
                    + lat + "&lon=" + lon + "&zoom=14&addressdetails=1";
            URL url = new URL(urlStr);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", "FitnessStayGuided/1.0 (Android)");
            conn.setRequestProperty("Accept", "application/json");
            if (conn.getResponseCode() == 200) {
                BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                br.close();
                JSONObject root = new JSONObject(sb.toString());
                JSONObject addr = root.optJSONObject("address");
                if (addr != null) {
                    String name = firstNonEmpty(addr,
                            "neighbourhood", "suburb", "village", "town", "city_district", "city", "county", "state");
                    if (name != null) return name;
                }
                String dn = root.optString("display_name", "");
                if (dn.length() > 0) {
                    String first = dn.split(",")[0].trim();
                    if (first.length() > 0) return first;
                }
            }
            conn.disconnect();
        } catch (Exception ignored) { }
        return null;
    }

    private static String pickAddressName(Address a) {
        if (a == null) return null;
        String[] candidates = new String[] {
                a.getSubLocality(),
                a.getLocality(),
                a.getSubAdminArea(),
                a.getAdminArea(),
                a.getFeatureName()
        };
        for (String c : candidates) {
            if (c != null) {
                String t = c.trim();
                if (t.length() > 0 && !t.matches("-?\\d+(\\.\\d+)?")) return t;
            }
        }
        return null;
    }

    private static String firstNonEmpty(JSONObject o, String... keys) {
        for (String k : keys) {
            String v = o.optString(k, "").trim();
            if (v.length() > 0) return v;
        }
        return null;
    }

    private Location bestLastKnown(LocationManager lm) {
        Location best = null;
        try {
            java.util.List<String> providers = lm.getProviders(true);
            if (providers == null) return null;
            boolean fine = hasFinePermission(context);
            for (String p : providers) {
                if (p == null) continue;
                // GPS requires fine permission on most devices; skip it when only coarse granted.
                if (LocationManager.GPS_PROVIDER.equals(p) && !fine) continue;
                Location l = null;
                try {
                    l = lm.getLastKnownLocation(p);
                } catch (SecurityException ignored) {
                    // Coarse-only or provider-restricted: try next provider.
                    continue;
                } catch (Exception ignored) {
                    continue;
                }
                if (l == null) continue;
                if (best == null || l.getTime() > best.getTime()) best = l;
            }
        } catch (Exception ignored) { }
        return best;
    }

    private String pickProvider(LocationManager lm) {
        try {
            boolean fine = hasFinePermission(context);
            if (fine && lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) return LocationManager.GPS_PROVIDER;
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) return LocationManager.NETWORK_PROVIDER;
            if (lm.isProviderEnabled(LocationManager.PASSIVE_PROVIDER)) return LocationManager.PASSIVE_PROVIDER;
            // Last resort: GPS only when fine is granted.
            if (fine && lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) return LocationManager.GPS_PROVIDER;
        } catch (SecurityException ignored) {
            // Fall through to safe providers.
            try {
                if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) return LocationManager.NETWORK_PROVIDER;
                if (lm.isProviderEnabled(LocationManager.PASSIVE_PROVIDER)) return LocationManager.PASSIVE_PROVIDER;
            } catch (Exception ignored2) { }
        } catch (Exception ignored) { }
        return null;
    }
}
