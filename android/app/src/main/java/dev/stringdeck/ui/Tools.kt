@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package dev.stringdeck.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.stringdeck.data.*
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.S
import dev.stringdeck.ui.theme.T
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Two cards beside each other on a wide screen, below each other on a narrow one. */
@Composable
internal fun Panes(split: Float, first: @Composable ColumnScope.() -> Unit, second: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(S.pad)) {
        if (!isNarrow() && maxWidth >= 560.dp) Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(S.gap)) {
            Card(Modifier.weight(split).fillMaxHeight()) { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), content = first) }
            Card(Modifier.weight(1f - split).fillMaxHeight()) { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), content = second) }
        } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(S.gap)) {
            Card(Modifier.fillMaxWidth(), content = first)
            Card(Modifier.fillMaxWidth(), content = second)
        }
    }
}

@Composable
internal fun Heading(title: String, hint: String? = null, end: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = T.title, color = C.textHi, modifier = Modifier.weight(1f))
        end()
    }
    if (hint != null) Text(hint, style = T.text, color = C.textMid)
    Spacer(Modifier.height(10.dp))
}

@Composable
internal fun Line(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable RowScope.() -> Unit) {
    val s = RoundedCornerShape(10.dp)
    Row(modifier.fillMaxWidth().heightIn(min = 52.dp).clip(s).background(C.bg).border(1.dp, C.line, s)
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).padding(start = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
private fun AppIcon(icon: ImageBitmap?, fallback: ImageVector = Icons.Outlined.WebAsset, size: Int = 28) {
    Box(Modifier.size(size.dp), contentAlignment = Alignment.Center) {
        if (icon != null) Image(icon, null, Modifier.fillMaxSize()) else Icon(fallback, null, tint = C.textMid, modifier = Modifier.size((size * 0.8f).dp))
    }
}

/** On and off, always with a word: colour alone doesn't say it. */
@Composable
internal fun OnOff(on: Boolean, label: String, change: (Boolean) -> Unit) =
    Choice(if (on) "On" else "Off", on, Modifier.semantics { contentDescription = "$label: ${if (on) "on" else "off"}" }) { change(!on) }

// ---------- mixer ----------

/** The volume of each app that makes sound, and which device plays it. */
@Composable
fun MixerScreen(m: More, icons: Map<String, ImageBitmap>, live: Boolean, send: Send) {
    LifecycleResumeEffect(live) {
        if (live) send("mixer_watch", mapOf("on" to true))
        onPauseOrDispose { if (live) send("mixer_watch", mapOf("on" to false)) }
    }
    val mix = m.mixer
    Panes(0.62f, {
        Heading("Volume of each app")
        when {
            mix == null -> Text("Asking the PC…", style = T.text, color = C.textMid)
            mix.apps.isEmpty() -> Text("No app is using sound right now. Play something and it shows up here.", style = T.text, color = C.textMid)
            else -> mix.apps.forEach { a ->
                key(a.id) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            LiveSlider(a.name, a.level, true, lead = {
                                Row(Modifier.width(156.dp), verticalAlignment = Alignment.CenterVertically) {
                                    AppIcon(a.icon?.let { icons[it] }, Icons.AutoMirrored.Outlined.VolumeUp)
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(a.name, style = T.text, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(if (a.muted) "Muted" else if (a.playing) "Playing" else "Quiet", style = T.label, color = if (a.playing && !a.muted) C.accent2 else C.textMid)
                                    }
                                }
                            }) { send("mixer_set", mapOf("app" to a.id, "level" to it)) }
                        }
                        RoundTool(if (a.muted) Icons.AutoMirrored.Outlined.VolumeOff else Icons.AutoMirrored.Outlined.VolumeUp,
                            if (a.muted) "Turn ${a.name} back on" else "Mute ${a.name}", a.muted) { send("mixer_set", mapOf("app" to a.id, "muted" to !a.muted)) }
                    }
                }
            }
        }
    }, {
        Heading("Play through")
        mix?.devices?.let { list ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                list.forEach { d ->
                    Line(onClick = { if (!d.on) send("mixer_device", mapOf("id" to d.id)) }) {
                        Icon(if (d.on) Icons.Outlined.CheckCircle else Icons.Outlined.Speaker, null, tint = if (d.on) C.accent else C.textMid, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(d.name, style = T.text, color = C.textHi, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
                        if (d.on) Text("In use", style = T.label, color = C.textMid, modifier = Modifier.padding(horizontal = 8.dp))
                    }
                }
                if (list.isEmpty()) Text("The PC has no speakers or headphones.", style = T.text, color = C.textMid)
            }
        }
    })
}

