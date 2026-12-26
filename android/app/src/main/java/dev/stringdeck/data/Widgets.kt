package dev.stringdeck.data

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import dev.stringdeck.BuildConfig
import dev.stringdeck.MainActivity
import dev.stringdeck.R
import dev.stringdeck.ui.inkOn
import dev.stringdeck.ui.keyColor
import dev.stringdeck.ui.keyIcon
import dev.stringdeck.ui.theme.C
import dev.stringdeck.ui.theme.Dock
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.Date
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

private const val TAP = "dev.stringdeck.widget.TAP"
private const val REFRESH = "dev.stringdeck.widget.REFRESH"
private const val PAGE = "dev.stringdeck.widget.PAGE"

/**
 * The widgets on the phone's home screen. They show what the PC last sent, kept here: while the app is connected it keeps them fresh,
 * and otherwise they ask the PC themselves, every half hour and when tapped, over a short connection of their own.
 */
object Widgets {
    private fun prefs(c: Context) = c.getSharedPreferences("widget", Context.MODE_PRIVATE)
    private fun ids(c: Context, of: Class<*>): IntArray = AppWidgetManager.getInstance(c)?.getAppWidgetIds(ComponentName(c, of)) ?: IntArray(0)

    /** The keys changed. They are kept without a widget too, so a new one has something to show. */
    fun keys(c: Context, launcher: String) {
        if (prefs(c).getString("keys", null) == launcher) return
        prefs(c).edit().putString("keys", launcher).apply()
        draw(c, KeysWidget::class.java)
    }

    fun stats(c: Context, stats: String) {
        prefs(c).edit().putString("stats", stats).putLong("at", System.currentTimeMillis()).apply()
        draw(c, StatsWidget::class.java)
    }

    fun name(c: Context, pc: String) = prefs(c).edit().putString("pc", pc).apply()

    /** Another PC: what the last one sent is not for it. */
    fun forget(c: Context) {
        prefs(c).edit().remove("keys").remove("stats").remove("at").remove("pc").apply()
        drawAll(c)
    }

    fun drawAll(c: Context, note: String? = null) { draw(c, KeysWidget::class.java, note); draw(c, StatsWidget::class.java, note) }

    private fun look(c: Context) {   // the deck's colours, also when only the widget woke the app
        c.getSharedPreferences("dock", Context.MODE_PRIVATE).getString("dock", null)?.let { s -> runCatching { Dock.config = parseDock(JSONObject(s)) } }
    }

    fun draw(c: Context, of: Class<*>, note: String? = null) {
        val ids = ids(c, of)
        if (ids.isEmpty()) return
        look(c)
        val m = AppWidgetManager.getInstance(c)
        ids.forEach { id ->
            runCatching {
                val o = m.getAppWidgetOptions(id)
                fun size(k: String, or: Int) = o.getInt(k).takeIf { it > 0 } ?: or
                val narrow = size(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250) to size(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 110)
                val wide = size(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 250) to size(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)
                val make: (Pair<Int, Int>) -> RemoteViews = { if (of == KeysWidget::class.java) keysView(c, id, it.first, it.second, note) else statsView(c, note) }
                m.updateAppWidget(id, if (of == StatsWidget::class.java) make(narrow) else RemoteViews(make(wide), make(narrow)))
            }
        }
    }

