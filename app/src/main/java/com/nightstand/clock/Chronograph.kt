package com.nightstand.clock

import android.os.SystemClock

/**
 * The chronograph you run by tapping the clock face (faces with a chronograph):
 * tap 1 starts, tap 2 stops (the red tip rests on the tachymeter scale), tap 3
 * resets to 12. Pure state machine; the clock is passed in so it can be tested.
 */
class ChronoState {
    enum class Mode { RESET, RUNNING, STOPPED }

    var mode = Mode.RESET; private set
    private var startedAt = 0L      // clock time of the last start
    private var banked = 0L         // elapsed before that start (always 0 here: stop → reset, no restart)

    /** Advance the state with a tap at [now]; returns the new mode. */
    fun tap(now: Long): Mode {
        mode = when (mode) {
            Mode.RESET -> { startedAt = now; banked = 0; Mode.RUNNING }
            Mode.RUNNING -> { banked += now - startedAt; Mode.STOPPED }
            Mode.STOPPED -> { banked = 0; Mode.RESET }
        }
        return mode
    }

    fun elapsed(now: Long): Long = when (mode) {
        Mode.RESET -> 0
        Mode.RUNNING -> banked + (now - startedAt).coerceAtLeast(0)
        Mode.STOPPED -> banked
    }

    val running get() = mode == Mode.RUNNING

    fun reset() { mode = Mode.RESET; banked = 0 }
}

/** The app's one chronograph (survives page swipes, not process death). */
object Chronograph {
    val state = ChronoState()
    /** Told about every change (the activity restarts its redraw tick). */
    var listener: (() -> Unit)? = null

    fun now() = SystemClock.elapsedRealtime()
    fun tap(): ChronoState.Mode = state.tap(now()).also { listener?.invoke() }
    fun elapsed(): Long = state.elapsed(now())
    val running get() = state.running
    val active get() = state.mode != ChronoState.Mode.RESET

    /** Pure: tachymeter reading (units per hour) for a measured [ms]; only on the scale's range, 7.2–60 s. */
    fun tachymeter(ms: Long): Int? = if (ms in 7_200..60_000) Math.round(3_600_000.0 / ms).toInt() else null

    /** Pure: chronograph seconds hand angle, advancing in 1/8 s beats (28,800 vph). */
    fun secondsDeg(ms: Long): Float = ((ms / 125) % 480) * 0.75f
    /** Pure: 30-/60-minute counter hand (here 60 min a turn), jumping each minute like the movement. */
    fun minutesDeg(ms: Long): Float = ((ms / 60_000) % 60) * 6f
    /** Pure: 12-hour counter hand, smooth. */
    fun hoursDeg(ms: Long): Float = ((ms % 43_200_000L) / 43_200_000f) * 360f

    /** Pure: "0:12.4" / "1:05:03" style elapsed label. */
    fun label(ms: Long): String {
        val tenths = (ms / 100) % 10; val s = (ms / 1000) % 60; val m = (ms / 60_000) % 60; val h = ms / 3_600_000
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d.%d".format(m, s, tenths)
    }
}
