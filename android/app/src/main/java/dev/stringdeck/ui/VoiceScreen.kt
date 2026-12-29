@file:OptIn(ExperimentalLayoutApi::class)

package dev.stringdeck.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.automirrored.outlined.KeyboardReturn
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SpaceBar
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import dev.stringdeck.data.Snippet
import dev.stringdeck.data.VoiceLangs
import dev.stringdeck.data.VoiceLink
import dev.stringdeck.data.VoicePhase
import dev.stringdeck.data.VoicePrefs
import dev.stringdeck.data.langName
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.S
import dev.stringdeck.ui.theme.T
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** What the keys of the voice keyboard do. */
interface VoiceKeys {
    fun mic(); fun cancel(); fun undo(); fun back(); fun space(); fun enter(); fun leave(); fun settings()
}

private fun line(l: VoiceLink, secret: Boolean): String = when {
    secret -> "Passwords can't be spoken. Use your other keyboard."
    l.phase == VoicePhase.Connecting -> "Connecting to your PC…"
    l.phase == VoicePhase.Loading -> "Your PC is getting ready…"
    l.phase == VoicePhase.Problem || l.phase == VoicePhase.Ready && l.problem != null -> l.problem ?: "That didn't work"
    l.phase == VoicePhase.Writing -> "Writing it down…"
    l.phase == VoicePhase.Listening -> "Listening. Tap to finish."
    else -> "Tap and speak"
}

