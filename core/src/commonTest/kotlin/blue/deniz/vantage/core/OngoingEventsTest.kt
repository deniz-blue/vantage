package blue.deniz.vantage.core

import directory.evnt.Occurrence
import directory.evnt.OpenEvnt
import directory.evnt.PartialDate
import kotlinx.datetime.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

private const val VILNIUS = "Europe/Vilnius"

private fun eventOn(vararg occurrences: Occurrence, status: OpenEvnt.Status? = null) =
    OpenEvnt(id = "urn:uuid:test", name = mapOf("en" to "Test"), status = status, occurrences = occurrences.toList())

private val halfPastTen = LocalTime(10, 30)

private val evening = Occurrence(start = PartialDate.Time(2026, 11, 21, 18, 0, VILNIUS), end = PartialDate.Time(2026, 11, 21, 20, 0, VILNIUS))

class OngoingEventsTest {
    @Test
    fun aDayStartEndingBeforeTheSetTimeIsOngoingFromTheStartOfTheDay() {
        val event = eventOn(Occurrence(start = PartialDate.Day(2026, 11, 21, VILNIUS), end = PartialDate.Time(2026, 11, 21, 8, 0, VILNIUS)))
        val range = event.occurrences!!.single().ongoingRange(LocalTime(9, 0))!!
        assertTrue(range.start < range.end)
        assertEquals(event.occurrences!!.single(), event.ongoingOccurrenceAt(Instant.parse("2026-11-21T05:00:00Z"), LocalTime(9, 0)))
    }

    @Test
    fun anOccurrenceIsOngoingFromItsStartUntilItsEnd() {
        val event = eventOn(evening)
        assertNull(event.ongoingOccurrenceAt(Instant.parse("2026-11-21T15:59:00Z"), halfPastTen))
        assertEquals(evening, event.ongoingOccurrenceAt(Instant.parse("2026-11-21T16:00:00Z"), halfPastTen))
        assertNull(event.ongoingOccurrenceAt(Instant.parse("2026-11-21T18:00:00Z"), halfPastTen))
    }

    @Test
    fun aTimedStartWithoutAnEndIsOngoingFromItsStartForTheLimit() {
        val openEnded = Occurrence(start = PartialDate.Time(2026, 11, 21, 18, 0, VILNIUS))
        val event = eventOn(openEnded)
        assertNull(event.ongoingOccurrenceAt(Instant.parse("2026-11-21T15:59:00Z"), halfPastTen))
        assertEquals(openEnded, event.ongoingOccurrenceAt(Instant.parse("2026-11-21T16:00:00Z"), halfPastTen))
        assertEquals(openEnded, event.ongoingOccurrenceAt(Instant.parse("2026-11-22T03:59:00Z"), halfPastTen))
        assertNull(event.ongoingOccurrenceAt(Instant.parse("2026-11-22T04:00:00Z"), halfPastTen))
    }

    @Test
    fun atAGlanceKeepsAStartedEventWithoutAnEndAndLeavesOutCalledOffOnes() {
        val started = ResolvedEvent(id = "open-ended", data = eventOn(Occurrence(start = PartialDate.Time(2026, 11, 21, 18, 0, VILNIUS))))
        val cancelled = ResolvedEvent(id = "cancelled", data = eventOn(evening, status = OpenEvnt.Status.Cancelled))
        val postponed = ResolvedEvent(id = "postponed", data = eventOn(evening, status = OpenEvnt.Status.Postponed))
        val later = ResolvedEvent(id = "later", data = eventOn(Occurrence(start = PartialDate.Time(2026, 11, 21, 21, 0, VILNIUS))))

        val glance = ongoingAndUpcoming(listOf(cancelled, started, postponed, later), Instant.parse("2026-11-21T16:05:00Z"), halfPastTen, upcomingShown = 2)

        assertEquals(listOf("open-ended"), glance.ongoing.map { it.id })
        assertEquals(listOf("later"), glance.upcoming.map { it.id })
    }

    @Test
    fun onlyATimedStartWithoutAnEndIsOpenEnded() {
        assertTrue(Occurrence(start = PartialDate.Time(2026, 11, 21, 18, 0, VILNIUS)).isOpenEnded)
        assertFalse(evening.isOpenEnded)
        assertFalse(Occurrence(start = PartialDate.Day(2026, 11, 21, VILNIUS)).isOpenEnded)
    }

    @Test
    fun anEndedOccurrenceIsSkipped() {
        val openEnded = Occurrence(start = PartialDate.Time(2026, 11, 21, 18, 0, VILNIUS))
        val later = Occurrence(start = PartialDate.Time(2026, 11, 21, 19, 0, VILNIUS))
        val event = eventOn(openEnded, later)
        val now = Instant.parse("2026-11-21T17:30:00Z")
        assertEquals(openEnded, event.ongoingOccurrenceAt(now, halfPastTen))
        assertEquals(later, event.ongoingOccurrenceAt(now, halfPastTen) { it == openEnded })
        assertNull(event.ongoingOccurrenceAt(now, halfPastTen) { true })
    }

