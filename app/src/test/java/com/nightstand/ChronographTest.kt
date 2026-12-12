package com.nightstand

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Looper
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.nightstand.clock.ChronoState
import com.nightstand.clock.Chronograph
import com.nightstand.clock.faces.MoonphaseChronoFace
import com.nightstand.clock.faces.StandardFace
import com.nightstand.pages.DisplayData
import com.nightstand.pages.PageContainer
import com.nightstand.pages.PageRegistry
import com.nightstand.weather.Weather
import com.nightstand.weather.WeatherNow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w915dp-h412dp-land-xhdpi")
class ChronographTest {
    private val c = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Before fun setUp() {
        Chronograph.state.reset()
        // the drawn moonphase face no longer ships as a choice; offer it to these tests
        com.nightstand.clock.faces.ClockFaces.extraForTest = listOf(MoonphaseChronoFace)
        Prefs.setClockStyle(c, Prefs.ClockStyle.ANALOG)
        Prefs.setClockFace(c, MoonphaseChronoFace.id)
        Prefs.setChronoTap(c, true)
        Weather.current = WeatherNow("Cancún", 77, 61, true, 80, 77, true, System.currentTimeMillis())
    }
    @After fun tearDown() {
        Chronograph.state.reset(); Prefs.setClockFace(c, "standard")
        com.nightstand.clock.faces.ClockFaces.extraForTest = emptyList()
    }

    // --- pure ---
    @Test fun stateMachine_startStopReset() {
        val s = ChronoState()
        assertEquals(ChronoState.Mode.RUNNING, s.toggle(1_000))
        assertEquals(10_000, s.elapsed(11_000))
        assertEquals(ChronoState.Mode.STOPPED, s.toggle(31_000))
        assertEquals("stopped: the reading holds", 30_000, s.elapsed(90_000))
        assertEquals("start again: it continues", ChronoState.Mode.RUNNING, s.toggle(100_000))
        assertEquals(35_000, s.elapsed(105_000))
        s.reset(); assertEquals(ChronoState.Mode.RESET, s.mode); assertEquals(0, s.elapsed(200_000))
    }

    @Test fun tachymeterAndHands() {
        assertEquals(120, Chronograph.tachymeter(30_000))
        assertEquals(60, Chronograph.tachymeter(60_000))
        assertEquals(500, Chronograph.tachymeter(7_200))
        assertNull(Chronograph.tachymeter(5_000)); assertNull(Chronograph.tachymeter(61_000))
        assertEquals(0f, Chronograph.secondsDeg(0), 0f)
        assertEquals(180f, Chronograph.secondsDeg(30_000), 0f)
        assertEquals(0.75f, Chronograph.secondsDeg(130), 0f)  // one beat = 1/8 s
        assertEquals(0f, Chronograph.secondsDeg(60_000), 0f)
        assertEquals(6f, Chronograph.minutesDeg(61_000), 0f)  // jumps per minute
        assertEquals(15f, Chronograph.hoursDeg(30 * 60_000L), 0.01f)
        assertEquals("0:30.0", Chronograph.label(30_000)); assertEquals("1:02:03", Chronograph.label(3_723_000))
    }