@Composable
private fun RoundTool(icon: ImageVector, label: String, alert: Boolean, onClick: () -> Unit) {
    Box(Modifier.padding(start = 8.dp).size(44.dp).clip(CircleShape).background(if (alert) C.hot else C.surfaceHi).border(1.dp, C.line, CircleShape)
        .clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = if (alert) Color.White else C.textHi, modifier = Modifier.size(20.dp))
    }
}

// ---------- soundboard ----------

@Composable
fun SoundsScreen(m: More, live: Boolean, send: Send, add: (List<Uri>) -> Unit) {
    LaunchedEffect(live) { if (live) send("sounds", emptyMap()) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { add(it) }
    val s = m.sounds
    BoxWithConstraints(Modifier.fillMaxSize().padding(S.pad)) {
        val cols = (maxWidth / 150.dp).toInt().coerceIn(2, 8)
        Column(Modifier.fillMaxSize()) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f).widthIn(min = 260.dp)) {
                    LiveSlider("Volume", s?.volume, s != null) { send("sound_volume", mapOf("level" to it)) }
                }
                ActionTile(Icons.Outlined.Stop, "Stop all", { send("sound_stop", emptyMap()) }, enabled = s?.playing?.isNotEmpty() == true)
                ActionTile(Icons.Outlined.Add, "Add sounds", { pick.launch(arrayOf("audio/*")) })
            }
            Spacer(Modifier.height(12.dp))
            if (s != null && s.items.isEmpty()) Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Outlined.LibraryMusic, null, tint = C.textLow, modifier = Modifier.size(36.dp))
                Spacer(Modifier.height(8.dp))
                Text("No sounds yet", style = T.title, color = C.textHi)
                Text("Add some from this phone, or put them on the PC in Downloads, String Deck, Sounds.", style = T.text, color = C.textMid)
            } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                s?.items?.chunked(cols)?.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { x ->
                            val on = x.file in s.playing
                            ActionTile(if (on) Icons.Outlined.Stop else Icons.Outlined.PlayArrow, x.name, { send("sound_play", mapOf("file" to x.file)) },
                                Modifier.weight(1f).height(76.dp), toggled = on, stacked = true)
                        }
                        repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

// ---------- history and alerts ----------

private val CHARTS = listOf(
    Triple("Temperature", listOf("cpu_temp" to "CPU", "gpu_temp" to "GPU"), "°"),
    Triple("Load", listOf("cpu_load" to "CPU", "gpu_load" to "GPU"), "%"),
    Triple("Memory", listOf("memory" to "Memory"), "%"))

@Composable
fun PastScreen(m: More, live: Boolean, send: Send, ask: (String, Map<String, Any>, (String?) -> Unit) -> Unit) {
    var span by remember { mutableStateOf("hour") }
    var chart by remember { mutableIntStateOf(0) }
    var edit by remember { mutableStateOf<Alert?>(null) }
    LaunchedEffect(live, span) { while (live) { send("history", mapOf("span" to span)); kotlinx.coroutines.delay(if (span == "hour") 10_000 else 60_000) } }
    val (_, series, unit) = CHARTS[chart]
    val past = m.past?.takeIf { it.span == span }
    Box {
        Panes(0.64f, {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CHARTS.forEachIndexed { i, c -> Choice(c.first, i == chart) { chart = i } }
                Spacer(Modifier.width(8.dp))
                Choice("Last hour", span == "hour") { span = "hour" }
                Choice("Last day", span == "day") { span = "day" }
            }
            Spacer(Modifier.height(12.dp))
            PastChart(series.map { (id, name) -> Triple(name, past?.series?.get(id).orEmpty(), past?.max?.get(id)) }, unit, span == "day")
        }, {
            Heading("Alerts", if (m.alerts.isEmpty()) "Get told on this phone when the PC runs hot, full or low." else null) {
                IconButton(Icons.Outlined.Add, "New alert") { edit = Alert("", "gpu_temp", 85, 10, true) }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                m.alerts.forEach { a ->
                    val k = METRICS[a.metric] ?: return@forEach
                    Line(onClick = { edit = a }) {
                        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                            Text(k.name, style = T.text, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (a.metric == "render") "After ${a.level} min or more" else "${if (k.under) "Under" else "Over"} ${a.level}${k.unit}${if (a.seconds > 0) " for ${a.seconds} s" else ""}", style = T.label, color = C.textMid)
                        }
                        OnOff(a.on, k.name) { send("alert_set", mapOf("item" to a.copy(on = it).json())) }
                    }
                }
            }
        })
        edit?.let { AlertSheet(it, ask) { edit = null } }
    }
}

