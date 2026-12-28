package dev.stringdeck.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.MimeTypeMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream

data class AppRef(val exe: String, val name: String)
data class KeyPack(val id: String, val name: String, val keys: Int)

data class MixApp(val id: String, val name: String, val icon: String?, val level: Int, val muted: Boolean, val playing: Boolean)
data class MixDevice(val id: String, val name: String, val on: Boolean)
data class Mixer(val apps: List<MixApp>, val devices: List<MixDevice>)

/** An hour or a day of readings: 240 points for each metric, null where the PC measured nothing. */
data class Past(val span: String, val series: Map<String, List<Float?>>, val max: Map<String, Float>, val min: Map<String, Float>)

data class Alert(val id: String, val metric: String, val level: Int, val seconds: Int, val on: Boolean) {
    fun json(): JSONObject = JSONObject().put("id", id).put("metric", metric).put("level", level).put("for", seconds).put("on", on)
}

/** What an alert can watch: its name, unit, the levels that make sense, and whether it warns for going under. */
data class Metric(val name: String, val unit: String, val levels: IntRange, val under: Boolean = false)
val METRICS = linkedMapOf(
    "cpu_temp" to Metric("CPU temperature", "°", 40..110), "gpu_temp" to Metric("GPU temperature", "°", 40..110),
    "cpu_load" to Metric("CPU load", "%", 10..100), "gpu_load" to Metric("GPU load", "%", 10..100),
    "memory" to Metric("Memory", "%", 10..100), "disk" to Metric("Disk", "%", 10..100), "battery" to Metric("Battery", "%", 5..95, under = true),
    "render" to Metric("Render or export done", " min", 1..60))

data class Note(val id: Long, val app: String, val icon: String?, val title: String, val text: String, val at: Long)
data class Notes(val on: Boolean = false, val hidden: List<String> = emptyList(), val items: List<Note> = emptyList(), val problem: String? = null)

data class Rule(
    val id: String = "", val name: String = "", val on: Boolean = true, val event: String = "", val app: String = "", val appName: String = "",
    val time: String = "09:00", val days: Set<Int> = (0..6).toSet(), val steps: List<Step> = emptyList(),
    val open: String? = null, val saver: Boolean = false, val wake: Boolean = false, val text: String = "", val only: Cond? = null,
) {
    fun json(): JSONObject = JSONObject().put("id", id).put("name", name.ifBlank { summary }.take(40)).put("on", on)
        .put("when", JSONObject().put("event", event).put("app", app).put("app_name", appName).put("time", time).put("days", JSONArray(days.sorted())))
        .put("steps", JSONArray(steps.map { it.json() }))
        .put("phone", JSONObject().put("open", open ?: "").put("saver", saver).put("wake", wake).put("text", text.trim()))
        .put("only", only?.json() ?: JSONObject.NULL)

    val ready get() = event.isNotEmpty() && (event !in setOf("app_front", "app_leave") || app.isNotEmpty()) &&
        (steps.isNotEmpty() || open != null || saver || wake || text.isNotBlank())

    /** "When a call starts" */
    val summary: String get() = when (event) {
        "app_front" -> "When $appName comes to the front"
        "app_leave" -> "When you leave $appName"
        "time" -> "At $time" + when (days) { (0..6).toSet() -> " every day"; (0..4).toSet() -> " on weekdays"; setOf(5, 6) -> " at the weekend"
            else -> " on " + days.sorted().joinToString(", ") { DAYS[it] } }
        else -> RULE_EVENTS[event] ?: ""
    }

    /** What it does, in a few words. */
    val does: String get() = (steps.map { it.label } + listOfNotNull(open?.let { "show ${RULE_PAGES[it] ?: it}" }, "wake the phone".takeIf { wake },
        "phone to power saver".takeIf { saver }, "say “${text.trim()}”".takeIf { text.isNotBlank() })).joinToString(", ").replaceFirstChar { it.uppercase() } +
        (only?.let { ", only if ${it.label}" } ?: "")
}

val DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
val RULE_EVENTS = linkedMapOf(
    "call_start" to "When a call starts", "call_end" to "When a call ends", "app_front" to "When an app comes to the front",
    "app_leave" to "When you leave an app", "lock" to "When the PC locks", "unlock" to "When the PC unlocks", "time" to "At a time",
    "alert" to "When an alert goes off", "phone_joined" to "When a phone connects")
val RULE_PAGES = linkedMapOf("home" to "Home", "apps" to "Apps", "controls" to "Controls", "focus" to "Focus", "meeting" to "Call buttons",
    "stream" to "Stream", "mixer" to "Mixer", "history" to "History", "sounds" to "Sounds", "home_things" to "Smart home", "chat" to "Twitch chat", "clipboard" to "Clipboard", "screen" to "Screen")

data class Sound(val file: String, val name: String)
data class Sounds(val items: List<Sound>, val playing: Set<String>, val volume: Int)

data class PcFile(val id: String, val name: String, val size: Long, val at: Long)
/** A file on its way to this phone, or [uri] once it is here. */
data class Fetch(val got: Long, val total: Long, val uri: Uri? = null, val error: String? = null)

/** Something in the home that can be switched (Home Assistant). */
data class Thing(val id: String, val name: String, val kind: String, val on: Boolean)
/** An add-on that is switched on at the PC, with what its keys can do. */
data class AddOn(val file: String, val name: String, val actions: List<String>)
data class ChatLine(val id: String, val name: String, val color: String?, val text: String, val note: String?, val mod: Boolean)
data class Chat(val channel: String = "", val state: String = "off", val items: List<ChatLine> = emptyList())

/** Something Claude Code on the PC wants to do. [whole] is false when [text] is only its start. [left] is seconds. */
data class ClaudeAsk(val id: String, val title: String, val text: String, val whole: Boolean, val where: String, val left: Int)

/** What a rule asks this phone to do. */
data class PhoneDo(val at: Long, val rule: String, val open: String?, val saver: Boolean, val wake: Boolean, val text: String?)

/** A warning or a new notification, shown over whatever page is up. */
data class Banner(val at: Long, val title: String, val text: String, val icon: String?, val alert: Boolean, val open: String)

private fun JSONObject.str(k: String) = if (isNull(k)) null else optString(k).takeIf { it.isNotBlank() }
private fun JSONArray?.each(): List<JSONObject> = if (this == null) emptyList() else List(length()) { getJSONObject(it) }
private fun JSONArray?.texts(): List<String> = if (this == null) emptyList() else List(length()) { optString(it) }

/** The state of the deck's tools (the agent's extras.py). A PC with an older String Deck has no [features], so nothing of this shows. */
class More(context: Context) {
    private val prefs = context.getSharedPreferences("more", Context.MODE_PRIVATE)
    var features by mutableStateOf<Set<String>>(emptySet())
    var front by mutableStateOf<AppRef?>(null)
    var running by mutableStateOf<List<AppRef>?>(null)
    var packs by mutableStateOf<List<KeyPack>>(emptyList())
    var mixer by mutableStateOf<Mixer?>(null)
    var past by mutableStateOf<Past?>(null)
    var alerts by mutableStateOf<List<Alert>>(emptyList())
    var notes by mutableStateOf(Notes())
    var rules by mutableStateOf<List<Rule>>(emptyList())
    var sounds by mutableStateOf<Sounds?>(null)
    var files by mutableStateOf<List<PcFile>>(emptyList())
    var fetching by mutableStateOf<Map<String, Fetch>>(emptyMap())
    var things by mutableStateOf<List<Thing>>(emptyList())
    /** Whether the PC is connected to a smart home; null until it said so. */
    var homeSet by mutableStateOf<Boolean?>(null)
    var addOns by mutableStateOf<List<AddOn>?>(null)
    var chat by mutableStateOf(Chat())
    var levels by mutableStateOf<Map<String, Level>>(emptyMap())
    var claude by mutableStateOf<List<ClaudeAsk>>(emptyList())
    var studio by mutableStateOf(StudioState())
    var takes by mutableStateOf<List<Take>?>(null)
    var takePics by mutableStateOf<Map<String, ImageBitmap>>(emptyMap())
    /** The newest picture of the "camera" and the "screen", and how loud the microphone is (0..100). */
    var studioShots by mutableStateOf<Map<String, ImageBitmap>>(emptyMap())
    var studioLevel by mutableStateOf(0)
    /** The folder of keys that is open on the Apps page. */
    var folder by mutableStateOf<String?>(null)
    var todo by mutableStateOf<PhoneDo?>(null)
    var banner by mutableStateOf<Banner?>(null)
    /** A linked page of keys also comes up while Home is showing. */
    var fromHome by mutableStateOf(prefs.getBoolean("from_home", true))
        private set
    @Volatile var piece: ((JSONObject) -> Unit)? = null

