package com.nightstand

import com.nightstand.PalmDetector.Companion.CANCEL
import com.nightstand.PalmDetector.Companion.DOWN
import com.nightstand.PalmDetector.Companion.MOVE
import com.nightstand.PalmDetector.Companion.UP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PalmDetectorTest {
    /** Feeds a gesture: (action, pointers, majorMm, sysCancel, t); returns how many times it fired. */
    private fun run(vararg ev: List<Any>): Int {
        val d = PalmDetector()
        return ev.count { d.feed(it[0] as Int, it[1] as Int, (it[2] as Number).toFloat(), it[3] as Boolean, (it[4] as Number).toLong()) }
    }

    @Test fun fingerTapsSwipesAndPinches_areNotAPalm() {
        assertEquals(0, run(listOf(DOWN, 1, 9, false, 0), listOf(UP, 1, 9, false, 80)))
        assertEquals(0, run(listOf(DOWN, 1, 10, false, 0), listOf(MOVE, 1, 10, false, 400), listOf(MOVE, 1, 11, false, 900), listOf(UP, 1, 10, false, 950)))
        assertEquals(0, run(listOf(DOWN, 1, 9, false, 0), listOf(MOVE, 2, 10, false, 300), listOf(MOVE, 2, 10, false, 1200), listOf(UP, 1, 9, false, 1300)))
    }

    @Test fun aLargeContactHeldHalfASecond_isAPalm_once() {
        assertEquals(1, run(listOf(DOWN, 1, 30, false, 0), listOf(MOVE, 1, 32, false, 300), listOf(MOVE, 1, 33, false, 520),
            listOf(MOVE, 1, 33, false, 900), listOf(UP, 1, 30, false, 1000)))
        assertEquals("a brief brush isn't", 0, run(listOf(DOWN, 1, 30, false, 0), listOf(UP, 1, 30, false, 200)))
    }

    @Test fun fourContactsHeld_isAPalm() {
        assertEquals(1, run(listOf(DOWN, 1, 10, false, 0), listOf(MOVE, 4, 10, false, 100), listOf(MOVE, 4, 10, false, 650)))
    }

    @Test fun androidsPalmRejection_isAPalm_rightAway() {
        assertTrue(PalmDetector().run { feed(DOWN, 1, 12f, false, 0); feed(CANCEL, 1, 12f, true, 60) })
        assertFalse("an ordinary cancel isn't", PalmDetector().run { feed(DOWN, 1, 12f, false, 0); feed(CANCEL, 1, 12f, false, 60) })
    }
}
