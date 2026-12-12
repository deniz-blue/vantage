package blue.deniz.vantage.core

import directory.evnt.Occurrence
import directory.evnt.OpenEvnt
import directory.evnt.PartialDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.datetime.LocalTime

private const val VILNIUS = "Europe/Vilnius"

private val now = Instant.parse("2026-11-21T10:00:00Z")

private val settings = StartReminderSettings(setOf(1.days, 1.hours, 15.minutes), LocalTime(9, 0))

private fun eventOn(vararg occurrences: Occurrence, status: OpenEvnt.Status? = null) =
    OpenEvnt(id = "urn:uuid:test", name = mapOf("en" to "Test"), status = status, occurrences = occurrences.toList())

class StartRemindersTest {
    @Test
    fun aTimedStartGetsOneReminderPerLeadStillAhead() {
        val start = PartialDate.Time(2026, 11, 22, 11, 30, VILNIUS)
        val reminders = eventOn(Occurrence(start = start)).startRemindersAfter(now, settings)
        assertEquals(
            listOf(start.startInstant - 1.hours, start.startInstant - 15.minutes),
            reminders.map { it.remindAt },
        )
    }

    @Test
    fun aDayOnlyStartIsRemindedAtTheSetTimeThatDay() {
        val reminders = eventOn(Occurrence(start = PartialDate.Day(2026, 11, 22, VILNIUS))).startRemindersAfter(now, settings)
        assertEquals(listOf(Instant.parse("2026-11-22T07:00:00Z")), reminders.map { it.remindAt })
    }

    @Test
    fun aDayOnlyStartWithoutASetTimeGetsNone() {
        val event = eventOn(Occurrence(start = PartialDate.Day(2026, 11, 22, VILNIUS)))
        assertEquals(emptyList(), event.startRemindersAfter(now, settings.copy(timeOfDayForDayOnlyStarts = null)))
    }

    @Test
    fun cancelledPostponedAndMonthOnlyStartsGetNone() {
        val cancelled = Occurrence(start = PartialDate.Time(2026, 11, 25, 18, 0, VILNIUS), status = Occurrence.Status.Cancelled)
        val monthOnly = Occurrence(start = PartialDate.Month(2026, 12, VILNIUS))
        assertEquals(emptyList(), eventOn(cancelled, monthOnly).startRemindersAfter(now, settings))
        val postponed = eventOn(Occurrence(start = PartialDate.Time(2026, 11, 25, 18, 0, VILNIUS)), status = OpenEvnt.Status.Postponed)
        assertEquals(emptyList(), postponed.startRemindersAfter(now, settings))
    }

    @Test
    fun remindersFromEveryOccurrenceComeInTimeOrder() {
        val later = Occurrence(start = PartialDate.Time(2026, 11, 28, 18, 0, VILNIUS))
        val sooner = Occurrence(start = PartialDate.Time(2026, 11, 25, 18, 0, VILNIUS))
        val reminders = eventOn(later, sooner).startRemindersAfter(now, settings)
        assertEquals(listOf(sooner, sooner, sooner, later, later, later).map { it.start }, reminders.map { it.start })
        assertEquals(reminders.sortedBy { it.remindAt }, reminders)
    }

    @Test
    fun aMissedReminderIsStillDueUntilTheEventStarts() {
        val start = PartialDate.Time(2026, 11, 21, 12, 0, VILNIUS)
        val event = eventOn(Occurrence(start = start))
        val missedFrom = start.startInstant - 2.hours
        assertEquals(listOf(start.startInstant - 1.hours), event.startRemindersDue(missedFrom, start.startInstant - 30.minutes, settings).map { it.remindAt })
        assertEquals(emptyList(), event.startRemindersDue(missedFrom, start.startInstant + 1.minutes, settings))
    }

    @Test
    fun severalMissedRemindersOfOneOccurrenceComeAsTheLatest() {
        val start = PartialDate.Time(2026, 11, 21, 12, 0, VILNIUS)
        val event = eventOn(Occurrence(start = start))
        val due = event.startRemindersDue(start.startInstant - 2.days, start.startInstant - 5.minutes, settings)
        assertEquals(listOf(start.startInstant - 15.minutes), due.map { it.remindAt })
    }

    @Test
    fun aDayOnlyReminderStaysDueUntilTheDayEnds() {
        val event = eventOn(Occurrence(start = PartialDate.Day(2026, 11, 21, VILNIUS)))
        val due = event.startRemindersDue(Instant.parse("2026-11-21T06:00:00Z"), Instant.parse("2026-11-21T20:00:00Z"), settings)
        assertEquals(listOf(Instant.parse("2026-11-21T07:00:00Z")), due.map { it.remindAt })
        assertEquals(emptyList(), event.startRemindersDue(Instant.parse("2026-11-21T06:00:00Z"), Instant.parse("2026-11-21T22:00:00Z"), settings))
    }
}
