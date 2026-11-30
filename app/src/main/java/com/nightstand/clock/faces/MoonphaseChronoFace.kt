package com.nightstand.clock.faces

import android.graphics.Canvas
import android.graphics.Color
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
 * DRAFT — a black-dial moonphase chronograph, drawn procedurally after the
 * owner's Speedmaster Moonphase (calibre 9904). No brand names or logos.
 *
 * Layout (from Omega's description; sizes are estimates until checked against
 * photos): black ceramic bezel with a silver tachymeter scale; black sun-brushed
 * dial; 3 o'clock = chronograph 60-min/12-h counter (at rest); 6 = moonphase
 * window (live lunar age); 9 = running small seconds + date hand with a red
 * crescent tip over 1–31; centre = hours, minutes and the chronograph seconds
 * hand parked at 12. Night: only the lume (hands and indexes) glows, in the
 * night colour.
 */
object MoonphaseChronoFace : ClockFace {
    override val id = "moonphase_chrono"
    override val title = "Moonphase chrono"
    override val subtitle = "Black dial, tachymeter bezel, live moon at 6, date and small seconds at 9"
    /** Alarm/timer marks sit on the dial's outer minute track, inside the bezel. */
    override val markRing get() = DIAL

    // Proportions of r (estimates).
    private const val DIAL = 0.84f          // dial edge (bezel outside)
    private const val SUB_R = 0.165f        // subdial radius
    private const val SUB_D = 0.47f         // subdial centre distance
    private const val MOON_Y = 0.43f        // moon window centre below centre

