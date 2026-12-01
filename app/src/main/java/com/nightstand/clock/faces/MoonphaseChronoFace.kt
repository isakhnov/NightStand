package com.nightstand.clock.faces

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import com.nightstand.AnalogClock
import com.nightstand.Fonts
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.sin

/**
 * A replica of the owner's black-dial Speedmaster Moonphase (calibre 9904),
 * drawn procedurally to proportions measured from reference photos — without
 * the trademarks (no logo, brand or model text; the repository is public).
 *
 * Sizes are fractions of r = the bezel's outer radius:
 *  - black ceramic bezel 0.855–1.0, grey tachymeter (60 at 12, 240 at 3), upright
 *    numerals at 0.94, dots and graduation at ~0.885, TACHYMETRE on the arc 7°–37°;
 *  - polished flange 0.83–0.855, charcoal sun-brushed dial to 0.815;
 *  - minute track: a line every second, a short one every half second;
 *  - framed lumed batons 0.545–0.67 (3 and 9: 0.655–0.73), two lume dots at 0.507;
 *  - subdials 0.245 at 0.39: 9 = date ring (day 1 a red slash at 9°, odd numerals,
 *    dots) around sweeping small seconds, date hand with a red crescent;
 *    3 = chronograph 12 h / 60 min counter at rest (12 · 3 · 6 · 9);
 *  - 6 = moon window 0.42 × 0.185 centred 0.283 below, two humps at ±0.135, moon
 *    radius 0.097 showing the real lunar age; 15 / 0 / 29½;
 *  - sword hands with a centre ridge and lume; chrono seconds parked at 12 with a
 *    hollow lozenge and red tip.
 * Night: the watch in the dark — only the lume (hands, indexes, dots) glows, in
 * the night colour.
 */
object MoonphaseChronoFace : ClockFace {
    override val id = "moonphase_chrono"
    override val title = "Moonphase chrono"
    override val subtitle = "Black dial, tachymeter bezel, live moon at 6, date and small seconds at 9"
    /** Alarm/timer marks sit on the dial's outer minute track, inside the flange. */
    override val markRing get() = DIAL
    override val hasChronograph get() = true

    private const val BEZEL_IN = 0.855f
    private const val FLANGE_IN = 0.83f
    private const val DIAL = 0.815f
    private const val SUB_D = 0.39f
    private const val SUB_R = 0.245f
    private const val MOON_Y = 0.283f
    private const val MOON_W = 0.42f
    private const val MOON_H = 0.185f

    private val SILVER = 0xFFE1E4E8.toInt()
    private val SHADE = 0xFF9EA4AB.toInt()
    private val GREY = 0xFFB4B8BE.toInt()
    private val LUME = 0xFFF1F2EC.toInt()
    private val PRINT = 0xFFE9EAED.toInt()
    private val RED = 0xFFC8202A.toInt()

    /** Narrow numerals, as printed on the watch (bezel, date ring, counter). */
    private val CONDENSED: android.graphics.Typeface =
        android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.semibold; textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val path2 = Path()
    private val rect = RectF()

    private var shaderKey = Float.NaN
    private var dialShader: Shader? = null
    private var sheenShader: Shader? = null
    private var flangeShader: Shader? = null
    private var skyShader: Shader? = null
    private var moonShader: Shader? = null
    private var moonShaderR = 0f

    /** Tachymeter values printed on the bezel (each at 21600 / v degrees). */
    private val TACHY = intArrayOf(500, 400, 350, 300, 260, 240, 220, 200, 190, 180, 170, 160, 150, 140, 130, 120, 110, 100, 90, 85, 80, 75, 70, 65)
    private val TACHY_SET = TACHY.toSet() + 60

    // --- day -----------------------------------------------------------------------

