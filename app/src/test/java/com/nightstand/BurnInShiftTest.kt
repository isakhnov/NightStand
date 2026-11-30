package com.nightstand

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class BurnInShiftTest {
    private val minute = 60_000L

    @Test fun staysWithinAmplitudeAndCoversTheSquare() {
        val seen = (0 until 80).map { BurnIn.shiftAt(it * minute, 10f) }
        assertTrue(seen.all { (x, y) -> x in -10f..10f && y in -10f..10f })
        assertTrue(seen.any { it.first > 9f } && seen.any { it.first < -9f })
        assertTrue(seen.any { it.second > 9f } && seen.any { it.second < -9f })
    }

    @Test fun noJumpAtTheMinute() {
        // The old walk moved a full amplitude at :00. Now: tiny per second, small per minute.
        var t = 0L
        while (t < 8 * BurnIn.SEGMENT_MS) {
            val (ax, ay) = BurnIn.shiftAt(t, 10f)
            val (sx, sy) = BurnIn.shiftAt(t + 1_000, 10f)
            val (mx, my) = BurnIn.shiftAt(t + minute, 10f)
            assertTrue(hypot(sx - ax, sy - ay) < 0.05f)
            assertTrue(hypot(mx - ax, my - ay) <= 1.01f)
            t += 37_000
        }
    }

    @Test fun loopsSeamlessly() {
        val loop = 8 * BurnIn.SEGMENT_MS
        val (a, b) = BurnIn.shiftAt(loop - 1, 10f)
        val (c, d) = BurnIn.shiftAt(loop, 10f)
        assertTrue(abs(a - c) < 0.01f && abs(b - d) < 0.01f)
    }
}