@Composable
private fun ColumnScope.PastChart(lines: List<Triple<String, List<Float?>, Float?>>, unit: String, day: Boolean) {
    val colors = listOf(C.accent, C.warm)
    var at by remember { mutableStateOf<Float?>(null) }   // where a finger rests, 0..1
    val n = 240
    val i = at?.let { (it * (n - 1)).toInt().coerceIn(0, n - 1) }
    val empty = lines.all { l -> l.second.none { it != null } }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
        lines.forEachIndexed { k, (name, vals, max) ->
            // The reading under the finger, or the latest one.
            val v = if (i != null) vals.getOrNull(i) else vals.lastOrNull { it != null }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).clip(CircleShape).background(colors[k]))
                Spacer(Modifier.width(8.dp))
                Column {
                    Text("$name ${v?.let { "${it.toInt()}$unit" } ?: "–"}", style = T.num, color = C.textHi)
                    Text(if (max != null) "Highest ${max.toInt()}$unit" else "Not measured", style = T.label, color = C.textMid)
                }
            }
        }
        Spacer(Modifier.weight(1f))
        if (i != null) Text(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(System.currentTimeMillis() - ((n - 1 - i) * (if (day) 360_000L else 15_000L)))),
            style = T.num, color = C.textMid)
    }
    Spacer(Modifier.height(10.dp))
    val grid = C.line
    Row(Modifier.fillMaxWidth().height(170.dp)) {
        Column(Modifier.fillMaxHeight().width(36.dp), verticalArrangement = Arrangement.SpaceBetween) {
            listOf(100, 75, 50, 25, 0).forEach { Text("$it", style = T.label, color = C.textMid) }
        }
        Box(Modifier.weight(1f).fillMaxHeight().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize().pointerInput(Unit) {
                awaitEachGesture {
                    val d = awaitFirstDown()
                    at = (d.position.x / size.width).coerceIn(0f, 1f)
                    while (true) {
                        val e = awaitPointerEvent().changes.first()
                        if (!e.pressed) break
                        at = (e.position.x / size.width).coerceIn(0f, 1f)
                    }
                    at = null
                }
            }) {
                for (q in 0..4) drawLine(grid, Offset(0f, size.height * q / 4), Offset(size.width, size.height * q / 4), 1f)
                lines.forEachIndexed { k, l ->
                    val p = Path()
                    var pen = false
                    var last = -10
                    l.second.forEachIndexed { x, v ->
                        if (v != null) {
                            val o = Offset(size.width * x / (n - 1), size.height * (1 - v.coerceIn(0f, 100f) / 100))
                            // A point or two missing is only a late reading; a longer hole stays a hole.
                            if (pen && x - last <= 3) p.lineTo(o.x, o.y) else { p.moveTo(o.x, o.y); p.lineTo(o.x + 0.5f, o.y) }
                            pen = true
                            last = x
                        }
                    }
                    drawPath(p, colors[k], style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                }
                at?.let { drawLine(Color.White.copy(alpha = 0.6f), Offset(size.width * it, 0f), Offset(size.width * it, size.height), 1.dp.toPx()) }
            }
            if (empty) Text("The first readings show up here in a moment.", style = T.text, color = C.textMid)
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 36.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        (if (day) listOf("24 h ago", "18 h", "12 h", "6 h", "Now") else listOf("60 min ago", "45", "30", "15", "Now")).forEach { Text(it, style = T.label, color = C.textMid) }
    }
}