    override fun drawDay(c: Canvas, f: FaceFrame, overlay: ((Canvas) -> Unit)?) {
        val cx = f.cx; val cy = f.cy; val r = f.r
        shaders(cx, cy, r)
        bezel(c, cx, cy, r)
        fill.shader = flangeShader; c.drawCircle(cx, cy, r * BEZEL_IN, fill); fill.shader = null
        fill.color = 0xFF0E0E10.toInt(); c.drawCircle(cx, cy, r * FLANGE_IN, fill) // rehaut shadow
        fill.shader = dialShader; c.drawCircle(cx, cy, r * DIAL, fill)
        fill.shader = sheenShader; c.drawCircle(cx, cy, r * DIAL, fill); fill.shader = null
        minuteTrack(c, cx, cy, r)
        indexes(c, cx, cy, r, night = false, lume = LUME)
        moonWindow(c, cx, cy, r, f.time)
        chronoCounter(c, cx + r * SUB_D, cy, r, f.chronoMs)
        dateAndSeconds(c, cx - r * SUB_D, cy, r, f)
        overlay?.invoke(c)
        mainHands(c, cx, cy, r, f.time, night = false, lume = LUME)
        chronoSeconds(c, cx, cy, r, com.nightstand.clock.Chronograph.secondsDeg(f.chronoMs))
    }

    // --- night: only the lume glows ------------------------------------------------

    override fun drawNight(c: Canvas, f: FaceFrame, overlay: ((Canvas) -> Unit)?) {
        val cx = f.cx; val cy = f.cy; val r = f.r
        line.color = f.palette.redAlpha(26); line.strokeWidth = r * 0.005f
        c.drawCircle(cx, cy, r * DIAL, line) // the faintest hint of the dial's edge
        indexes(c, cx, cy, r, night = true, lume = f.palette.red)
        overlay?.invoke(c)
        mainHands(c, cx, cy, r, f.time, night = true, lume = f.palette.red)
    }

    // --- parts ---------------------------------------------------------------------

    private fun shaders(cx: Float, cy: Float, r: Float) {
        val key = cx * 31 + cy * 17 + r
        if (key == shaderKey) return
        shaderKey = key
        dialShader = RadialGradient(cx, cy, r * DIAL, intArrayOf(0xFF232427.toInt(), 0xFF17181A.toInt(), 0xFF0F1012.toInt()),
            floatArrayOf(0f, 0.75f, 1f), Shader.TileMode.CLAMP)
        val n = 160 // sun-brush: very fine, faint alternating rays (no visible banding)
        sheenShader = SweepGradient(cx, cy, IntArray(n + 1) { if (it % 2 == 0) 0x09FFFFFF else 0x00FFFFFF }, null)
        flangeShader = SweepGradient(cx, cy, intArrayOf(0xFF5E636A.toInt(), 0xFFE3E6EA.toInt(), 0xFF6C7177.toInt(),
            0xFFEFF1F3.toInt(), 0xFF5E636A.toInt()), null)
        skyShader = RadialGradient(cx, cy + r * (MOON_Y + 0.05f), r * MOON_W * 0.6f,
            intArrayOf(0xFF1C2A55.toInt(), 0xFF0A1026.toInt()), null, Shader.TileMode.CLAMP)
    }

    private fun bezel(c: Canvas, cx: Float, cy: Float, r: Float) {
        fill.color = 0xFF0B0B0C.toInt(); c.drawCircle(cx, cy, r, fill)
        line.color = 0xFF5A5E63.toInt(); line.strokeWidth = r * 0.008f
        c.drawCircle(cx, cy, r * 0.996f, line)
        text.color = GREY; text.typeface = CONDENSED
        val tr = r * 0.94f
        text.textSize = r * 0.072f
        // Numerals stand upright, as on the real bezel (only the word follows the arc).
        fun upright(s: String, deg: Float) {
            val a = Math.toRadians(deg.toDouble())
            c.drawText(s, cx + (sin(a) * tr).toFloat(), cy - (cos(a) * tr).toFloat() + text.textSize * 0.36f, text)
        }
        upright("60", 0f)
        dot(c, cx, cy, 0f, r * 0.885f, r * 0.0095f, GREY)
        for (v in TACHY) {
            val deg = 21600f / v
            upright(v.toString(), deg)
            dot(c, cx, cy, deg, r * 0.885f, r * 0.0095f, GREY)
        }
        // graduation between numerals: every unit 60–100, every 5 to 200, every 10 to 300
        for (v in 61..300) {
            if (v in TACHY_SET) continue
            val on = when { v < 100 -> true; v < 200 -> v % 5 == 0; else -> v % 10 == 0 }
            if (on) tick(c, cx, cy, 21600f / v, r * 0.872f, r * 0.9f, GREY, r * 0.0045f)
        }
        text.textSize = r * 0.062f; text.typeface = Fonts.bold
        for ((i, ch) in "TACHYMÈTRE".withIndex()) {
            c.save(); c.rotate(7.5f + i * 3.2f, cx, cy)
            c.drawText(ch.toString(), cx, cy - tr + text.textSize * 0.36f, text)
            c.restore()
        }
    }

