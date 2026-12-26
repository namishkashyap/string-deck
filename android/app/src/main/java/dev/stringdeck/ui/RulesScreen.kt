@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package dev.stringdeck.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.stringdeck.data.*
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.S
import dev.stringdeck.ui.theme.T

/** Rules worth having on day one: a tap opens them in the editor, ready to change and save. */
private val IDEAS = listOf(
    Rule(event = "call_start", open = "meeting", wake = true),
    Rule(event = "lock", saver = true),
    Rule(event = "unlock", wake = true, open = "home"),
    Rule(event = "time", time = "18:00", days = (0..4).toSet(), text = "Time to wrap up", wake = true))

@Composable
fun RulesScreen(m: More, deck: KeyDeck, installed: List<InstalledApp>?, icons: Map<String, ImageBitmap>, requestIcon: (String) -> Unit, loadInstalled: () -> Unit, send: Send) {
    var edit by remember { mutableStateOf<Rule?>(null) }
    Box(Modifier.fillMaxSize()) {
        Panes(0.62f, {
            Heading("Rules", if (m.rules.isEmpty()) "When something happens on the PC, do something for me." else null) {
                Choice("New rule", false, icon = Icons.Outlined.Add) { edit = Rule() }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                m.rules.forEach { r ->
                    Line(onClick = { edit = r }) {
                        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                            Text(r.summary, style = T.section, color = C.textHi, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(r.does, style = T.text, color = C.textMid, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.width(8.dp))
                        OnOff(r.on, r.summary) { send("rule_set", mapOf("item" to r.copy(on = it).json())) }
                    }
                }
            }
        }, {
            Heading("Start from one of these")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                IDEAS.forEach { r ->
                    Line(onClick = { edit = r }) {
                        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                            Text(r.summary, style = T.text, color = C.textHi)
                            Text(r.does, style = T.label, color = C.textMid)
                        }
                        Icon(Icons.Outlined.Add, null, tint = C.textMid, modifier = Modifier.padding(end = 8.dp).size(20.dp))
                    }
                }
            }
        })
        edit?.let { RuleEditor(it, m, deck, installed, icons, requestIcon, loadInstalled, send) { edit = null } }
    }
}

@Composable
private fun RuleEditor(start: Rule, m: More, deck: KeyDeck, installed: List<InstalledApp>?, icons: Map<String, ImageBitmap>, requestIcon: (String) -> Unit,
                       loadInstalled: () -> Unit, send: Send, close: () -> Unit) {
    var r by remember { mutableStateOf(start) }
    var form by remember { mutableStateOf<Pair<Int, Step>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Sheet({ if (form != null) form = null else close() }) {
        form?.let { f ->
            StepForm(f.second, deck, installed, icons, requestIcon, loadInstalled, { form = null }) { s ->
                r = r.copy(steps = r.steps.toMutableList().apply { if (f.first < size) this[f.first] = s else add(s) })
                form = null
            }
            return@Sheet
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(error ?: if (start.id.isEmpty()) "New rule" else "Rule", style = T.title, color = if (error != null) C.hot else C.textHi,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (start.id.isNotEmpty()) IconButton(Icons.Outlined.Delete, "Remove this rule") { deck.ask("rule_remove", mapOf("id" to r.id)) { error = it; if (it == null) close() } }
            Choice("Try", false, icon = Icons.Outlined.PlayArrow, enabled = r.ready && !busy) {
                busy = true
                deck.ask("rule_try", mapOf("item" to r.json())) { error = it; busy = false }
            }
            PrimaryButton("Save", { deck.ask("rule_set", mapOf("item" to r.copy(on = true).json())) { error = it; if (it == null) close() } }, Modifier.width(104.dp), enabled = r.ready && !busy)
            IconButton(Icons.Outlined.Close, "Close", close)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("When", style = T.section, color = C.textHi)
            Wrap { RULE_EVENTS.forEach { (id, name) -> Choice(name.removePrefix("When ").replaceFirstChar { it.uppercase() }, r.event == id) { r = r.copy(event = id) } } }
            if (r.event == "app_front" || r.event == "app_leave") RunningApps(m, r.app, send) { r = r.copy(app = it.exe, appName = it.name) }
            if (r.event == "time") {
                val (h, min) = r.time.split(":").map { it.toIntOrNull() ?: 0 }
                fun set(x: Int) { val t = (x + 1440) % 1440; r = r.copy(time = "%02d:%02d".format(java.util.Locale.US, t / 60, t % 60)) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Choice("−1 h", false) { set(h * 60 + min - 60) }
                    Choice("−5 min", false) { set(h * 60 + min - 5) }
                    Text(r.time, style = T.numM, color = C.textHi)
                    Choice("+5 min", false) { set(h * 60 + min + 5) }
                    Choice("+1 h", false) { set(h * 60 + min + 60) }
                }
                Wrap { DAYS.forEachIndexed { i, d -> Choice(d, i in r.days) { val next = if (i in r.days) r.days - i else r.days + i; if (next.isNotEmpty()) r = r.copy(days = next) } } }
            }
            Text("Then this phone", style = T.section, color = C.textHi, modifier = Modifier.padding(top = 8.dp))
            Wrap {
                Choice("Wakes up", r.wake) { r = r.copy(wake = !r.wake, saver = false) }
                Choice("Goes to power saver", r.saver) { r = r.copy(saver = !r.saver, wake = false) }
            }
            Text("Shows", style = T.label, color = C.textMid)
            Wrap { RULE_PAGES.forEach { (id, name) -> Choice(name, r.open == id) { r = r.copy(open = if (r.open == id) null else id) } } }
            Field("Says", r.text, { r = r.copy(text = it.take(120)) })
            Text("And the PC", style = T.section, color = C.textHi, modifier = Modifier.padding(top = 8.dp))
            r.steps.forEachIndexed { i, s ->
                Line(onClick = { form = i to s }) {
                    Icon(stepIcon(s), null, tint = C.textMid, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(s.label, style = T.text, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    IconButton(Icons.Outlined.Delete, "Remove step ${i + 1}") { r = r.copy(steps = r.steps.filterIndexed { n, _ -> n != i }) }
                }
            }
            if (r.steps.size < 20) Wrap { stepKinds(m).forEach { (kind, name) ->
                if (kind != "sound" || "sounds" in m.features) Choice(name, false, icon = stepIcon(Step(kind))) { form = r.steps.size to Step(kind, ms = 500) } } }
            Spacer(Modifier.height(S.gap))
        }
    }
}

@Composable
private fun Wrap(content: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
