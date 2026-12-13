package com.nightstand.pages

import android.content.Context
import android.view.View
import com.nightstand.Event
import com.nightstand.NotifSummary
import com.nightstand.Palette

enum class DragTarget { BRIGHTNESS, PAGE, NONE }

/** Shared, activity-owned data every page can draw from. */
class DisplayData {
    var events: List<Event> = emptyList()
    var notifs: List<NotifSummary> = emptyList()
    var batteryPct = -1
    var charging = true
    var showNotifContent = false
    var nextAlarm: com.nightstand.clock.NextAlarm? = null
    var timers: List<com.nightstand.clock.RunningTimer> = emptyList()
    /** The timer to feature: soonest running, else paused, else ringing. */
    val mainTimer get() = timers.sortedWith(
        compareBy({ it.state.ordinal }, { it.endsAt.takeIf { e -> e > 0 } ?: Long.MAX_VALUE })
    ).firstOrNull()
    val hasRunningTimer get() = timers.any { it.state != com.nightstand.clock.RunningTimer.State.PAUSED }
}

/**
 * One full-screen view in the Nightstand container. Pages are plain Views
 * that draw themselves; they never handle touch (the container owns swipes,
 * taps and brightness drags), which keeps every page trivial to add.
 *
 * Lifecycle: [onShown]/[onHidden] when it becomes / stops being the visible
 * page (start/stop any sensors, sessions or loaders there), [onTick] once a
 * minute, or once a second while visible if [needsSeconds].
 */
abstract class Page(context: Context, val data: DisplayData) : View(context) {
    abstract val pageId: String

    var palette: Palette = Palette.DAY
        set(v) { field = v; invalidate() }

    open val needsSeconds: Boolean get() = false
    /** Redraw at the sweep's beat rate (analog face with a sweeping second hand showing). */
    open val sweepSeconds: Boolean get() = false
    open fun onShown() {}
    open fun onHidden() {}
    open fun onTick() = invalidate()
    /** A tap at (x, y). Return true if the page handled it (a button). */
    open fun onTapAt(x: Float, y: Float): Boolean = chronoTap(x, y)
    /** Two-finger pinch ([scale] since the last call, about the focus point). Photos zoom; others ignore it. */
    open fun onPinch(scale: Float, fx: Float, fy: Float): Boolean = false

    // --- chronograph on the analog face --------------------------------------------

    /** Where the analog clock was last drawn, in view coordinates (r = 0: none). */
    protected var clockCx = 0f; protected var clockCy = 0f; protected var clockR = 0f

    /** The face in use, if the analog clock shows and it has a chronograph. */
    protected val chronoFace: com.nightstand.clock.faces.ClockFace?
        get() = com.nightstand.clock.faces.ClockFaces.current(context).takeIf {
            com.nightstand.clock.faces.FaceCapability.CHRONOGRAPH in it.capabilities && com.nightstand.Prefs.clockStyle(context) == com.nightstand.Prefs.ClockStyle.ANALOG
        }

    /** Chronograph running on a face that shows it: redraw at the beat rate. */
    protected val chronoTicking get() = com.nightstand.clock.Chronograph.running && chronoFace != null

    /** Touch-clock time of the tap being handled (set by [PageContainer] before [onTapAt]). */
    var tapEventTime = 0L
    private var clockTaps = 0
    private var styleBefore: com.nightstand.clock.faces.FaceStyle? = null
    private val tapHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val loneTap = Runnable { if (clockTaps == 1) (parent as? PageContainer)?.onTap?.invoke() }
    private var lastClockTap = Long.MIN_VALUE / 2

