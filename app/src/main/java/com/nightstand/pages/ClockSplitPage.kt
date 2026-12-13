package com.nightstand.pages

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextPaint
import android.text.format.DateFormat
import com.nightstand.AnalogClock
import com.nightstand.BurnIn
import com.nightstand.Fonts
import com.nightstand.Prefs
import com.nightstand.clock.ClockOverlay
import java.util.Calendar
import java.util.Locale

/**
 * The iOS StandBy two-widget layout: clock on the left, something else on the
 * right. Subclasses draw only the right side ([drawRight]); the clock follows
 * the analog/digital setting. Burn-in shift applies to both halves.
 */
abstract class ClockSplitPage(context: Context, data: DisplayData) : Page(context, data) {
    override val needsSeconds get() =
        (Prefs.clockStyle(context) == Prefs.ClockStyle.ANALOG && showSecondHand) || timerTicking || chronoTicking
    override val sweepSeconds get() =
        (Prefs.clockStyle(context) == Prefs.ClockStyle.ANALOG && showSecondHand && Prefs.sweepSeconds(context)) || chronoTicking

    /** Most of the width the clock may take; it is normally height-limited. */
    protected open val maxClockFraction = 0.46f

    private val digit = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.heavy; textAlign = Paint.Align.CENTER }
    private val date = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.bold; textAlign = Paint.Align.CENTER }

    /** The content area (right of the clock, or left of it with "clock on the right"), before burn-in shift. */
    protected val rightRect = RectF()
    protected var shiftX = 0f; protected var shiftY = 0f

    override fun onDraw(c: Canvas) {
        val p = palette
        c.drawColor(p.background)
        val now = Calendar.getInstance()
        val (sx, sy) = BurnIn.shiftAt(now.timeInMillis, dp(8f))
        shiftX = sx; shiftY = sy
        c.save(); c.translate(sx, sy)
        val w = width.toFloat(); val h = height.toFloat()
        val pad = dp(14f)
        val gap = dp(22f)
        // Clock hugs the left edge and the right pane starts right after it
        // (user feedback: half the empty space, bigger right pane). The clock
        // is sized by the screen height, capped at [maxClockFraction] of width.
        val clockRight: Float   // width of the clock column, measured from its outer edge
        val extras = clockExtras()
        val onRight = Prefs.clockOnRight(context)

        if (Prefs.clockStyle(context) == Prefs.ClockStyle.ANALOG) {
            val face = com.nightstand.clock.faces.ClockFaces.forMode(context, p.night)
            // a plain dial: r = min(h/2 − pad, (w·frac − 2·pad)/2), as before; a whole watch
            // takes its case and crown into account, so the right pane keeps its room
            val fit = com.nightstand.clock.faces.FaceLayout.fit(face.extentLeft, face.extentRight,
                w * maxClockFraction - 2 * pad, h - 2 * pad)
            val r = fit.r
            val cx = if (onRight) w - pad - fit.width + fit.cxFromLeft else pad + fit.cxFromLeft
            face.draw(c, com.nightstand.clock.faces.FaceFrame(cx, h / 2, r, now, p, showSecondHand, sweepSeconds,
                resources.displayMetrics.density, com.nightstand.clock.Chronograph.elapsed(), com.nightstand.clock.Chronograph.running)) { cv ->
                ClockOverlay.drawAnalog(context, cv, cx, h / 2, r * face.markRing, now, p, extras)
            }
            clockCx = cx + sx; clockCy = h / 2 + sy; clockR = r
            drawChronoReadout(c, cx, h / 2, r)
            clockRight = pad + fit.width
        } else {
            clockR = 0f
            val is24 = DateFormat.is24HourFormat(context)
            val time = DateFormat.format(if (is24) "HH:mm" else "h:mm", now).toString()
            digit.color = p.primary
            digit.textAlign = Paint.Align.LEFT
            digit.textSize = 100f
            // Size for the widest time so the pane doesn't jump as digits change.
            digit.textSize = minOf(100f * (w * maxClockFraction - pad) / digit.measureText("00:00"), h * 0.42f)
            val fm = digit.fontMetrics
            val statusSize = digit.textSize * 0.15f
            val extraH = ClockOverlay.digitalHeight(extras, statusSize)
            val base = h / 2 - (fm.ascent + fm.descent) / 2 - dp(8f) - extraH / 2
            val colW = digit.measureText(if (is24) "00:00" else "00:00".substring(1))
            val x0 = if (onRight) w - pad - colW else pad
            c.drawText(time, x0, base, digit)
            date.color = p.accent; date.textSize = digit.textSize * 0.17f
            date.textAlign = Paint.Align.LEFT
            val dateY = base + fm.descent + date.textSize * 1.2f
            c.drawText(
                DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEMMMd"), now).toString(),
                x0 + dp(4f), dateY, date
            )
            ClockOverlay.drawDigital(context, c, x0 + dp(4f), dateY + dp(2f), w * maxClockFraction, statusSize, p, extras)
            clockRight = pad + colW
        }
        if (onRight) rightRect.set(pad, pad, w - clockRight - gap, h - pad)
        else rightRect.set(clockRight + gap, pad, w - pad, h - pad)
        if (ClockOverlay.bigCountdownActive(context, extras.timer, p.night, extras.now)) {
            ClockOverlay.drawBigCountdown(c, rightRect, p, extras.timer!!, extras.now)
        } else drawRight(c, rightRect, now)
        c.restore()
    }

    protected abstract fun drawRight(c: Canvas, r: RectF, now: Calendar)
}
