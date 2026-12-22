package cn.pxyb.mycontrol.widget

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class TodoWidgetProviderTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val today = LocalDate.of(2026, 12, 22)

    private fun millisOf(dateTime: LocalDateTime): Long =
        dateTime.atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `null due time renders empty text`() {
        assertEquals("", TodoWidgetProvider.formatDue(null, today, zone))
    }

    @Test
    fun `same day due time uses today prefix`() {
        val due = millisOf(LocalDateTime.of(2026, 12, 22, 20, 0))
        assertEquals("今天 20:00", TodoWidgetProvider.formatDue(due, today, zone))
    }

    @Test
    fun `next day due time uses tomorrow prefix`() {
        val due = millisOf(LocalDateTime.of(2026, 12, 23, 9, 5))
        assertEquals("明天 09:05", TodoWidgetProvider.formatDue(due, today, zone))
    }

    @Test
    fun `later due time includes month day and time`() {
        val due = millisOf(LocalDateTime.of(2026, 12, 30, 14, 30))
        assertEquals("12月30日 14:30", TodoWidgetProvider.formatDue(due, today, zone))
    }

    @Test
    fun `past due time still formats by calendar date`() {
        val due = millisOf(LocalDateTime.of(2026, 12, 21, 8, 0))
        assertEquals("12月21日 08:00", TodoWidgetProvider.formatDue(due, today, zone))
    }
}
