package com.nightstand

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import com.nightstand.clock.faces.FacePacks
import com.nightstand.clock.faces.gallery.FaceGallery
import com.nightstand.clock.faces.gallery.Http
import com.nightstand.clock.faces.gallery.TokenStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FaceGalleryTest {
    private val c = ApplicationProvider.getApplicationContext<android.content.Context>()

    class MemTokens(override var token: String? = null) : TokenStore

    @After fun cleanUp() { FacePacks.installed(c).forEach { FacePacks.remove(c, it.id) } }

    private fun png(w: Int, h: Int, draw: (Canvas) -> Unit) = ByteArrayOutputStream().also {
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { draw(Canvas(this)) }.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

    private fun packZip(id: String): ByteArray {
        val hand = png(10, 40) { it.drawColor(Color.LTGRAY) }
        val json = """{"format":1,"id":"$id","title":"T $id","dialFile":"dial.png","dialRadiusPx":50,"windowMask":"mask.png","windowMaskScale":1,
          "subdials":{"date":[-0.39,0],"counter":[0.39,0]},"subR":0.245,"moon":{"file":"moon.png","radiusPx":5,"radiusR":0.09,"y":0.279,"travelR":0.66},
          "hands":{"hour":{"file":"h.png","pivotX":5,"pivotY":40,"lengthPx":40,"lengthR":0.44},"minute":{"file":"h.png","pivotX":5,"pivotY":40,"lengthPx":40,"lengthR":0.69}},
          "capCenter":{"file":"cap.png","radiusPx":3,"radiusR":0.05},"capSub":{"file":"cap.png","radiusPx":3,"radiusR":0.02}}"""
        val files = mapOf("face.json" to json.toByteArray(),
            "dial.png" to png(108, 108) { it.drawCircle(54f, 54f, 50f, Paint().apply { color = Color.DKGRAY }) },
            "mask.png" to png(108, 108) { it.drawColor(Color.BLACK) },
            "moon.png" to png(12, 12) { it.drawColor(Color.GRAY) }, "h.png" to hand,
            "cap.png" to png(6, 6) { it.drawColor(Color.WHITE) })
        return ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> files.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } } }.toByteArray()
    }

    private val base = "https://raw.example.com/me/faces/main"
    private val catalogUrl = "$base/catalog.json"

    /** A catalog host; [private] answers 404 unless the token is sent (like raw.githubusercontent.com). */
    private fun host(zip: ByteArray, version: Int = 1, sha: String = FaceGallery.sha256(zip), private: Boolean = false) = object : Http {
        val seen = mutableListOf<Pair<String, Map<String, String>>>()
        override fun request(method: String, url: String, headers: Map<String, String>, form: Map<String, String>?): Http.Response {
            seen += url to headers
            if (private && headers["Authorization"] != "token tok") return Http.Response(404, "404: Not Found".toByteArray())
            return when (url) {
                catalogUrl -> Http.Response(200, """{"kind":"nightstand-facepacks","format":1,"packs":[
                    {"id":"w1","title":"Watch one","subtitle":"s","version":$version,"zip":"facepacks/w1-facepack.zip","bytes":${zip.size},"sha256":"$sha","preview":"facepacks/w1/preview.png"},
                    {"id":"bad","title":"Bad","version":1,"zip":"../../etc/x.zip","bytes":1,"sha256":"x"}]}""".toByteArray())
                "$base/facepacks/w1-facepack.zip" -> Http.Response(200, zip)
                "$base/facepacks/w1/preview.png" -> Http.Response(200, png(8, 8) { it.drawColor(Color.RED) })
                else -> Http.Response(404, ByteArray(0))
            }
        }
    }

    @Test fun publicCatalog_installUpdateRemove() {
        val zip = packZip("w1")
        val tokens = MemTokens()
        var g = FaceGallery(c, host(zip), tokens, catalogUrl)
        val entries = g.refresh()
        assertEquals("only the valid pack", listOf("w1"), entries.map { it.id })
        assertEquals("$base/facepacks/w1-facepack.zip", entries[0].zipUrl)
        assertEquals(FaceGallery.Status.NEW, g.status(entries[0])); assertEquals(1, g.newCount())
        assertTrue(g.preview(entries[0])!!.isNotEmpty())
        val faceId = g.install(entries[0])
        assertEquals("pack:w1", faceId)
        assertEquals(FaceGallery.Status.INSTALLED, g.status(entries[0])); assertEquals(0, g.newCount())
        g = FaceGallery(c, host(zip, version = 2), tokens, catalogUrl)
        val v2 = g.refresh().single()
        assertEquals(FaceGallery.Status.UPDATE, g.status(v2))
        g.install(v2); assertEquals(FaceGallery.Status.INSTALLED, g.status(v2))
        g.remove(faceId)
        assertEquals(FaceGallery.Status.NEW, g.status(v2)); assertTrue(FacePacks.installed(c).isEmpty())
    }

    @Test fun privateCatalog_needsTokenOnce() {
        val zip = packZip("w1")
        val tokens = MemTokens()
        val h = host(zip, private = true)
        val g = FaceGallery(c, h, tokens, catalogUrl)
        try { g.refresh(); fail("a private catalog must ask for a token") } catch (_: FaceGallery.NeedsToken) {}
        g.setToken("  tok \n")
        assertTrue(g.hasToken)
        g.install(g.refresh().single())
        assertTrue(h.seen.takeLast(2).all { it.second["Authorization"] == "token tok" })
        assertEquals(1, FacePacks.installed(c).size)
    }

    @Test fun rejectsCorruptDownload() {
        val zip = packZip("w1")
        val g = FaceGallery(c, host(zip, sha = "0".repeat(64)), MemTokens(), catalogUrl)
        try { g.install(g.refresh().single()); fail("checksum mismatch must not install") } catch (_: IllegalStateException) {}
        assertTrue(FacePacks.installed(c).isEmpty())
    }

    @Test fun catalogParsing() {
        val list = FaceGallery.parseCatalog("https://h/x/catalog.json", """{"kind":"nightstand-facepacks","packs":[
            {"id":"a","zip":"p/a.zip","bytes":3,"sha256":"s"},{"id":"b","url":"https://cdn/b.zip","bytes":3,"sha256":"s"}]}""")
        assertEquals("a", list[0].title)
        assertEquals("https://h/x/p/a.zip", list[0].zipUrl)
        assertEquals("absolute links work too", "https://cdn/b.zip", list[1].zipUrl)
        try { FaceGallery.parseCatalog("https://h/c.json", """{"kind":"something-else"}"""); fail() } catch (_: IllegalArgumentException) {}
    }
}
