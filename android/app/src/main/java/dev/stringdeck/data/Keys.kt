package dev.stringdeck.data

import org.json.JSONArray
import org.json.JSONObject

/** Something that is so on the PC or not (the agent's world.py). */
data class Cond(
    val kind: String, val not: Boolean = false, val app: String = "", val appName: String = "", val from: String = "22:00", val to: String = "07:00",
    val name: String = "", val least: Boolean = false, val value: String = "",
) {
    fun json(): JSONObject = JSONObject().put("is", kind).put("not", not).apply {
        when (kind) {
            "app" -> put("app", app).put("app_name", appName)
            "time" -> put("from", from).put("to", to)
            "var" -> put("name", name).put("how", if (least) "least" else "same").put("value", value.trim())
        }
    }

    val ready get() = kind.isNotEmpty() && (kind != "app" || app.isNotEmpty()) && (kind != "var" || name.isNotEmpty())

    /** "a call is on" */
    val label: String get() = when (kind) {
        "call" -> if (not) "no call is on" else "a call is on"
        "mic" -> if (not) "my mic is off in the call" else "my mic is on in a call"
        "app" -> "$appName ${if (not) "isn't" else "is"} in front"
        "playing" -> if (not) "nothing is playing" else "something is playing"
        "muted" -> if (not) "the PC isn't muted" else "the PC is muted"
        "locked" -> if (not) "the PC isn't locked" else "the PC is locked"
        "time" -> if (not) "it isn't between $from and $to" else "it is between $from and $to"
        "var" -> "$name ${if (not) "isn't" else "is"} ${if (least) "at least " else ""}${value.ifBlank { "empty" }}"
        else -> ""
    }
}

val COND_KINDS = linkedMapOf("call" to "A call", "mic" to "My mic in a call", "app" to "An app in front", "playing" to "Something playing",
    "muted" to "PC muted", "locked" to "PC locked", "time" to "Time of day", "var" to "A variable")

fun parseCond(o: JSONObject?): Cond? = o?.let {
    Cond(it.optString("is"), it.optBoolean("not"), it.str("app") ?: "", it.str("app_name") ?: "", it.str("from") ?: "22:00", it.str("to") ?: "07:00",
        it.str("name") ?: "", it.optString("how") == "least", it.str("value") ?: "")
}

/** A slider among the keys. what: volume | brightness | app (its program is [app]) | home (its thing is [of]). */
data class Slide(val id: String, val what: String, val app: String = "", val of: String = "", val tall: Boolean = false) {
    fun json(): JSONObject = JSONObject().put("what", what).put("app", app).put("of", of).put("tall", tall)
}
/** The kinds of things at home that have a level. */
val SLIDES_AT_HOME = setOf("light", "media_player", "fan", "cover")
/** Where a slider is: null while the PC can't tell (the app isn't running). [on] is false when muted or switched off. */
data class Level(val level: Int?, val on: Boolean)

/** One thing the PC does for a key. do: keys | text | open | wait | sound (its file is [text]) | action (the agent's keys.py has the same list). */
data class Step(
    val kind: String, val keys: List<String> = emptyList(), val text: String = "", val app: String? = null, val run: String? = null,
    val name: String = "", val ms: Int = 0, val action: String = "",
    val cond: Cond? = null, val then: List<Step> = emptyList(), val other: List<Step> = emptyList(),
) {
    fun json(): JSONObject = JSONObject().put("do", kind).apply {
        when (kind) {
            "keys" -> put("keys", JSONArray(keys))
            "text" -> put("text", text)
            "open" -> { if (app != null) put("app", app) else put("run", run ?: ""); if (name.isNotBlank()) put("name", name) }
            "wait" -> put("ms", ms)
            "action" -> put("action", action)
            "sound" -> put("file", text)
            "home" -> put("id", app).put("name", name)
            "web" -> put("url", run).put("method", if (action == "POST") "POST" else "GET").put("body", text)
            "plugin" -> put("file", app).put("action", action)
            "if" -> put("when", cond?.json()).put("then", JSONArray(then.map { it.json() })).put("else", JSONArray(other.map { it.json() }))
            "set" -> put("name", name).put("how", action).put("to", text)
        }
    }

    /** What the step does, in a few words. */
    val label: String get() = when (kind) {
        "keys" -> "Press ${comboName(keys)}"
        "text" -> "Type “${text.trim().replace("\n", " ↵ ")}”"
        "open" -> "Open ${name.ifBlank { run ?: "an app" }}"
        "wait" -> "Wait ${waitName(ms)}"
        "sound" -> "Play ${text.substringBeforeLast('.')}"
        "home" -> "Smart home: $name"
        "web" -> "Call ${run?.substringAfter("://")?.substringBefore('?')}"
        "plugin" -> action
        "if" -> "If ${cond?.label}: " + (then.firstOrNull()?.label?.replaceFirstChar { it.lowercase() } ?: "nothing") +
            (if (then.size > 1) " and ${then.size - 1} more" else "") + (if (other.isEmpty()) "" else ", otherwise " + other[0].label.replaceFirstChar { it.lowercase() } +
            (if (other.size > 1) " and ${other.size - 1} more" else ""))
        "set" -> when (action) { "flip" -> "Switch $name on or off"; "add" -> if (text.startsWith("-")) "Take ${text.drop(1)} from $name" else "Add $text to $name"
            else -> "Set $name to ${text.ifBlank { "nothing" }}" }
        else -> ACTION_NAMES[action] ?: KEY_NAMES[action] ?: action
    }
}