    /**
     * Taps on the analog clock face, by day:
     *  - single tap: chronograph start / stop (faces with a chronograph; acts at once, so timing is exact);
     *  - double tap: chronograph reset;
     *  - triple tap: next style of the face (Face → Day watch → Twilight watch), for faces with several.
     * Consumed when the face has either (so they don't brighten or unlock). Elsewhere, at night and
     * on faces with neither, taps keep their usual meaning (double-tap unlocks).
     */
    protected fun chronoTap(x: Float, y: Float): Boolean {
        if (clockR <= 0f || palette.night) return false
        if (com.nightstand.Prefs.clockStyle(context) != com.nightstand.Prefs.ClockStyle.ANALOG) return false
        val dx = x - clockCx; val dy = y - clockCy
        if (dx * dx + dy * dy > clockR * clockR) return false
        val chrono = chronoFace != null && com.nightstand.Prefs.chronoTap(context)
        val base = com.nightstand.clock.faces.ClockFaces.byId(context, com.nightstand.Prefs.clockFace(context))
        val styles = com.nightstand.clock.faces.FaceStyle.values().filter { it in base.styles }
        // Four taps flip between the selected face and Standard (and back to the one you had).
        val faces = com.nightstand.clock.faces.ClockFaces
        val prev = com.nightstand.Prefs.previousFace(context)
            ?.takeIf { id -> id != com.nightstand.clock.faces.StandardFace.id && faces.all(context).any { it.id == id } }
        val canFlip = base.id != com.nightstand.clock.faces.StandardFace.id || prev != null
        if (!chrono && styles.size < 2 && !canFlip) return false
        val now = tapEventTime.takeIf { it > 0 } ?: android.os.SystemClock.uptimeMillis()
        clockTaps = if (now - lastClockTap <= MULTI_TAP_MS) clockTaps + 1 else 1
        lastClockTap = now
        val hap = android.view.HapticFeedbackConstants.CLOCK_TICK
        if (clockTaps == 1) styleBefore = null
        // Only flipping is on offer: a lone tap still does what a tap does (brighten), after the wait.
        if (!chrono && styles.size < 2) {
            tapHandler.removeCallbacks(loneTap)
            if (clockTaps == 1) tapHandler.postDelayed(loneTap, MULTI_TAP_MS + 50)
        }
        when (clockTaps) {
            1 -> if (chrono) performHapticFeedback(
                if (com.nightstand.clock.Chronograph.toggle() == com.nightstand.clock.ChronoState.Mode.RUNNING)
                    android.view.HapticFeedbackConstants.CONFIRM else hap)
            2 -> if (chrono) { com.nightstand.clock.Chronograph.reset(); performHapticFeedback(hap) }
            3 -> if (styles.size > 1) {
                val cur = com.nightstand.Prefs.faceStyle(context, base.id, base.styles)
                val next = styles[(styles.indexOf(cur) + 1) % styles.size]
                styleBefore = cur
                com.nightstand.Prefs.setFaceStyle(context, base.id, next)
                performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
                (parent as? PageContainer)?.flash(next.label)
                (parent as? android.view.View)?.requestLayout()
            }
            4 -> if (canFlip) {
                styleBefore?.let { com.nightstand.Prefs.setFaceStyle(context, base.id, it) }   // undo the 3rd tap's style step
                val to = if (base.id != com.nightstand.clock.faces.StandardFace.id) {
                    com.nightstand.Prefs.setPreviousFace(context, base.id); com.nightstand.clock.faces.StandardFace
                } else faces.byId(context, prev)
                com.nightstand.Prefs.setClockFace(context, to.id)
                performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
                (parent as? PageContainer)?.flash(to.title)
                (parent as? android.view.View)?.requestLayout()
            }
        }
        invalidate()
        return true
    }

    companion object {
        /** Taps closer than this count together (double / triple tap on the face). */
        const val MULTI_TAP_MS = 400L
    }

