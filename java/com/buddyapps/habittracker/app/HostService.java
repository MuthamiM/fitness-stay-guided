package com.buddyapps.habittracker.app;

import android.app.Notification;
import android.app.Service;
import android.content.Intent;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.IBinder;

import com.buddyapps.habittracker.core.Db;
import com.buddyapps.habittracker.core.Notifier;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Phone-hosted community server: the same channels/messages protocol as
 * community-server/server.py, served by this app on the local Wi-Fi.
 * Started/stopped from Places -> Channels -> "Host on this phone".
 * Advertises itself via mDNS (_fitness._tcp) so other phones discover the
 * channel automatically — nobody types an address. Only place names are
 * stored/shared, never coordinates. Chat requires mutual acceptance.
 */
public class HostService extends Service {
    /** Preferred port; 8765 is taken by Buddy's own MCP server, so use 8791. */
    public static final int PORT = 8791;
    private static volatile int activePort = PORT;
    private static final int NOTIF_ID = 4106;
    private static final Object LOCK = new Object();
    private static volatile boolean running = false;
    private static volatile String currentAddress = "";
    private static volatile String lastError = "";

    /** Debug trace in the app's external files dir (readable with adb shell). */
    static void log(Context ctx, String msg) {
        try {
            java.io.File dir = ctx.getExternalFilesDir(null);
            if (dir == null) return;
            java.io.File f = new java.io.File(dir, "host-debug.txt");
            java.io.FileWriter w = new java.io.FileWriter(f, true);
            w.write(new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(new java.util.Date()) + " " + msg + "\n");
            w.close();
        } catch (Exception ignored) { }
    }

    private static final Map<String, Long> tokens = new ConcurrentHashMap<String, Long>();
    private static volatile Context appCtx;
    /** True while answering inside the app (no socket), for phone-only endpoints. */
    private static final ThreadLocal<Boolean> LOCAL = new ThreadLocal<Boolean>();
    private ServerSocket serverSocket;
    private Thread acceptThread;
    private NsdManager nsdManager;
    private NsdManager.RegistrationListener registrationListener;
    private WifiManager.MulticastLock multicastLock;

    public static boolean isRunning() { return running; }
    public static String currentAddress() { return currentAddress; }
    public static int activePort() { return activePort; }
    public static String lastError() { return lastError; }

    /** Starts the phone's own channel host; the app runs it on its own. */
    public static void start(Context context) {
        if (context == null || running) return;
        try {
            Intent i = new Intent(context, HostService.class);
            if (android.os.Build.VERSION.SDK_INT >= 26) context.startForegroundService(i);
            else context.startService(i);
        } catch (Exception ignored) { }
    }

