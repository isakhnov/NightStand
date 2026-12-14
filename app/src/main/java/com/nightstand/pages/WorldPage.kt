package com.nightstand.pages

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.text.TextPaint
import android.text.format.DateFormat
import com.nightstand.Fonts
import com.nightstand.Prefs
import com.nightstand.world.Sky
import com.nightstand.world.WorldCities
import java.util.TimeZone
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * World view: an in-flight-style map with the real day/night line, the sun and the moon where they
 * are overhead, your home and chosen cities, and their local times along the bottom.
 *
 * The map is two bundled pictures (assets/world: day, and night with city lights) blended per pixel
 * by the sun's altitude — recomputed once a minute on a background thread. At night everything is
 * drawn in the night red (map by brightness), like the rest of Nightstand at night.
 */
class WorldPage(context: Context, data: DisplayData) : Page(context, data) {
    override val pageId = ID
    companion object {
        const val ID = "world"
        /** Map rows shown: centred a little north of the equator (most people live there). */
        private const val CENTRE_LAT = 13.0
        /** Tests and previews: build the map on the drawing thread. */
        internal var synchronous = false
        private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "world-map").apply { isDaemon = true } }

        /** Both pictures as pixel arrays, loaded once per process. */
        private class Maps(val w: Int, val h: Int, val day: IntArray, val night: IntArray)
        @Volatile private var maps: Maps? = null
        private fun maps(c: Context): Maps? = maps ?: synchronized(this) {
            maps ?: runCatching {
                fun load(name: String): Bitmap = c.assets.open("world/$name").use { BitmapFactory.decodeStream(it) }
                val d = load("day.jpg"); val n = load("night.jpg")
                val w = d.width; val h = d.height
                val dp = IntArray(w * h).also { d.getPixels(it, 0, w, 0, 0, w, h) }
                val np = IntArray(w * h).also { n.getPixels(it, 0, w, 0, 0, w, h) }
                d.recycle(); n.recycle()
                Maps(w, h, dp, np)
            }.getOrNull().also { maps = it }
        }

        /** sun altitude (deg) → daylight 0..1, smooth through twilight (−12° … +3°). */
        private fun daylight(altDeg: Double) = ((altDeg + 12) / 15).coerceIn(0.0, 1.0).pow(1.4)

        /**
         * The map for [utcMs]: rows from [latTop] to [latBottom], at the pictures' own resolution.
         * [nightRgb]: draw by brightness in this colour (night mode); null = full colour.
         */
        internal fun compose(c: Context, utcMs: Long, latTop: Double, latBottom: Double, nightRgb: Int?): Bitmap? {
            val m = maps(c) ?: return null
            val y0 = ((90 - latTop) / 180 * m.h).roundToInt().coerceIn(0, m.h - 1)
            val y1 = ((90 - latBottom) / 180 * m.h).roundToInt().coerceIn(y0 + 1, m.h)
            val rows = y1 - y0; val w = m.w
            val s = Sky.sun(utcMs)
            val sd = sin(Math.toRadians(s.lat)); val cd = cos(Math.toRadians(s.lat))
            val cosH = DoubleArray(w) { x -> cos(Math.toRadians(-180.0 + (x + 0.5) * 360.0 / w - s.lon)) }
            // daylight and twilight tint by sin(altitude), from a table
            val lutN = 2048
            val kLut = FloatArray(lutN + 1); val twLut = FloatArray(lutN + 1)
            for (i in 0..lutN) {
                val alt = Math.toDegrees(asin(-1.0 + 2.0 * i / lutN))
                kLut[i] = daylight(alt).toFloat()
                twLut[i] = exp(-((alt + 3) / 4.5).pow(2)).toFloat()
            }
            val nr = nightRgb?.let { Color.red(it) } ?: 0; val ng = nightRgb?.let { Color.green(it) } ?: 0; val nb = nightRgb?.let { Color.blue(it) } ?: 0
            val out = IntArray(w * rows)
            for (yy in 0 until rows) {
                val y = y0 + yy
                val lat = Math.toRadians(90.0 - (y + 0.5) * 180.0 / m.h)
                val a = sin(lat) * sd; val b = cos(lat) * cd
                val row = y * w; val orow = yy * w
                for (x in 0 until w) {
                    val i = (((a + b * cosH[x]) + 1.0) * 0.5 * lutN).toInt().coerceIn(0, lutN)
                    val k = kLut[i]; val tw = twLut[i] * 0.6f
                    val dp = m.day[row + x]; val np = m.night[row + x]
                    var r = Color.red(np) + (Color.red(dp) - Color.red(np)) * k + 40 * tw
                    var g = Color.green(np) + (Color.green(dp) - Color.green(np)) * k + 18 * tw
                    var bl = Color.blue(np) + (Color.blue(dp) - Color.blue(np)) * k
                    if (nightRgb != null) {
                        val lum = ((0.30f * r + 0.45f * g + 0.25f * bl) / 255f * 1.25f).coerceIn(0f, 1f).pow(1.35f) * 0.55f
                        r = nr * lum; g = ng * lum; bl = nb * lum
                    }
                    out[orow + x] = Color.rgb(r.toInt().coerceIn(0, 255), g.toInt().coerceIn(0, 255), bl.toInt().coerceIn(0, 255))
                }
            }
            return Bitmap.createBitmap(out, w, rows, Bitmap.Config.ARGB_8888)
        }
    }

    // --- state ---------------------------------------------------------------------------------
    private val main = Handler(Looper.getMainLooper())
    private var map: Bitmap? = null
    private var mapKey = ""
    private var pending = ""
    private var latTop = 78.0; private var latBottom = -52.0

    private data class Place(val name: String, val lat: Double, val lon: Double, val tz: TimeZone)

    private fun home(): Place {
        val tz = TimeZone.getDefault()
        Prefs.home(context)?.let { (la, lo, n) -> return Place(n ?: "Home", la, lo, tz) }
        WorldCities.forZone(tz.id)?.let { return Place(it.name, it.lat, it.lon, tz) }
        return Place("Home", 0.0, tz.rawOffset / 3_600_000.0 * 15, tz)
    }
    private fun cities(): List<Place> = Prefs.worldCities(context).mapNotNull { WorldCities.byId(it) }
        .take(WorldCities.MAX).map { Place(it.name, it.lat, it.lon, TimeZone.getTimeZone(it.tz)) }

    override fun onShown() {
        // keep "home" current: the weather location (approximate), if it's allowed
        if (Prefs.home(context) == null && com.nightstand.weather.Weather.hasLocationPermission(context)) {
            com.nightstand.weather.Weather.lastLocation(context.applicationContext)?.let {
                Prefs.setHome(context, it.latitude, it.longitude, com.nightstand.weather.Weather.current?.place)
            }
        }
        invalidate()
    }

    private fun requestMap(mapW: Int, mapH: Int, now: Long) {
        // rows that fit the map area without stretching (equirectangular: 360° across the width)
        val span = (360.0 * mapH / mapW).coerceIn(60.0, 170.0)
        latTop = (CENTRE_LAT + span / 2).coerceAtMost(88.0); latBottom = latTop - span
        val night = palette.night
        val key = "${now / 60_000}|$night|${palette.primary}|${"%.1f".format(latTop)}"
        if (key == mapKey || key == pending) return
        pending = key
        val app = context.applicationContext; val top = latTop; val bot = latBottom
        val rgb = if (night) palette.primary else null
        if (synchronous) {
            compose(app, now, top, bot, rgb)?.let { map?.recycle(); map = it; mapKey = key }
            pending = ""; return
        }
        io.execute {
            val b = runCatching { compose(app, now, top, bot, rgb) }.getOrNull()
            main.post {
                if (pending == key) pending = ""
                if (b != null) { map?.recycle(); map = b; mapKey = key; invalidate() }
            }
        }
    }

    // --- drawing --------------------------------------------------------------------------------
    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.semibold }
    private val big = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.bold }
    private val path = Path()
    private val src = Rect(); private val dst = RectF()

    override fun onDraw(c: Canvas) {
        val p = palette
        c.drawColor(p.background)
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        val now = System.currentTimeMillis()
        val stripH = (h * 0.22f).coerceAtLeast(dp(80f))
        val mapH = h - stripH
        requestMap(w.toInt(), mapH.toInt(), now)

        map?.let { b -> src.set(0, 0, b.width, b.height); dst.set(0f, 0f, w, mapH); c.drawBitmap(b, src, dst, bmpPaint) }

        val (sx, sy) = com.nightstand.BurnIn.shiftAt(now, dp(6f))
        c.save(); c.translate(sx, sy)
        fun x(lon: Double) = ((lon + 180) / 360 * w).toFloat()
        fun y(lat: Double) = ((latTop - lat) / (latTop - latBottom) * mapH).toFloat()
        val night = p.night
        val faint = if (night) (p.primary and 0x00FFFFFF) or 0x22000000 else 0x1FFFFFFF

        // graticule, equator a touch stronger
        line.strokeWidth = dp(0.75f)
        for (lon in -150..180 step 30) { line.color = faint; c.drawLine(x(lon.toDouble()), 0f, x(lon.toDouble()), mapH, line) }
        for (lat in listOf(60, 30, 0, -30)) {
            line.color = if (lat == 0) (faint and 0x00FFFFFF) or 0x38000000 else faint
            c.drawLine(0f, y(lat.toDouble()), w, y(lat.toDouble()), line)
        }

        // day/night line
        val s = Sky.sun(now)
        path.reset()
        var first = true
        var px = 0f
        while (px <= w) {
            val ty = y(Sky.terminatorLat(px / w * 360.0 - 180, s))
            if (first) path.moveTo(px, ty) else path.lineTo(px, ty)
            first = false; px += dp(3f)
        }
        line.color = if (night) (p.primary and 0x00FFFFFF) or 0x66000000 else 0x66FFDCA0
        line.strokeWidth = dp(1f); c.save(); c.clipRect(0f, 0f, w, mapH); c.drawPath(path, line); c.restore()

        // sun and moon
        drawSun(c, x(s.lon), y(s.lat), dp(7f), night)
        val mo = Sky.moon(now)
        if (y(mo.lat) in 0f..mapH) drawMoon(c, x(mo.lon), y(mo.lat), dp(8f), night)

        // home and cities
        val home = home(); val list = cities()
        val accent = p.accent
        for (ct in list) {
            val cx = x(ct.lon); val cy = y(ct.lat)
            fill.color = if (night) p.secondary else 0xE6FFFFFF.toInt(); c.drawCircle(cx, cy, dp(3.2f), fill)
            text.textSize = dp(13f); text.color = if (night) p.secondary else 0xDDFFFFFF.toInt()
            text.textAlign = if (cx > w - dp(120f)) Paint.Align.RIGHT else Paint.Align.LEFT
            c.drawText(ct.name, if (text.textAlign == Paint.Align.RIGHT) cx - dp(7f) else cx + dp(7f), cy + dp(4.5f), text)
        }
        val hx = x(home.lon); val hy = y(home.lat)
        line.color = accent; line.strokeWidth = dp(1.6f); c.drawCircle(hx, hy, dp(8f), line)
        fill.color = accent; c.drawCircle(hx, hy, dp(3.6f), fill)

        // time panel on the clock side, over the map
        drawTimePanel(c, home, w, mapH)
        c.restore()

        drawStrip(c, list, home, s, w, mapH, h, sx)
    }

    private fun timeText(tz: TimeZone, now: Long): Pair<String, String> {
        val cal = java.util.Calendar.getInstance(tz).apply { timeInMillis = now }
        val is24 = DateFormat.is24HourFormat(context)
        val f = java.text.SimpleDateFormat(if (is24) "H:mm" else "h:mm", java.util.Locale.getDefault()).apply { timeZone = tz }
        val ap = if (is24) "" else java.text.SimpleDateFormat("a", java.util.Locale.getDefault()).apply { timeZone = tz }.format(cal.time)
        return f.format(cal.time) to ap
    }

    private fun drawTimePanel(c: Canvas, home: Place, w: Float, mapH: Float) {
        val p = palette; val now = System.currentTimeMillis()
        val (t, _) = timeText(home.tz, now)
        big.textSize = mapH * 0.2f; big.textAlign = Paint.Align.LEFT
        text.textSize = mapH * 0.058f; text.textAlign = Paint.Align.LEFT
        val pw = maxOf(big.measureText(t), text.measureText(home.name)) + dp(40f)
        val ph = big.textSize * 1.05f + text.textSize * 1.6f + dp(16f)
        val margin = dp(14f)
        val left = if (Prefs.clockOnRight(context)) w - margin - pw else margin
        val top = mapH - margin - ph
        fill.color = if (p.night) 0xB0000000.toInt() else 0x8C000000.toInt()
        c.drawRoundRect(left, top, left + pw, top + ph, dp(16f), dp(16f), fill)
        text.color = p.accent
        c.drawText(home.name, left + dp(20f), top + dp(10f) + text.textSize, text)
        big.color = p.primary
        c.drawText(t, left + dp(16f), top + dp(8f) + text.textSize * 1.4f + big.textSize * 0.9f, big)
    }

    private fun drawStrip(c: Canvas, list: List<Place>, home: Place, s: Sky.Point, w: Float, top: Float, h: Float, sx: Float) {
        val p = palette; val now = System.currentTimeMillis()
        fill.color = if (p.night) 0xFF000000.toInt() else 0xFF080C16.toInt()
        c.drawRect(0f, top, w, h, fill)
        line.color = if (p.night) (p.primary and 0x00FFFFFF) or 0x30000000 else 0x28FFFFFF; line.strokeWidth = dp(1f)
        c.drawLine(0f, top, w, top, line)
        if (list.isEmpty()) return
        val cw = w / list.size; val stripH = h - top
        val homeOff = home.tz.getOffset(now)
        for ((i, ct) in list.withIndex()) {
            val x0 = i * cw + dp(18f) + sx
            val alt = Sky.sunAlt(ct.lat, ct.lon, s)
            val iconY = top + stripH * 0.3f
            if (alt > -6) drawSun(c, x0 + dp(8f), iconY, dp(5.5f), p.night) else drawMoon(c, x0 + dp(8f), iconY, dp(7f), p.night, if (p.night) Color.BLACK else 0xFF080C16.toInt())
            text.textSize = stripH * 0.17f; text.textAlign = Paint.Align.LEFT
            text.color = if (p.night) p.secondary else 0xFFC8CDD7.toInt()
            c.drawText(ct.name, x0 + dp(22f), iconY + text.textSize * 0.36f, text)
            val (t, ap) = timeText(ct.tz, now)
            big.textSize = stripH * 0.36f; big.textAlign = Paint.Align.LEFT; big.color = p.primary
            val ty = top + stripH * 0.78f
            c.drawText(t, x0, ty, big)
            val diff = (ct.tz.getOffset(now) - homeOff) / 3_600_000.0
            val d = if (abs(diff - diff.roundToInt()) < 0.01) diff.roundToInt().toString() else "%.1f".format(diff)
            text.textSize = stripH * 0.13f; text.color = p.secondary
            c.drawText(listOf(ap, (if (diff >= 0) "+" else "") + d + "h").filter { it.isNotEmpty() }.joinToString("  "),
                x0 + big.measureText(t) + dp(8f), ty - dp(2f), text)
        }
    }

    private fun drawSun(c: Canvas, x: Float, y: Float, r: Float, night: Boolean) {
        val core = if (night) palette.primary else 0xFFFFD65C.toInt()
        fill.shader = RadialGradient(x, y, r * 3.2f, (core and 0x00FFFFFF) or 0x55000000, core and 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r * 3.2f, fill); fill.shader = null
        fill.color = core; c.drawCircle(x, y, r, fill)
    }

    private fun drawMoon(c: Canvas, x: Float, y: Float, r: Float, night: Boolean, @Suppress("UNUSED_PARAMETER") bg: Int = 0) {
        path.reset(); path.addCircle(x, y, r, Path.Direction.CW)
        val cut = Path().apply { addCircle(x + r * 0.55f, y - r * 0.15f, r, Path.Direction.CW) }
        path.op(cut, Path.Op.DIFFERENCE)
        fill.color = if (night) palette.secondary else 0xFFDEE2EC.toInt()
        c.drawPath(path, fill)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        main.removeCallbacksAndMessages(null)
    }
}
