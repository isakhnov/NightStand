package com.nightstand

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import android.text.TextPaint
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.nightstand.pages.DisplayData
import com.nightstand.pages.PageContainer
import com.nightstand.pages.PhotosPage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Review sheet, all real code: swipe up + skip toast, heart faint / touched / liked + toast. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w915dp-h412dp-land-xhdpi")
class PhotoSkipLikePreviewTest {
    private val c = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val d = c.resources.displayMetrics.density

    private val photo = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888).also { b ->
        Canvas(b).apply {
            drawPaint(Paint().apply { shader = android.graphics.LinearGradient(0f, 0f, 0f, 1200f, 0xFF7FB2E5.toInt(), 0xFFF6D7A7.toInt(), android.graphics.Shader.TileMode.CLAMP) })
            drawCircle(500f, 330f, 140f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFF4C2.toInt() })
            drawRect(0f, 760f, 1600f, 1200f, Paint().apply { color = 0xFF3F7D3A.toInt() })
            drawCircle(1400f, 900f, 260f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2F5E2B.toInt() })
        }
    }

    private fun set(page: PhotosPage, field: String, v: Any) =
        PhotosPage::class.java.getDeclaredField(field).apply { isAccessible = true }.set(page, v)

    private fun toast(page: PhotosPage, skip: Boolean, like: Boolean?) {
        val k = PhotosPage::class.java.declaredClasses.first { it.simpleName == "Toast" }
        val ctor = k.declaredConstructors.first { it.parameterCount == 7 }.apply { isAccessible = true }
        set(page, "toast", ctor.newInstance(1L, 7L, photo, SystemClock.uptimeMillis() + 60_000, false, skip, like)!!)
    }

    private fun frame(setup: (PhotosPage) -> Unit): Bitmap {
        val dm = c.resources.displayMetrics
        val box = PageContainer(c); val page = PhotosPage(c, DisplayData())
        page.showForPreview(photo, 6_000, mediaId = 7)
        box.setPages(listOf(page), null); box.palette = Palette.DAY
        box.measure(View.MeasureSpec.makeMeasureSpec(dm.widthPixels, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(dm.heightPixels, View.MeasureSpec.EXACTLY))
        box.layout(0, 0, dm.widthPixels, dm.heightPixels)
        box.draw(Canvas(Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888))) // lays out the photo pane
        setup(page)
        val b = Bitmap.createBitmap(dm.widthPixels, dm.heightPixels, Bitmap.Config.ARGB_8888)
        box.draw(Canvas(b)); return b
    }

    @Test fun render() {
        Prefs.setClockStyle(c, Prefs.ClockStyle.ANALOG)
        Prefs.setLikeSyncGallery(c, true)
        val frames = listOf(
            "1 · Swipe up (dragging)" to frame { it.onVerticalDrag(-180 * d) },
            "2 · Skipped: toast + Undo" to frame { toast(it, skip = true, like = null) },
            "3 · Heart, faint (always there by day)" to frame { },
            "4 · Touched: heart at full, fades back in 3 s" to frame { set(it, "heartUntil", SystemClock.uptimeMillis() + 2_000) },
            "5 · Liked: filled heart + toast" to frame { set(it, "curLiked", true); set(it, "heartUntil", SystemClock.uptimeMillis() + 2_000); toast(it, false, true) },
            "6 · Liked photo later (faint, filled)" to frame { set(it, "curLiked", true) },
        )
        val W = frames[0].second.width; val H = frames[0].second.height
        val sw = W / 2; val sh = H / 2; val g = 20; val lh = 40
        val sheet = Bitmap.createBitmap(g + 2 * (sw + g), g + 3 * (sh + lh + g), Bitmap.Config.ARGB_8888)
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
}
