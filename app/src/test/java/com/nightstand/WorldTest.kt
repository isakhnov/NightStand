package com.nightstand

import android.content.Context
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.nightstand.pages.WorldPage
import com.nightstand.world.Sky
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorldTest {
    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    @Test fun sun_solsticesEquinoxAndNoon() {
        val dec = Sky.sun(ms("2026-12-21T12:00:00Z"))
        assertEquals("December solstice: sun over the Tropic of Capricorn", -23.4, dec.lat, 0.2)
        val jun = Sky.sun(ms("2026-06-21T12:00:00Z"))
        assertEquals(23.4, jun.lat, 0.2)
        val mar = Sky.sun(ms("2026-03-20T12:00:00Z"))
        assertEquals("equinox", 0.0, mar.lat, 0.6)
        // at 12:00 UTC the sun is near the Greenwich meridian (equation of time: within ~4°)
        assertEquals(0.0, mar.lon, 4.5)
        assertEquals("06:00 UTC: over 90°E", 90.0, Sky.sun(ms("2026-03-20T06:00:00Z")).lon, 4.5)
    }

    @Test fun sunAltitude_andTheDayNightLine() {
        val t = ms("2026-12-13T06:00:00Z"); val s = Sky.sun(t)
        assertEquals("overhead at the sub-solar point", 90.0, Sky.sunAlt(s.lat, s.lon, s), 0.01)
        assertTrue("antipode is deep night", Sky.sunAlt(-s.lat, s.lon + 180, s) < -80)
        for (lon in listOf(-120.0, 0.0, 60.0, 170.0)) {
            assertEquals("altitude is 0 on the terminator", 0.0, Sky.sunAlt(Sky.terminatorLat(lon, s), lon, s), 0.05)
        }
    }

    @Test fun moon_staysWithinItsBand() {
        for (d in 0 until 30) {
            val m = Sky.moon(ms("2026-12-01T00:00:00Z") + d * 86_400_000L)
            assertTrue("moon declination within ±29°: ${m.lat}", kotlin.math.abs(m.lat) < 29.5)
        }
    }

    @Test fun map_isLitUnderTheSun_darkOppositeIt_andRedAtNight() {
        val c: Context = ApplicationProvider.getApplicationContext()
        val t = ms("2026-12-13T06:00:00Z"); val s = Sky.sun(t)
        // the same place under the sun and 12 hours later, brightness averaged over a 20-degree patch
        fun patch(at: Long, lat: Double, lon: Double): Double {
            val b = WorldPage.compose(c, at, 90.0, -90.0, null)!!
            var sum = 0.0; var n = 0
            for (dy in -10..10 step 2) for (dx in -10..10 step 2) {
                val la = (lat + dy).coerceIn(-89.0, 89.0); val lo = ((lon + dx + 540) % 360) - 180
                val p = b.getPixel(((lo + 180) / 360 * b.width).toInt().coerceIn(0, b.width - 1),
                    ((90 - la) / 180 * b.height).toInt().coerceIn(0, b.height - 1))
                sum += maxOf(Color.red(p), Color.green(p), Color.blue(p)); n++
            }
            return sum / n
        }
        val day = patch(t, s.lat, s.lon); val night = patch(t + 43_200_000L, s.lat, s.lon)
        assertTrue("the sunlit side ($day) is much brighter than at night ($night)", day > night * 2)
        val red = WorldPage.compose(c, t, 90.0, -90.0, 0xFFFF2A1A.toInt())!!
        val p = red.getPixel(((s.lon + 180) / 360 * red.width).toInt(), ((90 - s.lat) / 180 * red.height).toInt())
        assertTrue("night mode is red only", Color.red(p) > 0 && Color.green(p) <= Color.red(p) / 5 && Color.blue(p) <= Color.red(p) / 5)
    }
}