/** A key you made: what a tap does, and if it has them, what the next tap (on/off keys), a hold and a double tap do. [pic] is its own picture. */
data class OwnKey(
    val id: String = "", val name: String = "", val icon: String? = null, val color: String? = null,
    val steps: List<Step> = emptyList(), val offName: String = "", val off: List<Step> = emptyList(), val hold: List<Step> = emptyList(),
    val double: List<Step> = emptyList(), val pic: String? = null, val lit: Cond? = null,
) {
    fun json(): JSONObject = JSONObject().put("id", id).put("name", name.trim()).put("steps", array(steps)).apply {
        icon?.let { put("icon", it) }
        color?.let { put("color", it) }
        if (off.isNotEmpty()) put("off", JSONObject().put("name", offName.trim()).put("steps", array(off)))
        if (hold.isNotEmpty()) put("hold", JSONObject().put("steps", array(hold)))
        // Always there, so the PC knows this app has them and an empty one means "none".
        put("double", if (double.isEmpty()) JSONObject.NULL else JSONObject().put("steps", array(double)))
        put("pic", pic ?: JSONObject.NULL)
        put("lit", lit?.json() ?: JSONObject.NULL)
    }

    private fun array(s: List<Step>) = JSONArray(s.map { it.json() })
}

/** A page of keys. [app] is the program it is for (its file name): the page comes up when that app is in front. */
data class KeyPage(val id: String, val name: String, val app: String? = null, val appName: String? = null)

/** A layout file on the PC, with everything its keys can open or type, to look at before using it. */
data class KeyLayout(val file: String, val name: String, val at: Long, val keys: Int, val pages: List<String>, val opens: List<String>, val types: List<String>)

private fun JSONObject.str(k: String) = if (isNull(k)) null else optString(k).takeIf { it.isNotBlank() }
private fun JSONArray?.texts(): List<String> = if (this == null) emptyList() else List(length()) { optString(it) }

fun parseSteps(a: JSONArray?): List<Step> = if (a == null) emptyList() else List(a.length()) { i ->
    val o = a.getJSONObject(i)
    when (val kind = o.optString("do")) {
        "home" -> Step(kind, app = o.str("id"), name = o.str("name") ?: "")
        "web" -> Step(kind, run = o.str("url"), action = o.str("method") ?: "GET", text = o.str("body") ?: "")
        "if" -> Step(kind, cond = parseCond(o.optJSONObject("when")), then = parseSteps(o.optJSONArray("then")), other = parseSteps(o.optJSONArray("else")))
        "set" -> Step(kind, name = o.str("name") ?: "", action = o.str("how") ?: "to", text = o.str("to") ?: "")
        "plugin" -> Step(kind, app = o.str("file"), action = o.str("action") ?: "")
        else -> Step(kind, o.optJSONArray("keys").texts(), o.str("file") ?: if (o.isNull("text")) "" else o.optString("text"), o.str("app"), o.str("run"),
        o.str("name") ?: "", o.optInt("ms"), o.str("action") ?: "")
    }
}

