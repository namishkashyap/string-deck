package dev.stringdeck.ui

import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CoPresent
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SendToMobile
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.stringdeck.data.More
import dev.stringdeck.data.StudioState
import dev.stringdeck.data.Take
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.S
import dev.stringdeck.ui.theme.T
import kotlinx.coroutines.delay

private class StudioView(val id: String, val label: String, val icon: ImageVector)

private val Views = listOf(StudioView("camera", "Camera", Icons.Outlined.Person), StudioView("present", "Present", Icons.Outlined.CoPresent),
    StudioView("screen", "Screen", Icons.Outlined.DesktopWindows))
private val ShapeNames = mapOf("wide" to "Wide", "tall" to "Vertical")

private fun studio(send: Send, what: String, vararg a: Pair<String, Any>) = send("studio", mapOf("do" to what, *a))
private fun paint(hex: String?) = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color.Black)

/** Studio: this phone is the remote for a recording on the PC that becomes a wide and a vertical video. */
@Composable
fun StudioScreen(m: More, live: Boolean, send: Send) {
    val s = m.studio
    val now by rememberUpdatedState(send)
    DisposableEffect(live) {
        if (live) now("studio_watch", mapOf("on" to true))
        onDispose { if (live) now("studio_watch", mapOf("on" to false)) }
    }
    var sheet by rememberSaveable { mutableStateOf<String?>(null) }
    // A take can't begin or change under an open sheet; what was open before it is put away.
    LaunchedEffect(s.busy) { if (s.busy) sheet = null }
    Box(Modifier.fillMaxSize()) {
        when (s.state) {
            "" -> Middle("Asking your PC what it can record…")
            "none" -> Middle("Recording needs ffmpeg on the PC. Install it there with: winget install Gyan.FFmpeg. Then open this page again.")
            else -> Desk(m, s, send) { sheet = it }
        }
        when (sheet) {
            "setup" -> SetUpSheet(s, send) { sheet = null }
            "takes" -> TakesSheet(m, s, send) { sheet = null }
        }
    }
}

@Composable
private fun Middle(text: String) = Box(Modifier.fillMaxSize().padding(S.pad), contentAlignment = Alignment.Center) {
    Text(text, style = T.body, color = C.textMid, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 460.dp))
}

@Composable
private fun Desk(m: More, s: StudioState, send: Send, open: (String) -> Unit) {
    // Counts by itself between the PC's messages.
    var clock by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(s) { while (true) { clock = SystemClock.elapsedRealtime(); delay(200) } }
    val narrow = isNarrow()
    val pictures: @Composable (Modifier) -> Unit = { place ->
        Column(place, verticalArrangement = Arrangement.spacedBy(S.gap)) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                // Both as high as fits, side by side: 16:9 beside 9:16.
                val high = minOf(maxHeight, (maxWidth - S.gap) / (16f / 9f + 9f / 16f))
                Row(horizontalArrangement = Arrangement.spacedBy(S.gap)) {
                    listOf("wide" to 16f / 9f, "tall" to 9f / 16f).forEach { (shape, ratio) ->
                        Picture(s, shape, m.studioShots, high * ratio, high, clock)
                    }
                }
            }
            val sound: @Composable (Modifier) -> Unit = {
                if (s.problem != null) Text(s.problem, style = T.text, color = C.hot, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = it)
                else MicMeter(s, m.studioLevel, it)
            }
            if (narrow) sound(Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!narrow) sound(Modifier.weight(1f))
                if (!s.busy) {
                    Choice(if (s.on) "Camera off" else "Camera on", !s.on, icon = if (s.on) Icons.Outlined.VideocamOff else Icons.Outlined.Videocam) { studio(send, "preview", "on" to !s.on) }
                    Choice("Set up", false, icon = Icons.Outlined.Tune) { open("setup") }
                    Choice("Takes", false, icon = Icons.Outlined.VideoLibrary) { open("takes") }
                }
            }
        }
    }
    val keys: @Composable (Modifier) -> Unit = { place ->
        Column(place, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Views.forEach { v ->
                    ViewKey(v, v.id == s.view, s.filming, v.id == "camera" && s.camera.isEmpty() || v.id != "camera" && s.screen.isEmpty(),
                        Modifier.weight(1f).fillMaxHeight()) { studio(send, "view", "name" to v.id) }
                }
            }
            if (s.filming) Row(Modifier.fillMaxWidth().height(if (S.short) 48.dp else 56.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val key = Modifier.weight(1f).fillMaxHeight()
                val paused = s.state == "paused"
                ActionTile(if (paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause, if (paused) "Go on" else "Pause",
                    { studio(send, "pause", "on" to !paused) }, key, toggled = paused, alert = C.warm)
                HoldButton(Icons.Outlined.Delete, "Hold to discard", { studio(send, "cancel") }, Modifier.weight(1.35f).fillMaxHeight(), small = true)
            }
            RecordKey(s, Modifier.fillMaxWidth().height(if (S.short) 64.dp else 80.dp)) { studio(send, if (s.filming) "stop" else if (s.busy) "cancel" else "record") }
        }
    }
    val edge = Modifier.fillMaxSize().padding(start = S.pad, end = S.pad, top = S.padV / 2 + 4.dp, bottom = if (S.short) 10.dp else 16.dp)
    if (narrow) Column(edge, verticalArrangement = Arrangement.spacedBy(S.gap)) { pictures(Modifier.weight(1f).fillMaxWidth()); keys(Modifier.height(260.dp).fillMaxWidth()) }
    else Row(edge, horizontalArrangement = Arrangement.spacedBy(S.gap)) { pictures(Modifier.weight(1f).fillMaxHeight()); keys(Modifier.width(280.dp).fillMaxHeight()) }
}

