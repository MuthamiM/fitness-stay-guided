# PLAN-V2 — production build (v9 / 1.1)

## Files
New: `core/Db.java` (SQLiteOpenHelper), `core/Notifier.java` (channel), `core/Session.java`,
`data/HabitDao.java`, `data/ProgressDao.java`, `data/SleepDao.java`, `data/SettingsDao.java`,
`data/Migrator.java`, `data/LegacyReader.java` (old JSON parsers, reuse from current repos),
`auth/LockActivity.java`, `auth/PinStore.java`, `auth/PinPadView.java`,
`features/tracking/TrackingActivity.java`, `features/tracking/TrackingRepository.java`.
Changed: `app/MainActivity.java` (gate + DAOs), `features/habits/HabitRepository.java` and
`features/sleep/SleepRepository.java` (same API, now DAO-backed), `AndroidManifest.xml`,
`app.properties` (9 / 1.1), `res/mipmap-anydpi-v26/ic_launcher.xml` + `res/values/colors.xml`.

## Schema (`habits.db`, version 1, `onConfigure` → `PRAGMA foreign_keys=ON`)
```sql
CREATE TABLE habits(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL,
  target INTEGER NOT NULL DEFAULT 1, unit TEXT NOT NULL DEFAULT '',
  chart INTEGER NOT NULL DEFAULT 0, sort INTEGER NOT NULL DEFAULT 0,
  created_at TEXT NOT NULL);
CREATE TABLE progress(habit_id INTEGER NOT NULL REFERENCES habits(id) ON DELETE CASCADE,
  day TEXT NOT NULL, count INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(habit_id,day));
CREATE INDEX idx_progress_day ON progress(day);
CREATE TABLE sleep(id INTEGER PRIMARY KEY AUTOINCREMENT, day TEXT NOT NULL UNIQUE,
  bed INTEGER NOT NULL, wake INTEGER NOT NULL, minutes INTEGER NOT NULL);
CREATE TABLE settings(key TEXT PRIMARY KEY, value TEXT NOT NULL);
```

## Migration (one transaction)
`Migrator.run()`: if `settings.migrated_prefs != "1"` → read prefs `habits/habits` (JSON, both
`progress` and legacy `dates`) and `sleep/records`, insert rows (keep original millis id if free,
else autoincrement), set flag. Corrupt entries skipped, never abort the whole run. Old prefs stay
untouched.

## PIN lock
- `PinStore`: `pin_salt` = 16 random bytes (Base64), `pin_hash` = Base64(PBKDF2WithHmacSHA1,
  100k iters, 256 bit, salt). Never the PIN.
- `LockActivity` (exported=false): no `pin_hash` → create (enter twice, mismatch → error);
  else unlock. `PinPadView` = 4–6 dots + digits-only keypad + backspace + OK (enabled at ≥4).
  Wrong → shake (`ObjectAnimator` translationX) + "Wrong PIN".
- 5 fails → write `pin_lock_until` (epoch) to settings, show "Try again in Ns"; surviving restart.
- `Session`: onStop stamp `SystemClock.elapsedRealtime()`; on next start a gap >60 s forces lock.
  MainActivity without unlocked session → `startActivity(LockActivity)`, `finish()`; no back door
  (`onBackPressed` on LockActivity → moveTaskToBack).

## Tracking screen
Placement: keep toolbar pixel-identical; LIST tap stays compact toggle, **LIST long-press opens
TrackingActivity**; habit-card long-press opens its single view. One-time hint under the toolbar.
Shows: 7-day chips per habit, 30-day rate = days(count≥target) / days since max(created_at, 30 d),
streak, totals (done today, best streak, 30-day avg). Rate/streak from one SQL range query
(`WHERE day>=?`) — API 26 SQLite lacks window functions.

## Manifest / config
`allowBackup="false"`, `fullBackupContent="false"`, `usesCleartextTraffic="false"`,
`screenOrientation="portrait"`, theme `Theme.DeviceDefault.NoActionBar`; MainActivity exported=true
(launcher), LockActivity + ReminderReceiver false, BootReceiver true (BOOT_COMPLETED). Permissions:
POST_NOTIFICATIONS (asked at first reminder enable), RECEIVE_BOOT_COMPLETED; no RECORD_AUDIO, no
INTERNET. Adaptive icon + notification channel "reminders".

## Edge cases
DB upgrade: `onUpgrade` switch, never destructive; migration flag only after commit;
corrupt/absent PIN → force create (data kept); elapsedRealtime for lock gap and lockout, wall clock
only for days (clamp future days); cascade delete; `CONFLICT_REPLACE` upserts.

## Release checklist
Build → fresh install (create PIN, add/tick habit) → upgrade over v8 (data migrated, prefs intact)
→ relaunch (lock) → 5 wrong PINs, reboot mid-lockout → reminders + reboot → portrait, no cleartext,
backup off → install.
