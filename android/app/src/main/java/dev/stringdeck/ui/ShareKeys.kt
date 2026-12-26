package dev.stringdeck.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Text
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.journeyapps.barcodescanner.BarcodeCallback
import com.journeyapps.barcodescanner.BarcodeView
import com.journeyapps.barcodescanner.DefaultDecoderFactory
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.T
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

private fun JSONObject.texts(k: String) = optJSONArray(k)?.let { a -> List(a.length()) { a.optString(it) } } ?: emptyList()

/** One pixel per square, white edge included; drawn big without smoothing. */
internal fun qrCode(text: String): ImageBitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L, EncodeHintType.MARGIN to 4))
    val px = IntArray(m.width * m.height) { if (m.get(it % m.width, it / m.width)) 0xFF000000.toInt() else -1 }
    return Bitmap.createBitmap(px, m.width, m.height, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** Collects the codes of one set of keys, in any order. A code of another set starts over. */
internal class CodeSet {
    val got = mutableStateMapOf<Int, String>()
    var total by mutableIntStateOf(0); private set
    private var sum = ""
    val done get() = total > 0 && got.size == total

    /** True when [text] is a code that wasn't scanned yet. */
    fun add(text: String): Boolean {
        val m = Regex("SD1/(\\d{1,2})/(\\d{1,2})/([0-9A-F]{8})/.+").matchEntire(text) ?: return false
        val (n, of, crc) = m.destructured
        if (n.toInt() !in 1..of.toInt()) return false
        if (crc != sum || of.toInt() != total) { got.clear(); sum = crc; total = of.toInt() }
        return got.put(n.toInt(), text) == null
    }

    fun clear() { got.clear(); total = 0; sum = "" }
}

/** Shows keys as QR codes for another phone's String Deck. [what] is the page ("page") or the one key ("index"). */
@Composable
fun ShareSheet(deck: KeyDeck, what: Map<String, Any>, close: () -> Unit) {
    var share by remember { mutableStateOf<JSONObject?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { deck.fetch("share_make", what, "share") { got, bad -> share = got; error = bad } }
    val s = share
    val codes = remember(s) { s?.texts("parts")?.map(::qrCode) ?: emptyList() }
    var at by remember { mutableIntStateOf(0) }
    var stay by remember { mutableStateOf(false) }
    LaunchedEffect(codes, stay) { if (codes.size > 1 && !stay) while (true) { delay(1600); at = (at + 1) % codes.size } }
    Sheet(close) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(error ?: s?.optString("name") ?: "Making the code…", style = T.title, color = if (error != null) C.hot else C.textHi,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            IconButton(Icons.Outlined.Close, "Close", close)
        }
        if (s == null || codes.isEmpty()) return@Sheet
        Sides(0.5f, 0.5f, Modifier.weight(1f), 20.dp, false, { place ->
            BoxWithConstraints(place, contentAlignment = Alignment.Center) {
                Image(codes[at % codes.size], "QR code ${at + 1} of ${codes.size}", Modifier.size(minOf(maxWidth, maxHeight)).clip(RoundedCornerShape(12.dp)).background(Color.White),
                    filterQuality = FilterQuality.None)
            }
        }, { place ->
            Column(place.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("On the other phone, open String Deck and go to Apps, Add key, Scan keys.", style = T.body, color = C.textHi)
                if (codes.size > 1) {
                    Text("Code ${at + 1} of ${codes.size}. They change by themselves; keep the other phone pointed here until it has them all.", style = T.text, color = C.textMid)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Choice(if (stay) "Play" else "Hold still", stay) { stay = !stay }
                        Choice("Next code", false) { stay = true; at = (at + 1) % codes.size }
                    }
                }
                val keys = s.texts("keys")
                Text(if (keys.size == 1) "One key: ${keys[0]}" else "${keys.size} keys", style = T.section, color = C.textHi)
                if (s.optInt("pictures") > 0) Text("Your own pictures don't fit in a code. Those keys get their plain icon.", style = T.text, color = C.textMid)
                if (s.texts("opens").isNotEmpty() || s.texts("types").isNotEmpty())
                    Text("Whoever scans it can read all of this, so check it for private links or text.", style = T.text, color = C.textMid)
                Contents("Opens", s.texts("opens"))
                Contents("Types", s.texts("types"))
            }
        })
    }
}

