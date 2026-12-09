package com.nightstand

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Log

/**
 * Always-on watcher (idea B in README): the piece that replaces the system's
 * screensaver trigger with StandBy's actual rule — charging + landscape + still
 * + locked.
 *
 * Cost when not charging: one registered broadcast receiver, nothing else. The
 * accelerometer and a partial wake lock are only held while power is connected,
 * when battery drain doesn't matter.
 */
class WatcherService : Service(), SensorEventListener {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var sensors: SensorManager
    private lateinit var keyguard: KeyguardManager
    private lateinit var power: PowerManager
    private val posture = PostureDetector()
    private val policy = TriggerPolicy()
    private var accelOn = false
    private var wakeLock: PowerManager.WakeLock? = null

    /** When stable posture last stopped being LANDSCAPE; debounces taps/jiggles. */
    private var leftLandscapeAt = -1L

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_POWER_CONNECTED -> powerConnected()
                Intent.ACTION_POWER_DISCONNECTED -> powerDisconnected()
                Intent.ACTION_SCREEN_OFF -> { log("screen off"); CarDetector.seedConnected(this@WatcherService); updateWakeLock(); maybeLaunch(policy.onScreenOff()) }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> { Diag.event(if (i.action == Intent.ACTION_USER_PRESENT) "unlocked" else "screen on"); if (i.action == Intent.ACTION_USER_PRESENT) policy.onUnlocked(); updateWakeLock(); refreshLocked() }
                android.app.UiModeManager.ACTION_ENTER_CAR_MODE, android.app.UiModeManager.ACTION_EXIT_CAR_MODE -> {
                    Diag.event("broadcast ${i.action?.substringAfterLast('.')}"); refreshCar()
                }
                android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED, android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val d: android.bluetooth.BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33)
                        i.getParcelableExtra(android.bluetooth.BluetoothDevice.EXTRA_DEVICE, android.bluetooth.BluetoothDevice::class.java)
                        else @Suppress("DEPRECATION") i.getParcelableExtra(android.bluetooth.BluetoothDevice.EXTRA_DEVICE)
                    Diag.event("bluetooth ${i.action?.substringAfterLast('_')} ${CarDetector.describe(d)}")
                    d?.let { CarDetector.setConnected(it.address, i.action == android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED) }
                    // a profile connects/drops a moment after the link: confirm with Android
                    main.postDelayed({ CarDetector.seedConnected(this@WatcherService) }, 3000)
                }
                android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED -> CarDetector.seedConnected(this@WatcherService)
                android.app.AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED -> {
                    com.nightstand.clock.AlarmRecheck.schedule(c)
                    com.nightstand.clock.Alarms.next(c) // learns/prunes alarm patterns
                    StandByState.notifyAlarmChanged()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        log("watcher service created ${Telemetry.mem()}")
        sensors = getSystemService(SensorManager::class.java)
        keyguard = getSystemService(KeyguardManager::class.java)
        power = getSystemService(PowerManager::class.java)
        createChannels(this)
        startInForeground()

        registerReceiver(receiver, IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(android.app.AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED)
            addAction(android.app.UiModeManager.ACTION_ENTER_CAR_MODE)
            addAction(android.app.UiModeManager.ACTION_EXIT_CAR_MODE)
            addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(android.bluetooth.BluetoothAdapter.ACTION_STATE_CHANGED)
        }, if (Build.VERSION.SDK_INT >= 33) RECEIVER_NOT_EXPORTED else 0)
        StandByState.listener = { visible ->
            policy.onVisible(visible)
            if (visible) cancelLaunchNotification(this)
        }
        Diag.policyState = { with(policy) { "charging=$charging landscape=$landscape locked=$locked visible=$visible inCar=$inCar offThisCharge=$suppressed armed=${armedNow} recentLaunches=${recentLaunches}" } }
        CarDetector.onChange = { main.post { refreshCar() } }
        StandByState.suppressListener = { why -> log("$why: off until unplugged or picked up"); policy.onSuppress() }
        runCatching { carConnection = androidx.car.app.connection.CarConnection(this).type.also { it.observeForever(carObserver) } }
            .onFailure { log("Android Auto check unavailable: $it") }
        CarDetector.seedConnected(this)
        refreshCar()
        setCharging(isPluggedIn())
        refreshLocked()
        StandByState.watcherStartedAt = System.currentTimeMillis()
        com.nightstand.clock.AlarmRecheck.schedule(this)
        log("watcher started; charging=${policy.charging}")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // intent == null: Android restarted the service after killing the process (START_STICKY).
        log("watcher start #$startId${if (intent == null) " (restarted by Android after process death)" else ""}")
        return START_STICKY
    }

    override fun onDestroy() {
        log("watcher service destroyed")
        main.removeCallbacks(unplugConfirm)
        main.removeCallbacks(carExitConfirm)
        unregisterReceiver(receiver)
        StandByState.listener = null
        CarDetector.onChange = null
        Diag.policyState = null
        StandByState.suppressListener = null
        carConnection?.removeObserver(carObserver)
        stopAccel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // --- state inputs -------------------------------------------------------

    private fun isPluggedIn(): Boolean {
        val batt = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        // "Plugged", not "charging": One UI's battery protection stops charging
        // at 80/90% while the phone is still on the stand.
        return (batt?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    }

    // --- unplug grace -------------------------------------------------------------
    // A Qi pad at 100 % (and some cables) cuts power for a few seconds to top up,
    // which Android reports as unplug + replug. Closing on that made Nightstand
    // close and reopen every minute or so on a full battery. An unplug only counts
    // once power stays off for UNPLUG_GRACE_MS; lifting the phone still closes it
    // at once (posture).
    private var unpluggedAt = -1L
    private val unplugConfirm = Runnable {
        if (!isPluggedIn()) { unpluggedAt = -1; setCharging(false) }
        else { log("power back without a connect event: blip ignored"); unpluggedAt = -1 }
    }

    private fun powerDisconnected() {
        if (!policy.charging) return
        if (unpluggedAt < 0) unpluggedAt = android.os.SystemClock.elapsedRealtime()
        log("power disconnected: waiting ${UNPLUG_GRACE_MS / 1000}s before closing")
        main.removeCallbacks(unplugConfirm)
        main.postDelayed(unplugConfirm, UNPLUG_GRACE_MS)
    }

    private fun powerConnected() {
        if (unpluggedAt >= 0) {
            main.removeCallbacks(unplugConfirm)
            log("power blip ${android.os.SystemClock.elapsedRealtime() - unpluggedAt} ms: ignored (charger topping up?)")
            unpluggedAt = -1
            return
        }
        setCharging(true)
    }

    private fun setCharging(on: Boolean) {
        log("power connected=$on")
        if (on) CarDetector.seedConnected(this)
        if (on) startAccel() else stopAccel()
        maybeLaunch(policy.onCharging(on))
        if (!on) StandByState.requestHide("charger unplugged")
    }

    /** Car mode or the car's Bluetooth: keep Nightstand closed (and close it if it's showing). */
    private fun refreshCar() {
        val why = CarDetector.reason(this)
        if (why != null) {
            main.removeCallbacks(carExitConfirm)
            if (!policy.inCar) log("in the car ($why): won't open")
            policy.onInCar(true)
            if (policy.visible) StandByState.requestHide("in the car: $why")
        } else if (policy.inCar) {
            // Entering is immediate; leaving must hold (Android Auto and Bluetooth flicker while connecting).
            main.removeCallbacks(carExitConfirm)
            main.postDelayed(carExitConfirm, CAR_EXIT_HOLD_MS)
            Diag.event("car signals gone: confirming in ${CAR_EXIT_HOLD_MS / 1000}s")
        }
    }
    private val carExitConfirm = Runnable {
        if (CarDetector.reason(this) == null && policy.inCar) { log("out of the car"); maybeLaunch(policy.onInCar(false)) }
    }

    private var carConnection: androidx.lifecycle.LiveData<Int>? = null
    private val carObserver = androidx.lifecycle.Observer<Int> { type ->
        val aa = type == androidx.car.app.connection.CarConnection.CONNECTION_TYPE_PROJECTION
        Diag.event("CarConnection type=$type (0 none, 1 native, 2 Android Auto)")
        if (aa != CarDetector.androidAuto) log("Android Auto ${if (aa) "connected" else "disconnected"}")
        CarDetector.androidAuto = aa
        refreshCar()
    }

    private fun refreshLocked() {
        val locked = keyguard.isKeyguardLocked || !power.isInteractive
        if (locked != policy.locked) Diag.event("locked=$locked")
        maybeLaunch(policy.onLocked(locked))
    }

    /** True when using a wake-up accelerometer (no wake lock needed). */
    private var wakeupSensor = false

    /**
     * Power: prefer the WAKE-UP accelerometer with 1 s batching. The sensor hub
     * buffers samples and wakes the CPU about once a second, so the CPU can
     * sleep in between — instead of a partial wake lock held all night while
     * plugged in (0.7 and earlier). PostureDetector uses event timestamps, so
     * batched delivery doesn't change its results.
     * Fallback (no wake-up accelerometer): normal sensor + wake lock, held
     * only while the screen is off (a lit screen keeps the CPU awake anyway).
     */
    private fun startAccel() {
        if (accelOn) return
        val wake = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER, true)
        val accel = wake ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        wakeupSensor = wake != null
        posture.reset()
        sensors.registerListener(this, accel, SAMPLE_US, if (wakeupSensor) BATCH_US else 0)
        accelOn = true
        log("accelerometer on (${if (wakeupSensor) "wake-up, batched" else "fallback + wake lock when screen off"})")
        updateWakeLock()
    }

    private fun updateWakeLock() {
        val need = accelOn && !wakeupSensor && !power.isInteractive
        val held = wakeLock?.isHeld == true
        if (need && !held) {
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nightstand:watch").apply {
                setReferenceCounted(false); acquire()
            }
        } else if (!need && held) {
            wakeLock?.release(); wakeLock = null
        }
    }

    private fun stopAccel() {
        if (accelOn) sensors.unregisterListener(this)
        accelOn = false
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        policy.onLandscape(false)
    }

    private val nudge = NudgeDetector()

    override fun onSensorChanged(e: SensorEvent) {
        val now = e.timestamp / 1_000_000
        if (nudge.feed(e.values[0], e.values[1], e.values[2], now)) StandByState.notifyNudge()
        val p = posture.feed(e.values[0], e.values[1], e.values[2], now)
        StandByState.lastPosture = p
        val isLand = p == PostureDetector.Posture.LANDSCAPE
        if (policy.suppressed && (p == PostureDetector.Posture.PORTRAIT || p == PostureDetector.Posture.FLAT)) {
            log("picked up ($p): off-for-this-charge ends")
            policy.onPickedUp()
        }
        if (isLand) {
            leftLandscapeAt = -1
            if (!policy.landscape) {
                log("landscape (stable)")
                maybeLaunch(policy.onLandscape(true))
            }
        } else if (policy.landscape) {
            if (leftLandscapeAt < 0) leftLandscapeAt = now
            // A tap or a nudge makes the reading UNKNOWN for a moment; only a
            // definite other posture, or 3s of no landscape, counts as picked up.
            val definite = p == PostureDetector.Posture.PORTRAIT || p == PostureDetector.Posture.FLAT
            if (definite || now - leftLandscapeAt > 3000) {
                log("left landscape -> $p${if (definite) "" else " (wobble: stays closed until the screen goes off, a clear move or a replug)"}")
                policy.onLandscape(false, definite)
                StandByState.requestHide("left landscape -> $p")
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    // --- launching ----------------------------------------------------------

    private fun maybeLaunch(should: Boolean) {
        if (!should) return
        policy.onLaunched()
        if (policy.launchLooping(android.os.SystemClock.elapsedRealtime())) {
            log("opened ${TriggerPolicy.LOOP_LAUNCHES}× in ${TriggerPolicy.LOOP_MS / 60_000} min (something keeps covering it): off until unplugged or picked up")
            policy.onSuppress()
            return
        }
        log("launching Nightstand")
        launch(this)
    }

    private fun startInForeground() {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, SetupActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CH_WATCH)
            .setSmallIcon(R.drawable.ic_stat_nightstand)
            .setContentTitle("Nightstand is watching for the charger")
            .setContentText("Place the phone sideways on a charger, then lock it.")
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ID_WATCH, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(ID_WATCH, n)
        }
    }

    companion object {
        const val TAG = "Nightstand"
        const val CH_WATCH = "watch"
        const val CH_LAUNCH = "launch"
        const val ID_WATCH = 1
        const val ID_LAUNCH = 2
        /** 5 Hz is plenty to see the phone placed or lifted. */
        const val SAMPLE_US = 200_000
        /** Batch up to 1 s in the sensor hub before waking the CPU. */
        const val BATCH_US = 1_000_000
        /** How long power must stay off before an unplug closes Nightstand. */
        const val UNPLUG_GRACE_MS = 12_000L
        /** Car signals must stay gone this long before Nightstand may open again. */
        const val CAR_EXIT_HOLD_MS = 20_000L

        fun log(msg: String) {
            Log.i(TAG, msg)
            StandByState.appendLog(msg)
        }

        fun start(c: Context) {
            c.startForegroundService(Intent(c, WatcherService::class.java))
        }

        fun createChannels(c: Context) {
            val nm = c.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CH_WATCH, "Watcher", NotificationManager.IMPORTANCE_MIN).apply {
                    setShowBadge(false)
                }
            )
            // Must be high importance: full-screen intents on lower-importance
            // channels are downgraded to plain notifications.
            nm.createNotificationChannel(
                NotificationChannel(CH_LAUNCH, "Nightstand launch", NotificationManager.IMPORTANCE_HIGH).apply {
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                }
            )
        }

        /**
         * Two routes, both allowed for a sideloaded app once the user grants them:
         *  1. "Display over other apps" exempts the app from background-activity-
         *     launch restrictions → start the Activity directly.
         *  2. Otherwise a full-screen-intent notification — the alarm-clock
         *     mechanism. The system launches it straight over the lock screen
         *     (or as a heads-up if the phone happens to be unlocked).
         * Both are sent: if (1) works the Activity cancels (2) as soon as it's up.
         */
        fun launch(c: Context) {
            val intent = Intent(c, NightstandActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
            if (Settings.canDrawOverlays(c)) {
                try {
                    c.startActivity(intent)
                } catch (t: Throwable) {
                    log("direct start failed: $t")
                }
            }
            val nm = c.getSystemService(NotificationManager::class.java)
            val fsiAllowed = Build.VERSION.SDK_INT < 34 || nm.canUseFullScreenIntent()
            val pi = PendingIntent.getActivity(
                c, 1, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val n = Notification.Builder(c, CH_LAUNCH)
                .setSmallIcon(R.drawable.ic_stat_nightstand)
                .setContentTitle("Nightstand")
                .setContentText("Tap to open")
                .setCategory(Notification.CATEGORY_ALARM)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .apply { if (fsiAllowed) setFullScreenIntent(pi, true) }
                .build()
            nm.notify(ID_LAUNCH, n)
            if (!fsiAllowed) log("full-screen intent not granted; posted plain notification")
        }

        fun cancelLaunchNotification(c: Context) {
            c.getSystemService(NotificationManager::class.java).cancel(ID_LAUNCH)
        }
    }
}
