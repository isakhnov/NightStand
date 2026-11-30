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
 * A black-dial moonphase chronograph, drawn procedurally after the owner's
 * Speedmaster Moonphase (calibre 9904), measured from reference photos. No
 * brand names or logos (public repository).
 *
 * All sizes are fractions of r = the bezel's outer radius:
 *  - black ceramic bezel 0.82–1.0 with a grey tachymeter scale (60 at 12, 240 at 3);
 *  - polished steel flange 0.80–0.82; black sun-brushed dial inside;
 *  - minute track with 1/5 s divisions; long lumed batons (short at 3 and 9,
 *    a baton and two dots at 12);
 *  - 9 o'clock: date ring 1–31 (odd numerals, dots for even days, red mark at
 *    31|1) around running small seconds; date hand with a red crescent tip;
 *  - 3 o'clock: chronograph 12-hour / 60-minute counter, at rest;
 *  - 6 o'clock: moonphase window (dome with two "cloud" humps, stars, 0 · 15 · 29½),
 *    showing today's real lunar age;
 *  - centre: leaf hands with lume, chronograph seconds parked at 12 (red tip).
 * Night: the watch in the dark — only the lume (hands, indexes, dots) glows,
 * in the night colour.
 */
object MoonphaseChronoFace : ClockFace {
    override val id = "moonphase_chrono"
    override val title = "Moonphase chrono"
    override val subtitle = "Black dial, tachymeter bezel, live moon at 6, date and small seconds at 9"
    /** Alarm/timer marks sit on the dial's outer minute track, inside the flange. */
    override val markRing get() = DIAL

    private const val BEZEL_IN = 0.82f
    private const val DIAL = 0.80f
    private const val SUB_D = 0.38f       // subdial centre distance
    private const val SUB_R = 0.205f      // subdial radius
    private const val MOON_Y = 0.30f      // moon window centre below centre
    private const val MOON_W = 0.36f
    private const val MOON_H = 0.17f

    private val SILVER = 0xFFDADDE1.toInt()
    private val STEEL = 0xFF8F959C.toInt()
    private val GREY = 0xFFA3A7AD.toInt()
    private val LUME = 0xFFEDEFE6.toInt()
    private val PRINT = 0xFFE8E9EC.toInt()
    private val RED = 0xFFC8202A.toInt()
    private val DIAL_BLACK = 0xFF101113.toInt()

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
    private var moonShader: Shader? = null
    private var moonShaderR = 0f

    /** Tachymeter values printed on the bezel (each at 21600 / v degrees). */
    private val TACHY = intArrayOf(500, 400, 350, 300, 260, 240, 220, 200, 190, 180, 170, 160, 150, 140, 130, 120, 110, 100, 90, 85, 80, 75, 70, 65)

    // --- day -----------------------------------------------------------------------

    override fun drawDay(c: Canvas, f: FaceFrame, overlay: ((Canvas) -> Unit)?) {
        val cx = f.cx; val cy = f.cy; val r = f.r
        shaders(cx, cy, r)
        bezel(c, cx, cy, r)
        fill.shader = flangeShader; c.drawCircle(cx, cy, r * BEZEL_IN, fill)
        fill.shader = dialShader; c.drawCircle(cx, cy, r * DIAL, fill)
        fill.shader = sheenShader; c.drawCircle(cx, cy, r * DIAL, fill); fill.shader = null
        minuteTrack(c, cx, cy, r)
        indexes(c, cx, cy, r, night = false, lume = LUME)
        moonWindow(c, cx, cy + r * MOON_Y, r, f.time)
        chronoCounter(c, cx + r * SUB_D, cy, r)
        dateAndSeconds(c, cx - r * SUB_D, cy, r, f)
        overlay?.invoke(c)
        mainHands(c, cx, cy, r, f.time, night = false, lume = LUME)
        chronoSeconds(c, cx, cy, r)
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
        dialShader = RadialGradient(cx, cy, r * DIAL, intArrayOf(0xFF1A1B1E.toInt(), DIAL_BLACK, 0xFF0A0A0C.toInt()),
            floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP)
        val n = 36 // sun-brush: faint alternating sectors
        sheenShader = SweepGradient(cx, cy, IntArray(n + 1) { if (it % 2 == 0) 0x0CFFFFFF else 0x00FFFFFF }, null)
        flangeShader = SweepGradient(cx, cy, intArrayOf(0xFF6C7177.toInt(), 0xFFD9DCE0.toInt(), 0xFF7C8187.toInt(),
            0xFFE6E8EB.toInt(), 0xFF6C7177.toInt()), null)
    }

