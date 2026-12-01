package com.nightstand

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.nightstand.clock.faces.ClockFaces
import com.nightstand.clock.faces.FaceCapability
import com.nightstand.clock.faces.FaceStyle
import com.nightstand.clock.faces.FaceFrame
import com.nightstand.clock.faces.FacePacks
import com.nightstand.clock.faces.PhotoFace
import com.nightstand.pages.DisplayData
import com.nightstand.pages.PageContainer
import com.nightstand.pages.PageRegistry
import com.nightstand.weather.Weather
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test fun faceLayout_plainDialUnchanged_wholeWatchKeepsRightPane() {
        val f = com.nightstand.clock.faces.FaceLayout.fit(1f, 1f, 400f, 300f)
        assertEquals(150f, f.r, 0.01f); assertEquals(150f, f.cxFromLeft, 0.01f); assertEquals(300f, f.width, 0.01f)
        val g = com.nightstand.clock.faces.FaceLayout.fit(1.06f, 1.18f, 400f, 380f)
        assertTrue("never wider than the box", g.width <= 400.01f)
        assertEquals(400f / 2.24f, g.r, 0.01f); assertEquals(1.06f * g.r, g.cxFromLeft, 0.01f)
    }

    private fun watchPack(withNight: Boolean) = goodPack() + mapOf(
        "face.json" to json.replace("\"id\":\"test_face\"", "\"id\":\"test_watch\"")
            .replace("\"dialFile\"", "\"watch\":{\"file\":\"watch.png\"," +
                (if (withNight) "\"nightFile\":\"watch_night.png\"," else "") +
                "\"dialCenterPx\":[120,200],\"dialRadiusPx\":100,\"extentLeft\":1.1,\"extentRight\":1.2,\"bleedVertical\":true},\"dialFile\"").toByteArray(),
        "watch.png" to png(250, 400) { it.drawColor(0xFF9EA4AB.toInt()) },
        "watch_night.png" to png(250, 400) { it.drawColor(0x40FFFFFF) },
    )

    @Test fun wholeWatchPack_rendersInBothClockPages_dayAndNight() {
        for (night in listOf(false, true)) {
            val id = FacePacks.import(c, zip(watchPack(withNight = true)))
            Prefs.setClockFace(c, id); Prefs.setClockStyle(c, Prefs.ClockStyle.ANALOG)
            val face = ClockFaces.current(c)
            assertEquals(1.1f, face.extentLeft, 1e-4f); assertEquals(1.2f, face.extentRight, 1e-4f); assertTrue(face.bleedsVertically)
            val dm = c.resources.displayMetrics
            for (pageId in listOf("clock_weather", "clock_agenda")) {
                val box = PageContainer(c)
                box.setPages(listOf(PageRegistry.all.first { it.id == pageId }.create(c, DisplayData())), null)
                box.palette = if (night) Palette.night() else Palette.DAY
                box.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY))
                box.layout(0, 0, dm.widthPixels, dm.heightPixels)
                box.draw(Canvas(Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888)))
            }
            FacePacks.remove(c, id)
        }
        // a pack without the optional night silhouette still loads
        val id = FacePacks.import(c, zip(watchPack(withNight = false)))
        assertTrue(ClockFaces.byId(c, id) is PhotoFace)
    }

    private fun multiStylePack(extra: String) = watchPack(withNight = true).let { p ->
        p + ("face.json" to String(p.getValue("face.json")).replace("\"format\":1,", "\"format\":1,$extra").toByteArray())
    }

    @Test fun multiStylePack_offersStylesAndCapabilities() {
        val id = FacePacks.import(c, zip(multiStylePack("\"styles\":[\"face\",\"watch\",\"twilight\"],\"capabilities\":[\"chronograph\",\"moonphase\",\"date\",\"bogus\"],")))
        val face = ClockFaces.byId(c, id)
        assertEquals(setOf(FaceStyle.FACE, FaceStyle.WATCH, FaceStyle.TWILIGHT), face.styles)
        assertEquals(setOf(FaceCapability.CHRONOGRAPH, FaceCapability.MOONPHASE, FaceCapability.DATE), face.capabilities)
        // FACE: the dial only; WATCH/TWILIGHT: the whole watch's extents
        val f = face.styled(FaceStyle.FACE); val w = face.styled(FaceStyle.WATCH); val t = face.styled(FaceStyle.TWILIGHT)
        assertEquals(1f, f.extentLeft, 0f); assertFalse(f.bleedsVertically)
        assertEquals(1.1f, w.extentLeft, 1e-4f); assertEquals(1.2f, w.extentRight, 1e-4f); assertTrue(w.bleedsVertically)
        assertTrue("views share the plugin", w === face.styled(FaceStyle.WATCH) && w.id == face.id && t.capabilities == face.capabilities)
        // the style pref drives ClockFaces.current; default = the first offered (face only)
        Prefs.setClockFace(c, id)
        assertEquals(1f, ClockFaces.current(c).extentLeft, 0f)
        Prefs.setFaceStyle(c, id, FaceStyle.WATCH)
        assertEquals(1.1f, ClockFaces.current(c).extentLeft, 1e-4f)
        // night: twilight shows the faint case outside the dial, watch (lume only) doesn't
        fun nightPixel(st: FaceStyle): Int {
            val b = Bitmap.createBitmap(400, 500, Bitmap.Config.ARGB_8888); Canvas(b).drawColor(Color.BLACK)
            face.styled(st).draw(Canvas(b), FaceFrame(200f, 250f, 100f, Calendar.getInstance(), Palette.night(), true, true, 2f), null)
            return b.getPixel(200, 70)                                  // on the case/bracelet, outside the dial
        }
        // night is the same for every face and style: the Standard night clock (nothing outside the dial)
        assertEquals(Color.BLACK, nightPixel(FaceStyle.WATCH))
        assertEquals(Color.BLACK, nightPixel(FaceStyle.TWILIGHT))
        assertTrue("pages draw the Standard face at night", ClockFaces.forMode(c, night = true) === com.nightstand.clock.faces.StandardFace)
        assertTrue("and the chosen face by day", ClockFaces.forMode(c, night = false).id == face.id)
        // unknown style for this face: itself
        val plain = ClockFaces.byId(c, FacePacks.import(c, zip(goodPack())))
        assertEquals(setOf(FaceStyle.FACE), plain.styles)
        assertTrue(plain.styled(FaceStyle.WATCH) === plain)
    }

    @Test fun capabilities_derivedFromParts_andCantBeOverclaimed() {
        // format-1 pack without lists: implied from its hands/moon
        val id = FacePacks.import(c, zip(goodPack()))
        assertEquals(setOf(FaceCapability.CHRONOGRAPH, FaceCapability.MOONPHASE, FaceCapability.DATE), ClockFaces.byId(c, id).capabilities)
        // no chrono hand: claiming "chronograph" doesn't make it one; no moon block: no moonphase
        val noChrono = String(goodPack().getValue("face.json"))
            .replace("\"id\":\"test_face\"", "\"id\":\"no_chrono\"")
            .replace(Regex("\"chrono\":\\{[^}]*\\},"), "")
            .replace(Regex("\"moon\":\\{[^}]*\\},"), "")
            .replace("\"format\":1,", "\"format\":1,\"capabilities\":[\"chronograph\",\"date\"],")
        val id2 = FacePacks.import(c, zip(goodPack() + ("face.json" to noChrono.toByteArray())))
        val face = ClockFaces.byId(c, id2)
        assertEquals(setOf(FaceCapability.DATE), face.capabilities)
        assertFalse(face.hasChronograph)
        val b = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
        face.draw(Canvas(b), FaceFrame(150f, 150f, 140f, Calendar.getInstance(), Palette.DAY, true, true, 2f), null) // no moon, no chrono: still draws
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

    /** Local only: the private FULL-WATCH pack (NIGHTSTAND_FACEPACK_FULL) in the real pages; never in the repo. */
    @Test fun renderPrivateFullWatchIfPresent() {
        val dir = System.getenv("NIGHTSTAND_FACEPACK_FULL")?.let(::File)?.takeIf { File(it, "face.json").exists() } ?: return
        fun entries(lumeOnly: Boolean) = dir.listFiles()!!.filter { it.extension == "png" || it.name == "face.json" }.associate {
            it.name to (if (lumeOnly && it.name == "face.json")
                org.json.JSONObject(it.readText()).apply { getJSONObject("watch").remove("nightFile") }.toString().toByteArray()
            else it.readBytes())
        }
        Prefs.setClockStyle(c, Prefs.ClockStyle.ANALOG)
        Weather.current = com.nightstand.weather.WeatherNow("Cancún", 77, 61, true, 80, 77, true, System.currentTimeMillis())
        val dm = c.resources.displayMetrics
        File("build/previews").mkdirs()
        fun page(pageId: String, night: Boolean, out: String, data: DisplayData = DisplayData()) {
            val box = PageContainer(c)
            box.setPages(listOf(PageRegistry.all.first { it.id == pageId }.create(c, data)), null)
            box.palette = if (night) Palette.night() else Palette.DAY
            box.battery = BatteryState(78, true, true, 85)
            box.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY))
            box.layout(0, 0, dm.widthPixels, dm.heightPixels)
            val b = Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888)
            box.draw(Canvas(b))
            File("build/previews/$out").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val now = System.currentTimeMillis()
        val agenda = DisplayData().apply {
            events = listOf(Event("Dentist", now + 3_600_000, now + 5_400_000, false, 0xFF4285F4.toInt()))
            notifs = listOf(NotifSummary("com.whatsapp", "WhatsApp", 2, null, null, now))
        }
        var id = FacePacks.import(c, zip(entries(false)))
        Prefs.setClockFace(c, id)
        page("clock_weather", false, "private-fullwatch-weather-day.png")
        page("clock_weather", true, "private-fullwatch-weather-night-silhouette.png")
        page("clock_agenda", false, "private-fullwatch-agenda-day.png", agenda)
        FacePacks.remove(c, id)
        id = FacePacks.import(c, zip(entries(true)))
        Prefs.setClockFace(c, id)
        page("clock_weather", true, "private-fullwatch-weather-night-lume.png")
    }

    @Test fun twilightBlock_drawsTheDuskWatchInRealColours() {
        val watchPng = png(208, 408) { it.drawColor(0xFF8090A0.toInt()) }         // grey day watch
        val duskPng = png(208, 408) { it.drawColor(0xFF203050.toInt()) }          // blue dusk watch
        val j = org.json.JSONObject(json).put("id", "tw_face").put("styles", org.json.JSONArray(listOf("face", "watch", "twilight")))
            .put("watch", org.json.JSONObject().put("file", "w.png").put("dialCenterPx", org.json.JSONArray(listOf(104, 204)))
                .put("dialRadiusPx", 100).put("extentLeft", 1.04).put("extentRight", 1.04).put("bleedVertical", true))
            .put("twilight", org.json.JSONObject().put("watchFile", "tw.png").put("moonDim", 0.3)
                .put("hands", org.json.JSONObject().put("hour", org.json.JSONObject().put("file", "h.png"))))
        val id = FacePacks.import(c, zip(goodPack() + mapOf("face.json" to j.toString().toByteArray(), "w.png" to watchPng, "tw.png" to duskPng)))
        val face = ClockFaces.byId(c, id)
        assertTrue(com.nightstand.clock.faces.FaceStyle.TWILIGHT in face.styles)
        fun pixel(st: com.nightstand.clock.faces.FaceStyle, night: Boolean = true): Int {
            val b = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888)
            face.styled(st).draw(Canvas(b), FaceFrame(200f, 200f, 150f, Calendar.getInstance(),
                if (night) Palette.night() else Palette.DAY, true, true, 2f), null)
            return b.getPixel(200, 30)                                             // the bracelet, above the dial
        }
        fun nightPixel(st: com.nightstand.clock.faces.FaceStyle) = pixel(st)
        val twDay = pixel(com.nightstand.clock.faces.FaceStyle.TWILIGHT, night = false)
        assertTrue("twilight (by day) shows the dusk watch (blue)", Color.blue(twDay) > Color.red(twDay) && Color.blue(twDay) > 40)
        val n = nightPixel(com.nightstand.clock.faces.FaceStyle.TWILIGHT)
        assertTrue("at night every face is the red Standard clock: nothing outside the dial", Color.blue(n) == 0 && Color.green(n) == 0)
        assertTrue("watch by day is the day watch (grey)", Color.red(pixel(com.nightstand.clock.faces.FaceStyle.WATCH, night = false)) > 100)
        assertEquals("watch style stays dark at night", Color.BLACK or 0, nightPixel(com.nightstand.clock.faces.FaceStyle.WATCH) or Color.BLACK)
    }

    /** Local only: the private multi-style plugin zip (NIGHTSTAND_PLUGIN) in all three styles, day and night; never in the repo. */
    @Test fun renderPrivatePluginIfPresent() {
        val zipFile = System.getenv("NIGHTSTAND_PLUGIN")?.let(::File)?.takeIf { it.exists() } ?: return
        val id = FacePacks.import(c, Uri.fromFile(zipFile))
        Prefs.setClockFace(c, id); Prefs.setClockStyle(c, Prefs.ClockStyle.ANALOG)
        Weather.current = com.nightstand.weather.WeatherNow("Cancún", 77, 61, true, 80, 77, true, System.currentTimeMillis())
        val dm = c.resources.displayMetrics
        File("build/previews").mkdirs()
        for (st in ClockFaces.byId(c, id).styles) for (night in listOf(false, true)) {
            Prefs.setFaceStyle(c, id, st)
            val box = PageContainer(c)
            box.setPages(listOf(PageRegistry.all.first { it.id == "clock_weather" }.create(c, DisplayData())), null)
            box.palette = if (night) Palette.night() else Palette.DAY
            box.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY))
            box.layout(0, 0, dm.widthPixels, dm.heightPixels)
            val b = Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888); box.draw(Canvas(b))
            File("build/previews/private-plugin-${st.name.lowercase()}-${if (night) "night" else "day"}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        // gallery thumbnail: the dial, face-only, by day
        val t = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 1, 10, 9, 30) }
        val thumb = Bitmap.createBitmap(960, 960, Bitmap.Config.ARGB_8888).also { b ->
            Canvas(b).drawColor(Color.BLACK)
            ClockFaces.byId(c, id).styled(FaceStyle.FACE).draw(Canvas(b), FaceFrame(480f, 480f, 470f, t, Palette.DAY, true, true, 2f), null)
        }
        Bitmap.createScaledBitmap(thumb, 480, 480, true).let { s ->
            File("build/previews/private-plugin-thumb.png").outputStream().use { s.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }
}
