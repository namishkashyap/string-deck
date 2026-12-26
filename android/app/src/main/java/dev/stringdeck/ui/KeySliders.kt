@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package dev.stringdeck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.stringdeck.data.*
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.T
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private fun slideIcon(s: Slide, on: Boolean): ImageVector = when (s.what) {
    "volume" -> if (on) Icons.AutoMirrored.Outlined.VolumeUp else Icons.AutoMirrored.Outlined.VolumeOff
    "brightness" -> Icons.Outlined.LightMode
    "app" -> if (on) Icons.Outlined.GraphicEq else Icons.AutoMirrored.Outlined.VolumeOff
    else -> thingIcon(s.of.substringBefore('.'))
}

/**
 * A slider among the keys: the whole key is the track, and it fills up. Drag anywhere on it; it moves by how far the finger goes,
 * so touching it never makes it jump. Its icon mutes, or switches the light.
 */
@Composable
fun SliderKey(item: LauncherItem, level: Level?, arranging: Boolean, send: Send, edit: () -> Unit, modifier: Modifier = Modifier) {
    val s = item.slider ?: return
    val shape = RoundedCornerShape(14.dp)
    var held by remember { mutableStateOf(false) }
    var local by remember { mutableFloatStateOf((level?.level ?: 0).toFloat()) }
    var until by remember { mutableLongStateOf(0L) }
    var sent by remember { mutableLongStateOf(0L) }
    var length by remember { mutableIntStateOf(1) }
    val latest by rememberUpdatedState(level)
    LaunchedEffect(level) { if (!held && System.currentTimeMillis() > until) level?.level?.let { local = it.toFloat() } }
    LaunchedEffect(until) { if (until > 0) { delay(1600); if (!held) latest?.level?.let { local = it.toFloat() } } }
    fun go(v: Float) = send("slide", mapOf("id" to s.id, "level" to v.roundToInt()))
    val can = level?.level != null && !arranging
    val color = keyColor(item.color) ?: C.accent
    val back = C.card
    val fill = color.copy(alpha = if (level?.on == false) 0.14f else 0.38f).compositeOver(back)
    val view = LocalView.current
    val share = if (level?.level == null) 0f else local / 100f
    Box(
        modifier.clip(shape).drawBehind {
            drawRect(back)
            if (s.tall) drawRect(fill, Offset(0f, size.height * (1 - share)), Size(size.width, size.height * share))
            else drawRect(fill, size = Size(size.width * share, size.height))
        }.border(1.dp, C.line, shape)
            // A finger resting here isn't a hold that starts arranging the keys.
            .then(if (can) Modifier.pointerInput(Unit) {
                awaitPointerEventScope { while (true) SliderTouch.held = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed } }
            } else Modifier)
            .draggable(rememberDraggableState { d ->
                val was = local.roundToInt()
                local = (local + (if (s.tall) -d else d) * 100f / length.coerceAtLeast(1)).coerceIn(0f, 100f)
                val now = System.currentTimeMillis()
                if (local.roundToInt() != was) {
                    if (local == 0f || local == 100f) tap(view)
                    if (now - sent > 70) { sent = now; go(local) }
                }
            }, if (s.tall) Orientation.Vertical else Orientation.Horizontal, enabled = can,
                onDragStarted = { held = true }, onDragStopped = { held = false; until = System.currentTimeMillis() + 1500; go(local) })
            .then(if (arranging) Modifier.clickable(role = Role.Button, onClick = edit) else Modifier)
            .semantics {
                contentDescription = item.name
                if (level?.level != null) {
                    progressBarRangeInfo = ProgressBarRangeInfo(local, 0f..100f)
                    if (can) setProgress { v -> local = v.coerceIn(0f, 100f); until = System.currentTimeMillis() + 1500; go(local); true }
                }
            },
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            length = if (s.tall) constraints.maxHeight else constraints.maxWidth
            val icon: @Composable () -> Unit = {
                val switch = s.what != "brightness" && can
                val name = if (s.what == "home") "Switch ${item.name}" else if (level?.on == false) "Unmute ${item.name}" else "Mute ${item.name}"
                Box(Modifier.size(44.dp).clip(CircleShape).then(if (switch) Modifier.clickable(role = Role.Button, onClickLabel = name) { tap(view); send("slide_tap", mapOf("id" to s.id)) } else Modifier),
                    contentAlignment = Alignment.Center) {
                    Icon(item.glyph?.let { GLYPHS[it] } ?: slideIcon(s, level?.on != false), if (switch) name else null,
                        tint = if (level?.on == false && s.what != "home") C.hot else C.textHi, modifier = Modifier.size(24.dp))
                }
            }
            val value: @Composable () -> Unit = {
                Text(if (level?.level == null) "–" else "${local.roundToInt()}%", style = T.section.copy(fontFeatureSettings = "tnum"), color = C.textHi, maxLines = 1)
            }
            val name: @Composable (Modifier) -> Unit = { m -> Text(item.name, m, style = T.label, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            if (s.tall) Column(Modifier.fillMaxSize().padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                value()
                Spacer(Modifier.weight(1f))
                icon()
                name(Modifier)
            } else Row(Modifier.fillMaxSize().padding(start = 6.dp, end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                icon()
                Spacer(Modifier.width(4.dp))
                name(Modifier.weight(1f))
                Spacer(Modifier.width(6.dp))
                value()
            }
        }
    }
}

/** Make a slider or change one: what it moves, its shape, name and colour. */
@Composable
fun SliderSheet(item: LauncherItem?, index: Int?, page: String, deck: KeyDeck, close: () -> Unit) {
    var s by remember { mutableStateOf(item?.slider ?: Slide("", "")) }
    var name by remember { mutableStateOf(item?.title ?: item?.name ?: "") }
    var named by remember { mutableStateOf(item != null) }   // the person typed a name, so choosing something else keeps it
    var color by remember { mutableStateOf(item?.color) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val m = deck.tools
    DisposableEffect(Unit) {
        deck.ask("mixer_watch", mapOf("on" to true)) {}
        if (m?.features?.contains("home") == true) deck.ask("home", emptyMap()) {}
        onDispose { deck.ask("mixer_watch", mapOf("on" to false)) {} }
    }
    fun choose(x: Slide, title: String) { s = x.copy(id = s.id, tall = s.tall); if (!named) name = title.take(40); error = null }
    Sheet(close) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(error ?: if (item == null) "New slider" else "Slider", style = T.title, color = if (error != null) C.hot else C.textHi, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            PrimaryButton(if (busy) "Saving…" else "Save", {
                busy = true
                val args = mapOf("page" to page, "item" to org.json.JSONObject().put("id", s.id).put("name", name.trim()).put("slider", s.json())
                    .put("color", color ?: "").put("icon", item?.glyph ?: "")) + (index?.let { mapOf("index" to it) } ?: emptyMap())
                deck.ask("slider_set", args) { bad -> busy = false; error = bad; if (bad == null) close() }
            }, Modifier.width(112.dp), enabled = !busy && s.what.isNotEmpty() && name.isNotBlank())
            IconButton(Icons.Outlined.Close, "Close", close)
        }
        Spacer(Modifier.height(8.dp))
        val row: @Composable (@Composable () -> Unit) -> Unit = { c ->
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { c() }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("What it moves", style = T.section, color = C.textHi)
            row {
                Choice("PC volume", s.what == "volume") { choose(Slide("", "volume"), "Volume") }
                Choice("Screen brightness", s.what == "brightness") { choose(Slide("", "brightness"), "Brightness") }
            }
            val apps = m?.mixer?.apps.orEmpty().map { it.id to it.name }
            Text("Volume of one app", style = T.label, color = C.textMid)
            row {
                (apps + listOfNotNull((s.app to name).takeIf { s.what == "app" && apps.none { a -> a.first == s.app } }))
                    .forEach { (id, n) -> Choice(n, s.what == "app" && s.app == id) { choose(Slide("", "app", app = id), n) } }
            }
            if (apps.isEmpty()) Text("Play something in the app on the PC, and it shows here.", style = T.label, color = C.textMid)
            val things = m?.things.orEmpty().filter { it.kind in SLIDES_AT_HOME }
            if (things.isNotEmpty()) {
                Text("At home", style = T.label, color = C.textMid)
                row { things.forEach { t -> Choice(t.name, s.of == t.id && s.what == "home", icon = thingIcon(t.kind)) { choose(Slide("", "home", of = t.id), t.name) } } }
            }
            Text("Shape", style = T.section, color = C.textHi, modifier = Modifier.padding(top = 8.dp))
            row {
                Choice("Two keys wide", !s.tall) { s = s.copy(tall = false) }
                Choice("Two keys tall", s.tall) { s = s.copy(tall = true) }
            }
            Field("Name", name, { name = it.take(40); named = true })
            Text("Colour", style = T.label, color = C.textMid)
            row {
                (listOf<Pair<String?, String>>(null to "The deck's own colour") + KEY_COLORS).forEach { (hex, label) ->
                    val on = color.equals(hex, ignoreCase = true)
                    Box(Modifier.size(44.dp).clip(CircleShape).border(2.dp, if (on) C.textHi else Color.Transparent, CircleShape)
                        .clickable(role = Role.Button) { color = hex }.semantics { contentDescription = label; selected = on }, contentAlignment = Alignment.Center) {
                        Box(Modifier.size(30.dp).clip(CircleShape).background(keyColor(hex) ?: C.accent).border(1.dp, C.line, CircleShape))
                    }
                }
            }
        }
    }
}