    private fun minuteTrack(c: Canvas, cx: Float, cy: Float, r: Float) {
        // a line every second, a short one every half second, from the dial's edge inward
        for (i in 0 until 120) {
            val long = i % 2 == 0
            tick(c, cx, cy, i * 3f, r * (DIAL - if (long) 0.075f else 0.035f), r * (DIAL - 0.004f), PRINT,
                r * (if (long) 0.0052f else 0.0038f))
        }
    }

    private fun indexes(c: Canvas, cx: Float, cy: Float, r: Float, night: Boolean, lume: Int) {
        for (h in 0 until 12) {
            val (inner, outer) = when (h) {
                3, 9 -> 0.655f to 0.73f          // short, beyond the subdials
                else -> 0.545f to 0.67f
            }
            batonIndex(c, cx, cy, h * 30f, r * inner, r * outer, r * 0.036f, night, lume)
        }
        // two lume dots in polished settings under the 12 baton
        for (s in floatArrayOf(-1f, 1f)) {
            val x = cx + s * r * 0.055f; val y = cy - r * 0.507f
            if (!night) { fill.color = SILVER; c.drawCircle(x, y, r * 0.018f, fill) }
            fill.color = lume; c.drawCircle(x, y, r * 0.012f, fill)
        }
    }

    /** Applied index: polished steel frame filled with lume; at night only the lume. */
    private fun batonIndex(c: Canvas, cx: Float, cy: Float, deg: Float, from: Float, to: Float, w: Float, night: Boolean, lume: Int) {
        c.save(); c.rotate(deg, cx, cy)
        if (!night) {
            rect.set(cx - w / 2 + w * 0.08f, cy - to + w * 0.08f, cx + w / 2 + w * 0.08f, cy - from + w * 0.08f)
            fill.color = 0x66000000; c.drawRoundRect(rect, w * 0.15f, w * 0.15f, fill)  // shadow
            rect.set(cx - w / 2, cy - to, cx + w / 2, cy - from)
            fill.color = SILVER; c.drawRoundRect(rect, w * 0.15f, w * 0.15f, fill)
        }
        val inset = w * 0.2f
        rect.set(cx - w / 2 + inset, cy - to + inset, cx + w / 2 - inset, cy - from - inset)
        fill.color = lume; c.drawRect(rect, fill)
        c.restore()
    }

    private fun subdialBase(c: Canvas, x: Float, y: Float, r: Float) {
        val sr = r * SUB_R
        fill.color = 0xFF1A1B1E.toInt(); c.drawCircle(x, y, sr, fill)
        line.color = 0x12FFFFFF; line.strokeWidth = r * 0.0016f // azurage inside the step
        var k = sr * 0.08f
        while (k < sr * 0.62f) { c.drawCircle(x, y, k, line); k += r * 0.006f }
        line.color = 0x30FFFFFF; line.strokeWidth = r * 0.003f   // the step
        c.drawCircle(x, y, sr * 0.62f, line)
        line.color = SILVER; line.strokeWidth = r * 0.0065f       // polished rim
        c.drawCircle(x, y, sr, line)
    }

