package com.nightstand

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.text.TextPaint
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.nightstand.clock.faces.ClockFaces
import com.nightstand.clock.faces.FaceFrame
import com.nightstand.clock.faces.MoonphaseChronoFace
import com.nightstand.pages.DisplayData
import com.nightstand.pages.PageContainer
import com.nightstand.pages.PageRegistry
import com.nightstand.weather.Weather
import com.nightstand.weather.WeatherNow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w915dp-h412dp-land-xhdpi")
class ClockFacePreviewTest {
    private val c = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun registryFallsBackToStandard() {
        assertEquals("standard", ClockFaces.byId("nope").id)
        // the drawn moonphase face no longer ships as a choice: a saved "moonphase_chrono" falls back
        assertEquals("standard", ClockFaces.byId("moonphase_chrono").id)
        assertEquals(listOf("standard"), ClockFaces.builtIn.map { it.id })
        assertTrue(ClockFaces.builtIn.single().builtIn)
    }

    @Test fun lunarAge_matchesKnownPhases() {
        fun utc(y: Int, m: Int, d: Int, h: Int, min: Int) = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear(); set(y, m - 1, d, h, min) }.timeInMillis
        // full moon 2024-01-25 17:54 UTC ≈ 14.8 d; new moon 2024-02-09 22:59 UTC ≈ 0 (or 29.5)
        assertEquals(14.8, MoonphaseChronoFace.lunarAge(utc(2024, 1, 25, 17, 54)), 0.6)
        val nm = MoonphaseChronoFace.lunarAge(utc(2024, 2, 9, 22, 59))
        assertTrue("new moon age $nm", nm < 0.6 || nm > 28.9)
    }

    @Test fun render() {
        val t = Calendar.getInstance().apply { set(2026, Calendar.NOVEMBER, 27, 10, 9, 36); set(Calendar.MILLISECOND, 500) }
        val size = 900
        fun face(night: Boolean) = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { b ->
            val cv = Canvas(b); cv.drawColor(0xFF000000.toInt())
            MoonphaseChronoFace.draw(cv, FaceFrame(size / 2f, size / 2f, size / 2f - 10, t,
                if (night) Palette.night() else Palette.DAY, showSeconds = true, sweep = true, density = 2f), null)
        }
        // in the real Weather view, day and night
        ClockFaces.extraForTest = listOf(MoonphaseChronoFace)
        Prefs.setClockStyle(c, Prefs.ClockStyle.ANALOG); Prefs.setClockFace(c, MoonphaseChronoFace.id)
        Weather.current = WeatherNow("Cancún", 77, 61, true, 80, 77, true, System.currentTimeMillis())
        fun page(night: Boolean): Bitmap {
            val dm = c.resources.displayMetrics
            val box = PageContainer(c)
            box.setPages(listOf(PageRegistry.all.first { it.id == "clock_weather" }.create(c, DisplayData())), null)
            box.palette = if (night) Palette.night() else Palette.DAY
            box.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY))
            box.layout(0, 0, dm.widthPixels, dm.heightPixels)
            return Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888).also { box.draw(Canvas(it)) }
        }
        val faces = listOf("Day" to face(false), "Night (lume only)" to face(true))
        val pages = listOf("Weather view · day" to page(false), "Weather view · night" to page(true))
        Prefs.setClockFace(c, "standard"); ClockFaces.extraForTest = emptyList()
        val g = 24; val lh = 44
        val pw = pages[0].second.width / 2; val ph = pages[0].second.height / 2
        val sheet = Bitmap.createBitmap(g + 2 * (size + g), g + (size + lh + g) + (ph + lh + g), Bitmap.Config.ARGB_8888)
        val sc = Canvas(sheet); sc.drawColor(0xFF2B2B30.toInt())
        val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.bold; textSize = 28f; color = 0xFFE8E8EE.toInt() }
        faces.forEachIndexed { i, (n, b) ->
            val x = g + i * (size + g); sc.drawText(n, x.toFloat(), g + 30f, title); sc.drawBitmap(b, x.toFloat(), (g + lh).toFloat(), null)
        }
        val y0 = g + size + lh + g
        pages.forEachIndexed { i, (n, b) ->
            val x = g + i * (size + g); sc.drawText(n, x.toFloat(), y0 + 30f, title)
            sc.drawBitmap(b, null, Rect(x, y0 + lh, x + size, y0 + lh + (size * ph / pw)), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        File("build/previews").mkdirs()
        File("build/previews/face-moonphase-chrono.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