    private fun click(c: Context, of: Class<*>, action: String, data: String): PendingIntent = PendingIntent.getBroadcast(c, 0,
        Intent(c, of).setAction(action).setData(Uri.fromParts("deck", data, null)), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun openApp(c: Context, folder: String? = null): PendingIntent = PendingIntent.getActivity(c, 0,
        Intent(c, MainActivity::class.java).setAction(if (folder == null) Intent.ACTION_MAIN else "dev.stringdeck.FOLDER")
            .setData(folder?.let { Uri.fromParts("folder", it, null) }).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun paired(c: Context) = c.getSharedPreferences("dock", Context.MODE_PRIVATE).let { !it.getString("host", "").isNullOrBlank() && !it.getString("code", "").isNullOrBlank() }

    private fun frame(c: Context, v: RemoteViews, of: Class<*>, title: String, note: String) {
        v.setInt(R.id.back, "setColorFilter", C.bg.toArgb())
        v.setTextViewText(R.id.title, title)
        v.setTextColor(R.id.title, C.textHi.toArgb())
        v.setTextViewText(R.id.`when`, note)
        v.setTextColor(R.id.`when`, C.textMid.toArgb())
        v.setTextColor(R.id.empty, C.textMid.toArgb())
        v.setInt(R.id.refresh, "setColorFilter", C.textMid.toArgb())
        v.setOnClickPendingIntent(R.id.refresh, click(c, of, REFRESH, "now"))
    }

    private fun empty(c: Context, v: RemoteViews, main: Int, why: String?) {
        v.setViewVisibility(main, if (why == null) View.VISIBLE else View.GONE)
        v.setViewVisibility(R.id.empty, if (why == null) View.GONE else View.VISIBLE)
        if (why != null) { v.setTextViewText(R.id.empty, why); v.setOnClickPendingIntent(R.id.empty, openApp(c)) }
    }

    // ---------- keys ----------

    /** What a key is, so that a tap finds the same one after the keys were moved around on the PC. */
    private fun mark(k: LauncherItem) = k.own?.id?.takeIf { it.isNotEmpty() } ?: k.folder ?: listOf(k.kind, k.page, k.name, k.action ?: "").joinToString("\u0001")

    private fun parsed(launcher: String?): Pair<List<LauncherItem>, List<KeyPage>> = runCatching {
        val j = JSONObject(launcher ?: return@runCatching null)
        val a = j.optJSONArray("items") ?: JSONArray()
        List(a.length()) { parseLauncherItem(a.getJSONObject(it)) } to parseKeyPages(j.optJSONArray("pages")).orEmpty()
    }.getOrNull() ?: (emptyList<LauncherItem>() to emptyList())

    internal fun pageOf(c: Context, widget: Int, pages: List<KeyPage>) = prefs(c).getString("page_$widget", null)?.takeIf { p -> pages.any { it.id == p } } ?: pages.firstOrNull()?.id ?: "main"

    internal fun nextPage(c: Context, widget: Int) {
        val pages = parsed(prefs(c).getString("keys", null)).second
        if (pages.size < 2) return
        val at = pages.indexOfFirst { it.id == pageOf(c, widget, pages) }
        prefs(c).edit().putString("page_$widget", pages[(at + 1) % pages.size].id).apply()
    }

    internal fun gone(c: Context, widgets: IntArray) = prefs(c).edit().apply { widgets.forEach { remove("page_$it") } }.apply()

    private fun keysView(c: Context, widget: Int, w: Int, h: Int, note: String?): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_keys)
        val (items, pages) = parsed(prefs(c).getString("keys", null))
        val page = pageOf(c, widget, pages)
        val title = pages.firstOrNull { it.id == page }?.name?.takeIf { pages.size > 1 } ?: prefs(c).getString("pc", null) ?: "String Deck"
        frame(c, v, KeysWidget::class.java, if (pages.size > 1) "$title  ›" else title, note ?: "")
        v.setOnClickPendingIntent(R.id.title, if (pages.size > 1) click(c, KeysWidget::class.java, PAGE, "$widget") else openApp(c))
        val keys = items.filter { it.page == page && it.slider == null }
        empty(c, v, R.id.keys, if (!paired(c)) "Open String Deck and connect it to your PC first." else if (items.isEmpty()) "Open String Deck once, to get your keys."
            else if (keys.isEmpty()) "No keys on this page yet." else null)
        v.removeAllViews(R.id.keys)
        val cols = ((w - 12) / 76).coerceIn(1, 6)
        val rows = ((h - 52) / 68).coerceIn(1, 5)
        val shown = keys.take(cols * rows)
        shown.chunked(cols).forEach { line ->
            val row = RemoteViews(c.packageName, R.layout.widget_row)
            line.forEach { row.addView(R.id.row, keyView(c, it)) }
            if (shown.size > cols) repeat(cols - line.size) { row.addView(R.id.row, RemoteViews(c.packageName, R.layout.widget_gap)) }
            v.addView(R.id.keys, row)
        }
        return v
    }

