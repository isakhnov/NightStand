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

    fun inCarMode(c: Context): Boolean =
        c.getSystemService(UiModeManager::class.java)?.currentModeType == Configuration.UI_MODE_TYPE_CAR

    fun hasBtPermission(c: Context) = Build.VERSION.SDK_INT < 31 ||
        c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    /** Null when Nightstand may start; otherwise why not (for the log and Settings). */
    fun reason(c: Context): String? {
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

    /** Fill [connected] from the hands-free and audio profiles (cars use both) — at start and when settings change. */
    fun seedConnected(c: Context) {
        if (!hasBtPermission(c)) return
        val adapter = c.getSystemService(BluetoothManager::class.java)?.adapter ?: return
        for (profile in intArrayOf(BluetoothProfile.HEADSET, BluetoothProfile.A2DP)) {
            runCatching {
                adapter.getProfileProxy(c, object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(p: Int, proxy: BluetoothProfile) {
                        runCatching {
                            val now = proxy.connectedDevices.map { it.address }
                            if (connected.addAll(now)) changed()
                        }
                        adapter.closeProfileProxy(p, proxy)
                    }
                    override fun onServiceDisconnected(p: Int) {}
                }, profile)
            }
        }
    }

    /** Paired devices for the chooser, cars first. */
    fun paired(c: Context): List<Paired> {
        if (!hasBtPermission(c)) return emptyList()
        val adapter: BluetoothAdapter = c.getSystemService(BluetoothManager::class.java)?.adapter ?: return emptyList()
        return runCatching {
            adapter.bondedDevices.map { d -> Paired(d.address, d.name ?: d.address, isCar(d)) }
                .sortedWith(compareBy({ !it.looksLikeCar }, { it.name.lowercase() }))
        }.getOrDefault(emptyList())
    }

    private fun isCar(d: BluetoothDevice): Boolean {
        val cls = runCatching { d.bluetoothClass?.deviceClass }.getOrNull() ?: return false
        return cls == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO || cls == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE
    }

    private fun nameOf(c: Context, address: String): String? =
        paired(c).firstOrNull { it.address == address }?.name
}