    @Test
    fun aDayOnlyOccurrenceIsOngoingFromTheSetTimeUntilItsDayEnds() {
        val day = Occurrence(start = PartialDate.Day(2026, 11, 21, VILNIUS))
        val event = eventOn(day)
        assertNull(event.ongoingOccurrenceAt(Instant.parse("2026-11-20T22:00:00Z"), halfPastTen))
        assertNull(event.ongoingOccurrenceAt(Instant.parse("2026-11-21T08:29:00Z"), halfPastTen))
        assertEquals(day, event.ongoingOccurrenceAt(Instant.parse("2026-11-21T08:30:00Z"), halfPastTen))
        assertEquals(day, event.ongoingOccurrenceAt(Instant.parse("2026-11-21T21:59:00Z"), halfPastTen))
        assertNull(event.ongoingOccurrenceAt(Instant.parse("2026-11-21T22:00:00Z"), halfPastTen))
    }

    @Test
    fun aDayOnlyOccurrenceOverSeveralDaysStaysOngoingThroughTheLaterNights() {
        val days = Occurrence(start = PartialDate.Day(2026, 11, 21, VILNIUS), end = PartialDate.Day(2026, 11, 22, VILNIUS))
        assertEquals(days, eventOn(days).ongoingOccurrenceAt(Instant.parse("2026-11-21T22:00:00Z"), halfPastTen))
    }

    @Test
    fun theNextChangeOfADayOnlyOccurrenceIsTheSetTimeThenTheEndOfItsDay() {
        val event = eventOn(Occurrence(start = PartialDate.Day(2026, 11, 21, VILNIUS)))
        assertEquals(Instant.parse("2026-11-21T08:30:00Z"), event.nextOngoingChangeAfter(Instant.parse("2026-11-20T22:00:00Z"), halfPastTen))
        assertEquals(Instant.parse("2026-11-21T22:00:00Z"), event.nextOngoingChangeAfter(Instant.parse("2026-11-21T08:30:00Z"), halfPastTen))
    }

    @Test
    fun cancelledPostponedAndMonthOnlyAreNeverOngoing() {
        val now = Instant.parse("2026-11-21T17:00:00Z")
        assertNull(eventOn(evening.copy(status = Occurrence.Status.Cancelled)).ongoingOccurrenceAt(now, halfPastTen))
        assertNull(eventOn(evening, status = OpenEvnt.Status.Postponed).ongoingOccurrenceAt(now, halfPastTen))
        assertNull(eventOn(Occurrence(start = PartialDate.Month(2026, 11, VILNIUS))).ongoingOccurrenceAt(now, halfPastTen))
    }

    @Test
    fun theNextChangeIsTheNextStartOrEnd() {
        val event = eventOn(evening)
        assertEquals(Instant.parse("2026-11-21T16:00:00Z"), event.nextOngoingChangeAfter(Instant.parse("2026-11-21T10:00:00Z"), halfPastTen))
        assertEquals(Instant.parse("2026-11-21T18:00:00Z"), event.nextOngoingChangeAfter(Instant.parse("2026-11-21T16:00:00Z"), halfPastTen))
        assertNull(event.nextOngoingChangeAfter(Instant.parse("2026-11-21T18:00:00Z"), halfPastTen))
    }

    @Test
    fun theNextChangeOfAnOpenEndedOccurrenceIsItsStartThenTheLimit() {
        val event = eventOn(Occurrence(start = PartialDate.Time(2026, 11, 21, 18, 0, VILNIUS)))
        assertEquals(Instant.parse("2026-11-21T16:00:00Z"), event.nextOngoingChangeAfter(Instant.parse("2026-11-21T10:00:00Z"), halfPastTen))
        assertEquals(Instant.parse("2026-11-22T04:00:00Z"), event.nextOngoingChangeAfter(Instant.parse("2026-11-21T16:00:00Z"), halfPastTen))
    }
}

class EndedOngoingEventsTest {
    private class Backing(var value: String? = null) {
        fun ended() = EndedOngoingEvents({ value }, { value = it })
    }

    @Test
    fun anEndedKeyStaysEndedForANewInstanceOverTheSameStorage() {
        val backing = Backing()
        backing.ended().end("urn:uuid:one Time(2026-11-21 18:00)")
        val afterRestart = backing.ended()
        assertTrue(afterRestart.isEnded("urn:uuid:one Time(2026-11-21 18:00)"))
        assertFalse(afterRestart.isEnded("urn:uuid:two Time(2026-11-21 18:00)"))
    }

    @Test
    fun endingTwoKeysKeepsBoth() {
        val backing = Backing()
        backing.ended().end("a")
        backing.ended().end("b")
        backing.ended().end("a")
        val ended = backing.ended()
        assertTrue(ended.isEnded("a"))
        assertTrue(ended.isEnded("b"))
    }

    @Test
    fun retainOnlyForgetsKeysThatAreNoLongerActive() {
        val backing = Backing()
        backing.ended().apply { end("a"); end("b") }
        backing.ended().retainOnly(setOf("b", "c"))
        val ended = backing.ended()
        assertFalse(ended.isEnded("a"))
        assertTrue(ended.isEnded("b"))
        backing.ended().retainOnly(emptySet())
        assertNull(backing.value)
    }
}
