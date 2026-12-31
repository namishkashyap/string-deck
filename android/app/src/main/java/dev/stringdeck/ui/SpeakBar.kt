package dev.stringdeck.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardReturn
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.stringdeck.data.ScreenLink
import dev.stringdeck.data.VoiceLink
import dev.stringdeck.data.VoicePhase
import dev.stringdeck.data.VoicePrefs
import dev.stringdeck.data.langName
import dev.stringdeck.joined
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.T
import kotlinx.coroutines.delay

/** Types what was said where the cursor is on the PC, and remembers it so that it can be taken back. */
class Spoken(private val screen: ScreenLink) {
    private var text by mutableStateOf<String?>(null)
    private var acts = -1

    /** Nothing was typed, pressed or clicked since: then the cursor still stands behind these words. */
    private val fresh get() = text != null && acts == screen.acts
    val canUndo get() = fresh

    fun write(said: String, send: Boolean) {
        val t = joined(if (fresh) text else null, said)
        screen.say(t)
        text = t
        if (send) { screen.key("enter"); text = null }
        acts = screen.acts
    }

    fun undo() {
        val t = text ?: return
        if (fresh) screen.erase(t.codePointCount(0, t.length))
        text = null
    }
}

/**
 * Speak on the Screen page: this phone listens, the PC writes it down and it is typed where the cursor is, in any program. The PC's own
 * microphone, which may be in another room, is not used. It sits at the top, because chat boxes are at the bottom.
 */
@Composable
fun SpeakBar(voice: VoiceLink, spoken: Spoken, screen: ScreenLink, prefs: VoicePrefs, modifier: Modifier, close: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var begin by remember { mutableStateOf(true) }      // opening it starts listening, as soon as the PC answers
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { begin = it }
    LaunchedEffect(begin) {
        if (!begin) return@LaunchedEffect
        if (!VoiceLink.micAllowed(ctx)) { begin = false; ask.launch(Manifest.permission.RECORD_AUDIO); return@LaunchedEffect }
        while (!voice.canStart && voice.phase != VoicePhase.Problem) delay(50)
        if (voice.phase != VoicePhase.Problem) voice.start(prefs.wish("text"))
        begin = false
    }
    val listening = voice.phase == VoicePhase.Listening
    val writing = voice.phase == VoicePhase.Writing
    val again = voice.phase == VoicePhase.Problem && !voice.canStart
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.widthIn(max = 640.dp).fillMaxWidth().clip(shape).background(C.surface).border(1.dp, C.line, shape)
            .clickable(remember { MutableInteractionSource() }, indication = null) {}      // keep touches off the PC
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(56.dp).clip(CircleShape).background(C.accent.copy(alpha = if (listening) 0.12f + 0.5f * voice.level else 0f)), contentAlignment = Alignment.Center) {
                Box(Modifier.size(48.dp).clip(CircleShape).background(if (writing) C.tile else if (listening) C.hot else C.accent)
                    .clickable(enabled = !writing, role = Role.Button) {
                        if (listening) voice.stop() else { if (again) voice.again(); begin = true }
                    }, contentAlignment = Alignment.Center) {
                    Icon(if (listening) Icons.Outlined.Stop else if (again) Icons.Outlined.Refresh else Icons.Outlined.Mic, if (listening) "Finish" else if (again) "Try again" else "Speak",
                        tint = if (writing) C.textLow else if (listening) Color.White else C.onAccent, modifier = Modifier.size(26.dp))
                }
            }
            Column(Modifier.weight(1f)) {
                Text(when {
                    voice.problem != null -> voice.problem!!
                    listening -> "Listening. Tap to finish."
                    writing -> "Writing it down…"
                    voice.phase == VoicePhase.Ready -> "Click a text box on the PC, then speak"
                    voice.phase == VoicePhase.Loading -> "Your PC is getting ready…"
                    else -> "Connecting to your PC…"
                }, style = T.label, color = if (voice.problem != null) C.warm else C.textMid, maxLines = 2)
                if (voice.heard.isNotBlank()) Text("…" + voice.heard.takeLast(70), style = T.text, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (listening || writing) BarKey(Icons.Outlined.Close, "Throw it away") { voice.cancel() }
            else {
                if (spoken.canUndo) BarKey(Icons.AutoMirrored.Outlined.Undo, "Take back what was written", spoken::undo)
                BarKey(Icons.AutoMirrored.Outlined.KeyboardReturn, "Enter") { screen.key("enter") }
                BarKey(Icons.Outlined.Close, "Close", close)
            }
        }
        if (!listening && !writing) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Choice(prefs.only?.let(::langName) ?: if (prefs.langs.size == 1) langName(prefs.langs[0]) else "Auto", prefs.only != null) { prefs.next() }
            Choice("In English", prefs.english) { prefs.changeEnglish(!prefs.english) }
            Choice("Then press Enter", prefs.send) { prefs.changeSend(!prefs.send) }
        }
    }
}

@Composable
private fun BarKey(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(C.surfaceHi).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, name, tint = C.textHi, modifier = Modifier.size(22.dp))
    }
}
