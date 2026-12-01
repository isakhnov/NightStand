package com.nightstand

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.nightstand.clock.faces.ClockFaces
import com.nightstand.clock.faces.FaceFrame
import com.nightstand.clock.faces.FacePacks
import com.nightstand.clock.faces.PhotoFace
import com.nightstand.pages.DisplayData
import com.nightstand.pages.PageContainer
import com.nightstand.pages.PageRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Calendar
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w915dp-h412dp-land-xhdpi")
class FacePackTest {
    private val c = ApplicationProvider.getApplicationContext<android.content.Context>()

    @After fun cleanUp() {
        FacePacks.installed(c).forEach { FacePacks.remove(c, it.id) }
        Prefs.setClockFace(c, "standard")
    }

    private fun png(w: Int, h: Int, draw: (Canvas) -> Unit): ByteArray {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); draw(Canvas(b))
        return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private fun hand(len: Int) = png(10, len) { it.drawColor(Color.LTGRAY) }

    private val json = """{"format":1,"id":"test_face","title":"Test photo","subtitle":"t",
      "dialFile":"dial.png","dialRadiusPx":100,"windowMask":"mask.png","windowMaskScale":1,
      "subdials":{"date":[-0.39,0],"counter":[0.39,0]},"subR":0.245,
      "moon":{"file":"moon.png","radiusPx":10,"radiusR":0.09,"y":0.279,"travelR":0.66},
      "hands":{"hour":{"file":"h.png","pivotX":5,"pivotY":60,"lengthPx":60,"lengthR":0.44},
               "minute":{"file":"m.png","pivotX":5,"pivotY":90,"lengthPx":90,"lengthR":0.69},
               "chrono":{"file":"m.png","pivotX":5,"pivotY":90,"lengthPx":90,"lengthR":0.79},
               "date":{"file":"s.png","pivotX":5,"pivotY":20,"lengthPx":20,"lengthR":0.19},
               "seconds":{"file":"s.png","pivotX":5,"pivotY":20,"lengthPx":20,"lengthR":0.15},
               "ctr_hour":{"file":"s.png","pivotX":5,"pivotY":20,"lengthPx":20,"lengthR":0.13},
               "ctr_min":{"file":"s.png","pivotX":5,"pivotY":20,"lengthPx":20,"lengthR":0.21}},
      "capCenter":{"file":"cap.png","radiusPx":5,"radiusR":0.05},"capSub":{"file":"cap.png","radiusPx":5,"radiusR":0.02},
      "chronoTail":{"lengthR":0.17,"widthR":0.024},"dateDeg0":9.0,"markRing":0.815}"""

    private fun zip(entries: Map<String, ByteArray>): Uri {
        val f = File(c.cacheDir, "pack-${entries.hashCode()}.zip")
        ZipOutputStream(f.outputStream()).use { z -> entries.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
        return Uri.fromFile(f)
    }

    private fun goodPack() = mapOf(
        "face.json" to json.toByteArray(),
        "dial.png" to png(208, 208) { it.drawCircle(104f, 104f, 100f, Paint().apply { color = 0xFF202124.toInt() }) },
        "mask.png" to png(208, 208) { it.drawColor(Color.BLACK); it.drawCircle(104f, 132f, 20f, Paint().apply { color = Color.WHITE }) },
        "moon.png" to png(22, 22) { it.drawCircle(11f, 11f, 10f, Paint().apply { color = Color.GRAY }) },
        "h.png" to hand(60), "m.png" to hand(90), "s.png" to hand(20),
        "cap.png" to png(10, 10) { it.drawCircle(5f, 5f, 5f, Paint().apply { color = Color.WHITE }) },
    )

    @Test fun importListSelectAndRender() {
        val id = FacePacks.import(c, zip(goodPack()))
        assertEquals("pack:test_face", id)
        assertTrue(ClockFaces.all(c).any { it.id == id })
        Prefs.setClockFace(c, id)
        assertTrue(ClockFaces.current(c) is PhotoFace)
        // draws day and night without trouble, and inside a real page
        val b = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)
        val t = Calendar.getInstance()
        ClockFaces.current(c).draw(Canvas(b), FaceFrame(200f, 200f, 190f, t, Palette.DAY, true, true, 2f), null)
        ClockFaces.current(c).draw(Canvas(b), FaceFrame(200f, 200f, 190f, t, Palette.night(), true, true, 2f), null)
        Prefs.setClockStyle(c, Prefs.ClockStyle.ANALOG)
        val dm = c.resources.displayMetrics
        val box = PageContainer(c)
        box.setPages(listOf(PageRegistry.all.first { it.id == "clock_weather" }.create(c, DisplayData())), null)
        box.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY))
        box.layout(0, 0, dm.widthPixels, dm.heightPixels)
        box.draw(Canvas(Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888)))
        // remove: back to the built-ins
        FacePacks.remove(c, id)
        assertTrue(ClockFaces.all(c).none { it.id == id })
        assertEquals("standard", ClockFaces.byId(c, id).id)
    }

    @Test fun rejectsPathsAndBrokenPacks() {
        for (bad in listOf(
            goodPack() + ("../evil.png" to byteArrayOf(1)),
            goodPack() + ("notes.txt" to byteArrayOf(1)),
            goodPack() - "moon.png",
            mapOf("dial.png" to byteArrayOf(1)),
        )) {
            try { FacePacks.import(c, zip(bad)); fail("should reject ${bad.keys}") } catch (_: Exception) {}
        }
        assertTrue(FacePacks.installed(c).isEmpty())
        assertTrue(File(c.filesDir, "evil.png").exists().not() && File(c.filesDir, "faces/../evil.png").exists().not())
    }

    /** Local only: renders the owner's private pack if NIGHTSTAND_FACEPACK points at it (never in the repo). */
    @Test fun renderPrivatePackIfPresent() {
        val dir = System.getenv("NIGHTSTAND_FACEPACK")?.let(::File)?.takeIf { File(it, "face.json").exists() } ?: return
        val entries = dir.listFiles()!!.filter { it.extension == "png" || it.name == "face.json" }.associate { it.name to it.readBytes() }
        val id = FacePacks.import(c, zip(entries))
        Prefs.setClockFace(c, id)
        val t = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 1, 10, 9, 30); set(Calendar.MILLISECOND, 500) }
        val size = 1300
        val day = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { b ->
            Canvas(b).apply { drawColor(Color.BLACK) }
            ClockFaces.current(c).draw(Canvas(b), FaceFrame(size / 2f, size / 2f, size / 2f - 10, t, Palette.DAY, true, true, 2f), null)
        }
        val night = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { b ->
            Canvas(b).apply { drawColor(Color.BLACK) }
            ClockFaces.current(c).draw(Canvas(b), FaceFrame(size / 2f, size / 2f, size / 2f - 10, t, Palette.night(), true, true, 2f), null)
        }
        File("build/previews").mkdirs()
        File("build/previews/private-photo-face-day.png").outputStream().use { day.compress(Bitmap.CompressFormat.PNG, 100, it) }
        File("build/previews/private-photo-face-night.png").outputStream().use { night.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
