package com.nightstand

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager

/**
 * Diagnostic logging (Setup → Advanced → Diagnostic logging): when on, every decision writes one
 * line to the telemetry file with the whole picture observed at that moment — trigger state, power,
 * screen, posture, all car signals and settings. Share it from Debug → Share telemetry.
 * Bluetooth addresses are shortened to their last two bytes.
 */
object Diag {
    @Volatile private var on = false
    @Volatile private var app: Context? = null
    /** Set by the watcher: its live trigger state. */
    @Volatile var policyState: (() -> String)? = null

    fun init(c: Context) { app = c.applicationContext; on = Prefs.diagnostics(c) }
    fun setEnabled(c: Context, v: Boolean) {
        on = v; app = c.applicationContext
        Telemetry.write(if (v) "◆ diagnostic logging ON ${env(c)}" else "◆ diagnostic logging off")
    }
    val enabled get() = on

    /** One event with the full environment. */
    fun event(what: String) {
        if (!on) return
        val c = app ?: return
        Telemetry.write("◆ $what | ${env(c)}")
    }

    /** An ordinary log line, with the environment appended when diagnostics are on. */
    fun withEnv(msg: String): String { val c = app; return if (on && c != null) "$msg | ${env(c)}" else msg }

    /** A lightweight line (touches, timers) without the environment. */
    fun note(what: String) { if (on) Telemetry.write("· $what") }

    fun short(address: String?) = address?.takeLast(5) ?: "?"

    fun env(c: Context): String = runCatching {
        val b = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val plugged = when (b?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) {
            0 -> "none"; BatteryManager.BATTERY_PLUGGED_AC -> "AC"; BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "wireless"; else -> "other"
        }
        val level = b?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val status = when (b?.getIntExtra(BatteryManager.EXTRA_STATUS, 0)) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "charging"; BatteryManager.BATTERY_STATUS_FULL -> "full"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "not-charging"; BatteryManager.BATTERY_STATUS_DISCHARGING -> "discharging"
            else -> "?"
        }
        val interactive = c.getSystemService(PowerManager::class.java).isInteractive
        val locked = c.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val ui = c.getSystemService(android.app.UiModeManager::class.java)?.currentModeType
        val chosen = Prefs.carDevices(c).joinToString(",") { short(it) }
        val conn = CarDetector.connectedNow().joinToString(",") { short(it) }
        "policy[${policyState?.invoke() ?: "no watcher"}] " +
            "power[$plugged $level% $status] screen[${if (interactive) "on" else "off"} ${if (locked) "locked" else "unlocked"}] " +
            "posture[${StandByState.lastPosture}] " +
            "car[aaLib=${CarDetector.androidAuto} aaNotif=${CarDetector.aaNotification} uiMode=$ui " +
            "bt=${if (CarDetector.hasBtPermission(c)) "ok" else "no-permission"} connected={$conn} chosen={$chosen} " +
            "skipCarMode=${Prefs.skipCarMode(c)} skipCarBt=${Prefs.skipCarBluetooth(c)} reason=${CarDetector.reason(c)}]"
    }.getOrElse { "env error: $it" }
}
