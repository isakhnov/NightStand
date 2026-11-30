package com.nightstand.proto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.text.TextPaint
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.nightstand.Fonts
import com.nightstand.Palette
import com.nightstand.Prefs
import com.nightstand.pages.DisplayData
import com.nightstand.pages.PageContainer
import com.nightstand.pages.PhotosPage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * PROTOTYPE (review sheet): swipe up = skip (real code: drag + toast), and the
 * proposed Like — a heart on the photo (mock drawn on top). Day only.
 * Output: build/previews/photos-skip-like.png
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w915dp-h412dp-land-xhdpi")
class PhotoSkipLikePrototypeTest {
    private val c = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val d = c.resources.displayMetrics.density

    private val photo = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888).also { b ->
        Canvas(b).apply {
            drawPaint(Paint().apply { shader = android.graphics.LinearGradient(0f, 0f, 0f, 1200f, 0xFF7FB2E5.toInt(), 0xFFF6D7A7.toInt(), android.graphics.Shader.TileMode.CLAMP) })
            drawCircle(1250f, 380f, 150f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFF4C2.toInt() })
            drawRect(0f, 760f, 1600f, 1200f, Paint().apply { color = 0xFF3F7D3A.toInt() })
            drawCircle(1400f, 900f, 260f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2F5E2B.toInt() })
        }
    }

    private fun frame(setup: (PhotosPage) -> Unit): Bitmap {
        val dm = c.resources.displayMetrics
        val box = PageContainer(c); val page = PhotosPage(c, DisplayData())
        page.showForPreview(photo, 6_000, mediaId = 7)
        box.setPages(listOf(page), null); box.palette = Palette.DAY
        box.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY))
        box.layout(0, 0, dm.widthPixels, dm.heightPixels)
        setup(page)
        val b = Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888)
        box.draw(Canvas(b)); return b
    }

    /** Real toast via reflection (Toast is private). */
    private fun toast(page: PhotosPage, skip: Boolean) {
        val k = PhotosPage::class.java.declaredClasses.first { it.simpleName == "Toast" }
        val ctor = k.declaredConstructors.first { it.parameterCount == 6 }.apply { isAccessible = true }
        val t = ctor.newInstance(1L, 7L, photo, SystemClock.uptimeMillis() + 60_000, false, skip)
        PhotosPage::class.java.getDeclaredField("toast").apply { isAccessible = true }.set(page, t)
    }

    private fun photoRect(page: PhotosPage) =
        (PhotosPage::class.java.superclass.getDeclaredField("rightRect").apply { isAccessible = true }.get(page) as RectF)

    private fun heart(cv: Canvas, cx: Float, cy: Float, s: Float, filled: Boolean) {
        val p = Path().apply {
            moveTo(cx, cy + s * 0.9f)
            cubicTo(cx - s * 1.6f, cy - s * 0.1f, cx - s * 0.9f, cy - s * 1.35f, cx, cy - s * 0.45f)
            cubicTo(cx + s * 0.9f, cy - s * 1.35f, cx + s * 1.6f, cy - s * 0.1f, cx, cy + s * 0.9f)
            close()
        }
        cv.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            if (filled) { color = 0xFFFF4D6A.toInt(); style = Paint.Style.FILL }
            else { color = 0xFFFFFFFF.toInt(); style = Paint.Style.STROKE; strokeWidth = 2.4f * d }
            setShadowLayer(6 * d, 0f, 0f, 0x99000000.toInt())
        })
    }

    /** Mock Like button: bottom-right of the photo, on a soft dark disc. */
    private fun likeButton(b: Bitmap, r: RectF, filled: Boolean) {
        val cv = Canvas(b)
        val cx = r.right - 34 * d; val cy = r.bottom - 34 * d
        cv.drawCircle(cx, cy, 24 * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 })
        heart(cv, cx, cy + 1 * d, 11 * d, filled)
    }

    /** Mock Like toast, same style as the real ones. */
    private fun likeToast(b: Bitmap, r: RectF) {
        val cv = Canvas(b)
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.semibold; textSize = 15 * d; color = 0xFFF2F2F5.toInt() }
        val text = "Liked · will show more often"
        val undoW = tp.measureText("Undo") + 24 * d
        val w = 20 * d + 30 * d + tp.measureText(text) + 14 * d + undoW + 8 * d
        val h = 48 * d
        val tr = RectF(r.centerX() - w / 2, r.top + 14 * d, r.centerX() + w / 2, r.top + 14 * d + h)
        cv.drawRoundRect(tr, h / 2, h / 2, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xEB1C1C1F.toInt() })
        heart(cv, tr.left + 26 * d, tr.centerY() + 1 * d, 8 * d, true)
        val base = tr.centerY() - (tp.ascent() + tp.descent()) / 2
        cv.drawText(text, tr.left + 50 * d, base, tp)
        val ur = RectF(tr.right - undoW - 8 * d, tr.top + 7 * d, tr.right - 8 * d, tr.bottom - 7 * d)
        cv.drawRoundRect(ur, ur.height() / 2, ur.height() / 2, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3A2A10.toInt() })
        tp.color = Palette.DAY.accent; tp.typeface = Fonts.bold
        cv.drawText("Undo", ur.left + 12 * d, base, tp)
    }

    @Test fun render() {
        Prefs.setClockStyle(c, Prefs.ClockStyle.ANALOG)
        val frames = mutableListOf<Pair<String, Bitmap>>()
        frames += "1 · Swipe up (dragging) — real" to frame { it.onVerticalDrag(-180 * d) }
        frames += "2 · Skipped: toast + Undo — real" to frame { toast(it, skip = true) }
        frames += "3 · Like (proposed): heart on the photo" to frame { }.also { likeButton(it, photoRect(PhotosPage(c, DisplayData()).also { p -> layoutLike(p) }), false) }
        frames += "4 · Liked: filled heart + toast — proposed" to frame { }.also { val r = photoRectFor(); likeButton(it, r, true); likeToast(it, r) }
        val W = frames[0].second.width; val H = frames[0].second.height
        val sw = W / 2; val sh = H / 2; val g = 20; val lh = 40
        val sheet = Bitmap.createBitmap(g + 2 * (sw + g), g + 2 * (sh + lh + g), Bitmap.Config.ARGB_8888)
        val sc = Canvas(sheet); sc.drawColor(0xFF2B2B30.toInt())
        val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Fonts.bold; textSize = 24f; color = 0xFFE8E8EE.toInt() }
        frames.forEachIndexed { i, (name, b) ->
            val x = g + (i % 2) * (sw + g); val y = g + (i / 2) * (sh + lh + g)
            sc.drawText(name, x.toFloat(), y + 28f, title)
            sc.drawBitmap(b, null, Rect(x, y + lh, x + sw, y + lh + sh), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        File("build/previews").mkdirs()
        File("build/previews/photos-skip-like.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun layoutLike(p: PhotosPage) {
        val dm = c.resources.displayMetrics
        p.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY))
        p.layout(0, 0, dm.widthPixels, dm.heightPixels)
        p.draw(Canvas(Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888))) // fills rightRect
    }
    private fun photoRectFor(): RectF = photoRect(PhotosPage(c, DisplayData()).also { layoutLike(it) })
}
