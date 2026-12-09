package com.nightstand

import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.CalendarContract
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import com.nightstand.pages.DisplayData
import com.nightstand.pages.PageContainer
import com.nightstand.pages.PageRegistry
import com.nightstand.pages.PhotosPage
import com.nightstand.pages.WeatherPage
import java.util.Calendar
import kotlin.math.roundToInt

/**
 * The StandBy screen. Shown over the lock screen (showWhenLocked) without
 * unlocking, turns the screen on when launched, keeps it on while it's up.
 * Content is a [PageContainer] of swipeable pages (PageRegistry).
 *
 * Gestures: swipe ←/→ = next/previous view · swipe ↑/↓ = night brightness
 * (on the Photos page: on the clock half; ↓ on the photo hides it by day) ·
 * tap = brighten briefly (night) · double-tap = unlock and close.
 * Closes itself when the charger is pulled or the phone is picked up
 * (WatcherService → StandByState.requestHide).
 */
class NightstandActivity : Activity(), SensorEventListener {

    private lateinit var container: PageContainer
    private val data = DisplayData()
    private lateinit var sensors: SensorManager
    private val main = Handler(Looper.getMainLooper())
    private val nightCtl = NightModeController()
    private var lightSensor: Sensor? = null
    private var boosted = false

    private val tick = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_BATTERY_CHANGED -> updateBattery(i)
                android.app.AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED -> refreshAlarm()
                else -> onMinute() // TIME_TICK / TIME_SET / TIMEZONE_CHANGED
            }
        }
    }

    /** Per-second redraw, only while the visible page has a second hand. */
    private val secondTick = object : Runnable {
        private var lastSecond = -1L
        override fun run() {
            val page = container.current ?: return
            if (!page.needsSeconds) return
            val now = System.currentTimeMillis()
            if (page.sweepSeconds) {
                // Sweep: redraw on each beat (8/s); the page's per-second work still runs once a second.
                if (now / 1000 != lastSecond) { lastSecond = now / 1000; page.onTick() } else page.invalidate()
                main.postDelayed(this, AnalogClock.BEAT_MS - now % AnalogClock.BEAT_MS)
            } else {
                page.onTick()
                main.postDelayed(this, 1000 - now % 1000)
            }
        }
    }

    private val calendarObserver = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) = refreshEvents()
    }

    private val onFeedChanged: () -> Unit = { refreshNotifs() }
    private val onAlarmChanged: () -> Unit = { refreshAlarm() }
    /** Motion to wake: a bump brightens the night display like a tap (Look → Night mode). */
    private val onNudge: () -> Unit = { if (Prefs.motionToWake(this)) boost() }
    private val hide: () -> Unit = { if (!isFinishing) close("hide request") }

    /** Every deliberate close goes through here, so the log says why. */
    // Palm on the display: close and stay closed until unplugged.
    private val palm = PalmDetector()
    private var palmClosing = false
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean {
        if (palmClosing) return true
        val mmPerPx = 25.4f / resources.displayMetrics.xdpi
        var major = 0f
        for (i in 0 until e.pointerCount) major = maxOf(major, e.getTouchMajor(i) * mmPerPx)
        val sysCancel = android.os.Build.VERSION.SDK_INT >= 33 && (e.flags and android.view.MotionEvent.FLAG_CANCELED) != 0
        if (Diag.enabled && e.actionMasked != android.view.MotionEvent.ACTION_MOVE)
            Diag.note("touch ${android.view.MotionEvent.actionToString(e.actionMasked)} n=${e.pointerCount} at=${e.x.toInt()},${e.y.toInt()} " +
                "held=${e.eventTime - e.downTime}ms major=${"%.1f".format(major)}mm sysCancel=$sysCancel")
        if (palm.feed(e.actionMasked, e.pointerCount, major, sysCancel, e.eventTime)) {
            offForThisCharge("palm on the screen", e)
            return true
        }
        trackLongPress(e)
        return super.dispatchTouchEvent(e)
    }

    // Long press (one finger, held still) → off for this charging session, like the palm.
    private val LONG_PRESS_MS = 1500L
    private var pressX = 0f; private var pressY = 0f
    private val longPress = Runnable {
        Diag.note("long press timer fired (closing=$palmClosing)")
        if (!palmClosing) offForThisCharge("long press", null)
    }
    private fun trackLongPress(e: android.view.MotionEvent) {
        val slop = 12 * resources.displayMetrics.density
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> { pressX = e.x; pressY = e.y; main.postDelayed(longPress, LONG_PRESS_MS) }
            android.view.MotionEvent.ACTION_MOVE -> {
                val moved = kotlin.math.hypot(e.x - pressX, e.y - pressY)
                if (e.pointerCount > 1 || moved > slop) {
                    if (main.hasCallbacks(longPress)) Diag.note("long press cancelled: ${if (e.pointerCount > 1) "2nd finger" else "moved ${moved.toInt()}px > ${slop.toInt()}"} after ${e.eventTime - e.downTime}ms")
                    main.removeCallbacks(longPress)
                }
            }
            else -> {
                if (main.hasCallbacks(longPress)) Diag.note("long press cancelled: ${android.view.MotionEvent.actionToString(e.actionMasked)} after ${e.eventTime - e.downTime}ms")
                main.removeCallbacks(longPress)
            }
        }
    }

    private fun offForThisCharge(why: String, e: android.view.MotionEvent?) {
        palmClosing = true
        main.removeCallbacks(longPress)
        // the page must not see the rest as a tap, swipe or pinch
        val cancel = if (e != null) android.view.MotionEvent.obtain(e).apply { action = android.view.MotionEvent.ACTION_CANCEL }
            else android.view.MotionEvent.obtain(0, android.os.SystemClock.uptimeMillis(), android.view.MotionEvent.ACTION_CANCEL, pressX, pressY, 0)
        super.dispatchTouchEvent(cancel); cancel.recycle()
        StandByState.suppressUntilUnplug(why)
        container.flash("Off until you unplug or pick up the phone", 1100)
        container.postDelayed({ close(why) }, 900)
    }

    private fun close(why: String) {
        WatcherService.log("Nightstand finishing: $why")
        finish()
    }
    private val endBoost = Runnable { boosted = false; applyBrightness() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WatcherService.log("Nightstand onCreate${if (savedInstanceState != null) " (recreated with saved state)" else ""} " +
            "last=${Prefs.lastPage(this)} ${Telemetry.mem()}")
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        container = PageContainer(this)
        setContentView(container)
        hideSystemBars()
        buildPages()

        container.onTap = { boost() }
        container.onDoubleTap = { unlockAndClose() }
        container.onBrightnessDrag = { delta -> adjustNightBrightness(delta) }
        container.onPageChanged = { page ->
            Prefs.setLastPage(this, page.pageId)
            rolledOffFrom = null // the user picked a view: nothing to restore at dawn
            PageRegistry.all.firstOrNull { it.id == page.pageId }?.let { container.flash(it.title) }
            restartSecondTick()
        }

        sensors = getSystemService(SensorManager::class.java)
        lightSensor = sensors.getDefaultSensor(Sensor.TYPE_LIGHT)
        if (lightSensor == null) {
            nightCtl.set(NightModeController.nightBySchedule(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)))
        }

        StandByState.hideRequest = hide
        StandByState.setVisible(true)
        WatcherService.cancelLaunchNotification(this)
        WatcherService.log("Nightstand shown")
    }

    private fun buildPages() {
        val off = Prefs.disabledPages(this)
        val entries = PageRegistry.ordered(this).filter { it.id !in off }.ifEmpty { PageRegistry.all.take(1) }
        container.setPages(entries.map { it.create(this, data) }, Prefs.startPage(this) ?: Prefs.lastPage(this))
    }

    override fun onStart() {
        super.onStart()
        WatcherService.log("Nightstand onStart page=${container.current?.pageId}")
        registerReceiver(tick, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(android.app.AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED)
        }, if (Build.VERSION.SDK_INT >= 33) RECEIVER_NOT_EXPORTED else 0)
        if (CalendarSource.isGranted(this)) {
            contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, calendarObserver)
        }
        StandByState.changeListeners += onFeedChanged
        StandByState.alarmListeners += onAlarmChanged
        StandByState.nudgeListeners += onNudge
        Prefs.darkness(this).let { nightCtl.enterLux = it.enterLux; nightCtl.exitLux = it.exitLux }
        // 1 sample/s, batched 2 s: night mode reacts over seconds anyway (8 s hold).
        com.nightstand.clock.Chronograph.listener = { restartSecondTick() }
        firstLux = true // decide afresh each time the screen comes back
        lightSensor?.let { sensors.registerListener(this, it, 1_000_000, 2_000_000) }
        data.showNotifContent = Prefs.showContent(this)
        refreshEvents(); refreshNotifs(); refreshAlarm()
        applyBrightness()
        container.current?.onShown()
        restartSecondTick()
    }

    override fun onStop() {
        unregisterReceiver(tick)
        contentResolver.unregisterContentObserver(calendarObserver)
        StandByState.changeListeners -= onFeedChanged
        StandByState.alarmListeners -= onAlarmChanged
        StandByState.nudgeListeners -= onNudge
        sensors.unregisterListener(this)
        main.removeCallbacks(zeroLuxCheck)
        com.nightstand.clock.Chronograph.listener = null
        main.removeCallbacks(secondTick)
        container.current?.onHidden()
        super.onStop()
        // Stopped because the screen went off → stay, so Nightstand is still
        // there when the screen comes back (iPhone behaviour). Stopped because
        // the user unlocked and went elsewhere → close, so the watcher can show
        // it again next time the phone is locked on the stand.
        val screenOff = !getSystemService(PowerManager::class.java).isInteractive
        val locked = getSystemService(KeyguardManager::class.java).isKeyguardLocked
        WatcherService.log("Nightstand onStop screenOff=$screenOff locked=$locked finishing=$isFinishing")
        if (!screenOff && !locked && !isChangingConfigurations) close("stopped while unlocked & screen on (user left)")
    }

    override fun onDestroy() {
        if (StandByState.hideRequest === hide) StandByState.hideRequest = null
        StandByState.setVisible(false)
        main.removeCallbacksAndMessages(null)
        WatcherService.log("Nightstand closed (onDestroy finishing=$isFinishing config=$isChangingConfigurations) ${Telemetry.mem()}")
        super.onDestroy()
    }

    /** Memory pressure: drop the photo model's interpreter now (it reloads only if needed). */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        com.nightstand.photos.smart.SmartPhotos.peek()?.trimMemory()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        Diag.event("Nightstand window focus=$hasFocus")
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    // --- content ------------------------------------------------------------

    private fun onMinute() {
        // Calendar changes arrive via the ContentObserver; this is only a safety net.
        if (Calendar.getInstance().get(Calendar.MINUTE) % 5 == 0) refreshEvents()
        refreshAlarm()
        if (lightSensor == null &&
            nightCtl.set(NightModeController.nightBySchedule(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)))
        ) applyBrightness()
        container.current?.onTick()
    }

    private fun restartSecondTick() {
        main.removeCallbacks(secondTick)
        main.post(secondTick)
    }

    private fun refreshEvents() { data.events = CalendarSource.upcoming(this); container.refreshAll() }
    private fun refreshNotifs() {
        data.notifs = NotificationFeed.snapshot
        data.timers = NotificationFeed.timers
        container.messageStyle = Prefs.messageStyle(this)
        container.messages = NotificationFeed.messages
        container.refreshAll()
        restartSecondTick() // a timer may have started: count down every second
    }

    private fun refreshAlarm() { data.nextAlarm = com.nightstand.clock.Alarms.next(this); container.refreshAll() }

    private fun updateBattery(i: Intent) {
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        data.batteryPct = if (level >= 0) level * 100 / scale else -1
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, 0)
        data.charging = status == BatteryManager.BATTERY_STATUS_CHARGING
        val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val limit = BatteryRing.learnLimit(Prefs.chargeLimit(this), data.batteryPct, plugged, status)
        if (limit != Prefs.chargeLimit(this)) { Prefs.setChargeLimit(this, limit); WatcherService.log("charge limit learned: $limit%") }
        container.battery = if (data.batteryPct >= 0) BatteryState(data.batteryPct, plugged, data.charging, limit) else null
        container.refreshAll()
    }

    // --- night mode ---------------------------------------------------------

    private var firstLux = true

    /**
     * The first reading was 0 lux — on Samsung often a bogus value right after
     * screen-on. If no real (non-zero) reading follows within 1.5 s, the room
     * really is pitch dark: go night then. (The sensor reports on change, so a
     * dark room may send nothing more — the hold alone could wait forever.)
     */
    private val zeroLuxCheck = Runnable {
        if (firstLux) {
            firstLux = false
            if (nightCtl.set(true)) { WatcherService.log("night=true (0 lux, confirmed)"); applyBrightness() }
        }
    }

    override fun onSensorChanged(e: SensorEvent) {
        val lux = e.values[0]
        // Samsung's sensor often reports 0 lux as its first reading after screen-on:
        // never decide night on that alone; it goes through the normal hold.
        val changed = when (NightModeController.firstReading(firstLux, lux)) {
            NightModeController.Companion.First.WAIT -> { // bogus 0 or a real dark room: see zeroLuxCheck
                main.removeCallbacks(zeroLuxCheck); main.postDelayed(zeroLuxCheck, 1_500); false
            }
            NightModeController.Companion.First.DECIDE -> {
                // Decide immediately on launch instead of waiting out the hold time.
                firstLux = false; main.removeCallbacks(zeroLuxCheck)
                nightCtl.set(lux < nightCtl.enterLux)
            }
            NightModeController.Companion.First.NOT_FIRST -> nightCtl.onLux(lux, System.currentTimeMillis())
        }
        if (changed) {
            WatcherService.log("night=${nightCtl.night} (lux=$lux)")
            applyBrightness()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private val isNight get() = StandByState.forceNight ?: nightCtl.night

    /** Night state last applied; null until the first decision after launch. */
    private var appliedNight: Boolean? = null

    private fun applyBrightness() {
        if (NightModeController.rollOffPhotos(appliedNight, isNight)) rollOffPhotosAtNight()
        if (appliedNight == true && !isNight) restoreAfterNight()
        appliedNight = isNight
        container.palette = if (isNight) Palette.night(Prefs.nightColor(this)) else Palette.DAY
        restartSecondTick() // second hand may be off at night and on by day
        val night = Prefs.nightBrightness(this)
        window.attributes = window.attributes.apply {
            screenBrightness = when {
                !isNight -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                boosted -> minOf(1f, night + 0.3f)
                else -> night
            }
        }
    }

    /** The view red mode moved away from; restored when red ends. Never saved as "last used". */
    private var rolledOffFrom: String? = null

    /**
     * Whenever red begins — at launch in a dark room or later as the room
     * darkens — on the Photos view, move to Clock + weather (or the next
     * non-photo view if weather is off). It's an override, not a choice:
     * "last used" stays Photos, so the next launch in daylight opens on Photos,
     * and when red ends here the display goes back to Photos. Swiping back to
     * Photos during red keeps showing photos.
     */
    private fun rollOffPhotosAtNight() {
        if (container.current?.pageId != PhotosPage.ID) return
        val target = listOf(WeatherPage.ID).plus(container.pageIds).firstOrNull { it != PhotosPage.ID && it in container.pageIds }
            ?: return
        if (container.showPage(target)) {
            rolledOffFrom = PhotosPage.ID
            WatcherService.log("night: Photos → $target (override)")
            restartSecondTick()
        }
    }

    /** Red ended: undo the override, unless the user picked a view meanwhile. */
    private fun restoreAfterNight() {
        val back = rolledOffFrom ?: return
        rolledOffFrom = null
        if (container.showPage(back)) {
            WatcherService.log("day: back to $back")
            restartSecondTick()
        }
    }

    /** Swipe up/down: tune night brightness live and remember it. */
    private fun adjustNightBrightness(delta: Float): String? {
        if (!isNight) return "Brightness follows the system in day mode"
        val v = (Prefs.nightBrightness(this) + delta * 0.6f).coerceIn(Prefs.MIN_NIGHT, 1f)
        Prefs.setNightBrightness(this, v)
        applyBrightness()
        return "Night brightness ${(v * 100).roundToInt()}%"
    }

    private fun boost() {
        if (!isNight) return
        boosted = true
        applyBrightness()
        main.removeCallbacks(endBoost)
        main.postDelayed(endBoost, 6000)
    }

    private fun unlockAndClose() {
        val km = getSystemService(KeyguardManager::class.java)
        if (km.isKeyguardLocked) {
            km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() = close("double-tap unlock")
            })
        } else close("double-tap")
    }

    private fun hideSystemBars() {
        window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}
