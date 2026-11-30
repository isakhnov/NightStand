# Clock faces (plugins)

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
- Don't draw third-party logos or brand names (the repository is public).
