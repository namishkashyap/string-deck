package dev.stringdeck.data

import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.roundToLong

/** One line of an invoice. Hours are rounded to hundredths first, so hours × rate is always the amount printed beside it. */
data class BillLine(val what: String, val hours: Double, val rate: Double) { val amount: Double get() = (hours * rate * 100).roundToLong() / 100.0 }

enum class BillBy(val label: String) { Total("One line"), Day("A line per day"), Task("A line per note") }

data class Bill(
    val number: String, val from: String, val fromInfo: String, val to: String, val lines: List<BillLine>, val currency: String,
    val taxPercent: Double = 0.0, val dueDays: Int = 14, val date: LocalDate = LocalDate.now(),
) {
    val net: Double get() = (lines.sumOf { it.amount } * 100).roundToLong() / 100.0
    val tax: Double get() = (net * taxPercent).roundToLong() / 100.0
    val total: Double get() = ((net + tax) * 100).roundToLong() / 100.0
}

private val dateText = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

/** The lines for [sessions], oldest first. Entries with different rates never share a line. */
fun billLines(sessions: List<Session>, by: BillBy, zone: ZoneId = ZoneId.systemDefault()): List<BillLine> {
    fun day(s: Session) = Instant.ofEpochMilli(s.start).atZone(zone).toLocalDate()
    val list = sessions.sortedBy { it.start }
    if (list.isEmpty()) return emptyList()
    val whole = day(list.first()).let { a -> day(list.last()).let { b -> if (a == b) dateText.format(a) else "${dateText.format(a)} – ${dateText.format(b)}" } }
    return list.groupBy { s -> when (by) { BillBy.Total -> "Work, $whole"; BillBy.Day -> dateText.format(day(s)); BillBy.Task -> s.note.ifBlank { "Work" } } to s.rate }
        .map { (k, g) -> BillLine(k.first, (g.sumOf { it.ms } / 36_000.0).roundToLong() / 100.0, k.second) }
}

/** An A4 invoice. Long ones go on over more pages. */
fun Bill.writePdf(out: OutputStream) {
    val doc = PdfDocument()
    val w = 595; val h = 842; val left = 56f; val right = w - 56f
    fun paint(size: Float, bold: Boolean = false, color: Int = 0xFF16181D.toInt(), align: Paint.Align = Paint.Align.LEFT) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size; this.color = color; textAlign = align; typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }
    val grey = 0xFF666B75.toInt()
    val body = paint(10.5f); val small = paint(9f, color = grey); val bold = paint(10.5f, true)
    val num = paint(10.5f, align = Paint.Align.RIGHT); val numSmall = paint(9f, color = grey, align = Paint.Align.RIGHT)
    val rule = Paint().apply { color = 0xFFD5D8DE.toInt(); strokeWidth = 0.75f }
    fun money(v: Double) = "$currency%,.2f".format(Locale.US, v)
    fun wrap(s: String, p: Paint, width: Float): List<String> = s.lines().flatMap { line ->
        val rows = mutableListOf(""); line.split(" ").forEach { word ->
            var rest = word
            while (p.measureText(rest) > width) { val n = p.breakText(rest, true, width, null); if (rows.last().isNotEmpty()) rows += ""; rows[rows.lastIndex] = rest.take(n); rows += ""; rest = rest.drop(n) }
            val next = if (rows.last().isEmpty()) rest else rows.last() + " " + rest
            if (p.measureText(next) <= width) rows[rows.lastIndex] = next else rows += rest
        }; rows }
    var pageNo = 0
    lateinit var page: PdfDocument.Page
    var y = 0f
    fun open() { pageNo += 1; page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, pageNo).create()); y = 64f }
    fun head() {
        page.canvas.drawText("Description", left, y, small)
        page.canvas.drawText("Hours", right - 170, y, numSmall); page.canvas.drawText("Rate", right - 90, y, numSmall); page.canvas.drawText("Amount", right, y, numSmall)
        y += 8; page.canvas.drawLine(left, y, right, y, rule); y += 18
    }
    fun room(need: Float) { if (y + need > h - 64) { doc.finishPage(page); open(); head() } }
    open()
    page.canvas.drawText("Invoice", left, y + 8, paint(26f, true))
    page.canvas.drawText(number, right, y + 8, paint(13f, true, align = Paint.Align.RIGHT))
    y += 44
    val top = y
    page.canvas.drawText("From", left, y, small); y += 15
    wrap(from, bold, 220f).forEach { page.canvas.drawText(it, left, y, bold); y += 14 }
    wrap(fromInfo.trim(), body, 220f).filter { it.isNotEmpty() }.take(10).forEach { page.canvas.drawText(it, left, y, body); y += 14 }
    var y2 = top
    page.canvas.drawText("Billed to", 330f, y2, small); y2 += 15
    wrap(to, body, 200f).take(8).forEachIndexed { i, s -> page.canvas.drawText(s, 330f, y2, if (i == 0) bold else body); y2 += 14 }
    y2 += 10
    page.canvas.drawText("Date  ${dateText.format(date)}", 330f, y2, body); y2 += 14
    page.canvas.drawText("Due  ${dateText.format(date.plusDays(dueDays.toLong()))}", 330f, y2, body)
    y = maxOf(y, y2) + 36
    head()
    lines.forEach { l ->
        val text = wrap(l.what, body, right - left - 240)
        room(text.size * 14f + 8)
        page.canvas.drawText("%.2f".format(Locale.US, l.hours), right - 170, y, num); page.canvas.drawText(money(l.rate), right - 90, y, num); page.canvas.drawText(money(l.amount), right, y, num)
        text.forEach { page.canvas.drawText(it, left, y, body); y += 14 }
        y += 6
    }
    room(80f)
    page.canvas.drawLine(left, y, right, y, rule); y += 20
    fun sum(name: String, v: String, p: Paint, q: Paint) { page.canvas.drawText(name, right - 90, y, Paint(p).apply { textAlign = Paint.Align.RIGHT }); page.canvas.drawText(v, right, y, q); y += 18 }
    if (taxPercent > 0) { sum("Subtotal", money(net), body, num); sum("Tax ${"%.2f".format(Locale.US, taxPercent).trimEnd('0').trimEnd('.')}%", money(tax), body, num) }
    sum("Total", money(total), paint(13f, true), paint(13f, true, align = Paint.Align.RIGHT))
    doc.finishPage(page)
    doc.writeTo(out)
    doc.close()
}
