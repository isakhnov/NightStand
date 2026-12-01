package com.nightstand.pages

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.text.TextPaint
import android.view.HapticFeedbackConstants
import com.nightstand.Fonts
import com.nightstand.photos.KenBurns
import com.nightstand.photos.PhotoLibrary
import com.nightstand.photos.smart.SmartPhotos
import java.util.Calendar

/**
 * Clock left, photo right. Each photo starts as the whole original fitted in
 * the panel, zooms to fill it, then pans across the cropped part
 * ([KenBurns]); then crossfades to the next one.
 *
 * Which photo comes next is [SmartPhotos]' job: random when Smart selection is
 * off (or its model is missing), otherwise scored, learned and one per burst.
 *
 * By day, swiping DOWN on the photo hides it ("junk, never again"; similar ones
 * too) with an Undo toast; brightness is then dragged on the clock half. At
 * night there is no swipe-to-hide (a sleepy hand shouldn't teach it anything).
 *
 * Night: Nightstand switches to Clock + weather when night begins; if the
 * user swipes back here, photos show normally in full colour, dimmed with the
 * clock by the window's night brightness (red monochrome didn't work).
 */
class PhotosPage(context: Context, data: DisplayData) : ClockSplitPage(context, data) {
    companion object {
        const val ID = "clock_photos"
        private const val ZOOM_MS = 12_000L
        private const val DAY_MS = 45_000L
        private const val FADE_MS = 1_200L
        private const val QUICK_FADE_MS = 300L
        const val ZOOM_HOLD_MS = 60_000L
        private const val FALL_MS = 180L
        const val TOAST_MS = 6_000L
        const val LIKE_TOAST_MS = 2_500L
        const val LIKE_PINK = 0xFFFF4D6A.toInt()
        /** Heart at full strength after a touch, then fades back to [HEART_FAINT]. */
        const val HEART_SHOW_MS = 3_000L
        const val HEART_FADE_MS = 600L
        const val HEART_FAINT = 0.3f

        /** Pure: heart opacity [HEART_SHOW_MS] after a touch fading to faint. */
        fun heartAlpha(now: Long, until: Long): Float = when {
            now <= until - HEART_FADE_MS -> 1f
            now >= until -> HEART_FAINT
            else -> HEART_FAINT + (1f - HEART_FAINT) * (until - now) / HEART_FADE_MS.toFloat()
        }
        /** A photo can't be swiped away in its first moments (you must have seen it). */
        const val GUARD_MS = 600L
        const val COMMIT_FRACTION = 0.35f
        const val FLING_DP_S = 1_200f

        /**
         * Pure: what a vertical swipe on the photo does. [f] = drag / photo height
         * (+ down), [vyDp] = release speed. 1 = junk (down), -1 = skip (up), 0 = back.
         */
        fun swipeOutcome(f: Float, vyDp: Float): Int = when {
            f >= COMMIT_FRACTION || (vyDp >= FLING_DP_S && f >= 0.1f) -> 1
            f <= -COMMIT_FRACTION || (vyDp <= -FLING_DP_S && f <= -0.1f) -> -1
            else -> 0
        }
    }
    override val pageId = ID

    private val engine get() = SmartPhotos.get(context)
    private var cur: Bitmap? = null
    private var curId = -1L
    private var prev: Bitmap? = null
    private var shownAt = 0L
    private var fadeMs = FADE_MS
    private var panDir = 1
    private var loading = false
    private var active = false
    private var message: String? = null

    // swipe-out
    private var dragDy = 0f
    private var settle: ValueAnimator? = null
    private var falling: Bitmap? = null
    private var fallFrom = 0f
    private var fallStart = 0L
    private var fallPan = ZOOM_MS
    /** +1 falls down (junk), -1 flies up (skip). */
    private var fallDir = 1

    /** [skip]: swiped up ("not this one again") rather than down ("junk"). */
    private class Toast(val labelId: Long, val mediaId: Long, val bitmap: Bitmap, val until: Long, val smart: Boolean,
                        val skip: Boolean = false, val like: Boolean? = null)

