# PLAN-V3 — automatic background tracking (v22 / 2.2)

## Files
New: `features/track/TrackService.java`, `StepsMonitor.java`, `SleepDetector.java`,
`SnoreDetector.java`, `TrackPrefs.java`; `data/SnoreDao.java`; `core/Notifier.java`.
Changed: `core/Db.java` (v3), `data/SleepDao.java`, `data/StepsDao.java`,
`features/steps/StepTracker.java` (reuse math), `features/sleep/SleepRecord.java`,
`app/ProfileTabView.java`, `app/SleepTabView.java`, `features/reminders/BootReceiver.java`,
`AndroidManifest.xml`.

## Ordered steps
1. **DB v3** (`VERSION=3`, upgrade, never destructive):
   `ALTER TABLE sleep ADD COLUMN source INTEGER NOT NULL DEFAULT 0` (0 manual, 1 auto);
   `ALTER TABLE sleep ADD COLUMN snore_count INTEGER NOT NULL DEFAULT 0`;
   `CREATE TABLE steps_hourly(hour INTEGER PRIMARY KEY, steps INTEGER NOT NULL DEFAULT 0)`;
   `CREATE TABLE snore_events(id INTEGER PRIMARY KEY AUTOINCREMENT, day TEXT NOT NULL, ts INTEGER NOT NULL, events INTEGER NOT NULL)` + index on day.
   Update `SleepDao` SELECT lists, add `source/snoreCount` to `SleepRecord`, add `StepsDao` hourly upsert, `SnoreDao` batch insert/count.
2. **Shared step math**: extract `computeTodaySteps()` baseline logic from `StepTracker` into a public static helper; both UI read and service use it (one baseline, no double count). Roll the hourly bucket on hour change.
3. **TrackService skeleton**: `startForeground()` with low-priority `Notification.Builder` (no NotificationCompat), START_STICKY, channel `background`, idempotent start, clean `stopSelf()` on disable; `START_STICKY` restart re-checks `track_enabled`.
4. **Steps in service**: register `TYPE_STEP_COUNTER` on a HandlerThread; recompute total + hourly bucket; write at most every 60 s or 250 steps, flush on screen-off; no wakelocks.
5. **SleepDetector state machine** (no permissions needed): dynamic SCREEN_ON/OFF + USER_PRESENT receivers + `KeyguardManager`; idle → candidate (screen off ≥15 min, window 20:00–11:00) → sleep (≥30 min, <20 steps) → end on screen-on/unlock + movement; write sleep row `source=1` (bed/wake = minute-of-day, day = start date). Never overwrite a manual row for the same day (`CONFLICT_IGNORE` if `source=0`).
6. **SnoreDetector**: only when state=sleep && `snore_enabled` && `snore_armed`. `AudioRecord` 16 kHz mono, 20 ms frames, worker thread; RMS vs slow EMA ambient baseline; event = 3 consecutive frames >2.5× baseline and ZCR <0.15, 1 s refractory; memory only — no files; batch `snore_events` + `sleep.snore_count` once a minute; stop on wake/disable.
7. **Manifest/permissions/boot**: service `android:foregroundServiceType="specialUse|microphone"` + `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`; add `RECORD_AUDIO`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `FOREGROUND_SERVICE_MICROPHONE` (API 34+); BootReceiver starts service (steps/sleep only, mic stays unarmed); no INTERNET.
8. **UI + verify**: Profile switches "Background tracking" / "Detect snoring" (persist in settings; snoring shows explanation dialog then runtime `RECORD_AUDIO`; denied → switch stays off). Sleep tab: "auto" badge, snore count, manual log still wins.
   Verify: screen-off steps accumulate, midnight rollover, reboot no double count, 30-min dark → auto sleep, test snore sound → count, notification visible and says mic is on, disabling stops mic (status icon gone), PIN/offline intact.

## Constraint flags
- Android 14/15: a microphone FGS cannot be started from BOOT_COMPLETED and needs while-in-use access → **mic only arms while Profile is open**; boot restart runs steps/sleep only.
- No NotificationCompat/WorkManager → plain `Notification.Builder`, `AlarmManager` for the 60 s cadence.
- `specialUse` is acceptable for sideload; Play would require review of the subtype.
- Samsung battery saver may kill the service: offer the system's "ignore battery optimizations" settings link (no new permission).
