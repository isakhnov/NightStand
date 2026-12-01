package com.nightstand.clock.faces

import android.content.Context
import android.graphics.Canvas
import com.nightstand.AnalogClock
import com.nightstand.Palette
import com.nightstand.Prefs
import java.util.Calendar

/**
 * Everything a face needs for one frame. [r] is the radius the face may fill;
 * [palette] is the day or night (red) palette — a night face should draw only
 * in [Palette.red] shades so the room stays dark-adapted.
 */
class FaceFrame(
    val cx: Float, val cy: Float, val r: Float,
    val time: Calendar,
    val palette: Palette,
    /** The user wants a second hand (and it's allowed now: day, or night if enabled). */
    val showSeconds: Boolean,
    /** Sweep (8 beats/s) rather than tick. */
    val sweep: Boolean,
    val density: Float,
    /** Chronograph elapsed time (0 = at rest at 12) and whether it's running. */
    val chronoMs: Long = 0,
    val chronoRunning: Boolean = false,
) {
    val night get() = palette.night
}

/**
 * A clock-face plugin: draws the analog clock in place of the standard face,
 * with its own day and night looks. Faces are plain Kotlin objects registered
 * in [ClockFaces]; see docs/clock-faces.md.
 *
 * Contract:
 *  - draw inside the circle of radius [FaceFrame.r] around (cx, cy); the page
 *    has already painted the black background;
 *  - call [overlay] after the dial and before the hands — it draws Nightstand's
 *    alarm triangle and timer arc on the ring at [markRing] × r;
 *  - no allocations per frame in the hot path (it may run 8×/s);
 *  - at night use only the palette's night colour (no white, no other hues).
 */
/** How a face plugin can be shown (a plugin offers one or more; Look → Clock picks one). */
enum class FaceStyle(val label: String) {
    FACE("Face"),                 // just the dial
    WATCH("Day watch"),           // the whole watch: case, crown, bracelet, in daylight
    TWILIGHT("Twilight watch"),   // the whole watch at dusk, lume glowing
}

/** What a face can do; the app enables features from these (e.g. tap to time needs CHRONOGRAPH). */
enum class FaceCapability { CHRONOGRAPH, MOONPHASE, DATE }

interface ClockFace {
    val id: String
    val title: String
    val subtitle: String

    /** Ships with the app and can't be removed (the Standard face). */
    val builtIn: Boolean get() = false

    /** Styles this face offers. */
    val styles: Set<FaceStyle> get() = setOf(FaceStyle.FACE)

    /** This face shown in [style] (falls back to itself if it doesn't offer it). */
    fun styled(style: FaceStyle): ClockFace = this

    val capabilities: Set<FaceCapability> get() = if (hasChronograph) setOf(FaceCapability.CHRONOGRAPH) else emptySet()

    /** Where alarm/timer marks sit, as a fraction of r (1 = the outer tick ring). */
    val markRing: Float get() = 1f

    /** Has a chronograph (seconds hand + counters) that tapping the face can run; draw it from FaceFrame.chronoMs. */
    val hasChronograph: Boolean get() = false
    /**
     * Horizontal room the face needs beyond its centre, in multiples of r: 1 for a
     * plain dial; a whole watch needs more (case on the left, crown on the right).
     * Pages size and place the clock with these ([FaceLayout]).
     */
    val extentLeft: Float get() = 1f
    val extentRight: Float get() = 1f
    /** Draws beyond the top and bottom of its box (a bracelet running off the screen). */
    val bleedsVertically: Boolean get() = false

    fun drawDay(c: Canvas, f: FaceFrame, overlay: ((Canvas) -> Unit)?)

    /** Night (red) face. Default: the day design in the night palette. */
    fun drawNight(c: Canvas, f: FaceFrame, overlay: ((Canvas) -> Unit)?) = drawDay(c, f, overlay)

    fun draw(c: Canvas, f: FaceFrame, overlay: ((Canvas) -> Unit)?) =
        if (f.night) drawNight(c, f, overlay) else drawDay(c, f, overlay)
}

/** The original Nightstand face (StandBy-style numerals). */
object StandardFace : ClockFace {
    override val builtIn = true
    override val id = "standard"
    override val title = "Standard"
    override val subtitle = "Bold numerals, accent second hand"
    override fun drawDay(c: Canvas, f: FaceFrame, overlay: ((Canvas) -> Unit)?) =
        AnalogClock.draw(c, f.cx, f.cy, f.r, f.time, f.palette, f.showSeconds, f.sweep, overlay)
}

/** Registry of faces: built-in ones plus imported photo packs; the selected one is a preference. */
object ClockFaces {
    /** Only the Standard face ships with the app; every other face is a plugin (face pack). */
    val builtIn: List<ClockFace> = listOf(StandardFace)

    /** Tests only: extra faces to offer (e.g. the drawn moonphase face, which no longer ships as a choice). */
    @Volatile internal var extraForTest: List<ClockFace> = emptyList()

    fun all(c: Context): List<ClockFace> = builtIn + extraForTest + FacePacks.installed(c)

    fun byId(id: String?): ClockFace = (builtIn + extraForTest).firstOrNull { it.id == id } ?: StandardFace

    fun byId(c: Context, id: String?): ClockFace = all(c).firstOrNull { it.id == id } ?: StandardFace

    /** The selected face, in the style chosen for it (Look → Clock). Day mode only — see [forMode]. */
    fun current(c: Context): ClockFace = byId(c, Prefs.clockFace(c)).let { f -> f.styled(Prefs.faceStyle(c, f.id, f.styles)) }

    /**
     * The face to draw now. There are two modes, day and night (light sensor): by day the
     * selected face in its style; at night every face shows the same night look — the
     * Standard face in the night colour.
     */
    fun forMode(c: Context, night: Boolean): ClockFace = if (night) StandardFace else current(c)
}

/** Pure: where a face goes in a box, given its horizontal extents. */
object FaceLayout {
    /** Radius and centre-x for a face in [availW] × [availH] (already inside padding), left-aligned. */
    data class Fit(val r: Float, val cxFromLeft: Float, val width: Float)

    fun fit(extentLeft: Float, extentRight: Float, availW: Float, availH: Float): Fit {
        val r = minOf(availH / 2f, availW / (extentLeft + extentRight)).coerceAtLeast(1f)
        return Fit(r, extentLeft * r, (extentLeft + extentRight) * r)
    }
}
