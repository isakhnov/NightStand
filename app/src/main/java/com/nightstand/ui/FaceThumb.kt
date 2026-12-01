package com.nightstand.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.Dp
import com.nightstand.Palette
import com.nightstand.clock.faces.ClockFace
import com.nightstand.clock.faces.FaceFrame
import com.nightstand.clock.faces.FaceStyle
import java.util.Calendar

/** A face rendered live into a small round thumbnail (10:09, by day, dial only). */
@Composable
fun FaceThumb(face: ClockFace, size: Dp) {
    val img by produceState<ImageBitmap?>(null, face.id) {
        value = runCatching {
            val px = 192
            val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            val t = Calendar.getInstance().apply { set(Calendar.HOUR, 10); set(Calendar.MINUTE, 9); set(Calendar.SECOND, 36) }
            face.styled(FaceStyle.FACE).draw(Canvas(b), FaceFrame(px / 2f, px / 2f, px / 2f - 2f, t, Palette.DAY, true, false, 1f), null)
            b.asImageBitmap()
        }.getOrNull()
    }
    Box(Modifier.size(size).clip(CircleShape).background(Color.Black)) {
        img?.let { Image(it, null, modifier = Modifier.fillMaxSize()) }
    }
}