    private fun bezel(c: Canvas, cx: Float, cy: Float, r: Float) {
        fill.color = 0xFF0A0A0B.toInt(); c.drawCircle(cx, cy, r, fill)
        line.color = 0xFF4A4D52.toInt(); line.strokeWidth = r * 0.008f
        c.drawCircle(cx, cy, r * 0.996f, line)
        text.color = GREY; text.typeface = Fonts.semibold
        val tr = r * 0.895f
        text.textSize = r * 0.06f
        // numbers stand upright, as on the real bezel (only the word follows the arc)
        fun upright(s: String, deg: Float) {
            val a = Math.toRadians(deg.toDouble())
            c.drawText(s, cx + (sin(a) * tr).toFloat(), cy - (cos(a) * tr).toFloat() + text.textSize * 0.36f, text)
        }
        upright("60", 0f)
        for (v in TACHY) {
            val deg = 21600f / v
            upright(v.toString(), deg)
            dot(c, cx, cy, deg, r * 0.968f, r * 0.009f, GREY)
        }
        dot(c, cx, cy, 0f, r * 0.968f, r * 0.009f, GREY)
        text.textSize = r * 0.05f
        for ((i, ch) in "TACHYMÈTRE".withIndex()) {
            c.save(); c.rotate(9f + i * 2.75f, cx, cy)
            c.drawText(ch.toString(), cx, cy - tr + text.textSize * 0.36f, text)
            c.restore()
        }
        // ticks every second from 60 down to 100 (0–36 s), as on the bezel
        for (s in 37..59) tick(c, cx, cy, s * 6f, r * 0.955f, r * 0.985f, GREY, r * 0.005f)
    }

    private fun minuteTrack(c: Canvas, cx: Float, cy: Float, r: Float) {
        for (i in 0 until 300) {
            val deg = i * 1.2f
            val (len, w) = when {
                i % 25 == 0 -> 0.075f to 0.008f
                i % 5 == 0 -> 0.06f to 0.0055f
                else -> 0.03f to 0.003f
            }
            tick(c, cx, cy, deg, r * (DIAL - 0.008f - len), r * (DIAL - 0.008f), PRINT, r * w)
        }
    }

    private fun indexes(c: Canvas, cx: Float, cy: Float, r: Float, night: Boolean, lume: Int) {
        for (h in 0 until 12) {
            val deg = h * 30f
            val (inner, outer) = when (h) {
                3, 9 -> 0.615f to 0.69f          // short, beyond the subdials
                else -> 0.56f to 0.69f
            }
            batonIndex(c, cx, cy, deg, r * inner, r * outer, r * 0.034f, night, lume)
        }
        // two lume dots under the 12 baton
        for (s in floatArrayOf(-1f, 1f)) {
            val x = cx + s * r * 0.04f; val y = cy - r * 0.525f
            if (!night) { fill.color = SILVER; c.drawCircle(x, y, r * 0.0135f, fill) }
            fill.color = lume; c.drawCircle(x, y, r * 0.0085f, fill)
        }
    }

    private fun batonIndex(c: Canvas, cx: Float, cy: Float, deg: Float, from: Float, to: Float, w: Float, night: Boolean, lume: Int) {
        c.save(); c.rotate(deg, cx, cy)
        if (!night) {
            rect.set(cx - w / 2, cy - to, cx + w / 2, cy - from)
            fill.color = STEEL; c.drawRoundRect(rect, w * 0.2f, w * 0.2f, fill)
            rect.set(cx - w / 2, cy - to, cx, cy - from)
            fill.color = SILVER; c.drawRect(rect, fill) // faceted: lit half
        }
        rect.set(cx - w * 0.28f, cy - to + w * 0.28f, cx + w * 0.28f, cy - from - w * 0.28f)
        fill.color = lume; c.drawRect(rect, fill)
        c.restore()
    }