    fun changeFromHome(on: Boolean) { fromHome = on; prefs.edit().putBoolean("from_home", on).apply() }

    fun left() { mixer = null; studio = StudioState(); takes = null; studioShots = emptyMap(); studioLevel = 0; levels = emptyMap(); claude = emptyList(); things = emptyList(); homeSet = null; addOns = null; chat = Chat(); front = null; notes = Notes(notes.on, notes.hidden) }

    /** True when the message was one of these. [icon] asks the PC for an app's icon. */
    fun handle(j: JSONObject, icon: (String) -> Unit): Boolean {
        when (j.optString("type")) {
            "front" -> front = AppRef(j.optString("exe"), j.optString("name"))
            "front_apps" -> running = j.optJSONArray("items").each().map { AppRef(it.optString("exe"), it.optString("name")) }
            "packs" -> packs = j.optJSONArray("items").each().map { KeyPack(it.optString("id"), it.optString("name"), it.optInt("keys")) }
            "mixer" -> {
                val m = Mixer(j.optJSONArray("apps").each().map { MixApp(it.optString("id"), it.optString("name"), it.str("icon"), it.optInt("level"), it.optBoolean("muted"), it.optBoolean("playing")) },
                    j.optJSONArray("devices").each().map { MixDevice(it.optString("id"), it.optString("name"), it.optBoolean("on")) })
                m.apps.mapNotNull { it.icon }.forEach(icon)
                mixer = m
            }
            "history" -> {
                val s = j.optJSONObject("series") ?: return true
                val numbers = { o: JSONObject? -> o?.keys()?.asSequence()?.filter { !o.isNull(it) }?.associateWith { k -> o.optDouble(k).toFloat() } ?: emptyMap() }
                past = Past(j.optString("span"), s.keys().asSequence().associateWith { k -> s.getJSONArray(k).let { a -> List(a.length()) { if (a.isNull(it)) null else a.optDouble(it).toFloat() } } },
                    numbers(j.optJSONObject("max")), numbers(j.optJSONObject("min")))
            }
            "alerts" -> alerts = j.optJSONArray("items").each().map { Alert(it.optString("id"), it.optString("metric"), it.optInt("level"), it.optInt("for"), it.optBoolean("on")) }
            "alert" -> banner = Banner(System.nanoTime(), j.optString("text"), j.optString("why"), null, true, "history")
            "notes" -> {
                val items = j.optJSONArray("items").each().map(::note)
                items.mapNotNull { it.icon }.distinct().forEach(icon)
                notes = Notes(j.optBoolean("on"), j.optJSONArray("hidden").texts(), items, j.str("problem"))
            }
            "note" -> note(j).let { n ->
                n.icon?.let(icon)
                if (banner?.alert != true) banner = Banner(System.nanoTime(), n.title, n.text, n.icon, false, "notes")
            }
            "rules" -> rules = j.optJSONArray("items").each().map(::rule)
            "do" -> todo = PhoneDo(System.nanoTime(), j.optString("rule"), j.str("open"), j.optBoolean("saver"), j.optBoolean("wake"), j.str("text"))
            "sounds" -> sounds = Sounds(j.optJSONArray("items").each().map { Sound(it.optString("file"), it.optString("name")) }, j.optJSONArray("playing").texts().toSet(), j.optInt("volume", 80))
            "files" -> files = j.optJSONArray("items").each().map(::file)
            "file_offer" -> {
                val new = j.optJSONArray("items").each().map(::file)
                if (new.isNotEmpty()) banner = Banner(System.nanoTime(), if (new.size == 1) new[0].name else "${new.size} files", "From your PC. Tap to save on this phone.", null, false, "files")
            }
            "home" -> {
                homeSet = j.optBoolean("set")
                things = j.optJSONArray("items").each().map { Thing(it.optString("id"), it.optString("name"), it.optString("kind"), it.optBoolean("on")) }
            }
            "plugins" -> addOns = j.optJSONArray("items").each().filter { it.optBoolean("on") }.map { AddOn(it.optString("file"), it.optString("name"), it.optJSONArray("actions").texts()) }
            "chat" -> chat = Chat(j.optString("channel"), j.optString("state"), j.optJSONArray("items").each().map(::line))
            "chat_line" -> line(j).let { l -> if (chat.items.none { it.id == l.id }) chat = chat.copy(items = (chat.items + l).takeLast(100)) }
            "levels" -> j.optJSONObject("items")?.let { o ->
                levels = o.keys().asSequence().associateWith { k -> o.getJSONObject(k).let { Level(if (it.isNull("level")) null else it.optInt("level"), it.optBoolean("on")) } }
            }
            "claude" -> claude = j.optJSONArray("asks").each().map { ClaudeAsk(it.optString("id"), it.optString("title"), it.optString("text"), it.optBoolean("whole"), it.optString("where"), it.optInt("left")) }
            "claude_note" -> if (banner?.alert != true) banner = Banner(System.nanoTime(), j.optString("title"), j.optString("text"), null, false, "")
            "studio" -> {
                val s = parseStudio(j)
                if (!s.on) { studioShots = emptyMap(); studioLevel = 0 }
                studio = s
            }
            "studio_shot" -> picture(j)?.let { if (studio.on) studioShots = studioShots + (j.optString("src") to it) }
            "studio_level" -> studioLevel = j.optInt("level")
            "studio_takes" -> takes = parseTakes(j)
            "studio_pic" -> picture(j)?.let { takePics = takePics + (j.optString("id") to it) }
            "file_piece" -> piece?.invoke(j)
            else -> return false
        }
        return true
    }

