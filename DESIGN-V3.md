# DESIGN-V3 — Samsung Health clone, pixel-faithful, with a GitHub-style dot grid

Target: v23 / 2.3.0. Plain Java, no Gradle/AndroidX, views built in code, custom Canvas views.
Baseline: v22 / 2.2.0 (auto steps + auto sleep + snore tracking, PIN, 4 tabs, flush pill nav bar).

Numbers below follow Samsung Health (One UI 6 dark) conventions: pure-black canvas, one card
level, 20dp screen gutters, 16dp card padding, 12dp card-to-card gap, phone-wide 4dp grid.

---

## 1. Design tokens (map into `core/Theme.java`)

| Token | Value | Use |
|---|---|---|
| `BG` | `#000000` | whole canvas (it is already Theme.BG — keep) |
| `SURFACE` | `#121214` | cards, list rows |
| `SURFACE_HI` | `#1C1C1F` | pressed / selected row, ring track |
| `DIVIDER` | `#26262A` | 1dp hairlines |
| `TEXT_PRIMARY` | `#FFFFFF` | headings, numbers |
| `TEXT_SECONDARY` | `#A8A8AE` | labels under numbers, card subtitles |
| `TEXT_TERTIARY` | `#6E6E76` | dates, hints |
| `ACCENT` | `#2E8CFF` | Samsung blue: ring fill, active tab, links |
| `ACCENT_DIM` | `#1B5FA8` | ring gradient end |
| `SLEEP` | `#8B7CFF` | sleep bars/stage dots |
| `GOOD` | `#34C759` | goals met, steps dot level 4 |
| `WARN` | `#FF9F0A` | near goal, snore-heavy night |
| `BAD` | `#FF453A` | over/missed |
| `GLASS` | `#A6121219` | bottom bar base (existing) |

Radius: `R_CARD 24dp`, `R_ROW 16dp`, `R_PILL 19dp` (nav), `R_SHEET 28dp` (dialogs).
Spacing scale: 4 / 8 / 12 / 16 / 20 / 24 / 32 dp. Screen gutter **20dp** (was 16dp).
Card padding **16dp** horizontal, 16dp top, 18dp bottom. Card gap **12dp**.
Type scale (sp, `DEFAULT_BOLD` unless noted):
- Display 40 (ring number) / `DEFAULT_BOLD`, -1.0 tracking
- H1 26 / bold — tab title, greeting
- H2 20 / bold — card title ("Today", "Sleep")
- Body 15 / regular — rows, values
- Caption 13 / regular — secondary
- Micro 11 / regular — axis labels, month letters
Line spacing: caption +2sp. Never below 11sp.

Elevation: no Android shadows on cards (flat, Samsung style); only the nav bar keeps its soft shadow.

---

## 2. Chrome

**Status bar / insets** — black, `SYSTEM_UI_FLAG_LAYOUT_STABLE` as today; content top padding = inset + 8dp.

**Tab header** — 26dp bold title left-aligned at 20dp gutter, 4dp below the inset; right side 40dp round
avatar / action slot (Home: avatar "U"; Activity: date chip; Sleep: "Log"; Profile: none).

**Bottom bar** — keep the user's current glass pill bar (38dp, flush pills, radius 19dp, selected pill
92x38dp, no overshoot animation). Samsung Health itself uses a flat 5-item bar, but the user asked for
this one two rounds ago; do not silently replace it. Change only colors: selected pill fill `ACCENT` at
18% + 1dp `ACCENT` 45% border, selected icon/label `ACCENT` (not white), unselected `TEXT_TERTIARY`.

---

## 3. Screens (top to bottom)

### Home
1. Greeting block: "Good evening" H1 + weekday/date caption (`TEXT_SECONDARY`), avatar right.
2. **Activity card** (SURFACE, 24dp radius, 16dp padding, 232dp tall): centered ring 200dp (track 10dp
   `SURFACE_HI`, progress 10dp gradient `ACCENT_DIM`→`ACCENT`, rounded cap), inside: steps number
   Display 40, below "of 6,000 steps" caption; ring animates 0→value in 600ms on first show.
3. **Metric row** inside the same card, 3 equal columns, 56dp tall, top divider hairline: value 17sp bold
   white + label 12sp `TEXT_SECONDARY` (Distance / Calories / Active days). Fake-3D tiles are out.
4. **Sleep card**: title "Sleep" + "Log" link right; big "8 h 12 m" H2; if auto-detected, a 20dp
   `SLEEP` @14% badge "auto" 11sp next to the title; stage bar = 7 day-segment bars (existing look,
   `SLEEP` fill, `SURFACE_HI` empty, 4dp radius, 6dp gap); caption "23:00 – 07:12 · Dec 12"; if
   snore count > 0: "12 snore events" caption in `WARN`.
5. **Places card**: title "Places" + "Update"; latest place name (H2), coordinates caption, accuracy +
   time micro; up to 2 previous stops as rows with a 8dp `ACCENT` dot and visit time.
6. **Habits card**: title "Your activities" + "Add"; rows 56dp: color dot 10dp, name 15sp, streak
   caption 13sp, right check circle 26dp (outline `DIVIDER` → filled `GOOD` with a drawn tick).
7. **Contribution card** (last, above the nav): title "Last 20 weeks" + total caption; the dot grid
   (section 4), full card width, no horizontal scroll.