    private fun subdialBase(c: Canvas, x: Float, y: Float, r: Float) {
        val sr = r * SUB_R
        fill.color = 0xFF141518.toInt(); c.drawCircle(x, y, sr, fill)
        line.color = 0x10FFFFFF; line.strokeWidth = r * 0.0018f // azurage
        var k = sr * 0.1f
        while (k < sr * 0.97f) { c.drawCircle(x, y, k, line); k += r * 0.0065f }
        line.color = SILVER; line.strokeWidth = r * 0.007f        // polished rim
        c.drawCircle(x, y, sr, line)
    }

    /** 3 o'clock: chronograph 12-hour / 60-minute counter, both hands at rest. */
    private fun chronoCounter(c: Canvas, x: Float, y: Float, r: Float) {
        subdialBase(c, x, y, r)
        val sr = r * SUB_R
        for (i in 0 until 60) {
            val big = i % 5 == 0
            tick(c, x, y, i * 6f, sr * (if (big) 0.84f else 0.89f), sr * 0.96f, PRINT, r * (if (big) 0.0045f else 0.0025f))
        }
        for (i in 0 until 12) if (i % 3 != 0) tick(c, x, y, i * 30f, sr * 0.36f, sr * 0.6f, PRINT, r * 0.004f)
        tick(c, x, y, 0f, sr * 0.12f, sr * 0.4f, PRINT, r * 0.0025f)
        text.color = PRINT; text.textSize = r * 0.062f; text.typeface = Fonts.semibold
        for ((v, deg) in listOf(12 to 0f, 3 to 90f, 6 to 180f, 9 to 270f)) {
            val a = Math.toRadians(deg.toDouble())
            c.drawText(v.toString(), x + (sin(a) * sr * 0.68f).toFloat(), y - (cos(a) * sr * 0.68f).toFloat() + text.textSize * 0.36f, text)
        }
        lance(c, x, y, 0f, sr * 0.5f, r * 0.016f, r)    // hours
        lance(c, x, y, 0f, sr * 0.88f, r * 0.012f, r)   // minutes
        fill.color = SILVER; c.drawCircle(x, y, r * 0.014f, fill)
    }

    /** 9 o'clock: date ring around running small seconds; date hand with a red crescent. */
    private fun dateAndSeconds(c: Canvas, x: Float, y: Float, r: Float, f: FaceFrame) {
        subdialBase(c, x, y, r)
        val sr = r * SUB_R
        text.color = PRINT; text.textSize = r * 0.042f; text.typeface = Fonts.semibold
        for (d in 1..31) {
            val deg = (d - 1) / 31f * 360f
            val a = Math.toRadians(deg.toDouble())
            val px = x + (sin(a) * sr * 0.78f).toFloat(); val py = y - (cos(a) * sr * 0.78f).toFloat()
            if (d % 2 == 1) {
                c.save(); c.rotate(deg, px, py)
                c.drawText(d.toString(), px, py + text.textSize * 0.36f, text)
                c.restore()
            } else { fill.color = PRINT; c.drawCircle(px, py, r * 0.0045f, fill) }
        }
        // red mark between 31 and 1
        tick(c, x, y, 360f - 360f / 62f, sr * 0.66f, sr * 0.92f, RED, r * 0.004f)
        // small-seconds rays
        for (i in 0 until 12) tick(c, x, y, i * 30f, sr * (if (i % 3 == 0) 0.1f else 0.28f), sr * 0.58f, PRINT, r * 0.0035f)
        // date hand: polished, red crescent-moon tip on the day
        val dDeg = (f.time.get(Calendar.DAY_OF_MONTH) - 1) / 31f * 360f
        lance(c, x, y, dDeg, sr * 0.55f, r * 0.009f, r)
        val a = Math.toRadians(dDeg.toDouble()); val sx = sin(a).toFloat(); val sy = -cos(a).toFloat()
        val tx = x + sx * sr * 0.66f; val ty = y + sy * sr * 0.66f
        line.color = RED; line.strokeWidth = r * 0.008f; line.strokeCap = Paint.Cap.ROUND
        rect.set(tx - r * 0.022f, ty - r * 0.022f, tx + r * 0.022f, ty + r * 0.022f)
        c.drawArc(rect, dDeg + 20f, 230f, false, line)
        line.strokeCap = Paint.Cap.BUTT
        // running small seconds: 8-beat sweep
        if (f.showSeconds) {
            val s = AnalogClock.secondDegrees(f.time.get(Calendar.SECOND), f.time.get(Calendar.MILLISECOND), f.sweep)
            lance(c, x, y, s, sr * 0.6f, r * 0.011f, r)
        }
        fill.color = SILVER; c.drawCircle(x, y, r * 0.014f, fill)
    }