@Composable
private fun AlertSheet(start: Alert, ask: (String, Map<String, Any>, (String?) -> Unit) -> Unit, close: () -> Unit) {
    var a by remember { mutableStateOf(start) }
    var error by remember { mutableStateOf<String?>(null) }
    val k = METRICS.getValue(a.metric)
    Sheet(close) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(error ?: if (start.id.isEmpty()) "New alert" else "Alert", style = T.title, color = if (error != null) C.hot else C.textHi, modifier = Modifier.weight(1f), maxLines = 1)
            if (start.id.isNotEmpty()) IconButton(Icons.Outlined.Delete, "Remove this alert") { ask("alert_remove", mapOf("id" to a.id)) { error = it; if (it == null) close() } }
            PrimaryButton("Save", { ask("alert_set", mapOf("item" to a.copy(on = true).json())) { error = it; if (it == null) close() } }, Modifier.width(104.dp))
            IconButton(Icons.Outlined.Close, "Close", close)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Tell me when", style = T.label, color = C.textMid)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                METRICS.forEach { (id, x) -> Choice(x.name, id == a.metric) { a = a.copy(metric = id, level = (if (id == "render") 2 else if (id == "battery") 15 else if (id.endsWith("temp")) 85 else 90).coerceIn(x.levels)) } }
            }
            Text(if (a.metric == "render") "after working at least" else if (k.under) "goes under" else "goes over", style = T.label, color = C.textMid)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${a.level}${k.unit}", style = T.numM, color = C.textHi, modifier = Modifier.width(96.dp))
                // The slider runs 0..100; its ends are the levels that make sense for this reading.
                val r = k.levels
                DockSlider((a.level - r.first) * 100f / (r.last - r.first), { a = a.copy(level = (r.first + it / 100 * (r.last - r.first)).toInt().coerceIn(r)) }, {}, Modifier.weight(1f))
            }
            if (a.metric == "render") Text("The PC watches Blender, After Effects, Premiere, Resolve, Substance, Maya, Unreal and other programs like them. When one has kept the PC busy that long and then goes quiet, this phone tells you.", style = T.text, color = C.textMid)
            else Text("and stays there for", style = T.label, color = C.textMid)
            if (a.metric != "render") FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "No wait", 10 to "10 seconds", 30 to "30 seconds", 60 to "1 minute", 300 to "5 minutes").forEach { (s, n) -> Choice(n, a.seconds == s) { a = a.copy(seconds = s) } }
            }
        }
    }
}

// ---------- notifications ----------

