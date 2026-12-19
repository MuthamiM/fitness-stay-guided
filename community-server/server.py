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
"""
import hashlib
import json
import os
import secrets
import sqlite3
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs

DB_PATH = os.path.join(os.path.dirname(os.path.abspath(__file__)), "community.db")
SERVER_ADDRESS = [""]  # set at startup; used so /directory can list this channel
SERVER_NAME = ["Local channel"]  # channel name (admin-set, users cannot rename)
TOKENS = {}  # token -> user_id (memory only)
LOCK = threading.Lock()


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
    conn.commit()
    return conn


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


class Handler(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def send_json(self, code, obj):
        body = json.dumps(obj).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def read_body(self):
        n = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(n) if n > 0 else b"{}"
        try:
            return json.loads(raw.decode())
        except Exception:
            return {}

    def do_POST(self):
        path = urlparse(self.path).path
        body = self.read_body()
        with LOCK:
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
                    cur = conn.execute(
                        "INSERT INTO users(name,pass_hash,salt) VALUES(?,?,?)",
                        (name, hash_pw(pw, salt), salt),
                    )
                    conn.commit()
                    uid = cur.lastrowid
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
                finally:
                    conn.close()
                if not row or hash_pw(pw, row["salt"]) != row["pass_hash"]:
                    return self.send_json(200, {"ok": False, "message": "Wrong name or password."})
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
            conn = db()
            try:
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
                    return self.send_json(200, {"ok": True, "message": {"id": cur.lastrowid, "from_id": me["id"], "to_id": to_id, "text": text, "ts": ts}})
                return self.send_json(404, {"ok": False, "message": "Unknown endpoint."})
            finally:
                conn.close()

    def do_GET(self):
        parsed = urlparse(self.path)
        path = parsed.path
        qs = parse_qs(parsed.query)
        if path == "/health":
            return self.send_json(200, {"ok": True, "service": "fitness-community", "version": 2})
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
        with LOCK:
            conn = db()
            try:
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
    opts = {"port": 8765, "main": "", "name": "", "address": "", "places": ""}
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
    import urllib.request
    db().close()
    opts = parse_args(sys.argv)
    port = opts["port"]
    if not opts["address"]:
        opts["address"] = f"http://127.0.0.1:{port}"
    SERVER_ADDRESS[0] = opts["address"]
    if opts["name"]:
        SERVER_NAME[0] = opts["name"]
    print(f"Fitness community server on http://0.0.0.0:{port}  (db: {DB_PATH})")
    print("In the app this appears automatically under Places -> Community -> Communities for you.")
    if opts["main"]:
        threading.Thread(target=register_with_main, args=(opts,), daemon=True).start()
    ThreadingHTTPServer(("0.0.0.0", port), Handler).serve_forever()
