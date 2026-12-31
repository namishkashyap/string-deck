package dev.stringdeck.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.stringdeck.BuildConfig
import dev.stringdeck.ui.theme.Dock
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.math.log10
import kotlin.math.sqrt

/** The languages the PC can write down: Whisper's code, the name, and the name in the language itself. */
val VoiceLangs = listOf(Triple("en", "English", "English"), Triple("hi", "Hindi", "हिन्दी"), Triple("pa", "Punjabi", "ਪੰਜਾਬੀ"), Triple("ur", "Urdu", "اردو"),
    Triple("bn", "Bengali", "বাংলা"), Triple("gu", "Gujarati", "ગુજરાતી"), Triple("mr", "Marathi", "मराठी"), Triple("ta", "Tamil", "தமிழ்"), Triple("te", "Telugu", "తెలుగు"),
    Triple("es", "Spanish", "Español"), Triple("fr", "French", "Français"), Triple("de", "German", "Deutsch"), Triple("pt", "Portuguese", "Português"), Triple("ar", "Arabic", "العربية"))

fun langName(code: String?) = VoiceLangs.firstOrNull { it.first == code }?.second ?: "Auto"

data class Snippet(val say: String, val write: String)

/** How voice typing should write, kept on this phone. */
class VoicePrefs private constructor(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("voice", Context.MODE_PRIVATE)

    /** The languages you speak. The PC only ever chooses among these. */
    var langs by mutableStateOf(p.getString("langs", null)?.split(",")?.filter { l -> VoiceLangs.any { it.first == l } }?.takeIf { it.isNotEmpty() } ?: listOf("en", "hi", "pa")); private set
    /** One of them, picked on the keyboard; null = the PC listens which one it is. */
    var only by mutableStateOf(p.getString("only", null)?.takeIf { it in langs }); private set
    var english by mutableStateOf(p.getBoolean("english", false)); private set
    var clean by mutableStateOf(p.getBoolean("clean", true)); private set
    var auto by mutableStateOf(p.getBoolean("auto", false)); private set
    var start by mutableStateOf(p.getBoolean("start", false)); private set
    var back by mutableStateOf(p.getBoolean("back", false)); private set
    /** On the Screen page: press Enter on the PC after the words, which sends a chat message. */
    var send by mutableStateOf(p.getBoolean("send", false)); private set
    var words by mutableStateOf(list(p.getString("words", null)) { it.toString() }); private set
    var snippets by mutableStateOf(list(p.getString("snippets", null)) { (it as JSONObject).let { o -> Snippet(o.getString("say"), o.getString("write")) } }); private set

    private fun <A> list(s: String?, make: (Any) -> A): List<A> = runCatching { JSONArray(s ?: "[]").let { a -> List(a.length()) { make(a.get(it)) } } }.getOrDefault(emptyList())

    fun toggleLang(code: String) {
        val new = if (code in langs) langs - code else VoiceLangs.map { it.first }.filter { it in langs || it == code }
        if (new.isEmpty()) return
        langs = new
        if (only !in new) pick(null)
        p.edit().putString("langs", new.joinToString(",")).apply()
    }
    fun pick(code: String?) { only = code; p.edit().putString("only", code).apply() }
    /** Auto, then each language in turn: what the keyboard's language key does. */
    fun next() { if (langs.size > 1) pick((listOf<String?>(null) + langs).let { it[(it.indexOf(only) + 1) % it.size] }) }
    fun changeEnglish(on: Boolean) { english = on; p.edit().putBoolean("english", on).apply() }
    fun changeClean(on: Boolean) { clean = on; p.edit().putBoolean("clean", on).apply() }
    fun changeAuto(on: Boolean) { auto = on; p.edit().putBoolean("auto", on).apply() }
    fun changeStart(on: Boolean) { start = on; p.edit().putBoolean("start", on).apply() }
    fun changeBack(on: Boolean) { back = on; p.edit().putBoolean("back", on).apply() }
    fun changeSend(on: Boolean) { send = on; p.edit().putBoolean("send", on).apply() }
    fun changeWords(new: List<String>) { words = new.take(80); p.edit().putString("words", JSONArray(words).toString()).apply() }
    fun changeSnippets(new: List<Snippet>) {
        snippets = new.take(60)
        p.edit().putString("snippets", JSONArray(snippets.map { JSONObject().put("say", it.say).put("write", it.write) }).toString()).apply()
    }

    companion object {
        private var one: VoicePrefs? = null
        /** The same for the keyboard and the app's page, so that a change shows in both at once. */
        fun of(ctx: Context): VoicePrefs = one ?: VoicePrefs(ctx).also { one = it }
    }

    fun wish(field: String): JSONObject = JSONObject().put("type", "start").put("langs", JSONArray(only?.let { listOf(it) } ?: langs)).put("english", english).put("clean", clean)
        .put("auto", auto).put("field", field).put("words", JSONArray(words)).put("snippets", JSONArray(snippets.map { JSONObject().put("say", it.say).put("write", it.write) }))
}

