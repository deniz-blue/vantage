package blue.deniz.vantage.core

import directory.evnt.PartialDate
import kotlinx.datetime.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

private const val VILNIUS = "Europe/Vilnius"

private val now = Instant.parse("2026-11-21T10:00:00Z")

private val settings = StartReminderSettings(setOf(1.days, 1.hours, 15.minutes), LocalTime(9, 0))

private val noReminders = StartReminderSettings(emptySet(), null)

private fun markerAt(at: PartialDate) = CalendarMarker("upload", "Upload cut-off", at)

class MarkerStartRemindersTest {
    @Test
    fun aTimedMarkerGetsOneReminderPerLeadStillAhead() {
        val at = PartialDate.Time(2026, 11, 22, 11, 30, VILNIUS)
        val reminders = markerAt(at).startRemindersAfter(now, settings)
        assertEquals(listOf(at.startInstant - 1.hours, at.startInstant - 15.minutes), reminders.map { it.remindAt })
        assertEquals(listOf(at, at), reminders.map { it.start })
    }

    @Test
    fun aMarkerReminderIsDueOnceItsTimeHasCome() {
        val at = PartialDate.Time(2026, 11, 21, 12, 0, VILNIUS)
        val marker = markerAt(at)
        val after = at.startInstant - 2.hours
        assertEquals(emptyList(), marker.startRemindersDue(after, at.startInstant - 90.minutes, settings))
        assertEquals(listOf(at.startInstant - 1.hours), marker.startRemindersDue(after, at.startInstant - 30.minutes, settings).map { it.remindAt })
    }

    @Test
    fun aMarkerReminderIsNotDueOnceTheMarkerHasPassed() {
        val at = PartialDate.Time(2026, 11, 21, 12, 0, VILNIUS)
        assertEquals(emptyList(), markerAt(at).startRemindersDue(at.startInstant - 2.hours, at.startInstant + 1.minutes, settings))
    }

    @Test
    fun aDayOnlyMarkerIsRemindedAtTheSetTimeThatDay() {
        val marker = markerAt(PartialDate.Day(2026, 11, 22, VILNIUS))
        assertEquals(listOf(Instant.parse("2026-11-22T07:00:00Z")), marker.startRemindersAfter(now, settings).map { it.remindAt })
        val due = marker.startRemindersDue(Instant.parse("2026-11-22T06:00:00Z"), Instant.parse("2026-11-22T20:00:00Z"), settings)
        assertEquals(listOf(Instant.parse("2026-11-22T07:00:00Z")), due.map { it.remindAt })
        assertEquals(emptyList(), marker.startRemindersDue(Instant.parse("2026-11-22T06:00:00Z"), Instant.parse("2026-11-22T22:00:00Z"), settings))
    }

    @Test
    fun aDayOnlyMarkerWithoutASetTimeGetsNone() {
        val marker = markerAt(PartialDate.Day(2026, 11, 22, VILNIUS))
        assertEquals(emptyList(), marker.startRemindersAfter(now, settings.copy(timeOfDayForDayOnlyStarts = null)))
    }

    @Test
    fun withRemindersOffMarkersGetNone() {
        assertEquals(emptyList(), markerAt(PartialDate.Time(2026, 11, 22, 11, 30, VILNIUS)).startRemindersAfter(now, noReminders))
        assertEquals(emptyList(), markerAt(PartialDate.Day(2026, 11, 22, VILNIUS)).startRemindersAfter(now, noReminders))
    }

    @Test
    fun aDeletedMarkerHasNoReminders() {
        val kept = markerAt(PartialDate.Time(2026, 11, 22, 11, 30, VILNIUS))
        val deleted = CalendarMarker("quiz", "Quiz closes", PartialDate.Time(2026, 11, 22, 12, 0, VILNIUS))
        val before = CalendarMarks(listOf(kept, deleted), emptyList())
        val after = CalendarMarks(listOf(kept), emptyList())
        assertEquals(listOf("upload", "quiz"), before.markers.filter { it.startRemindersAfter(now, settings).isNotEmpty() }.map { it.id })
        assertEquals(listOf("upload"), after.markers.filter { it.startRemindersAfter(now, settings).isNotEmpty() }.map { it.id })
    }

    @Test
    fun aMovedMarkerRemindsAtItsNewTime() {
        val moved = markerAt(PartialDate.Time(2026, 11, 22, 11, 30, VILNIUS)).copy(at = PartialDate.Time(2026, 11, 23, 8, 0, VILNIUS))
        assertEquals(PartialDate.Time(2026, 11, 23, 8, 0, VILNIUS).startInstant - 15.minutes, moved.startRemindersAfter(now, settings).last().remindAt)
    }
}
