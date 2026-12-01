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
import com.nightstand.clock.faces.gallery.DeviceFlow
import com.nightstand.clock.faces.gallery.FaceGallery
import com.nightstand.clock.faces.gallery.GitHubApp
import com.nightstand.clock.faces.gallery.UrlHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Look → Clock → Face gallery (mock: face-gallery-mock.png): connect once with the
 * "Nightstand Faces" GitHub App, then every pack in the repositories it can read is
 * listed with a preview — Install / Update / Use / Remove, no URLs or files.
 */
@Composable
fun FaceGalleryScreen(onBack: () -> Unit, injected: FaceGallery? = null) {
    val c = LocalContext.current
    val gallery = remember { injected ?: FaceGallery(c) }
    val scope = rememberCoroutineScope()
    BackHandler(onBack = onBack)
    var connected by remember { mutableStateOf(gallery.connected) }
    var entries by remember { mutableStateOf(gallery.cached()) }
    var version by remember { mutableIntStateOf(0) }      // bump to re-read installed state
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf<DeviceFlow.Code?>(null) }

    fun refresh() {
        busy = "Checking for faces…"; message = null
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { gallery.refresh() } }
            r.onSuccess { entries = it; if (it.isEmpty()) message = "No faces found. Is the GitHub App installed on your face repository?" }
                .onFailure { message = it.message; connected = gallery.connected }
            busy = null; version++
        }
    }
    LaunchedEffect(connected) { if (connected) refresh() }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp, end = 20.dp)) {
            IconButton(onBack) { @Suppress("DEPRECATION") Icon(Icons.Filled.ArrowBack, "Back") }
            Column {
                Text("Face gallery", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                val repos = entries.map { it.repo }.distinct()
                Text(if (!connected) "Faces from your private repository"
                    else (repos.joinToString().ifEmpty { "Connected" }) + (busy?.let { " · $it" } ?: " · tap ↻ Check now for new faces"),
                    fontSize = 13.sp, color = Muted)
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            if (!connected) {
                ConnectCard(code, busy, message,
                    onConnect = {
                        if (GitHubApp.CLIENT_ID.isBlank()) { message = "This build has no GitHub App client ID yet."; return@ConnectCard }
                        busy = "Asking GitHub for a code…"; message = null
                        scope.launch {
                            val flow = DeviceFlow(UrlHttp, GitHubApp.CLIENT_ID)
                            val started = withContext(Dispatchers.IO) { runCatching { flow.start() } }
                            val cd = started.getOrElse { message = it.message; busy = null; return@launch }
                            code = cd; busy = "Waiting for you to approve on GitHub…"
                            (c.getSystemService(ClipboardManager::class.java))?.setPrimaryClip(ClipData.newPlainText("GitHub code", cd.userCode))
                            runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(cd.verificationUri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            var interval = cd.intervalS.toLong()
                            val until = System.currentTimeMillis() + cd.expiresInS * 1000L
                            while (System.currentTimeMillis() < until) {
                                delay(interval * 1000)
                                when (val p = withContext(Dispatchers.IO) { runCatching { flow.poll(cd) }.getOrElse { DeviceFlow.Poll.Failed(it.message ?: "network") } }) {
                                    is DeviceFlow.Poll.Pending -> {}
                                    is DeviceFlow.Poll.SlowDown -> interval = p.intervalS.toLong()
                                    is DeviceFlow.Poll.Token -> { gallery.signedIn(p.token); code = null; busy = null; connected = true; return@launch }
                                    is DeviceFlow.Poll.Failed -> { message = p.reason; code = null; busy = null; return@launch }
                                }
                            }
                            message = "The code expired — start again"; code = null; busy = null
                        }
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
                        Text("Repository", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text("Connected through the Nightstand Faces GitHub App · read-only", fontSize = 13.sp, color = Muted)
                    }
                    TextButton({ gallery.disconnect(); connected = false; entries = emptyList() }) { Text("Disconnect") }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ConnectCard(code: DeviceFlow.Code?, busy: String?, message: String?, onConnect: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).clip(RoundedCornerShape(18.dp)).background(Surface1).padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Connect your face repository", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("Your face packs live in a private GitHub repository. Connect once: Nightstand finds them and keeps " +
            "them up to date. Read-only access, only to the repositories you choose.",
            fontSize = 14.sp, color = Muted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp, bottom = 18.dp))
        if (code == null) {
            Button(onConnect, enabled = busy == null, colors = ButtonDefaults.buttonColors(containerColor = Accent),
                modifier = Modifier.fillMaxWidth()) { Text("Connect GitHub", fontWeight = FontWeight.Bold, color = Color.Black) }
        } else {
            Text("Your code (copied):", fontSize = 13.sp, color = Muted)
            Text(code.userCode, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(vertical = 8.dp)
                .clip(RoundedCornerShape(12.dp)).background(Surface2).padding(horizontal = 22.dp, vertical = 8.dp))
            Text("GitHub opened in your browser: paste the code, then tap Authorize. Come back here — it connects by itself.",
                fontSize = 14.sp, color = Muted, textAlign = TextAlign.Center)
        }
        busy?.let { Text(it, fontSize = 13.sp, color = Muted, modifier = Modifier.padding(top = 12.dp)) }
        message?.let { Text(it, fontSize = 13.sp, color = Warn, modifier = Modifier.padding(top = 12.dp), textAlign = TextAlign.Center) }
    }
}

@Composable
private fun PackCard(gallery: FaceGallery, e: FaceGallery.Entry, st: FaceGallery.Status, inUse: Boolean, busy: Boolean,
                     onInstall: () -> Unit, onUse: () -> Unit, onRemove: () -> Unit) {
    val thumb by produceState<ImageBitmap?>(null, e.repo, e.id, e.version) {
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
