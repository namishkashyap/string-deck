@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package dev.stringdeck.ui

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.stringdeck.data.*
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.T
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val zone get() = ZoneId.systemDefault()

@Composable
private fun Chips(content: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

@Composable
private fun SheetBar(title: String, bad: Boolean = false, close: () -> Unit, end: @Composable RowScope.() -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = T.title, color = if (bad) C.hot else C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        end()
        IconButton(Icons.Outlined.Close, "Close", close)
    }
    Spacer(Modifier.height(4.dp))
}

/** A value with a smaller and a bigger step on each side. */
@Composable
private fun Stepper(label: String, value: String, steps: List<Pair<String, () -> Unit>>) {
    Column {
        Text(label, style = T.label, color = C.textMid, modifier = Modifier.padding(bottom = 4.dp))
        val half = steps.size / 2
        // Narrow: the value on top, so the steps before and after it stay in one line.
        if (isNarrow()) {
            Text(value, style = T.num, color = C.textHi, maxLines = 1, modifier = Modifier.padding(bottom = 6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { steps.forEach { (n, f) -> Choice(n, false, Modifier.weight(1f), onClick = f) } }
        } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            steps.take(half).forEach { (n, f) -> Choice(n, false, onClick = f) }
            Box(Modifier.heightIn(min = 44.dp).widthIn(min = 104.dp), contentAlignment = Alignment.Center) { Text(value, style = T.num, color = C.textHi, maxLines = 1) }
            steps.drop(half).forEach { (n, f) -> Choice(n, false, onClick = f) }
        }
    }
}

/** Add time you forgot to track, or correct an entry. */
@Composable
fun EntrySheet(f: Focus, start: Session?, close: () -> Unit) {
    val now = remember { System.currentTimeMillis() }
    val first = remember { start ?: Session(0, f.project?.id ?: "", f.project?.name ?: "No project", now - 3_600_000L, now, 3_600_000L, f.project?.rate ?: 0.0) }
    var s by remember { mutableStateOf(first) }
    val from = Instant.ofEpochMilli(s.start).atZone(zone)
    // Moving the start moves the end with it; changing the time worked keeps the pauses that were in it.
    fun at(d: LocalDate, t: LocalTime) { val x = d.atTime(t).atZone(zone).toInstant().toEpochMilli(); if (x <= now) s = s.copy(start = x, end = x + (s.end - s.start)) }
    fun move(min: Long) = from.plusMinutes(min).let { at(it.toLocalDate(), it.toLocalTime()) }
    fun worked(min: Int) { val ms = (s.ms / 60_000 + min).coerceIn(1, 24 * 60) * 60_000L; s = s.copy(ms = ms, end = s.start + maxOf(ms, (s.end - s.start) - s.ms + ms)) }
    Sheet(close) {
        SheetBar(if (start == null) "Add time" else "Change this entry", close = close) {
            if (start != null) IconButton(Icons.Outlined.Delete, "Remove this entry") { f.deleteSession(start.id); close() }
            PrimaryButton("Save", { f.saveEntry(s); close() }, Modifier.width(104.dp), enabled = s.ms >= 60_000L)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (f.projects.isNotEmpty()) Column {
                Text("Project", style = T.label, color = C.textMid, modifier = Modifier.padding(bottom = 4.dp))
                Chips { f.projects.forEach { p -> Choice(p.name, s.project == p.id) { s = s.copy(project = p.id, name = p.name, rate = p.rate) } } }
            }
            val d = from.toLocalDate()
            Stepper("Day", when (d) { LocalDate.now() -> "Today"; LocalDate.now().minusDays(1) -> "Yesterday"; else -> DateTimeFormatter.ofPattern("EEE d MMM").format(d) },
                listOf("−1 week" to { at(d.minusWeeks(1), from.toLocalTime()) }, "−1 day" to { at(d.minusDays(1), from.toLocalTime()) },
                    "+1 day" to { at(d.plusDays(1), from.toLocalTime()) }, "+1 week" to { at(d.plusWeeks(1), from.toLocalTime()) }))
            Stepper("Started", DateTimeFormatter.ofPattern("HH:mm").format(from),
                listOf("−1 h" to { move(-60) }, "−5 min" to { move(-5) }, "+5 min" to { move(5) }, "+1 h" to { move(60) }))
            Stepper("Worked", hoursText(s.ms), listOf("−1 h" to { worked(-60) }, "−5 min" to { worked(-5) }, "+5 min" to { worked(5) }, "+1 h" to { worked(60) }))
            Field("Note, for you and the invoice", s.note, { s = s.copy(note = it.take(120)) })
            if (s.apps.isNotEmpty()) Column {
                Text("Apps in front on the PC", style = T.label, color = C.textMid, modifier = Modifier.padding(bottom = 4.dp))
                s.apps.entries.sortedByDescending { it.value }.take(8).forEach { (n, ms) ->
                    Row { Text(n, style = T.text, color = C.textHi, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis); Text(hoursText(ms), style = T.text, color = C.textMid) }
                }
            }
            s.bill?.let { b ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("On invoice $b", style = T.text, color = C.textMid, modifier = Modifier.weight(1f))
                    Choice("Take it off", false) { s = s.copy(bill = null) }
                }
            }
        }
    }
}

