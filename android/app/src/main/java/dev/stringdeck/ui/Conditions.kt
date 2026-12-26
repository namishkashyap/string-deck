@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package dev.stringdeck.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Delete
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
import dev.stringdeck.ui.theme.T

@Composable
private fun Flow(content: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

/** A time of day, moved in steps. */
@Composable
internal fun TimeSteps(time: String, change: (String) -> Unit) {
    val (h, min) = time.split(":").map { it.toIntOrNull() ?: 0 }
    fun set(x: Int) { val t = (x + 1440) % 1440; change("%02d:%02d".format(java.util.Locale.US, t / 60, t % 60)) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Choice("−1 h", false) { set(h * 60 + min - 60) }
        Choice("−5 min", false) { set(h * 60 + min - 5) }
        Text(time, style = T.numM, color = C.textHi)
        Choice("+5 min", false) { set(h * 60 + min + 5) }
        Choice("+1 h", false) { set(h * 60 + min + 60) }
    }
}

/** Letters, digits and _ only, so {name} in a text can't be mistaken. */
private fun varName(t: String) = t.replace(' ', '_').filter { it.isLetterOrDigit() || it == '_' }.take(24)

@Composable
private fun VarName(name: String, deck: KeyDeck, change: (String) -> Unit) {
    Field("Variable, like scene or count", name, { change(varName(it)) })
    if (deck.vars.isNotEmpty()) Flow { deck.vars.forEach { v -> Choice(v, v == name) { change(v) } } }
}

/** What has to be so. */
@Composable
internal fun CondForm(c: Cond, deck: KeyDeck, change: (Cond) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Flow { COND_KINDS.forEach { (id, name) -> Choice(name, c.kind == id) { change(c.copy(kind = id)) } } }
        if (c.kind == "app") deck.tools?.let { m ->
            if (c.app.isNotEmpty() && m.running?.none { it.exe == c.app } == true) Text("Now: ${c.appName}", style = T.text, color = C.textHi)
            RunningApps(m, c.app, { a, args -> deck.ask(a, args) {} }) { change(c.copy(app = it.exe, appName = it.name)) }
        }
        if (c.kind == "time") {
            Text("From", style = T.label, color = C.textMid)
            TimeSteps(c.from) { change(c.copy(from = it)) }
            Text("Until", style = T.label, color = C.textMid)
            TimeSteps(c.to) { change(c.copy(to = it)) }
        }
        if (c.kind == "var") {
            VarName(c.name, deck) { change(c.copy(name = it)) }
            Flow {
                Choice("Is exactly", !c.least) { change(c.copy(least = false)) }
                Choice("Is at least", c.least) { change(c.copy(least = true)) }
            }
            Field("Value", c.value, { change(c.copy(value = it.take(200))) })
        }
        if (c.kind.isNotEmpty()) Flow {
            Choice("When this is so", !c.not) { change(c.copy(not = false)) }
            Choice("When it is not so", c.not) { change(c.copy(not = true)) }
        }
    }
}

/** A sheet to choose one condition, or none. */
@Composable
internal fun CondSheet(title: String, start: Cond?, deck: KeyDeck, back: () -> Unit, done: (Cond?) -> Unit) {
    var c by remember { mutableStateOf(start ?: Cond("")) }
    Sheet(back) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(Icons.AutoMirrored.Outlined.ArrowBack, "Back", back)
            Text(if (c.ready) c.label.replaceFirstChar { it.uppercase() } else title, style = T.title, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (start != null) Choice("Always", false) { done(null) }
            PrimaryButton("OK", { done(c) }, Modifier.width(96.dp), enabled = c.ready)
        }
        Spacer(Modifier.height(8.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { CondForm(c, deck) { c = it } }
    }
}

@Composable
internal fun ColumnScope.SetVarForm(s: Step, deck: KeyDeck, change: (Step) -> Unit) {
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        VarName(s.name, deck) { change(s.copy(name = it)) }
        Flow {
            Choice("Set it to", s.action == "to") { change(s.copy(action = "to")) }
            Choice("Add to it", s.action == "add") { change(s.copy(action = "add", text = if (s.text.toDoubleOrNull() == null) "1" else s.text)) }
            Choice("Switch on and off", s.action == "flip") { change(s.copy(action = "flip", text = "")) }
        }
        if (s.action != "flip") Field(if (s.action == "add") "How much, −1 counts down" else "Value", s.text, { change(s.copy(text = it.replace('−', '-').take(200))) })
        Text("The PC remembers it. Write {${s.name.ifEmpty { "name" }}} in a key's name, a text or a web address to use its value.", style = T.label, color = C.textMid)
    }
}

/** If something is so, do these steps, otherwise those. [deep] counts the ifs around this one. */
@Composable
internal fun ColumnScope.IfForm(
    s: Step, deck: KeyDeck, installed: List<InstalledApp>?, icons: Map<String, ImageBitmap>, requestIcon: (String) -> Unit, loadInstalled: () -> Unit,
    deep: Int, scroll: androidx.compose.foundation.ScrollState, inner: (Pair<Boolean, Int>, Step) -> Unit, change: (Step) -> Unit,
) {
    Column(Modifier.weight(1f).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CondForm(s.cond ?: Cond(""), deck) { change(s.copy(cond = it)) }
        listOf(true to "Then", false to "Otherwise").forEach { (yes, title) ->
            val list = if (yes) s.then else s.other
            Text(title, style = T.section, color = C.textHi, modifier = Modifier.padding(top = 8.dp))
            list.forEachIndexed { i, x ->
                Line(onClick = { inner(yes to i, x) }) {
                    Icon(stepIcon(x), null, tint = C.textMid, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(x.label, style = T.text, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    IconButton(Icons.Outlined.Delete, "Remove step ${i + 1}") {
                        val left = list.filterIndexed { n, _ -> n != i }
                        change(if (yes) s.copy(then = left) else s.copy(other = left))
                    }
                }
            }
            if (list.size < 20) Flow {
                stepKinds(deck.tools).filter { deep < 2 || it.first != "if" }.forEach { (kind, name) ->
                    Choice(name, false, icon = stepIcon(Step(kind))) { inner(yes to list.size, newStep(kind)) }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
