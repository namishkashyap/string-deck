package dev.stringdeck.ui

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.StayCurrentLandscape
import androidx.compose.material.icons.outlined.StayCurrentPortrait
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.S
import dev.stringdeck.ui.theme.T

/** Which way the deck stands: sideways like a dock (how it starts), upright, or however the device is held. */
enum class Turn(val title: String, val hint: String, val mode: Int) {
    Side("Sideways", "Like a dock beside the PC", ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE),
    Up("Upright", "One hand, or a tall stand", ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT),
    Follow("Turn with it", "However you hold it", ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR);

    companion object {
        private fun prefs(c: Context) = c.getSharedPreferences("screen", Context.MODE_PRIVATE)
        fun load(c: Context) = entries.firstOrNull { it.name == prefs(c).getString("turn", null) } ?: Side
        fun save(a: Activity, t: Turn) { prefs(a).edit().putString("turn", t.name).apply(); a.requestedOrientation = t.mode }
    }
}

/** Too narrow for two columns: a phone or a tablet held upright, or a small window. */
@Composable
internal fun isNarrow() = LocalConfiguration.current.let { it.screenWidthDp < 600 || it.screenHeightDp > it.screenWidthDp && it.screenWidthDp < 900 }

@Composable
internal fun isUpright() = LocalConfiguration.current.let { it.screenHeightDp > it.screenWidthDp }

/** Two parts beside each other, or one above the other when the screen is narrow. Each gets the modifier that places it;
 *  with [short] the upper one is only as high as it needs to be. */
@Composable
internal fun Sides(a: Float, b: Float, modifier: Modifier = Modifier, gap: Dp = S.gap, short: Boolean = false, first: @Composable (Modifier) -> Unit, second: @Composable (Modifier) -> Unit) {
    if (isNarrow()) Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(minOf(gap, 16.dp))) {
        first((if (short) Modifier else Modifier.weight(a)).fillMaxWidth())
        second(Modifier.weight(b).fillMaxWidth())
    } else Row(modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gap)) {
        first(Modifier.weight(a).fillMaxHeight())
        second(Modifier.weight(b).fillMaxHeight())
    }
}

/** A tablet stands further away than a phone: everything is drawn a fifth larger there. */
@Composable
fun TabletSize(content: @Composable () -> Unit) {
    val d = LocalDensity.current
    val big = LocalConfiguration.current.smallestScreenWidthDp >= 600
    CompositionLocalProvider(LocalDensity provides if (big) Density(d.density * 1.2f, d.fontScale) else d, content = content)
}

@Composable
fun TurnScreen() {
    val activity = LocalContext.current as? Activity
    var turn by remember { mutableStateOf(activity?.let { Turn.load(it) } ?: Turn.Side) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(S.pad)) {
        Card(Modifier.fillMaxWidth()) {
            Heading("How the deck stands")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Turn.entries.forEach { t ->
                    ActionTile(when (t) { Turn.Side -> Icons.Outlined.StayCurrentLandscape; Turn.Up -> Icons.Outlined.StayCurrentPortrait; Turn.Follow -> Icons.Outlined.ScreenRotation },
                        "${t.title}: ${t.hint.replaceFirstChar { it.lowercase() }}", { turn = t; activity?.let { Turn.save(it, t) } }, Modifier.fillMaxWidth(), toggled = t == turn)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("Home keeps your tiles either way and packs them into the space there is.", style = T.text, color = C.textMid)
        }
    }
}
