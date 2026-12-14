# StepRaid

1. Open this folder in Android Studio (it creates the Gradle wrapper on sync).
2. Run on a phone (Android 8.0+). Install Health Connect from Play if on Android 13 or below.
3. In the app: tap "Grant permissions", set steps and watchlist, tap "Save and schedule".
4. In Google Fit / Pokemon GO, make sure Health Connect is the data source.

Step logging modes (pick in the app, then "Save and schedule"):
- Daily: one record around 22:00 covering midnight to then (overwritten if re-run).
- Spread: every N minutes (15 minimum) inside a daily window (default 08:00 to 22:00), it writes the slice of the daily total
  matching the time elapsed. The total reaches your daily number when the window closes.
- One-time: add N steps over a chosen number of minutes. Paces above 150 steps/min are stretched to a longer duration.
All amounts are entered in km. Each write adds a distance record and a steps record (km / stride length),
because Health Connect and some apps use steps, others use distance.
The app has three tabs: Distance, Raids and Pokédex. Save, permissions and status are shared below them.
After updating, tap "Grant permissions" again: distance is a new permission.
Raids (live and upcoming) are checked once a day at the time you pick in the app (default 09:00); the notification arrives then. Live alerts fire once per Pokemon and tier per day; upcoming alerts fire once per event.
Turn off battery optimization for the app so Android doesn't delay the workers.

## Building the watchlist from your Pokédex
1. In the app tap "Scan Pokédex" and allow screen recording. Pokémon GO opens and recording starts.
2. Open the Pokédex and scroll the whole grid slowly, top to bottom.
3. Tap "Stop and scan" in the notification (or go back to the app and tap "Stop recording and scan"). The scan runs on its own.
   "Scan an existing screen recording" still takes a video you recorded yourself.
4. Compare the "caught" count in the result with the count in the game. If it is off, tune the constants at the top of DexScanner.kt
   (COLOR_MIN, SAT_MIN, and the sprite rectangle in scan()).
Missing Pokémon are matched by species, so "Shadow Latias" or "Mega Gengar" alert if Latias or Gengar is missing.