    /** Text along a circle, flipped in the lower half so it stays upright (as printed). */
    private fun ringText(c: Canvas, s: String, x: Float, y: Float, rad: Float, deg: Float) {
        val a = Math.toRadians(deg.toDouble())
        val px = x + (sin(a) * rad).toFloat(); val py = y - (cos(a) * rad).toFloat()
        val d = ((deg % 360f) + 360f) % 360f
        c.save(); c.rotate(if (d > 90f && d < 270f) d - 180f else d, px, py)
        c.drawText(s, px, py + text.textSize * 0.36f, text)
        c.restore()
    }

    private fun rays(c: Canvas, x: Float, y: Float, sr: Float, r: Float) {
        for (i in 0 until 12) {
            val quarter = i % 3 == 0
            tick(c, x, y, i * 30f, sr * (if (quarter) 0.1f else 0.3f), sr * 0.52f, PRINT, r * 0.0032f)
        }
    }

    /** 3 o'clock: chronograph 12-hour / 60-minute counter, both hands at rest. */
    private fun chronoCounter(c: Canvas, x: Float, y: Float, r: Float, ms: Long = 0) {
        subdialBase(c, x, y, r)
        val sr = r * SUB_R
        for (i in 0 until 60) {
            val big = i % 5 == 0
            if (i % 15 == 0) continue                                  // numerals there
            tick(c, x, y, i * 6f, sr * (if (big) 0.8f else 0.87f), sr * 0.95f, PRINT, r * (if (big) 0.0075f else 0.0028f))
        }
        rays(c, x, y, sr, r)
        text.color = PRINT; text.textSize = r * 0.068f; text.typeface = CONDENSED
        for ((v, deg) in listOf(12 to 0f, 3 to 90f, 6 to 180f, 9 to 270f)) {
            val a = Math.toRadians(deg.toDouble())
            c.drawText(v.toString(), x + (sin(a) * sr * 0.74f).toFloat(), y - (cos(a) * sr * 0.74f).toFloat() + text.textSize * 0.36f, text)
        }
        lance(c, x, y, com.nightstand.clock.Chronograph.hoursDeg(ms), sr * 0.5f, r * 0.026f, r)    // hours (broad)
        lance(c, x, y, com.nightstand.clock.Chronograph.minutesDeg(ms), sr * 0.86f, r * 0.016f, r) // minutes
        hub(c, x, y, r * 0.02f)
    }

    /** Day [d] on the date ring: day 1 (the red slash) sits just right of 12. */
    private fun dateDeg(d: Int) = 9f + (d - 1) * (360f / 31f)

    /** 9 o'clock: date ring around running small seconds; date hand with a red crescent. */
    private fun dateAndSeconds(c: Canvas, x: Float, y: Float, r: Float, f: FaceFrame) {
        subdialBase(c, x, y, r)
        val sr = r * SUB_R
        text.color = PRINT; text.textSize = r * 0.066f; text.typeface = CONDENSED
        for (d in 2..31) {
            if (d % 2 == 1) ringText(c, d.toString(), x, y, sr * 0.8f, dateDeg(d))
            else dot(c, x, y, dateDeg(d), sr * 0.8f, r * 0.0055f, PRINT)
        }
        tick(c, x, y, dateDeg(1), sr * 0.7f, sr * 0.9f, RED, r * 0.006f)   // day 1: red slash
        rays(c, x, y, sr, r)
        // date hand: thin, polished, red crescent-moon tip on the day
        val dDeg = dateDeg(f.time.get(Calendar.DAY_OF_MONTH))
        lance(c, x, y, dDeg, sr * 0.66f, r * 0.01f, r)
        val a = Math.toRadians(dDeg.toDouble()); val sx = sin(a).toFloat(); val sy = -cos(a).toFloat()
        val tx = x + sx * sr * 0.79f; val ty = y + sy * sr * 0.79f
        line.color = RED; line.strokeWidth = r * 0.011f; line.strokeCap = Paint.Cap.ROUND
        rect.set(tx - r * 0.034f, ty - r * 0.034f, tx + r * 0.034f, ty + r * 0.034f)
        c.drawArc(rect, dDeg + 10f, 200f, false, line)
        line.strokeCap = Paint.Cap.BUTT
        // running small seconds: 8-beat sweep
        if (f.showSeconds) {
            val s = AnalogClock.secondDegrees(f.time.get(Calendar.SECOND), f.time.get(Calendar.MILLISECOND), f.sweep)
            lance(c, x, y, s, sr * 0.6f, r * 0.014f, r)
        }
        hub(c, x, y, r * 0.02f)
    }