fun parseLauncherItem(o: JSONObject): LauncherItem {
    val own = o.optJSONObject("own")?.let {
        OwnKey(it.optString("id"), it.optString("name"), it.str("icon"), it.str("color"), parseSteps(it.optJSONArray("steps")),
            it.optJSONObject("off")?.str("name") ?: "", parseSteps(it.optJSONObject("off")?.optJSONArray("steps")),
            parseSteps(it.optJSONObject("hold")?.optJSONArray("steps")), parseSteps(it.optJSONObject("double")?.optJSONArray("steps")), it.str("pic"), parseCond(it.optJSONObject("lit")))
    }
    return LauncherItem(o.optString("name"), o.optString("kind"), o.str("icon"), o.str("action"),
        o.str("page") ?: "main", o.str("glyph"), o.str("color"), if (own?.off?.isNotEmpty() == true || own?.lit != null) o.optBoolean("on") else null, own,
        folder = o.str("folder"), count = o.optInt("count"), title = o.str("title"),
        slider = o.optJSONObject("slider")?.let { Slide(it.optString("id"), it.optString("what"), it.str("app") ?: "", it.str("of") ?: "", it.optBoolean("tall")) })
}

/** The variables these keys use, to choose from. */
fun varsOf(items: List<LauncherItem>, rules: List<Rule>): List<String> {
    val out = sortedSetOf<String>()
    fun look(c: Cond?) { if (c?.kind == "var") out += c.name }
    fun look(s: List<Step>) { s.forEach { if (it.kind == "set") out += it.name; look(it.cond); look(it.then); look(it.other) } }
    items.forEach { i -> i.own?.let { look(it.steps); look(it.off); look(it.hold); look(it.double); look(it.lit) } }
    rules.forEach { look(it.steps); look(it.only) }
    return out.toList()
}

/** The key pages, or null from a PC whose String Deck is older than own keys. */
fun parseKeyPages(a: JSONArray?): List<KeyPage>? = a?.let { List(it.length()) { i -> it.getJSONObject(i).let { p -> KeyPage(p.optString("id"), p.optString("name"), p.str("app"), p.str("app_name")) } } }

fun parseLayouts(a: JSONArray?): List<KeyLayout> = if (a == null) emptyList() else List(a.length()) {
    val o = a.getJSONObject(it)
    KeyLayout(o.optString("file"), o.optString("name"), o.optLong("at"), o.optInt("keys"), o.optJSONArray("pages").texts(),
        o.optJSONArray("opens").texts(), o.optJSONArray("types").texts())
}

/** What an action step can do besides the shortcuts in [KEY_NAMES] (the agent's keys.ACTIONS). */
val ACTION_NAMES = linkedMapOf(
    "toggle_mute" to "Mute or unmute", "vol_up" to "Volume up", "vol_down" to "Volume down", "play_pause" to "Play or pause",
    "next" to "Next track", "prev" to "Previous track", "lock" to "Lock the PC", "screen_off" to "Screen off", "sleep" to "Sleep",
)

val MODIFIERS = listOf("ctrl", "shift", "alt", "win")

/** Keys that aren't a letter or a digit, in the order the editor shows them. */
val SPECIAL_KEYS = linkedMapOf(
    "enter" to "Enter", "esc" to "Esc", "tab" to "Tab", "space" to "Space", "delete" to "Delete", "backspace" to "Backspace",
    "left" to "←", "right" to "→", "up" to "↑", "down" to "↓", "home" to "Home", "end" to "End", "pgup" to "Page up", "pgdn" to "Page down",
    "insert" to "Insert", "prtsc" to "Print screen",
) + (1..24).associate { "f$it" to "F$it" } + (0..9).associate { "num$it" to "Num $it" } +
    mapOf("numdot" to "Num .", "numplus" to "Num +", "numminus" to "Num −", "nummultiply" to "Num ×", "numdivide" to "Num ÷")
private val SIGNS = mapOf("plus" to "+", "minus" to "−", "comma" to ",", "period" to ".", "capslock" to "Caps lock",
    "ctrl" to "Ctrl", "shift" to "Shift", "alt" to "Alt", "win" to "Win")

fun keyName(k: String) = SPECIAL_KEYS[k] ?: SIGNS[k] ?: k.uppercase()
fun comboName(keys: List<String>) = keys.joinToString(" + ") { keyName(it) }

/** The key a typed character stands for, or null when no key has it alone. */
fun keyOfChar(c: Char): String? = when (c) {
    '+' -> "plus"; '-' -> "minus"; ',' -> "comma"; '.' -> "period"; ' ' -> "space"
    in 'a'..'z', in '0'..'9', '/', ';', '\'', '[', ']', '\\', '`', '=' -> c.toString()
    in 'A'..'Z' -> c.lowercase()
    else -> null
}

fun waitName(ms: Int) = if (ms % 1000 == 0) "${ms / 1000} s" else "${ms / 1000.0} s"