    private val SILVER = 0xFFD5D8DC.toInt()
    private val STEEL = 0xFF9EA3A9.toInt()
    private val LUME = 0xFFE9EDDC.toInt()
    private val PRINT = 0xFFE6E7EA.toInt()
    private val CRESCENT_RED = 0xFFD8262E.toInt()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.semibold; textAlign = Paint.Align.CENTER }
    private val path = Path()
    private val rect = RectF()

    // Shaders depend on size/position: rebuilt only when those change.
    private var shaderKey = 0f
    private var dialShader: Shader? = null
    private var sheenShader: Shader? = null

    private val TACHY = intArrayOf(500, 400, 300, 250, 200, 175, 150, 125, 110, 100, 90, 80, 70, 60)

    // --- day -----------------------------------------------------------------------

    override fun drawDay(c: Canvas, f: FaceFrame, overlay: ((Canvas) -> Unit)?) {
        val cx = f.cx; val cy = f.cy; val r = f.r
        shaders(cx, cy, r)
        bezel(c, cx, cy, r)
        // dial: near-black with a faint radial sun-brush sheen
        fill.shader = dialShader; c.drawCircle(cx, cy, r * DIAL, fill)
        fill.shader = sheenShader; c.drawCircle(cx, cy, r * DIAL, fill); fill.shader = null
        minuteTrack(c, cx, cy, r, PRINT)
        indexes(c, cx, cy, r, night = false, color = SILVER)
        chronoCounter(c, cx + r * SUB_D, cy, r)
        moonWindow(c, cx, cy + r * MOON_Y, r, f.time)
        secondsAndDate(c, cx - r * SUB_D, cy, r, f)
        overlay?.invoke(c)
        mainHands(c, cx, cy, r, f.time, night = false, color = SILVER)
        // chronograph seconds: at rest at 12, thin, long counterweight
        line.color = SILVER; line.strokeWidth = r * 0.008f
        c.drawLine(cx, cy + r * 0.2f, cx, cy - r * 0.80f, line)
        fill.color = SILVER; c.drawCircle(cx, cy, r * 0.028f, fill)
        fill.color = 0xFF2A2B2E.toInt(); c.drawCircle(cx, cy, r * 0.011f, fill)
    }

    // --- night: only the lume glows ------------------------------------------------

    override fun drawNight(c: Canvas, f: FaceFrame, overlay: ((Canvas) -> Unit)?) {
        val cx = f.cx; val cy = f.cy; val r = f.r
        val lume = f.palette.red
        // the faintest hint of the dial edge, so the face has a shape
        line.color = f.palette.redAlpha(28); line.strokeWidth = r * 0.006f
        c.drawCircle(cx, cy, r * DIAL, line)
        indexes(c, cx, cy, r, night = true, color = lume)
        overlay?.invoke(c)
        mainHands(c, cx, cy, r, f.time, night = true, color = lume)
    }

    // --- parts ---------------------------------------------------------------------

    private fun shaders(cx: Float, cy: Float, r: Float) {
        val key = cx * 31 + cy * 17 + r
        if (key == shaderKey) return
        shaderKey = key
        dialShader = RadialGradient(cx, cy, r * DIAL, intArrayOf(0xFF17181B.toInt(), 0xFF0C0D0F.toInt()), null, Shader.TileMode.CLAMP)
        // sun-brush: alternating faint light/dark sectors from the centre
        val n = 24
        sheenShader = SweepGradient(cx, cy, IntArray(n + 1) { if (it % 2 == 0) 0x10FFFFFF else 0x00FFFFFF }, null)
    }

    private fun bezel(c: Canvas, cx: Float, cy: Float, r: Float) {
        fill.color = 0xFF0B0B0D.toInt(); c.drawCircle(cx, cy, r, fill)
        line.color = 0xFF3A3C40.toInt(); line.strokeWidth = r * 0.012f
        c.drawCircle(cx, cy, r * 0.995f, line)
        c.drawCircle(cx, cy, r * (DIAL + 0.012f), line)
        // tachymeter: value v at 3600/v seconds → (21600 / v)°
        text.color = STEEL; text.textSize = r * 0.052f; text.typeface = Fonts.semibold
        val tr = r * 0.905f
        for (v in TACHY) {
            val deg = 21600f / v
            c.save(); c.rotate(deg, cx, cy)
            c.drawText(v.toString(), cx, cy - tr + text.textSize * 0.36f, text)
            c.restore()
            tick(c, cx, cy, deg, r * 0.965f, r * 0.99f, STEEL, r * 0.008f)
        }
        // finer ticks between 60 s and 20 s on the scale (every second of the 60–180 range)
        for (s in 7..59) tick(c, cx, cy, s * 6f, r * 0.975f, r * 0.99f, STEEL, r * 0.004f)
    }

    private fun minuteTrack(c: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        // 1/5 s divisions: 300 fine ticks, longer at each second, longest at 5 s
        for (i in 0 until 300) {
            val deg = i * 1.2f
            val (len, w) = when {
                i % 25 == 0 -> 0.055f to 0.009f
                i % 5 == 0 -> 0.03f to 0.006f
                else -> 0.016f to 0.0035f
            }
            tick(c, cx, cy, deg, r * (DIAL - 0.012f - len), r * (DIAL - 0.012f), color, r * w)
        }
    }

    private fun indexes(c: Canvas, cx: Float, cy: Float, r: Float, night: Boolean, color: Int) {
        for (h in 0 until 12) {
            val deg = h * 30f
            val inner = r * 0.62f; val outer = r * 0.755f
            val w = r * (if (h == 0) 0.05f else 0.036f)
            if (night) {
                tick(c, cx, cy, deg, inner + w * 0.3f, outer - w * 0.3f, color, w * 0.55f)
            } else {
                // applied faceted baton: polished body, lume inlay
                line.strokeCap = Paint.Cap.ROUND
                tick(c, cx, cy, deg, inner, outer, color, w)
                tick(c, cx, cy, deg, inner + w * 0.3f, outer - w * 0.3f, LUME, w * 0.55f)
                line.strokeCap = Paint.Cap.BUTT
            }
        }
    }

    private fun subdialBase(c: Canvas, x: Float, y: Float, r: Float) {
        val sr = r * SUB_R
        fill.color = 0xFF141518.toInt(); c.drawCircle(x, y, sr, fill)
        // azurage: fine concentric rings
        line.color = 0x14FFFFFF; line.strokeWidth = r * 0.002f
        var k = sr * 0.15f
        while (k < sr) { c.drawCircle(x, y, k, line); k += r * 0.008f }
        line.color = 0xFF2B2D31.toInt(); line.strokeWidth = r * 0.005f
        c.drawCircle(x, y, sr, line)
    }

    private fun chronoCounter(c: Canvas, x: Float, y: Float, r: Float) {
        subdialBase(c, x, y, r)
        val sr = r * SUB_R
        for (i in 0 until 60) {
            val big = i % 5 == 0
            tick(c, x, y, i * 6f, sr * (if (big) 0.80f else 0.87f), sr * 0.95f, PRINT, r * (if (big) 0.005f else 0.0025f))
        }
        text.color = PRINT; text.textSize = r * 0.045f
        for ((v, deg) in listOf(15 to 90f, 30 to 180f, 45 to 270f, 60 to 0f)) {
            val a = Math.toRadians(deg.toDouble())
            c.drawText(v.toString(), x + (sin(a) * sr * 0.62f).toFloat(), y - (cos(a) * sr * 0.62f).toFloat() + text.textSize * 0.36f, text)
        }
        // inner 12-hour track: small dots
        fill.color = STEEL
        for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0)
            c.drawCircle(x + (sin(a) * sr * 0.33f).toFloat(), y - (cos(a) * sr * 0.33f).toFloat(), r * 0.0035f, fill)
        }
        // both hands at rest (chronograph not running)
        line.color = SILVER; line.strokeWidth = r * 0.009f; line.strokeCap = Paint.Cap.ROUND
        c.drawLine(x, y + sr * 0.15f, x, y - sr * 0.45f, line)   // hours (short)
        line.strokeWidth = r * 0.006f
        c.drawLine(x, y + sr * 0.2f, x, y - sr * 0.9f, line)     // minutes
        line.strokeCap = Paint.Cap.BUTT
        fill.color = SILVER; c.drawCircle(x, y, r * 0.016f, fill)
    }

    private fun secondsAndDate(c: Canvas, x: Float, y: Float, r: Float, f: FaceFrame) {
        subdialBase(c, x, y, r)
        val sr = r * SUB_R
        // 1–31 date scale (odd numbers printed, ticks for all)
        text.color = PRINT; text.textSize = r * 0.026f
        for (d in 1..31) {
            val deg = (d - 1) / 31f * 360f
            tick(c, x, y, deg, sr * 0.88f, sr * 0.96f, PRINT, r * 0.0025f)
            if (d % 2 == 1 && d != 31) {
                val a = Math.toRadians(deg.toDouble())
                c.drawText(d.toString(), x + (sin(a) * sr * 0.72f).toFloat(), y - (cos(a) * sr * 0.72f).toFloat() + text.textSize * 0.36f, text)
            }
        }
        // inner seconds marks
        for (i in 0 until 12) tick(c, x, y, i * 30f, sr * 0.40f, sr * 0.48f, STEEL, r * 0.003f)
        // date hand: polished, red crescent-moon tip
        val day = f.time.get(Calendar.DAY_OF_MONTH)
        val dDeg = (day - 1) / 31f * 360f
        line.color = SILVER; line.strokeWidth = r * 0.006f
        val a = Math.toRadians(dDeg.toDouble()); val sx = sin(a).toFloat(); val sy = -cos(a).toFloat()
        c.drawLine(x - sx * sr * 0.15f, y - sy * sr * 0.15f, x + sx * sr * 0.62f, y + sy * sr * 0.62f, line)
        val tx = x + sx * sr * 0.72f; val ty = y + sy * sr * 0.72f
        fill.color = CRESCENT_RED; c.drawCircle(tx, ty, r * 0.018f, fill)
        fill.color = 0xFF141518.toInt(); c.drawCircle(tx + sx * r * 0.008f - sy * r * 0.006f, ty + sy * r * 0.008f + sx * r * 0.006f, r * 0.015f, fill)
        // running small seconds (sweeps 8 beats/s)
        if (f.showSeconds) {
            val sDeg = AnalogClock.secondDegrees(f.time.get(Calendar.SECOND), f.time.get(Calendar.MILLISECOND), f.sweep)
            val b = Math.toRadians(sDeg.toDouble()); val bx = sin(b).toFloat(); val by = -cos(b).toFloat()
            line.color = 0xFFF2F3F5.toInt(); line.strokeWidth = r * 0.006f
            c.drawLine(x - bx * sr * 0.2f, y - by * sr * 0.2f, x + bx * sr * 0.9f, y + by * sr * 0.9f, line)
        }
        fill.color = SILVER; c.drawCircle(x, y, r * 0.016f, fill)
    }

    /** Lunar age in days (0 = new moon), from a reference new moon and the synodic month. */
    fun lunarAge(ms: Long): Double {
        val age = (ms - NEW_MOON_2000) / 86_400_000.0 % SYNODIC
        return if (age < 0) age + SYNODIC else age
    }
    private const val NEW_MOON_2000 = 947_182_440_000L // 2000-01-06 18:14 UTC
    private const val SYNODIC = 29.530588853

    private fun moonWindow(c: Canvas, x: Float, y: Float, r: Float, t: Calendar) {
        val w = r * 0.34f; val h = r * 0.16f
        val mr = h * 0.42f
        rect.set(x - w / 2, y - h / 2, x + w / 2, y + h / 2)
        c.save()
        path.reset(); path.addRoundRect(rect, h / 2, h / 2, Path.Direction.CW)
        c.clipPath(path)
        fill.color = 0xFF07080C.toInt(); c.drawRect(rect, fill)        // night sky
        // a few stars
        fill.color = 0x99FFFFFF.toInt()
        for ((sx, sy) in STARS) c.drawCircle(x + sx * w / 2, y + sy * h / 2, r * 0.0035f, fill)
        // the disc carries two moons; full moon centred at lunar age 14.77
        val p = (lunarAge(t.timeInMillis) / SYNODIC).toFloat()       // 0..1
        val travel = w + mr * 2                                     // one moon crosses per lunation
        // new moon (p=0) hidden at the left edge, full (p=0.5) centred, then out to the right
        val mx = x - travel / 2 + p * travel
        moon(c, mx, y + h * 0.08f, mr)
        moon(c, mx - travel, y + h * 0.08f, mr)
        c.restore()
        // the two "humps" that eclipse the moon at the window's lower corners
        fill.color = 0xFF111215.toInt()
        c.drawCircle(x - w / 2, y + h * 0.08f, mr * 1.02f, fill)
        c.drawCircle(x + w / 2, y + h * 0.08f, mr * 1.02f, fill)
        line.color = 0xFF2B2D31.toInt(); line.strokeWidth = r * 0.004f
        c.drawRoundRect(rect, h / 2, h / 2, line)
        // lunar-age arc printing: 0 … 29½
        text.color = PRINT; text.textSize = r * 0.026f
        c.drawText("0", x - w / 2 - r * 0.025f, y - h * 0.25f, text)
        c.drawText("29½", x + w / 2 + r * 0.04f, y - h * 0.25f, text)
    }

    private var moonShader: Shader? = null
    private var moonShaderR = 0f

    private fun moon(c: Canvas, x: Float, y: Float, mr: Float) {
        if (mr != moonShaderR) { // built once per size, drawn translated
            moonShaderR = mr
            moonShader = RadialGradient(-mr * 0.3f, -mr * 0.3f, mr * 1.4f,
                intArrayOf(0xFFE4E2DC.toInt(), 0xFFB9B7B1.toInt(), 0xFF8D8B86.toInt()), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        }
        c.save(); c.translate(x, y)
        fill.shader = moonShader; c.drawCircle(0f, 0f, mr, fill); fill.shader = null
        c.restore()
        // maria and craters (fixed pattern)
        for ((dx, dy, s) in MARIA) { fill.color = 0x40575550; c.drawCircle(x + dx * mr, y + dy * mr, s * mr, fill) }
    }

    private val STARS = listOf(-0.7f to -0.5f, -0.35f to 0.4f, 0.1f to -0.6f, 0.45f to 0.3f, 0.75f to -0.35f, -0.05f to 0.55f)
    private val MARIA = listOf(Triple(-0.25f, -0.2f, 0.32f), Triple(0.2f, -0.35f, 0.22f), Triple(0.05f, 0.15f, 0.28f),
        Triple(-0.35f, 0.35f, 0.14f), Triple(0.4f, 0.25f, 0.12f), Triple(-0.05f, -0.55f, 0.08f))

    private fun mainHands(c: Canvas, cx: Float, cy: Float, r: Float, t: Calendar, night: Boolean, color: Int) {
        val min = t.get(Calendar.MINUTE) + t.get(Calendar.SECOND) / 60f
        val hr = t.get(Calendar.HOUR) + min / 60f
        baton(c, cx, cy, hr * 30f, r * 0.48f, r * 0.05f, r, night, color)
        baton(c, cx, cy, min * 6f, r * 0.74f, r * 0.042f, r, night, color)
        if (!night) { fill.color = SILVER; c.drawCircle(cx, cy, r * 0.04f, fill) }
    }

    /** Faceted baton: two polished halves (light/dark) with a lume inlay; at night only the inlay. */
    private fun baton(c: Canvas, cx: Float, cy: Float, deg: Float, len: Float, w: Float, r: Float, night: Boolean, color: Int) {
        c.save(); c.rotate(deg, cx, cy)
        val tail = r * 0.08f
        if (!night) {
            path.reset()
            path.moveTo(cx, cy - len - w * 0.6f); path.lineTo(cx - w / 2, cy - len); path.lineTo(cx - w / 2, cy + tail); path.lineTo(cx, cy + tail); path.close()
            fill.color = color; c.drawPath(path, fill)
            path.reset()
            path.moveTo(cx, cy - len - w * 0.6f); path.lineTo(cx + w / 2, cy - len); path.lineTo(cx + w / 2, cy + tail); path.lineTo(cx, cy + tail); path.close()
            fill.color = STEEL; c.drawPath(path, fill)
        }
        // lume inlay along the outer part
        rect.set(cx - w * 0.26f, cy - len + w * 0.15f, cx + w * 0.26f, cy - r * 0.12f)
        fill.color = if (night) color else LUME
        c.drawRoundRect(rect, w * 0.2f, w * 0.2f, fill)
        c.restore()
    }

    private fun tick(c: Canvas, cx: Float, cy: Float, deg: Float, from: Float, to: Float, color: Int, width: Float) {
        val a = Math.toRadians(deg.toDouble())
        val s = sin(a).toFloat(); val co = -cos(a).toFloat()
        line.color = color; line.strokeWidth = width
        c.drawLine(cx + s * from, cy + co * from, cx + s * to, cy + co * to, line)
    }

    @Suppress("unused") private val keepColor = Color.BLACK
}