enum class VoicePhase { Connecting, Loading, Ready, Listening, Writing, Problem }

/** The keyboard's line to the PC: the microphone's sound goes out, clean text comes back. Everything here happens on the main thread, but the recording. */
class VoiceLink(private val ctx: Context, private val written: (String) -> Unit) {
    var phase by mutableStateOf(VoicePhase.Connecting); private set
    var problem by mutableStateOf<String?>(null); private set
    /** What was heard so far, as it was said. */
    var heard by mutableStateOf(""); private set
    var level by mutableFloatStateOf(0f); private set
    var lang by mutableStateOf<String?>(null); private set

    private val main = Handler(Looper.getMainLooper())
    private var ws: WebSocket? = null
    private var open = false
    private var ready = false
    private var tries = 0
    @Volatile private var recording = false

    private fun fail(why: String) { stopMic(); problem = why; phase = VoicePhase.Problem }

    fun connect() {
        if (ws != null) return
        val p = ctx.getSharedPreferences("dock", Context.MODE_PRIVATE)
        p.getString("dock", null)?.let { s -> runCatching { Dock.config = parseDock(JSONObject(s)) } }    // the deck's colours, when only the keyboard woke the app
        val host = p.getString("host", "").orEmpty()
        val code = p.getString("code", "").orEmpty()
        if (host.isBlank() || code.isBlank()) return fail("Open String Deck and connect it to your PC first")
        if (phase != VoicePhase.Listening) { phase = VoicePhase.Connecting; problem = null }
        ready = false
        ws = http.newWebSocket(Request.Builder().url("ws://$host:${p.getInt("port", 8765)}").build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(JSONObject().put("type", "hello").put("role", "voice").put("code", code).put("app", "stringdeck-android/${BuildConfig.VERSION_NAME}").toString())
            }
            override fun onMessage(webSocket: WebSocket, text: String) { main.post { if (webSocket === ws) runCatching { handle(JSONObject(text)) } } }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null); main.post { if (webSocket === ws) lost() } }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { main.post { if (webSocket === ws) lost() } }
        })
    }

    private fun lost() {
        ws = null; open = false
        val busy = phase == VoicePhase.Listening || phase == VoicePhase.Writing
        if (!busy && tries++ < 1) return connect()
        fail(if (busy) "Lost the PC while you were speaking. Try again." else "Your PC isn't answering. Is it on, and on the same Wi-Fi?")
    }

    private fun handle(j: JSONObject) {
        when (j.optString("type")) {
            "voice" -> {
                open = true; tries = 0
                ready = j.optString("state") == "ready"
                if (j.optString("state") == "missing") fail(j.optString("problem").ifBlank { "Voice typing isn't set up on the PC" })
                else if (phase == VoicePhase.Connecting || phase == VoicePhase.Loading) phase = if (ready) VoicePhase.Ready else VoicePhase.Loading
            }
            "welcome" -> { ws?.close(1000, null); ws = null; fail("Update String Deck on the PC to use voice typing") }   // an older one takes this for a phone
            "denied" -> { ws = null; fail("The PC doesn't know this phone any more. Open String Deck and connect again.") }
            "heard" -> if (phase == VoicePhase.Listening || phase == VoicePhase.Writing) heard = j.optString("text")
            "stopped" -> if (phase == VoicePhase.Listening) { stopMic(); phase = VoicePhase.Writing }
            "failed" -> fail(j.optString("message").ifBlank { "That didn't work" })
            "done" -> if (phase == VoicePhase.Writing) {
                phase = VoicePhase.Ready
                lang = j.optString("lang").takeIf { it.isNotBlank() && it != "null" }
                val text = j.optString("text")
                heard = ""
                if (text.isBlank()) problem = "I didn't hear anything" else written(text)
            }
        }
    }

    val canStart get() = open && phase != VoicePhase.Listening && phase != VoicePhase.Writing

    fun again() { tries = 0; ws?.cancel(); ws = null; phase = VoicePhase.Connecting; connect() }

    @SuppressLint("MissingPermission")
    fun start(wish: JSONObject): Boolean {
        val socket = ws ?: return false
        if (!canStart) return false
        if (!micAllowed(ctx)) { fail("Allow the microphone in String Deck, More, Voice typing"); return false }
        val size = maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), RATE)
        val rec = runCatching { AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size) }.getOrNull()
        if (rec?.state != AudioRecord.STATE_INITIALIZED) { rec?.release(); fail("Another app is using the microphone"); return false }
        socket.send(wish.toString())
        heard = ""; problem = null; phase = VoicePhase.Listening
        recording = true
        val mine = Any().also { take = it }
        Thread({
            val buf = ByteArray(RATE / 10 * 2)
            runCatching {
                rec.startRecording()
                while (recording && take === mine) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n <= 0) break
                    socket.send(buf.toByteString(0, n))
                    var sum = 0.0
                    for (i in 0 until n - 1 step 2) { val v = (buf[i].toInt() and 0xff) or (buf[i + 1].toInt() shl 8); sum += v.toDouble() * v }
                    val db = 20 * log10(sqrt(sum / (n / 2)).coerceAtLeast(1.0))
                    main.post { if (recording) level = ((db - 35) / 40).toFloat().coerceIn(0f, 1f) }
                }
                rec.stop()
            }
            rec.release()
            main.post { if (take === mine) { take = null; if (asked) { asked = false; socket.send("{\"type\":\"stop\"}") } else if (phase == VoicePhase.Listening) fail("The microphone stopped") } }
        }, "voice-mic").start()
        return true
    }

    @Volatile private var take: Any? = null
    private var asked = false

    private fun stopMic() { recording = false; level = 0f }

    /** Write down what was said. The last tenth of a second still goes out first. */
    fun stop() {
        if (phase != VoicePhase.Listening) return
        asked = true
        stopMic()
        phase = VoicePhase.Writing
    }

    fun cancel() {
        if (phase != VoicePhase.Listening && phase != VoicePhase.Writing) return
        asked = false; take = null
        stopMic()
        ws?.send("{\"type\":\"cancel\"}")
        heard = ""
        phase = VoicePhase.Ready
    }

    fun close() {
        cancel()
        ws?.close(1000, null)
        ws = null; open = false; tries = 0; problem = null
        phase = VoicePhase.Connecting
    }

    companion object {
        const val RATE = 16000
        private val http by lazy { OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS).pingInterval(10, TimeUnit.SECONDS).build() }

        fun micAllowed(c: Context) = c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        /** Did the person switch the keyboard on in Android's settings? */
        fun keyboardOn(c: Context): Boolean = runCatching {
            (c.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).enabledInputMethodList.any { it.packageName == c.packageName }
        }.getOrDefault(false)
    }
}
