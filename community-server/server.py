#!/usr/bin/env python3
"""Fitness - Stay Guided community server (standard library only).

Run:  python3 server.py [port]        (default 8765)
Friends connect to http://<this-machine-ip>:8765 from the app:
  Places (full page) -> Community -> server address, display name, password.

Privacy by design:
- Only place NAMES and the reason the user typed are stored/shared.
  Coordinates are never sent by the app and never stored here.
- Chat messages are only accepted/returned between two users who accepted
  each other's connect request (checked on every message call).
- Passwords are hashed with PBKDF2; login tokens are random and revocable
  by restarting (tokens live in memory; users/passwords persist in SQLite).

Endpoints (JSON):
  POST /register {name,password}            -> {ok,token,user_id} | {ok:false,exists:true}
  POST /login    {name,password}            -> {ok,token,user_id}
  POST /publish  {token,place,reason}       -> destination upsert for me
  GET  /people?token=&place=                -> users sharing that place name
  POST /request  {token,to_id}              -> connect request
  GET  /requests?token=                     -> incoming pending requests
  POST /request/respond {token,request_id,accept}
  GET  /contacts?token=                     -> accepted contacts
  POST /message  {token,to_id,text}         -> only if accepted
  GET  /messages?token=&with_id=&since=ms   -> only if accepted

Admin console + device logs (v2.59):
  GET  /admin                               -> web admin console (password sign-in)
  POST /sync {device_id,name,model,...,sleep:[...],walks:[...]} -> upload sleep/walk logs
  GET  /downloads                           -> enabled downloadable files
  GET  /dl/<filename>                       -> download a file (counted with IP + location)
  /admin/api/*                              -> admin JSON API (X-Admin-Token header)

Run: python3 server.py [port] [--admin-pass secret]
"""
import hashlib
import ipaddress
import json
import os
import re
import secrets
import sqlite3
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs

BASE_DIR = os.path.dirname(os.path.abspath(__file__))
DB_PATH = os.path.join(BASE_DIR, "community.db")
DOWNLOADS_DIR = os.path.join(BASE_DIR, "downloads")
ADMIN_HTML_PATH = os.path.join(BASE_DIR, "admin.html")
DEFAULT_ADMIN_PASSWORD = "admin123"
MAX_SYNC_ITEMS = 5000
MAX_UPLOAD_BYTES = 300 * 1024 * 1024
SERVER_ADDRESS = [""]  # set at startup; used so /directory can list this channel
SERVER_NAME = ["Local channel"]  # channel name (admin-set, users cannot rename)
TOKENS = {}  # token -> user_id (memory only)
ADMIN_TOKENS = {}  # admin token -> expiry epoch seconds
ADMIN_ARG_PASS = [""]  # --admin-pass value when given at startup
LOCK = threading.RLock()


def db():
    conn = sqlite3.connect(DB_PATH)
    conn.row_factory = sqlite3.Row
    conn.execute(
        "CREATE TABLE IF NOT EXISTS users ("
        "id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT UNIQUE NOT NULL, "
        "pass_hash TEXT NOT NULL, salt TEXT NOT NULL, place TEXT DEFAULT '', "
        "reason TEXT DEFAULT '', place_ts INTEGER DEFAULT 0)"
    )
    conn.execute(
        "CREATE TABLE IF NOT EXISTS requests ("
        "id INTEGER PRIMARY KEY AUTOINCREMENT, from_id INTEGER NOT NULL, "
        "to_id INTEGER NOT NULL, state TEXT NOT NULL DEFAULT 'pending')"
    )
    conn.execute(
        "CREATE TABLE IF NOT EXISTS publish_history ("
        "id INTEGER PRIMARY KEY AUTOINCREMENT, user_id INTEGER NOT NULL, "
        "place TEXT NOT NULL, reason TEXT DEFAULT '', is_home INTEGER DEFAULT 0, "
        "ts INTEGER NOT NULL)"
    )
    cols = [r[1] for r in conn.execute("PRAGMA table_info(users)").fetchall()]
    if "is_home" not in cols:
        conn.execute("ALTER TABLE users ADD COLUMN is_home INTEGER DEFAULT 0")
    conn.execute(
        "CREATE TABLE IF NOT EXISTS directory ("
        "id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT UNIQUE NOT NULL, "
        "address TEXT NOT NULL, places TEXT DEFAULT '')"
    )
    conn.execute(
        "CREATE TABLE IF NOT EXISTS channels ("
        "id INTEGER PRIMARY KEY AUTOINCREMENT, slug TEXT UNIQUE NOT NULL, "
        "name TEXT NOT NULL, places TEXT DEFAULT '', created_ts INTEGER NOT NULL)"
    )
    conn.execute(
        "CREATE TABLE IF NOT EXISTS channel_members ("
        "user_id INTEGER NOT NULL, channel_id INTEGER NOT NULL, joined_ts INTEGER NOT NULL, "
        "PRIMARY KEY(user_id, channel_id))"
    )
    ccols = [r[1] for r in conn.execute("PRAGMA table_info(channels)").fetchall()]
    if ccols and "code" not in ccols:
        conn.execute("ALTER TABLE channels ADD COLUMN code TEXT DEFAULT ''")
    if ccols:
        used = {r[0] for r in conn.execute("SELECT code FROM channels WHERE code<>''").fetchall()}
        for row in conn.execute("SELECT id,slug FROM channels WHERE code='' OR code IS NULL ORDER BY id").fetchall():
            code = make_code(row["slug"], used)
            conn.execute("UPDATE channels SET code=? WHERE id=?", (code, row["id"]))
            used.add(code)
    for tbl, col in (("publish_history", "channel_id"), ("matches", "channel_id")):
        cols = [r[1] for r in conn.execute(f"PRAGMA table_info({tbl})").fetchall()]
        if tbl in ("publish_history", "matches") and "channel_id" not in cols and cols:
            conn.execute(f"ALTER TABLE {tbl} ADD COLUMN channel_id INTEGER DEFAULT 0")
    conn.execute(
        "CREATE TABLE IF NOT EXISTS matches ("
        "id INTEGER PRIMARY KEY AUTOINCREMENT, user_a INTEGER NOT NULL, "
        "user_b INTEGER NOT NULL, place TEXT NOT NULL, ts INTEGER NOT NULL, "
        "seen_a INTEGER DEFAULT 0, seen_b INTEGER DEFAULT 0)"
    )
    conn.execute(
        "CREATE TABLE IF NOT EXISTS messages ("
        "id INTEGER PRIMARY KEY AUTOINCREMENT, from_id INTEGER NOT NULL, "
        "to_id INTEGER NOT NULL, text TEXT NOT NULL, ts INTEGER NOT NULL)"
    )
    # --- v2.59: admin console, device telemetry, downloads ---
    for col, decl in (
        ("last_ip", "TEXT DEFAULT ''"),
        ("last_seen", "INTEGER DEFAULT 0"),
        ("created_ts", "INTEGER DEFAULT 0"),
        ("blocked", "INTEGER DEFAULT 0"),
        ("login_count", "INTEGER DEFAULT 0"),
        ("device_id", "TEXT DEFAULT ''"),
        ("user_agent", "TEXT DEFAULT ''"),
    ):
        ensure_col(conn, "users", col, decl)
    conn.execute(
        "CREATE TABLE IF NOT EXISTS settings ("
        "key TEXT PRIMARY KEY, value TEXT DEFAULT '')"
    )
    conn.execute(
        "CREATE TABLE IF NOT EXISTS ip_geo ("
        "ip TEXT PRIMARY KEY, city TEXT DEFAULT '', region TEXT DEFAULT '', "
        "country TEXT DEFAULT '', isp TEXT DEFAULT '', lat REAL DEFAULT 0, "
        "lon REAL DEFAULT 0, ts INTEGER DEFAULT 0, ok INTEGER DEFAULT 0)"
    )
    conn.execute(
        "CREATE TABLE IF NOT EXISTS events ("
        "id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, kind TEXT NOT NULL, "
        "user_id INTEGER DEFAULT 0, device_id TEXT DEFAULT '', ip TEXT DEFAULT '', "
        "detail TEXT DEFAULT '')"
    )
    conn.execute("CREATE INDEX IF NOT EXISTS idx_events_ts ON events(ts)")
    conn.execute(
        "CREATE TABLE IF NOT EXISTS devices ("
        "device_id TEXT PRIMARY KEY, name TEXT DEFAULT '', model TEXT DEFAULT '', "
        "manufacturer TEXT DEFAULT '', android TEXT DEFAULT '', app_version TEXT DEFAULT '', "
        "ip TEXT DEFAULT '', user_id INTEGER DEFAULT 0, created_ts INTEGER DEFAULT 0, "
        "last_seen INTEGER DEFAULT 0, blocked INTEGER DEFAULT 0, home_place TEXT DEFAULT '')"
    )
    conn.execute(
        "CREATE TABLE IF NOT EXISTS sleep_logs ("
        "id INTEGER PRIMARY KEY AUTOINCREMENT, device_id TEXT NOT NULL, day TEXT NOT NULL, "
        "bed INTEGER DEFAULT 0, wake INTEGER DEFAULT 0, minutes INTEGER DEFAULT 0, "
        "source INTEGER DEFAULT 0, snore_count INTEGER DEFAULT 0, snore_max_db REAL DEFAULT 0, "
        "snore_avg_db REAL DEFAULT 0, body_moves INTEGER DEFAULT 0, body_move_max REAL DEFAULT 0, "
        "place_name TEXT DEFAULT '', place_address TEXT DEFAULT '', lat REAL DEFAULT 0, "
        "lon REAL DEFAULT 0, ip TEXT DEFAULT '', updated_ts INTEGER DEFAULT 0, "
        "UNIQUE(device_id, day))"
    )
    conn.execute(
        "CREATE TABLE IF NOT EXISTS walk_logs ("
        "id INTEGER PRIMARY KEY AUTOINCREMENT, device_id TEXT NOT NULL, day TEXT DEFAULT '', "
        "start_ts INTEGER DEFAULT 0, end_ts INTEGER DEFAULT 0, duration_min INTEGER DEFAULT 0, "
        "distance_m REAL DEFAULT 0, home_dist_m REAL DEFAULT 0, label TEXT DEFAULT '', "
        "place_name TEXT DEFAULT '', place_address TEXT DEFAULT '', start_lat REAL DEFAULT 0, "
        "start_lon REAL DEFAULT 0, end_lat REAL DEFAULT 0, end_lon REAL DEFAULT 0, "
        "ip TEXT DEFAULT '', updated_ts INTEGER DEFAULT 0, UNIQUE(device_id, start_ts))"
    )
    conn.execute(
        "CREATE TABLE IF NOT EXISTS downloads ("
        "id INTEGER PRIMARY KEY AUTOINCREMENT, filename TEXT UNIQUE NOT NULL, "
        "title TEXT DEFAULT '', version TEXT DEFAULT '', size INTEGER DEFAULT 0, "
        "enabled INTEGER DEFAULT 1, uploaded_ts INTEGER DEFAULT 0, count INTEGER DEFAULT 0)"
    )
    conn.execute(
        "CREATE TABLE IF NOT EXISTS download_events ("
        "id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, filename TEXT NOT NULL, "
        "ip TEXT DEFAULT '', user_agent TEXT DEFAULT '', device_id TEXT DEFAULT '', "
        "count INTEGER DEFAULT 1)"
    )
    conn.commit()
    return conn