/** Scans the codes another phone shows, tells what the keys do, and adds them when you say so. */
@Composable
fun ScanSheet(deck: KeyDeck, page: String, close: () -> Unit) {
    val ctx = LocalContext.current
    var allowed by remember { mutableStateOf(ctx.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var asked by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it; asked = true }
    LaunchedEffect(Unit) { if (!allowed) ask.launch(Manifest.permission.CAMERA) }
    val codes = remember { CodeSet() }
    var error by remember { mutableStateOf<String?>(null) }
    var found by remember { mutableStateOf<JSONObject?>(null) }
    var adding by remember { mutableStateOf(false) }
    fun parts() = JSONArray(codes.got.toSortedMap().values.toList())
    LaunchedEffect(codes.done) {
        if (codes.done) deck.fetch("share_open", mapOf("parts" to parts()), "shared") { got, bad -> found = got; error = bad; if (got == null) codes.clear() }
    }
    val f = found
    Sheet(close) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(error ?: f?.optString("name") ?: "Scan keys", style = T.title, color = if (error != null) C.hot else C.textHi, maxLines = 2,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (f != null) PrimaryButton(if (adding) "Adding…" else "Add", {
                adding = true
                deck.ask("share_add", mapOf("parts" to parts(), "page" to page)) { bad -> adding = false; error = bad; if (bad == null) close() }
            }, Modifier.width(112.dp), enabled = !adding)
            IconButton(Icons.Outlined.Close, "Close", close)
        }
        Spacer(Modifier.height(8.dp))
        if (f != null) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val keys = f.texts("keys")
                Text(if (keys.size == 1) "One key, added to this page." else "${keys.size} keys, added as a new page. Your own keys stay as they are.", style = T.text, color = C.textHi)
                Text(keys.joinToString(", "), style = T.text, color = C.textMid)
                if (f.texts("opens").isEmpty() && f.texts("types").isEmpty()) Text("They only press shortcuts.", style = T.text, color = C.textMid)
                else Text("Read what they can do. They only do it when you press them.", style = T.text, color = C.textMid)
                Contents("Opens", f.texts("opens"))
                Contents("Types", f.texts("types"))
            }
            return@Sheet
        }
        if (!allowed) {
            Text("The camera is only used here, to read the code. Nothing is recorded or sent.", style = T.text, color = C.textMid)
            Spacer(Modifier.height(12.dp))
            ActionTile(Icons.Outlined.QrCodeScanner, "Allow the camera", {
                if (asked && (ctx as? android.app.Activity)?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == false)
                    ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${ctx.packageName}")))
                else ask.launch(Manifest.permission.CAMERA)
            })
            // Back from Android's settings with the permission on.
            val owner = LocalLifecycleOwner.current
            DisposableEffect(owner) {
                val look = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) allowed = ctx.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED }
                owner.lifecycle.addObserver(look)
                onDispose { owner.lifecycle.removeObserver(look) }
            }
            return@Sheet
        }
        Camera(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(12.dp))) { if (!codes.done && codes.add(it)) error = null }
        Spacer(Modifier.height(8.dp))
        Text(when {
            codes.done -> "Got it. Reading the keys…"
            codes.total > 1 -> "${codes.got.size} of ${codes.total} codes. Keep pointing at the other phone."
            else -> "Point at the code on the other phone. There: Apps, Add key, Arrange, then Share this page."
        }, style = T.text, color = C.textMid)
    }
}

@Composable
private fun Camera(modifier: Modifier, seen: (String) -> Unit) {
    val now = rememberUpdatedState(seen)
    val owner = LocalLifecycleOwner.current
    val ctx = LocalContext.current
    val view = remember {
        BarcodeView(ctx).apply {
            decoderFactory = DefaultDecoderFactory(listOf(BarcodeFormat.QR_CODE))
            decodeContinuous(BarcodeCallback { r -> r.text?.let { now.value(it) } })
        }
    }
    DisposableEffect(owner) {
        val watch = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) view.resume() else if (e == Lifecycle.Event.ON_PAUSE) view.pause() }
        owner.lifecycle.addObserver(watch) // also tells it the state it is in now
        onDispose { owner.lifecycle.removeObserver(watch); view.pause() }
    }
    AndroidView({ view }, modifier)
}

/** The PC offered its cable. Nothing changes until the person says yes here. */
@Composable
fun UsbDialog(pc: dev.stringdeck.data.SavedPc?, use: (dev.stringdeck.data.SavedPc) -> Unit, close: () -> Unit) {
    if (pc == null) return
    androidx.activity.compose.BackHandler { close() }
    Scrim(close) {
        Card(Modifier.widthIn(max = 460.dp), padding = 24.dp) {
            Text("Use the USB cable?", style = T.title, color = C.textHi)
            Spacer(Modifier.height(8.dp))
            Text("${pc.name} wants to connect over the cable. It is faster than Wi-Fi and works without it. Say yes only if you just switched it on there.",
                style = T.text, color = C.textMid)
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionTile(Icons.Outlined.Close, "Not now", close, Modifier.weight(1f))
                PrimaryButton("Use the cable", { use(pc) }, Modifier.weight(1f))
            }
        }
    }
}