@Composable
fun NotesScreen(m: More, icons: Map<String, ImageBitmap>, send: Send) {
    val n = m.notes
    Panes(0.64f, {
        Heading("From your PC") {
            if (n.items.isNotEmpty()) Choice("Clear all", false, icon = Icons.Outlined.DoneAll) { send("notes_dismiss", mapOf("ids" to org.json.JSONArray(n.items.map { it.id }))) }
        }
        when {
            !n.on -> Text("Off. Turn it on and Windows' notifications show up here and over the deck.", style = T.text, color = C.textMid)
            n.problem != null -> Text(n.problem, style = T.text, color = C.hot)
            n.items.isEmpty() -> Text("Nothing new.", style = T.text, color = C.textMid)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (n.on) n.items.forEach { x ->
                key(x.id) {
                    Line {
                        AppIcon(x.icon?.let { icons[it] }, Icons.Outlined.Notifications, 24)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                            Text("${x.app} · ${ago(x.at)}", style = T.label, color = C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (x.title.isNotBlank()) Text(x.title, style = T.section, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (x.text.isNotBlank()) Text(x.text, style = T.text, color = C.textHi, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(Icons.Outlined.Close, "Clear this one") { send("notes_dismiss", mapOf("ids" to org.json.JSONArray(listOf(x.id)))) }
                    }
                }
            }
        }
    }, {
        Heading("Settings")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("PC notifications here", style = T.text, color = C.textHi, modifier = Modifier.weight(1f))
            OnOff(n.on, "PC notifications") { send("notes_set", mapOf("on" to it)) }
        }
        if (n.on) {
            Spacer(Modifier.height(12.dp))
            Text("Apps", style = T.label, color = C.textMid)
            val apps = (n.items.map { it.app } + n.hidden).distinct().sorted()
            if (apps.isEmpty()) Text("Apps show up here once they send something.", style = T.text, color = C.textMid)
            apps.forEach { a ->
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(a, style = T.text, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    OnOff(a !in n.hidden, a) { send("notes_set", mapOf("app" to a, "show" to it)) }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("They go straight from your PC to this phone. Neither keeps them. Clearing one here clears it on the PC too.", style = T.label, color = C.textMid)
    })
}

// ---------- files from the PC ----------

@Composable
fun FilesScreen(m: More, live: Boolean, send: Send, fetch: (PcFile) -> Unit, tell: (String) -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(live) { if (live) send("files", emptyMap()) }
    val waiting = m.files.filter { m.fetching[it.id]?.uri == null }
    Panes(0.64f, {
        Heading("From your PC") {
            if (waiting.size > 1) Choice("Save all", false, icon = Icons.Outlined.Download) { waiting.forEach(fetch) }
            IconButton(Icons.Outlined.Refresh, "Look again") { send("files", emptyMap()) }
        }
        if (m.files.isEmpty()) Text("Nothing is waiting for this phone.", style = T.text, color = C.textMid)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            m.files.forEach { f ->
                val g = m.fetching[f.id]
                key(f.id) {
                    Line(onClick = if (g?.uri == null) ({ fetch(f) }) else null) {
                        Icon(if (g?.uri != null) Icons.Outlined.CheckCircle else Icons.Outlined.Description, null, tint = if (g?.uri != null) C.accent2 else C.textMid, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                            Text(f.name, style = T.text, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(g?.error ?: when { g == null -> sizeText(f.size); g.uri != null -> "Saved in Downloads"; else -> "${sizeText(g.got)} of ${sizeText(g.total)}" },
                                style = T.label, color = if (g?.error != null) C.hot else C.textMid)
                            if (g != null && g.uri == null && g.error == null) { Spacer(Modifier.height(4.dp)); Meter(g.got.toFloat() / g.total.coerceAtLeast(1)) }
                        }
                        if (g?.uri != null) IconButton(Icons.AutoMirrored.Outlined.OpenInNew, "Open ${f.name}") {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(g.uri, context.contentResolver.getType(g.uri)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                .onFailure { tell("No app on this phone opens ${f.name}. It's in Downloads.") }
                        } else if (g == null || g.error != null) IconButton(Icons.Outlined.Download, "Save ${f.name}") { fetch(f) }
                        IconButton(Icons.Outlined.Close, "Take ${f.name} off this list") { send("file_forget", mapOf("id" to f.id)); send("files", emptyMap()) }
                    }
                }
            }
        }
    }, {
        Heading("Send one from the PC")
        listOf("Drop it on the String Deck window, or right-click it and pick Send to, String Deck.", "Or put it in Downloads, String Deck, To phone.",
            "It shows up here. Tap it to save it in this phone's Downloads.").forEach { Text(it, style = T.text, color = C.textMid, modifier = Modifier.padding(bottom = 8.dp)) }
    })
}

internal fun sizeText(b: Long) = when {
    b >= 1L shl 30 -> String.format(Locale.US, "%.1f GB", b / 1073741824.0)
    b >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", b / 1048576.0)
    b >= 1024 -> "${b / 1024} KB"
    else -> "$b bytes"
}

internal fun ago(at: Long): String {
    val s = System.currentTimeMillis() / 1000 - at
    return when { s < 60 -> "just now"; s < 3600 -> "${s / 60} min ago"; s < 86400 -> "${s / 3600} h ago"; else -> "${s / 86400} d ago" }
}

// ---------- over every page ----------

/** A warning or a new notification at the top of the screen. A tap opens its page, the cross puts it away. */
@Composable
fun BoxScope.ToolBanner(m: More, icons: Map<String, ImageBitmap>, open: (String) -> Unit) {
    val b = m.banner
    LaunchedEffect(b) { if (b != null) { kotlinx.coroutines.delay(if (b.alert) 30_000 else 7_000); if (m.banner == b) m.banner = null } }
    var last by remember { mutableStateOf(b) }
    if (b != null) last = b
    AnimatedVisibility(b != null, Modifier.align(Alignment.TopCenter).padding(top = 10.dp, start = 16.dp, end = 16.dp),
        enter = slideInVertically { -it } + fadeIn(), exit = slideOutVertically { -it } + fadeOut()) {
        val x = last ?: return@AnimatedVisibility
        val s = RoundedCornerShape(16.dp)
        Row(Modifier.widthIn(max = 520.dp).clip(s).background(C.surface).border(if (x.alert) 2.dp else 1.dp, if (x.alert) C.hot else C.line, s)
            .clickable(role = Role.Button) { m.banner = null; if (x.open.isNotEmpty()) open(x.open) }.padding(start = 16.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (x.alert) Icon(Icons.Outlined.Warning, "Warning", tint = C.hot, modifier = Modifier.size(26.dp))
            else AppIcon(x.icon?.let { icons[it] }, if (x.open == "files") Icons.Outlined.Description else Icons.Outlined.Notifications, 26)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f, fill = false)) {
                if (x.title.isNotBlank()) Text(x.title, style = T.section, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (x.text.isNotBlank()) Text(x.text, style = T.text, color = C.textMid, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            IconButton(Icons.Outlined.Close, "Put away") { m.banner = null }
        }
    }
}

/** Pick one of the programs open on the PC. */
@Composable
internal fun RunningApps(m: More, chosen: String, send: Send, pick: (AppRef) -> Unit) {
    LaunchedEffect(Unit) { send("front_apps", emptyMap()) }
    val list = m.running
    if (list == null) Text("Asking the PC which apps are open…", style = T.text, color = C.textMid)
    else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        list.forEach { a -> Choice(a.name, a.exe == chosen) { pick(a) } }
        if (list.isEmpty()) Text("Open the app on the PC first.", style = T.text, color = C.textMid)
    }
}
