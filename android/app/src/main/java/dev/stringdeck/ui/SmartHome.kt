@file:OptIn(ExperimentalLayoutApi::class)

package dev.stringdeck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.stringdeck.data.*
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.S
import dev.stringdeck.ui.theme.T
import kotlinx.coroutines.delay

private val KINDS = linkedMapOf("light" to "Lights", "switch" to "Switches", "fan" to "Fans", "cover" to "Blinds and doors", "media_player" to "Players",
    "scene" to "Scenes", "script" to "Scripts", "automation" to "Automations")

internal fun thingIcon(kind: String): ImageVector = when (kind) {
    "light" -> Icons.Outlined.Lightbulb
    "fan" -> Icons.Outlined.Air
    "cover" -> Icons.Outlined.Blinds
    "media_player" -> Icons.Outlined.Speaker
    "scene" -> Icons.Outlined.Palette
    "script", "automation" -> Icons.Outlined.AutoAwesome
    else -> Icons.Outlined.PowerSettingsNew
}

@Composable
private fun Nothing(icon: ImageVector, title: String, text: String, more: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = C.textLow, modifier = Modifier.size(36.dp))
        Spacer(Modifier.height(8.dp))
        Text(title, style = T.title, color = C.textHi, textAlign = TextAlign.Center)
        Text(text, style = T.text, color = C.textMid, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 460.dp))
        more()
    }
}

/** Lights, switches and scenes of Home Assistant. */
@Composable
fun SmartHomeScreen(m: More, live: Boolean, ask: (String, Map<String, Any>, (String?) -> Unit) -> Unit) {
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(live) { while (live) { ask("home", emptyMap()) { error = it }; delay(5_000) } }
    val things = m.things
    when {
        m.homeSet == false -> Nothing(Icons.Outlined.Home, "No smart home yet", "Connect Home Assistant in the String Deck app on your PC: Extras, Smart home.")
        things.isEmpty() && error != null -> Nothing(Icons.Outlined.CloudOff, "Home Assistant doesn't answer", error!!)
        things.isEmpty() -> Nothing(Icons.Outlined.Home, "Smart home", if (m.homeSet == null) "Asking the PC…" else "Nothing to switch in Home Assistant.")
        else -> BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = S.pad)) {
            val cols = ((maxWidth + 8.dp) / 168.dp).toInt().coerceIn(2, 8)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = S.pad), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                error?.let { Text(it, style = T.text, color = C.warm) }
                things.groupBy { KINDS[it.kind] ?: "Other" }.forEach { (group, list) ->
                    Text(group, style = T.section, color = C.textMid, modifier = Modifier.padding(top = 4.dp))
                    list.chunked(cols).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { x ->
                                ActionTile(thingIcon(x.kind), x.name, {
                                    // Shown at once; the next look at Home Assistant puts it right if it didn't work.
                                    if (x.kind !in ONE_WAY) m.things = m.things.map { if (it.id == x.id) it.copy(on = !it.on) else it }
                                    ask("home_tap", mapOf("id" to x.id)) { error = it }
                                }, Modifier.weight(1f).height(76.dp), toggled = x.on, stacked = true)
                            }
                            repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

private val ONE_WAY = setOf("scene", "script", "button", "input_button")

/** A Twitch channel's chat to read, with subs, raids and bits standing out. */
@Composable
fun ChatScreen(m: More, live: Boolean, send: Send, ask: (String, Map<String, Any>, (String?) -> Unit) -> Unit) {
    LifecycleResumeEffect(live) {
        if (live) send("chat_watch", mapOf("on" to true))
        onPauseOrDispose { if (live) send("chat_watch", mapOf("on" to false)) }
    }
    var edit by remember { mutableStateOf(false) }
    var name by remember(m.chat.channel) { mutableStateOf(m.chat.channel) }
    var error by remember { mutableStateOf<String?>(null) }
    val c = m.chat
    Column(Modifier.fillMaxSize().padding(S.pad)) {
        if (c.channel.isEmpty() || edit) Card(Modifier.fillMaxWidth()) {
            Heading("Twitch chat", "Read any channel's chat here. No sign-in is needed, so this page can't write in it.") {
                if (edit) IconButton(Icons.Outlined.Close, "Close") { edit = false; error = null }
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("Channel name or link", name, { name = it.take(80); error = null }, Modifier.weight(1f))
                PrimaryButton("Show", { ask("chat_set", mapOf("channel" to name.trim())) { error = it; if (it == null) edit = false } }, Modifier.width(96.dp), enabled = name.isNotBlank())
            }
            error?.let { Text(it, style = T.text, color = C.hot, modifier = Modifier.padding(top = 8.dp)) }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(c.channel, style = T.title, color = C.textHi, modifier = Modifier.weight(1f), maxLines = 1)
                Text(when (c.state) { "on" -> "Live chat"; "connecting" -> "Connecting"; "lost" -> "Reconnecting"; else -> "" }, style = T.label, color = if (c.state == "lost") C.warm else C.textMid)
                IconButton(Icons.Outlined.Edit, "Change the channel") { edit = true }
            }
            if (c.items.isEmpty()) Nothing(Icons.AutoMirrored.Outlined.Chat, "Quiet so far", "New messages show up here.")
            else {
                val list = rememberLazyListState()
                // Follows the chat, unless you scrolled up to read.
                val atEnd by remember { derivedStateOf { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= list.layoutInfo.totalItemsCount - 3 } }
                LaunchedEffect(c.items.lastOrNull()?.id) { if (atEnd) list.scrollToItem(c.items.lastIndex) }
                LazyColumn(Modifier.fillMaxSize(), list, verticalArrangement = Arrangement.spacedBy(6.dp)) { items(c.items, key = { it.id }) { ChatRow(it) } }
            }
        }
    }
}

@Composable
private fun ChatRow(l: ChatLine) {
    if (l.note != null) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(C.accent.copy(alpha = 0.2f)).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Text(l.note, style = T.body.copy(fontWeight = FontWeight.SemiBold), color = C.textHi)
        if (l.text.isNotBlank()) Text(l.text, style = T.body, color = C.textHi)
    } else Text(buildAnnotatedString {
        withStyle(SpanStyle(readable(keyColor(l.color)), fontWeight = FontWeight.SemiBold)) { append(l.name) }
        if (l.mod) withStyle(SpanStyle(C.textMid)) { append(" (mod)") }
        append("  ")
        append(l.text)
    }, style = T.body, color = C.textHi, modifier = Modifier.padding(horizontal = 12.dp))
}

/** Twitch lets people pick dark blue names; here those get lighter until they can be read. */
private fun readable(c: Color?): Color = if (c == null) C.accent2 else if (c.luminance() < 0.25f) lerp(c, Color.White, 0.5f) else c