    private fun keyView(c: Context, k: LauncherItem): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_key)
        val own = keyColor(k.color)
        val lit = if (k.on == true) own ?: C.accent else null
        v.setInt(R.id.key_back, "setColorFilter", (lit ?: own?.copy(alpha = 0.18f)?.compositeOver(C.surface) ?: C.tile).toArgb())
        v.setTextViewText(R.id.key_name, k.name)
        v.setTextColor(R.id.key_name, (lit?.let(::inkOn) ?: C.textHi).toArgb())
        v.setContentDescription(R.id.key, k.name + when (k.on) { true -> ", on"; false -> ", off"; null -> "" })
        val px = (32 * c.resources.displayMetrics.density).roundToInt().coerceAtMost(96)
        val pic = if (k.glyph == null) k.icon?.let { picture(c, it, px) } else null
        v.setImageViewBitmap(R.id.key_icon, pic ?: glyph(keyIcon(k), px, (lit?.let(::inkOn) ?: own ?: C.textHi).toArgb()))
        v.setOnClickPendingIntent(R.id.key, if (k.folder != null) openApp(c, k.folder) else click(c, KeysWidget::class.java, TAP, mark(k)))
        return v
    }

    /** An icon from the PC, read no larger than needed: a widget may carry only so many pixels. */
    private fun picture(c: Context, key: String, px: Int): Bitmap? {
        val path = iconFile(c, key).path
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        if (o.outWidth <= 0) return null
        val full = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = (minOf(o.outWidth, o.outHeight) / px).coerceAtLeast(1) }) ?: return null
        val scale = px.toFloat() / maxOf(full.width, full.height)
        return Bitmap.createScaledBitmap(full, (full.width * scale).roundToInt().coerceAtLeast(1), (full.height * scale).roundToInt().coerceAtLeast(1), true)
    }

    /** One of the app's own icons as a picture: widgets can't draw them. */
    internal fun glyph(icon: ImageVector, px: Int, color: Int): Bitmap {
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.scale(px / icon.viewportWidth, px / icon.viewportHeight)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
        fun draw(g: VectorGroup) {
            canvas.save()
            canvas.translate(g.translationX + g.pivotX, g.translationY + g.pivotY)
            canvas.rotate(g.rotation)
            canvas.scale(g.scaleX, g.scaleY)
            canvas.translate(-g.pivotX, -g.pivotY)
            g.forEach { n ->
                when (n) {
                    is VectorGroup -> draw(n)
                    is VectorPath -> {
                        paint.alpha = ((color ushr 24) * n.fillAlpha).roundToInt()
                        canvas.drawPath(PathParser().addPathNodes(n.pathData).toPath().apply { fillType = n.pathFillType }.asAndroidPath(), paint)
                    }
                }
            }
            canvas.restore()
        }
        draw(icon.root)
        return out
    }

    // ---------- stats ----------

    private fun statsView(c: Context, note: String?): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_stats)
        val s = prefs(c).getString("stats", null)?.let { t -> runCatching { parseStats(JSONObject(t)) }.getOrNull() }
        val at = prefs(c).getLong("at", 0)
        val time = if (at == 0L) "" else if (System.currentTimeMillis() - at > 20 * 3600_000L) android.text.format.DateUtils.getRelativeTimeSpanString(at).toString()
            else android.text.format.DateFormat.getTimeFormat(c).format(Date(at))
        frame(c, v, StatsWidget::class.java, prefs(c).getString("pc", null) ?: "String Deck", listOfNotNull(note, time.ifEmpty { null }).joinToString(" · "))
        v.setOnClickPendingIntent(R.id.title, openApp(c))
        v.setOnClickPendingIntent(R.id.stats, openApp(c))
        empty(c, v, R.id.stats, if (!paired(c)) "Open String Deck and connect it to your PC first." else if (s == null) "Nothing from the PC yet." else null)
        if (s == null) return v
        fun put(label: Int, value: Int, sub: Int, big: String, small: String, hot: Boolean) {
            v.setTextColor(label, C.textMid.toArgb())
            v.setTextViewText(value, big); v.setTextColor(value, (if (hot) C.hot else C.textHi).toArgb())
            v.setTextViewText(sub, small); v.setTextColor(sub, C.textMid.toArgb())
        }
        // The temperature is the big number; a PC that doesn't tell it shows how busy it is.
        fun part(temp: Double?, load: Double?): Pair<String, String> =
            if (temp != null) "${temp.roundToInt()}°" to (load?.let { "${it.roundToInt()}% load" } ?: "") else (load?.let { "${it.roundToInt()}%" } ?: "–") to (if (load != null) "load" else "")
        val cpu = part(s.cpuTemp, s.cpuLoad)
        put(R.id.label1, R.id.value1, R.id.sub1, cpu.first, cpu.second, (s.cpuTemp ?: 0.0) >= 90)
        val gpu = part(s.gpu?.temp, s.gpu?.load)
        put(R.id.label2, R.id.value2, R.id.sub2, gpu.first, gpu.second, (s.gpu?.temp ?: 0.0) >= 85)
        put(R.id.label3, R.id.value3, R.id.sub3, "${(100 * s.memUsed / s.memTotal).roundToInt()}%", "${gb(s.memUsed)} GB", false)
        return v
    }

    // ---------- the short connection ----------

    /** Ask the PC for the keys and stats, and press [press] when given. Null when it went well, else what to say. Takes at most about 8 seconds. */
    internal fun visit(c: Context, press: String?): String? {
        val p = c.getSharedPreferences("dock", Context.MODE_PRIVATE)
        if (!paired(c)) return "Not paired"
        val until = System.currentTimeMillis() + 8000
        val got = LinkedBlockingQueue<String>()
        val http = OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(0, TimeUnit.SECONDS).build()
        val ws = http.newWebSocket(Request.Builder().url("ws://${p.getString("host", "")}:${p.getInt("port", 8765)}").build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                webSocket.send(JSONObject().put("type", "hello").put("code", p.getString("code", "")).put("role", "widget")
                    .put("app", "stringdeck-widget/${BuildConfig.VERSION_NAME}").put("can", JSONArray(listOf("if", "folders", "sliders"))).toString())
            }
            override fun onMessage(webSocket: WebSocket, text: String) { got.put(text) }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { got.put("") }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { got.put("") }
        })
        fun next(ms: Long): JSONObject? = got.poll(minOf(ms, until - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS)?.takeIf { it.isNotEmpty() }?.let { runCatching { JSONObject(it) }.getOrNull() }
        try {
            var icons = 0
            var stats = false
            var pressed = press == null
            var answer: String? = null
            var keys: String? = null
            while (true) {
                // Once pressed, a long row of steps needn't be waited for: the PC goes on by itself.
                val j = next(if (pressed && stats && icons == 0) (if (press == null) 0L else 250L) else if (pressed && stats) 2500L else 5000L) ?: break
                when (j.optString("type")) {
                    "denied" -> return "Pair again"
                    "welcome" -> name(c, j.optString("name", "PC"))
                    "launcher" -> {
                        val first = keys == null
                        keys = j.toString()
                        if (first) {
                            val (items, pages) = parsed(keys)
                            if (press != null) {
                                val i = items.indexOfFirst { mark(it) == press }
                                if (i < 0) answer = "That key is gone"
                                else { icons++; ws.send(JSONObject().put("type", "cmd").put("id", 1).put("action", "launch").put("args", JSONObject().put("index", i)).toString()) }
                                pressed = true
                            }
                            val seen = ids(c, KeysWidget::class.java).map { pageOf(c, it, pages) }
                            items.filter { it.page in seen && it.glyph == null }.mapNotNull { it.icon }.distinct().filter { !iconFile(c, it).exists() }.take(30).forEach { k ->
                                icons++
                                ws.send(JSONObject().put("type", "cmd").put("id", 100 + icons).put("action", "get_icon").put("args", JSONObject().put("key", k)).toString())
                            }
                        }
                    }
                    "stats" -> { stats = true; prefs(c).edit().putString("stats", j.toString()).putLong("at", System.currentTimeMillis()).apply() }
                    "icon" -> if (!j.isNull("png")) runCatching { iconFile(c, j.optString("key")).writeBytes(Base64.decode(j.optString("png"), Base64.DEFAULT)) }
                    "result" -> {
                        icons--
                        if (j.optInt("id") == 1 && !j.optBoolean("ok")) answer = j.optString("message").ifBlank { "That didn't work" }
                    }
                }
            }
            keys?.let { prefs(c).edit().putString("keys", it).apply() }
            return if (keys == null) "PC not reached" else answer
        } finally {
            ws.close(1000, null)
            http.dispatcher.executorService.shutdown()
        }
    }
}

