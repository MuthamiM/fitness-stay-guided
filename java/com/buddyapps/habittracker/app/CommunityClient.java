package com.buddyapps.habittracker.app;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

/**
 * Client for the optional community server (see community-server/server.py in
 * the project). Only place names and reasons are ever sent — never
 * coordinates. Chat is only possible between users who accepted each other's
 * connect request, enforced by the server.
 */
public class CommunityClient {
    /**
     * The main community server (directory of mini servers). The app admin
     * hosts server.py once and sets this address; users never type it.
     * Empty means no main server is configured yet — the app still shows a
     * previously saved mini server as a community.
     */
    public static final String MAIN_SERVER_URL = "";

    public interface Cb {
        void onDone(boolean ok, String message, JSONObject data);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static String base(String server) {
        if (server == null) return "";
        String s = server.trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        if (s.length() == 0) return "";
        if (!s.startsWith("http://") && !s.startsWith("https://")) s = "http://" + s;
        return s;
    }

    private interface Work {
        JSONObject run() throws Exception;
    }

    private static void async(String failMessage, final Work work, final Cb cb) {
        new Thread(new Runnable() {
            @Override public void run() {
                JSONObject data = null;
                String msg = failMessage;
                boolean ok = false;
                try {
                    data = work.run();
                    ok = data != null && data.optBoolean("ok", false);
                    msg = data != null ? data.optString("message", ok ? "" : failMessage) : failMessage;
                } catch (Exception e) {
                    msg = e.getMessage() != null ? e.getMessage() : failMessage;
                }
                final boolean fOk = ok;
                final String fMsg = msg;
                final JSONObject fData = data;
                MAIN.post(new Runnable() {
                    @Override public void run() { if (cb != null) cb.onDone(fOk, fMsg, fData); }
                });
            }
        }).start();
    }

    /** True when the address is this phone, which is answered in-process. */
    private static boolean isLocal(String url) {
        try {
            java.net.URI u = new java.net.URI(url);
            String h = u.getHost();
            if (h == null) return false;
            return h.equals("127.0.0.1") || h.equals("::1") || h.equalsIgnoreCase("localhost");
        } catch (Exception e) {
            return false;
        }
    }

