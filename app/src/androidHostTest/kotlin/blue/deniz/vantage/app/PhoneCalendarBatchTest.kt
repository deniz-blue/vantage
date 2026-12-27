package blue.deniz.vantage.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

class PhoneCalendarBatchTest {
    @Test
    fun batchesStayUnderTheLimitAndKeepTheirOrder() {
        assertEquals(listOf(listOf(3, 3), listOf(3), listOf(9), listOf(1, 1)), listOf(3, 3, 3, 9, 1, 1).chunkedBySize(6) { it })
        assertEquals(emptyList(), emptyList<Int>().chunkedBySize(6) { it })
    }

    @Test
    fun aLongTimetableIsSentInSeveralTransactions() {
        val entries = List(1000) { number ->
            PhoneCalendarEntry("$number", "Lecture", Instant.DISTANT_PAST, Instant.DISTANT_PAST, false, "Europe/Vilnius", "Room 1", "a".repeat(2000), false)
        }

        val batches = entries.chunkedBySize(400_000) { it.transactionBytes }

        assertEquals(entries, batches.flatten())
        assertTrue(batches.all { batch -> batch.sumOf { it.transactionBytes } <= 400_000 })
    }
}
