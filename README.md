# Fitness - Stay Guided

An Android fitness and place-memory app built with plain Java (no Gradle, no AndroidX, minSdk 26).

## Features

- Steps: daily step count, goal, hourly breakdown, 7-day and all-time charts, backup sensor fallback.
- Sleep: automatic bedtime/wake logging (brief night unlocks do not end sleep), nightly snore detection with loudness (dB) and body-movement counts.
- Places: detects where you stop, asks what you were doing, saves your favourite/home place and weather advice.
- Walks: walking near your home area (e.g. Umoja) is saved for the day with distance, duration and distance from home.
- Weather: current conditions and advice for your main place (Open-Meteo).
- Community: place channels (local phone host or your own server), iOS-style chat bubbles, bundled Twemoji emoji picker, channel settings.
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
- `community-server/server.py` - reference community server
- `res`, `assets`, `AndroidManifest.xml`, `app.properties`

## Screenshots

![Home summary](https://raw.githubusercontent.com/MuthamiM/fitness-stay-guided/main/screenshots/screenshot-1.png)
![Steps](https://raw.githubusercontent.com/MuthamiM/fitness-stay-guided/main/screenshots/screenshot-2.png)
![Profile and tracking](https://raw.githubusercontent.com/MuthamiM/fitness-stay-guided/main/screenshots/screenshot-3.png)

## Release

- **v1** - version 2.58.2 (versionCode 88): steps and sleep reliability, walks near home, snore loudness and body movements, emoji picker overlay and keyboard fixes.