    private fun line(o: JSONObject) = ChatLine(o.optString("id"), o.optString("name"), o.str("color"), o.optString("text"), o.str("note"), o.optBoolean("mod"))
    private fun note(o: JSONObject) = Note(o.optLong("id"), o.optString("app"), o.str("icon"), o.optString("title"), o.optString("text"), o.optLong("at"))
    private fun file(o: JSONObject) = PcFile(o.optString("id"), o.optString("name"), o.optLong("size"), o.optLong("at"))
    private fun rule(o: JSONObject): Rule {
        val w = o.optJSONObject("when") ?: JSONObject()
        val p = o.optJSONObject("phone") ?: JSONObject()
        return Rule(o.optString("id"), o.optString("name"), o.optBoolean("on"), w.optString("event"), w.str("app") ?: "", w.str("app_name") ?: "",
            w.str("time") ?: "09:00", w.optJSONArray("days")?.let { a -> List(a.length()) { a.optInt(it) }.toSet() } ?: (0..6).toSet(), parseSteps(o.optJSONArray("steps")),
            p.str("open"), p.optBoolean("saver"), p.optBoolean("wake"), p.str("text") ?: "", parseCond(o.optJSONObject("only")))
    }
}

/** A new file in this phone's Downloads: write into [out], then [done], or [drop] it when something went wrong. */
class Incoming(private val context: Context, name: String) {
    private val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
    private val media = Build.VERSION.SDK_INT >= 29
    private val old: File? = if (media) null else File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), File(name).name)
    val uri: Uri = if (media) context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, File(name).name)
        put(MediaStore.Downloads.MIME_TYPE, type)
        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/String Deck")
        put(MediaStore.Downloads.IS_PENDING, 1)
    }) ?: error("This phone's Downloads can't be written to") else Uri.fromFile(old)
    val out: OutputStream = if (media) context.contentResolver.openOutputStream(uri)!! else old!!.outputStream()

    fun done() {
        out.close()
        if (media) context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
    }

    fun drop() {
        runCatching { out.close() }
        if (media) context.contentResolver.delete(uri, null, null) else old?.delete()
    }
}

internal fun pieceOf(j: JSONObject): ByteArray = Base64.decode(j.optString("data"), Base64.DEFAULT)
