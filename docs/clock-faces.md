# Clock faces (plugins)

**Day and night.** There are two modes, set by the light sensor. By day the selected
face is drawn in its chosen style (face / day watch / twilight watch); at night every
face shows the same night clock — the Standard face in the night colour
(`ClockFaces.forMode`). A face's own `drawNight` is therefore not used by the pages.

The analog clock is drawn by a **clock-face plugin**. Nightstand ships the
*Standard* face; others can be added without touching the pages.

## Adding a face

1. Create an `object` implementing `com.nightstand.clock.faces.ClockFace`:

   ```kotlin
   object MyFace : ClockFace {
       override val id = "my_face"            // stored in Prefs; never change it
       override val title = "My face"         // chip label in Look → Clock
       override val subtitle = "One line about it"
       override val markRing = 0.86f          // where alarm/timer marks go (× r)

       override fun drawDay(c: Canvas, f: FaceFrame, overlay: ((Canvas) -> Unit)?) { … }
       override fun drawNight(c: Canvas, f: FaceFrame, overlay: ((Canvas) -> Unit)?) { … } // optional
   }
   ```

2. Add it to `ClockFaces.all`. A *Face* picker appears in Look → Clock as soon
   as there is more than one face.

## Rules

- Draw inside radius `f.r` around `(f.cx, f.cy)`; the background is already black.
- Call `overlay(c)` after the dial and before the hands: it draws the alarm
  triangle and the timer arc on the ring at `markRing × r`.
- **Night:** use only `f.palette.red` (and its alpha shades via
  `palette.redAlpha`). A natural night face is the watch in the dark: only the
  lume shows, in the night colour.
- Seconds: honour `f.showSeconds`; with `f.sweep` advance the hand in
  1/`AnalogClock.BEATS` s steps (`AnalogClock.secondDegrees`). The face may be
  redrawn 8× a second, so pre-build `Path`s and `Paint`s; don't allocate per frame.
- Burn-in shift is applied by the page; don't move the face yourself.
- **Chronograph:** set `hasChronograph = true` if the face has one, and draw the
  chronograph seconds hand and counters from `f.chronoMs` (0 = at rest at 12) using
  `Chronograph.secondsDeg / minutesDeg / hoursDeg`. Nightstand then lets the user
  tap the face (by day) to start / stop / reset it, redraws at the beat rate while
  it runs, and shows the elapsed-time / tachymeter readout itself. Photo faces get
  this automatically when the pack has a `chrono` hand.
- Don't draw third-party logos or brand names (the repository is public).

## Photo faces (face packs)

A **face pack** is a `.zip` imported in Look → Clock → *Import face pack*. It is
drawn by `PhotoFace` (`clock/faces/FacePacks.kt`) and lives only in the app's
private storage — packs are made from photos of someone's own watch and are
never part of this repository or the APK.

A flat zip of `face.json` plus PNGs (no folders; `.png` and `face.json` only;
≤ 12 MB a file, 48 MB in all):

- `dialFile` — hands-free dial photo, centred, transparent outside the bezel;
  `dialRadiusPx` is the bezel radius in that image.
- `windowMask` (+ `windowMaskScale`) — grey mask of the moon window, same frame.
- `moon` — `{file, radiusPx, radiusR, y, travelR}`: a moon image that slides
  across the window with the real lunar age (new moon hidden left, full centred),
  clipped by the mask.
- `hands` — `hour`, `minute`, `chrono` (at rest at 12), `date`, `seconds`,
  `ctr_hour`, `ctr_min`: `{file, pivotX, pivotY, lengthPx, lengthR}`; each sprite
  points up with its pivot at (`pivotX`, `pivotY`) in sprite pixels; drawn scaled
  so `lengthPx` becomes `lengthR × R`, with a soft shadow.
- `subdials` `{date:[x,y], counter:[x,y]}`, `dateDeg0` (angle of day 1),
  `capCenter` / `capSub` `{file, radiusPx, radiusR}` (hub caps over the hands),
  `chronoTail`, `markRing`. Lengths are fractions of R unless they end in `Px`.

At night a photo face shows the drawn lume-only face (in the night colour).

### Whole watch (optional `watch` layer)

A pack may show the **whole watch**, not just the dial: case, crown and pushers,
lugs and bracelet, lying on the black display. Add to `face.json`:

```json
"watch": {"file": "watch.png", "nightFile": "watch_night.png",
          "dialCenterPx": [477, 805], "dialRadiusPx": 404,
          "extentLeft": 1.059, "extentRight": 1.178, "bleedVertical": true}
```

- `file` — the watch cut out (transparent background), drawn behind the dial;
  `dialCenterPx` / `dialRadiusPx` say where its bezel is, so it lines up with `dialFile`.
- `extentLeft` / `extentRight` — how far the watch reaches beyond the bezel centre,
  in multiples of the bezel radius (1 = just the dial). Pages size the clock so the
  case and crown fit and the right-hand pane keeps its room (`FaceLayout.fit`).
- `bleedVertical` — the bracelet runs off the top and bottom of the screen (it is
  kept above the notification strip on the Up next view).
- `nightFile` (optional) — a grey silhouette shown at night in the night colour
  (very faint, ~10 %), under the lume. Leave it out for lume only.

Packs without `watch` are unchanged. Faces in code can do the same through
`ClockFace.extentLeft` / `extentRight` / `bleedsVertically`.

## Face gallery (catalog)

Look → Clock → **Face gallery** reads one `catalog.json`
(`FaceGallery.DEFAULT_CATALOG`: the root of the owner's face repository) and lists
its packs:

```json
{"kind": "nightstand-facepacks", "format": 1, "packs": [
  {"id": "photo_moonphase", "title": "…", "subtitle": "…", "version": 2,
   "zip": "facepacks/x-facepack.zip", "bytes": 1643549, "sha256": "…",
   "preview": "facepacks/x/preview.png"}]}
```

`zip` and `preview` are relative to the catalog's URL (or absolute, as `url` /
`previewUrl`). `id` must equal the pack's `face.json` id. A download whose size or
SHA-256 differs is rejected; a higher `version` shows *Update*. Installed packs
record their catalog version in `source.json` next to the pack.

A private catalog (a private GitHub repository) answers 404 without a key: the
gallery then asks once for a read-only access token, sent as
`Authorization: token …` and stored encrypted with an Android Keystore key.

## Styles and capabilities (face plugins)

Every face is a plugin. Only **Standard** ships with the app (`ClockFace.builtIn`,
it can't be removed); all others are face packs. A plugin declares:

- **`styles`** — how it can be shown; Look → Clock lets the owner pick one
  (`Prefs.faceStyle`, default: the first offered in this order):
  - `face` — the dial only;
  - `watch` — the whole watch (needs a `watch` block); lume only at night;
  - `twilight` — the whole watch with its case faintly visible at night (needs
    `watch.nightFile`).
- **`capabilities`** — what the app may offer for it: `chronograph` (tap the face
  to time, tachymeter readout), `moonphase`, `date`. A pack can't claim what it
  can't draw: `chronograph` needs a `chrono` hand, `moonphase` the `moon` block and
  `windowMask`, `date` a `date` hand. Without the lists, both are implied from the
  pack's parts (format 1 packs: one style — `face`, or `watch`/`twilight` when they
  have a watch block without/with `nightFile`).

```json
{"format": 1, "id": "photo_moonphase", "title": "Speedmaster Moonphase",
 "styles": ["face", "watch", "twilight"],
 "capabilities": ["chronograph", "moonphase", "date"], "watch": {…}, …}
```

API: `face.styles`, `face.capabilities`, `face.styled(style)` (a view of the
same plugin; itself if the style isn't offered). `ClockFaces.current(context)`
already returns the selected face in its chosen style.

### Twilight (optional)

```json
"twilight": {"watchFile": "twilight_watch.png", "moonDim": 0.3,
  "hands": {"hour": {"file": "twl_hour.png", "glow": "twl_glow_hour.png", "glowPivotX": 60}, …}}
```

The night look of the *Watch · twilight* style, in real colours: `watchFile` is the
whole watch at dusk in the same frame as `watch.file`; each hand has a dusk sprite
with the same pivot and length as its day hand, and an optional wider glow sprite
(pivot x `glowPivotX`) drawn under it. Hub caps are dimmed; the moon is drawn at
`moonDim`. Without a `twilight` block, the style uses `watch.nightFile` (a faint
silhouette in the night colour).
