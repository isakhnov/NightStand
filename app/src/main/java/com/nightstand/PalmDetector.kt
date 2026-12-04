package com.nightstand

/**
 * A hand laid flat on the display: "not now — stay closed until I unplug".
 * Pure logic, unit-tested; the activity feeds it each touch event.
 *
 * A palm shows up as one of:
 *  - Android's palm rejection cancelling the touch (ACTION_CANCEL with FLAG_CANCELED, Android 13+): immediate;
 *  - a very large contact (touch major ≥ [MIN_MM]), or ≥ [MIN_POINTERS] contacts at once, held for [HOLD_MS].
 * A finger is ~8–12 mm across, so normal taps, swipes and pinches never qualify.
 */
class PalmDetector {
    private var palmySince = -1L
    private var fired = false

    /** Returns true once per gesture, when a palm is recognised. */
    fun feed(action: Int, pointers: Int, majorMm: Float, systemCancelled: Boolean, timeMs: Long): Boolean {
        if (action == DOWN) { palmySince = -1L; fired = false }
        if (fired) { if (action == UP || action == CANCEL) fired = false; return false }
        if (action == CANCEL && systemCancelled) return fire()
        if (action == UP || action == CANCEL) { palmySince = -1L; return false }
        val palmy = pointers >= MIN_POINTERS || majorMm >= MIN_MM
        if (!palmy) { palmySince = -1L; return false }
        if (palmySince < 0) palmySince = timeMs
        return if (timeMs - palmySince >= HOLD_MS) fire() else false
    }

    private fun fire(): Boolean { fired = true; palmySince = -1L; return true }

    companion object {
        // MotionEvent action codes (kept here so the logic stays testable without Android)
        const val DOWN = 0; const val UP = 1; const val MOVE = 2; const val CANCEL = 3
        const val MIN_MM = 22f
        const val MIN_POINTERS = 4
        const val HOLD_MS = 500L
    }
}
