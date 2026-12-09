package com.nightstand

/**
 * Decides when to show the Nightstand screen — the iPhone StandBy rule:
 * charging + landscape + still + locked. Pure state machine, unit-tested.
 *
 * "Armed" prevents a fight with the user: after Nightstand has been shown once,
 * it won't pop back up the moment they dismiss it. It re-arms on a fresh
 * reason to show — the charger reconnected, the screen turned off, or the phone
 * left landscape and came back. That gives the iPhone behaviour: unlock and use
 * the phone on the stand, and Nightstand returns when the screen times out.
 */
class TriggerPolicy {
    var charging = false
        private set
    var landscape = false
        private set
    var locked = false
        private set
    var visible = false
        private set
    /** In the car (car mode, or the car's Bluetooth): never show. */
    var inCar = false
        private set
    /**
     * Off for this charging session (palm or long press, or the launch-loop guard). The session ends
     * when the charger is unplugged or the phone is clearly picked up (accelerometer: upright or flat).
     */
    var suppressed = false
        private set
    private var armed = true

    fun onSuppress() { suppressed = true }
    fun onPickedUp() { suppressed = false; launches.clear() }
    /** The user unlocked the phone: reopening after that is normal, not a loop. */
    fun onUnlocked() { launches.clear() }
    val armedNow get() = armed
    val recentLaunches get() = launches.size

    // Launch-loop guard: opened and covered/closed again and again (e.g. under Android Auto) → stop.
    private val launches = ArrayDeque<Long>()
    /** Records a launch at [now]; true if this makes a loop (3 launches within [LOOP_MS]). */
    fun launchLooping(now: Long): Boolean {
        launches.addLast(now)
        while (launches.isNotEmpty() && now - launches.first() > LOOP_MS) launches.removeFirst()
        return launches.size >= LOOP_LAUNCHES
    }

    fun onInCar(value: Boolean): Boolean {
        inCar = value
        return shouldShow()
    }

    fun onCharging(value: Boolean): Boolean {
        if (value && !charging) armed = true
        if (!value) { suppressed = false; launches.clear() }
        charging = value
        return shouldShow()
    }

    /**
     * [definite]: it left landscape for a clear posture (upright or flat — really moved). A wobble
     * (posture unreadable for a few seconds, e.g. car vibration) still closes Nightstand but does
     * NOT re-arm it, or it would reopen at the next steady moment — again and again.
     */
    fun onLandscape(value: Boolean, definite: Boolean = true): Boolean {
        if (value != landscape && !value && definite) armed = true // re-arm when it really leaves landscape
        landscape = value
        return shouldShow()
    }

    /** [value] = keyguard is showing, or screen is off. */
    fun onLocked(value: Boolean): Boolean {
        locked = value
        return shouldShow()
    }

    fun onScreenOff(): Boolean {
        armed = true
        locked = true
        return shouldShow()
    }

    fun onVisible(value: Boolean) {
        visible = value
    }

    /** Call when a launch is actually attempted. */
    fun onLaunched() {
        armed = false
    }

    fun shouldShow(): Boolean = charging && landscape && locked && armed && !visible && !inCar && !suppressed

    companion object {
        const val LOOP_LAUNCHES = 3
        const val LOOP_MS = 5 * 60_000L
    }
}