    /** Lunar age in days (0 = new moon), from a reference new moon and the synodic month. */
    fun lunarAge(ms: Long): Double {
        val age = (ms - NEW_MOON_2000) / 86_400_000.0 % SYNODIC
        return if (age < 0) age + SYNODIC else age
    }
    private const val NEW_MOON_2000 = 947_182_440_000L // 2000-01-06 18:14 UTC
    private const val SYNODIC = 29.530588853

    /** Moonphase aperture: a dome above, two cloud-humps below; the moon travels along it. */
    private fun moonWindow(c: Canvas, x: Float, y: Float, r: Float, t: Calendar) {
        val w = r * MOON_W; val h = r * MOON_H
        val top = y - h / 2; val bottom = y + h / 2
        // Classic aperture: a dome, and along the bottom two "cloud" humps the size
        // of the moon, at ± w/3, leaving a moon-wide gap in the middle.
        val mr = w / 6
        path.reset()
        rect.set(x - w / 2, top, x + w / 2, bottom + h)
        path.arcTo(rect, 180f, 180f, false)                         // dome, left → right
        rect.set(x + w / 3 - mr, bottom - mr, x + w / 3 + mr, bottom + mr)
        path.arcTo(rect, 0f, -180f, false)                          // right hump (bulges up)
        path.lineTo(x - w / 3 + mr, bottom)
        rect.set(x - w / 3 - mr, bottom - mr, x - w / 3 + mr, bottom + mr)
        path.arcTo(rect, 0f, -180f, false)                          // left hump
        path.close()
        c.save(); c.clipPath(path)
        fill.color = 0xFF0B1020.toInt(); c.drawRect(x - w, top - h, x + w, bottom + h, fill) // night-blue sky
        fill.color = 0xCCFFFFFF.toInt()
        for ((sx, sy, s) in STARS) c.drawCircle(x + sx * w / 2, y + sy * h / 2, r * s, fill)
        // the disc carries two moons: new (p=0) under the left hump, full (p=0.5) centred
        val p = (lunarAge(t.timeInMillis) / SYNODIC).toFloat()
        val travel = 2 * w / 3 * 2                                   // hump to hump and on: one moon per lunation
        val mx = x - travel / 2 + p * travel
        val my = bottom - mr * 0.55f
        moon(c, mx, my, mr); moon(c, mx - travel, my, mr); moon(c, mx + travel, my, mr)
        c.restore()
        line.color = 0xFF3A3D42.toInt(); line.strokeWidth = r * 0.004f
        c.drawPath(path, line)
        text.color = PRINT; text.textSize = r * 0.034f
        c.drawText("0", x - w / 2 - r * 0.01f, bottom + text.textSize * 0.9f, text)
        c.drawText("29½", x + w / 2 + r * 0.025f, bottom + text.textSize * 0.9f, text)
        c.drawText("15", x, top - r * 0.018f, text)
    }

