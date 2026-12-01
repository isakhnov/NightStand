package com.nightstand

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.nightstand.clock.faces.FacePacks
import com.nightstand.clock.faces.gallery.FaceGallery
import com.nightstand.ui.FaceGalleryScreen
import com.nightstand.ui.NightstandTheme
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Renders the face gallery (not connected / connected with packs) to app/build/previews/. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-port-xhdpi")
class FaceGalleryPreviewTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val c = ApplicationProvider.getApplicationContext<android.content.Context>()

    @After fun cleanUp() { FacePacks.installed(c).forEach { FacePacks.remove(c, it.id) } }

    private fun shot(name: String, g: FaceGallery) {
        rule.setContent { NightstandTheme { androidx.compose.material3.Surface { FaceGalleryScreen({}, g) } } }
        repeat(6) { rule.waitForIdle(); Thread.sleep(150); rule.mainClock.advanceTimeBy(300) }
        val v = rule.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b))
        File("build/previews").mkdirs()
        File("build/previews/face-gallery-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun notConnected() = shot("connect", FaceGallery(c, FaceGalleryTest.FakeHttp(), FaceGalleryTest.MemTokens(null)))

    @Test fun connected() {
        val t = FaceGalleryTest()
        val zip = t.javaClass.getDeclaredMethod("packZip", String::class.java).apply { isAccessible = true }.invoke(t, "w1") as ByteArray
        val http = t.javaClass.getDeclaredMethod("github", ByteArray::class.java, Int::class.java, String::class.java)
            .apply { isAccessible = true }.invoke(t, zip, 1, FaceGallery.sha256(zip)) as FaceGalleryTest.FakeHttp
        val g = FaceGallery(c, http, FaceGalleryTest.MemTokens("ghu_x"))
        g.install(g.refresh().single())
        shot("connected", g)
    }
}
