package dev.stringdeck.data

import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Base64
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import org.json.JSONObject

/** Where one picture goes in a layout, as parts of the video's width and height. */
data class Spot(val camera: Boolean, val x: Float, val y: Float, val w: Float, val h: Float, val round: Float)

/**
 * The recorder on the PC. [state]: idle (camera off), preview, countdown, recording, paused, or none (no ffmpeg there).
 * [layouts] is view -> shape ("wide", "tall") -> what goes where: the same plan the finished videos are made from.
 */
data class StudioState(
    val state: String = "", val view: String = "camera",
    val cameras: List<String> = emptyList(), val mics: List<String> = emptyList(), val screens: List<Pair<String, String>> = emptyList(),
    val camera: String = "", val mic: String = "", val screen: String = "",
    val formats: Set<String> = setOf("wide", "tall"), val background: String = "dark", val colors: List<String> = listOf("#1B1E25", "#0C0D10"),
    val backgrounds: Map<String, String> = emptyMap(), val countdown: Int = 3, val face: Int = 50,
    val layouts: Map<String, Map<String, List<Spot>>> = emptyMap(), val problem: String? = null, val free: Long = 0, val folder: String = "",
    private val seconds: Double = 0.0, private val at: Long = 0,
) {
    val filming get() = state == "recording" || state == "paused"
    val busy get() = filming || state == "countdown"
    val on get() = busy || state == "preview"

    /** The length of the take so far. The PC says it at every change; between those this phone counts. */
    fun length(now: Long = SystemClock.elapsedRealtime()): Int = (seconds + if (state == "recording") (now - at) / 1000.0 else 0.0).toInt()

    /** Seconds until the take begins; null while the PC is still getting the camera ready. */
    fun left(now: Long = SystemClock.elapsedRealtime()): Int? =
        if (state != "countdown" || seconds <= 0) null else kotlin.math.ceil(seconds - (now - at) / 1000.0).toInt().coerceAtLeast(1)
}

/** A finished take. [files] is shape -> bytes; [progress] is 0..1 while its videos are being made. */
data class Take(val id: String, val name: String, val at: Long, val seconds: Int, val files: Map<String, Long>, val size: Long, val progress: Float?, val failed: String?)

private fun JSONObject.texts(k: String) = optJSONArray(k)?.let { a -> List(a.length()) { a.optString(it) } } ?: emptyList()
private fun JSONObject.items(k: String) = optJSONArray(k)?.let { a -> List(a.length()) { a.getJSONObject(it) } } ?: emptyList()
private fun JSONObject.word(k: String) = if (isNull(k)) "" else optString(k)
private fun <V> JSONObject.map(f: (JSONObject, String) -> V): Map<String, V> = keys().asSequence().associateWith { f(this, it) }

internal fun parseStudio(j: JSONObject, now: Long = SystemClock.elapsedRealtime()) = StudioState(
    j.optString("state"), j.optString("view"), j.texts("cameras"), j.texts("mics"), j.items("screens").map { it.optString("id") to it.optString("name") },
    j.word("camera"), j.word("mic"), j.word("screen"), j.texts("formats").toSet(), j.optString("background"), j.texts("colors"),
    j.optJSONObject("backgrounds")?.map { o, k -> o.optString(k) } ?: emptyMap(), j.optInt("countdown", 3), j.optInt("face", 50),
    j.optJSONObject("layouts")?.map { o, v ->
        o.getJSONObject(v).let { shapes ->
            shapes.map { p, s ->
                p.items(s).map { Spot(it.optString("src") == "camera", it.optDouble("x").toFloat(), it.optDouble("y").toFloat(), it.optDouble("w").toFloat(), it.optDouble("h").toFloat(), it.optDouble("r").toFloat()) }
            }
        }
    } ?: emptyMap(),
    if (j.isNull("problem")) null else j.optString("problem"), j.optLong("free"), j.optString("folder"), j.optDouble("seconds", 0.0), now,
)

internal fun parseTakes(j: JSONObject): List<Take> = j.items("items").map {
    Take(it.optString("id"), it.optString("name"), it.optLong("at"), it.optInt("seconds"), it.optJSONObject("files")?.map { o, k -> o.optLong(k) } ?: emptyMap(),
        it.optLong("size"), if (it.isNull("progress")) null else it.optDouble("progress").toFloat(), if (it.isNull("failed")) null else it.optString("failed"))
}

internal fun picture(j: JSONObject): ImageBitmap? = runCatching {
    Base64.decode(j.optString("jpg"), Base64.DEFAULT).let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.asImageBitmap()
}.getOrNull()