    /** Answers a request for this phone's own channel without any socket. */
    private static JSONObject localCall(String method, String url, JSONObject body) throws Exception {
        java.net.URI u = new java.net.URI(url);
        String path = u.getPath();
        if (path == null || path.length() == 0) path = "/";
        java.util.Map<String, String> query = new java.util.HashMap<String, String>();
        String raw = u.getRawQuery();
        if (raw != null && raw.length() > 0) {
            for (String pair : raw.split("&")) {
                int eq = pair.indexOf('=');
                if (eq < 0) continue;
                query.put(java.net.URLDecoder.decode(pair.substring(0, eq), "UTF-8"),
                        java.net.URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
            }
        }
        return HostService.localCall(method, path, query, body);
    }

    private static JSONObject call(String method, String url, JSONObject body) throws Exception {
        if (isLocal(url)) return localCall(method, url, body);
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(15000);
        conn.setRequestMethod(method);
        conn.setRequestProperty("Accept", "application/json");
        if (body != null) {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            OutputStream os = conn.getOutputStream();
            os.write(body.toString().getBytes("UTF-8"));
            os.close();
        }
        int code = conn.getResponseCode();
        BufferedReader br = new BufferedReader(new InputStreamReader(
                code >= 400 ? conn.getErrorStream() : conn.getInputStream(), "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = br.readLine()) != null) sb.append(line);
        br.close();
        conn.disconnect();
        JSONObject root;
        try {
            root = new JSONObject(sb.toString());
        } catch (Exception e) {
            root = new JSONObject();
            root.put("ok", false);
            root.put("message", "Server error (" + code + ")");
        }
        if (!root.has("ok")) root.put("ok", code >= 200 && code < 300);
        return root;
    }

    /** Community directory from a main (or any mini) server. */
    public static void directory(final String serverUrl, final Cb cb) {
        async("Could not load communities.", new Work() {
            @Override public JSONObject run() throws Exception {
                return call("GET", base(serverUrl) + "/directory", null);
            }
        }, cb);
    }

    public static void register(final String server, final String name, final String password, final Cb cb) {
        register(server, name, password, "", cb);
    }

    public static void register(final String server, final String name, final String password, final String place, final Cb cb) {
        async("Could not reach the community server.", new Work() {
            @Override public JSONObject run() throws Exception {
                JSONObject b = new JSONObject();
                b.put("name", name);
                b.put("password", password);
                b.put("place", place == null ? "" : place);
                return call("POST", base(server) + "/register", b);
            }
        }, cb);
    }

    public static void login(final String server, final String name, final String password, final Cb cb) {
        async("Could not reach the community server.", new Work() {
            @Override public JSONObject run() throws Exception {
                JSONObject b = new JSONObject();
                b.put("name", name);
                b.put("password", password);
                return call("POST", base(server) + "/login", b);
            }
        }, cb);
    }

    public static void publish(final String server, final String token, final String place, final String reason, final boolean isHome, final long channelId, final Cb cb) {
        async("Could not share your destination.", new Work() {
            @Override public JSONObject run() throws Exception {
                JSONObject b = new JSONObject();
                b.put("token", token);
                b.put("place", place);
                b.put("reason", reason == null ? "" : reason);
                b.put("is_home", isHome);
                b.put("channel_id", channelId);
                return call("POST", base(server) + "/publish", b);
            }
        }, cb);
    }

    /** Ensure my location's channel exists (created once by slug, never recreated). */
    public static void ensureChannel(final String server, final String token, final String name, final Cb cb) {
        async("Could not open your channel.", new Work() {
            @Override public JSONObject run() throws Exception {
                JSONObject b = new JSONObject();
                b.put("token", token);
                b.put("name", name);
                return call("POST", base(server) + "/channels/ensure", b);
            }
        }, cb);
    }

    public static void myChannels(final String server, final String token, final Cb cb) {
        async("Could not load your channels.", new Work() {
            @Override public JSONObject run() throws Exception {
                return call("GET", base(server) + "/channels?token=" + enc(token), null);
            }
        }, cb);
    }

    public static void joinChannel(final String server, final String token, final long channelId, final Cb cb) {
        async("Could not join channel.", new Work() {
            @Override public JSONObject run() throws Exception {
                JSONObject b = new JSONObject();
                b.put("token", token);
                b.put("channel_id", channelId);
                return call("POST", base(server) + "/channels/join", b);
            }
        }, cb);
    }

    /** Places both accepted users have shared, with home flags from each side. */
    public static void shared(final String server, final String token, final long withId, final Cb cb) {
        async("Could not load shared places.", new Work() {
            @Override public JSONObject run() throws Exception {
                String url = base(server) + "/shared?token=" + enc(token) + "&with_id=" + withId;
                return call("GET", url, null);
            }
        }, cb);
    }

    public static void people(final String server, final String token, final String place, final Cb cb) {
        people(server, token, place, 0L, cb);
    }

    public static void people(final String server, final String token, final String place, final long channelId, final Cb cb) {
        async("Could not load people.", new Work() {
            @Override public JSONObject run() throws Exception {
                String url = base(server) + "/people?token=" + enc(token) + "&place=" + enc(place) + "&channel_id=" + channelId;
                return call("GET", url, null);
            }
        }, cb);
    }

    /** New same-place-same-time matches for me (unseen ones). */
    public static void matches(final String server, final String token, final Cb cb) {
        async("Could not load matches.", new Work() {
            @Override public JSONObject run() throws Exception {
                return call("GET", base(server) + "/matches?token=" + enc(token), null);
            }
        }, cb);
    }

    public static void ackMatch(final String server, final String token, final long matchId, final Cb cb) {
        async("Could not save match.", new Work() {
            @Override public JSONObject run() throws Exception {
                JSONObject b = new JSONObject();
                b.put("token", token);
                b.put("match_id", matchId);
                return call("POST", base(server) + "/matches/ack", b);
            }
        }, cb);
    }

    public static void sendRequest(final String server, final String token, final long toId, final Cb cb) {
        async("Could not send request.", new Work() {
            @Override public JSONObject run() throws Exception {
                JSONObject b = new JSONObject();
                b.put("token", token);
                b.put("to_id", toId);
                return call("POST", base(server) + "/request", b);
            }
        }, cb);
    }

    public static void myRequests(final String server, final String token, final Cb cb) {
        async("Could not load requests.", new Work() {
            @Override public JSONObject run() throws Exception {
                return call("GET", base(server) + "/requests?token=" + enc(token), null);
            }
        }, cb);
    }

    public static void respond(final String server, final String token, final long requestId, final boolean accept, final Cb cb) {
        async("Could not save your answer.", new Work() {
            @Override public JSONObject run() throws Exception {
                JSONObject b = new JSONObject();
                b.put("token", token);
                b.put("request_id", requestId);
                b.put("accept", accept);
                return call("POST", base(server) + "/request/respond", b);
            }
        }, cb);
    }

    public static void contacts(final String server, final String token, final Cb cb) {
        async("Could not load contacts.", new Work() {
            @Override public JSONObject run() throws Exception {
                return call("GET", base(server) + "/contacts?token=" + enc(token), null);
            }
        }, cb);
    }

    public static void sendMessage(final String server, final String token, final long toId, final String text, final Cb cb) {
        async("Could not send message.", new Work() {
            @Override public JSONObject run() throws Exception {
                JSONObject b = new JSONObject();
                b.put("token", token);
                b.put("to_id", toId);
                b.put("text", text);
                return call("POST", base(server) + "/message", b);
            }
        }, cb);
    }

    public static void messages(final String server, final String token, final long withId, final long since, final Cb cb) {
        async("Could not load messages.", new Work() {
            @Override public JSONObject run() throws Exception {
                String url = base(server) + "/messages?token=" + enc(token) + "&with_id=" + withId + "&since=" + since;
                return call("GET", url, null);
            }
        }, cb);
    }

    /** Signs this phone in again for a saved name, without asking for the password. */
    public static void claimSession(final String server, final String name, final Cb cb) {
        async("Could not sign in again.", new Work() {
            @Override public JSONObject run() throws Exception {
                JSONObject b = new JSONObject();
                b.put("name", name);
                return call("POST", base(server) + "/session/claim", b);
            }
        }, cb);
    }

    /** Send into a place channel (everyone in the channel sees it). */
    public static void sendChannelMessage(final String server, final String token, final long channelId, final String text, final Cb cb) {
        async("Could not send message.", new Work() {
            @Override public JSONObject run() throws Exception {
                JSONObject b = new JSONObject();
                b.put("token", token);
                b.put("channel_id", channelId);
                b.put("text", text);
                return call("POST", base(server) + "/channel/message", b);
            }
        }, cb);
    }

    public static void channelMessages(final String server, final String token, final long channelId, final long since, final Cb cb) {
        async("Could not load the channel chat.", new Work() {
            @Override public JSONObject run() throws Exception {
                String url = base(server) + "/channel/messages?token=" + enc(token) + "&channel_id=" + channelId + "&after=" + since;
                return call("GET", url, null);
            }
        }, cb);
    }

    public static JSONArray arr(JSONObject data, String key) {
        if (data == null) return new JSONArray();
        JSONArray a = data.optJSONArray(key);
        return a == null ? new JSONArray() : a;
    }

    private static String enc(String s) throws Exception {
        return URLEncoder.encode(s == null ? "" : s, "UTF-8");
    }
}
