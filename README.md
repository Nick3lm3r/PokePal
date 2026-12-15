# PokePal

1. Open this folder in Android Studio (it creates the Gradle wrapper on sync).
2. Run on a phone (Android 8.0+). Install Health Connect from Play if on Android 13 or below.
3. In the app: tap "Grant permissions", set distance and watchlist, then tap "Save changes" for distance settings.
4. In Google Fit / Pokemon GO, make sure Health Connect is the data source.

Distance logging modes (pick in the app, then "Save changes"):
- Daily: one record around 22:00 covering midnight to then (overwritten if re-run).
- Spread: starts at its first run inside the daily window (default 08:00 to 22:00), then writes approximately every N minutes (15 minimum).
  It does not backfill from the start of the window: the daily target is spread over the remaining time, and each record covers only elapsed time.
  Android can delay or skip work, so neither the interval nor the daily total is guaranteed.
- One-time: add N steps over a chosen number of minutes. Paces above 150 steps/min are stretched to a longer duration.
One-time entries run over the selected duration (or an automatic duration) and add records as time elapses; keep the app open until complete.
All amounts are entered in km. Every mode writes generated distance and derived steps to Health Connect
as automatically recorded by a simulated watch. These are not real measurements and other apps may use them.
The app has three tabs: Distance, Raids and Pokédex. Status shows only information relevant to the selected tab.
Distance settings, including the Daily/Spread switches and reporting window, remain pending until **Save changes**.
Save appears for unsaved changes on the Distance tab. A successful save shows **Saved successfully** beside the
automatic-run controls and in a snackbar. Invalid settings show an error instead of being silently applied.
Manual writes show progress and **Distance added successfully** beside their button and in a snackbar, or an explicit failure.
Their buttons are disabled while writing. One-time writes use the saved stride and do not save pending automatic-run changes.
After updating, tap "Grant permissions" again: distance is a new permission.
Raids (live and upcoming) are checked once a day at the time you pick in the app (default 09:00); the notification arrives then. Live alerts fire once per Pokemon and tier per day; upcoming alerts fire once per event.
Turn off battery optimization for the app so Android doesn't delay the workers.

## Multi-week simulated watch trial

1. Grant the Health Connect steps and distance write permissions. Choose Spread, set the daily distance, interval and window, then tap **Save changes**. Existing saved run settings are preserved when updating the app.
2. All generated distance and derived steps, including Daily and one-time entries, are sent through the watch writer as automatically recorded records from `PokePal / SIMULATED watch`. Older records may retain the previous `Poke Pal` device manufacturer. They are not real measurements and may affect Health Connect, fitness apps and game data. Disable the active run and save to stop scheduled writes. Previously written records are not automatically removed.
3. Keep the app installed, allow background activity and exempt it from battery optimization. Do not force-stop it. Android's WorkManager is inexact: battery restrictions, reboots, permission changes and other delays can cause gaps. A missed window is not necessarily recovered the next day.
4. The Distance tab shows the latest trial activity, refreshed when the app is reopened. `COMPLETE` can also mean no write was due. Private trial logs are separate from the Health Connect record viewer below and are removed when app data is cleared or the app is uninstalled.
5. Periodically compare Health Connect records with what Pokémon GO displays. A successful write is not proof that Pokémon GO accepted it. This trial tests generated data and the phone-side writer, not a real watch, its sensors or connection, and it cannot guarantee uninterrupted operation for weeks.

## Health Connect history

On Distance, tap **View steps and distance history**, then allow read access. This viewer reads steps and
distance from **every source in Health Connect**, not only PokePal. It does not directly connect to Google Fit:
Fit records appear only if Fit shares them with Health Connect. Records never shared with Health Connect cannot be shown.

History is ordered newest first, with **Load more** for older pages and **Refresh history** for new records.
While a PokePal run is active, a separate in-progress row shows its target and logged progress; it is app status,
not an additional Health Connect record, and disappears when the run finishes.
Tap a record for start/end times with timezone, source package, recording method, device, record/client IDs,
client version and last-modified time. Raw overlapping records are not deduplicated and are not an activity total.
Viewing history does not add, edit or delete records, and read permission is separate from the writer permissions.
On supported phones, granting step-read access may enable Health Connect on-device step tracking.

**Allow older history** requests the additional historical-read permission on supported Health Connect versions.
Without that permission/support, this viewer explicitly limits reads to the last 30 days. With it, all available
steps and distance history can be paged through. Records are read only while this screen is in the foreground
and are not exported or saved to an app database. Permission denials, unavailable Health Connect and read failures
are shown in the viewer; failures can be retried without advancing past unseen records.

## Editing starred lists

Each list editor shows all available entries when the search is empty; check or uncheck entries to change the list. The Forms alert category only alerts for the specific forms checked on the Forms list. Other enabled categories, including All, can still alert for a Pokémon on another list.

## Building the watchlist from your Pokédex
1. In the app tap "Scan Pokédex" and allow screen recording. Pokémon GO opens and recording starts.
2. Open the Pokédex and scroll the whole grid slowly, top to bottom.
3. Tap "Stop and scan" in the notification (or go back to the app and tap "Stop recording and scan"). The scan runs on its own.
   "Scan an existing screen recording" still takes a video you recorded yourself.
4. Compare the "caught" count in the result with the count in the game. If it is off, tune the constants at the top of DexScanner.kt
   (COLOR_MIN, SAT_MIN, and the sprite rectangle in scan()).
Missing Pokémon are matched by species, so "Shadow Latias" or "Mega Gengar" alert if Latias or Gengar is missing.