def ensure_col(conn, table, col, decl):
    try:
        cols = [r[1] for r in conn.execute(f"PRAGMA table_info({table})").fetchall()]
        if cols and col not in cols:
            conn.execute(f"ALTER TABLE {table} ADD COLUMN {col} {decl}")
    except Exception:
        pass


def hash_pw(password, salt_hex):
    salt = bytes.fromhex(salt_hex)
    return hashlib.pbkdf2_hmac("sha256", password.encode(), salt, 120000).hex()


def make_code(slug, used):
    letters = "".join(ch for ch in slug if ch.isalpha())
    prefix = (letters[:3] or "chn").ljust(3, "x")
    n = 1
    while f"{prefix}{n}" in used:
        n += 1
    return f"{prefix}{n}"


def slugify(name):
    return " ".join(str(name or "").strip().lower().split())


def user_for_token(token):
    uid = TOKENS.get(token or "")
    if not uid:
        return None
    conn = db()
    try:
        return conn.execute("SELECT * FROM users WHERE id=?", (uid,)).fetchone()
    finally:
        conn.close()


def accepted(conn, a, b):
    row = conn.execute(
        "SELECT id FROM requests WHERE state='accepted' AND "
        "((from_id=? AND to_id=?) OR (from_id=? AND to_id=?)) LIMIT 1",
        (a, b, b, a),
    ).fetchone()
    return row is not None


# ---------------------------------------------------------------------------
# Admin console helpers: admin auth, IP geolocation, activity log
# ---------------------------------------------------------------------------

def _hash_admin(pw, salt_hex):
    return hashlib.pbkdf2_hmac("sha256", pw.encode(), bytes.fromhex(salt_hex), 120000).hex()


def set_admin_password(pw):
    salt = secrets.token_hex(16)
    value = salt + ":" + _hash_admin(pw, salt)
    conn = db()
    try:
        conn.execute(
            "INSERT INTO settings(key,value) VALUES('admin_pass',?) "
            "ON CONFLICT(key) DO UPDATE SET value=excluded.value", (value,))
        conn.commit()
    finally:
        conn.close()


def init_admin_password():
    conn = db()
    try:
        row = conn.execute("SELECT value FROM settings WHERE key='admin_pass'").fetchone()
    finally:
        conn.close()
    if ADMIN_ARG_PASS[0]:
        set_admin_password(ADMIN_ARG_PASS[0])
    elif not row:
        set_admin_password(DEFAULT_ADMIN_PASSWORD)


def check_admin_password(pw):
    if not pw:
        return False
    conn = db()
    try:
        row = conn.execute("SELECT value FROM settings WHERE key='admin_pass'").fetchone()
    finally:
        conn.close()
    if not row or ":" not in (row["value"] or ""):
        return False
    salt, expected = row["value"].split(":", 1)
    try:
        return secrets.compare_digest(_hash_admin(pw, salt), expected)
    except Exception:
        return False


def admin_token_valid(token):
    exp = ADMIN_TOKENS.get(token or "")
    if not exp:
        return False
    if exp < time.time():
        ADMIN_TOKENS.pop(token, None)
        return False
    return True


def issue_admin_token():
    tok = secrets.token_urlsafe(32)
    ADMIN_TOKENS[tok] = time.time() + 7 * 24 * 3600
    return tok


def client_ip(handler):
    xff = handler.headers.get("X-Forwarded-For", "")
    ip = xff.split(",")[0].strip() if xff else handler.client_address[0]
    if ip.startswith("::ffff:"):
        ip = ip[7:]
    return ip[:64]


def geo_bucket(ip):
    try:
        addr = ipaddress.ip_address((ip or "").strip())
        if (addr.is_private or addr.is_loopback or addr.is_link_local
                or addr.is_reserved or addr.is_multicast or addr.is_unspecified):
            return "local"
    except Exception:
        return "none"
    return "public"


def lookup_geo(ip):
    empty = {"city": "", "region": "", "country": "", "isp": "", "lat": 0.0, "lon": 0.0, "ok": 0}
    kind = geo_bucket(ip)
    if kind == "none":
        return empty
    if kind == "local":
        return {"city": "Local network", "region": "", "country": "", "isp": "LAN",
                "lat": 0.0, "lon": 0.0, "ok": 1}
    headers = {"User-Agent": "FitnessStayGuided/1.0"}
    try:
        url = ("http://ip-api.com/json/" + urllib.parse.quote(ip)
               + "?fields=status,country,regionName,city,isp,lat,lon")
        req = urllib.request.Request(url, headers=headers)
        with urllib.request.urlopen(req, timeout=2.5) as resp:
            o = json.loads(resp.read().decode("utf-8", "replace"))
        if o.get("status") == "success":
            return {"city": o.get("city") or "", "region": o.get("regionName") or "",
                    "country": o.get("country") or "", "isp": o.get("isp") or "",
                    "lat": float(o.get("lat") or 0), "lon": float(o.get("lon") or 0), "ok": 1}
    except Exception:
        pass
    try:
        url = "https://ipwho.is/" + urllib.parse.quote(ip)
        req = urllib.request.Request(url, headers=headers)
        with urllib.request.urlopen(req, timeout=2.5) as resp:
            o = json.loads(resp.read().decode("utf-8", "replace"))
        if o.get("success"):
            conn_info = o.get("connection") or {}
            return {"city": o.get("city") or "", "region": o.get("region") or "",
                    "country": o.get("country") or "", "isp": conn_info.get("isp") or "",
                    "lat": float(o.get("latitude") or 0), "lon": float(o.get("longitude") or 0), "ok": 1}
    except Exception:
        pass
    return empty


def geo_for(conn, ip):
    """Resolve + cache an IP's approximate location. Never raises."""
    ip = (ip or "").strip()[:64]
    empty = {"city": "", "region": "", "country": "", "isp": "", "lat": 0.0, "lon": 0.0, "ok": 0}
    if not ip:
        return empty
    now = int(time.time())
    try:
        row = conn.execute("SELECT * FROM ip_geo WHERE ip=?", (ip,)).fetchone()
        if row:
            fresh = (row["ok"] and now - (row["ts"] or 0) < 30 * 86400) or (
                not row["ok"] and now - (row["ts"] or 0) < 86400)
            if fresh:
                return {"city": row["city"] or "", "region": row["region"] or "",
                        "country": row["country"] or "", "isp": row["isp"] or "",
                        "lat": float(row["lat"] or 0), "lon": float(row["lon"] or 0),
                        "ok": int(row["ok"] or 0)}
        g = lookup_geo(ip)
        conn.execute(
            "INSERT INTO ip_geo(ip,city,region,country,isp,lat,lon,ts,ok) VALUES(?,?,?,?,?,?,?,?,?) "
            "ON CONFLICT(ip) DO UPDATE SET city=excluded.city,region=excluded.region,"
            "country=excluded.country,isp=excluded.isp,lat=excluded.lat,lon=excluded.lon,"
            "ts=excluded.ts,ok=excluded.ok",
            (ip, g["city"], g["region"], g["country"], g["isp"], g["lat"], g["lon"], now, g["ok"]),
        )
        conn.commit()
        return g
    except Exception:
        return empty


def geo_fields(conn, ip):
    g = geo_for(conn, ip)
    return {
        "ip_city": g["city"], "ip_region": g["region"], "ip_country": g["country"],
        "ip_isp": g["isp"], "ip_lat": g["lat"], "ip_lon": g["lon"],
    }


def log_event(conn, kind, ip="", user_id=0, device_id="", detail=""):
    try:
        conn.execute(
            "INSERT INTO events(ts,kind,user_id,device_id,ip,detail) VALUES(?,?,?,?,?,?)",
            (int(time.time() * 1000), str(kind)[:40], int(user_id or 0), str(device_id or "")[:80],
             str(ip or "")[:64], str(detail or "")[:400]),
        )
        conn.commit()
    except Exception:
        pass


def touch_user(conn, uid, ip, user_agent=""):
    try:
        conn.execute(
            "UPDATE users SET last_seen=?, last_ip=?, user_agent=? WHERE id=?",
            (int(time.time() * 1000), str(ip or "")[:64], str(user_agent or "")[:300], uid),
        )
        conn.commit()
    except Exception:
        pass


def sanitize_filename(name):
    base = os.path.basename(str(name or "").replace("\\", "/")).strip()
    base = re.sub(r"[^A-Za-z0-9._ ()+-]", "_", base)
    base = base.strip(". ")
    return base[:120]


def clamp_text(v, n):
    if v is None:
        return ""
    return str(v).strip()[:n]


def to_int(v, default=0, lo=-10**15, hi=10**15):
    try:
        return max(lo, min(hi, int(float(v))))
    except Exception:
        return default


def to_float(v, default=0.0):
    try:
        f = float(v)
        if f != f or f in (float("inf"), float("-inf")):
            return default
        return f
    except Exception:
        return default


