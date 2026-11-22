package blue.deniz.vantage.core

import directory.evnt.Occurrence
import directory.evnt.OpenEvnt
import directory.evnt.PartialDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

private const val VILNIUS = "Europe/Vilnius"

private fun eventOn(vararg occurrences: Occurrence, status: OpenEvnt.Status? = null) =
    OpenEvnt(id = "urn:uuid:test", name = mapOf("en" to "Test"), status = status, occurrences = occurrences.toList())

private val evening = Occurrence(start = PartialDate.Time(2026, 11, 21, 18, 0, VILNIUS), end = PartialDate.Time(2026, 11, 21, 20, 0, VILNIUS))

class OngoingEventsTest {
    @Test
    fun anOccurrenceIsOngoingFromItsStartUntilItsEnd() {
        val event = eventOn(evening)
        assertNull(event.ongoingOccurrenceAt(Instant.parse("2026-11-21T15:59:00Z")))
        assertEquals(evening, event.ongoingOccurrenceAt(Instant.parse("2026-11-21T16:00:00Z")))
        assertNull(event.ongoingOccurrenceAt(Instant.parse("2026-11-21T18:00:00Z")))
    }

    @Test
    fun aStartWithoutAnEndIsNeverOngoing() {
        val event = eventOn(Occurrence(start = PartialDate.Time(2026, 11, 21, 18, 0, VILNIUS)))
        assertNull(event.ongoingOccurrenceAt(Instant.parse("2026-11-21T16:00:00Z")))
    }

    @Test
    fun aDayOnlyOccurrenceIsOngoingAllDay() {
        val day = Occurrence(start = PartialDate.Day(2026, 11, 21, VILNIUS))
        assertEquals(day, eventOn(day).ongoingOccurrenceAt(Instant.parse("2026-11-21T21:30:00Z")))
    }

    @Test
    fun cancelledPostponedAndMonthOnlyAreNeverOngoing() {
        val now = Instant.parse("2026-11-21T17:00:00Z")
        assertNull(eventOn(evening.copy(status = Occurrence.Status.Cancelled)).ongoingOccurrenceAt(now))
        assertNull(eventOn(evening, status = OpenEvnt.Status.Postponed).ongoingOccurrenceAt(now))
        assertNull(eventOn(Occurrence(start = PartialDate.Month(2026, 11, VILNIUS))).ongoingOccurrenceAt(now))
    }

    @Test
    fun theNextChangeIsTheNextStartOrEnd() {
        val event = eventOn(evening)
        assertEquals(Instant.parse("2026-11-21T16:00:00Z"), event.nextOngoingChangeAfter(Instant.parse("2026-11-21T10:00:00Z")))
        assertEquals(Instant.parse("2026-11-21T18:00:00Z"), event.nextOngoingChangeAfter(Instant.parse("2026-11-21T16:00:00Z")))
        assertNull(event.nextOngoingChangeAfter(Instant.parse("2026-11-21T18:00:00Z")))
    }
}
