package com.nightstand

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NightModeControllerTest {
    @Test fun photosRollOffOnlyWhenNightBeginsDuringConfirmedDay() {
        // Launch (nothing applied yet) at night — or a bogus first 0-lux reading: stay on the last view.
        assertFalse(NightModeController.rollOffPhotos(dayConfirmed = false, wasNight = null, isNight = true))
        // Launch, day applied before any real reading, then night after the hold: still launch-time.
        assertFalse(NightModeController.rollOffPhotos(dayConfirmed = false, wasNight = false, isNight = true))
        // Display up in a real day, room goes dark: roll off.
        assertTrue(NightModeController.rollOffPhotos(dayConfirmed = true, wasNight = false, isNight = true))
        // Already night / day: nothing to do.
        assertFalse(NightModeController.rollOffPhotos(dayConfirmed = true, wasNight = true, isNight = true))
        assertFalse(NightModeController.rollOffPhotos(dayConfirmed = true, wasNight = false, isNight = false))
    }

    @Test fun entersAfterHoldInDark() {
        val c = NightModeController(enterLux = 3f, exitLux = 15f, holdMs = 8000)
        assertFalse(c.onLux(1f, 0))
        assertFalse(c.onLux(1f, 7000))
        assertTrue(c.onLux(1f, 8000))
        assertTrue(c.night)
    }

    @Test fun briefLightDoesNotExit() {
        val c = NightModeController(holdMs = 8000).apply { set(true) }
        c.onLux(200f, 0)        // headlights
        c.onLux(1f, 2000)       // dark again → pending reset
        assertFalse(c.onLux(200f, 9000))
        assertTrue(c.night)
    }

    @Test fun hysteresisBandHoldsState() {
        val c = NightModeController(enterLux = 3f, exitLux = 15f, holdMs = 0).apply { set(true) }
        assertFalse(c.onLux(10f, 0)) // between thresholds: stay night
        assertTrue(c.night)
        assertTrue(c.onLux(20f, 1))
        assertFalse(c.night)
    }

    @Test fun schedule() {
        assertTrue(NightModeController.nightBySchedule(23))
        assertTrue(NightModeController.nightBySchedule(3))
        assertFalse(NightModeController.nightBySchedule(12))
        assertEquals(false, NightModeController.nightBySchedule(7))
    }
}