    private val chronoText = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        typeface = com.nightstand.Fonts.semibold; textAlign = android.graphics.Paint.Align.CENTER
    }
    private val chronoPill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private val chronoRect = android.graphics.RectF()

    /**
     * A small pill at the bottom of the clock while the chronograph is in use:
     * elapsed time, and once stopped within the scale (7.2–60 s) the tachymeter
     * reading. Drawn in the burn-in-shifted canvas, centred under the clock.
     */
    protected fun drawChronoReadout(c: android.graphics.Canvas, cx: Float, cy: Float, r: Float) {
        if (!com.nightstand.clock.Chronograph.active || chronoFace == null || palette.night) return
        val ms = com.nightstand.clock.Chronograph.elapsed()
        val tachy = if (!com.nightstand.clock.Chronograph.running) com.nightstand.clock.Chronograph.tachymeter(ms) else null
        val s = com.nightstand.clock.Chronograph.label(ms) + (tachy?.let { "  ·  ≈ $it /h" } ?: "")
        chronoText.textSize = r * 0.07f
        chronoText.color = if (palette.night) palette.primary else 0xFFF2F2F5.toInt()
        val w = chronoText.measureText(s) + r * 0.08f; val h = r * 0.11f
        val y = cy + r * 0.9f
        chronoRect.set(cx - w / 2, y - h / 2, cx + w / 2, y + h / 2)
        chronoPill.color = 0xB3000000.toInt()
        c.drawRoundRect(chronoRect, h / 2, h / 2, chronoPill)
        c.drawText(s, cx, y - (chronoText.ascent() + chronoText.descent()) / 2, chronoText)
    }
    /** Data in [data] changed (events, notifications, battery). */
    open fun onDataChanged() = invalidate()

    /**
     * Who gets a vertical drag that started at (x, y): night brightness (the
     * default), the page itself (e.g. swipe a photo away), or nobody.
     * Horizontal drags always change pages; the container decides direction first.
     */
    open fun verticalDragTarget(x: Float, y: Float): DragTarget = DragTarget.BRIGHTNESS
    /** Shown when a vertical drag went to [DragTarget.NONE]. */
    open fun verticalDragHint(): String? = null
    /** Page-owned vertical drag in progress; [dy] px since the finger went down (positive = down). */
    open fun onVerticalDrag(dy: Float) {}
    /** Finger lifted (or cancelled); [vyDp] = vertical velocity in dp/s (positive = down). */
    open fun onVerticalDragEnd(dy: Float, vyDp: Float, cancelled: Boolean) {}

    /** Alarm/timer additions for the clock, honouring the Look settings. */
    protected fun clockExtras(now: Long = System.currentTimeMillis()): com.nightstand.clock.ClockExtras {
        val timers = if (com.nightstand.Prefs.showTimers(context)) data.timers else emptyList()
        return com.nightstand.clock.ClockExtras(data.nextAlarm, timers.let { data.mainTimer?.takeIf { _ -> it.isNotEmpty() } }, timers, now)
    }

    /** Second hand shown now? Off at night by default (power: per-minute redraw). */
    protected val showSecondHand get() = com.nightstand.Prefs.secondHand(context) &&
        (!palette.night || com.nightstand.Prefs.secondHandAtNight(context))

    /** A timer is counting: redraw every second while this page is visible. */
    protected val timerTicking get() = data.hasRunningTimer && com.nightstand.Prefs.showTimers(context)

    protected val density = resources.displayMetrics.density
    protected fun dp(v: Float) = v * density
}

/** Every page the app knows, in default order. Adding a view = one line here. */
object PageRegistry {
    data class Entry(val id: String, val title: String, val create: (Context, DisplayData) -> Page)

    /** All entries in the user's order (Views tab); unknown/new ones appended. */
    fun ordered(c: Context): List<Entry> {
        val order = com.nightstand.Prefs.pageOrder(c)
        return all.sortedBy { e -> order.indexOf(e.id).let { if (it < 0) Int.MAX_VALUE else it } }
    }

    fun title(id: String?) = all.firstOrNull { it.id == id }?.title

    val all = listOf(
        Entry(ClockAgendaPage.ID, "Clock + up next") { c, d -> ClockAgendaPage(c, d) },
        Entry(WeatherPage.ID, "Clock + weather") { c, d -> WeatherPage(c, d) },
        Entry(PhotosPage.ID, "Clock + photos") { c, d -> PhotosPage(c, d) },
        Entry(NowPlayingPage.ID, "Clock + now playing") { c, d -> NowPlayingPage(c, d) },
        Entry(WorldPage.ID, "World map") { c, d -> WorldPage(c, d) },
    )
}