### Activity
1. Title "Activity".
2. Big steps card: number Display 40 + "Goal: 6,000 steps", 8dp progress bar (`ACCENT`, 4dp radius,
   track `SURFACE_HI`), metric row of 3.
3. **Contribution card, full width** with month labels on top and weekday letters on the left (M/W/F).
4. "Last 7 days" bar chart card: 7 vertical bars 28dp wide max, `ACCENT` fill, today's bar `ACCENT` full
   + other days at 55% alpha, day letter micro labels, value on tap.
5. "About steps" note card (existing copy, updated to mention background tracking).

### Sleep
1. Title "Sleep" + "Log".
2. Last-night card: duration H1, bed→wake caption, `auto` badge, stage bar, snore count row
   ("Snore events 12" with `WARN` dot when > 0), "Microphone was on only while sleep was detected."
   micro caption when snore is armed.
3. 7-night mini bar chart (heights = duration, `SLEEP`).
4. History list: rows 64dp, left date + `auto` chip, right duration; divider hairlines.

### Profile
Sections as today but restyled to tokens, 20dp gutter: Account (name, Change name, Change PIN),
Reminders (switch, time), Data summary (3 rows), Background tracking (2 switches + battery tip),
Appearance (Compact bottom bar + new "Accent color" row: Blue / Green / Purple), Privacy, About
(dynamic version).

### Lock screen (PIN)
Centered "Welcome back" H1, caption, 6 dot indicators 10dp (`ACCENT` filled), 3x4 keypad buttons
64x64dp radius 20dp `SURFACE` with 22sp digits, "Del" and "OK" same size, error text in `BAD` 13sp,
subtle shake animation on wrong PIN.

---

## 4. GitHub-style dot grid (`ContributionGridView`)

- Data: last **20 weeks** (140 days), grouped by week, **7 rows** Monday→Sunday, 20 columns.
- Cell: square 12dp, corner radius 3dp, gap 3dp, so a column = 7*12 + 6*3 = 102dp; grid width
  20*12 + 19*3 = 297dp; fits inside 20dp gutters on a 360dp screen (320dp available) with 6dp slack.
- On narrower screens (<360dp) fall back to 16 weeks (237dp) and keep the cell size.
- Buckets by steps: 0 = `SURFACE_HI`; 1–2,999 = `ACCENT` 20%; 3,000–5,999 = `ACCENT` 40%;
  6,000–9,999 = `ACCENT` 65%; ≥10,000 = `ACCENT` full. Today gets a 1dp `TEXT_PRIMARY` 40% border.
  Future days are not drawn at all (empty space), so the last column looks partial, like GitHub.
- Month labels: micro 11sp `TEXT_TERTIARY` above the column where a month starts (only when the
  month changes, max 5 labels, never overlapping).
- Weekday letters M/W/F to the left of rows 0/2/4 (11sp, `TEXT_TERTIARY`), 6dp gutter.
- Tap a cell: small toast "Dec 12 · 7,240 steps"; long-press: nothing. No animation on first draw;
  80ms alpha fade when the tab becomes visible.
- Drawn in `onDraw` with reused `RectF`/`Paint` fields (no allocations per frame), colors from a
  5-entry `int[]` cached on data change.
- Empty state (no step data yet): grid still drawn at bucket 0 with a caption "No step data yet".

---

## 5. Builder order (max 8 steps)

1. `core/Theme.java` — add the token table (colors, radii, spacing, type sizes); keep existing field
   names, add new ones, so nothing breaks. `util/Dimens` not needed; views already use dp() helpers.
2. `app/ContributionGridView.java` — new custom view per section 4 + `StepsDao` query for 140 days
   (add `lastNDays` support if missing). No DB migration needed.
3. `app/MetricTileView.java` — value+label tile used by Home/Activity metric rows.
4. `app/GlassNavBar.java` — recolor selected/unselected to `ACCENT` per section 2. Dimensions, radii,
   widths and animation untouched.
5. `app/HomeTabView.java` — restructure to section 3 Home order, use tokens, insert the grid card.
6. `app/ActivityTabView.java` + `app/SleepTabView.java` — restyle, insert the full-width grid, auto
   badge and snore row, day-tap toast.
7. `app/ProfileTabView.java` + `app/LockActivity.java` — restyle, add Accent color row (persist
   `accent_theme` in settings, 3 presets), keypad look per section 3.
8. Build `build-apk.sh`, versionCode 23 / versionName 2.3.0, fix compile errors, report APK size.

Must not break: PIN/session (Keystore), offline data, background tracking service, compact bar
setting, existing user habits/sleep/location rows, no emojis, no mock data.

## 6. Checker checklist

- Tokens actually applied (no leftover hard-coded `#80868B`/`#B31A1A22` outside the nav).
- 320dp width: no clipped text, grid falls back to 16 weeks, nav bar fits.
- Grid correctness: 20 columns × 7 rows, Monday-first, today ring, future days blank, bucket edges
  (2,999 / 3,000 / 5,999 / 6,000 / 9,999 / 10,000) land in the right color.
- Contrast: `TEXT_SECONDARY` on `SURFACE` ≥ 4.5:1; no pure-white text on `ACCENT` fill.
- All four tabs open, back returns Home, selection highlight matches content.
- PIN: wrong PIN shakes + error, right PIN enters, 60s background relock works.
- Steps/sleep/snore values still come from the real DB; no placeholder strings.
- `onDraw` allocates nothing; tab switch stays under 16ms/frame on the device.
