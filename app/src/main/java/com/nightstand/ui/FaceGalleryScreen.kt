package com.nightstand.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nightstand.Prefs
import com.nightstand.clock.faces.ClockFaces
import com.nightstand.clock.faces.gallery.FaceGallery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Look → Clock → Face gallery: every pack in the face catalog (catalog.json) with a
 * preview — Install / Update / Use / Remove, no URLs or files. A private catalog asks
 * once for a read-only access token (pasted from the clipboard, kept encrypted).
 */
@Composable
fun FaceGalleryScreen(onBack: () -> Unit, injected: FaceGallery? = null) {
    val c = LocalContext.current
    val gallery = remember { injected ?: FaceGallery(c) }
    val scope = rememberCoroutineScope()
    BackHandler(onBack = onBack)
    var entries by remember { mutableStateOf(gallery.cached()) }
    var version by remember { mutableIntStateOf(0) }      // bump to re-read installed state
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var needsToken by remember { mutableStateOf(false) }

    fun refresh() {
        busy = "Checking for faces…"; message = null
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { gallery.refresh() } }
            r.onSuccess { entries = it; needsToken = false; if (it.isEmpty()) message = "The catalog has no faces yet." }
                .onFailure { if (it is FaceGallery.NeedsToken) needsToken = true else message = it.message }
            busy = null; version++
        }
    }
    LaunchedEffect(Unit) { refresh() }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp, end = 20.dp)) {
            IconButton(onBack) { @Suppress("DEPRECATION") Icon(Icons.Filled.ArrowBack, "Back") }
            Column {
                Text("Face gallery", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                Text(busy ?: if (entries.isEmpty()) "Faces from your face catalog" else "${entries.size} face${if (entries.size == 1) "" else "s"} · tap ↻ Check now for new ones",
                    fontSize = 13.sp, color = Muted)
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            if (needsToken) {
                TokenCard(message, onPaste = {
                    val clip = (c.getSystemService(ClipboardManager::class.java))?.primaryClip?.getItemAt(0)?.coerceToText(c)?.toString()
                    if (clip.isNullOrBlank()) message = "The clipboard is empty: copy the token first."
                    else { gallery.setToken(clip); refresh() }
                })
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton({ refresh() }, enabled = busy == null) { Text("↻ Check now") }
                }
                message?.let { Text(it, color = Warn, fontSize = 14.sp, modifier = Modifier.padding(8.dp)) }
                val current = remember(version) { Prefs.clockFace(c) }
                entries.forEach { e ->
                    val st = remember(version, e) { gallery.status(e) }
                    val faceId = com.nightstand.clock.faces.PhotoFace.ID_PREFIX + e.id
                    PackCard(gallery, e, st, inUse = current == faceId, busy = busy != null,
                        onInstall = {
                            busy = "Installing ${e.title}…"
                            scope.launch {
                                withContext(Dispatchers.IO) { runCatching { gallery.install(e) } }
                                    .onSuccess { Prefs.setClockFace(c, it); message = null }
                                    .onFailure { message = it.message }
                                busy = null; version++
                            }
                        },
                        onUse = { Prefs.setClockFace(c, faceId); version++ },
                        onRemove = { gallery.remove(faceId); if (current == faceId) Prefs.setClockFace(c, "standard"); version++ })
                }
                // installed faces that aren't in any catalog (imported from a file, or removed from the repo)
                val orphans = remember(version, entries) {
                    gallery.installed().filter { i -> entries.none { com.nightstand.clock.faces.PhotoFace.ID_PREFIX + it.id == i.faceId } }
                }
                if (orphans.isNotEmpty()) {
                    Text("ON THIS PHONE ONLY", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Muted, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
                    orphans.forEach { o ->
                        val title = remember(o) { ClockFaces.byId(c, o.faceId).title }
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(14.dp)).background(Surface1).padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            TextButton({ gallery.remove(o.faceId); if (current == o.faceId) Prefs.setClockFace(c, "standard"); version++ }) { Text("Remove") }
                        }
                    }
                }
                Text("Installed faces work offline. Removing a face frees its space; you can install it again any time.",
                    fontSize = 13.sp, color = Muted, modifier = Modifier.padding(8.dp))
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp).clip(RoundedCornerShape(16.dp)).background(Surface1).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Face catalog", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(if (gallery.hasToken) "Private catalog · read-only token saved on this phone" else "catalog.json", fontSize = 13.sp, color = Muted)
                    }
                    if (gallery.hasToken) TextButton({ gallery.setToken(null); entries = emptyList(); refresh() }) { Text("Forget token") }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun TokenCard(message: String?, onPaste: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(18.dp)).background(Surface1).padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Your face catalog is private", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("Copy a read-only GitHub access token for your face repository, then tap below. " +
            "It's needed once and stays encrypted on this phone.",
            fontSize = 14.sp, color = Muted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp, bottom = 18.dp))
        Button(onPaste, colors = ButtonDefaults.buttonColors(containerColor = Accent), modifier = Modifier.fillMaxWidth()) {
            Text("Paste token from clipboard", fontWeight = FontWeight.Bold, color = Color.Black)
        }
        message?.let { Text(it, fontSize = 13.sp, color = Warn, modifier = Modifier.padding(top = 12.dp), textAlign = TextAlign.Center) }
    }
}

@Composable
private fun PackCard(gallery: FaceGallery, e: FaceGallery.Entry, st: FaceGallery.Status, inUse: Boolean, busy: Boolean,
                     onInstall: () -> Unit, onUse: () -> Unit, onRemove: () -> Unit) {
    val thumb by produceState<ImageBitmap?>(null, e.id, e.version) {
        value = withContext(Dispatchers.IO) { runCatching { gallery.preview(e)?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }.getOrNull() }
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(18.dp)).background(Surface1).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(96.dp).clip(CircleShape).background(Color.Black)) {
            thumb?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(e.title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            if (e.subtitle.isNotEmpty()) Text(e.subtitle, fontSize = 13.sp, color = Muted)
            Text("v${e.version} · %.1f MB · %s".format(e.bytes / 1e6, when (st) {
                FaceGallery.Status.NEW -> "New"; FaceGallery.Status.UPDATE -> "Update available"; FaceGallery.Status.INSTALLED -> "Installed" }),
                fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 4.dp))
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                when (st) {
                    FaceGallery.Status.NEW -> Button(onInstall, enabled = !busy, colors = ButtonDefaults.buttonColors(containerColor = Accent)) {
                        Text("Install", fontWeight = FontWeight.Bold, color = Color.Black) }
                    FaceGallery.Status.UPDATE -> OutlinedButton(onInstall, enabled = !busy) { Text("Update", color = Accent, fontWeight = FontWeight.Bold) }
                    FaceGallery.Status.INSTALLED -> if (inUse) Text("✓ In use", color = Ok, fontWeight = FontWeight.SemiBold)
                        else TextButton(onUse) { Text("Use", fontWeight = FontWeight.Bold) }
                }
                if (st != FaceGallery.Status.NEW) TextButton(onRemove, enabled = !busy) { Text("Remove", color = Muted) }
            }
        }
    }
}
