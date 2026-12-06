package com.nightstand

import android.app.UiModeManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [34])
class CarDetectorTest {
    private val c: Context = ApplicationProvider.getApplicationContext()
    private val ui get() = c.getSystemService(UiModeManager::class.java)

    @After fun tidy() {
        ui.disableCarMode(0); CarDetector.androidAuto = false
        CarDetector.setConnected("AA:BB", false); CarDetector.setConnected("CC:DD", false)
        CarDetector.onChange = null
    }

    @Test fun carMode_blocksByDefault_unlessTurnedOff() {
        assertNull(CarDetector.reason(c))
        ui.enableCarMode(0)
        assertEquals("car mode is on", CarDetector.reason(c))
        Prefs.setSkipCarMode(c, false)
        assertNull("option off: car mode doesn't matter", CarDetector.reason(c))
    }

    @Test fun carBluetooth_onlyTheChosenCar_onlyWhenTheOptionIsOn() {
        var changes = 0
        CarDetector.onChange = { changes++ }
        Prefs.setCarDevices(c, setOf("AA:BB"))
        CarDetector.setConnected("AA:BB", true)
        assertNull("option off by default", CarDetector.reason(c))
        Prefs.setSkipCarBluetooth(c, true)
        assertTrue(CarDetector.reason(c)!!.startsWith("connected to"))
        CarDetector.setConnected("AA:BB", false)
        CarDetector.setConnected("CC:DD", true)
        assertNull("headphones aren't the car", CarDetector.reason(c))
        assertTrue("the watcher hears about each change", changes >= 4)
    }

    @Test fun androidAuto_countsAsCarMode() {
        CarDetector.androidAuto = true
        assertEquals("Android Auto is on", CarDetector.reason(c))
        Prefs.setSkipCarMode(c, false)
        assertNull(CarDetector.reason(c))
    }

    @Test fun staleCarConnection_isClearedWhenAndroidSaysOtherwise() {
        Prefs.setSkipCarBluetooth(c, true); Prefs.setCarDevices(c, setOf("AA:BB"))
        CarDetector.setConnected("AA:BB", true)
        assertTrue(CarDetector.reason(c) != null)
        CarDetector.clearConnected()                     // Bluetooth off / Android reports nothing connected
        assertNull("the car is gone, not stuck", CarDetector.reason(c))
        assertTrue(CarDetector.connectedNow().isEmpty())
    }
}