    private fun hub(c: Canvas, x: Float, y: Float, rad: Float) {
        fill.color = SILVER; c.drawCircle(x, y, rad, fill)
        fill.color = 0xFF6E737A.toInt(); c.drawCircle(x, y, rad * 0.45f, fill)
    }

    /** Lunar age in days (0 = new moon), from a reference new moon and the synodic month. */
    fun lunarAge(ms: Long): Double {
        val age = (ms - NEW_MOON_2000) / 86_400_000.0 % SYNODIC
        return if (age < 0) age + SYNODIC else age
    }
    private const val NEW_MOON_2000 = 947_182_440_000L // 2000-01-06 18:14 UTC
    private const val SYNODIC = 29.530588853

    /** Moonphase aperture: a wide dome; two cloud-humps along the bottom; the moon travels between. */
    private fun moonWindow(c: Canvas, cx: Float, cy: Float, r: Float, t: Calendar) {
        val x = cx; val y = cy + r * MOON_Y
        val w = r * MOON_W; val h = r * MOON_H
        val top = y - h / 2; val bottom = y + h / 2
        val hr = r * 0.07f; val hx = r * 0.135f                   // humps: radius, offset from centre
        path.reset()
        rect.set(x - w / 2, top, x + w / 2, bottom + h * 0.9f)
        path.arcTo(rect, 180f, 180f, false)                        // dome, left → right
        path.lineTo(x + hx + hr, bottom)
        rect.set(x + hx - hr, bottom - hr, x + hx + hr, bottom + hr)
        path.arcTo(rect, 0f, -180f, false)                         // right hump
        path.lineTo(x - hx + hr, bottom)
        rect.set(x - hx - hr, bottom - hr, x - hx + hr, bottom + hr)
        path.arcTo(rect, 0f, -180f, false)                         // left hump
        path.lineTo(x - w / 2, bottom)
        path.close()
        c.save(); c.clipPath(path)
        fill.shader = skyShader; c.drawRect(x - w, top - h, x + w, bottom + h, fill); fill.shader = null
        for ((sx, sy, s) in STARS) {
            fill.color = 0xDDFFFFFF.toInt(); val px = x + sx * w / 2; val py = y + sy * h / 2
            c.drawCircle(px, py, r * s, fill)
            if (s >= 0.0035f) { // the brightest sparkle with a cross
                line.color = 0x88FFFFFF.toInt(); line.strokeWidth = r * 0.0015f
                c.drawLine(px - r * s * 3, py, px + r * s * 3, py, line); c.drawLine(px, py - r * s * 3, px, py + r * s * 3, line)
            }
        }
        val mr = r * 0.097f
        val p = (lunarAge(t.timeInMillis) / SYNODIC).toFloat()     // 0 new … 0.5 full … 1 new
        val travel = w + 2 * mr
        val mx = x - travel / 2 + p * travel
        val my = top + h * 0.56f
        moon(c, mx, my, mr); moon(c, mx - travel, my, mr)
        c.restore()
        line.color = 0xFF5A5E64.toInt(); line.strokeWidth = r * 0.004f
        c.drawPath(path, line)
        text.color = PRINT; text.textSize = r * 0.036f
        c.drawText("15", cx, cy + r * 0.165f + text.textSize * 0.36f, text)
        c.drawText("0", cx - r * 0.28f, cy + r * 0.34f + text.textSize * 0.36f, text)
        c.drawText("29½", cx + r * 0.27f, cy + r * 0.33f + text.textSize * 0.36f, text)
    }