/** The keyboard itself: a big microphone, what was heard, and the few keys you need without typing. */
@Composable
fun VoiceKeysPanel(l: VoiceLink, p: VoicePrefs, secret: Boolean, canUndo: Boolean, keys: VoiceKeys) {
    val listening = l.phase == VoicePhase.Listening
    BoxWithConstraints(Modifier.fillMaxWidth().background(C.bg).navigationBarsPadding()) {
        val wide = maxWidth > 560.dp
        val top: @Composable (Modifier) -> Unit = { m ->
            Row(m, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice(p.only?.let(::langName) ?: if (p.langs.size == 1) langName(p.langs[0]) else l.lang?.let { "Auto · ${langName(it)}" } ?: "Auto", p.only != null) { p.next() }
                Choice("In English", p.english, Modifier.semantics { contentDescription = "Write in English: ${if (p.english) "on" else "off"}" }, icon = Icons.Outlined.Translate) { p.changeEnglish(!p.english) }
                Spacer(Modifier.weight(1f))
                if (canUndo) Key(Icons.AutoMirrored.Outlined.Undo, "Take back what was written", keys::undo)
                Key(Icons.Outlined.Settings, "Voice typing settings", keys::settings)
            }
        }
        val mic: @Composable () -> Unit = {
            Box(Modifier.size(if (wide) 104.dp else 112.dp), contentAlignment = Alignment.Center) {
                val ring = 76.dp + 34.dp * (if (listening) l.level else 0f)
                Box(Modifier.size(ring).clip(CircleShape).background(C.accent.copy(alpha = if (listening) 0.22f else 0f)))
                val able = !secret && l.phase != VoicePhase.Writing
                Box(Modifier.size(72.dp).clip(CircleShape).background(if (!able) C.tile else if (listening) C.hot else C.accent)
                    .clickable(enabled = able, role = Role.Button, onClick = keys::mic), contentAlignment = Alignment.Center) {
                    val again = l.phase == VoicePhase.Problem && !l.canStart
                    Icon(if (listening) Icons.Outlined.Stop else if (again) Icons.Outlined.Refresh else Icons.Outlined.Mic, if (listening) "Finish" else if (again) "Try again" else "Speak",
                        tint = if (!able) C.textLow else if (listening) androidx.compose.ui.graphics.Color.White else C.onAccent, modifier = Modifier.size(32.dp))
                }
            }
        }
        val said: @Composable (Modifier) -> Unit = { m ->
            Column(m, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(line(l, secret), style = T.text, color = if (l.problem != null) C.warm else C.textMid, textAlign = TextAlign.Center, maxLines = 3)
                if (l.heard.isNotBlank()) Text(l.heard.takeLast(160), style = T.body, color = C.textHi, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        val bottom: @Composable (Modifier) -> Unit = { m ->
            Row(m, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Key(Icons.Outlined.Keyboard, "Other keyboard", keys::leave, Modifier.weight(1f))
                if (listening || l.phase == VoicePhase.Writing) Key(Icons.Outlined.Close, "Throw it away", keys::cancel, Modifier.weight(2f))
                else Key(Icons.Outlined.SpaceBar, "Space", keys::space, Modifier.weight(2f))
                Key(Icons.AutoMirrored.Outlined.Backspace, "Delete", keys::back, Modifier.weight(1f), repeats = true)
                Key(Icons.AutoMirrored.Outlined.KeyboardReturn, "Enter", keys::enter, Modifier.weight(1f))
            }
        }
        if (wide) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            mic()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                top(Modifier.fillMaxWidth())
                said(Modifier.fillMaxWidth().height(44.dp))
                bottom(Modifier.fillMaxWidth())
            }
        } else Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            top(Modifier.fillMaxWidth())
            said(Modifier.fillMaxWidth().height(72.dp))
            mic()
            Spacer(Modifier.height(8.dp))
            bottom(Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Key(icon: ImageVector, label: String, press: () -> Unit, modifier: Modifier = Modifier, repeats: Boolean = false) {
    val s = RoundedCornerShape(10.dp)
    val view = LocalView.current
    val now by rememberUpdatedState(press)
    Box(modifier.heightIn(min = 46.dp).widthIn(min = 46.dp).clip(s).background(C.tile).border(1.dp, C.line, s).then(
        if (!repeats) Modifier.clickable(remember { MutableInteractionSource() }, androidx.compose.foundation.LocalIndication.current, role = Role.Button) { tap(view); now() }
        else Modifier.semantics { role = Role.Button; onClick { now(); true } }.pointerInput(Unit) {
            detectTapGestures(onPress = {     // held down, it goes on deleting
                tap(view); now()
                if (withTimeoutOrNull(400) { tryAwaitRelease() } == null) while (withTimeoutOrNull(55) { tryAwaitRelease() } == null) now()
            })
        }), contentAlignment = Alignment.Center) { Icon(icon, label, tint = C.textHi, modifier = Modifier.size(22.dp)) }
}

/** More > Voice typing: switching the keyboard on, a place to try it, and how it should write. */
@Composable
fun VoiceScreen() {
    val c = LocalContext.current
    val p = remember { VoicePrefs.of(c) }
    var mic by remember { mutableStateOf(VoiceLink.micAllowed(c)) }
    var on by remember { mutableStateOf(VoiceLink.keyboardOn(c)) }
    val look = { mic = VoiceLink.micAllowed(c); on = VoiceLink.keyboardOn(c) }
    LifecycleResumeEffect(Unit) { look(); onPauseOrDispose { } }
    LaunchedEffect(Unit) { while (true) { delay(1500); look() } }
    var asked by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        look()
        if (!ok && asked) c.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", c.packageName, null)))
        asked = true
    }
    var trial by remember { mutableStateOf("") }
    Panes(0.5f, {
        Heading("Speak in any app", "Speak into this phone and your PC writes it as a clean sentence. Your voice stays between the two.")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Step(mic, "Allow the microphone", "Allow") { ask.launch(Manifest.permission.RECORD_AUDIO) }
            Step(on, "Switch on “String Deck voice” in Android's keyboards", "Open") { runCatching { c.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) } }
            Step(null, "In a text box, change to it with your keyboard's globe or keyboard key", "Choose") {
                (c.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
            }
            Field("Try it here", trial, { trial = it }, lines = 3)
        }
        Spacer(Modifier.height(16.dp))
        Heading("You speak", "Pick only the languages you use: the PC then never writes another one. The keyboard's first key switches between them.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            VoiceLangs.forEach { (code, name, own) -> Choice(if (own == name) name else "$name · $own", code in p.langs) { p.toggleLang(code) } }
        }
    }, {
        Heading("It writes")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Setting("Clean sentences", "No “um”, no word twice. “Friday, no wait, Monday” becomes “Monday”, and “First… Second… Third…” a list.", p.clean, p::changeClean)
            Setting("Always in English", "Speak another language and get English.", p.english, p::changeEnglish)
            Setting("Stop when I pause", "Two quiet seconds finish the sentence.", p.auto, p::changeAuto)
            Setting("Listen at once", "Starts as soon as the keyboard opens.", p.start, p::changeStart)
            Setting("Then go back to my keyboard", "Changes back after each time you speak.", p.back, p::changeBack)
        }
        Spacer(Modifier.height(16.dp))
        Heading("Your words", "Names and terms it should spell your way.")
        var word by remember { mutableStateOf("") }
        val addWord = { word.split(",").map { it.trim() }.filter { it.isNotEmpty() && it !in p.words }.let { if (it.isNotEmpty()) p.changeWords(p.words + it) }; word = "" }
        Row(verticalAlignment = Alignment.Bottom) {
            Field("Word or name", word, { word = it }, Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Choice("Add", false, enabled = word.isNotBlank()) { addWord() }
        }
        if (p.words.isNotEmpty()) FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            p.words.forEach { w -> Choice(w, false, Modifier.semantics { contentDescription = "Remove $w" }, icon = Icons.Outlined.Close) { p.changeWords(p.words - w) } }
        }
        Spacer(Modifier.height(16.dp))
        Heading("Shortcuts", "Say a few words, get a whole text: “my address”, “payment details”.")
        var say by remember { mutableStateOf("") }
        var write by remember { mutableStateOf("") }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("When I say", say, { say = it })
            Field("Write", write, { write = it }, lines = 2)
            Choice("Add shortcut", false, enabled = say.isNotBlank() && write.isNotBlank()) {
                p.changeSnippets(p.snippets.filter { !it.say.equals(say.trim(), true) } + Snippet(say.trim(), write.trim())); say = ""; write = ""
            }
            p.snippets.forEach { s ->
                Line {
                    Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                        Text(s.say, style = T.text, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(s.write.replace("\n", " "), style = T.label, color = C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Choice("Remove", false) { p.changeSnippets(p.snippets - s) }
                }
            }
        }
    })
}

@Composable
private fun Step(done: Boolean?, text: String, act: String, go: () -> Unit) = Line {
    Icon(if (done == true) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked, if (done == true) "Done" else null, tint = if (done == true) C.accent2 else C.textMid, modifier = Modifier.size(20.dp))
    Spacer(Modifier.width(10.dp))
    Text(text, style = T.text, color = C.textHi, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
    Spacer(Modifier.width(8.dp))
    if (done != true) Choice(act, false, onClick = go)
}

@Composable
private fun Setting(title: String, about: String, on: Boolean, change: (Boolean) -> Unit) = Line {
    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
        Text(title, style = T.text, color = C.textHi)
        Text(about, style = T.label, color = C.textMid)
    }
    Spacer(Modifier.width(8.dp))
    OnOff(on, title, change)
}