/** One of the two videos as it will look, drawn here from the camera's and the screen's own small pictures. */
@Composable
private fun Picture(s: StudioState, shape: String, shots: Map<String, ImageBitmap>, w: Dp, h: Dp, clock: Long) {
    val wanted = shape in s.formats
    val edge by animateColorAsState(if (s.state == "recording" && wanted) OnAir else C.line, tween(200), label = "rec")
    val round = RoundedCornerShape(minOf(S.radius, 14.dp))
    val name = ShapeNames[shape] ?: shape
    Box(Modifier.size(w, h).clip(round).background(Brush.verticalGradient(listOf(paint(s.colors.getOrNull(0)), paint(s.colors.getOrNull(1)))))
        .border(if (s.state == "recording" && wanted) 2.dp else 1.dp, edge, round).semantics { contentDescription = "$name video, ${s.view} view" }) {
        if (s.on && wanted) s.layouts[s.view]?.get(shape)?.forEach { p ->
            val spot = Modifier.offset(w * p.x, h * p.y).size(w * p.w, h * p.h).clip(RoundedCornerShape(w * p.round))
            val pic = shots[if (p.camera) "camera" else "screen"]
            if (pic != null) Image(pic, null, spot, contentScale = ContentScale.Crop, alignment = if (p.camera) BiasAlignment(s.face / 50f - 1f, 0f) else Alignment.Center)
            else Box(spot.background(Color.Black.copy(alpha = 0.35f)))
        }
        val left = s.left(clock)
        when {
            !wanted -> Text("Not made", style = T.text, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.align(Alignment.Center))
            !s.on -> Icon(Icons.Outlined.Videocam, null, tint = Color.White.copy(alpha = 0.4f), modifier = Modifier.align(Alignment.Center).size(32.dp))
            s.state == "countdown" -> Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                if (left != null) Text("$left", style = T.numL.copy(fontSize = 72.sp, lineHeight = 76.sp), color = Color.White)
                else if (shape == "wide") Text("Getting ready…", style = T.body, color = Color.White)
            }
        }
        Row(Modifier.padding(8.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (s.filming && shape == "wide") {
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (s.state == "paused") C.warm else OnAir))
                Spacer(Modifier.width(6.dp))
                Text((if (s.state == "paused") "Paused " else "") + hms(s.length(clock)), style = T.label.copy(fontFeatureSettings = "tnum"), color = Color.White)
            } else Text(name, style = T.label, color = Color.White)
        }
    }
}

