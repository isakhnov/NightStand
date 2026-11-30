package com.nightstand.smart

import android.graphics.Bitmap
import com.nightstand.photos.smart.Embedder
import com.nightstand.photos.smart.EmbedderHost
import com.nightstand.photos.smart.MemoryRunMarker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A native crash in the model runtime kills the process: the next process must not loop on it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CrashGuardTest {
    private val thumb = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
    private val ok = object : Embedder {
        override fun embed(thumb: Bitmap) = FloatArray(512) { 1f }
        override fun close() {}
    }
    private fun host(m: MemoryRunMarker) = EmbedderHost({ ok }, TestWorker(), marker = m)

    @Test fun diedMidRun_photoIsSkippedNextTime() {
        val m = MemoryRunMarker().apply { inFlight = 42L } // process died embedding photo 42
        val h = host(m)
        assertTrue(h.isPoisoned(42)); assertEquals(1, m.deaths); assertNull(m.inFlight)
        assertNull("poisoned photo not run again", h.embed(thumb, 42))
        assertNotNull(h.embed(thumb, 43))
        assertEquals("a clean run ends the streak", 0, m.deaths)
    }

    @Test fun twoDeathsInARow_suspendsUntilRetry() {
        val m = MemoryRunMarker().apply { deaths = 1; inFlight = -1L } // died loading the model, twice
        val h = host(m)
        assertEquals(EmbedderHost.State.SUSPENDED, h.state)
        assertNull(h.embed(thumb, 7))
        h.clearFailure()
        assertEquals("page re-show doesn't lift it", EmbedderHost.State.SUSPENDED, h.state)
        h.resume()
        assertNotNull(h.embed(thumb, 7))
    }

    @Test fun cleanRunsLeaveNoMarker() {
        val m = MemoryRunMarker()
        host(m).embed(thumb, 5)
        assertNull(m.inFlight); assertEquals(0, m.deaths)
    }
}
