package com.nightstand.clock.faces

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.net.Uri
import com.nightstand.AnalogClock
import com.nightstand.WatcherService
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.zip.ZipInputStream

/**
 * Photo faces: a "face pack" (a .zip the user imports) with a hands-free dial
 * photo, hand cut-outs and a moon, drawn live. Packs live only in the app's
 * private storage — photos of someone's own watch, never shipped in the APK.
 *
 * face.json (format 1), all lengths as fractions of the dial radius R unless *Px:
 *  dialFile, dialRadiusPx      — dial photo, centred, transparent outside the bezel
 *  windowMask, windowMaskScale — alpha mask of the moon window (same frame, scaled)
 *  moon {file, radiusPx, radiusR, y, travelR} — slides with the lunar age, clipped by the window
 *  subdials {date:[x,y], counter:[x,y]}, subR, dateDeg0
 *  hands {hour, minute, chrono, date, seconds, ctr_hour, ctr_min}:
 *        {file, pivotX, pivotY, lengthPx, lengthR} — sprite points up; pivot in sprite px
 *  capCenter / capSub {file, radiusPx, radiusR} — hub caps drawn above the hands
 *  chronoTail {lengthR, widthR}, markRing
 */
object FacePacks {
    private const val DIR = "faces"
    private const val MAX_ENTRY = 12L shl 20     // 12 MB per file
    private const val MAX_TOTAL = 48L shl 20
    private val SAFE = Regex("[A-Za-z0-9_.-]{1,64}")

    @Volatile private var cache: List<PhotoFace>? = null

    private fun root(c: Context) = File(c.filesDir, DIR)

    /** Installed pack folders (one per face). */
    fun installedDirs(c: Context): List<File> = root(c).listFiles { f -> f.isDirectory }?.sortedBy { it.name } ?: emptyList()

    /** The folder of an installed face ("pack:<id>"). */
    fun dir(c: Context, faceId: String) = File(root(c), faceId.removePrefix(PhotoFace.ID_PREFIX))

    /** Installed photo faces: loaded once (the clock asks 8×/s), reloaded after import/remove. */
    fun installed(c: Context): List<PhotoFace> = cache ?: synchronized(this) {
        cache ?: (root(c).listFiles { f -> f.isDirectory }?.sortedBy { it.name } ?: emptyList())
            .mapNotNull { d -> runCatching { PhotoFace.load(d) }.onFailure { WatcherService.log("face pack ${d.name}: $it") }.getOrNull() }
            .also { cache = it }
    }

    /**
     * Import a pack from [uri]. Flat zip of .json/.png only, safe names, size-capped
     * (no paths: a "../" entry can't escape). Returns the face id.
     */
    fun import(c: Context, uri: Uri): String {
        val tmp = File(c.cacheDir, "facepack-import").apply { deleteRecursively(); mkdirs() }
        var total = 0L
        c.contentResolver.openInputStream(uri).use { raw ->
            ZipInputStream(requireNotNull(raw) { "Can't open the file" }).use { zip ->
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (e.isDirectory) continue
                    val name = e.name
                    // flat packs only: no folders, no "..", only .png and face.json
                    require(SAFE.matches(name) && !name.startsWith(".") && (name.endsWith(".png") || name == "face.json")) {
                        "Unexpected file in pack: $name" }
                    val out = File(tmp, name)
                    var n = 0L
                    out.outputStream().use { o ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val k = zip.read(buf); if (k < 0) break
                            n += k; total += k
                            require(n <= MAX_ENTRY && total <= MAX_TOTAL) { "Pack too large" }
                            o.write(buf, 0, k)
                        }
                    }
                }
            }
        }
        val json = File(tmp, "face.json")
        require(json.exists()) { "Not a face pack (no face.json)" }
        val id = JSONObject(json.readText()).getString("id")
        require(SAFE.matches(id) && !id.startsWith(".")) { "Bad face id" }
        PhotoFace.load(tmp) // validates everything before installing
        val dest = File(root(c), id)
        dest.deleteRecursively(); root(c).mkdirs()
        require(tmp.renameTo(dest)) { "Couldn't install the pack" }
        dest.setLastModified(System.currentTimeMillis())
        synchronized(this) { cache = null }
        return PhotoFace.ID_PREFIX + id
    }

    fun remove(c: Context, faceId: String) {
        val id = faceId.removePrefix(PhotoFace.ID_PREFIX)
        if (SAFE.matches(id)) File(root(c), id).deleteRecursively()
        synchronized(this) { cache = null }
    }
}

