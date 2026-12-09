package com.nightstand

import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Looper
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import com.nightstand.clock.NextAlarm
import com.nightstand.pages.DisplayData
import com.nightstand.pages.PageContainer
import com.nightstand.pages.PageRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.SensorEventBuilder

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w915dp-h412dp-land-xhdpi")
class RobustnessAndroidTest {
    private val c: Context get() = ApplicationProvider.getApplicationContext()
    private fun sp(name: String) = c.getSharedPreferences(name, Context.MODE_PRIVATE)

    // --- settings survive garbage (e.g. an enum renamed in a later version) ---
    @Test fun prefs_corruptValuesFallBackToDefaults() {
        sp("nightstand").edit().putString("clockStyle", "SUNDIAL").putString("nightColor", "PURPLE")
            .putString("darkness", "PITCH").putString("photoSource", "CLOUD").putString("pageOrder", ",,nope,clock_photos,")
            .commit()
        assertEquals(Prefs.ClockStyle.ANALOG, Prefs.clockStyle(c))
        assertEquals(NightColor.PURE, Prefs.nightColor(c))
        assertEquals(Prefs.Darkness.DARK, Prefs.darkness(c))
        assertEquals(Prefs.PhotoSource.ALL, Prefs.photoSource(c))
        val ordered = PageRegistry.ordered(c).map { it.id }
        assertEquals("clock_photos", ordered.first())
        assertEquals(PageRegistry.all.size, ordered.size) // nothing lost, nothing invented
    }

    @Test fun prefs_nightBrightnessClamped() {
        Prefs.setNightBrightness(c, 5f); assertEquals(1f, Prefs.nightBrightness(c), 0f)
        Prefs.setNightBrightness(c, -1f); assertEquals(Prefs.MIN_NIGHT, Prefs.nightBrightness(c), 0f)
    }

    // --- gestures on the display ---
    private fun touch(v: PageContainer, action: Int, x: Float, y: Float, t: Long) =
        v.dispatchTouchEvent(MotionEvent.obtain(0, t, action, x, y, 0))

    @Test fun container_swipeCyclesAndWraps_tapsAndBrightness() {
        val v = PageContainer(c)
        val data = DisplayData()
        v.setPages(PageRegistry.all.take(3).map { it.create(c, data) }, null)
        v.measure(android.view.View.MeasureSpec.makeMeasureSpec(1830, 1 shl 30), android.view.View.MeasureSpec.makeMeasureSpec(824, 1 shl 30))
        v.layout(0, 0, 1830, 824)
        var taps = 0; var doubles = 0; var bright = 0f
        v.onTap = { taps++ }; v.onDoubleTap = { doubles++ }; v.onBrightnessDrag = { bright += it; null }

        // swipe right→left: next page
        touch(v, MotionEvent.ACTION_DOWN, 1500f, 400f, 0); touch(v, MotionEvent.ACTION_MOVE, 900f, 405f, 50)
        touch(v, MotionEvent.ACTION_UP, 300f, 410f, 100)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
        assertEquals(1, v.index)
        // swipe left→right twice: back past the first page, wraps to the last
        repeat(2) {
            touch(v, MotionEvent.ACTION_DOWN, 300f, 400f, 0); touch(v, MotionEvent.ACTION_MOVE, 900f, 405f, 50)
            touch(v, MotionEvent.ACTION_UP, 1500f, 410f, 100)
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
        }
        assertEquals(2, v.index)

        // vertical drag up: brightness up
        touch(v, MotionEvent.ACTION_DOWN, 900f, 700f, 0); touch(v, MotionEvent.ACTION_MOVE, 905f, 400f, 50)
        touch(v, MotionEvent.ACTION_UP, 905f, 300f, 100)
        assertTrue(bright > 0)

        // single tap (after double-tap timeout) and double tap
        touch(v, MotionEvent.ACTION_DOWN, 900f, 400f, 10_000); touch(v, MotionEvent.ACTION_UP, 900f, 400f, 10_030)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
        assertEquals(1, taps)
        touch(v, MotionEvent.ACTION_DOWN, 900f, 400f, 20_000); touch(v, MotionEvent.ACTION_UP, 900f, 400f, 20_030)
        touch(v, MotionEvent.ACTION_DOWN, 900f, 400f, 20_060); touch(v, MotionEvent.ACTION_UP, 900f, 400f, 20_090)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
        assertEquals(1, doubles); assertEquals(1, taps)
    }