def csv_line(vals):
    out = []
    for v in vals:
        s = "" if v is None else str(v)
        if any(c in s for c in ',"\r\n'):
            s = '"' + s.replace('"', '""') + '"'
        out.append(s)
    return ",".join(out) + "\r\n"


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def send_json(self, code, obj):
        body = json.dumps(obj).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def send_html(self, html, code=200):
        body = html.encode("utf-8") if isinstance(html, str) else html
        self.send_response(code)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def send_csv(self, filename, text):
        body = text.encode("utf-8-sig")
        self.send_response(200)
        self.send_header("Content-Type", "text/csv; charset=utf-8")
        self.send_header("Content-Disposition", 'attachment; filename="' + filename + '"')
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def read_raw(self):
        try:
            n = int(self.headers.get("Content-Length") or 0)
        except Exception:
            n = 0
        if n <= 0:
            return b""
        return self.rfile.read(n)

    def parse_json(self, raw):
        try:
            return json.loads(raw.decode("utf-8")) if raw else {}
        except Exception:
            return {}

    def read_body(self):
        return self.parse_json(self.read_raw())

    def admin_ok(self, qs=None, body=None, token_arg=None):
        tok = self.headers.get("X-Admin-Token") or token_arg or ""
        if not tok and qs:
            tok = (qs.get("token") or [""])[0]
        if not tok and isinstance(body, dict):
            tok = body.get("token") or ""
        return admin_token_valid(tok)

    def admin_denied(self):
        return self.send_json(401, {"ok": False, "message": "Admin sign-in required."})

    def do_POST(self):
        parsed = urlparse(self.path)
        path = parsed.path
        qs = parse_qs(parsed.query)
        raw = self.read_raw()
        ip = client_ip(self)
        ua = self.headers.get("User-Agent", "")
        is_upload = path == "/admin/api/downloads/upload"
        body = {} if is_upload else self.parse_json(raw)
        with LOCK:
            # --- admin API (POST) ---
            if path == "/admin/api/login":
                pw = str(body.get("password") or "")
                if not check_admin_password(pw):
                    time.sleep(0.4)
                    return self.send_json(401, {"ok": False, "message": "Wrong admin password."})
                token = issue_admin_token()
                conn = db()
                try:
                    log_event(conn, "admin_login", ip, 0, "", "Admin signed in")
                finally:
                    conn.close()
                return self.send_json(200, {"ok": True, "token": token})
            if path.startswith("/admin/api/"):
                if not self.admin_ok(qs, body):
                    return self.admin_denied()
                return self.handle_admin_post(path, qs, body, raw, ip, ua)

            # --- device log sync (public with device_id; links account when token valid) ---
            if path == "/sync":
                return self.handle_sync(body, ip, ua)

            if path == "/register":
                name = str(body.get("name") or "").strip()
                pw = str(body.get("password") or "")
                if len(name) < 1 or len(name) > 40 or len(pw) < 4:
                    return self.send_json(200, {"ok": False, "message": "Name required and password needs 4+ characters."})
                conn = db()
                try:
                    if conn.execute("SELECT id FROM users WHERE name=?", (name,)).fetchone():
                        return self.send_json(200, {"ok": False, "exists": True, "message": "Name already taken — logging you in."})
                    salt = secrets.token_hex(16)
                    now_ms = int(time.time() * 1000)
                    cur = conn.execute(
                        "INSERT INTO users(name,pass_hash,salt,last_ip,last_seen,created_ts,login_count,user_agent) VALUES(?,?,?,?,?,?,?,?)",
                        (name, hash_pw(pw, salt), salt, ip, now_ms, now_ms, 1, ua[:300]),
                    )
                    conn.commit()
                    uid = cur.lastrowid
                    log_event(conn, "register", ip, uid, str(body.get("device_id") or ""), "New account: " + name)
                finally:
                    conn.close()
                token = secrets.token_urlsafe(24)
                TOKENS[token] = uid
                return self.send_json(200, {"ok": True, "token": token, "user_id": uid})
            if path == "/login":
                name = str(body.get("name") or "").strip()
                pw = str(body.get("password") or "")
                conn = db()
                try:
                    row = conn.execute("SELECT * FROM users WHERE name=?", (name,)).fetchone()
                    if row and row["blocked"]:
                        return self.send_json(200, {"ok": False, "blocked": True, "message": "This account has been blocked."})
                    if not row or hash_pw(pw, row["salt"]) != row["pass_hash"]:
                        log_event(conn, "login_failed", ip, row["id"] if row else 0, "", "Wrong password for " + name)
                        return self.send_json(200, {"ok": False, "message": "Wrong name or password."})
                    conn.execute(
                        "UPDATE users SET last_ip=?, last_seen=?, login_count=COALESCE(login_count,0)+1, "
                        "user_agent=?, device_id=CASE WHEN ?<>'' THEN ? ELSE device_id END WHERE id=?",
                        (ip, int(time.time() * 1000), ua[:300], str(body.get("device_id") or ""),
                         str(body.get("device_id") or "")[:80], row["id"]),
                    )
                    conn.commit()
                    log_event(conn, "login", ip, row["id"], str(body.get("device_id") or ""), "Signed in: " + name)
                finally:
                    conn.close()
                token = secrets.token_urlsafe(24)
                TOKENS[token] = row["id"]
                return self.send_json(200, {"ok": True, "token": token, "user_id": row["id"]})

            if path == "/directory/register":
                name = str(body.get("name") or "").strip()[:80]
                address = str(body.get("address") or "").strip()[:200]
                places = str(body.get("places") or "").strip()[:500]
                if not name or not address:
                    return self.send_json(200, {"ok": False, "message": "name and address required"})
                conn = db()
                try:
                    conn.execute(
                        "INSERT INTO directory(name,address,places) VALUES(?,?,?) "
                        "ON CONFLICT(name) DO UPDATE SET address=excluded.address, places=excluded.places",
                        (name, address, places),
                    )
                    conn.commit()
                finally:
                    conn.close()
                return self.send_json(200, {"ok": True})

            me = user_for_token(body.get("token"))
            if not me:
                return self.send_json(200, {"ok": False, "message": "Not signed in. Connect again from Places."})
            if me["blocked"]:
                return self.send_json(200, {"ok": False, "blocked": True, "message": "This account has been blocked."})
            conn = db()
            try:
                touch_user(conn, me["id"], ip, ua)
                if path == "/channels/ensure":
                    raw_name = " ".join(str(body.get("name") or "").strip().split())
                    slug = slugify(raw_name)
                    if not slug:
                        return self.send_json(200, {"ok": False, "message": "No place recorded yet — visit a place first."})
                    places = str(body.get("places") or "").strip()[:500]
                    existing = conn.execute("SELECT * FROM channels WHERE slug=?", (slug,)).fetchone()
                    created = False
                    if not existing:
                        used_codes = {r[0] for r in conn.execute("SELECT code FROM channels WHERE code<>''").fetchall()}
                        code = make_code(slug, used_codes)
                        conn.execute(
                            "INSERT OR IGNORE INTO channels(slug,name,code,places,created_ts) VALUES(?,?,?,?,?)",
                            (slug, raw_name[:120], code, places, int(time.time() * 1000)),
                        )
                        conn.commit()
                        existing = conn.execute("SELECT * FROM channels WHERE slug=?", (slug,)).fetchone()
                        created = True
                    elif not existing["code"]:
                        used_codes = {r[0] for r in conn.execute("SELECT code FROM channels WHERE code<>''").fetchall()}
                        code = make_code(slug, used_codes)
                        conn.execute("UPDATE channels SET code=? WHERE id=?", (code, existing["id"]))
                        conn.commit()
                        existing = conn.execute("SELECT * FROM channels WHERE slug=?", (slug,)).fetchone()
                    conn.execute(
                        "INSERT OR IGNORE INTO channel_members(user_id,channel_id,joined_ts) VALUES(?,?,?)",
                        (me["id"], existing["id"], int(time.time() * 1000)),
                    )
                    conn.commit()
                    members = conn.execute("SELECT COUNT(*) FROM channel_members WHERE channel_id=?", (existing["id"],)).fetchone()[0]
                    return self.send_json(200, {"ok": True, "created": created, "channel": {"id": existing["id"], "slug": existing["slug"], "name": existing["name"], "code": existing["code"], "places": existing["places"], "members": members}})
                if path == "/channels/join":
                    cid = int(body.get("channel_id") or 0)
                    ch = conn.execute("SELECT * FROM channels WHERE id=?", (cid,)).fetchone()
                    if not ch:
                        return self.send_json(200, {"ok": False, "message": "Channel not found."})
                    conn.execute(
                        "INSERT OR IGNORE INTO channel_members(user_id,channel_id,joined_ts) VALUES(?,?,?)",
                        (me["id"], cid, int(time.time() * 1000)),
                    )
                    conn.commit()
                    return self.send_json(200, {"ok": True})
                if path == "/publish":
                    place = str(body.get("place") or "").strip()[:120]
                    reason = str(body.get("reason") or "").strip()[:300]
                    if not place:
                        return self.send_json(200, {"ok": False, "message": "No place to share yet."})
                    is_home = 1 if body.get("is_home") else 0
                    now_ms = int(time.time() * 1000)
                    conn.execute(
                        "UPDATE users SET place=?, reason=?, place_ts=?, is_home=? WHERE id=?",
                        (place, reason, now_ms, is_home, me["id"]),
                    )
                    channel_id = int(body.get("channel_id") or 0)
                    if channel_id:
                        conn.execute(
                            "INSERT OR IGNORE INTO channel_members(user_id,channel_id,joined_ts) VALUES(?,?,?)",
                            (me["id"], channel_id, now_ms),
                        )
                    conn.execute(
                        "INSERT INTO publish_history(user_id,place,reason,is_home,ts,channel_id) VALUES(?,?,?,?,?,?)",
                        (me["id"], place, reason, is_home, now_ms, channel_id),
                    )
                    conn.commit()
                    # Same place at (about) the same time -> match both users.
                    found = []
                    norm = place.strip().lower()
                    others = conn.execute(
                        "SELECT DISTINCT user_id FROM publish_history WHERE user_id<>? AND lower(place)=?",
                        (me["id"], norm),
                    ).fetchall()
                    for o in others:
                        last = conn.execute(
                            "SELECT ts FROM publish_history WHERE user_id=? AND lower(place)=? ORDER BY ts DESC LIMIT 1",
                            (o["user_id"], norm),
                        ).fetchone()
                        if not last or abs(now_ms - last["ts"]) > 2 * 60 * 60 * 1000:
                            continue
                        dupe = conn.execute(
                            "SELECT id FROM matches WHERE place=? AND ts>? AND "
                            "((user_a=? AND user_b=?) OR (user_a=? AND user_b=?))",
                            (place, now_ms - 24 * 60 * 60 * 1000, me["id"], o["user_id"], o["user_id"], me["id"]),
                        ).fetchone()
                        if dupe:
                            continue
                        other = conn.execute("SELECT name FROM users WHERE id=?", (o["user_id"],)).fetchone()
                        conn.execute(
                            "INSERT INTO matches(user_a,user_b,place,ts,channel_id) VALUES(?,?,?,?,?)",
                            (me["id"], o["user_id"], place, now_ms, channel_id),
                        )
                        conn.commit()
                        found.append({"with_id": o["user_id"], "with_name": other["name"] if other else "Someone", "place": place})
                    log_event(conn, "publish", ip, me["id"], "", place + (" — " + reason if reason else ""))
                    return self.send_json(200, {"ok": True, "matches": found})
                if path == "/matches/ack":
                    mid = int(body.get("match_id") or 0)
                    conn.execute("UPDATE matches SET seen_a=1 WHERE id=? AND user_a=?", (mid, me["id"]))
                    conn.execute("UPDATE matches SET seen_b=1 WHERE id=? AND user_b=?", (mid, me["id"]))
                    conn.commit()
                    return self.send_json(200, {"ok": True})
                if path == "/request":
                    to_id = int(body.get("to_id") or 0)
                    if to_id <= 0 or to_id == me["id"]:
                        return self.send_json(200, {"ok": False, "message": "Invalid contact."})
                    existing = conn.execute(
                        "SELECT state FROM requests WHERE from_id=? AND to_id=?",
                        (me["id"], to_id),
                    ).fetchone()
                    if existing:
                        msg = "Accepted already — you can chat." if existing["state"] == "accepted" else "Request already sent."
                        return self.send_json(200, {"ok": existing["state"] == "accepted", "message": msg})
                    reverse = conn.execute(
                        "SELECT id FROM requests WHERE from_id=? AND to_id=? AND state='pending'",
                        (to_id, me["id"]),
                    ).fetchone()
                    if reverse:
                        conn.execute("UPDATE requests SET state='accepted' WHERE id=?", (reverse["id"],))
                        conn.commit()
                        return self.send_json(200, {"ok": True, "message": "You had already asked each other — connected."})
                    conn.execute("INSERT INTO requests(from_id,to_id) VALUES(?,?)", (me["id"], to_id))
                    conn.commit()
                    return self.send_json(200, {"ok": True})
                if path == "/request/respond":
                    rid = int(body.get("request_id") or 0)
                    accept = bool(body.get("accept"))
                    row = conn.execute(
                        "SELECT * FROM requests WHERE id=? AND to_id=? AND state='pending'",
                        (rid, me["id"]),
                    ).fetchone()
                    if not row:
                        return self.send_json(200, {"ok": False, "message": "Request not found."})
                    conn.execute(
                        "UPDATE requests SET state=? WHERE id=?",
                        ("accepted" if accept else "declined", rid),
                    )
                    conn.commit()
                    return self.send_json(200, {"ok": True})
                if path == "/message":
                    to_id = int(body.get("to_id") or 0)
                    text = str(body.get("text") or "").strip()[:1000]
                    if not text:
                        return self.send_json(200, {"ok": False, "message": "Empty message."})
                    if not accepted(conn, me["id"], to_id):
                        return self.send_json(200, {"ok": False, "message": "You can only chat after they accept your request."})
                    ts = int(time.time() * 1000)
                    cur = conn.execute(
                        "INSERT INTO messages(from_id,to_id,text,ts) VALUES(?,?,?,?)",
                        (me["id"], to_id, text, ts),
                    )
                    conn.commit()
                    log_event(conn, "message", ip, me["id"], "", "Message to user #" + str(to_id))
                    return self.send_json(200, {"ok": True, "message": {"id": cur.lastrowid, "from_id": me["id"], "to_id": to_id, "text": text, "ts": ts}})
                return self.send_json(404, {"ok": False, "message": "Unknown endpoint."})
            finally:
                conn.close()

    # --- device telemetry sync ---

    def handle_sync(self, body, ip, ua):
        with LOCK:
            device_id = clamp_text(body.get("device_id"), 80)
            if len(device_id) < 6:
                return self.send_json(200, {"ok": False, "message": "device_id required."})
            conn = db()
            try:
                dev = conn.execute("SELECT * FROM devices WHERE device_id=?", (device_id,)).fetchone()
                if dev and dev["blocked"]:
                    return self.send_json(200, {"ok": False, "blocked": True, "message": "This device has been blocked."})
                uid = 0
                tok = str(body.get("token") or "")
                if tok and TOKENS.get(tok):
                    u = conn.execute("SELECT id,blocked FROM users WHERE id=?", (TOKENS[tok],)).fetchone()
                    if u and not u["blocked"]:
                        uid = u["id"]
                now = int(time.time() * 1000)
                name = clamp_text(body.get("name"), 80)
                model = clamp_text(body.get("model"), 80)
                manuf = clamp_text(body.get("manufacturer"), 80)
                android = clamp_text(body.get("android"), 40)
                ver = clamp_text(body.get("app_version"), 40)
                home = clamp_text(body.get("home_place"), 160)
                conn.execute(
                    "INSERT INTO devices(device_id,name,model,manufacturer,android,app_version,ip,user_id,created_ts,last_seen,home_place) "
                    "VALUES(?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT(device_id) DO UPDATE SET "
                    "name=CASE WHEN excluded.name<>'' THEN excluded.name ELSE devices.name END, "
                    "model=CASE WHEN excluded.model<>'' THEN excluded.model ELSE devices.model END, "
                    "manufacturer=CASE WHEN excluded.manufacturer<>'' THEN excluded.manufacturer ELSE devices.manufacturer END, "
                    "android=CASE WHEN excluded.android<>'' THEN excluded.android ELSE devices.android END, "
                    "app_version=CASE WHEN excluded.app_version<>'' THEN excluded.app_version ELSE devices.app_version END, "
                    "ip=excluded.ip, user_id=CASE WHEN excluded.user_id<>0 THEN excluded.user_id ELSE devices.user_id END, "
                    "last_seen=excluded.last_seen, "
                    "home_place=CASE WHEN excluded.home_place<>'' THEN excluded.home_place ELSE devices.home_place END",
                    (device_id, name, model, manuf, android, ver, ip, uid, now, now, home),
                )
                sleep_rows = body.get("sleep") or []
                if not isinstance(sleep_rows, list):
                    sleep_rows = []
                walk_rows = body.get("walks") or []
                if not isinstance(walk_rows, list):
                    walk_rows = []
                n_sleep = 0
                for s in sleep_rows[:MAX_SYNC_ITEMS]:
                    if not isinstance(s, dict):
                        continue
                    day = clamp_text(s.get("day"), 10)
                    if not re.match(r"^\d{4}-\d{2}-\d{2}$", day):
                        continue
                    bed = to_int(s.get("bed"), 0, 0, 1439)
                    wake = to_int(s.get("wake"), 0, 0, 1439)
                    minutes = to_int(s.get("minutes"), 0, 0, 1440)
                    conn.execute(
                        "INSERT INTO sleep_logs(device_id,day,bed,wake,minutes,source,snore_count,snore_max_db,"
                        "snore_avg_db,body_moves,body_move_max,place_name,place_address,lat,lon,ip,updated_ts) "
                        "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) "
                        "ON CONFLICT(device_id,day) DO UPDATE SET bed=excluded.bed,wake=excluded.wake,"
                        "minutes=excluded.minutes,source=excluded.source,snore_count=excluded.snore_count,"
                        "snore_max_db=excluded.snore_max_db,snore_avg_db=excluded.snore_avg_db,"
                        "body_moves=excluded.body_moves,body_move_max=excluded.body_move_max,"
                        "place_name=CASE WHEN excluded.place_name<>'' THEN excluded.place_name ELSE sleep_logs.place_name END,"
                        "place_address=CASE WHEN excluded.place_address<>'' THEN excluded.place_address ELSE sleep_logs.place_address END,"
                        "lat=CASE WHEN excluded.lat<>0 OR excluded.lon<>0 THEN excluded.lat ELSE sleep_logs.lat END,"
                        "lon=CASE WHEN excluded.lat<>0 OR excluded.lon<>0 THEN excluded.lon ELSE sleep_logs.lon END,"
                        "ip=excluded.ip,updated_ts=excluded.updated_ts",
                        (device_id, day, bed, wake, minutes, to_int(s.get("source"), 0, 0, 1),
                         to_int(s.get("snore_count"), 0, 0, 10**6),
                         round(to_float(s.get("snore_max_db")), 2), round(to_float(s.get("snore_avg_db")), 2),
                         to_int(s.get("body_moves"), 0, 0, 10**6), round(to_float(s.get("body_move_max")), 3),
                         clamp_text(s.get("place_name"), 160), clamp_text(s.get("place_address"), 400),
                         to_float(s.get("lat")), to_float(s.get("lon")), ip,
                         to_int(s.get("updated_ts"), now, 0)),
                    )
                    n_sleep += 1
                n_walk = 0
                for w in walk_rows[:MAX_SYNC_ITEMS]:
                    if not isinstance(w, dict):
                        continue
                    start_ts = to_int(w.get("start_ts"), 0, 0)
                    if start_ts <= 0:
                        continue
                    end_ts = to_int(w.get("end_ts"), start_ts, 0)
                    day = clamp_text(w.get("day"), 10)
                    dur = to_int(w.get("duration_min"), max(1, int(round((end_ts - start_ts) / 60000.0))), 0, 10**6)
                    conn.execute(
                        "INSERT INTO walk_logs(device_id,day,start_ts,end_ts,duration_min,distance_m,home_dist_m,"
                        "label,place_name,place_address,start_lat,start_lon,end_lat,end_lon,ip,updated_ts) "
                        "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) "
                        "ON CONFLICT(device_id,start_ts) DO UPDATE SET day=excluded.day,end_ts=excluded.end_ts,"
                        "duration_min=excluded.duration_min,distance_m=excluded.distance_m,"
                        "home_dist_m=excluded.home_dist_m,label=excluded.label,"
                        "place_name=CASE WHEN excluded.place_name<>'' THEN excluded.place_name ELSE walk_logs.place_name END,"
                        "place_address=CASE WHEN excluded.place_address<>'' THEN excluded.place_address ELSE walk_logs.place_address END,"
                        "start_lat=CASE WHEN excluded.start_lat<>0 OR excluded.start_lon<>0 THEN excluded.start_lat ELSE walk_logs.start_lat END,"
                        "start_lon=CASE WHEN excluded.start_lat<>0 OR excluded.start_lon<>0 THEN excluded.start_lon ELSE walk_logs.start_lon END,"
                        "end_lat=CASE WHEN excluded.end_lat<>0 OR excluded.end_lon<>0 THEN excluded.end_lat ELSE walk_logs.end_lat END,"
                        "end_lon=CASE WHEN excluded.end_lat<>0 OR excluded.end_lon<>0 THEN excluded.end_lon ELSE walk_logs.end_lon END,"
                        "ip=excluded.ip,updated_ts=excluded.updated_ts",
                        (device_id, day, start_ts, end_ts, dur, round(to_float(w.get("distance_m")), 1),
                         round(to_float(w.get("home_dist_m")), 1), clamp_text(w.get("label"), 120),
                         clamp_text(w.get("place_name"), 160), clamp_text(w.get("place_address"), 400),
                         to_float(w.get("start_lat")), to_float(w.get("start_lon")),
                         to_float(w.get("end_lat")), to_float(w.get("end_lon")), ip,
                         to_int(w.get("updated_ts"), now, 0)),
                    )
                    n_walk += 1
                conn.commit()
                log_event(conn, "sync", ip, uid, device_id,
                          f"{n_sleep} sleep, {n_walk} walk logs from {name or model or device_id}")
                return self.send_json(200, {"ok": True, "server_ts": now})
            except Exception as e:
                return self.send_json(500, {"ok": False, "message": "Sync failed: " + str(e)})
            finally:
                conn.close()

    # --- admin API (POST) ---

    def handle_admin_post(self, path, qs, body, raw, ip, ua):
        with LOCK:
            conn = db()
            try:
                if path == "/admin/api/logout":
                    tok = self.headers.get("X-Admin-Token") or ""
                    ADMIN_TOKENS.pop(tok, None)
                    return self.send_json(200, {"ok": True})
                if path == "/admin/api/password":
                    if not check_admin_password(str(body.get("current") or "")):
                        return self.send_json(200, {"ok": False, "message": "Current password is wrong."})
                    new_pw = str(body.get("new") or "")
                    if len(new_pw) < 6:
                        return self.send_json(200, {"ok": False, "message": "New password needs 6+ characters."})
                    set_admin_password(new_pw)
                    log_event(conn, "admin_password", ip, 0, "", "Admin password changed")
                    return self.send_json(200, {"ok": True})
                if path == "/admin/api/users/action":
                    uid = to_int(body.get("id"), 0, 1)
                    action = str(body.get("action") or "")
                    row = conn.execute("SELECT * FROM users WHERE id=?", (uid,)).fetchone()
                    if not row:
                        return self.send_json(200, {"ok": False, "message": "User not found."})
                    if action == "block":
                        conn.execute("UPDATE users SET blocked=1 WHERE id=?", (uid,))
                        detail = "Blocked user " + row["name"]
                    elif action == "unblock":
                        conn.execute("UPDATE users SET blocked=0 WHERE id=?", (uid,))
                        detail = "Unblocked user " + row["name"]
                    elif action == "delete":
                        for sql in (
                            "DELETE FROM requests WHERE from_id=? OR to_id=?",
                            "DELETE FROM messages WHERE from_id=? OR to_id=?",
                            "DELETE FROM publish_history WHERE user_id=?",
                            "DELETE FROM channel_members WHERE user_id=?",
                        ):
                            if sql.count("?") == 1:
                                conn.execute(sql, (uid,))
                            else:
                                conn.execute(sql, (uid, uid))
                        conn.execute("DELETE FROM matches WHERE user_a=? OR user_b=?", (uid, uid))
                        conn.execute("DELETE FROM users WHERE id=?", (uid,))
                        conn.execute("UPDATE devices SET user_id=0 WHERE user_id=?", (uid,))
                        detail = "Deleted user " + row["name"]
                    else:
                        return self.send_json(200, {"ok": False, "message": "Unknown action."})
                    conn.commit()
                    log_event(conn, "admin_user", ip, uid, "", detail)
                    return self.send_json(200, {"ok": True, "message": detail})
                if path == "/admin/api/devices/action":
                    did = clamp_text(body.get("device_id"), 80)
                    action = str(body.get("action") or "")
                    dev = conn.execute("SELECT * FROM devices WHERE device_id=?", (did,)).fetchone()
                    if not dev:
                        return self.send_json(200, {"ok": False, "message": "Device not found."})
                    label = dev["name"] or dev["model"] or did
                    if action == "block":
                        conn.execute("UPDATE devices SET blocked=1 WHERE device_id=?", (did,))
                        detail = "Blocked device " + label
                    elif action == "unblock":
                        conn.execute("UPDATE devices SET blocked=0 WHERE device_id=?", (did,))
                        detail = "Unblocked device " + label
                    elif action == "clear_logs":
                        conn.execute("DELETE FROM sleep_logs WHERE device_id=?", (did,))
                        conn.execute("DELETE FROM walk_logs WHERE device_id=?", (did,))
                        detail = "Cleared logs for device " + label
                    elif action == "delete":
                        conn.execute("DELETE FROM sleep_logs WHERE device_id=?", (did,))
                        conn.execute("DELETE FROM walk_logs WHERE device_id=?", (did,))
                        conn.execute("DELETE FROM devices WHERE device_id=?", (did,))
                        detail = "Deleted device " + label
                    else:
                        return self.send_json(200, {"ok": False, "message": "Unknown action."})
                    conn.commit()
                    log_event(conn, "admin_device", ip, 0, did, detail)
                    return self.send_json(200, {"ok": True, "message": detail})
                if path == "/admin/api/downloads/upload":
                    filename = sanitize_filename((qs.get("name") or [""])[0] or body.get("name") or "")
                    if not filename:
                        return self.send_json(200, {"ok": False, "message": "A file name is required."})
                    if len(raw) <= 0:
                        return self.send_json(200, {"ok": False, "message": "Choose a file to upload."})
                    if len(raw) > MAX_UPLOAD_BYTES:
                        return self.send_json(200, {"ok": False, "message": "File is too large (max 300 MB)."})
                    title = clamp_text((qs.get("title") or [""])[0] or body.get("title"), 120)
                    version = clamp_text((qs.get("version") or [""])[0] or body.get("version"), 40)
                    os.makedirs(DOWNLOADS_DIR, exist_ok=True)
                    dest = os.path.join(DOWNLOADS_DIR, filename)
                    with open(dest, "wb") as f:
                        f.write(raw)
                    now = int(time.time() * 1000)
                    existing = conn.execute("SELECT * FROM downloads WHERE filename=?", (filename,)).fetchone()
                    if existing:
                        conn.execute(
                            "UPDATE downloads SET size=?, enabled=1, uploaded_ts=?, "
                            "title=CASE WHEN ?<>'' THEN ? ELSE title END, "
                            "version=CASE WHEN ?<>'' THEN ? ELSE version END WHERE filename=?",
                            (len(raw), now, title, title, version, version, filename),
                        )
                    else:
                        conn.execute(
                            "INSERT INTO downloads(filename,title,version,size,enabled,uploaded_ts,count) "
                            "VALUES(?,?,?,?,1,?,0)",
                            (filename, title or filename, version, len(raw), now),
                        )
                    conn.commit()
                    log_event(conn, "admin_download", ip, 0, "", "Uploaded " + filename + " (" + str(len(raw)) + " bytes)")
                    row = conn.execute("SELECT * FROM downloads WHERE filename=?", (filename,)).fetchone()
                    return self.send_json(200, {"ok": True, "file": dict(row)})
                if path == "/admin/api/downloads/action":
                    fid = to_int(body.get("id"), 0, 1)
                    action = str(body.get("action") or "")
                    row = conn.execute("SELECT * FROM downloads WHERE id=?", (fid,)).fetchone()
                    if not row:
                        return self.send_json(200, {"ok": False, "message": "File not found."})
                    if action == "enable":
                        conn.execute("UPDATE downloads SET enabled=1 WHERE id=?", (fid,))
                        detail = "Enabled download " + row["filename"]
                    elif action == "disable":
                        conn.execute("UPDATE downloads SET enabled=0 WHERE id=?", (fid,))
                        detail = "Disabled download " + row["filename"]
                    elif action == "delete":
                        conn.execute("DELETE FROM downloads WHERE id=?", (fid,))
                        try:
                            fp = os.path.join(DOWNLOADS_DIR, row["filename"])
                            if os.path.isfile(fp):
                                os.remove(fp)
                        except Exception:
                            pass
                        detail = "Deleted download " + row["filename"]
                    elif action == "update":
                        title = clamp_text(body.get("title"), 120)
                        version = clamp_text(body.get("version"), 40)
                        conn.execute("UPDATE downloads SET title=?, version=? WHERE id=?",
                                     (title or row["title"], version, fid))
                        detail = "Updated download " + row["filename"]
                    else:
                        return self.send_json(200, {"ok": False, "message": "Unknown action."})
                    conn.commit()
                    log_event(conn, "admin_download", ip, 0, "", detail)
                    return self.send_json(200, {"ok": True, "message": detail})
                return self.send_json(404, {"ok": False, "message": "Unknown endpoint."})
            finally:
                conn.close()

    # --- admin API (GET) ---

    def handle_admin_get(self, path, qs, ip):
        with LOCK:
            conn = db()
            try:
                if path == "/admin/api/me":
                    return self.send_json(200, {"ok": True, "service": "fitness-community", "version": 3})
                if path == "/admin/api/overview":
                    def one(sql, args=()):
                        r = conn.execute(sql, args).fetchone()
                        return r[0] if r and r[0] is not None else 0
                    now_ms = int(time.time() * 1000)
                    day_start = int(time.mktime(time.localtime()[:3] + (0, 0, 0, 0, 0, -1)) * 1000)
                    users = one("SELECT COUNT(*) FROM users")
                    devices = one("SELECT COUNT(*) FROM devices")
                    sleep_logs = one("SELECT COUNT(*) FROM sleep_logs")
                    walk_logs = one("SELECT COUNT(*) FROM walk_logs")
                    dl_files = one("SELECT COUNT(*) FROM downloads")
                    dl_total = one("SELECT COALESCE(SUM(count),0) FROM downloads")
                    dl_events = one("SELECT COUNT(*) FROM download_events")
                    dl_today = one("SELECT COALESCE(SUM(count),0) FROM download_events WHERE ts>=?", (day_start,))
                    active24 = one("SELECT COUNT(*) FROM devices WHERE last_seen>=?", (now_ms - 86400000,))
                    blocked_users = one("SELECT COUNT(*) FROM users WHERE blocked=1")
                    blocked_devices = one("SELECT COUNT(*) FROM devices WHERE blocked=1")
                    recent_events = []
                    for r in conn.execute(
                        "SELECT e.*, COALESCE(u.name,'') AS user_name FROM events e "
                        "LEFT JOIN users u ON u.id=e.user_id ORDER BY e.id DESC LIMIT 12").fetchall():
                        d = dict(r)
                        d.update(geo_fields(conn, d.get("ip", "")))
                        recent_events.append(d)
                    recent_sleep = []
                    for r in conn.execute(
                        "SELECT s.*, COALESCE(d.name,'') AS device_name, COALESCE(d.model,'') AS device_model, "
                        "COALESCE(u.name,'') AS user_name, COALESCE(d.ip,'') AS device_ip FROM sleep_logs s "
                        "LEFT JOIN devices d ON d.device_id=s.device_id LEFT JOIN users u ON u.id=d.user_id "
                        "ORDER BY s.updated_ts DESC, s.day DESC LIMIT 8").fetchall():
                        d = dict(r)
                        d.update(geo_fields(conn, d["ip"] or d.get("device_ip", "")))
                        recent_sleep.append(d)
                    recent_walks = []
                    for r in conn.execute(
                        "SELECT w.*, COALESCE(d.name,'') AS device_name, COALESCE(d.model,'') AS device_model, "
                        "COALESCE(u.name,'') AS user_name, COALESCE(d.ip,'') AS device_ip FROM walk_logs w "
                        "LEFT JOIN devices d ON d.device_id=w.device_id LEFT JOIN users u ON u.id=d.user_id "
                        "ORDER BY w.start_ts DESC LIMIT 8").fetchall():
                        d = dict(r)
                        d.update(geo_fields(conn, d["ip"] or d.get("device_ip", "")))
                        recent_walks.append(d)
                    top_places = []
                    for r in conn.execute(
                        "SELECT place_name AS place, COUNT(*) AS n FROM ("
                        "SELECT place_name FROM sleep_logs WHERE place_name<>'' UNION ALL "
                        "SELECT place_name FROM walk_logs WHERE place_name<>'') GROUP BY place_name "
                        "ORDER BY n DESC LIMIT 8").fetchall():
                        top_places.append({"place": r["place"], "n": r["n"]})
                    days = []
                    for i in range(6, -1, -1):
                        t = time.localtime(time.time() - i * 86400)
                        d0 = int(time.mktime((t.tm_year, t.tm_mon, t.tm_mday, 0, 0, 0, 0, 0, -1)) * 1000)
                        d1 = d0 + 86400000
                        label = time.strftime("%Y-%m-%d", t)
                        days.append({
                            "day": label,
                            "downloads": one("SELECT COALESCE(SUM(count),0) FROM download_events WHERE ts>=? AND ts<?", (d0, d1)),
                            "sleep": one("SELECT COUNT(*) FROM sleep_logs WHERE updated_ts>=? AND updated_ts<?", (d0, d1)),
                            "walks": one("SELECT COUNT(*) FROM walk_logs WHERE updated_ts>=? AND updated_ts<?", (d0, d1)),
                        })
                    return self.send_json(200, {
                        "ok": True,
                        "stats": {
                            "users": users, "devices": devices, "active_24h": active24,
                            "sleep_logs": sleep_logs, "walk_logs": walk_logs,
                            "downloads": dl_total, "download_files": dl_files, "download_events": dl_events,
                            "downloads_today": dl_today, "blocked_users": blocked_users,
                            "blocked_devices": blocked_devices,
                        },
                        "recent_events": recent_events, "recent_sleep": recent_sleep,
                        "recent_walks": recent_walks, "top_places": top_places, "days": days,
                    })
                if path == "/admin/api/users":
                    q = clamp_text((qs.get("q") or [""])[0], 80).lower()
                    rows = conn.execute("SELECT * FROM users ORDER BY COALESCE(last_seen,0) DESC, id DESC LIMIT 500").fetchall()
                    out = []
                    for r in rows:
                        d = dict(r)
                        d.pop("pass_hash", None)
                        d.pop("salt", None)
                        d["blocked"] = bool(r["blocked"])
                        if q and q not in (str(r["name"]) + " " + str(r["place"] or "") + " " + str(r["last_ip"] or "")).lower():
                            continue
                        d.update(geo_fields(conn, r["last_ip"] or ""))
                        dev = None
                        if r["device_id"]:
                            dev = conn.execute("SELECT device_id,name,model,app_version,last_seen FROM devices WHERE device_id=?",
                                               (r["device_id"],)).fetchone()
                        if not dev:
                            dev = conn.execute("SELECT device_id,name,model,app_version,last_seen FROM devices WHERE user_id=? ORDER BY last_seen DESC LIMIT 1",
                                               (r["id"],)).fetchone()
                        d["device"] = dict(dev) if dev else None
                        d["sleep_count"] = conn.execute(
                            "SELECT COUNT(*) FROM sleep_logs WHERE device_id IN (SELECT device_id FROM devices WHERE user_id=?)",
                            (r["id"],)).fetchone()[0]
                        d["walk_count"] = conn.execute(
                            "SELECT COUNT(*) FROM walk_logs WHERE device_id IN (SELECT device_id FROM devices WHERE user_id=?)",
                            (r["id"],)).fetchone()[0]
                        out.append(d)
                    return self.send_json(200, {"ok": True, "users": out})
                if path == "/admin/api/devices":
                    q = clamp_text((qs.get("q") or [""])[0], 80).lower()
                    rows = conn.execute(
                        "SELECT d.*, COALESCE(u.name,'') AS user_name FROM devices d LEFT JOIN users u ON u.id=d.user_id "
                        "ORDER BY d.last_seen DESC LIMIT 500").fetchall()
                    out = []
                    for r in rows:
                        if q and q not in (str(r["device_id"]) + " " + str(r["name"] or "") + " " + str(r["model"] or "") + " " + str(r["ip"] or "")).lower():
                            continue
                        d = dict(r)
                        d["blocked"] = bool(r["blocked"])
                        d.update(geo_fields(conn, r["ip"] or ""))
                        d["sleep_count"] = conn.execute("SELECT COUNT(*) FROM sleep_logs WHERE device_id=?", (r["device_id"],)).fetchone()[0]
                        d["walk_count"] = conn.execute("SELECT COUNT(*) FROM walk_logs WHERE device_id=?", (r["device_id"],)).fetchone()[0]
                        out.append(d)
                    return self.send_json(200, {"ok": True, "devices": out})
                if path == "/admin/api/sleep":
                    q = clamp_text((qs.get("q") or [""])[0], 80).lower()
                    dev_filter = clamp_text((qs.get("device_id") or [""])[0], 80)
                    limit = to_int((qs.get("limit") or ["300"])[0], 300, 1, 1000)
                    rows = conn.execute(
                        "SELECT s.*, COALESCE(d.name,'') AS device_name, COALESCE(d.model,'') AS device_model, "
                        "COALESCE(u.name,'') AS user_name, COALESCE(d.ip,'') AS device_ip, COALESCE(d.home_place,'') AS home_place "
                        "FROM sleep_logs s LEFT JOIN devices d ON d.device_id=s.device_id "
                        "LEFT JOIN users u ON u.id=d.user_id ORDER BY s.day DESC, s.updated_ts DESC LIMIT ?",
                        (limit * 3 if q else limit,)).fetchall()
                    out = []
                    for r in rows:
                        if dev_filter and r["device_id"] != dev_filter:
                            continue
                        d = dict(r)
                        if q and q not in (" ".join(str(d.get(k) or "") for k in (
                                "device_name", "device_model", "user_name", "device_id", "place_name",
                                "place_address", "ip", "day"))).lower():
                            continue
                        d.update(geo_fields(conn, d["ip"] or d.get("device_ip", "")))
                        out.append(d)
                        if len(out) >= limit:
                            break
                    return self.send_json(200, {"ok": True, "logs": out})
                if path == "/admin/api/walks":
                    q = clamp_text((qs.get("q") or [""])[0], 80).lower()
                    dev_filter = clamp_text((qs.get("device_id") or [""])[0], 80)
                    limit = to_int((qs.get("limit") or ["300"])[0], 300, 1, 1000)
                    rows = conn.execute(
                        "SELECT w.*, COALESCE(d.name,'') AS device_name, COALESCE(d.model,'') AS device_model, "
                        "COALESCE(u.name,'') AS user_name, COALESCE(d.ip,'') AS device_ip, COALESCE(d.home_place,'') AS home_place "
                        "FROM walk_logs w LEFT JOIN devices d ON d.device_id=w.device_id "
                        "LEFT JOIN users u ON u.id=d.user_id ORDER BY w.start_ts DESC LIMIT ?",
                        (limit * 3 if q else limit,)).fetchall()
                    out = []
                    for r in rows:
                        if dev_filter and r["device_id"] != dev_filter:
                            continue
                        d = dict(r)
                        if q and q not in (" ".join(str(d.get(k) or "") for k in (
                                "device_name", "device_model", "user_name", "device_id", "place_name",
                                "place_address", "label", "ip", "day"))).lower():
                            continue
                        d.update(geo_fields(conn, d["ip"] or d.get("device_ip", "")))
                        out.append(d)
                        if len(out) >= limit:
                            break
                    return self.send_json(200, {"ok": True, "logs": out})
                if path == "/admin/api/downloads":
                    files = []
                    for r in conn.execute("SELECT * FROM downloads ORDER BY uploaded_ts DESC, id DESC").fetchall():
                        d = dict(r)
                        d["enabled"] = bool(r["enabled"])
                        d["file_exists"] = os.path.isfile(os.path.join(DOWNLOADS_DIR, r["filename"]))
                        files.append(d)
                    events = []
                    for r in conn.execute(
                        "SELECT * FROM download_events ORDER BY id DESC LIMIT 80").fetchall():
                        d = dict(r)
                        d.update(geo_fields(conn, d["ip"] or ""))
                        events.append(d)
                    return self.send_json(200, {"ok": True, "files": files, "events": events})
                if path == "/admin/api/events":
                    kind = clamp_text((qs.get("kind") or [""])[0], 40)
                    limit = to_int((qs.get("limit") or ["200"])[0], 200, 1, 1000)
                    sql = ("SELECT e.*, COALESCE(u.name,'') AS user_name, "
                           "COALESCE((SELECT name FROM devices d WHERE d.device_id=e.device_id),'') AS device_name "
                           "FROM events e LEFT JOIN users u ON u.id=e.user_id ")
                    args = []
                    if kind:
                        sql += "WHERE e.kind=? "
                        args.append(kind)
                    sql += "ORDER BY e.id DESC LIMIT ?"
                    args.append(limit)
                    out = []
                    for r in conn.execute(sql, tuple(args)).fetchall():
                        d = dict(r)
                        d.update(geo_fields(conn, d["ip"] or ""))
                        out.append(d)
                    return self.send_json(200, {"ok": True, "events": out})
                if path == "/admin/api/export":
                    typ = (qs.get("type") or [""])[0]
                    if typ == "sleep":
                        text = csv_line(["day", "user", "device", "device_id", "bed_min", "wake_min", "minutes",
                                         "source", "snore_count", "snore_max_db", "snore_avg_db", "body_moves",
                                         "body_move_max", "place_name", "place_address", "ip", "ip_city",
                                         "ip_region", "ip_country", "updated_ts"])
                        for r in conn.execute(
                            "SELECT s.*, COALESCE(u.name,'') AS user_name, COALESCE(d.name,'') AS device_name, "
                            "COALESCE(d.ip,'') AS device_ip FROM sleep_logs s "
                            "LEFT JOIN devices d ON d.device_id=s.device_id LEFT JOIN users u ON u.id=d.user_id "
                            "ORDER BY s.day DESC").fetchall():
                            g = geo_for(conn, r["ip"] or r["device_ip"])
                            text += csv_line([r["day"], r["user_name"], r["device_name"], r["device_id"],
                                              r["bed"], r["wake"], r["minutes"], r["source"], r["snore_count"],
                                              r["snore_max_db"], r["snore_avg_db"], r["body_moves"],
                                              r["body_move_max"], r["place_name"], r["place_address"],
                                              r["ip"] or r["device_ip"], g["city"], g["region"], g["country"],
                                              r["updated_ts"]])
                        return self.send_csv("sleep_logs.csv", text)
                    if typ == "walks":
                        text = csv_line(["day", "user", "device", "device_id", "start_ts", "end_ts", "duration_min",
                                         "distance_m", "home_dist_m", "label", "place_name", "place_address",
                                         "start_lat", "start_lon", "end_lat", "end_lon", "ip", "ip_city",
                                         "ip_region", "ip_country", "updated_ts"])
                        for r in conn.execute(
                            "SELECT w.*, COALESCE(u.name,'') AS user_name, COALESCE(d.name,'') AS device_name, "
                            "COALESCE(d.ip,'') AS device_ip FROM walk_logs w "
                            "LEFT JOIN devices d ON d.device_id=w.device_id LEFT JOIN users u ON u.id=d.user_id "
                            "ORDER BY w.start_ts DESC").fetchall():
                            g = geo_for(conn, r["ip"] or r["device_ip"])
                            text += csv_line([r["day"], r["user_name"], r["device_name"], r["device_id"],
                                              r["start_ts"], r["end_ts"], r["duration_min"], r["distance_m"],
                                              r["home_dist_m"], r["label"], r["place_name"], r["place_address"],
                                              r["start_lat"], r["start_lon"], r["end_lat"], r["end_lon"],
                                              r["ip"] or r["device_ip"], g["city"], g["region"], g["country"],
                                              r["updated_ts"]])
                        return self.send_csv("walk_logs.csv", text)
                    if typ == "users":
                        text = csv_line(["id", "name", "place", "reason", "is_home", "blocked", "last_ip",
                                         "ip_city", "ip_region", "ip_country", "ip_isp", "login_count",
                                         "created_ts", "last_seen"])
                        for r in conn.execute("SELECT * FROM users ORDER BY id").fetchall():
                            g = geo_for(conn, r["last_ip"] or "")
                            text += csv_line([r["id"], r["name"], r["place"], r["reason"], r["is_home"],
                                              r["blocked"], r["last_ip"], g["city"], g["region"], g["country"],
                                              g["isp"], r["login_count"], r["created_ts"], r["last_seen"]])
                        return self.send_csv("users.csv", text)
                    if typ == "downloads":
                        text = csv_line(["ts", "filename", "ip", "ip_city", "ip_region", "ip_country",
                                         "user_agent", "count"])
                        for r in conn.execute("SELECT * FROM download_events ORDER BY id DESC").fetchall():
                            g = geo_for(conn, r["ip"] or "")
                            text += csv_line([r["ts"], r["filename"], r["ip"], g["city"], g["region"],
                                              g["country"], r["user_agent"], r["count"]])
                        return self.send_csv("download_events.csv", text)
                    return self.send_json(400, {"ok": False, "message": "Unknown export type."})
                return self.send_json(404, {"ok": False, "message": "Unknown endpoint."})
            finally:
                conn.close()

    def do_GET(self):
        parsed = urlparse(self.path)
        path = parsed.path
        qs = parse_qs(parsed.query)
        ip = client_ip(self)
        ua = self.headers.get("User-Agent", "")
        if path in ("/admin", "/admin/"):
            try:
                with open(ADMIN_HTML_PATH, "r", encoding="utf-8") as f:
                    return self.send_html(f.read())
            except Exception:
                return self.send_html("<h1>Admin console</h1><p>admin.html is missing next to server.py.</p>", 500)
        if path == "/downloads":
            with LOCK:
                conn = db()
                try:
                    files = [dict(r) for r in conn.execute(
                        "SELECT filename,title,version,size,uploaded_ts,count FROM downloads "
                        "WHERE enabled=1 ORDER BY uploaded_ts DESC").fetchall()]
                    return self.send_json(200, {"ok": True, "files": files})
                finally:
                    conn.close()
        if path.startswith("/dl/"):
            filename = sanitize_filename(urllib.parse.unquote(path[4:]))
            if not filename:
                return self.send_json(404, {"ok": False, "message": "File not found."})
            with LOCK:
                conn = db()
                try:
                    row = conn.execute("SELECT * FROM downloads WHERE filename=? AND enabled=1", (filename,)).fetchone()
                    fp = os.path.join(DOWNLOADS_DIR, filename)
                    if not row or not os.path.isfile(fp):
                        return self.send_json(404, {"ok": False, "message": "File not found."})
                    now = int(time.time() * 1000)
                    conn.execute("UPDATE downloads SET count=COALESCE(count,0)+1 WHERE id=?", (row["id"],))
                    conn.execute(
                        "INSERT INTO download_events(ts,filename,ip,user_agent,count) VALUES(?,?,?,?,1)",
                        (now, filename, ip, ua[:400]),
                    )
                    conn.commit()
                    log_event(conn, "download", ip, 0, "", "Downloaded " + filename)
                    with open(fp, "rb") as f:
                        data = f.read()
                finally:
                    conn.close()
            self.send_response(200)
            ctype = "application/vnd.android.package-archive" if filename.lower().endswith(".apk") else "application/octet-stream"
            self.send_header("Content-Type", ctype)
            self.send_header("Content-Disposition", 'attachment; filename="' + filename + '"')
            self.send_header("Content-Length", str(len(data)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            try:
                self.wfile.write(data)
            except Exception:
                pass
            return
        if path.startswith("/admin/api/"):
            tok = self.headers.get("X-Admin-Token") or (qs.get("token") or [""])[0]
            if not admin_token_valid(tok):
                return self.admin_denied()
            return self.handle_admin_get(path, qs, ip)
        if path == "/health":
            return self.send_json(200, {"ok": True, "service": "fitness-community", "version": 3})
        if path == "/directory":
            with LOCK:
                conn = db()
                try:
                    rows = conn.execute("SELECT name,address,places FROM directory ORDER BY name").fetchall()
                    entries = [{"name": r["name"], "address": r["address"], "places": r["places"], "members": 0} for r in rows]
                    # A standalone mini server also lists itself so the app can
                    # show it without needing a main server.
                    self_addr = SERVER_ADDRESS[0]
                    member_count = conn.execute("SELECT COUNT(*) FROM users").fetchone()[0]
                    for ch in conn.execute("SELECT id,name,code,places FROM channels ORDER BY name").fetchall():
                        mc = conn.execute("SELECT COUNT(*) FROM channel_members WHERE channel_id=?", (ch["id"],)).fetchone()[0]
                        entries.append({"name": ch["name"], "code": ch["code"], "address": self_addr, "places": ch["places"] or ch["name"], "members": mc, "channel_id": ch["id"]})
                    if self_addr and not any(e["address"] == self_addr for e in entries):
                        entries.append({"name": SERVER_NAME[0], "address": self_addr, "places": "", "members": member_count})
                    return self.send_json(200, {"ok": True, "communities": entries})
                finally:
                    conn.close()
        token = (qs.get("token") or [""])[0]
        me = user_for_token(token)
        if not me:
            return self.send_json(200, {"ok": False, "message": "Not signed in. Connect again from Places."})
        if me["blocked"]:
            return self.send_json(200, {"ok": False, "blocked": True, "message": "This account has been blocked."})
        with LOCK:
            conn = db()
            try:
                touch_user(conn, me["id"], ip, ua)
                if path == "/channels":
                    rows = conn.execute(
                        "SELECT c.id AS id, c.slug AS slug, c.name AS name, c.code AS code, c.places AS places, "
                        "(SELECT COUNT(*) FROM channel_members cm WHERE cm.channel_id=c.id) AS members "
                        "FROM channels c JOIN channel_members cm ON cm.channel_id=c.id "
                        "WHERE cm.user_id=? ORDER BY c.name",
                        (me["id"],),
                    ).fetchall()
                    return self.send_json(200, {"ok": True, "channels": [dict(r) for r in rows]})
                if path == "/people":
                    channel_id = int((qs.get("channel_id") or ["0"])[0])
                    if channel_id:
                        rows = conn.execute(
                            "SELECT u.id AS id, u.name AS name, u.place AS place, u.reason AS reason, "
                            "u.is_home AS is_home, u.place_ts AS ts FROM users u "
                            "JOIN channel_members cm ON cm.user_id=u.id AND cm.channel_id=? "
                            "WHERE u.id<>? ORDER BY u.place_ts DESC LIMIT 200",
                            (channel_id, me["id"]),
                        ).fetchall()
                        return self.send_json(200, {"ok": True, "people": [
                            {"id": r["id"], "name": r["name"], "place": r["place"], "reason": r["reason"],
                             "is_home": bool(r["is_home"]), "same_time": False, "shared_count": 0, "channel_id": channel_id}
                            for r in rows
                        ]})
                    place = (qs.get("place") or [""])[0].strip().lower()
                    rows = conn.execute(
                        "SELECT id,name,place,reason,place_ts FROM users WHERE id<>? ORDER BY place_ts DESC LIMIT 200",
                        (me["id"],),
                    ).fetchall()
                    def latest_entry(uid, place_norm):
                        row = conn.execute(
                            "SELECT place,reason,is_home,ts FROM publish_history WHERE user_id=? AND lower(place)=? ORDER BY ts DESC LIMIT 1",
                            (uid, place_norm),
                        ).fetchone()
                        if row:
                            return {"place": row["place"], "reason": row["reason"], "is_home": bool(row["is_home"]), "ts": row["ts"]}
                        u = conn.execute("SELECT place,reason,is_home,place_ts FROM users WHERE id=?", (uid,)).fetchone()
                        if u and u["place"] and u["place"].strip().lower() == place_norm:
                            return {"place": u["place"], "reason": u["reason"], "is_home": bool(u["is_home"]), "ts": u["place_ts"]}
                        return None

                    mine_places = {r2["place"].strip().lower() for r2 in conn.execute(
                        "SELECT DISTINCT place FROM publish_history WHERE user_id=?", (me["id"],)).fetchall()}
                    my_entry = latest_entry(me["id"], place) if place else None
                    people = []
                    for r in rows:
                        entry = latest_entry(r["id"], place) if place else None
                        if not entry:
                            continue
                        theirs = {r3["place"].strip().lower() for r3 in conn.execute(
                            "SELECT DISTINCT place FROM publish_history WHERE user_id=?", (r["id"],)).fetchall()}
                        same_time = bool(my_entry and entry and abs(my_entry["ts"] - entry["ts"]) <= 2 * 60 * 60 * 1000)
                        people.append({
                            "id": r["id"], "name": r["name"], "place": entry["place"],
                            "reason": entry["reason"], "is_home": entry["is_home"],
                            "same_time": same_time,
                            "shared_count": len(mine_places & theirs),
                        })
                    return self.send_json(200, {"ok": True, "people": people})
                if path == "/matches":
                    rows = conn.execute(
                        "SELECT m.id AS id, m.place AS place, m.ts AS ts, m.user_a AS ua, m.user_b AS ub, "
                        "ua.name AS aname, ub.name AS bname FROM matches m "
                        "JOIN users ua ON ua.id=m.user_a JOIN users ub ON ub.id=m.user_b "
                        "WHERE (m.user_a=? AND m.seen_a=0) OR (m.user_b=? AND m.seen_b=0) ORDER BY m.ts DESC LIMIT 50",
                        (me["id"], me["id"]),
                    ).fetchall()
                    out = []
                    for r in rows:
                        if r["ua"] == me["id"]:
                            out.append({"id": r["id"], "with_id": r["ub"], "with_name": r["bname"], "place": r["place"], "ts": r["ts"]})
                        else:
                            out.append({"id": r["id"], "with_id": r["ua"], "with_name": r["aname"], "place": r["place"], "ts": r["ts"]})
                    return self.send_json(200, {"ok": True, "matches": out})
                if path == "/requests":
                    rows = conn.execute(
                        "SELECT r.id AS rid, r.from_id AS fid, u.name AS fname FROM requests r "
                        "JOIN users u ON u.id=r.from_id WHERE r.to_id=? AND r.state='pending' ORDER BY r.id DESC",
                        (me["id"],),
                    ).fetchall()
                    return self.send_json(200, {"ok": True, "requests": [
                        {"id": r["rid"], "from_id": r["fid"], "from_name": r["fname"]} for r in rows
                    ]})
                if path == "/shared":
                    with_id = int((qs.get("with_id") or ["0"])[0])
                    if not accepted(conn, me["id"], with_id):
                        return self.send_json(200, {"ok": False, "message": "Shared places unlock after you both accept."})
                    def places_of(uid):
                        found = {}
                        for r in conn.execute(
                            "SELECT place, reason, is_home, ts FROM publish_history WHERE user_id=? ORDER BY ts DESC",
                            (uid,),
                        ).fetchall():
                            key = r["place"].strip().lower()
                            if key and key not in found:
                                found[key] = {"place": r["place"], "reason": r["reason"], "is_home": bool(r["is_home"]), "ts": r["ts"]}
                        last = conn.execute("SELECT place,reason,is_home FROM users WHERE id=?", (uid,)).fetchone()
                        if last and last["place"]:
                            k = last["place"].strip().lower()
                            if k not in found:
                                found[k] = {"place": last["place"], "reason": last["reason"], "is_home": bool(last["is_home"]), "ts": 0}
                        return found
                    mine = places_of(me["id"])
                    theirs = places_of(with_id)
                    shared = []
                    for key in sorted(set(mine) & set(theirs)):
                        m, t = mine[key], theirs[key]
                        shared.append({
                            "place": m["place"],
                            "my_reason": m["reason"], "their_reason": t["reason"],
                            "home_for_me": m["is_home"], "home_for_them": t["is_home"],
                            "home_for_both": bool(m["is_home"] and t["is_home"]),
                            "same_time": bool(m.get("ts") and t.get("ts") and abs(m["ts"] - t["ts"]) <= 2 * 60 * 60 * 1000),
                        })
                    return self.send_json(200, {"ok": True, "shared": shared})
                if path == "/contacts":
                    rows = conn.execute(
                        "SELECT u.id AS id, u.name AS name FROM requests r JOIN users u ON "
                        "u.id = CASE WHEN r.from_id=? THEN r.to_id ELSE r.from_id END "
                        "WHERE r.state='accepted' AND (r.from_id=? OR r.to_id=?)",
                        (me["id"], me["id"], me["id"]),
                    ).fetchall()
                    return self.send_json(200, {"ok": True, "contacts": [
                        {"id": r["id"], "name": r["name"]} for r in rows
                    ]})
                if path == "/messages":
                    with_id = int((qs.get("with_id") or ["0"])[0])
                    since = int((qs.get("since") or ["0"])[0])
                    if not accepted(conn, me["id"], with_id):
                        return self.send_json(200, {"ok": False, "message": "Chat unlocks after they accept your request."})
                    rows = conn.execute(
                        "SELECT id,from_id,to_id,text,ts FROM messages WHERE ts>? AND "
                        "((from_id=? AND to_id=?) OR (from_id=? AND to_id=?)) ORDER BY ts ASC LIMIT 200",
                        (since, me["id"], with_id, with_id, me["id"]),
                    ).fetchall()
                    return self.send_json(200, {"ok": True, "messages": [dict(r) for r in rows]})
                return self.send_json(404, {"ok": False, "message": "Unknown endpoint."})
            finally:
                conn.close()


def parse_args(argv):
    opts = {"port": 8765, "main": "", "name": "", "address": "", "places": "", "admin_pass": ""}
    i = 1
    while i < len(argv):
        a = argv[i]
        if a == "--main" and i + 1 < len(argv):
            opts["main"] = argv[i + 1]; i += 2
        elif a == "--name" and i + 1 < len(argv):
            opts["name"] = argv[i + 1]; i += 2
        elif a == "--address" and i + 1 < len(argv):
            opts["address"] = argv[i + 1]; i += 2
        elif a == "--places" and i + 1 < len(argv):
            opts["places"] = argv[i + 1]; i += 2
        elif a == "--admin-pass" and i + 1 < len(argv):
            opts["admin_pass"] = argv[i + 1]; i += 2
        elif a.lstrip("-").isdigit():
            opts["port"] = int(a); i += 1
        else:
            i += 1
    return opts


def register_with_main(opts):
    if not opts["main"]:
        return
    main = opts["main"].rstrip("/")
    body = json.dumps({
        "name": opts["name"] or "Mini server",
        "address": opts["address"],
        "places": opts["places"],
    }).encode()
    try:
        req = urllib.request.Request(main + "/directory/register", data=body,
                                     headers={"Content-Type": "application/json"})
        urllib.request.urlopen(req, timeout=10).read()
        print(f"Registered with main server at {main}")
    except Exception as e:
        print(f"Could not register with main server ({e}); retrying in 60s")
        threading.Timer(60, register_with_main, args=(opts,)).start()


if __name__ == "__main__":
    db().close()
    opts = parse_args(sys.argv)
    port = opts["port"]
    ADMIN_ARG_PASS[0] = opts.get("admin_pass", "")
    os.makedirs(DOWNLOADS_DIR, exist_ok=True)
    init_admin_password()
    if not opts["address"]:
        opts["address"] = f"http://127.0.0.1:{port}"
    SERVER_ADDRESS[0] = opts["address"]
    if opts["name"]:
        SERVER_NAME[0] = opts["name"]
    print(f"Fitness community server on http://0.0.0.0:{port}  (db: {DB_PATH})")
    print(f"Admin console: http://127.0.0.1:{port}/admin")
    if ADMIN_ARG_PASS[0]:
        print("Admin password set from --admin-pass.")
    else:
        print(f"Admin password: {DEFAULT_ADMIN_PASSWORD} (change with --admin-pass or inside the console)")
    print("In the app this appears automatically under Places -> Community -> Communities for you.")
    if opts["main"]:
        threading.Thread(target=register_with_main, args=(opts,), daemon=True).start()
    ThreadingHTTPServer(("0.0.0.0", port), Handler).serve_forever()