    // --- taps through the real container ---
    private fun container(night: Boolean = false): PageContainer {
        val dm = c.resources.displayMetrics
        val box = PageContainer(c)
        box.setPages(listOf(PageRegistry.all.first { it.id == "clock_weather" }.create(c, DisplayData())), null)
        box.palette = if (night) Palette.night() else Palette.DAY
        box.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY))
        box.layout(0, 0, dm.widthPixels, dm.heightPixels)
        box.draw(Canvas(Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888)))
        return box
    }
    private var t0 = 0L
    /** Several taps in quick succession (150 ms apart): double / triple tap. */
    private fun taps(v: View, x: Float, y: Float, n: Int) {
        repeat(n) {
            v.dispatchTouchEvent(MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, x, y, 0))
            v.dispatchTouchEvent(MotionEvent.obtain(t0, t0 + 40, MotionEvent.ACTION_UP, x, y, 0))
            t0 += 150
        }
        t0 += 2_000
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
    }
    private fun tap(v: View, x: Float, y: Float) {
        v.dispatchTouchEvent(MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, x, y, 0))
        v.dispatchTouchEvent(MotionEvent.obtain(t0, t0 + 40, MotionEvent.ACTION_UP, x, y, 0))
        t0 += 2_000
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
    }
    /** Clock centre on the weather page: left edge pad + r, vertically centred. */
    private fun clockCentre(): Pair<Float, Float> {
        val dm = c.resources.displayMetrics; val d = dm.density
        val r = minOf(dm.heightPixels / 2f - 14 * d, dm.widthPixels * 0.46f / 2 - 14 * d)
        return (14 * d + r) to dm.heightPixels / 2f
    }

    @Test fun tapOnChronoFace_startStopContinue_doubleResets_andDoesNotBrightenOrUnlock() {
        val box = container(); var taps = 0; var doubles = 0
        box.onTap = { taps++ }; box.onDoubleTap = { doubles++ }
        val (x, y) = clockCentre()
        tap(box, x, y); assertTrue(Chronograph.running)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(12))
        tap(box, x, y); assertFalse(Chronograph.running); assertTrue(Chronograph.active)
        val first = Chronograph.elapsed(); assertTrue(first >= 12_000)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(5))
        tap(box, x, y); assertTrue("single tap restarts", Chronograph.running)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(3))
        assertTrue("it continues from the stopped reading", Chronograph.elapsed() >= first + 3_000)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
        taps(box, x, y, 2)                                        // double tap
        assertFalse("double tap resets", Chronograph.active)
        assertEquals("taps on the face are the chronograph's", 0, taps); assertEquals(0, doubles)
    }

    private fun two(action: Int, t: Long, x0: Float, x1: Float, y: Float): MotionEvent {
        val props = Array(2) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val coords = arrayOf(MotionEvent.PointerCoords().apply { x = x0; this.y = y }, MotionEvent.PointerCoords().apply { x = x1; this.y = y })
        return MotionEvent.obtain(0, t, action, 2, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
    }

    @Test fun pinchOnTheClock_doesNothing_noSwipeNoTap() {
        val box = container(); var taps = 0; box.onTap = { taps++ }
        val (x, y) = clockCentre()
        box.dispatchTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x - 40, y, 0))
        box.dispatchTouchEvent(two(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 10, x - 40, x + 40, y))
        var t = 20L; var d = 40f
        repeat(10) { d += 25f; box.dispatchTouchEvent(two(MotionEvent.ACTION_MOVE, t, x - d, x + d, y)); t += 16 }
        box.dispatchTouchEvent(two(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), t, x - d, x + d, y))
        box.dispatchTouchEvent(MotionEvent.obtain(0, t + 10, MotionEvent.ACTION_UP, x - d, y, 0))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertEquals("a pinch is not a tap", 0, taps)
        assertEquals("nor a swipe", "clock_weather", box.current?.pageId)
        assertFalse(Chronograph.active)
    }

    /** A face offering all three styles (and a chronograph). */
    private object Styled : com.nightstand.clock.faces.ClockFace {
        override val id = "styled"; override val title = "Styled"; override val subtitle = ""
        override val styles = com.nightstand.clock.faces.FaceStyle.values().toSet()
        override val capabilities = setOf(com.nightstand.clock.faces.FaceCapability.CHRONOGRAPH)
        override fun drawDay(c: android.graphics.Canvas, f: com.nightstand.clock.faces.FaceFrame, overlay: ((android.graphics.Canvas) -> Unit)?) =
            MoonphaseChronoFace.drawDay(c, f, overlay)
    }

    @Test fun tripleTapCyclesTheStyle() {
        com.nightstand.clock.faces.ClockFaces.extraForTest = listOf(Styled)
        Prefs.setClockFace(c, Styled.id)
        val box = container(); val (x, y) = clockCentre()
        fun style() = Prefs.faceStyle(c, Styled.id, Styled.styles)
        assertEquals(com.nightstand.clock.faces.FaceStyle.FACE, style())
        taps(box, x, y, 3)
        assertEquals(com.nightstand.clock.faces.FaceStyle.WATCH, style())
        ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
        taps(box, x, y, 3)
        assertEquals(com.nightstand.clock.faces.FaceStyle.TWILIGHT, style())
        ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
        taps(box, x, y, 3)
        assertEquals("wraps around", com.nightstand.clock.faces.FaceStyle.FACE, style())
        com.nightstand.clock.faces.ClockFaces.extraForTest = emptyList()
    }

    @Test fun fourTaps_flipToStandard_andBackToTheSameFaceAndStyle() {
        com.nightstand.clock.faces.ClockFaces.extraForTest = listOf(Styled)
        Prefs.setClockFace(c, Styled.id)
        Prefs.setFaceStyle(c, Styled.id, com.nightstand.clock.faces.FaceStyle.WATCH)
        val box = container(); val (x, y) = clockCentre()
        var unlocks = 0; box.onDoubleTap = { unlocks++ }
        taps(box, x, y, 4)
        assertEquals("four taps: Standard", "standard", Prefs.clockFace(c))
        assertEquals("the 3rd tap's style step is undone", com.nightstand.clock.faces.FaceStyle.WATCH,
            Prefs.faceStyle(c, Styled.id, Styled.styles))
        ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
        taps(box, x, y, 4)
        assertEquals("four taps again: back to the selected face", Styled.id, Prefs.clockFace(c))
        assertEquals(com.nightstand.clock.faces.FaceStyle.WATCH, Prefs.faceStyle(c, Styled.id, Styled.styles))
        assertEquals("taps on the clock never unlocked", 0, unlocks)
        com.nightstand.clock.faces.ClockFaces.extraForTest = emptyList()
    }

    /** A face that only declares the CHRONOGRAPH capability: tap-to-time follows capabilities. */
    private object CapOnly : com.nightstand.clock.faces.ClockFace {
        override val id = "cap_only"; override val title = "Cap"; override val subtitle = ""
        override val capabilities = setOf(com.nightstand.clock.faces.FaceCapability.CHRONOGRAPH)
        override fun drawDay(c: android.graphics.Canvas, f: com.nightstand.clock.faces.FaceFrame, overlay: ((android.graphics.Canvas) -> Unit)?) =
            MoonphaseChronoFace.drawDay(c, f, overlay)
    }

    @Test fun tapToTime_followsTheChronographCapability() {
        com.nightstand.clock.faces.ClockFaces.extraForTest = listOf(MoonphaseChronoFace, CapOnly)
        val (x, y) = clockCentre()
        Prefs.setClockFace(c, CapOnly.id)
        tap(container(), x, y); assertTrue("capability alone enables it", Chronograph.active)
        Chronograph.state.reset()
        Prefs.setClockFace(c, "moonphase_chrono_gone")                     // unknown → Standard: no chronograph
        tap(container(), x, y); assertFalse(Chronograph.active)
    }

    @Test fun standardFace_outsideTheCircle_andNight_leaveTapsAlone() {
        val (x, y) = clockCentre()
        Prefs.setClockFace(c, StandardFace.id)
        var box = container(); var taps = 0; box.onTap = { taps++ }
        tap(box, x, y); assertFalse(Chronograph.active); assertEquals(1, taps)

        Prefs.setClockFace(c, MoonphaseChronoFace.id)
        box = container(); taps = 0; box.onTap = { taps++ }
        tap(box, c.resources.displayMetrics.widthPixels - 40f, y)          // on the weather side
        assertFalse(Chronograph.active); assertEquals(1, taps)

        box = container(night = true); taps = 0; box.onTap = { taps++ }
        tap(box, x, y); assertFalse(Chronograph.active); assertEquals(1, taps)

        Prefs.setChronoTap(c, false)
        box = container(); taps = 0; box.onTap = { taps++ }
        tap(box, x, y); assertFalse(Chronograph.active); assertEquals(1, taps)
    }

    @Test fun renderPreview() {
        val (x, y) = clockCentre()
        fun shot(): Bitmap {
            val dm = c.resources.displayMetrics
            val box = container()
            return Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888).also { box.draw(Canvas(it)) }
        }
        val box = container(); tap(box, x, y)                                 // start
        ShadowSystemClock.advanceBy(Duration.ofMillis(23_400))
        val running = shot()
        ShadowSystemClock.advanceBy(Duration.ofMillis(6_600))
        tap(box, x, y)                                                        // stop at 30.0 s → 120 /h
        val stopped = shot()
        val sw = running.width / 2; val sh = running.height / 2; val g = 20; val lh = 40
        val sheet = Bitmap.createBitmap(g + 2 * (sw + g), g + sh + lh + g, Bitmap.Config.ARGB_8888)
        val sc = Canvas(sheet); sc.drawColor(0xFF2B2B30.toInt())
        val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.bold; textSize = 24f; color = 0xFFE8E8EE.toInt() }
        listOf("Running (tap 1)" to running, "Stopped (tap 2): red tip on the tachymeter" to stopped).forEachIndexed { i, (n, b) ->
            val px = g + i * (sw + g)
            sc.drawText(n, px.toFloat(), g + 28f, title)
            sc.drawBitmap(b, null, Rect(px, g + lh, px + sw, g + lh + sh), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        File("build/previews").mkdirs()
        File("build/previews/chronograph.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