    public static String localIp() {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces.hasMoreElements()) {
                NetworkInterface ni = ifaces.nextElement();
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a instanceof Inet6Address) continue;
                    String ip = a.getHostAddress();
                    if (ip != null && ip.contains(".")) return ip;
                }
            }
        } catch (Exception ignored) { }
        return "127.0.0.1";
    }

    @Override
    public void onCreate() {
        super.onCreate();
        prepare(this);
    }

    /**
     * Remembers the app context so the same endpoints can be answered inside
     * the app, without opening a socket. Used when the channel is this phone.
     */
    public static void prepare(Context context) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        if (app != null) appCtx = app;
        else if (appCtx == null) appCtx = context;
        initDb();
    }

    /** Handles one request in-process, exactly like the HTTP server would. */
    public static JSONObject localCall(String method, String path, Map<String, String> query, JSONObject body) {
        if (appCtx == null) { JSONObject o = err("The app is still starting. Try again."); return o; }
        LOCAL.set(Boolean.TRUE);
        try {
            synchronized (LOCK) {
                return route(method, path, query == null ? new HashMap<String, String>() : query, body == null ? new JSONObject() : body);
            }
        } finally {
            LOCAL.remove();
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        lastError = "";
        log(this, "onStartCommand sdk=" + android.os.Build.VERSION.SDK_INT + " running=" + running);
        try {
            Notification n = Notifier.buildTracking(this, false);
            // Re-title for hosting while reusing the tracking channel.
            Notification.Builder b = new Notification.Builder(this, Notifier.CHANNEL_TRACK);
            b.setContentTitle("Hosting your channels");
            b.setContentText("Other phones on this Wi-Fi can join your place channels.");
            b.setSmallIcon(getApplicationInfo().icon);
            b.setOngoing(true);
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                int type = 1 << 30; // specialUse
                startForeground(NOTIF_ID, b.build(), type);
            } else {
                startForeground(NOTIF_ID, b.build());
            }
        } catch (Exception e) {
            lastError = "Notification: " + e;
            log(this, "startForeground typed failed: " + e);
            try { startForeground(NOTIF_ID, Notifier.buildTracking(this, false)); } catch (Exception e2) { log(this, "startForeground 2-arg failed: " + e2); lastError = "Foreground: " + e2; }
        }
        if (!running) {
            running = true;
            boolean bound = false;
            for (int p = PORT; p < PORT + 10 && !bound; p++) {
                try {
                    serverSocket = new ServerSocket(p);
                    activePort = p;
                    bound = true;
                } catch (Exception ignored) { }
            }
            if (bound) {
                log(this, "bound port=" + activePort);
                currentAddress = "http://" + localIp() + ":" + activePort;
                acceptThread = new Thread(new Runnable() {
                    @Override public void run() { acceptLoop(); }
                }, "host-accept");
                acceptThread.start();
                advertise();
            } else {
                running = false;
                lastError = "No free port between " + PORT + " and " + (PORT + 9);
                log(this, lastError);
            }
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        log(this, "onDestroy");
        running = false;
        currentAddress = "";
        try { if (serverSocket != null) serverSocket.close(); } catch (Exception ignored) { }
        try { if (nsdManager != null && registrationListener != null) nsdManager.unregisterService(registrationListener); } catch (Exception ignored) { }
        try { if (multicastLock != null && multicastLock.isHeld()) multicastLock.release(); } catch (Exception ignored) { }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    private void advertise() {
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            if (wm != null) {
                multicastLock = wm.createMulticastLock("fitness-host");
                multicastLock.setReferenceCounted(true);
                multicastLock.acquire();
            }
            nsdManager = (NsdManager) getSystemService(NSD_SERVICE);
            if (nsdManager == null) return;
            NsdServiceInfo info = new NsdServiceInfo();
            info.setServiceName("Fitness Channels");
            info.setServiceType("_fitness._tcp.");
            info.setPort(activePort);
            registrationListener = new NsdManager.RegistrationListener() {
                @Override public void onServiceRegistered(NsdServiceInfo s) { }
                @Override public void onRegistrationFailed(NsdServiceInfo s, int e) { }
                @Override public void onServiceUnregistered(NsdServiceInfo s) { }
                @Override public void onUnregistrationFailed(NsdServiceInfo s, int e) { }
            };
            nsdManager.registerService(info, NsdManager.PROTOCOL_DNS_SD, registrationListener);
        } catch (Exception ignored) { }
    }

    private void acceptLoop() {
        while (running && serverSocket != null && !serverSocket.isClosed()) {
            try {
                final Socket socket = serverSocket.accept();
                Executors.newCachedThreadPool().execute(new Runnable() {
                    @Override public void run() { handle(socket); }
                });
            } catch (Exception e) {
                if (!running) break;
            }
        }
    }

    // --- tiny HTTP layer ---

    private void handle(Socket socket) {
        try {
            InputStream in = new BufferedInputStream(socket.getInputStream());
            String requestLine = readLine(in);
            if (requestLine == null || requestLine.length() == 0) { socket.close(); return; }
            String[] parts = requestLine.split(" ");
            String method = parts.length > 0 ? parts[0] : "GET";
            String rawPath = parts.length > 1 ? parts[1] : "/";
            Map<String, String> headers = new HashMap<String, String>();
            String line;
            while ((line = readLine(in)) != null && line.length() > 0) {
                int colon = line.indexOf(':');
                if (colon > 0) headers.put(line.substring(0, colon).trim().toLowerCase(Locale.US), line.substring(colon + 1).trim());
            }
            int len = 0;
            try { len = Integer.parseInt(headers.getOrDefault("content-length", "0")); } catch (Exception ignored) { }
            byte[] bodyBytes = new byte[len];
            int read = 0;
            while (read < len) {
                int n = in.read(bodyBytes, read, len - read);
                if (n < 0) break;
                read += n;
            }
            JSONObject body = new JSONObject();
            if (len > 0) {
                try { body = new JSONObject(new String(bodyBytes, StandardCharsets.UTF_8)); } catch (Exception ignored) { }
            }
            String path = rawPath;
            Map<String, String> query = new HashMap<String, String>();
            int q = rawPath.indexOf('?');
            if (q >= 0) {
                path = rawPath.substring(0, q);
                for (String pair : rawPath.substring(q + 1).split("&")) {
                    int eq = pair.indexOf('=');
                    if (eq > 0) query.put(urlDecode(pair.substring(0, eq)), urlDecode(pair.substring(eq + 1)));
                }
            }
            JSONObject resp;
            synchronized (LOCK) {
                resp = route(method, path, query, body);
            }
            byte[] out = resp.toString().getBytes(StandardCharsets.UTF_8);
            OutputStream os = new BufferedOutputStream(socket.getOutputStream());
            String head = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: " + out.length + "\r\nConnection: close\r\n\r\n";
            os.write(head.getBytes(StandardCharsets.UTF_8));
            os.write(out);
            os.flush();
            os.close();
            socket.close();
        } catch (Exception ignored) {
            try { socket.close(); } catch (Exception ignored2) { }
        }
    }

    private static String readLine(InputStream in) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') buf.write(c);
        }
        if (c == -1 && buf.size() == 0) return null;
        return buf.toString("UTF-8");
    }

    private static String urlDecode(String s) {
        try { return java.net.URLDecoder.decode(s, "UTF-8"); } catch (Exception e) { return s; }
    }

    private static JSONObject ok() { JSONObject o = new JSONObject(); try { o.put("ok", true); } catch (Exception ignored) { } return o; }
    private static JSONObject err(String msg) { JSONObject o = new JSONObject(); try { o.put("ok", false); o.put("message", msg); } catch (Exception ignored) { } return o; }

    // --- database ---

    private static SQLiteDatabase db() {
        Context c = appCtx;
        if (c == null) throw new IllegalStateException("The app is not ready yet.");
        return Db.get(c).getWritableDatabase();
    }

    private static void initDb() {
        try {
            SQLiteDatabase d = db();
            d.execSQL("CREATE TABLE IF NOT EXISTS srv_users(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT UNIQUE NOT NULL, pass_hash TEXT NOT NULL, salt TEXT NOT NULL, place TEXT DEFAULT '', reason TEXT DEFAULT '', is_home INTEGER DEFAULT 0, place_ts INTEGER NOT NULL DEFAULT 0)");
            d.execSQL("CREATE TABLE IF NOT EXISTS srv_channels(id INTEGER PRIMARY KEY AUTOINCREMENT, slug TEXT UNIQUE NOT NULL, name TEXT NOT NULL, code TEXT DEFAULT '', places TEXT DEFAULT '', created_ts INTEGER NOT NULL)");
            d.execSQL("CREATE TABLE IF NOT EXISTS srv_members(user_id INTEGER NOT NULL, channel_id INTEGER NOT NULL, joined_ts INTEGER NOT NULL, PRIMARY KEY(user_id,channel_id))");
            d.execSQL("CREATE TABLE IF NOT EXISTS srv_history(id INTEGER PRIMARY KEY AUTOINCREMENT, user_id INTEGER NOT NULL, place TEXT NOT NULL, reason TEXT DEFAULT '', is_home INTEGER DEFAULT 0, ts INTEGER NOT NULL, channel_id INTEGER DEFAULT 0)");
            d.execSQL("CREATE TABLE IF NOT EXISTS srv_requests(id INTEGER PRIMARY KEY AUTOINCREMENT, from_id INTEGER NOT NULL, to_id INTEGER NOT NULL, state TEXT NOT NULL DEFAULT 'pending')");
            d.execSQL("CREATE TABLE IF NOT EXISTS srv_messages(id INTEGER PRIMARY KEY AUTOINCREMENT, from_id INTEGER NOT NULL, to_id INTEGER NOT NULL, text TEXT NOT NULL, ts INTEGER NOT NULL)");
            d.execSQL("CREATE TABLE IF NOT EXISTS srv_matches(id INTEGER PRIMARY KEY AUTOINCREMENT, user_a INTEGER NOT NULL, user_b INTEGER NOT NULL, place TEXT NOT NULL, ts INTEGER NOT NULL, channel_id INTEGER DEFAULT 0, seen_a INTEGER DEFAULT 0, seen_b INTEGER DEFAULT 0)");
            d.execSQL("CREATE TABLE IF NOT EXISTS srv_directory(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT UNIQUE NOT NULL, address TEXT NOT NULL, places TEXT DEFAULT '')");
            d.execSQL("CREATE TABLE IF NOT EXISTS srv_tokens(token TEXT PRIMARY KEY, user_id INTEGER NOT NULL, created_ts INTEGER NOT NULL)");
            d.execSQL("CREATE TABLE IF NOT EXISTS srv_channel_messages(id INTEGER PRIMARY KEY AUTOINCREMENT, channel_id INTEGER NOT NULL, user_id INTEGER NOT NULL, text TEXT NOT NULL, ts INTEGER NOT NULL)");
        } catch (Exception ignored) { }
    }

    private static String hashPw(String pw, String saltHex) {
        try {
            byte[] salt = hexToBytes(saltHex);
            PBEKeySpec spec = new PBEKeySpec(pw.toCharArray(), salt, 60000, 256);
            byte[] hash = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            return bytesToHex(hash);
        } catch (Exception e) {
            return "";
        }
    }

    private static String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format(Locale.US, "%02x", b));
        return sb.toString();
    }

    private static byte[] hexToBytes(String hex) {
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    private static String slugify(String name) {
        return (name == null ? "" : name.trim().toLowerCase(Locale.US).replaceAll("\\s+", " "));
    }

    private static String makeCode(String slug, Set<String> used) {
        StringBuilder letters = new StringBuilder();
        for (int i = 0; i < slug.length(); i++) {
            char c = slug.charAt(i);
            if (Character.isLetter(c)) letters.append(c);
        }
        String prefix = letters.length() >= 3 ? letters.substring(0, 3).toString() : (letters.toString() + "xxx").substring(0, 3);
        int n = 1;
        while (used.contains(prefix + n)) n++;
        return prefix + n;
    }

    private static Long userForToken(String token) {
        if (token == null || token.length() == 0) return null;
        Long known = tokens.get(token);
        if (known != null) return known;
        try {
            Cursor c = db().rawQuery("SELECT user_id FROM srv_tokens WHERE token=?", new String[] { token });
            try {
                if (c.moveToFirst()) {
                    Long id = Long.valueOf(c.getLong(0));
                    tokens.put(token, id);
                    return id;
                }
            } finally { c.close(); }
        } catch (Exception ignored) { }
        return null;
    }

    private static boolean fromThisPhone() { return Boolean.TRUE.equals(LOCAL.get()); }

    private static boolean isMember(SQLiteDatabase d, long userId, long channelId) {
        Cursor c = d.rawQuery("SELECT 1 FROM srv_members WHERE user_id=? AND channel_id=? LIMIT 1",
                new String[] { String.valueOf(userId), String.valueOf(channelId) });
        try { return c.moveToFirst(); } finally { c.close(); }
    }

    private static boolean accepted(SQLiteDatabase d, long a, long b) {
        Cursor c = d.rawQuery("SELECT id FROM srv_requests WHERE state='accepted' AND ((from_id=? AND to_id=?) OR (from_id=? AND to_id=?)) LIMIT 1",
                new String[] { String.valueOf(a), String.valueOf(b), String.valueOf(b), String.valueOf(a) });
        try { return c.moveToFirst(); } finally { c.close(); }
    }

    private static JSONObject route(String method, String path, Map<String, String> query, JSONObject body) {
        try {
            SQLiteDatabase d = db();
            if ("GET".equals(method) && "/health".equals(path)) {
                JSONObject o = ok();
                o.put("service", "fitness-community");
                o.put("version", 3);
                return o;
            }
            if ("GET".equals(method) && "/directory".equals(path)) {
                JSONArray arr = new JSONArray();
                Cursor c = d.rawQuery("SELECT name,address,places FROM srv_directory ORDER BY name", null);
                try {
                    while (c.moveToNext()) {
                        JSONObject e = new JSONObject();
                        e.put("name", c.getString(0));
                        e.put("address", c.getString(1));
                        e.put("places", c.getString(2));
                        e.put("members", 0);
                        arr.put(e);
                    }
                } finally { c.close(); }
                Cursor ch = d.rawQuery("SELECT id,name,code,places FROM srv_channels ORDER BY name", null);
                try {
                    while (ch.moveToNext()) {
                        JSONObject e = new JSONObject();
                        e.put("name", ch.getString(1));
                        e.put("code", ch.getString(2));
                        e.put("address", currentAddress);
                        e.put("places", ch.getString(3) != null && ch.getString(3).length() > 0 ? ch.getString(3) : ch.getString(1));
                        Cursor mc = d.rawQuery("SELECT COUNT(*) FROM srv_members WHERE channel_id=?", new String[] { ch.getString(0) });
                        int members = mc.moveToFirst() ? mc.getInt(0) : 0;
                        mc.close();
                        e.put("members", members);
                        e.put("channel_id", ch.getLong(0));
                        arr.put(e);
                    }
                } finally { ch.close(); }
                JSONObject o = ok();
                o.put("communities", arr);
                return o;
            }
            if ("POST".equals(method) && "/directory/register".equals(path)) {
                String name = body.optString("name", "").trim();
                String address = body.optString("address", "").trim();
                if (name.length() == 0 || address.length() == 0) return err("name and address required");
                android.content.ContentValues cv = new android.content.ContentValues();
                cv.put("name", name);
                cv.put("address", address);
                cv.put("places", body.optString("places", ""));
                d.insertWithOnConflict("srv_directory", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
                return ok();
            }
            if ("POST".equals(method) && "/register".equals(path)) {
                String name = body.optString("name", "").trim();
                String pw = body.optString("password", "");
                if (name.length() < 1 || name.length() > 40 || pw.length() < 4) return err("Name required and password needs 4+ characters.");
                Cursor c = d.rawQuery("SELECT id FROM srv_users WHERE name=?", new String[] { name });
                boolean exists = c.moveToFirst();
                c.close();
                if (exists) {
                    JSONObject o = err("Name already taken — logging you in.");
                    o.put("exists", true);
                    return o;
                }
                byte[] salt = new byte[16];
                new SecureRandom().nextBytes(salt);
                String saltHex = bytesToHex(salt);
                android.content.ContentValues cv = new android.content.ContentValues();
                cv.put("name", name);
                cv.put("pass_hash", hashPw(pw, saltHex));
                cv.put("salt", saltHex);
                cv.put("place", body.optString("place", "").trim());
                long id = d.insert("srv_users", null, cv);
                autoChannelFor(d, id, body.optString("place", "").trim(), name);
                String token = newToken(id);
                JSONObject o = ok();
                o.put("token", token);
                o.put("user_id", id);
                return o;
            }
            if ("POST".equals(method) && "/login".equals(path)) {
                String name = body.optString("name", "").trim();
                String pw = body.optString("password", "");
                Cursor c = d.rawQuery("SELECT id,pass_hash,salt FROM srv_users WHERE name=?", new String[] { name });
                if (!c.moveToFirst()) { c.close(); return err("Wrong name or password."); }
                long id = c.getLong(0);
                String stored = c.getString(1);
                String salt = c.getString(2);
                c.close();
                if (!hashPw(pw, salt).equals(stored)) return err("Wrong name or password.");
                JSONObject o = ok();
                o.put("token", newToken(id));
                o.put("user_id", id);
                return o;
            }

            if ("POST".equals(method) && "/session/claim".equals(path)) {
                if (!fromThisPhone()) return err("This is only available in the app.");
                String name = body.optString("name", "").trim();
                if (name.length() == 0) return err("No name saved.");
                Cursor c = d.rawQuery("SELECT id FROM srv_users WHERE name=?", new String[] { name });
                boolean found = c.moveToFirst();
                long uid = found ? c.getLong(0) : 0;
                c.close();
                if (!found) return err("No account for " + name + " on this phone.");
                JSONObject o = ok();
                o.put("token", newToken(uid));
                o.put("user_id", uid);
                return o;
            }
            Long meBox = userForToken(body.optString("token", query.getOrDefault("token", "")));
            if (meBox == null) return err("Not signed in. Connect again from Places.");
            long me = meBox.longValue();

            if ("POST".equals(method) && "/channels/ensure".equals(path)) {
                String raw = body.optString("name", "").trim().replaceAll("\\s+", " ");
                String slug = slugify(raw);
                if (slug.length() == 0) return err("No place recorded yet — visit a place first.");
                Cursor c = d.rawQuery("SELECT id,name,code,places FROM srv_channels WHERE slug=?", new String[] { slug });
                boolean created = false;
                long cid;
                String chName, code, places;
                if (c.moveToFirst()) {
                    cid = c.getLong(0); chName = c.getString(1); code = c.getString(2); places = c.getString(3);
                    c.close();
                    if (code == null || code.length() == 0) {
                        Set<String> used = usedCodes(d);
                        code = makeCode(slug, used);
                        android.content.ContentValues uv = new android.content.ContentValues();
                        uv.put("code", code);
                        d.update("srv_channels", uv, "id=?", new String[] { String.valueOf(cid) });
                    }
                } else {
                    c.close();
                    Set<String> used = usedCodes(d);
                    code = makeCode(slug, used);
                    places = body.optString("places", "").trim();
                    android.content.ContentValues cv = new android.content.ContentValues();
                    cv.put("slug", slug);
                    cv.put("name", raw.substring(0, Math.min(raw.length(), 120)));
                    cv.put("code", code);
                    cv.put("places", places);
                    cv.put("created_ts", System.currentTimeMillis());
                    cid = d.insertWithOnConflict("srv_channels", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
                    if (cid <= 0) {
                        Cursor c2 = d.rawQuery("SELECT id,name,code,places FROM srv_channels WHERE slug=?", new String[] { slug });
                        c2.moveToFirst();
                        cid = c2.getLong(0); chName = c2.getString(1); code = c2.getString(2); places = c2.getString(3);
                        c2.close();
                        created = false;
                    } else {
                        chName = raw;
                        created = true;
                    }
                }
                android.content.ContentValues mv = new android.content.ContentValues();
                mv.put("user_id", me);
                mv.put("channel_id", cid);
                mv.put("joined_ts", System.currentTimeMillis());
                d.insertWithOnConflict("srv_members", null, mv, SQLiteDatabase.CONFLICT_IGNORE);
                int members = countMembers(d, cid);
                JSONObject chObj = new JSONObject();
                chObj.put("id", cid);
                chObj.put("slug", slug);
                chObj.put("name", chName);
                chObj.put("code", code);
                chObj.put("places", places);
                chObj.put("members", members);
                JSONObject o = ok();
                o.put("created", created);
                o.put("channel", chObj);
                return o;
            }
            if ("POST".equals(method) && "/channels/join".equals(path)) {
                long cid = body.optLong("channel_id", 0);
                android.content.ContentValues mv = new android.content.ContentValues();
                mv.put("user_id", me);
                mv.put("channel_id", cid);
                mv.put("joined_ts", System.currentTimeMillis());
                d.insertWithOnConflict("srv_members", null, mv, SQLiteDatabase.CONFLICT_IGNORE);
                return ok();
            }
            if ("GET".equals(method) && "/channels".equals(path)) {
                JSONArray arr = new JSONArray();
                Cursor c = d.rawQuery("SELECT c.id,c.slug,c.name,c.code,c.places FROM srv_channels c JOIN srv_members cm ON cm.channel_id=c.id WHERE cm.user_id=? ORDER BY c.name",
                        new String[] { String.valueOf(me) });
                try {
                    while (c.moveToNext()) {
                        JSONObject o = new JSONObject();
                        o.put("id", c.getLong(0));
                        o.put("slug", c.getString(1));
                        o.put("name", c.getString(2));
                        o.put("code", c.getString(3));
                        o.put("places", c.getString(4));
                        o.put("members", countMembers(d, c.getLong(0)));
                        arr.put(o);
                    }
                } finally { c.close(); }
                JSONObject o = ok();
                o.put("channels", arr);
                return o;
            }
            if ("POST".equals(method) && "/publish".equals(path)) {
                String place = body.optString("place", "").trim();
                String reason = body.optString("reason", "").trim();
                if (place.length() > 120) place = place.substring(0, 120);
                if (reason.length() > 300) reason = reason.substring(0, 300);
                if (place.length() == 0) return err("No place to share yet.");
                int isHome = body.optBoolean("is_home", false) ? 1 : 0;
                long channelId = body.optLong("channel_id", 0);
                long now = System.currentTimeMillis();
                android.content.ContentValues uv = new android.content.ContentValues();
                uv.put("place", place);
                uv.put("reason", reason);
                uv.put("is_home", isHome);
                uv.put("place_ts", now);
                d.update("srv_users", uv, "id=?", new String[] { String.valueOf(me) });
                if (channelId > 0) {
                    android.content.ContentValues mv = new android.content.ContentValues();
                    mv.put("user_id", me);
                    mv.put("channel_id", channelId);
                    mv.put("joined_ts", now);
                    d.insertWithOnConflict("srv_members", null, mv, SQLiteDatabase.CONFLICT_IGNORE);
                }
                android.content.ContentValues hv = new android.content.ContentValues();
                hv.put("user_id", me);
                hv.put("place", place);
                hv.put("reason", reason);
                hv.put("is_home", isHome);
                hv.put("ts", now);
                hv.put("channel_id", channelId);
                d.insert("srv_history", null, hv);
                JSONArray found = new JSONArray();
                String norm = slugify(place);
                Cursor others = d.rawQuery("SELECT DISTINCT user_id FROM srv_history WHERE user_id<>? AND lower(place)=?",
                        new String[] { String.valueOf(me), norm });
                List<Long> otherIds = new ArrayList<Long>();
                try { while (others.moveToNext()) otherIds.add(others.getLong(0)); } finally { others.close(); }
                for (Long otherId : otherIds) {
                    Cursor last = d.rawQuery("SELECT ts FROM srv_history WHERE user_id=? AND lower(place)=? ORDER BY ts DESC LIMIT 1",
                            new String[] { String.valueOf(otherId), norm });
                    long lastTs = last.moveToFirst() ? last.getLong(0) : 0;
                    last.close();
                    if (lastTs == 0 || Math.abs(now - lastTs) > 2L * 60L * 60L * 1000L) continue;
                    Cursor dupe = d.rawQuery("SELECT id FROM srv_matches WHERE place=? AND ts>? AND ((user_a=? AND user_b=?) OR (user_a=? AND user_b=?))",
                            new String[] { place, String.valueOf(now - 24L * 60L * 60L * 1000L), String.valueOf(me), String.valueOf(otherId), String.valueOf(otherId), String.valueOf(me) });
                    boolean has = dupe.moveToFirst();
                    dupe.close();
                    if (has) continue;
                    android.content.ContentValues mv2 = new android.content.ContentValues();
                    mv2.put("user_a", me);
                    mv2.put("user_b", otherId);
                    mv2.put("place", place);
                    mv2.put("ts", now);
                    mv2.put("channel_id", channelId);
                    d.insert("srv_matches", null, mv2);
                    String otherName = userName(d, otherId);
                    JSONObject fo = new JSONObject();
                    fo.put("with_id", otherId);
                    fo.put("with_name", otherName);
                    fo.put("place", place);
                    found.put(fo);
                }
                JSONObject o = ok();
                o.put("matches", found);
                return o;
            }
            if ("GET".equals(method) && "/people".equals(path)) {
                long channelId = parseLong(query.getOrDefault("channel_id", "0"));
                String place = query.getOrDefault("place", "").trim();
                JSONArray arr = new JSONArray();
                if (channelId > 0) {
                    Cursor c = d.rawQuery("SELECT u.id,u.name,u.place,u.reason,u.is_home FROM srv_users u JOIN srv_members cm ON cm.user_id=u.id AND cm.channel_id=? WHERE u.id<>? ORDER BY u.place_ts DESC LIMIT 200",
                            new String[] { String.valueOf(channelId), String.valueOf(me) });
                    try {
                        while (c.moveToNext()) {
                            JSONObject o = new JSONObject();
                            o.put("id", c.getLong(0));
                            o.put("name", c.getString(1));
                            o.put("place", c.getString(2));
                            o.put("reason", c.getString(3));
                            o.put("is_home", c.getInt(4) != 0);
                            o.put("same_time", false);
                            o.put("shared_count", 0);
                            o.put("channel_id", channelId);
                            arr.put(o);
                        }
                    } finally { c.close(); }
                } else {
                    String norm = slugify(place);
                    Set<String> mine = placeSet(d, me);
                    Cursor c = d.rawQuery("SELECT id,name,place,reason,is_home,place_ts FROM srv_users WHERE id<>? ORDER BY place_ts DESC LIMIT 200",
                            new String[] { String.valueOf(me) });
                    List<JSONObject> rows = new ArrayList<JSONObject>();
                    try {
                        while (c.moveToNext()) {
                            long uid = c.getLong(0);
                            JSONObject entry = latestEntry(d, uid, norm);
                            if (entry == null) continue;
                            JSONObject myEntry = latestEntry(d, me, norm);
                            boolean sameTime = myEntry != null && Math.abs(myEntry.optLong("ts", 0) - entry.optLong("ts", 0)) <= 2L * 60L * 60L * 1000L;
                            Set<String> theirs = placeSet(d, uid);
                            int shared = 0;
                            for (String pName : mine) if (theirs.contains(pName)) shared++;
                            JSONObject o = new JSONObject();
                            o.put("id", uid);
                            o.put("name", c.getString(1));
                            o.put("place", entry.optString("place", ""));
                            o.put("reason", entry.optString("reason", ""));
                            o.put("is_home", entry.optBoolean("is_home", false));
                            o.put("same_time", sameTime);
                            o.put("shared_count", shared);
                            rows.add(o);
                        }
                    } finally { c.close(); }
                    for (JSONObject o : rows) arr.put(o);
                }
                JSONObject o = ok();
                o.put("people", arr);
                return o;
            }
            if ("POST".equals(method) && "/request".equals(path)) {
                long toId = body.optLong("to_id", 0);
                if (toId <= 0 || toId == me) return err("Invalid contact.");
                Cursor c = d.rawQuery("SELECT state FROM srv_requests WHERE from_id=? AND to_id=?", new String[] { String.valueOf(me), String.valueOf(toId) });
                if (c.moveToFirst()) {
                    String state = c.getString(0);
                    c.close();
                    JSONObject o = new JSONObject();
                    o.put("ok", "accepted".equals(state));
                    o.put("message", "accepted".equals(state) ? "Accepted already — you can chat." : "Request already sent.");
                    return o;
                }
                c.close();
                Cursor rev = d.rawQuery("SELECT id FROM srv_requests WHERE from_id=? AND to_id=? AND state='pending'", new String[] { String.valueOf(toId), String.valueOf(me) });
                if (rev.moveToFirst()) {
                    long rid = rev.getLong(0);
                    rev.close();
                    android.content.ContentValues uv = new android.content.ContentValues();
                    uv.put("state", "accepted");
                    d.update("srv_requests", uv, "id=?", new String[] { String.valueOf(rid) });
                    JSONObject o = ok();
                    o.put("message", "You had already asked each other — connected.");
                    return o;
                }
                rev.close();
                android.content.ContentValues cv = new android.content.ContentValues();
                cv.put("from_id", me);
                cv.put("to_id", toId);
                d.insert("srv_requests", null, cv);
                return ok();
            }
            if ("POST".equals(method) && "/request/respond".equals(path)) {
                long rid = body.optLong("request_id", 0);
                boolean accept = body.optBoolean("accept", false);
                Cursor c = d.rawQuery("SELECT id FROM srv_requests WHERE id=? AND to_id=? AND state='pending'", new String[] { String.valueOf(rid), String.valueOf(me) });
                boolean foundRow = c.moveToFirst();
                c.close();
                if (!foundRow) return err("Request not found.");
                android.content.ContentValues uv = new android.content.ContentValues();
                uv.put("state", accept ? "accepted" : "declined");
                d.update("srv_requests", uv, "id=?", new String[] { String.valueOf(rid) });
                return ok();
            }
            if ("GET".equals(method) && "/requests".equals(path)) {
                JSONArray arr = new JSONArray();
                Cursor c = d.rawQuery("SELECT r.id,u.id,u.name FROM srv_requests r JOIN srv_users u ON u.id=r.from_id WHERE r.to_id=? AND r.state='pending' ORDER BY r.id DESC",
                        new String[] { String.valueOf(me) });
                try {
                    while (c.moveToNext()) {
                        JSONObject o = new JSONObject();
                        o.put("id", c.getLong(0));
                        o.put("from_id", c.getLong(1));
                        o.put("from_name", c.getString(2));
                        arr.put(o);
                    }
                } finally { c.close(); }
                JSONObject o = ok();
                o.put("requests", arr);
                return o;
            }
            if ("GET".equals(method) && "/contacts".equals(path)) {
                JSONArray arr = new JSONArray();
                Cursor c = d.rawQuery("SELECT u.id,u.name FROM srv_requests r JOIN srv_users u ON u.id=CASE WHEN r.from_id=? THEN r.to_id ELSE r.from_id END WHERE r.state='accepted' AND (r.from_id=? OR r.to_id=?)",
                        new String[] { String.valueOf(me), String.valueOf(me), String.valueOf(me) });
                try {
                    while (c.moveToNext()) {
                        JSONObject o = new JSONObject();
                        o.put("id", c.getLong(0));
                        o.put("name", c.getString(1));
                        arr.put(o);
                    }
                } finally { c.close(); }
                JSONObject o = ok();
                o.put("contacts", arr);
                return o;
            }
            if ("POST".equals(method) && "/message".equals(path)) {
                long toId = body.optLong("to_id", 0);
                String text = body.optString("text", "").trim();
                if (text.length() > 1000) text = text.substring(0, 1000);
                if (text.length() == 0) return err("Empty message.");
                if (!accepted(d, me, toId)) return err("You can only chat after they accept your request.");
                long now = System.currentTimeMillis();
                android.content.ContentValues cv = new android.content.ContentValues();
                cv.put("from_id", me);
                cv.put("to_id", toId);
                cv.put("text", text);
                cv.put("ts", now);
                long id = d.insert("srv_messages", null, cv);
                JSONObject m = new JSONObject();
                m.put("id", id);
                m.put("from_id", me);
                m.put("to_id", toId);
                m.put("text", text);
                m.put("ts", now);
                JSONObject o = ok();
                o.put("message", m);
                return o;
            }
            if ("POST".equals(method) && "/channel/message".equals(path)) {
                long cid = body.optLong("channel_id", 0);
                String text = body.optString("text", "").trim();
                if (text.length() > 1000) text = text.substring(0, 1000);
                if (text.length() == 0) return err("Empty message.");
                if (!isMember(d, me, cid)) return err("Join the channel first.");
                long now = System.currentTimeMillis();
                android.content.ContentValues cv = new android.content.ContentValues();
                cv.put("channel_id", cid);
                cv.put("user_id", me);
                cv.put("text", text);
                cv.put("ts", now);
                long id = d.insert("srv_channel_messages", null, cv);
                JSONObject m = new JSONObject();
                m.put("id", id);
                m.put("channel_id", cid);
                m.put("from_id", me);
                m.put("from_name", userName(d, me));
                m.put("text", text);
                m.put("ts", now);
                JSONObject o = ok();
                o.put("message", m);
                return o;
            }
            if ("GET".equals(method) && "/channel/messages".equals(path)) {
                long cid = parseLong(query.getOrDefault("channel_id", body.optString("channel_id", "0")));
                long after = parseLong(query.getOrDefault("after", "0"));
                if (!isMember(d, me, cid)) return err("Join the channel first.");
                JSONArray arr = new JSONArray();
                Cursor c = d.rawQuery("SELECT m.id,m.user_id,u.name,m.text,m.ts FROM srv_channel_messages m LEFT JOIN srv_users u ON u.id=m.user_id WHERE m.channel_id=? AND m.ts>? ORDER BY m.ts ASC LIMIT 200",
                        new String[] { String.valueOf(cid), String.valueOf(after) });
                try {
                    while (c.moveToNext()) {
                        JSONObject m = new JSONObject();
                        m.put("id", c.getLong(0));
                        m.put("channel_id", cid);
                        m.put("from_id", c.getLong(1));
                        m.put("from_name", c.isNull(2) ? "Someone" : c.getString(2));
                        m.put("text", c.getString(3));
                        m.put("ts", c.getLong(4));
                        arr.put(m);
                    }
                } finally { c.close(); }
                JSONObject o = ok();
                o.put("messages", arr);
                return o;
            }
            if ("GET".equals(method) && "/messages".equals(path)) {
                long withId = parseLong(query.getOrDefault("with_id", "0"));
                long since = parseLong(query.getOrDefault("since", "0"));
                if (!accepted(d, me, withId)) return err("Chat unlocks after they accept your request.");
                JSONArray arr = new JSONArray();
                Cursor c = d.rawQuery("SELECT id,from_id,to_id,text,ts FROM srv_messages WHERE ts>? AND ((from_id=? AND to_id=?) OR (from_id=? AND to_id=?)) ORDER BY ts ASC LIMIT 200",
                        new String[] { String.valueOf(since), String.valueOf(me), String.valueOf(withId), String.valueOf(withId), String.valueOf(me) });
                try {
                    while (c.moveToNext()) {
                        JSONObject o = new JSONObject();
                        o.put("id", c.getLong(0));
                        o.put("from_id", c.getLong(1));
                        o.put("to_id", c.getLong(2));
                        o.put("text", c.getString(3));
                        o.put("ts", c.getLong(4));
                        arr.put(o);
                    }
                } finally { c.close(); }
                JSONObject o = ok();
                o.put("messages", arr);
                return o;
            }
            if ("GET".equals(method) && "/matches".equals(path)) {
                JSONArray arr = new JSONArray();
                Cursor c = d.rawQuery("SELECT m.id,m.place,m.ts,m.user_a,m.user_b,ua.name,ub.name FROM srv_matches m JOIN srv_users ua ON ua.id=m.user_a JOIN srv_users ub ON ub.id=m.user_b WHERE (m.user_a=? AND m.seen_a=0) OR (m.user_b=? AND m.seen_b=0) ORDER BY m.ts DESC LIMIT 50",
                        new String[] { String.valueOf(me), String.valueOf(me) });
                try {
                    while (c.moveToNext()) {
                        JSONObject o = new JSONObject();
                        o.put("id", c.getLong(0));
                        long ua = c.getLong(3);
                        o.put("with_id", ua == me ? c.getLong(4) : ua);
                        o.put("with_name", ua == me ? c.getString(6) : c.getString(5));
                        o.put("place", c.getString(1));
                        o.put("ts", c.getLong(2));
                        arr.put(o);
                    }
                } finally { c.close(); }
                JSONObject o = ok();
                o.put("matches", arr);
                return o;
            }
            if ("POST".equals(method) && "/matches/ack".equals(path)) {
                long mid = body.optLong("match_id", 0);
                android.content.ContentValues av = new android.content.ContentValues();
                av.put("seen_a", 1);
                d.update("srv_matches", av, "id=? AND user_a=?", new String[] { String.valueOf(mid), String.valueOf(me) });
                android.content.ContentValues bv = new android.content.ContentValues();
                bv.put("seen_b", 1);
                d.update("srv_matches", bv, "id=? AND user_b=?", new String[] { String.valueOf(mid), String.valueOf(me) });
                return ok();
            }
            if ("GET".equals(method) && "/shared".equals(path)) {
                long withId = parseLong(query.getOrDefault("with_id", "0"));
                if (!accepted(d, me, withId)) return err("Shared places unlock after you both accept.");
                Map<String, JSONObject> mine = placeEntries(d, me);
                Map<String, JSONObject> theirs = placeEntries(d, withId);
                JSONArray arr = new JSONArray();
                List<String> keys = new ArrayList<String>();
                for (String k : mine.keySet()) if (theirs.containsKey(k)) keys.add(k);
                Collections.sort(keys);
                for (String k : keys) {
                    JSONObject m = mine.get(k);
                    JSONObject t = theirs.get(k);
                    JSONObject o = new JSONObject();
                    o.put("place", m.optString("place", ""));
                    o.put("my_reason", m.optString("reason", ""));
                    o.put("their_reason", t.optString("reason", ""));
                    o.put("home_for_me", m.optBoolean("is_home", false));
                    o.put("home_for_them", t.optBoolean("is_home", false));
                    o.put("home_for_both", m.optBoolean("is_home", false) && t.optBoolean("is_home", false));
                    long mt = m.optLong("ts", 0);
                    long tt = t.optLong("ts", 0);
                    o.put("same_time", mt > 0 && tt > 0 && Math.abs(mt - tt) <= 2L * 60L * 60L * 1000L);
                    arr.put(o);
                }
                JSONObject o = ok();
                o.put("shared", arr);
                return o;
            }
            return err("Unknown endpoint.");
        } catch (Exception e) {
            return err(e.getMessage() != null ? e.getMessage() : "Server error.");
        }
    }

    private static String newToken(long userId) {
        byte[] b = new byte[24];
        new SecureRandom().nextBytes(b);
        String token = bytesToHex(b);
        tokens.put(token, userId);
        try {
            android.content.ContentValues cv = new android.content.ContentValues();
            cv.put("token", token);
            cv.put("user_id", userId);
            cv.put("created_ts", System.currentTimeMillis() / 1000L);
            db().insertWithOnConflict("srv_tokens", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
        } catch (Exception ignored) { }
        return token;
    }

    private static Set<String> usedCodes(SQLiteDatabase d) {
        Set<String> used = new HashSet<String>();
        Cursor c = d.rawQuery("SELECT code FROM srv_channels WHERE code<>''", null);
        try { while (c.moveToNext()) used.add(c.getString(0)); } finally { c.close(); }
        return used;
    }

    private static int countMembers(SQLiteDatabase d, long channelId) {
        Cursor c = d.rawQuery("SELECT COUNT(*) FROM srv_members WHERE channel_id=?", new String[] { String.valueOf(channelId) });
        try { return c.moveToFirst() ? c.getInt(0) : 0; } finally { c.close(); }
    }

    private static String userName(SQLiteDatabase d, long id) {
        Cursor c = d.rawQuery("SELECT name FROM srv_users WHERE id=?", new String[] { String.valueOf(id) });
        try { return c.moveToFirst() ? c.getString(0) : "Someone"; } finally { c.close(); }
    }

    /** Makes the place channel for a new user and puts them in it. */
    private static void autoChannelFor(SQLiteDatabase d, long userId, String place, String displayName) {
        try {
            String raw = place == null ? "" : place.trim().replaceAll("\\s+", " ");
            String slug = slugify(raw);
            if (slug.length() == 0) return;
            long cid;
            Cursor c = d.rawQuery("SELECT id FROM srv_channels WHERE slug=?", new String[] { slug });
            if (c.moveToFirst()) {
                cid = c.getLong(0);
            } else {
                cid = 0;
            }
            c.close();
            if (cid == 0) {
                Set<String> used = usedCodes(d);
                android.content.ContentValues cv = new android.content.ContentValues();
                cv.put("slug", slug);
                cv.put("name", raw.substring(0, Math.min(raw.length(), 120)));
                cv.put("code", makeCode(slug, used));
                cv.put("places", raw);
                cv.put("created_ts", System.currentTimeMillis());
                cid = d.insertWithOnConflict("srv_channels", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
                if (cid <= 0) {
                    Cursor c2 = d.rawQuery("SELECT id FROM srv_channels WHERE slug=?", new String[] { slug });
                    if (c2.moveToFirst()) cid = c2.getLong(0);
                    c2.close();
                }
            }
            if (cid > 0) {
                android.content.ContentValues mv = new android.content.ContentValues();
                mv.put("user_id", userId);
                mv.put("channel_id", cid);
                mv.put("joined_ts", System.currentTimeMillis());
                d.insertWithOnConflict("srv_members", null, mv, SQLiteDatabase.CONFLICT_IGNORE);
            }
        } catch (Exception ignored) { }
    }

    private static Set<String> placeSet(SQLiteDatabase d, long uid) {
        Set<String> out = new HashSet<String>();
        Cursor c = d.rawQuery("SELECT DISTINCT lower(place) FROM srv_history WHERE user_id=?", new String[] { String.valueOf(uid) });
        try { while (c.moveToNext()) out.add(c.getString(0)); } finally { c.close(); }
        return out;
    }

    private static JSONObject latestEntry(SQLiteDatabase d, long uid, String normSlug) {
        Cursor c = d.rawQuery("SELECT place,reason,is_home,ts FROM srv_history WHERE user_id=? AND lower(place)=? ORDER BY ts DESC LIMIT 1",
                new String[] { String.valueOf(uid), normSlug });
        try {
            if (c.moveToFirst()) {
                JSONObject o = new JSONObject();
                o.put("place", c.getString(0));
                o.put("reason", c.getString(1));
                o.put("is_home", c.getInt(2) != 0);
                o.put("ts", c.getLong(3));
                return o;
            }
        } catch (Exception ignored) { } finally { c.close(); }
        Cursor u = d.rawQuery("SELECT place,reason,is_home,place_ts FROM srv_users WHERE id=?", new String[] { String.valueOf(uid) });
        try {
            if (u.moveToFirst() && u.getString(0) != null && slugify(u.getString(0)).equals(normSlug)) {
                JSONObject o = new JSONObject();
                o.put("place", u.getString(0));
                o.put("reason", u.getString(1));
                o.put("is_home", u.getInt(2) != 0);
                o.put("ts", u.getLong(3));
                return o;
            }
        } catch (Exception ignored) { } finally { u.close(); }
        return null;
    }

    private static Map<String, JSONObject> placeEntries(SQLiteDatabase d, long uid) {
        Map<String, JSONObject> out = new HashMap<String, JSONObject>();
        Cursor c = d.rawQuery("SELECT place,reason,is_home,ts FROM srv_history WHERE user_id=? ORDER BY ts DESC", new String[] { String.valueOf(uid) });
        try {
            while (c.moveToNext()) {
                String key = slugify(c.getString(0));
                if (key.length() == 0 || out.containsKey(key)) continue;
                JSONObject o = new JSONObject();
                try {
                    o.put("place", c.getString(0));
                    o.put("reason", c.getString(1));
                    o.put("is_home", c.getInt(2) != 0);
                    o.put("ts", c.getLong(3));
                } catch (Exception ignored) { }
                out.put(key, o);
            }
        } finally { c.close(); }
        return out;
    }

    private static long parseLong(String s) {
        try { return Long.parseLong(s); } catch (Exception e) { return 0L; }
    }
}