/** A face drawn from a photo pack (see [FacePacks]). Night: the drawn lume-only face. */
class PhotoFace private constructor(
    private val packId: String,
    override val title: String,
    override val subtitle: String,
    override val markRing: Float,
    private val dial: Bitmap, private val dialR: Float,
    private val mask: Bitmap?, private val maskScale: Float,
    private val moon: Bitmap?, private val moonRpx: Float, private val moonR: Float, private val moonY: Float, private val moonTravel: Float,
    private val date: FloatArray, private val counter: FloatArray, private val dateDeg0: Float,
    private val hands: Map<String, Hand>,
    private val capCenter: Cap, private val capSub: Cap,
    private val tailLen: Float, private val tailW: Float,
    private val watch: Watch? = null,
    private val offered: Set<FaceStyle> = setOf(FaceStyle.FACE),
    private val caps: Set<FaceCapability> = emptySet(),
    /** Optional dusk look for TWILIGHT at night: the watch in blue light, lume glowing (real colours). */
    private val twilight: Twilight? = null,
    /** The style this instance draws; other styles are views made by [styled] that share the bitmaps. */
    val style: FaceStyle = offered.first(),
) : ClockFace {
    override val id get() = ID_PREFIX + packId
    override val styles: Set<FaceStyle> get() = offered
    override val capabilities: Set<FaceCapability> get() = caps
    override val hasChronograph get() = FaceCapability.CHRONOGRAPH in caps

    /** Whole watch (case, crown, bracelet) shown: WATCH and TWILIGHT. */
    private val showWatch get() = watch != null && style != FaceStyle.FACE
    override val extentLeft get() = if (showWatch) watch!!.extentLeft else 1f
    override val extentRight get() = if (showWatch) watch!!.extentRight else 1f
    override val bleedsVertically get() = showWatch && watch!!.bleed

    private val views = HashMap<FaceStyle, PhotoFace>()

    /** This plugin in [style] (a view sharing all bitmaps); itself if the pack doesn't offer it. */
    override fun styled(style: FaceStyle): ClockFace {
        if (style == this.style || style !in offered) return this
        return views.getOrPut(style) {
            PhotoFace(packId, title, subtitle, markRing, dial, dialR, mask, maskScale, moon, moonRpx, moonR, moonY, moonTravel,
                date, counter, dateDeg0, hands, capCenter, capSub, tailLen, tailW, watch, offered, caps, twilight, style)
        }
    }

    /** Optional whole-watch layer (case, crown, bracelet) behind the dial; [night] is an alpha silhouette. */
    class Watch(val bmp: Bitmap, val night: Bitmap?, val cx: Float, val cy: Float, val rPx: Float,
                val extentLeft: Float, val extentRight: Float, val bleed: Boolean)

    /** TWILIGHT at night: the dusk watch (same frame as the day watch), dusk hand sprites and their glow. */
    class Twilight(val watch: Bitmap, val hands: Map<String, TwHand>, val moonDim: Float)
    /** Same pivot/length as the day hand of that name; [glow] is wider: its pivot x is [glowPx]. */
    class TwHand(val bmp: Bitmap, val glow: Bitmap?, val glowPx: Float)

    class Hand(val bmp: Bitmap, val shadow: Bitmap, val shadowOff: IntArray, val px: Float, val py: Float, val lenPx: Float, val lenR: Float)
    class Cap(val bmp: Bitmap, val rPx: Float, val rR: Float)

    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadowPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { color = 0xFF000000.toInt(); alpha = 110 }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val m = Matrix()
    private val maskPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private val rect = RectF()

    // The moon layer (moon clipped to the window) changes slowly: rebuilt when size or phase moves.
    private var moonLayer: Bitmap? = null
    private var moonKey = ""
    private val moonOrigin = FloatArray(2)

    private val nightPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    private fun drawWatch(c: Canvas, f: FaceFrame, bmp: Bitmap, paint: Paint) {
        val w = watch ?: return
        val sc = f.r / w.rPx
        m.reset(); m.postTranslate(-w.cx, -w.cy); m.postScale(sc, sc); m.postTranslate(f.cx, f.cy)
        c.drawBitmap(bmp, m, paint)
    }

    override fun drawDay(c: Canvas, f: FaceFrame, overlay: ((Canvas) -> Unit)?) {
        // Twilight is a chosen look, not a time of day: shown whenever the style is selected.
        if (style == FaceStyle.TWILIGHT && twilight != null && watch != null) { drawTwilight(c, f, overlay, twilight); return }
        if (showWatch) drawWatch(c, f, watch!!.bmp, bmpPaint)
        val s = f.r / dialR                        // screen px per dial px
        // dial
        m.reset(); m.postTranslate(-dial.width / 2f, -dial.height / 2f); m.postScale(s, s); m.postTranslate(f.cx, f.cy)
        c.drawBitmap(dial, m, bmpPaint)
        // moon, clipped to the window
        if (FaceCapability.MOONPHASE in caps) moonLayer(f, s)?.let { c.drawBitmap(it, f.cx + moonOrigin[0], f.cy + moonOrigin[1], bmpPaint) }
        // subdials (hands under their caps)
        val dx = f.cx + date[0] * f.r; val dy = f.cy + date[1] * f.r
        if (FaceCapability.DATE in caps) hand(c, "date", dx, dy, dateDeg0 + (f.time.get(Calendar.DAY_OF_MONTH) - 1) * (360f / 31f), f.r)
        if (f.showSeconds) hand(c, "seconds", dx, dy,
            AnalogClock.secondDegrees(f.time.get(Calendar.SECOND), f.time.get(Calendar.MILLISECOND), f.sweep), f.r)
        cap(c, capSub, dx, dy, f.r)
        val kx = f.cx + counter[0] * f.r; val ky = f.cy + counter[1] * f.r
        hand(c, "ctr_hour", kx, ky, com.nightstand.clock.Chronograph.hoursDeg(f.chronoMs), f.r)
        hand(c, "ctr_min", kx, ky, com.nightstand.clock.Chronograph.minutesDeg(f.chronoMs), f.r)
        cap(c, capSub, kx, ky, f.r)
        overlay?.invoke(c)
        // centre: hour, minute, chronograph seconds at rest (tail drawn, hand from the photo)
        val min = f.time.get(Calendar.MINUTE) + f.time.get(Calendar.SECOND) / 60f
        hand(c, "hour", f.cx, f.cy, (f.time.get(Calendar.HOUR) + min / 60f) * 30f, f.r)
        hand(c, "minute", f.cx, f.cy, min * 6f, f.r)
        if (FaceCapability.CHRONOGRAPH in caps) {
            val chronoDeg = com.nightstand.clock.Chronograph.secondsDeg(f.chronoMs)
            fill.color = 0xFFCDD1D6.toInt()
            c.save(); c.rotate(chronoDeg, f.cx, f.cy)
            rect.set(f.cx - tailW * f.r / 2, f.cy, f.cx + tailW * f.r / 2, f.cy + tailLen * f.r)
            c.drawRoundRect(rect, tailW * f.r / 2, tailW * f.r / 2, fill)
            c.restore()
            hand(c, "chrono", f.cx, f.cy, chronoDeg, f.r)
        }
        cap(c, capCenter, f.cx, f.cy, f.r)
    }

    /**
     * Night: the watch in the dark — the lume only, in the night colour. TWILIGHT also
     * shows the whole watch's faint silhouette (case and bracelet catching a little light).
     */
    override fun drawNight(c: Canvas, f: FaceFrame, overlay: ((Canvas) -> Unit)?) {
        if (style == FaceStyle.TWILIGHT && twilight != null && watch != null) { drawTwilight(c, f, overlay, twilight); return }
        watch?.night?.takeIf { style == FaceStyle.TWILIGHT }?.let { n ->
            nightPaint.color = f.palette.red      // alpha-only bitmap: painted in the night colour
            drawWatch(c, f, n, nightPaint)
            // the dial itself is black in the dark: cover the silhouette inside the bezel
            fill.color = 0xFF000000.toInt(); c.drawCircle(f.cx, f.cy, f.r * 0.86f, fill)
        }
        MoonphaseChronoFace.drawNight(c, f, overlay)
    }

    private val duskPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = android.graphics.LightingColorFilter(0x4A5670, 0x000000)   // polished steel at dusk
    }
    private val moonDimPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    /**
     * The twilight look (the owner's chosen style, by day and by night, in real colours):
     * the whole watch at dusk, the live moon dimmed, the hands in dusk light with their lume
     * glowing softly.
     */
    private fun drawTwilight(c: Canvas, f: FaceFrame, overlay: ((Canvas) -> Unit)?, tw: Twilight) {
        drawWatch(c, f, tw.watch, bmpPaint)
        val s = f.r / dialR
        if (FaceCapability.MOONPHASE in caps) moonLayer(f, s)?.let {
            moonDimPaint.alpha = (255 * tw.moonDim).toInt()
            c.drawBitmap(it, f.cx + moonOrigin[0], f.cy + moonOrigin[1], moonDimPaint)
        }
        val dx = f.cx + date[0] * f.r; val dy = f.cy + date[1] * f.r
        if (FaceCapability.DATE in caps) twHand(c, tw, "date", dx, dy, dateDeg0 + (f.time.get(Calendar.DAY_OF_MONTH) - 1) * (360f / 31f), f.r)
        if (f.showSeconds) twHand(c, tw, "seconds", dx, dy,
            AnalogClock.secondDegrees(f.time.get(Calendar.SECOND), f.time.get(Calendar.MILLISECOND), f.sweep), f.r)
        cap(c, capSub, dx, dy, f.r, duskPaint)
        val kx = f.cx + counter[0] * f.r; val ky = f.cy + counter[1] * f.r
        twHand(c, tw, "ctr_hour", kx, ky, com.nightstand.clock.Chronograph.hoursDeg(f.chronoMs), f.r)
        twHand(c, tw, "ctr_min", kx, ky, com.nightstand.clock.Chronograph.minutesDeg(f.chronoMs), f.r)
        cap(c, capSub, kx, ky, f.r, duskPaint)
        overlay?.invoke(c)
        val min = f.time.get(Calendar.MINUTE) + f.time.get(Calendar.SECOND) / 60f
        twHand(c, tw, "hour", f.cx, f.cy, (f.time.get(Calendar.HOUR) + min / 60f) * 30f, f.r)
        twHand(c, tw, "minute", f.cx, f.cy, min * 6f, f.r)
        if (FaceCapability.CHRONOGRAPH in caps) {
            val chronoDeg = com.nightstand.clock.Chronograph.secondsDeg(f.chronoMs)
            fill.color = 0xFF3C4556.toInt()
            c.save(); c.rotate(chronoDeg, f.cx, f.cy)
            rect.set(f.cx - tailW * f.r / 2, f.cy, f.cx + tailW * f.r / 2, f.cy + tailLen * f.r)
            c.drawRoundRect(rect, tailW * f.r / 2, tailW * f.r / 2, fill)
            c.restore()
            twHand(c, tw, "chrono", f.cx, f.cy, chronoDeg, f.r)
        }
        cap(c, capCenter, f.cx, f.cy, f.r, duskPaint)
    }

    private fun twHand(c: Canvas, tw: Twilight, name: String, x: Float, y: Float, deg: Float, r: Float) {
        val h = hands[name] ?: return
        val t = tw.hands[name] ?: return hand(c, name, x, y, deg, r)
        val sc = h.lenR * r / h.lenPx
        t.glow?.let { g ->                                  // the lume's glow, under the hand
            m.reset(); m.postTranslate(-t.glowPx, -h.py); m.postScale(sc, sc); m.postRotate(deg); m.postTranslate(x, y)
            c.drawBitmap(g, m, bmpPaint)
        }
        m.reset(); m.postTranslate(-h.px, -h.py); m.postScale(sc, sc); m.postRotate(deg); m.postTranslate(x, y)
        c.drawBitmap(t.bmp, m, bmpPaint)
    }

    private fun hand(c: Canvas, name: String, x: Float, y: Float, deg: Float, r: Float) {
        val h = hands[name] ?: return
        val sc = h.lenR * r / h.lenPx
        // soft shadow, offset down-right (light from the top-left)
        m.reset(); m.postTranslate(-h.px + h.shadowOff[0], -h.py + h.shadowOff[1]); m.postScale(sc, sc)
        m.postRotate(deg); m.postTranslate(x + r * 0.006f, y + r * 0.009f)
        c.drawBitmap(h.shadow, m, shadowPaint)
        m.reset(); m.postTranslate(-h.px, -h.py); m.postScale(sc, sc); m.postRotate(deg); m.postTranslate(x, y)
        c.drawBitmap(h.bmp, m, bmpPaint)
    }

    private fun cap(c: Canvas, cap: Cap, x: Float, y: Float, r: Float, paint: Paint = bmpPaint) {
        val sc = cap.rR * r / cap.rPx
        m.reset(); m.postTranslate(-cap.bmp.width / 2f, -cap.bmp.height / 2f); m.postScale(sc, sc); m.postTranslate(x, y)
        c.drawBitmap(cap.bmp, m, paint)
    }

    private fun moonLayer(f: FaceFrame, s: Float): Bitmap? {
        val mask = mask ?: return null; val moon = moon ?: return null
        val age = MoonphaseChronoFace.lunarAge(f.time.timeInMillis)
        val key = "${f.r.toInt()}:${(age * 48).toInt()}"           // rebuild every ~30 min of lunar age
        if (key == moonKey && moonLayer != null) return moonLayer
        // window bounds: the mask's opaque box, in screen px relative to the centre
        val ms = s / maskScale
        val half = mask.width / 2f
        val w = (mask.width * ms).toInt().coerceAtLeast(1)
        val layer = runCatching { Bitmap.createBitmap(w, w, Bitmap.Config.ARGB_8888) }.getOrNull() ?: return null
        val lc = Canvas(layer)
        val p = (age / 29.530588853).toFloat()
        val travel = moonTravel * f.r
        val mr = moonR * f.r
        val sc = mr / moonRpx
        for (k in -1..1) {
            val mx = w / 2f + (p - 0.5f) * travel + k * travel
            val my = w / 2f + moonY * f.r
            m.reset(); m.postTranslate(-moon.width / 2f, -moon.height / 2f); m.postScale(sc, sc); m.postTranslate(mx, my)
            lc.drawBitmap(moon, m, bmpPaint)
        }
        m.reset(); m.postScale(ms, ms); m.postTranslate(w / 2f - half * ms, w / 2f - half * ms)
        lc.drawBitmap(mask, m, maskPaint)
        moonLayer?.recycle()
        moonLayer = layer; moonKey = key
        moonOrigin[0] = -w / 2f; moonOrigin[1] = -w / 2f
        return layer
    }

    companion object {
        const val ID_PREFIX = "pack:"

        fun load(dir: File): PhotoFace {
            val j = JSONObject(File(dir, "face.json").readText())
            require(j.optInt("format", 1) == 1) { "Unsupported pack format" }
            fun bmp(name: String, alphaOnly: Boolean = false): Bitmap {
                val file = File(dir, name)
                require(file.parentFile == dir && file.exists()) { "Missing $name" }
                val o = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888; inMutable = false }
                val b = requireNotNull(BitmapFactory.decodeFile(file.path, o)) { "Can't read $name" }
                return if (alphaOnly) maskFromGray(b) else b
            }
            fun arr(o: JSONObject, k: String) = o.getJSONArray(k).let { floatArrayOf(it.getDouble(0).toFloat(), it.getDouble(1).toFloat()) }
            val hands = HashMap<String, Hand>()
            val hj = j.getJSONObject("hands")
            for (name in hj.keys()) {
                val h = hj.getJSONObject(name)
                val b = bmp(h.getString("file"))
                val off = IntArray(2)
                val sh = b.extractAlpha(Paint().apply { maskFilter = BlurMaskFilter(b.width * 0.06f + 2f, BlurMaskFilter.Blur.NORMAL) }, off)
                hands[name] = Hand(b, sh, off, h.getDouble("pivotX").toFloat(), h.getDouble("pivotY").toFloat(),
                    h.getDouble("lengthPx").toFloat(), h.getDouble("lengthR").toFloat())
            }
            fun cap(k: String) = j.getJSONObject(k).let { Cap(bmp(it.getString("file")), it.getDouble("radiusPx").toFloat(), it.getDouble("radiusR").toFloat()) }
            val mo = j.optJSONObject("moon")
            val sub = j.getJSONObject("subdials")
            val tail = j.optJSONObject("chronoTail")
            val wj = j.optJSONObject("watch")
            val watch = wj?.let { w ->
                val ctr = w.getJSONArray("dialCenterPx")
                Watch(bmp(w.getString("file")),
                    w.optString("nightFile", "").takeIf { it.isNotEmpty() }?.let { n -> bmp(n).let { b -> b.extractAlpha().also { b.recycle() } } },
                    ctr.getDouble(0).toFloat(), ctr.getDouble(1).toFloat(), w.getDouble("dialRadiusPx").toFloat(),
                    w.optDouble("extentLeft", 1.0).toFloat().coerceIn(1f, 3f), w.optDouble("extentRight", 1.0).toFloat().coerceIn(1f, 3f),
                    w.optBoolean("bleedVertical", false))
            }
            // Twilight (optional): the dusk night look of the TWILIGHT style
            val twilight = j.optJSONObject("twilight")?.takeIf { watch != null }?.let { t ->
                val th = t.optJSONObject("hands") ?: JSONObject()
                Twilight(bmp(t.getString("watchFile")), th.keys().asSequence().filter { it in hands }.associateWith { n ->
                    val h = th.getJSONObject(n)
                    TwHand(bmp(h.getString("file")), h.optString("glow", "").takeIf { it.isNotEmpty() }?.let { bmp(it) },
                        h.optDouble("glowPivotX", hands[n]!!.px.toDouble()).toFloat())
                }, t.optDouble("moonDim", 0.45).toFloat().coerceIn(0f, 1f))
            }
            // Styles: explicit list, or (format 1, one style) what the old fields imply.
            val styles: Set<FaceStyle> = j.optJSONArray("styles")?.let { a ->
                List(a.length()) { a.getString(it) }.mapNotNull { n -> FaceStyle.values().firstOrNull { it.name.equals(n, true) } }.toSet()
            }?.filter { st -> when (st) {
                FaceStyle.FACE -> true
                FaceStyle.WATCH -> watch != null
                FaceStyle.TWILIGHT -> watch?.night != null || twilight != null
            } }?.toSet()?.takeIf { it.isNotEmpty() }
                ?: setOf(when { watch == null -> FaceStyle.FACE; watch.night != null -> FaceStyle.TWILIGHT; else -> FaceStyle.WATCH })
            // Capabilities: explicit list, or what the pack's parts imply.
            val implied = buildSet {
                if ("chrono" in hands) add(FaceCapability.CHRONOGRAPH)
                if (mo != null && j.has("windowMask")) add(FaceCapability.MOONPHASE)
                if ("date" in hands) add(FaceCapability.DATE)
            }
            val caps: Set<FaceCapability> = j.optJSONArray("capabilities")?.let { a ->
                List(a.length()) { a.getString(it) }.mapNotNull { n -> FaceCapability.values().firstOrNull { it.name.equals(n, true) } }
                    .filter { it in implied }.toSet()                     // can't claim what the pack can't draw
            } ?: implied
            return PhotoFace(
                packId = j.getString("id"), title = j.optString("title", j.getString("id")),
                subtitle = j.optString("subtitle", "Photo face"), markRing = j.optDouble("markRing", 0.815).toFloat(),
                dial = bmp(j.getString("dialFile")), dialR = j.getDouble("dialRadiusPx").toFloat(),
                mask = if (mo != null) bmp(j.getString("windowMask"), alphaOnly = true) else null, maskScale = j.optDouble("windowMaskScale", 1.0).toFloat(),
                moon = mo?.let { bmp(it.getString("file")) }, moonRpx = mo?.getDouble("radiusPx")?.toFloat() ?: 1f, moonR = mo?.getDouble("radiusR")?.toFloat() ?: 0f,
                moonY = mo?.getDouble("y")?.toFloat() ?: 0f, moonTravel = mo?.getDouble("travelR")?.toFloat() ?: 0f,
                date = arr(sub, "date"), counter = arr(sub, "counter"), dateDeg0 = j.optDouble("dateDeg0", 9.0).toFloat(),
                hands = hands, capCenter = cap("capCenter"), capSub = cap("capSub"),
                tailLen = tail?.optDouble("lengthR", 0.17)?.toFloat() ?: 0.17f, tailW = tail?.optDouble("widthR", 0.024)?.toFloat() ?: 0.024f,
                watch = watch, offered = styles, caps = caps, twilight = twilight,
            )
        }

        /** A grey mask PNG (white = window) → a bitmap whose alpha is that grey. */
        private fun maskFromGray(g: Bitmap): Bitmap {
            val px = IntArray(g.width * g.height); g.getPixels(px, 0, g.width, 0, 0, g.width, g.height)
            for (i in px.indices) { val v = px[i] and 0xFF; px[i] = (v shl 24) or 0xFFFFFF }
            return Bitmap.createBitmap(px, g.width, g.height, Bitmap.Config.ARGB_8888)
        }
    }
}