    // Pinch zoom on the photo (1–4×, about the fingers). The photo holds while zoomed; back to normal
    // (and the slideshow resumes) by pinching back in, double-tapping the photo, or after a minute untouched.
    // The first pinch freezes the slow pan/zoom where it is. Spreading zooms in (to 4×); pinching
    // in zooms out, back to the whole photo as it first appeared (the fitted start of the pan).
    private var userZoom = 1f
    private var zoomFx = 0f; private var zoomFy = 0f
    private var zoomTouchedAt = 0L
    private var lastPhotoTap = -1_000_000L
    private var frozenT = -1L                                   // pan time held while zoomed; -1 = not zoomed
    private val zoomed get() = frozenT >= 0
    internal val zoom get() = userZoom
    private fun kb(b: Bitmap, t: Long) = KenBurns.frame(b.width, b.height, rightRect.width(), rightRect.height(), t, ZOOM_MS, DAY_MS, panDir)
    /** The zoom (below 1) at which the photo is back to its start: the whole photo, fitted. */
    internal fun minZoom(): Float {
        val b = cur ?: return 1f
        if (!zoomed || rightRect.isEmpty) return 1f
        return (kb(b, 0).scale / kb(b, frozenT).scale).coerceAtMost(1f)
    }
    private fun unzoom() {
        if (!zoomed) return
        val atStart = userZoom <= minZoom() + 0.02f
        // Resume the slideshow: from the very start if zoomed all the way out, else where it froze.
        shownAt = SystemClock.uptimeMillis() - (if (atStart) 0L else frozenT)
        frozenT = -1L; userZoom = 1f; invalidate()
    }
    private fun clearZoom() { frozenT = -1L; userZoom = 1f }

    override fun onPinch(scale: Float, fx: Float, fy: Float): Boolean {
        if (cur == null) return false
        val lx = fx - shiftX; val ly = fy - shiftY
        val now = SystemClock.uptimeMillis()
        if (!zoomed) {
            if (!rightRect.contains(lx, ly)) return false
            zoomFx = lx; zoomFy = ly; userZoom = 1f
            frozenT = (now - shownAt).coerceAtLeast(0L)
        }
        userZoom = (userZoom * scale).coerceIn(minZoom(), 4f)
        zoomTouchedAt = now
        invalidate()
        return true
    }

    // heart (like): faint by day, full while touched, fades back
    private var curLiked = false
    private var heartUntil = 0L
    private val heartRect = RectF()
    private val heartPath = Path()
    private val heartPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var toast: Toast? = null
    private val toastRect = RectF()
    private val undoRect = RectF()

