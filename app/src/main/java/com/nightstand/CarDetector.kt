package com.nightstand

import android.Manifest
import android.app.UiModeManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build

/**
 * "Is the phone in the car?" — so charging in a car mount doesn't open Nightstand.
 * Two signals, each an option in Settings → Home → In the car:
 *  - car mode: Android Auto (or the phone's car mode) is on. No permission.
 *  - car Bluetooth: one of the devices the user marked as their car is connected.
 *    Needs the "Nearby devices" permission (BLUETOOTH_CONNECT).
 */
@android.annotation.SuppressLint("MissingPermission") // every Bluetooth call is behind hasBtPermission() and runCatching
object CarDetector {
    data class Paired(val address: String, val name: String, val looksLikeCar: Boolean)

    /** Addresses of Bluetooth devices connected right now (kept by the watcher). */
    private val connected = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /** The watcher re-checks when something here changes (a setting, a connection). */
    @Volatile var onChange: (() -> Unit)? = null
    fun changed() = onChange?.invoke()

    /** Android Auto session (wired or wireless projection), from androidx.car.app CarConnection — set by the watcher. */
    @Volatile var androidAuto = false
    /** Android Auto's own "running" notification is showing (from the notification listener). */
    @Volatile var aaNotification = false
        private set
    const val AA_PACKAGE = "com.google.android.projection.gearhead"
    fun reportAaNotification(v: Boolean) { if (v != aaNotification) { aaNotification = v; Diag.event("Android Auto notification ${if (v) "shown" else "gone"}"); changed() } }

    fun inCarMode(c: Context): Boolean = androidAuto || aaNotification ||
        c.getSystemService(UiModeManager::class.java)?.currentModeType == Configuration.UI_MODE_TYPE_CAR

    fun hasBtPermission(c: Context) = Build.VERSION.SDK_INT < 31 ||
        c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** Null when Nightstand may start; otherwise why not (for the log and Settings). */
    fun reason(c: Context): String? {
        if (Prefs.skipCarMode(c) && (androidAuto || aaNotification)) return "Android Auto is on"
        if (Prefs.skipCarMode(c) && inCarMode(c)) return "car mode is on"
        if (Prefs.skipCarBluetooth(c)) {
            val cars = Prefs.carDevices(c)
            val hit = synchronized(connected) { connected.firstOrNull { it in cars } }
            if (hit != null) return "connected to ${nameOf(c, hit) ?: "your car"}"
        }
        return null
    }

    fun setConnected(address: String, on: Boolean) {
        if (if (on) connected.add(address) else connected.remove(address)) changed()
    }

    fun clearConnected() { if (synchronized(connected) { val had = connected.isNotEmpty(); connected.clear(); had }) changed() }

    /**
     * Ask Android which devices are connected right now (hands-free + audio — a car uses both) and
     * REPLACE what we hold: a missed disconnect broadcast must not leave the car "connected" forever.
     * Called at start, on charger connect, screen off, settings changes and when Settings opens.
     */
    fun seedConnected(c: Context) {
        if (!hasBtPermission(c)) return
        val adapter = c.getSystemService(BluetoothManager::class.java)?.adapter ?: return
        if (!adapter.isEnabled) { clearConnected(); return }
        val profiles = intArrayOf(BluetoothProfile.HEADSET, BluetoothProfile.A2DP)
        val found = java.util.Collections.synchronizedSet(mutableSetOf<String>())
        val pending = java.util.concurrent.atomic.AtomicInteger(profiles.size)
        fun done() {
            if (pending.decrementAndGet() > 0) return
            val changedNow = synchronized(connected) {
                if (connected == found) false else { connected.clear(); connected.addAll(found); true }
            }
            Diag.note("bluetooth re-check: connected={${found.joinToString(",") { Diag.short(it) }}}${if (changedNow) " (changed)" else ""}")
            if (changedNow) changed()
        }
        for (profile in profiles) {
            val ok = runCatching {
                adapter.getProfileProxy(c, object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(p: Int, proxy: BluetoothProfile) {
                        runCatching { found.addAll(proxy.connectedDevices.map { it.address }) }
                        runCatching { adapter.closeProfileProxy(p, proxy) }
                        done()
                    }
                    override fun onServiceDisconnected(p: Int) {}
                }, profile)
            }.getOrDefault(false)
            if (!ok) done()
        }
    }

    /** For tests: what we currently believe is connected. */
    internal fun connectedNow(): Set<String> = synchronized(connected) { connected.toSet() }

    /** Paired devices for the chooser, cars first. */
    fun paired(c: Context): List<Paired> {
        if (!hasBtPermission(c)) return emptyList()
        val adapter: BluetoothAdapter = c.getSystemService(BluetoothManager::class.java)?.adapter ?: return emptyList()
        return runCatching {
            adapter.bondedDevices.map { d -> Paired(d.address, d.name ?: d.address, isCar(d)) }
                .sortedWith(compareBy({ !it.looksLikeCar }, { it.name.lowercase() }))
        }.getOrDefault(emptyList())
    }

    /** "name …AB:CD class=1056" for the diagnostic log (name needs the permission; null-safe). */
    fun describe(d: BluetoothDevice?): String = if (d == null) "?" else
        "${runCatching { d.name }.getOrNull()} ${Diag.short(d.address)} class=${runCatching { d.bluetoothClass?.deviceClass }.getOrNull()}"

    private fun isCar(d: BluetoothDevice): Boolean {
        val cls = runCatching { d.bluetoothClass?.deviceClass }.getOrNull() ?: return false
        return cls == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO || cls == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE
    }

    private fun nameOf(c: Context, address: String): String? =
        paired(c).firstOrNull { it.address == address }?.name
}
