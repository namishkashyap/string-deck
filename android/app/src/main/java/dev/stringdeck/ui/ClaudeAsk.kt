package dev.stringdeck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.stringdeck.data.ClaudeAsk
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.T
import kotlinx.coroutines.delay

/** What Claude Code on the PC wants to do, all of it, with Allow and Deny. Closing it leaves the question to the PC. */
@Composable
fun ClaudeCard(asks: List<ClaudeAsk>, answer: (ClaudeAsk, Boolean) -> Unit, later: (ClaudeAsk) -> Unit) {
    val a = asks.firstOrNull() ?: return
    key(a.id) {
        var left by remember { mutableIntStateOf(a.left) }
        var ready by remember { mutableStateOf(false) }   // a finger already on its way to another key must not answer
        var sent by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { delay(700); ready = true }
        LaunchedEffect(Unit) { while (left > 0) { delay(1000); left-- } }
        Sheet({ later(a) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(a.title, style = T.title, color = C.textHi, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Claude Code asks" + (if (a.where.isNotEmpty()) " in ${a.where}" else "") + (if (asks.size > 1) ", ${asks.size - 1} more after this" else ""),
                        style = T.text, color = C.textMid, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("$left s", style = T.section.copy(fontFeatureSettings = "tnum"), color = if (left <= 10) C.warm else C.textMid)
                Spacer(Modifier.width(8.dp))
                Choice("On the PC", false) { later(a) }
            }
            Spacer(Modifier.height(8.dp))
            val shape = RoundedCornerShape(10.dp)
            // The box around it takes the room that is left: a long text scrolls and never pushes the buttons away.
            Box(Modifier.weight(1f).fillMaxWidth().clip(shape).background(C.bg).border(1.dp, C.line, shape)) {
                SelectionContainer {
                    Text(a.text, style = T.text.copy(fontFamily = FontFamily.Monospace), color = C.textHi, modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
            if (!a.whole) Text("This is only the start of it. Read the rest on the PC, and allow it there.", style = T.text, color = C.warm, modifier = Modifier.padding(bottom = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryButton("Allow", { sent = true; answer(a, true) }, Modifier.weight(1f), enabled = ready && a.whole && !sent)
                Choice("Deny", false, Modifier.weight(1f).height(52.dp), enabled = ready && !sent) { sent = true; answer(a, false) }
            }
        }
    }
}
