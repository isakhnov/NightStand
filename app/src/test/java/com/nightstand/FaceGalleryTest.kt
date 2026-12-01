package com.nightstand

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import com.nightstand.clock.faces.FacePacks
import com.nightstand.clock.faces.gallery.DeviceFlow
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

    /** A fake GitHub: routes by URL prefix; records requests. */
    class FakeHttp : Http {
        val routes = LinkedHashMap<String, () -> Http.Response>()
        val seen = mutableListOf<Pair<String, Map<String, String>>>()
        fun on(url: String, code: Int = 200, body: () -> ByteArray) { routes[url] = { Http.Response(code, body()) } }
        override fun request(method: String, url: String, headers: Map<String, String>, form: Map<String, String>?): Http.Response {
            seen += url to headers
            return routes.entries.firstOrNull { url.startsWith(it.key) }?.value?.invoke() ?: Http.Response(404, "{}".toByteArray())
        }
    }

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

    private val api = "https://api.github.com"

    private fun github(zip: ByteArray, version: Int = 1, sha: String = FaceGallery.sha256(zip)) = FakeHttp().apply {
        on("$api/user/installations?") { """{"installations":[{"id":7}]}""".toByteArray() }
        on("$api/user/installations/7/repositories") { """{"repositories":[{"full_name":"me/faces"},{"full_name":"me/other"}]}""".toByteArray() }
        on("$api/repos/me/faces/contents/catalog.json") { """{"kind":"nightstand-facepacks","format":1,"packs":[
            {"id":"w1","title":"Watch one","subtitle":"s","version":$version,"zip":"facepacks/w1-facepack.zip","bytes":${zip.size},"sha256":"$sha","preview":"facepacks/w1/preview.png"},
            {"id":"bad","title":"Bad","version":1,"zip":"../../etc/x.zip","bytes":1,"sha256":"x"}]}""".toByteArray() }
        on("$api/repos/me/faces/contents/facepacks/w1-facepack.zip") { zip }
        on("$api/repos/me/faces/contents/facepacks/w1/preview.png") { png(8, 8) { it.drawColor(Color.RED) } }
    }

    @Test fun deviceFlow_pendingSlowDownToken_andFailures() {
        val h = FakeHttp()
        h.on("https://github.com/login/device/code") { """{"device_code":"D","user_code":"ABCD-1234","verification_uri":"https://github.com/login/device","interval":5,"expires_in":900}""".toByteArray() }
        val replies = ArrayDeque(listOf("""{"error":"authorization_pending"}""", """{"error":"slow_down","interval":10}""", """{"access_token":"ghu_x","token_type":"bearer"}"""))
        h.routes["https://github.com/login/oauth/access_token"] = { Http.Response(200, replies.removeFirst().toByteArray()) }
        val f = DeviceFlow(h, "Iv1.test")
        val code = f.start()
        assertEquals("ABCD-1234", code.userCode)
        assertEquals(DeviceFlow.Poll.Pending, f.poll(code))
        assertEquals(DeviceFlow.Poll.SlowDown(10), f.poll(code))
        assertEquals(DeviceFlow.Poll.Token("ghu_x"), f.poll(code))
        h.routes["https://github.com/login/oauth/access_token"] = { Http.Response(200, """{"error":"expired_token"}""".toByteArray()) }
        assertTrue(f.poll(code) is DeviceFlow.Poll.Failed)
        h.routes["https://github.com/login/oauth/access_token"] = { Http.Response(200, """{"error":"access_denied"}""".toByteArray()) }
        assertTrue(f.poll(code) is DeviceFlow.Poll.Failed)
    }

    @Test fun discoverInstallUpdateRemove() {
        val zip = packZip("w1")
        var http = github(zip)
        val tokens = MemTokens("ghu_x")
        var g = FaceGallery(c, http, tokens)
        assertEquals(listOf("me/faces", "me/other"), g.repositories())
        val entries = g.refresh()
        assertEquals("only the valid pack, from the repo that has a catalog", listOf("w1"), entries.map { it.id })
        assertTrue(http.seen.all { it.second["Authorization"] == "Bearer ghu_x" })
        assertEquals(FaceGallery.Status.NEW, g.status(entries[0]))
        assertEquals(1, g.newCount())
        assertTrue(g.preview(entries[0])!!.isNotEmpty())
        val faceId = g.install(entries[0])
        assertEquals("pack:w1", faceId)
        assertEquals(FaceGallery.Status.INSTALLED, g.status(entries[0]))
        assertEquals(0, g.newCount())
        assertEquals("me/faces", g.installed().single().repo)
        // the repo publishes v2 → Update
        http = github(zip, version = 2); g = FaceGallery(c, http, tokens)
        val v2 = g.refresh().single()
        assertEquals(FaceGallery.Status.UPDATE, g.status(v2))
        g.install(v2)
        assertEquals(FaceGallery.Status.INSTALLED, g.status(v2))
        // remove → New again, and gone from the phone
        g.remove(faceId)
        assertEquals(FaceGallery.Status.NEW, g.status(v2))
        assertTrue(FacePacks.installed(c).isEmpty())
    }

    @Test fun rejectsCorruptDownload_and401Disconnects() {
        val zip = packZip("w1")
        val tokens = MemTokens("ghu_x")
        val g = FaceGallery(c, github(zip, sha = "0".repeat(64)), tokens)
        val e = g.refresh().single()
        try { g.install(e); fail("checksum mismatch must not install") } catch (_: IllegalStateException) {}
        assertTrue(FacePacks.installed(c).isEmpty())
        val expired = FakeHttp().apply { on("$api/user/installations?", 401) { "{}".toByteArray() } }
        val g2 = FaceGallery(c, expired, tokens)
        try { g2.refresh(); fail() } catch (_: IllegalStateException) {}
        assertNull(tokens.token); assertFalse(g2.connected)
    }

    @Test fun catalogParsing() {
        val list = FaceGallery.parseCatalog("me/r", """{"kind":"nightstand-facepacks","packs":[{"id":"a","zip":"x/a.zip","bytes":3,"sha256":"s"}]}""")
        assertEquals("a", list.single().title)
        try { FaceGallery.parseCatalog("me/r", """{"kind":"something-else"}"""); fail() } catch (_: IllegalArgumentException) {}
    }
}