    private fun moon(c: Canvas, x: Float, y: Float, mr: Float) {
        if (mr != moonShaderR) {
            moonShaderR = mr
            moonShader = RadialGradient(-mr * 0.2f, -mr * 0.25f, mr * 1.3f,
                intArrayOf(0xFFF0EFEA.toInt(), 0xFFC9C7C1.toInt(), 0xFF8A8883.toInt()), floatArrayOf(0f, 0.65f, 1f), Shader.TileMode.CLAMP)
        }
        c.save(); c.translate(x, y)
        fill.shader = moonShader; c.drawCircle(0f, 0f, mr, fill); fill.shader = null
        for ((dx, dy, s) in MARIA) { fill.color = 0x26504E49; c.drawCircle(dx * mr, dy * mr, s * mr, fill) }
        for ((dx, dy, s) in CRATERS) {
            fill.color = 0x1C000000; c.drawCircle(dx * mr + s * mr * 0.2f, dy * mr + s * mr * 0.2f, s * mr, fill)
            fill.color = 0x30FFFFFF; c.drawCircle(dx * mr, dy * mr, s * mr * 0.75f, fill)
        }
        c.restore()
    }

    private val STARS = listOf(Triple(-0.72f, -0.05f, 0.004f), Triple(-0.55f, -0.45f, 0.0025f), Triple(-0.4f, 0.1f, 0.0035f),
        Triple(-0.3f, -0.7f, 0.002f), Triple(-0.18f, -0.25f, 0.0025f), Triple(-0.6f, 0.4f, 0.002f), Triple(-0.85f, 0.35f, 0.002f),
        Triple(0.05f, -0.82f, 0.002f), Triple(0.25f, -0.62f, 0.003f), Triple(0.5f, -0.4f, 0.0025f), Triple(0.68f, -0.1f, 0.004f),
        Triple(0.82f, 0.3f, 0.002f), Triple(0.38f, -0.85f, 0.002f), Triple(-0.12f, -0.55f, 0.0018f), Triple(0.6f, 0.35f, 0.0018f))
    // Seas as seen from the north: Imbrium/Serenitatis/Tranquillitatis upper half, Procellarum to the left.
    private val MARIA = listOf(Triple(-0.32f, -0.28f, 0.28f), Triple(-0.5f, 0.05f, 0.3f), Triple(0.12f, -0.38f, 0.2f),
        Triple(0.28f, -0.12f, 0.22f), Triple(0.45f, -0.3f, 0.12f), Triple(-0.15f, -0.05f, 0.16f), Triple(-0.35f, 0.38f, 0.14f),
        Triple(-0.1f, -0.5f, 0.12f), Triple(0.05f, 0.2f, 0.1f))
    private val CRATERS = listOf(Triple(0.1f, 0.62f, 0.07f), Triple(-0.55f, 0.05f, 0.05f), Triple(0.5f, -0.4f, 0.04f),
        Triple(-0.2f, 0.45f, 0.035f), Triple(0.62f, 0.25f, 0.03f), Triple(-0.65f, -0.35f, 0.03f), Triple(0.3f, 0.05f, 0.025f))

    private fun mainHands(c: Canvas, cx: Float, cy: Float, r: Float, t: Calendar, night: Boolean, lume: Int) {
        val min = t.get(Calendar.MINUTE) + t.get(Calendar.SECOND) / 60f
        val hr = t.get(Calendar.HOUR) + min / 60f
        sword(c, cx, cy, hr * 30f, r * 0.44f, r * 0.045f, r, night, lume)
        sword(c, cx, cy, min * 6f, r * 0.69f, r * 0.037f, r, night, lume)
        if (!night) {
            fill.color = SILVER; c.drawCircle(cx, cy, r * 0.055f, fill)
            fill.color = 0xFF2A2B2E.toInt(); c.drawCircle(cx, cy, r * 0.038f, fill)
        }
    }