/** What both widgets do: draw at once from what is kept, then look at the PC in the background. */
abstract class DeckWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) {
        Widgets.draw(c, javaClass)
        val now = System.currentTimeMillis()
        if (now - lastLook > 20_000) { lastLook = now; visit(c, null, said = false) }   // both kinds are woken together
    }

    override fun onAppWidgetOptionsChanged(c: Context, m: AppWidgetManager, id: Int, o: Bundle) = Widgets.draw(c, javaClass)

    override fun onReceive(c: Context, i: Intent) {
        when (i.action) {
            REFRESH -> { Widgets.draw(c, javaClass, "…"); visit(c, null) }
            TAP -> i.data?.schemeSpecificPart?.let { Widgets.draw(c, javaClass, "…"); visit(c, it) }
            PAGE -> i.data?.schemeSpecificPart?.toIntOrNull()?.let { Widgets.nextPage(c, it); Widgets.draw(c, javaClass) }
            else -> super.onReceive(c, i)
        }
    }

    private fun visit(c: Context, press: String?, said: Boolean = true) {
        val hold = goAsync()
        val app = c.applicationContext
        Thread {
            val bad = runCatching { Widgets.visit(app, press) }.getOrElse { "PC not reached" }
            runCatching { Widgets.drawAll(app, bad.takeIf { said }) }
            runCatching { hold?.finish() }
        }.start()
    }

    companion object { @Volatile private var lastLook = 0L }
}

class KeysWidget : DeckWidget() {
    override fun onDeleted(c: Context, ids: IntArray) = Widgets.gone(c, ids)
}

class StatsWidget : DeckWidget()