/** Shows that the PC hears you, and warns while filming when it doesn't. */
@Composable
private fun MicMeter(s: StudioState, level: Int, modifier: Modifier) {
    var quiet by remember(s.on) { mutableStateOf(false) }
    val hears by rememberUpdatedState(level > 25)
    LaunchedEffect(s.on) {
        var silent = 0
        while (s.on) { delay(200); silent = if (hears) 0 else silent + 1; quiet = silent > 40 }
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        val none = s.mic.isEmpty()
        Icon(if (none) Icons.Outlined.MicOff else Icons.Outlined.Mic, null, tint = if (none || quiet && s.on) C.warm else C.textMid, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        if (s.on && !none) Column(Modifier.weight(1f)) {
            if (quiet) { Text("The PC hears nothing. Is the right mic picked?", style = T.label, color = C.warm, maxLines = 1, overflow = TextOverflow.Ellipsis); Spacer(Modifier.height(4.dp)) }
            Meter(level / 100f, color = if (level > 97) C.hot else C.accent)
        } else Text(if (none) "No sound will be recorded" else s.mic, style = T.text, color = C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ViewKey(v: StudioView, on: Boolean, filming: Boolean, missing: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val view = LocalView.current
    val edge by animateColorAsState(if (!on) C.line else if (filming) OnAir else C.accent, tween(140), label = "view")
    val round = RoundedCornerShape(S.radius)
    Column(modifier.clip(round).background(if (on) C.selected else C.card).border(if (on) 2.dp else 1.dp, edge, round)
        .clickable(enabled = !missing, role = Role.Button) { tap(view); onClick() }.semantics { selected = on }.padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        val ink = if (missing) C.textLow else if (on) C.textHi else C.textMid
        Icon(v.icon, null, tint = ink, modifier = Modifier.size(if (S.short) 24.dp else 30.dp))
        Spacer(Modifier.height(6.dp))
        Text(v.label, style = T.text.copy(fontWeight = FontWeight.SemiBold), color = ink, maxLines = 1)
    }
}

@Composable
private fun RecordKey(s: StudioState, modifier: Modifier, onClick: () -> Unit) {
    val view = LocalView.current
    val fill by animateColorAsState(if (s.busy) C.card else OnAir, tween(160), label = "record")
    val ink = if (s.busy) C.textHi else Color.White
    val round = RoundedCornerShape(S.radius)
    Row(modifier.clip(round).background(fill).border(if (s.busy) 2.dp else 0.dp, OnAir, round).clickable(role = Role.Button) { tap(view); onClick() },
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(if (s.busy) Icons.Outlined.Stop else Icons.Outlined.FiberManualRecord, null, tint = if (s.busy) OnAir else Color.White, modifier = Modifier.size(28.dp))
        Spacer(Modifier.width(10.dp))
        Text(if (s.filming) "Stop" else if (s.busy) "Cancel" else "Record", style = T.title, color = ink)
    }
}

// ---------- set up ----------

@Composable
private fun SheetTop(title: String, close: () -> Unit, more: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = T.title, color = C.textHi, modifier = Modifier.weight(1f))
        more()
        IconButton(Icons.Outlined.Close, "Close", close)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Options(title: String, hint: String? = null, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Text(title, style = T.section, color = C.textHi)
        if (hint != null) Text(hint, style = T.label, color = C.textMid)
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable
private fun Pick(text: String, on: Boolean, onClick: () -> Unit) = Choice(text, on, Modifier.widthIn(max = 320.dp), onClick = onClick)

@Composable
private fun SetUpSheet(s: StudioState, send: Send, close: () -> Unit) = Sheet(close) {
    SheetTop("Set up", close) { IconButton(Icons.Outlined.Refresh, "Look for cameras and windows again") { studio(send, "look") } }
    val set: (String, Any) -> Unit = { k, v -> studio(send, "set", k to v) }
    Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
        Options("Camera") {
            s.cameras.forEach { c -> Pick(c, c == s.camera) { set("camera", c) } }
            Pick("No camera", s.camera.isEmpty()) { set("camera", "") }
        }
        Options("Microphone") {
            s.mics.forEach { c -> Pick(c, c == s.mic) { set("mic", c) } }
            Pick("No sound", s.mic.isEmpty()) { set("mic", "") }
        }
        Options("Screen", "A whole screen shows everything on it, notifications too. One window shows only that window.") {
            s.screens.forEach { (id, name) -> Pick(name, id == s.screen) { set("screen", id) } }
            Pick("No screen", s.screen.isEmpty()) { set("screen", "") }
        }
        Options("Make") {
            ShapeNames.forEach { (id, name) ->
                val on = id in s.formats
                Pick(if (id == "wide") "$name 16:9" else "$name 9:16", on) { set("formats", if (on) s.formats - id else s.formats + id) }
            }
        }
        Options("Count down before recording") { listOf(0, 3, 5, 10).forEach { n -> Pick(if (n == 0) "None" else "$n s", n == s.countdown) { set("countdown", n) } } }
        Options("Background", "Behind Present, and Screen in the vertical video.") {
            s.backgrounds.forEach { (id, hex) ->
                val on = id == s.background
                Row(Modifier.heightIn(min = 44.dp).clip(CircleShape).background(if (on) C.accent.copy(alpha = 0.22f) else C.tile).border(1.dp, if (on) C.accent else C.line, CircleShape)
                    .clickable(role = Role.Button) { set("background", id) }.semantics { selected = on }.padding(start = 10.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(22.dp).clip(CircleShape).background(paint(hex)).border(1.dp, C.textLow, CircleShape))
                    Spacer(Modifier.width(8.dp))
                    Text(id.replaceFirstChar { it.uppercase() }, style = T.text, color = C.textHi)
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            Text("Where you sit in the camera's picture", style = T.section, color = C.textHi)
            Text("The vertical video shows only a part of it. Move this until you're in the middle.", style = T.label, color = C.textMid)
            var face by remember(s.face) { mutableFloatStateOf(s.face.toFloat()) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Left", style = T.label, color = C.textMid)
                DockSlider(face, { face = it }, { set("face", face.toInt()) }, Modifier.weight(1f))
                Text("Right", style = T.label, color = C.textMid)
            }
        }
        Text("Saved on the PC in ${s.folder}. ${sizeText(s.free)} free there. An hour takes roughly 10 to 20 GB.", style = T.label, color = C.textMid)
    }
}

// ---------- takes ----------

@Composable
private fun TakesSheet(m: More, s: StudioState, send: Send, close: () -> Unit) = Sheet(close) {
    SheetTop("Takes", close)
    val takes = m.takes
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    var naming by rememberSaveable { mutableStateOf<String?>(null) }
    if (takes.isNullOrEmpty()) Text(if (takes == null) "Looking…" else "Nothing yet. What you record shows up here, and on the PC in ${s.folder}.", style = T.text, color = C.textMid)
    else LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(takes, key = { it.id }) { t ->
            TakeRow(t, m.takePics[t.id], t.id == opened, t.id == naming, send, { opened = if (opened == t.id) null else t.id; naming = null }) { naming = if (it) t.id else null }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TakeRow(t: Take, pic: ImageBitmap?, open: Boolean, naming: Boolean, send: Send, toggle: () -> Unit, name: (Boolean) -> Unit) {
    val round = RoundedCornerShape(12.dp)
    Column(Modifier.fillMaxWidth().clip(round).background(C.bg).border(1.dp, if (open) C.accent.copy(alpha = 0.6f) else C.line, round)) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = toggle).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(96.dp, 54.dp).clip(RoundedCornerShape(8.dp)).background(C.tile), contentAlignment = Alignment.Center) {
                if (pic != null) Image(pic, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Icon(Icons.Outlined.Movie, null, tint = C.textLow)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(t.name, style = T.body, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(when {
                    t.progress != null -> if (t.progress == 0f) "Waiting to be made" else "Making the videos, ${(t.progress * 100).toInt()}%"
                    t.failed != null -> "The videos couldn't be made: ${t.failed}"
                    else -> "${hms(t.seconds)}  ·  ${ago(t.at)}  ·  ${sizeText(t.size)} with the originals"
                }, style = T.label, color = if (t.failed != null && t.progress == null) C.hot else C.textMid, maxLines = 2)
                if (t.progress != null) { Spacer(Modifier.height(6.dp)); Meter(t.progress) }
            }
        }
        if (naming) {
            var text by remember { mutableStateOf(t.name) }
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("Name", text, { text = it.take(80) }, Modifier.weight(1f))
                Choice("Save", true) { studio(send, "rename", "id" to t.id, "name" to text); name(false) }
            }
        } else if (open) FlowRow(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (t.progress == null) ShapeNames.filterKeys { it in t.files }.forEach { (id, n) ->
                Choice("Play ${n.lowercase()} on PC", false, icon = Icons.Outlined.PlayArrow) { studio(send, "open", "id" to t.id, "what" to id) }
                Choice("${n} to phone, ${sizeText(t.files[id] ?: 0)}", false, icon = Icons.Outlined.SendToMobile) { studio(send, "send", "id" to t.id, "what" to id) }
            }
            if (t.progress == null) Choice(if (t.failed != null) "Try again" else "Make again", false, icon = Icons.Outlined.Refresh) { studio(send, "again", "id" to t.id) }
            if (t.progress == null) Choice("Rename", false, icon = Icons.Outlined.Edit) { name(true) }
            Choice("Folder", false, icon = Icons.Outlined.FolderOpen) { studio(send, "open", "id" to t.id, "what" to "folder") }
            HoldButton(Icons.Outlined.Delete, "Hold to delete", { studio(send, "delete", "id" to t.id) }, small = true)
        }
    }
}