    /** Sword hand: centre ridge (lit/shaded halves), long pointed tip, lume inlay; at night only the inlay. */
    private fun sword(c: Canvas, cx: Float, cy: Float, deg: Float, len: Float, w: Float, r: Float, night: Boolean, lume: Int) {
        c.save(); c.rotate(deg, cx, cy)
        val tip = cy - len; val shoulder = cy - len + w * 1.9f; val base = cy + r * 0.05f
        if (!night) {
            path.reset()
            path.moveTo(cx, tip); path.lineTo(cx - w / 2, shoulder); path.lineTo(cx - w * 0.36f, base); path.lineTo(cx, base); path.close()
            fill.color = SILVER; c.drawPath(path, fill)
            path.reset()
            path.moveTo(cx, tip); path.lineTo(cx + w / 2, shoulder); path.lineTo(cx + w * 0.36f, base); path.lineTo(cx, base); path.close()
            fill.color = SHADE; c.drawPath(path, fill)
        }
        path2.reset() // lume inlay: from near the shoulder down to the inner third
        path2.moveTo(cx, shoulder - w * 0.9f)
        path2.lineTo(cx - w * 0.27f, shoulder)
        path2.lineTo(cx - w * 0.22f, cy - r * 0.1f)
        path2.lineTo(cx + w * 0.22f, cy - r * 0.1f)
        path2.lineTo(cx + w * 0.27f, shoulder)
        path2.close()
        fill.color = lume; c.drawPath(path2, fill)
        c.restore()
    }

    /** Chronograph seconds (at rest at 12): thin, hollow lozenge before a red tip, short tail. */
    private fun chronoSeconds(c: Canvas, cx: Float, cy: Float, r: Float, deg: Float = 0f) {
        c.save(); c.rotate(deg, cx, cy)
        line.color = SILVER; line.strokeWidth = r * 0.0065f
        c.drawLine(cx, cy + r * 0.17f, cx, cy - r * 0.6f, line)
        path.reset() // hollow lozenge
        path.moveTo(cx, cy - r * 0.6f); path.lineTo(cx - r * 0.016f, cy - r * 0.63f)
        path.lineTo(cx, cy - r * 0.665f); path.lineTo(cx + r * 0.016f, cy - r * 0.63f); path.close()
        line.strokeWidth = r * 0.005f; c.drawPath(path, line)
        line.color = RED; line.strokeWidth = r * 0.0065f
        c.drawLine(cx, cy - r * 0.665f, cx, cy - r * 0.715f, line)
        c.restore()
        fill.color = SILVER; c.drawCircle(cx, cy, r * 0.03f, fill)
        fill.color = 0xFF6E737A.toInt(); c.drawCircle(cx, cy, r * 0.011f, fill)
    }

    /** Small pointed lance (subdial and date hands). */
    private fun lance(c: Canvas, x: Float, y: Float, deg: Float, len: Float, w: Float, r: Float) {
        c.save(); c.rotate(deg, x, y)
        path.reset()
        path.moveTo(x, y - len); path.lineTo(x - w / 2, y - len * 0.75f); path.lineTo(x - w * 0.3f, y + r * 0.02f)
        path.lineTo(x + w * 0.3f, y + r * 0.02f); path.lineTo(x + w / 2, y - len * 0.75f); path.close()
        fill.color = SILVER; c.drawPath(path, fill)
        c.restore()
    }

    private fun tick(c: Canvas, cx: Float, cy: Float, deg: Float, from: Float, to: Float, color: Int, width: Float) {
        val a = Math.toRadians(deg.toDouble())
        val s = sin(a).toFloat(); val co = -cos(a).toFloat()
        line.color = color; line.strokeWidth = width
        c.drawLine(cx + s * from, cy + co * from, cx + s * to, cy + co * to, line)
    }

    private fun dot(c: Canvas, cx: Float, cy: Float, deg: Float, at: Float, rad: Float, color: Int) {
        val a = Math.toRadians(deg.toDouble())
        fill.color = color
        c.drawCircle(cx + (sin(a) * at).toFloat(), cy - (cos(a) * at).toFloat(), rad, fill)
    }
}
