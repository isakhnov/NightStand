package com.nightstand

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowActivityManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TelemetryTest {
    private val c = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun settle() = Thread.sleep(300) // writes are on a background thread

    @Test fun logLinesPersistToFile_newestFirst() {
        Telemetry.init(c)
        WatcherService.log("first")
        WatcherService.log("second")
        settle()
        val t = Telemetry.text()
        assertTrue(t, t.indexOf("second") in 0 until t.indexOf("first"))
        assertTrue(t, "process start" in t)
    }

    @Test fun previousExitReasonIsRecordedOnce() {
        val am = c.getSystemService(ActivityManager::class.java)
        shadowOf(am).addApplicationExitInfo(
            ShadowActivityManager.ApplicationExitInfoBuilder.newBuilder()
                .setReason(ApplicationExitInfo.REASON_LOW_MEMORY).setTimestamp(System.currentTimeMillis() - 60_000)
                .setDescription("lmkd").setPss(400L shl 10).build())
        Telemetry.init(c); settle()
        val t = Telemetry.text()
        assertTrue(t, "LOW_MEMORY" in t && "lmkd" in t && "pss=400MB" in t)
        Telemetry.clear(); settle()
        Telemetry.init(c); settle()
        assertTrue("not repeated", "LOW_MEMORY" !in Telemetry.text())
    }

    @Test fun hideReasonIsLogged() {
        Telemetry.init(c)
        StandByState.requestHide("charger unplugged"); settle()
        assertTrue("hide requested: charger unplugged" in Telemetry.text())
    }
}
