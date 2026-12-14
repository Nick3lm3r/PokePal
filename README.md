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
This branch has Distance, Raids and Pokédex tabs, plus an optional Spoofing tab enabled in GPS settings. Save, permissions and status are shared below them.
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

## GPS waypoint testing (`pokepal-rooted-gps` branch)

- Tap **Settings** at the top right for GPS/Health Connect permission controls, Developer options, and standard/rooted setup instructions. Turn **Spoofing** on to show its tab; turning it off hides the tab and stops the active GPS session (saving any captured walk samples). It is off by default. **Rooted** is also off by default and cannot be changed during an active GPS session.
- Choose **Map**, **Waypoint**, **Walk**, or **Fly** at the top of the **Spoofing** tab. Map shows map selection and walking waypoint travel; Waypoint saves the phone's real current location and offers walking waypoint travel; Walk shows recording and replay; Fly shows the map and saved destinations for instant arrival and roaming until Stop. Status and Stop remain available in every mode.
- Each mode puts using saved waypoints or walks first, followed by adding new ones. Setup instructions are below the mode's controls.
- Map mode uses an OpenStreetMap selector: long-press a point to open its name-and-save dialog. A visible **Save waypoint** button above the map also opens the dialog for the selected point. Save confirms success, selects the new waypoint, and returns to the saved-waypoint controls; errors are shown without closing the dialog. Visible map tiles are requested from OpenStreetMap; an internet connection is needed for uncached areas. Attribution is shown on the map.
- Save a named waypoint either from a fresh real device location or from the selected map point. Map and Waypoint use walking travel with a 0–1440 minute stay: tap **Travel, roam, then return**. The separate top-level **Fly** option selects Fly-until-Stop and hides the timed-stay field; there is no second movement selector.
- **Fly until Stop** jumps instantly to the saved waypoint after backend verification, then roams within **2 metres** until Stop, without an automatic return. It ignores the hidden timed-stay field. While Fly is running, long-press another map point and choose **Walk here**, or use **Walk Fly location to selected map point**. Adjustments walk from the current simulated position at 4.7 km/h, then resume roaming within 2 metres of the new destination.
- Map waypoint saving stays available during Fly, including after arrival. You can repeatedly save and select more waypoints without stopping the session. The saved-waypoint action becomes **Walk Fly location to saved waypoint** during Fly; selecting a new target while moving redirects from the current position rather than restarting at the real origin. Adjustments are immediate replacements, not a queued itinerary.
- The map centres on the Fly location when Fly starts. **Center map on Fly location** brings it back to the current simulated position after you pan elsewhere; the real-location control remains separate.
- Phone waypoint saving shows a busy button while acquiring GPS and saving, confirms success, and selects the new waypoint. Blank names are flagged at the name field. When a recording ends, the saved walk is selected and its saved/partial status is shown; walks still need at least two fixes to replay.
- Every trip obtains a fresh non-mock device location before simulation starts. No hardcoded start or previous simulated position is used. GPS must be enabled and precise location permission granted; stale, mock, low-accuracy and Poke Pal-generated fixes (including unflagged ones) are rejected as real starting points or walk samples. The emulator's actual starting location must be supplied through its Extended controls > Location.
- Walking travel is direct, at 4.7 km/h, not road/pedestrian routing. During timed stays, the location roams within **2 metres**, returns to the waypoint centre by the exact stay deadline, then walks back to its real starting location. A walking trip must fit within 24 hours. Recorded replay paths and stops are unchanged.
- **Record real walk** saves timestamped real location fixes in private storage. Stop ends the recording. Select a saved walk to approach its original start at walking speed, replay its original timing (including stops), and return directly to the real starting location. Gaps between GPS fixes are interpolated; they do not supply a detailed path. Very short or interrupted recordings may not be replayable; incomplete walks are retained rather than silently discarded.
- Recording and simulation are mutually exclusive. Sessions use a foreground notification with a Stop action and a bounded wake lock. Fly renews that lock hourly and runs until Stop or interruption; timed trips and recordings remain limited to 24 hours. Android may still interrupt the process, so this is not a guarantee of uninterrupted multi-week operation. Stop cancels travel immediately, without completing the return. GPS simulation removes its test providers on stop/completion so real positioning can resume; allow time for a real fix.
- Select Poke Pal under Developer options > Select mock location app for either backend. The test emulator can also be configured with `adb -s emulator-5582 shell appops set com.example.stepraid android:mock_location allow`. With **Rooted off**, normal Android mock locations must retain `isMock=true`, even if the companion hook is installed.
- With **Rooted on**, the app requires the companion root hook described below. It checks delivered GPS and network locations at the real origin before moving: both must have `isMock=false` and the hook acknowledgement for the current session. A missing/incompatible hook produces an explicit failure and provider cleanup instead of silently running a mock-mode route. Delivery flags continue to be monitored during the session.
- Removing the mock flag does **not** make generated locations genuine sensor measurements. Other apps may still reject them. This is **not** a verified Pokémon GO integration, and does not implement root/emulator concealment or a Play Integrity bypass.
- No automatic restart/replay occurs after process death or reboot. Check that simulation has stopped if the app is force-stopped. If location restoration fails, deselect Poke Pal as the mock location app. GPS routes do not write Health Connect data; the existing distance schedule is separate.
- Waypoints and walks are stored locally in the app's GPS database and excluded from cloud backup/device transfer. Clearing the app's storage or uninstalling it removes them. Do not use this test simulation while relying on navigation or emergency-location apps.

### Companion root hook (Android 16 / API 36)

The separate `root-hook` application is a legacy-Xposed module for a compatible system framework such as [Vector](https://github.com/JingMatrix/Vector), running under Magisk/Zygisk. Root access alone is insufficient. The hook deliberately supports API 36 only; other Android releases require separate compatibility work and are not silently accepted.

1. Use a disposable, isolated emulator. Installing a root framework changes its boot environment and requires a reboot. Do not patch shared SDK images or install this on a phone without separate consent.
2. Build the `app` and `root-hook` debug APKs with Android Studio/Gradle and install both on that emulator.
3. In Vector, enable **Poke Pal GPS root hook**, scoped **only to System Framework (`android`)**, then reboot.
4. Grant Poke Pal precise location permission and select it as the mock location app. In the top-right **Settings**, enable **Spoofing** and **Rooted**. Supply an actual emulator GPS fix before starting a trip.
5. Session status must explicitly report **Root hook verified: isMock=false**. Do not infer success from root access, a module checkbox, or the absence of an error in another app.

The hook changes only Poke Pal-owned test providers whose locations explicitly request the current rooted protocol. It does not globally replace `Location.isMock()`, modify other apps, or clear flags from unrelated providers. Simulated-source markers remain so the app will not record its own generated positions as a real walk. Disabling Rooted restores standard mock delivery; disabling the module requires a framework restart/reboot.

## Building the watchlist from your Pokédex
1. In the app tap "Scan Pokédex" and allow screen recording. Pokémon GO opens and recording starts.
2. Open the Pokédex and scroll the whole grid slowly, top to bottom.
3. Tap "Stop and scan" in the notification (or go back to the app and tap "Stop recording and scan"). The scan runs on its own.
   "Scan an existing screen recording" still takes a video you recorded yourself.
4. Compare the "caught" count in the result with the count in the game. If it is off, tune the constants at the top of DexScanner.kt
   (COLOR_MIN, SAT_MIN, and the sprite rectangle in scan()).
Missing Pokémon are matched by species, so "Shadow Latias" or "Mega Gengar" alert if Latias or Gengar is missing.
