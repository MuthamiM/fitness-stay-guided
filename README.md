# Fitness - Stay Guided

An Android fitness and place-memory app built with plain Java (no Gradle, no AndroidX, minSdk 26).

## Features

- Steps: daily step count, goal, hourly breakdown, 7-day and all-time charts, backup sensor fallback.
- Sleep: automatic bedtime/wake logging (brief night unlocks do not end sleep), nightly snore detection with loudness (dB) and body-movement counts.
- Places: detects where you stop, asks what you were doing, saves your favourite/home place and weather advice.
- Walks: walking near your home area (e.g. Umoja) is saved for the day with distance, duration and distance from home.
- Weather: current conditions and advice for your main place (Open-Meteo).
- Community: place channels (local phone host or your own server), iOS-style chat bubbles, bundled Twemoji emoji picker, channel settings.
- Admin console: web dashboard served by `community-server/server.py` at `/admin` to manage downloads, manage users/devices with IP location, and view all sleep logs (snore dB, body movements, precise place name) and walk logs (duration, distance, distance from home, precise place name).
- Home-screen widgets: Fitness Steps, Fitness Weather and Fitness Summary.

## Build

```sh
bash $SKILL_DIR/build-apk.sh habittracker   # produces build/app.apk
```

## Layout

- `java/com/buddyapps/habittracker/app` - activities, views, widgets, chat, community client
- `java/com/buddyapps/habittracker/core` - database, theme, emoji, utilities
- `java/com/buddyapps/habittracker/data` - DAOs (steps, sleep, locations, walks, snores, moves, settings)
- `java/com/buddyapps/habittracker/features` - steps, sleep, track, weather, habits, location
- `community-server/server.py` - community server + admin console API (`/sync`, `/downloads`, `/dl/<file>`, `/admin/api/*`)
- `community-server/admin.html` - admin console dashboard (`/admin`)
- `res`, `assets`, `AndroidManifest.xml`, `app.properties`

## Admin console

```sh
cd community-server
python3 server.py 8765 --address https://your-server.example --admin-pass "choose-a-strong-password"
```

Open `https://your-server.example/admin` (or `http://127.0.0.1:8765/admin` locally) and sign in. Without `--admin-pass` the first-run password is `admin123`; change it inside the console under Change password.

- Overview: user/device/download/log counts, 7-day chart, top places, recent activity.
- Users: accounts with last IP and IP location (city, region, country, ISP), linked device, log counts; block/unblock or delete, search, CSV export.
- Devices: phones that synced sleep/walk logs, model, app version, home place, IP location; block/unblock, clear logs, delete.
- Sleep logs: each night with bed/wake time, duration, snore count and loudness (peak/avg dB), body movements, precise place name/address and IP location; search and CSV export.
- Walk logs: every walk with duration, distance, distance from home, zone label, precise start place/address, coordinates and IP location; search and CSV export.
- Downloads: upload an APK or any file with title and version, enable/disable/delete it, copy its `/dl/<file>` link, see per-file counts and every download event with IP, location and user agent. Public file list at `/downloads`.
- Activity: sign-ins, failed logins, registrations, publishes, messages, syncs, downloads and admin actions with IP location.

App side: Profile -> Admin console -> Set server address (the same base URL as `--address`), then Sync now, or leave Auto sync logs on. The app uploads its sleep logs (snore loudness, body movements, place), walk logs (with precise place addresses resolved via Android Geocoder / OSM) and device info to `POST /sync`. Downloads uploaded in the console record the downloader's IP and location.

## Screenshots

![Home summary](https://raw.githubusercontent.com/MuthamiM/fitness-stay-guided/main/screenshots/screenshot-1.png)
![Steps](https://raw.githubusercontent.com/MuthamiM/fitness-stay-guided/main/screenshots/screenshot-2.png)
![Profile and tracking](https://raw.githubusercontent.com/MuthamiM/fitness-stay-guided/main/screenshots/screenshot-3.png)

## Release

- **v1** - version 2.58.2 (versionCode 88): steps and sleep reliability, walks near home, snore loudness and body movements, emoji picker overlay and keyboard fixes.