    private val bmpPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val msg = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.bold }
    private val toastBg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val toastText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.semibold }
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val clip = Path()

    /** Preview/test: show [b] as if loaded [ageMs] ago ([mediaId] makes it swipeable). */
    internal fun showForPreview(b: Bitmap, ageMs: Long, mediaId: Long = -1) {
        cur = b; curId = mediaId; prev = null; shownAt = SystemClock.uptimeMillis() - ageMs; curLiked = false; clearZoom()
    }

    internal val currentId get() = curId
    internal val toastLabel get() = toast?.labelId

    override fun onShown() {
        active = true
        engine.pageShown(palette.night)
        if (cur == null) next() else invalidate()
    }

    override fun onHidden() {
        active = false
        engine.pageHidden()
    }

    override fun onTick() {
        engine.night = palette.night
        val period = DAY_MS
        if (zoomed && SystemClock.uptimeMillis() - zoomTouchedAt > ZOOM_HOLD_MS) unzoom()
        if (cur != null && !zoomed && SystemClock.uptimeMillis() - shownAt > period) next()
        if (toast != null && SystemClock.uptimeMillis() > toast!!.until) toast = null
        invalidate()
    }

    private fun next(quick: Boolean = false) {
        if (loading) return
        loading = true
        val panelMax = (maxOf(width, height) * 1.2f).toInt().coerceIn(1200, 2600)
        engine.night = palette.night
        val t0 = SystemClock.uptimeMillis()
        engine.next(panelMax) { pick ->
            loading = false
            com.nightstand.WatcherService.log("photo " + (pick?.let {
                "id=${it.id} ${it.bitmap.width}x${it.bitmap.height} ${it.bitmap.config} smart=${it.smart}"
            } ?: "none") + " in ${SystemClock.uptimeMillis() - t0} ms ${com.nightstand.Telemetry.mem()}")
            message = when {
                !PhotoLibrary.isGranted(context) -> "Allow photos in Nightstand setup"
                pick == null && cur == null -> "No photos found for this source"
                else -> null
            }
            if (pick != null) {
                prev = cur; cur = pick.bitmap; curId = pick.id; curLiked = pick.liked; clearZoom()
                fadeMs = if (quick) QUICK_FADE_MS else FADE_MS
                shownAt = SystemClock.uptimeMillis(); panDir = -panDir
            }
            invalidate()
        }
    }

    // --- swipe down to hide -------------------------------------------------------

    private fun inPhotoPane(x: Float, y: Float) = rightRect.contains(x - shiftX, y - shiftY)

    override fun verticalDragTarget(x: Float, y: Float): DragTarget {
        if (!inPhotoPane(x, y)) return DragTarget.BRIGHTNESS // the clock half
        return when {
            palette.night -> DragTarget.NONE // decision: no swipe-to-hide at night
            zoomed -> DragTarget.NONE // zoomed in: no accidental hide/skip
            cur == null || curId < 0 -> DragTarget.NONE
            y < dp(32f) -> DragTarget.NONE // system-bar reveal zone
            SystemClock.uptimeMillis() - shownAt < GUARD_MS -> DragTarget.NONE
            else -> DragTarget.PAGE
        }
    }

    override fun verticalDragHint() = "Brightness: drag on the clock"

    override fun onVerticalDrag(dy: Float) {
        settle?.cancel()
        // Follows the finger both ways: down = junk, up = "not this one again".
        dragDy = dy
        invalidate()
    }

    override fun onVerticalDragEnd(dy: Float, vyDp: Float, cancelled: Boolean) {
        when (if (cancelled) 0 else swipeOutcome(dy / rightRect.height().coerceAtLeast(1f), vyDp)) {
            1 -> hideCurrent()
            -1 -> skipCurrent()
            else -> springBack()
        }
    }

    private fun springBack() {
        settle?.cancel()
        settle = ValueAnimator.ofFloat(dragDy, 0f).apply {
            duration = 200
            addUpdateListener { dragDy = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    /** The heart shows by day on a real photo (not at night: no photo gestures then). */
    private fun heartVisible() = !palette.night && cur != null && curId >= 0

    private fun toggleLike() {
        val id = curId; val bmp = cur ?: return
        val on = !curLiked
        curLiked = on
        heartUntil = SystemClock.uptimeMillis() + HEART_SHOW_MS
        performHapticFeedback(if (on) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK)
        engine.like(id, on)
        toast = Toast(-1, id, bmp, SystemClock.uptimeMillis() + LIKE_TOAST_MS, smart = false, like = on)
        invalidate(); postInvalidateDelayed(LIKE_TOAST_MS + 50)
    }

    private fun skipCurrent() {
        val id = curId; val bmp = cur ?: return
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) // lighter than junk
        falling = bmp; fallFrom = dragDy; fallStart = SystemClock.uptimeMillis(); fallDir = -1
        fallPan = SystemClock.uptimeMillis() - shownAt
        dragDy = 0f
        cur = null; prev = null; curId = -1
        engine.skip(id) { label ->
            toast = Toast(label, id, bmp, SystemClock.uptimeMillis() + TOAST_MS, smart = false, skip = true)
            invalidate()
            postInvalidateDelayed(TOAST_MS + 50)
        }
        next(quick = true)
        invalidate()
    }

    private fun hideCurrent() {
        val id = curId; val bmp = cur ?: return
        performHapticFeedback(HapticFeedbackConstants.CONFIRM)
        falling = bmp; fallFrom = dragDy; fallStart = SystemClock.uptimeMillis(); fallDir = 1
        fallPan = SystemClock.uptimeMillis() - shownAt
        dragDy = 0f
        cur = null; prev = null; curId = -1
        val smart = engine.smartActive()
        engine.hide(id) { label ->
            toast = Toast(label, id, bmp, SystemClock.uptimeMillis() + TOAST_MS, smart)
            invalidate()
            postInvalidateDelayed(TOAST_MS + 50)
        }
        next(quick = true)
        invalidate()
    }

    override fun onTapAt(x: Float, y: Float): Boolean {
        if (chronoTap(x, y)) return true
        val lx = x - shiftX; val ly = y - shiftY
        val now = SystemClock.uptimeMillis()
        if (heartVisible() && heartRect.contains(lx, ly)) { toggleLike(); return true }
        if (zoomed && rightRect.contains(lx, ly)) {          // zoomed: double-tap the photo to go back
            zoomTouchedAt = now
            if (tapEventTime - lastPhotoTap < MULTI_TAP_MS) { lastPhotoTap = -1_000_000L; unzoom(); return true }
            lastPhotoTap = tapEventTime
        }
        // Any touch on the photo brings the heart to full view for a moment (the tap still brightens).
        if (heartVisible() && rightRect.contains(lx, ly)) { heartUntil = now + HEART_SHOW_MS; invalidate() }
        val t = toast ?: return false
        if (SystemClock.uptimeMillis() > t.until) { toast = null; return false }
        if (!undoRect.contains(x - shiftX, y - shiftY)) return toastRect.contains(x - shiftX, y - shiftY)
        engine.undo(t.labelId)
        toast = null
        // Put the same photo back on screen.
        prev = cur; cur = t.bitmap; curId = t.mediaId
        fadeMs = QUICK_FADE_MS; shownAt = SystemClock.uptimeMillis(); clearZoom()
        invalidate()
        return true
    }

    // --- drawing --------------------------------------------------------------------

    override fun drawRight(c: Canvas, r: RectF, now: Calendar) {
        val radius = dp(22f)
        val bmp = cur
        val upNow = SystemClock.uptimeMillis()
        clip.reset(); clip.addRoundRect(r, radius, radius, Path.Direction.CW)
        // Photos stay in full colour at night (red monochrome didn't work); the
        // window's night brightness dims them together with the clock.
        bmpPaint.colorFilter = null

        if (bmp == null && falling == null) {
            msg.color = palette.secondary; msg.textSize = dp(18f)
            c.drawText(message ?: "Loading photos…", r.left + dp(16f), r.centerY(), msg)
            drawToast(c, r, upNow)
            return
        }
        c.save(); c.clipPath(clip)
        if (bmp != null) {
            val t = upNow - shownAt
            val fade = (t.toFloat() / fadeMs).coerceIn(0f, 1f)
            prev?.let { if (fade < 1f) drawPhoto(c, it, r, Long.MAX_VALUE / 4, -panDir, 255) }
            // Swipe feedback: the photo follows the finger, shrinks, tilts and dims.
            val f = (dragDy / r.height()).coerceIn(-1f, 1f)
            val af = kotlin.math.abs(f)
            c.save()
            if (dragDy != 0f) {
                c.translate(0f, dragDy)
                val s = 1f - 0.2f * af
                c.rotate(5f * f, r.centerX(), r.centerY())
                c.scale(s, s, r.centerX(), r.centerY())
            }
            val alpha = (fade * 255 * (1f - 0.3f * af)).toInt()
            if (!zoomed) drawPhoto(c, bmp, r, t, panDir, alpha)
            else if (userZoom >= 1f) {
                c.scale(userZoom, userZoom, zoomFx, zoomFy)
                drawPhoto(c, bmp, r, frozenT, panDir, alpha)
            } else {                                            // zoomed out: towards the fitted start
                val f1 = kb(bmp, frozenT); val f0 = kb(bmp, 0)
                val lo = minZoom()
                val k = if (lo >= 1f) 0f else ((1f - userZoom) / (1f - lo)).coerceIn(0f, 1f)
                drawFrame(c, bmp, r, KenBurns.Frame(f1.scale + (f0.scale - f1.scale) * k,
                    f1.left + (f0.left - f1.left) * k, f1.top + (f0.top - f1.top) * k), alpha)
            }
            c.restore()
            if (fade >= 1f) prev = null
        }
        falling?.let { fb ->
            val p = ((upNow - fallStart).toFloat() / FALL_MS).coerceIn(0f, 1f)
            if (p >= 1f) falling = null
            else {
                c.save()
                c.translate(0f, fallFrom + (fallDir * r.height() - fallFrom) * p)
                c.rotate(fallDir * 5f * (0.35f + 0.65f * p), r.centerX(), r.centerY())
                c.scale(0.8f, 0.8f, r.centerX(), r.centerY())
                drawPhoto(c, fb, r, fallPan, -panDir, ((1f - p) * 200).toInt())
                c.restore()
            }
        }
        c.restore()
        if (bmp == null) {
            msg.color = palette.secondary; msg.textSize = dp(18f)
            c.drawText("Next photo…", r.left + dp(16f), r.centerY(), msg)
        }
        if (heartVisible() && dragDy == 0f) drawHeart(c, r, upNow)
        drawToast(c, r, upNow)

        val animating = active && (upNow - shownAt < DAY_MS || falling != null)
        if (animating) postInvalidateDelayed(if (falling != null || upNow - shownAt < fadeMs) 16 else 66) // 15 fps pan (power)
    }

    /** Top-right of the photo: outline (not liked) or filled pink; faint until touched. */
    private fun drawHeart(c: Canvas, r: RectF, upNow: Long) {
        val a = heartAlpha(upNow, heartUntil)
        val cx = r.right - dp(34f); val cy = r.top + dp(34f)
        heartRect.set(cx - dp(30f), cy - dp(30f), cx + dp(30f), cy + dp(30f)) // generous touch target
        heartPaint.style = Paint.Style.FILL; heartPaint.color = 0x66000000; heartPaint.alpha = (0x66 * a).toInt()
        c.drawCircle(cx, cy, dp(22f), heartPaint)
        val s = dp(10f)
        val y = cy + dp(1f)
        heartPath.reset()
        heartPath.moveTo(cx, y + s * 0.9f)
        heartPath.cubicTo(cx - s * 1.6f, y - s * 0.1f, cx - s * 0.9f, y - s * 1.35f, cx, y - s * 0.45f)
        heartPath.cubicTo(cx + s * 0.9f, y - s * 1.35f, cx + s * 1.6f, y - s * 0.1f, cx, y + s * 0.9f)
        heartPath.close()
        if (curLiked) { heartPaint.style = Paint.Style.FILL; heartPaint.color = LIKE_PINK }
        else { heartPaint.style = Paint.Style.STROKE; heartPaint.strokeWidth = dp(2.2f); heartPaint.color = 0xFFFFFFFF.toInt() }
        heartPaint.alpha = (255 * a).toInt()
        c.drawPath(heartPath, heartPaint)
        if (upNow < heartUntil) postInvalidateDelayed(if (upNow > heartUntil - HEART_FADE_MS) 33 else heartUntil - HEART_FADE_MS - upNow)
    }

    private fun drawToast(c: Canvas, r: RectF, upNow: Long) {
        val t = toast ?: return
        if (upNow > t.until) { toast = null; return }
        val night = palette.night
        val text = when {
            t.like == true -> if (com.nightstand.Prefs.likeSyncGallery(context)) "Liked · shows more often · ★ in Gallery" else "Liked · shows more often"
            t.like == false -> "Like removed"
            t.skip -> "Won't show this one again"
            t.smart -> "Hidden · similar photos won't show"
            else -> "Hidden · won't show again"
        }
        val h = dp(48f)
        toastText.textSize = dp(15f)
        val canUndo = t.like == null // a like is undone with the heart itself
        val undoW = if (canUndo) toastText.measureText("Undo") + dp(24f) else 0f
        val iconW = if (night) 0f else dp(30f)
        val w = minOf(r.width() - dp(24f), dp(20f) + iconW + toastText.measureText(text) + dp(14f) + undoW + dp(8f))
        toastRect.set(r.centerX() - w / 2, r.top + dp(14f), r.centerX() + w / 2, r.top + dp(14f) + h)
        if (canUndo) undoRect.set(toastRect.right - undoW - dp(8f), toastRect.top + dp(7f), toastRect.right - dp(8f), toastRect.bottom - dp(7f))
        else undoRect.set(toastRect.right - dp(8f), toastRect.top, toastRect.right - dp(8f), toastRect.top)
        if (night) {
            toastBg.style = Paint.Style.FILL; toastBg.color = 0xFF000000.toInt()
            c.drawRoundRect(toastRect, h / 2, h / 2, toastBg)
            toastBg.style = Paint.Style.STROKE; toastBg.strokeWidth = dp(1.5f); toastBg.color = palette.redAlpha(160)
            c.drawRoundRect(toastRect, h / 2, h / 2, toastBg)
            toastBg.style = Paint.Style.FILL
        } else {
            toastBg.style = Paint.Style.FILL; toastBg.color = 0xEB1C1C1F.toInt()
            c.drawRoundRect(toastRect, h / 2, h / 2, toastBg)
            val cx = toastRect.left + dp(26f); val cy = toastRect.centerY()
            if (t.like != null) { // small heart
                val s = dp(7.5f); val y = cy + dp(1f)
                heartPath.reset()
                heartPath.moveTo(cx, y + s * 0.9f)
                heartPath.cubicTo(cx - s * 1.6f, y - s * 0.1f, cx - s * 0.9f, y - s * 1.35f, cx, y - s * 0.45f)
                heartPath.cubicTo(cx + s * 0.9f, y - s * 1.35f, cx + s * 1.6f, y - s * 0.1f, cx, y + s * 0.9f)
                heartPath.close()
                heartPaint.alpha = 255
                if (t.like == true) { heartPaint.style = Paint.Style.FILL; heartPaint.color = LIKE_PINK }
                else { heartPaint.style = Paint.Style.STROKE; heartPaint.strokeWidth = dp(1.8f); heartPaint.color = 0xFFF2F2F5.toInt() }
                c.drawPath(heartPath, heartPaint)
            } else {
                // "eye-off" icon
                icon.color = palette.accent; icon.strokeWidth = dp(2f)
                c.drawOval(cx - dp(9f), cy - dp(5.5f), cx + dp(9f), cy + dp(5.5f), icon)
                c.drawCircle(cx, cy, dp(2.5f), icon)
                c.drawLine(cx - dp(9f), cy - dp(8f), cx + dp(9f), cy + dp(8f), icon)
            }
        }
        toastText.color = if (night) palette.primary else 0xFFF2F2F5.toInt()
        val baseline = toastRect.centerY() - (toastText.ascent() + toastText.descent()) / 2
        val textLeft = toastRect.left + dp(20f) + iconW
        val maxText = undoRect.left - dp(10f) - textLeft
        val shown = if (toastText.measureText(text) <= maxText) text
            else android.text.TextUtils.ellipsize(text, toastText, maxText, android.text.TextUtils.TruncateAt.END).toString()
        c.drawText(shown, textLeft, baseline, toastText)
        if (canUndo) {
            toastBg.color = if (night) palette.redAlpha(50) else 0xFF3A2A10.toInt()
            c.drawRoundRect(undoRect, undoRect.height() / 2, undoRect.height() / 2, toastBg)
            toastText.color = palette.accent; toastText.typeface = Fonts.bold
            c.drawText("Undo", undoRect.left + dp(12f), baseline, toastText)
        }
        toastText.typeface = Fonts.semibold
    }

    private fun drawPhoto(c: Canvas, b: Bitmap, r: RectF, t: Long, dir: Int, alpha: Int) {
        drawFrame(c, b, r, KenBurns.frame(b.width, b.height, r.width(), r.height(), t, ZOOM_MS, DAY_MS, dir), alpha)
    }

    private fun drawFrame(c: Canvas, b: Bitmap, r: RectF, f: KenBurns.Frame, alpha: Int) {
        bmpPaint.alpha = alpha.coerceIn(0, 255)
        c.save()
        c.translate(r.left + f.left, r.top + f.top)
        c.scale(f.scale, f.scale)
        c.drawBitmap(b, 0f, 0f, bmpPaint)
        c.restore()
    }
}
