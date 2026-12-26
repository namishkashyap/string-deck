package dev.stringdeck

import dev.stringdeck.data.Bill
import dev.stringdeck.data.BillBy
import dev.stringdeck.data.Session
import dev.stringdeck.data.billLines
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneOffset

class InvoiceTest {
    private val min = 60_000L
    private val day = 86_400_000L
    private fun s(id: Long, start: Long, ms: Long, rate: Double = 40.0, note: String = "") = Session(id, "p", "Client", start, start + ms, ms, rate, note)
    private val list = listOf(s(1, 0, 50 * min, note = "Render"), s(2, day, 100 * min), s(3, day + 1000, 10 * min, 60.0, "Render"))

    @Test fun oneLineForEachRate() {
        val lines = billLines(list, BillBy.Total, ZoneOffset.UTC)
        assertEquals(listOf(2.5, 0.17), lines.map { it.hours })
        assertEquals(listOf(100.0, 10.2), lines.map { it.amount })
    }

    @Test fun linesPerDayAndNote() {
        assertEquals(3, billLines(list, BillBy.Day, ZoneOffset.UTC).size)
        assertEquals(3, billLines(list, BillBy.Task, ZoneOffset.UTC).size)
    }

    @Test fun taxAndTotal() {
        val b = Bill("1", "a", "", "b", billLines(list, BillBy.Total, ZoneOffset.UTC), "$", 20.0)
        assertEquals(110.2, b.net, 0.0)
        assertEquals(22.04, b.tax, 0.0)
        assertEquals(132.24, b.total, 0.0)
    }
}