/** Your own block lengths, breaks, the day's goal, and when to ask about time away. */
@Composable
fun PlanSheet(f: Focus, close: () -> Unit) {
    var own by remember { mutableStateOf("") }
    val n = own.toIntOrNull()?.takeIf { it in 1..600 }
    Sheet(close) {
        SheetBar("Blocks, breaks and goal", close = close) {}
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Block lengths in minutes. Tap one to take it out.", style = T.label, color = C.textMid)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { Chips { f.lengths.forEach { m -> Choice("$m min", true, icon = Icons.Outlined.Close, enabled = f.lengths.size > 1) { f.changePlan(lengths = f.lengths - m) } } } }
            }
            if (f.lengths.size < 6) Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("Another length", own, { own = it.filter(Char::isDigit).take(3) }, Modifier.width(140.dp), KeyboardType.Number)
                Choice("Add", false, icon = Icons.Outlined.Add, enabled = n != null && n !in f.lengths) { f.changePlan(lengths = f.lengths + n!!); own = "" }
            }
            Text("Break after a block", style = T.label, color = C.textMid)
            Chips { listOf(3, 5, 10, 15).forEach { m -> Choice("$m min", f.shortBreak == m) { f.changePlan(short = m) } } }
            Text("Long break", style = T.label, color = C.textMid)
            Chips { Choice("None", f.longAfter == 0) { f.changePlan(after = 0) }; listOf(2, 3, 4, 6).forEach { k -> Choice("After $k blocks", f.longAfter == k) { f.changePlan(after = k) } } }
            if (f.longAfter > 0) Chips { listOf(15, 20, 30, 45, 60).forEach { m -> Choice("$m min", f.longBreak == m) { f.changePlan(long = m) } } }
            Text("Goal for a day", style = T.label, color = C.textMid)
            Chips { Choice("None", f.goalMin == 0) { f.changePlan(goal = 0) }; listOf(2, 3, 4, 5, 6, 7, 8, 10).forEach { h -> Choice("$h h", f.goalMin == h * 60) { f.changePlan(goal = h * 60) } } }
            Text("Ask about time away from the PC", style = T.label, color = C.textMid)
            Chips { Choice("Never", f.awayMin == 0) { f.changePlan(away = 0) }; listOf(3, 5, 10, 15, 30).forEach { m -> Choice("After $m min", f.awayMin == m) { f.changePlan(away = m) } } }
            Text("When nobody touches the mouse or keyboard that long while the clock runs, the phone asks whether to take the time out. It doesn't ask about calls.", style = T.label, color = C.textMid)
        }
    }
}

private enum class Span(val label: String) { Open("Not billed yet"), Month("This month"), Before("Last month"), All("Everything") }