    private fun moon(c: Canvas, x: Float, y: Float, mr: Float) {
        if (mr != moonShaderR) {
            moonShaderR = mr
            moonShader = RadialGradient(-mr * 0.25f, -mr * 0.3f, mr * 1.35f,
                intArrayOf(0xFFEDEBE6.toInt(), 0xFFBEBCB6.toInt(), 0xFF8E8C87.toInt()), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        }
        c.save(); c.translate(x, y)
        fill.shader = moonShader; c.drawCircle(0f, 0f, mr, fill); fill.shader = null
        for ((dx, dy, s) in MARIA) { fill.color = 0x3A4A4844; c.drawCircle(dx * mr, dy * mr, s * mr, fill) }
        for ((dx, dy, s) in CRATERS) { fill.color = 0x55FFFFFF; c.drawCircle(dx * mr, dy * mr, s * mr, fill) }
        c.restore()
    }

    private val STARS = listOf(Triple(-0.62f, -0.15f, 0.004f), Triple(-0.38f, -0.55f, 0.003f), Triple(-0.15f, -0.2f, 0.0025f),
        Triple(0.2f, -0.6f, 0.0035f), Triple(0.45f, -0.25f, 0.003f), Triple(0.7f, -0.05f, 0.0025f), Triple(0.05f, -0.75f, 0.0025f),
        Triple(-0.8f, 0.25f, 0.0025f), Triple(0.82f, 0.3f, 0.003f), Triple(0.3f, 0.1f, 0.002f))
    private val MARIA = listOf(Triple(-0.3f, -0.25f, 0.3f), Triple(0.15f, -0.35f, 0.24f), Triple(0.05f, 0.1f, 0.3f),
        Triple(-0.4f, 0.3f, 0.16f), Triple(0.42f, 0.2f, 0.14f), Triple(-0.1f, -0.55f, 0.1f))
    private val CRATERS = listOf(Triple(0.1f, 0.62f, 0.07f), Triple(-0.55f, 0.05f, 0.05f), Triple(0.5f, -0.4f, 0.04f))

    private fun mainHands(c: Canvas, cx: Float, cy: Float, r: Float, t: Calendar, night: Boolean, lume: Int) {
        val min = t.get(Calendar.MINUTE) + t.get(Calendar.SECOND) / 60f
        val hr = t.get(Calendar.HOUR) + min / 60f
        leaf(c, cx, cy, hr * 30f, r * 0.43f, r * 0.05f, r, night, lume)
        leaf(c, cx, cy, min * 6f, r * 0.69f, r * 0.042f, r, night, lume)
    }

    /** Leaf hand: faceted (lit/shaded halves), pointed tip, lume inlay; at night only the inlay. */
    private fun leaf(c: Canvas, cx: Float, cy: Float, deg: Float, len: Float, w: Float, r: Float, night: Boolean, lume: Int) {
        c.save(); c.rotate(deg, cx, cy)
        val tip = cy - len; val shoulder = cy - len + w * 1.3f; val base = cy + r * 0.04f
        if (!night) {
            path.reset()
            path.moveTo(cx, tip); path.lineTo(cx - w / 2, shoulder); path.lineTo(cx - w * 0.32f, base); path.lineTo(cx, base); path.close()
            fill.color = SILVER; c.drawPath(path, fill)
            path.reset()
            path.moveTo(cx, tip); path.lineTo(cx + w / 2, shoulder); path.lineTo(cx + w * 0.32f, base); path.lineTo(cx, base); path.close()
            fill.color = STEEL; c.drawPath(path, fill)
        }
        // lume inlay: tapered strip from near the tip to a third of the way in
        path2.reset()
        path2.moveTo(cx, tip + w * 0.55f)
        path2.lineTo(cx - w * 0.24f, shoulder + w * 0.1f)
        path2.lineTo(cx - w * 0.18f, cy - r * 0.11f)
        path2.lineTo(cx + w * 0.18f, cy - r * 0.11f)
        path2.lineTo(cx + w * 0.24f, shoulder + w * 0.1f)
        path2.close()
        fill.color = lume; c.drawPath(path2, fill)
        c.restore()
        if (!night) { fill.color = SILVER; c.drawCircle(cx, cy, r * 0.035f, fill) }
    }

    /** Chronograph seconds at rest: thin, red tip, lozenge counterweight, at 12. */
    private fun chronoSeconds(c: Canvas, cx: Float, cy: Float, r: Float) {
        line.color = SILVER; line.strokeWidth = r * 0.0065f
        c.drawLine(cx, cy + r * 0.16f, cx, cy - r * 0.66f, line)
        line.color = RED; c.drawLine(cx, cy - r * 0.66f, cx, cy - r * 0.76f, line)
        path.reset() // lozenge counterweight
        path.moveTo(cx, cy + r * 0.09f); path.lineTo(cx - r * 0.014f, cy + r * 0.12f)
        path.lineTo(cx, cy + r * 0.155f); path.lineTo(cx + r * 0.014f, cy + r * 0.12f); path.close()
        fill.color = SILVER; c.drawPath(path, fill)
        fill.color = SILVER; c.drawCircle(cx, cy, r * 0.026f, fill)
        fill.color = 0xFF55595F.toInt(); c.drawCircle(cx, cy, r * 0.009f, fill)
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
