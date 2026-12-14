# StepRaid

1. Open this folder in Android Studio (it creates the Gradle wrapper on sync).
2. Run on a phone (Android 8.0+). Install Health Connect from Play if on Android 13 or below.
3. In the app: tap "Grant permissions", set steps and watchlist, tap "Save and schedule".
4. In Google Fit / Pokemon GO, make sure Health Connect is the data source.

Step logging modes (pick in the app, then "Save and schedule"):
- Daily: one record around 22:00 covering midnight to then (overwritten if re-run).
- Spread: approximately every N minutes (15 minimum) inside a daily window (default 08:00 to 22:00), it writes the slice of the daily total
  matching the time elapsed. Android can delay or skip work, so neither the interval nor the daily total is guaranteed.
- One-time: add N steps over a chosen number of minutes. Paces above 150 steps/min are stretched to a longer duration.
All amounts are entered in km. Every mode writes generated distance and derived steps to Health Connect
as automatically recorded by a simulated watch. These are not real measurements and other apps may use them.
The app has three tabs: Distance, Raids and Pokédex. Save, permissions and status are shared below them.
After updating, tap "Grant permissions" again: distance is a new permission.
Raids (live and upcoming) are checked once a day at the time you pick in the app (default 09:00); the notification arrives then. Live alerts fire once per Pokemon and tier per day; upcoming alerts fire once per event.
Turn off battery optimization for the app so Android doesn't delay the workers.

## Multi-week simulated watch trial

1. Grant the Health Connect steps and distance permissions. Choose Spread and set the daily distance, interval and window. Existing run on/off settings are preserved when updating the app.
2. All generated distance and derived steps, including Daily and one-time entries, are sent through the watch writer as automatically recorded records from `Poke Pal / SIMULATED watch`. They are not real measurements and may affect Health Connect, fitness apps and game data. Disable the active run to stop scheduled writes. Previously written records are not automatically removed.
3. Keep the app installed, allow background activity and exempt it from battery optimization. Do not force-stop it. Android's WorkManager is inexact: battery restrictions, reboots, permission changes and other delays can cause gaps. A missed window is not necessarily recovered the next day.
4. The Distance tab shows the latest trial activity, refreshed when the app is reopened. `COMPLETE` can also mean no write was due. Detailed history remains in the app's private storage but is not viewable or exportable in the app, and is removed when app data is cleared or the app is uninstalled.
5. Periodically compare Health Connect records with what Pokémon GO displays. A successful write is not proof that Pokémon GO accepted it. This trial tests generated data and the phone-side writer, not a real watch, its sensors or connection, and it cannot guarantee uninterrupted operation for weeks.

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
