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
 * Look → Clock → Face → **Faces**: the faces on this phone (Standard is built in and
 * permanent; installed plugins can be updated or removed) and the ones available in
 * the face catalog (catalog.json) — Use / Install / Update / Remove, no URLs. A
 * private catalog asks once for a read-only access token (pasted, kept encrypted).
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
            r.onSuccess { entries = it; needsToken = false }
                .onFailure { if (it is FaceGallery.NeedsToken) needsToken = true else message = it.message }
            busy = null; version++
        }
    }
    LaunchedEffect(Unit) { refresh() }

    fun install(e: FaceGallery.Entry) {
        busy = "Installing ${e.title}…"
        scope.launch {
            withContext(Dispatchers.IO) { runCatching { gallery.install(e) } }
                .onSuccess { Prefs.setClockFace(c, it); message = null }.onFailure { message = it.message }
            busy = null; version++
        }
    }
    val importer = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching { com.nightstand.clock.faces.FacePacks.import(c, uri) }
            .onSuccess { Prefs.setClockFace(c, it); message = null }.onFailure { message = "Couldn't install: ${it.message}" }
        version++
    }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp, end = 20.dp)) {
            IconButton(onBack) { @Suppress("DEPRECATION") Icon(Icons.Filled.ArrowBack, "Back") }
            Column {
                Text("Faces", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                Text(busy ?: "Choose, install and remove faces", fontSize = 13.sp, color = Muted)
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            val current = remember(version) { Prefs.clockFace(c) }
            val onPhone = remember(version) { ClockFaces.all(c) }
            val byId = entries.associateBy { com.nightstand.clock.faces.PhotoFace.ID_PREFIX + it.id }
            Section("On this phone")
            onPhone.forEach { f ->
                val entry = byId[f.id]
                val update = entry != null && remember(version, entry) { gallery.status(entry) } == FaceGallery.Status.UPDATE
                FaceRow(f, inUse = current == f.id || (current !in onPhone.map { it.id } && f.builtIn),
                    detail = if (f.builtIn) "Built in · can\u2019t be removed" else describe(f, entry),
                    busy = busy != null, update = update,
                    onUse = { Prefs.setClockFace(c, f.id); version++ },
                    onUpdate = { entry?.let(::install) },
                    onRemove = if (f.builtIn || !f.id.startsWith(com.nightstand.clock.faces.PhotoFace.ID_PREFIX)) null else ({
                        gallery.remove(f.id); if (current == f.id) Prefs.setClockFace(c, "standard"); version++ }))
            }
            val available = entries.filter { it.id.let { id -> onPhone.none { f -> f.id == com.nightstand.clock.faces.PhotoFace.ID_PREFIX + id } } }
            if (available.isNotEmpty() || needsToken) Section("Available")
            if (needsToken) {
                TokenCard(message, onPaste = {
                    val clip = (c.getSystemService(ClipboardManager::class.java))?.primaryClip?.getItemAt(0)?.coerceToText(c)?.toString()
                    if (clip.isNullOrBlank()) message = "The clipboard is empty: copy the token first."
                    else { gallery.setToken(clip); refresh() }
                })
            }
            available.forEach { e -> AvailableRow(gallery, e, busy != null) { install(e) } }
            if (!needsToken) message?.let { Text(it, color = Warn, fontSize = 14.sp, modifier = Modifier.padding(8.dp)) }
            Spacer(Modifier.height(6.dp))
            TextButton({ refresh() }, enabled = busy == null) { Text("↻ Check for new faces", fontWeight = FontWeight.SemiBold) }
            TextButton({ importer.launch(arrayOf("application/zip", "application/octet-stream")) }) {
                Text("Install from a file…", color = Muted) }
            Row(Modifier.padding(start = 12.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (gallery.hasToken) "Face catalog: private · token saved" else "Face catalog", fontSize = 13.sp, color = Muted,
                    modifier = Modifier.weight(1f))
                if (gallery.hasToken) TextButton({ gallery.setToken(null); entries = emptyList(); refresh() }) { Text("Forget token", fontSize = 13.sp) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** "v2 · face · watch · twilight · tachymeter" */
private fun describe(f: com.nightstand.clock.faces.ClockFace, e: FaceGallery.Entry?): String {
    val styles = f.styles.sortedBy { it.ordinal }.joinToString(" · ") { when (it) {
        com.nightstand.clock.faces.FaceStyle.FACE -> "face"; com.nightstand.clock.faces.FaceStyle.WATCH -> "watch"
        com.nightstand.clock.faces.FaceStyle.TWILIGHT -> "twilight" } }
    val caps = if (com.nightstand.clock.faces.FaceCapability.CHRONOGRAPH in f.capabilities) " · tachymeter" else ""
    return (e?.let { "v${it.version} · " } ?: "") + styles + caps
}

@Composable
private fun Section(t: String) = Text(t.uppercase(), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Muted,
    modifier = Modifier.padding(start = 6.dp, top = 14.dp, bottom = 8.dp))

@Composable
private fun FaceRow(face: com.nightstand.clock.faces.ClockFace, inUse: Boolean, detail: String, busy: Boolean, update: Boolean,
                    onUse: () -> Unit, onUpdate: () -> Unit, onRemove: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(18.dp)).background(Surface1).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        FaceThumb(face, 72.dp)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(face.title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(detail, fontSize = 13.sp, color = Muted)
        }
        Column(horizontalAlignment = Alignment.End) {
            if (inUse) Text("✓ In use", color = Ok, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(8.dp))
            else TextButton(onUse) { Text("Use", fontWeight = FontWeight.Bold) }
            if (update) TextButton(onUpdate, enabled = !busy) { Text("Update", color = Accent, fontWeight = FontWeight.Bold) }
            onRemove?.let { TextButton(it, enabled = !busy) { Text("Remove", color = Muted) } }
        }
    }
}

@Composable
private fun AvailableRow(gallery: FaceGallery, e: FaceGallery.Entry, busy: Boolean, onInstall: () -> Unit) {
    val thumb by produceState<ImageBitmap?>(null, e.id, e.version) {
        value = withContext(Dispatchers.IO) { runCatching { gallery.preview(e)?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }.getOrNull() }
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(18.dp)).background(Surface1).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(Color.Black)) {
            thumb?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(e.title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text("v${e.version} · %.1f MB".format(e.bytes / 1e6) + (if (e.subtitle.isNotEmpty()) "\n${e.subtitle}" else ""), fontSize = 13.sp, color = Muted)
        }
        Button(onInstall, enabled = !busy, colors = ButtonDefaults.buttonColors(containerColor = Accent)) {
            Text("Install", fontWeight = FontWeight.Bold, color = Color.Black) }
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
