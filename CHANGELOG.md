# Changelog

## v1.6.11
- **World map: NASA satellite imagery.** The day side is NASA's Blue Marble (real terrain, deserts, forests, ice and the ocean floor) and the night side is NASA's Black Marble — the real city lights seen from orbit, warmed a little and over a dim moonlit Earth. Both are public domain. In night red, the sunlit ocean now shows faintly instead of going black.

## v1.6.10
- **World map view** (new, in Views): an in-flight-style map with the real day/night line (soft twilight, city lights on the night side), the sun and moon where they're overhead, your home and up to five cities, and their local times along the bottom. At night it's drawn in the night red like everything else. Choose the cities in Views → World map → ⚙; home is your weather location. The time panel follows Clock side.
- **Clock on the right:** Look → Clock → **Clock side** (Left / Right) puts the clock on the right and the view's content — weather, photo, agenda, now playing — on the left. Every view, analog and digital; taps, pinch, swipes and the heart follow the content.

## v1.6.9
- **Four taps on the clock: Standard and back.** Tap the watch four times quickly to switch to the Standard face; four taps on Standard switch back to the face you had, in the style you had (the third tap's style step is undone). Works by day; at night every face is the red Standard clock anyway. On a face whose only tap action is this flip, a single tap on the clock still brightens the screen (after the short multi-tap wait); double-tap to unlock works anywhere off the clock.

## v1.6.8
- **Fix: open/close loop on a shaky mount.** Vibration made the posture unreadable for a few seconds, which closed Nightstand *and re-armed it*, so it reopened at the next steady moment — every 10–20 s in the car. A wobble now closes it without re-arming; only the screen going off, a clear pick-up (upright/flat) or a replug does.
- **Diagnostic logging** (Setup → Advanced): while on, every decision is logged with the whole picture observed at that moment — trigger state (charging, landscape, locked, armed, visible, in car, off-for-this-charge, recent launches), power (plug type, %, charging), screen and lock, posture, and every car signal (Android Auto from the car library *and* from its notification, car mode, connected and chosen Bluetooth devices, your settings) — plus touches, the long-press timer, window focus, Bluetooth link events and Android Auto changes. **Debug → Share telemetry** now sends it as a file. Bluetooth addresses are shortened to their last two bytes.
- **Android Auto, second signal:** its "running" notification also counts (uses the notification access Nightstand already has).
- **Leaving the car must hold 20 s** before Nightstand may open — a moment of "not in the car" while Android Auto or Bluetooth (re)connects no longer opens and closes it.
- **Off for this charge — palm or long press:** lay your hand flat on the screen (½ s) or press and hold one finger (1.5 s) and Nightstand closes ("Off until you unplug or pick up the phone"). It stays off for this charging session, which ends when you unplug **or when the phone is clearly picked up** (the accelerometer sees it upright or flat) — not by charge level, since battery protection stops charging while it's still on the stand. Taps, swipes, brightness drags and pinches never count.
- **Fix: Android Auto loop.** Wireless Android Auto doesn't switch the phone to car mode, so Nightstand opened, was covered by Android Auto's lock screen, and car vibration re-armed it — again and again. Android Auto is now detected directly (wired or wireless) under *Not in car mode*. And as a safety net, if Nightstand opens 3 times in 5 minutes without you unlocking the phone, it stays off for that charge.
- **Fix: car Bluetooth stuck "connected"** after the car (MBUX) was switched off. Nightstand now asks Android which devices are really connected — on plugging in, at screen off, when a link changes, when Bluetooth is turned off and when Settings opens — instead of relying on a disconnect message that can be missed.

## v1.6.6, v1.6.7
- Both released from the same code as v1.6.5 (the changes listed under v1.6.8 were not yet pushed when they were tagged).

## v1.6.5
- **Not in the car:** a phone in a car mount on a charger looks just like one on the nightstand (charging, sideways, still). New **Home → In the car** options keep Nightstand closed there:
  - **Not in car mode** (on by default): stays closed while Android Auto or the phone's car mode is on. No permission needed.
  - **Not on my car's Bluetooth**: choose your car from your paired devices (cars are listed first); while it's connected Nightstand won't open, and closes if it was showing. Asks for the *Nearby devices* permission.
  - When either applies, the section shows why ("Now: in the car (connected to …)"), and the Debug log records it.

## v1.6.4
- **Zoom out to the original photo:** the first pinch freezes the photo's slow pan. Spread two fingers to zoom in (up to 4×); pinch in to zoom out — all the way back to the whole photo as it first appeared, not just to where the pan had got to. **Double-tap the photo** (or leave it for a minute) to resume the slideshow — from the start of the photo if you zoomed all the way out, otherwise from where it paused.

## v1.6.3
- **Tachymeter taps:** tap the watch to start or stop — stopping and tapping again *continues* the timing; **double-tap resets** it; **triple-tap cycles the style** (Face → Day watch → Twilight watch), with a short label showing which.
- **Pinch to zoom photos:** spread two fingers on a photo to zoom in (up to 4×, about your fingers). While zoomed the photo holds and swipes are off. To go back — and resume the slideshow — pinch back in, **double-tap the photo**, or leave it for a minute.

## v1.6.2
- **Two modes, day and night:** at night every face shows the same night clock — the Standard face in red — whatever face or style is selected. **Style** (Face / Day watch / Twilight watch) applies by day. (1.6.1 let a face draw its own night look, so Twilight replaced the red night clock.)

## v1.6.1
- **Twilight is a look you choose, not a night mode:** with Style → Twilight the watch is shown at dusk (blue steel, glowing lume) all the time, by day and by night — it no longer waits for the light sensor.

## v1.6 — face plugins: styles, twilight, simpler settings
- **Twilight at night, in real colours:** a plugin can carry a `twilight` look — the whole watch at dusk in blue light with the lume glowing green, soft glow on the hands — shown at night for the *Watch · twilight* style (the owner's choice over the night red for this style). The live moon is dimmed; plugins without it keep the faint red silhouette.
- **Faces, simplified:** Look → Clock shows one **Face** row (opens the Faces page), a **Style** selector when the face offers more than one (face only / watch / twilight), and "Tap the face to time" only for faces with a chronograph. The **Faces** page lists the faces on this phone — Standard is built in and can't be removed; installed faces can be used, updated or removed — and the ones available in your face catalog, to install. "Install from a file…" moved there.
- **Face plugins with styles and capabilities:** a face pack can offer several styles — *face only*, *watch* (the whole watch, lume-only at night) and *watch · twilight* (the whole watch, its case faintly visible at night) — and declares capabilities (chronograph/tachymeter, moonphase, date). Tap-to-time follows the chronograph capability. One Speedmaster Moonphase plugin now offers all three styles.
- **Only the Standard face ships with the app** (permanent); the drawn Moonphase chrono face is no longer offered as a built-in choice — a saved choice falls back to Standard.

## v1.5 — faces: gallery, full watch, chronograph
- **Face gallery** (Look → Clock → Face gallery): every face in your face catalog (`catalog.json` in your face repository), with previews — Install, Update, Use, Remove — no files or links to type. A private catalog asks once for a read-only GitHub access token (paste from the clipboard; kept encrypted with the phone's keystore). Downloads are checked against the catalog's size and SHA-256; installed faces work offline; faces no longer needed can be removed (also ones imported from a file).
- **Tap the face to time (chronograph):** on faces with a chronograph (Moonphase chrono, photo faces) tap the clock by day to start — the centre chronograph hand sweeps from 12 at 8 beats a second and the 3 o'clock counter runs — tap again to stop (read the tachymeter at the red tip; a small readout shows the elapsed time and, for 7.2–60 s, "≈ N /h"), tap a third time to reset. Chronograph taps don't brighten or unlock; taps elsewhere and at night work as before. Look → Clock → "Tap the face to time" (on by default, shown for faces that have a chronograph).
- **Whole-watch photo faces:** a face pack can carry the whole watch — case, crown and pushers, lugs and bracelet — around the dial, lying on the black display with the bracelet running off the top and bottom. Pages make room for the case and crown so the right pane keeps its space; on Up next the bracelet stops above the notification strip. At night: the lume, optionally over a very faint silhouette of the watch in the night colour. Optional `watch` block in face.json (docs/clock-faces.md); existing packs are unchanged.

## v1.4.1
- **Clock faces (plugins):** the analog clock is drawn by a face with its own day and night looks (Look → Clock → Face). How to add one: docs/clock-faces.md.
- **Photo faces:** import a *face pack* (Look → Clock → Import face pack): a photo of your own watch's dial with its real hands cut out and turned to the time (sweeping small seconds, date on the crescent hand, soft shadows), and a real moon sliding through the window to tonight's phase. Packs stay in the app's private storage; the format is in docs/clock-faces.md. At night the lume-only face shows.
- **New face: Moonphase chrono** — a black-dial moonphase chronograph after the owner's calibre-9904 watch (no brand marks): tachymeter bezel, polished flange, lumed batons and leaf hands, 3 o'clock counter at rest, date ring with a crescent-tipped date hand and sweeping small seconds at 9, and a live moonphase at 6 showing tonight's real lunar age. At night only the lume glows, in the night colour.
- **Sweeping second hand**, like a high-end automatic: it glides in 8 small steps a second (a 28,800 vph movement, as in Omega and Breitling calibres) instead of jumping once a second. Look → Clock → Second hand motion: **Sweep** (default) / Tick. The face redraws 8 times a second only while the second hand shows; "Second hand at night: off" still turns it off at night to save power.

## v1.4 — skip and like photos
- **Like: a heart on the photo** (top-right, by day). Always there but faint; touching the photo brings it to full view and it fades back after 3 s. Tap it to like (fills pink, toast "Liked · shows more often · ★ in Gallery"); tap again to unlike. A liked photo shows more often (about 1 pick in 5 goes to a liked photo that has rested a day, plus a ranking boost), the model learns from it, and it is never hidden as a look-alike. Likes survive "Reset learning".
- **Synced with the gallery's Favorites:** a like stars the photo on the phone (MediaStore favourite), and photos you star in the gallery count as liked. Android asks once to confirm — not possible over the lock screen, so likes are queued and confirmed in one prompt the next time Nightstand's settings open; allowing "Media management" (Views → Photos ⚙ → Likes) skips the prompt. Switch: "Also star in the gallery".
- **Swipe up on a photo: "not this one again".** For a good photo you've just seen enough: only that photo (and its burst — near-identical shots seconds apart) stops showing. Nothing is learned: no look-alikes hidden, the model isn't taught it's junk. Swipe down still means junk (hides look-alikes, teaches the model). The photo flies up, a lighter tick, toast "Won't show this one again · Undo". By day only, like swipe down.
- **Hidden photos** (Views → Photos ⚙) has a **Skipped** tab; restoring a skip just lets it show again (it isn't a "like").

## v1.3.3
- **Pull down on Home checks for a new version now** (was: at most once a day). Below the status: "up to date · checked 10:42".
- **Version always matches the release:** CI now takes the app version from the release tag (v1.3.2 was tagged a minute before its version bump and reported itself as 1.3.1). Build number = major·10000 + minor·100 + patch.
- **No more jump at the top of each minute:** burn-in protection used to move the whole picture 8 dp at every :00; it now drifts continuously around the same square (80 min a loop), too slowly to see.

## v1.3.2
- **Fix: closed and reopened every minute or so on a full battery.** A wireless pad at 100 % cuts power for a few seconds to top up; Android reports that as unplug + replug, and Nightstand closed on the unplug. Now power must stay off for 12 s before Nightstand closes (lifting the phone still closes it at once).
- **Photos crash-loop guard:** if the app dies while the image model is running (a native crash in the Play-services runtime can't be caught), the next start skips that photo; after two such deaths in a row Smart selection suspends itself and Photos shows photos in random order instead of closing and reopening. Debug → Smart photos shows "SUSPENDED" with **Retry the model**.
- **Telemetry** (Debug tab → Telemetry, Share): a log that survives restarts — why Nightstand opened and closed, power events, photo changes with memory use, model load/unload, memory warnings, crashes, and Android's own record of why the app's process last ended (crash, out of memory, ANR…). Text only: no photos, names or message content.

## v1.3.1
- **Fix: always opened on Clock + weather.** Samsung's light sensor often reports 0 lux right after the screen turns on; that bogus first reading counted as red, so Photos was swapped for Weather on every launch. A first 0-lux reading now waits 1.5 s for a real one (still 0 → a truly dark room → red).
- **Red overrides, doesn't select:** whenever red begins on Photos (at launch in a dark room or as the room darkens), Weather is shown instead; "last used" stays Photos, the display returns to Photos when red ends, and the next launch in daylight opens on Photos. Swiping to a view yourself makes it the new choice.

## v1.3 — message badges
- **Message badges** (Look → Messages): unread messaging apps as icon + count, nothing else. Vertical (right) or horizontal (bottom); own strip (views shrink, only while there are messages) or overlay (dark pill on top; horizontal hugs the bottom-right corner); steady or fading (dims to 45 % after 5 s, back to full when something new arrives). Night: monochrome app icon in a ring. Up to 5 apps, then "+N". Shown in the Look preview (sample apps when nothing is unread).

## v1.2 — leaner, with backups and updates
**Added**
- **About & credits** (Setup): Open-Meteo attribution (CC BY 4.0), Apple's MobileCLIP licence, LiteRT/AndroidX/Kotlin.
- **Back up learning** (Views → Photos ⚙): export/import swipes, hidden/restored photos and learned taste to a file; matches photos by capture time on a new phone.
- **Update available** card on Home: checks GitHub releases (vX.Y with an APK) once a day.
- **Automatic builds** (GitHub Actions): every push builds and tests; publishing a vX.Y release attaches the signed APK.
- **Motion to wake** (Look → Night mode, on by default): a bump of the nightstand brightens the night display for a few seconds.

**Removed**
- Big clock view (Weather, Up next, Now playing and Photos remain).
- Learned "expected" alarms and the alarm memory from Google's notifications; alarms come from Android plus the recheck after hidden Routine times.
- Timer readers other than Android 17's (Google Clock); the "Alarms from other apps" placeholder.
- Prototype drawing files and research for dropped ideas (Outlook/Teams, old settings mockups).

## v1.1 — smart photos
- **Smart selection** (Views → Photos ⚙): an on-device image model (MobileCLIP-S0, run by LiteRT from Google Play services) scores each photo once, just before it would show; scores persist, so known photos never load the model. The model is downloaded on first use (or imported), not bundled — APK 2.9 MB.
- **Swipe down on a photo** (by day) hides it and its look-alikes ("junk, never again"), with Undo; strictness Strict / Normal / Wide. No swipe-to-hide at night; brightness drags on the clock half of the Photos view.
- **One per burst:** photos seconds apart that look alike show as one.
- **Categories:** firearms are keep; food, memes, drawings and other utility shots are junk.
- **Memory:** model loads only for unscored photos and unloads after 30 s idle, on hide, screen off or memory pressure. Background scoring while the Photos view is up (≤300 per night).
- **Hidden photos** review with Restore; Reset learning; Debug shows model state, counts and per-photo time (~56 ms on the S26 Ultra).

## v1.0.6
- **Charging ring** (top-left): level arc, charge-limit tick (Samsung limit learned automatically), centre fills to a solid disc at the limit, lightning bolt while plugged in; green by day, night colour at night. Option: hide above 95 % (Look → Charging). *(1.0.5–1.0.6)*
- **Night photos:** when night begins on Photos, the display moves to Clock + weather; swiping back shows photos in full colour, dimmed with the clock. *(1.0.4)*
- **Alarm marker:** a triangle on the clock's tick ring — solid within 12 h, hollow 12–24 h. *(1.0.2–1.0.3)*
- **Alarms fix:** Google Clock alarms that report no owner are shown; Routine/Bedtime times can be hidden ("Not my alarm"). Pull down to refresh in settings. *(1.0.1)*

## v1.0 — first stable version
Bedside StandBy-style display for the Galaxy S26 Ultra.
- **Trigger:** charger + sideways + still + locked → shows over the lock screen; closes when lifted or unplugged.
- **Night mode:** room-light driven; pure red (or deep / warm / amber); brightness by swipe or slider; second hand off at night (power).
- **Views:** Clock + up next (Google Calendar, notifications) · Clock + weather (iPhone layout) · Big clock · Clock + photos · Clock + now playing (Spotify / any player, with controls). Swipe to cycle; order, on/off and start view in settings.
- **Alarms & timers:** next clock alarm within 24 h; running/paused timers incl. Android 17 Google Clock; last-minute big countdown; Samsung Routines/Bedtime filtered; recheck after them; alarm learned from notifications and earlier nights ("expected").
- **Settings app:** Home · Views · Look · Setup · Debug (hidden by default); crash reports on Home.
- **Robustness:** 71 tests (trigger path, lifecycle, gestures, corrupted settings, fuzzing); 5 screen shapes verified.
- **Power:** wake-up accelerometer with batching (no all-night wake lock), low frame-rate hint, per-minute redraw at night.
- **Size:** 1.9 MB release build.

## 0.x — development
0.1 prototype → 0.2 views & analog clock → 0.3 weather/photos/now playing → 0.4 pure red, weather centring → 0.5 tabbed settings → 0.6 size 23→1.9 MB → 0.7.x alarms & timers, Android 17 timers, learned alarms, robustness & power, iPhone weather layout.