/** Make an invoice (PDF) from the hours of one project. */
@Composable
fun InvoiceSheet(f: Focus, make: (Bill, (String?) -> Unit) -> Unit, close: () -> Unit) {
    val names = f.sessions.filter { it.rate > 0 }.map { it.name }.distinct()
    var name by remember { mutableStateOf(f.project?.name?.takeIf { it in names } ?: names.firstOrNull()) }
    var span by remember { mutableStateOf(Span.Open) }
    var by by remember { mutableStateOf(BillBy.Total) }
    var number by remember { mutableStateOf("${LocalDate.now().year}-%03d".format(f.billNo)) }
    var from by remember { mutableStateOf(f.bizName) }
    var info by remember { mutableStateOf(f.bizInfo) }
    var to by remember(name) { mutableStateOf(name ?: "") }
    var tax by remember { mutableStateOf("") }
    var due by remember { mutableIntStateOf(14) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val month = LocalDate.now().withDayOfMonth(1)
    val list = f.sessions.filter { s ->
        val d = Instant.ofEpochMilli(s.start).atZone(zone).toLocalDate()
        s.name == name && s.rate > 0 && when (span) { Span.Open -> s.bill == null; Span.Month -> d >= month; Span.Before -> d < month && d >= month.minusMonths(1); Span.All -> true }
    }
    val bill = Bill(number.trim(), from.trim(), info, to.trim(), billLines(list, by), f.currency, tax.toDoubleOrNull() ?: 0.0, due)
    Sheet(close) {
        SheetBar(note ?: "Invoice", note != null, close) {
            PrimaryButton(if (busy) "Making it…" else "Make the PDF", {
                busy = true
                f.changeBiz(from.trim(), info)
                make(bill) { bad ->
                    busy = false
                    note = bad
                    if (bad == null) { f.bill(list.map { it.id }.toSet(), bill.number); f.nextBill(); close() }
                }
            }, Modifier.width(148.dp), enabled = !busy && list.isNotEmpty() && from.isNotBlank() && to.isNotBlank() && number.isNotBlank())
        }
        if (names.isEmpty()) { Text("Track some time on a project with an hourly rate first.", style = T.body, color = C.textMid); return@Sheet }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(f.currency + "%,.2f".format(bill.total), style = T.numL, color = C.textHi)
                    Text(if (list.isEmpty()) "No hours in that time" else "%.2f hours, %d %s".format(bill.lines.sumOf { it.hours }, list.size, if (list.size == 1) "entry" else "entries"), style = T.text, color = C.textMid)
                }
            }
            Chips { names.forEach { n -> Choice(n, n == name) { name = n } } }
            Chips { Span.entries.forEach { x -> Choice(x.label, span == x) { span = x } } }
            Chips { BillBy.entries.forEach { x -> Choice(x.label, by == x) { by = x } } }
            val again = list.mapNotNull { it.bill }.distinct()
            if (again.isNotEmpty()) Text("Some of these hours are already on invoice ${again.joinToString(", ")}.", style = T.text, color = C.warm)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Field("Your name or business", from, { from = it.take(80) }, Modifier.width(260.dp))
                Field("Client", to, { to = it.take(80) }, Modifier.width(260.dp))
                Field("Your address, tax number, how to pay", info, { info = it.take(400) }, Modifier.width(532.dp), lines = 3)
                Field("Number", number, { number = it.take(24) }, Modifier.width(140.dp))
                Field("Tax %", tax, { tax = it.filter { c -> c.isDigit() || c == '.' }.take(5) }, Modifier.width(90.dp), KeyboardType.Decimal)
            }
            Text("Due in", style = T.label, color = C.textMid)
            Chips { listOf(0 to "Now", 7 to "7 days", 14 to "14 days", 30 to "30 days").forEach { (d, n) -> Choice(n, due == d) { due = d } } }
            Text("Saved in this phone's Downloads and sent to the PC. The hours are marked as billed.", style = T.label, color = C.textMid)
        }
    }
}

/** "You were away for 14 minutes": keep them on the clock or take them off. */
@Composable
fun BoxScope.AwayCard(f: Focus) {
    val a = f.away ?: return
    Box(Modifier.align(Alignment.BottomCenter).padding(12.dp).clip(RoundedCornerShape(16.dp)).background(C.surface).border(1.dp, C.accent.copy(alpha = 0.6f), RoundedCornerShape(16.dp))) {
        Card(Modifier.widthIn(max = 560.dp), padding = 14.dp) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.widthIn(max = 260.dp)) {
                    Text("Away for ${hoursText(a.to - a.from)}", style = T.section, color = C.textHi)
                    Text("Nobody touched the PC while the clock ran.", style = T.label, color = C.textMid)
                }
                PrimaryButton("Take it out", { f.removeAway() }, Modifier.width(128.dp))
                Choice("Keep it", false) { f.away = null }
            }
        }
    }
}
