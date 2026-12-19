# Habit Tracker - build plan (feature-first)

## Package layout (real)
- `com.buddyapps.habittracker.app` -> `MainActivity.java` (thin: loads repo, builds/wires HabitsView, refreshes on resume/rollover).
- `com.buddyapps.habittracker.features.habits` -> `Habit.java` (model), `HabitRepository.java` (SharedPreferences + org.json persistence), `HabitStreaks.java` (streak + done-count logic), `HabitsView.java` (list UI + add/delete dialogs, in-place toggle updates).
- `com.buddyapps.habittracker.core` -> `DateUtils.java` (yyyy-MM-dd today/prevDay/isValidDay with strict round-trip), `Prefs.java` (SharedPreferences wrapper).
Rule: a feature never imports another feature; features may use core; no God class.

## Files
- `AndroidManifest.xml` - package `com.buddyapps.habittracker`, launcher `.app.MainActivity` (exported=true), theme `@android:style/Theme.DeviceDefault`, icon `@drawable/ic_launcher`.
- `res/drawable/ic_launcher.xml` - simple vector icon.
- `app.properties` - versionCode=3, versionName=1.0, minSdk=26.

## Screen (single activity, vertical LinearLayout in ScrollView)
1. Title "Habits".
2. Summary TextView: "X of Y done today" + horizontal ProgressBar (max = habit count).
3. Habit rows (one LinearLayout each): CheckBox (done today) | name TextView | streak TextView ("N days" / "No streak") | Delete "X" Button.
4. Empty state TextView when list is empty.
5. Footer "+ Add habit" Button -> AlertDialog (name only) with Save/Cancel. Save validates non-blank name (inline error, dialog stays open).
Delete = AlertDialog confirm.
Insets: root applies system window insets as padding so content stays clear of status/gesture bars.

## Data model
Habit: id (long), name, target (int, default 1), doneDates (set of "yyyy-MM-dd" strings, keep last ~400). No emoji field.

## Storage
SharedPreferences "habits", key "habits" = JSON array of {id,name,target,dates:[...]}, plus "lastSeenDay". Save on every mutation; load in onCreate. Fallback to empty list on parse error. Unknown/old JSON keys (e.g. emoji) are tolerated on load.

## Date + streak
- today() = local yyyy-MM-dd (strict, non-lenient). isValidDay round-trips.
- Streak = count back from today while date present; if today not done, start from yesterday.
- Rollover: onResume compares lastSeenDay to today and refreshes; checkboxes read from doneDates.
- Toggle uses current DateUtils.today() at tap time (midnight-safe); updates row streak + summary/progress in place (no list jump).

## Edge cases
- Empty/whitespace name -> inline "Required" error, dialog stays open.
- No emojis anywhere in the app (no emoji field/input/storage/UI).
- target stored; "xN" shown if >1 (no multi-per-day tracking).
- Duplicate ticks ignored (Set semantics).
- Delete last habit -> "0 of 0", ProgressBar hidden.

## Algorithms (v4)

### Day key
- `today()` = local date formatted as `yyyy-MM-dd` (`SimpleDateFormat`, US locale, non-lenient). 
- `isValidDay(s)` = matches `\d{4}-\d{2}-\d{2}` AND parses with non-lenient formatter AND round-trips to the same string (rejects impossible dates like 2026-02-31).
- `addDays(day, delta)` parses day, adds delta calendar days, formats back.

### Data model
- Habit: `id, name, target (>=1), unit, chart (0 heatmap,1 bars,2 line), progressByDate: Map<yyyy-MM-dd, count>`.
- `getCount(day)` = stored count or 0. `isDoneOn(day)` = count >= target.
- `setCount(day,c)` clamps to [0,target], removes entry when 0.
- `toggleOrIncrement(day)`: if count >= target -> set 0; else set count+1. (target==1 behaves as toggle; target>1 increments then resets.)

### Persistence
- SharedPreferences `habits`, key `habits` = JSON array of {id,name,target,unit,chart,progress:{date:count,...}}.
- Load: if key missing -> seed mock data, save it, set lastSeenDay=today. If JSON parse error -> return empty list (do not overwrite).
- Tolerates old format (`dates` array) and unknown keys (e.g. old `emoji`).
- Keeps last ~400 dated progress entries per habit when saving.

### Seed mock data (first run only)
- Habits: Morning Exercise (target 1, heatmap), Meditation (1, heatmap), Reading (20 pages, bars), Drink Water (2 glasses, line). All done today.
- For each habit, for i in 0..59 days back from today:
  - day = today - i
  - done = (i == 0 ? true : (abs(hash(name + "|" + day)) % 100) < 70)
  - if done: progress[day] = target

### Streak
- cursor = today; if not done on today cursor = prevDay(today) (so streak shows before today's tick).
- count = 0; while done on cursor: count++; cursor = prevDay(cursor); (max 400 iterations safety bound).
- `completedDays` = number of days where count >= target.

### Rollover / midnight safety
- On resume: if lastSeenDay != today, store lastSeenDay=today and refresh UI.
- On toggle tap: use `DateUtils.today()` at tap time; if it differs from the row's rendered day -> full refresh (no stale write).

### UI update rule
- Toggle tap saves immediately and updates only that card + its state (no full list rebuild) to avoid scroll jump.
- Add/delete/rollover triggers full render.

### Chart algorithms (custom onDraw)

#### Heatmap (rounded "dots"/squares)
- Layout: cell=7dp, gap=2dp, radius=2dp, rows=6. cols = max(1, floor((width+gap)/(cell+gap))). Grid aligned to bottom of view.
- Day mapping: rightmost column = most recent. For col,row (row 0 = top):
  - daysBack = (cols-1-col)*rows + (rows-1-row)
  - day = addDays(today, -daysBack)
- Lit decision (deterministic): `lit = habit.isDoneOn(day) OR (abs(hash(habit.name + "|" + habit.id + "|" + day)) % 100) < 35`
  - Actual completed days are always lit; ~35% of remaining days are lit for visual texture (combined with real history gives a full-looking mock).
- Paint: lit = card tint color, alpha 217 (~85%); unlit = white, alpha 31 (~12%).

#### Bars
- 14 bars, barW=10dp, gap=4dp, corner radius=3dp, centered horizontally.
- Height per bar i: t = (abs(hash(seedKey + "|bar|" + i)) % 100) / 100.0; h = 18dp + (min(viewH,50dp)-18dp)*t. Drawn from bottom.

#### Line chart
- 9 points, padX=6dp, padTop=6dp, padBottom=6dp.
- For point i: t = (abs(hash(seedKey + "|line|" + i)) % 100) / 100.0.
  - x = padX + usableW * i/(n-1)
  - yNorm = 0.2 + 0.65*t
  - y = padTop + usableH - yNorm*usableH
- Draw order: soft area fill (white alpha 26 ~10%) under polyline to bottom baseline, then 2.5dp tint line (round caps/joins), then 2dp radius tint dots at each point.

### Color mapping
- Card color by index % 4: #EC3204, #8C17A0, #4CA953, #1E8AE0.
- Chart tint by index % 4: #F7D6C7, #E4DCE6, #CFEBD0, #D6ECFB.