    // --- the whole trigger path: plugged + landscape + locked → launch alert ---
    @Test fun watcher_launchesWhenPluggedLandscapeLocked() {
        shadowOf(c.getSystemService(android.app.KeyguardManager::class.java)).setKeyguardLocked(true)
        shadowOf(c.getSystemService(SensorManager::class.java))
            .addSensor(org.robolectric.shadows.ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER))
        val controller = Robolectric.buildService(WatcherService::class.java).create()
        val app = c as Application
        app.sendBroadcast(Intent(Intent.ACTION_POWER_CONNECTED))
        shadowOf(Looper.getMainLooper()).idle()
        val sm = c.getSystemService(SensorManager::class.java)
        val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        assertNotNull("accelerometer registered while plugged", accel)
        var t = 0L
        repeat(20) {
            val e = SensorEventBuilder.newBuilder().setSensor(accel).setTimestamp(t * 1_000_000)
                .setValues(floatArrayOf(9.4f, 0.2f, 2.8f)).build()
            shadowOf(sm).sendSensorEventToListeners(e); t += 200
        }
        shadowOf(Looper.getMainLooper()).idle()
        val nm = c.getSystemService(NotificationManager::class.java)
        val launch = shadowOf(nm).allNotifications.firstOrNull { it.channelId == WatcherService.CH_LAUNCH }
        assertNotNull("launch alert posted", launch)
        controller.destroy()
    }

    // --- a full battery on a Qi pad: power blips must not close Nightstand ---
    @Test fun watcher_ignoresShortPowerBlips_closesOnRealUnplug() {
        val app = c as Application
        fun battery(plugged: Boolean) = app.sendStickyBroadcast(Intent(Intent.ACTION_BATTERY_CHANGED)
            .putExtra(android.os.BatteryManager.EXTRA_PLUGGED, if (plugged) android.os.BatteryManager.BATTERY_PLUGGED_WIRELESS else 0)
            .putExtra(android.os.BatteryManager.EXTRA_LEVEL, 100).putExtra(android.os.BatteryManager.EXTRA_SCALE, 100))
        val looper = shadowOf(Looper.getMainLooper())
        battery(true)
        val controller = Robolectric.buildService(WatcherService::class.java).create()
        app.sendBroadcast(Intent(Intent.ACTION_POWER_CONNECTED)); looper.idle()
        var hides = 0
        StandByState.hideRequest = { hides++ }
        // Pad tops up: power off 4 s, back on.
        battery(false); app.sendBroadcast(Intent(Intent.ACTION_POWER_DISCONNECTED))
        looper.idleFor(java.time.Duration.ofSeconds(4))
        battery(true); app.sendBroadcast(Intent(Intent.ACTION_POWER_CONNECTED))
        looper.idleFor(java.time.Duration.ofSeconds(30))
        assertEquals("blip ignored", 0, hides)
        // Really unplugged: closes after the grace period.
        battery(false); app.sendBroadcast(Intent(Intent.ACTION_POWER_DISCONNECTED))
        looper.idleFor(java.time.Duration.ofSeconds(5))
        assertEquals("still waiting", 0, hides)
        looper.idleFor(java.time.Duration.ofSeconds(10))
        assertEquals("closed after grace", 1, hides)
        StandByState.hideRequest = null
        controller.destroy()
    }

    // --- display screen lifecycle ---
    @Test fun nightstand_everyStartPageAndNightModeOpensAndCloses() {
        for (e in PageRegistry.all) for (night in listOf(true, false)) {
            Prefs.setStartPage(c, e.id)
            StandByState.forceNight = night
            val ctl = Robolectric.buildActivity(NightstandActivity::class.java).setup()
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2))
            StandByState.requestHide("test") // charger pulled
            assertTrue("${e.id} night=$night finishes on hide", ctl.get().isFinishing)
            ctl.pause().stop().destroy()
        }
        StandByState.forceNight = null
        Prefs.setStartPage(c, null)
    }

    @Test fun weather_parsesRealShapeAndRounds() {
        val j = org.json.JSONObject("""{"current":{"temperature_2m":78.6,"weather_code":61,"is_day":0},
            "daily":{"temperature_2m_max":[80.4],"temperature_2m_min":[76.5]}}""")
        val w = com.nightstand.weather.Weather.parseOpenMeteo(j, true, "Cancún", 1L)
        assertEquals(79, w.temp); assertEquals(80, w.high); assertEquals(77, w.low)
        org.junit.Assert.assertFalse(w.isDay); assertEquals(61, w.code)
    }

    @Test(expected = Exception::class)
    fun weather_malformedThrows_soRefreshCanCatchIt() {
        com.nightstand.weather.Weather.parseOpenMeteo(org.json.JSONObject("""{"current":{}}"""), true, null, 1L)
    }

    // --- night rolls Photos off to Weather; swiping back keeps Photos ---
    @Test fun night_redOverridesPhotosWithWeather_notSaved_restoredAtDay() {
        Prefs.setStartPage(c, com.nightstand.pages.PhotosPage.ID)
        Prefs.setLastPage(c, com.nightstand.pages.PhotosPage.ID)
        fun currentId(a: NightstandActivity): String? {
            val f = NightstandActivity::class.java.getDeclaredField("container").apply { isAccessible = true }
            return (f.get(a) as PageContainer).current?.pageId
        }
        // Day: stays on Photos
        StandByState.forceNight = false
        Robolectric.buildActivity(NightstandActivity::class.java).setup().also { ctl ->
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(com.nightstand.pages.PhotosPage.ID, currentId(ctl.get()))
            ctl.pause().stop().destroy()
        }
        // Opened in red: Weather overrides; "last used" stays Photos; red ends → back to Photos
        StandByState.forceNight = true
        Robolectric.buildActivity(NightstandActivity::class.java).setup().also { ctl ->
            shadowOf(Looper.getMainLooper()).idle()
            val a = ctl.get()
            assertEquals(com.nightstand.pages.WeatherPage.ID, currentId(a))
            assertEquals(com.nightstand.pages.PhotosPage.ID, Prefs.lastPage(c))
            StandByState.forceNight = false
            NightstandActivity::class.java.getDeclaredMethod("applyBrightness").apply { isAccessible = true }.invoke(a)
            assertEquals(com.nightstand.pages.PhotosPage.ID, currentId(a))
            // Room darkens again while up: override again
            StandByState.forceNight = true
            NightstandActivity::class.java.getDeclaredMethod("applyBrightness").apply { isAccessible = true }.invoke(a)
            assertEquals(com.nightstand.pages.WeatherPage.ID, currentId(a))
            ctl.pause().stop().destroy()
        }
        // Next launch in daylight: the previous view, Photos
        StandByState.forceNight = false
        Robolectric.buildActivity(NightstandActivity::class.java).setup().also { ctl ->
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(com.nightstand.pages.PhotosPage.ID, currentId(ctl.get()))
            ctl.pause().stop().destroy()
        }
        StandByState.forceNight = null
        Prefs.setStartPage(c, null)
    }

    // --- crash capture ---
    @Test fun crashReporter_savesLastCrash() {
        CrashReporter.clear(c)
        CrashReporter.install(c)
        val h = Thread.getDefaultUncaughtExceptionHandler()!!
        try { h.uncaughtException(Thread.currentThread(), IllegalStateException("boom")) } catch (_: Throwable) {}
        val r = CrashReporter.last(c)
        assertNotNull(r); assertTrue(r!!.contains("boom"))
    }


    @Test fun palmOnTheScreen_closesAndAsksTheWatcherToStayClosed() {
        var suppressed = 0
        StandByState.suppressListener = { _ -> suppressed++ }
        fun ev(action: Int, t: Long, majorPx: Float): MotionEvent {
            val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER })
            val co = arrayOf(MotionEvent.PointerCoords().apply { x = 900f; y = 400f; touchMajor = majorPx; touchMinor = majorPx })
            return MotionEvent.obtain(0, t, action, 1, props, co, 0, 0, 1f, 1f, 0, 0, 0, 0)
        }
        try {
            Robolectric.buildActivity(NightstandActivity::class.java).setup().also { ctl ->
                val a = ctl.get()
                val px = a.resources.displayMetrics.xdpi / 25.4f        // px per mm
                // a finger tap: nothing
                a.dispatchTouchEvent(ev(MotionEvent.ACTION_DOWN, 0, 9 * px)); a.dispatchTouchEvent(ev(MotionEvent.ACTION_UP, 80, 9 * px))
                shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
                assertTrue("a tap doesn't close", !a.isFinishing && suppressed == 0)
                // a flat palm for ~0.6 s
                a.dispatchTouchEvent(ev(MotionEvent.ACTION_DOWN, 2000, 35 * px))
                a.dispatchTouchEvent(ev(MotionEvent.ACTION_MOVE, 2300, 38 * px))
                a.dispatchTouchEvent(ev(MotionEvent.ACTION_MOVE, 2600, 38 * px))
                shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
                assertEquals(1, suppressed)
                assertTrue("palm closes Nightstand", a.isFinishing)
                ctl.pause().stop().destroy()
            }
        } finally { StandByState.suppressListener = null }
    }

    @Test fun longPress_offForThisCharge_butAShortHoldOrADragIsNot() {
        val whys = mutableListOf<String>()
        StandByState.suppressListener = { whys += it }
        fun ev(action: Int, t: Long, x: Float) = MotionEvent.obtain(0, t, action, x, 400f, 0)
        try {
            Robolectric.buildActivity(NightstandActivity::class.java).setup().also { ctl ->
                val a = ctl.get(); val looper = shadowOf(Looper.getMainLooper())
                a.dispatchTouchEvent(ev(MotionEvent.ACTION_DOWN, 0, 900f)); looper.idleFor(java.time.Duration.ofMillis(1000))
                a.dispatchTouchEvent(ev(MotionEvent.ACTION_UP, 1000, 900f)); looper.idleFor(java.time.Duration.ofSeconds(1))
                assertTrue("a 1 s hold isn't a long press", whys.isEmpty() && !a.isFinishing)
                a.dispatchTouchEvent(ev(MotionEvent.ACTION_DOWN, 5000, 900f)); looper.idleFor(java.time.Duration.ofMillis(300))
                a.dispatchTouchEvent(ev(MotionEvent.ACTION_MOVE, 5300, 1100f)); looper.idleFor(java.time.Duration.ofSeconds(2))
                a.dispatchTouchEvent(ev(MotionEvent.ACTION_UP, 7300, 1100f)); looper.idleFor(java.time.Duration.ofSeconds(1))
                assertTrue("a drag (brightness, swipe) isn't either", whys.isEmpty() && !a.isFinishing)
                a.dispatchTouchEvent(ev(MotionEvent.ACTION_DOWN, 9000, 900f)); looper.idleFor(java.time.Duration.ofMillis(1600))
                assertEquals(listOf("long press"), whys)
                looper.idleFor(java.time.Duration.ofSeconds(1))
                assertTrue("closes", a.isFinishing)
                ctl.pause().stop().destroy()
            }
        } finally { StandByState.suppressListener = null }
    }

    // --- Android Auto: never opens while it runs; opens only after the car signals stay gone 20 s ---
    @Test fun watcher_androidAuto_blocksLaunch_andLeavingTheCarMustHold() {
        shadowOf(c.getSystemService(android.app.KeyguardManager::class.java)).setKeyguardLocked(true)
        shadowOf(c.getSystemService(SensorManager::class.java))
            .addSensor(org.robolectric.shadows.ShadowSensor.newInstance(Sensor.TYPE_ACCELEROMETER))
        val looper = shadowOf(Looper.getMainLooper())
        val nm = c.getSystemService(NotificationManager::class.java)
        fun launched() = shadowOf(nm).allNotifications.any { it.channelId == WatcherService.CH_LAUNCH }
        CarDetector.reportAaNotification(true)
        Prefs.setDiagnostics(c, true)
        val controller = Robolectric.buildService(WatcherService::class.java).create()
        try {
            (c as Application).sendBroadcast(Intent(Intent.ACTION_POWER_CONNECTED)); looper.idle()
            val sm = c.getSystemService(SensorManager::class.java)
            val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            var t = 0L
            fun landscapeFor(n: Int) = repeat(n) {
                shadowOf(sm).sendSensorEventToListeners(SensorEventBuilder.newBuilder().setSensor(accel)
                    .setTimestamp(t * 1_000_000).setValues(floatArrayOf(9.4f, 0.2f, 2.8f)).build()); t += 200
            }
            landscapeFor(20); looper.idle()
            assertTrue("Android Auto running: no launch", !launched())
            val env = Diag.env(c)
            assertTrue("diagnostics see the whole picture: $env", "aaNotif=true" in env && "inCar=true" in env && "power[" in env)
            CarDetector.reportAaNotification(false)
            looper.idleFor(java.time.Duration.ofSeconds(10))
            assertTrue("a flicker of 10 s doesn't open it", !launched())
            CarDetector.reportAaNotification(true); looper.idle()
            CarDetector.reportAaNotification(false)
            looper.idleFor(java.time.Duration.ofSeconds(25))
            assertTrue("gone for 20 s: opens", launched())
        } finally {
            CarDetector.reportAaNotification(false); Prefs.setDiagnostics(c, false)
            controller.destroy()
        }
    }
}
