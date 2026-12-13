package cn.pxyb.mycontrol.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashBreadcrumbBufferTest {
    @Test
    fun keepsOnlyLatestCapacityEntriesInOrder() {
        val buffer = CrashBreadcrumbBuffer(capacity = 3)
        buffer.record("route", "overview", timestampMillis = 100L)
        buffer.record("route", "campus", timestampMillis = 200L)
        buffer.record("action", "refresh", timestampMillis = 300L)
        buffer.record("route", "expenses", timestampMillis = 400L)

        assertEquals(
            listOf(
                "200|route|campus",
                "300|action|refresh",
                "400|route|expenses",
            ),
            buffer.snapshot(),
        )
    }

    @Test
    fun stripsQueryParametersFragmentsAndTruncatesLongEntries() {
        val buffer = CrashBreadcrumbBuffer(capacity = 5, maxEntryChars = 24)
        buffer.record("route", "web?token=super-secret#frag", timestampMillis = 1L)
        buffer.record("route", "   ", timestampMillis = 2L)
        buffer.record("action", "a".repeat(60), timestampMillis = 3L)

        val entries = buffer.snapshot()
        assertEquals(2, entries.size)
        assertEquals("1|route|web", entries[0])
        assertTrue(entries[1].startsWith("3|action|"))
        assertEquals(24, entries[1].substringAfter("3|action|").length)
    }
}
