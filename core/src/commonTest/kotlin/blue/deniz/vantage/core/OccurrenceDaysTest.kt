package blue.deniz.vantage.core

import directory.evnt.Occurrence
import directory.evnt.PartialDate
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val VILNIUS = "Europe/Vilnius"
private val ZONE = TimeZone.of(VILNIUS)

private fun time(day: Int, hour: Int, minute: Int = 0, month: Int = 12) = PartialDate.Time(2026, month, day, hour, minute, VILNIUS)

class OccurrenceDaysTest {
    @Test
    fun anEndAtMidnightBelongsToTheDayBefore() {
        assertEquals(LocalDate(2026, 12, 13), Occurrence(time(13, 22), time(14, 0)).lastDayIn(ZONE))
    }

    @Test
    fun anEndAfterMidnightBelongsToItsOwnDay() {
        assertEquals(LocalDate(2026, 12, 14), Occurrence(time(13, 22), time(14, 2)).lastDayIn(ZONE))
    }

    @Test
    fun aWholeDayWrittenAsTimesIsOneDay() {
        assertEquals(LocalDate(2026, 12, 13), Occurrence(time(13, 0), time(14, 0)).lastDayIn(ZONE))
    }

    @Test
    fun severalDaysEndingAtMidnightEndTheDayBefore() {
        assertEquals(LocalDate(2026, 12, 15), Occurrence(time(13, 10), time(16, 0)).lastDayIn(ZONE))
    }

    @Test
    fun anEmptyRangeAtMidnightKeepsItsDay() {
        assertEquals(LocalDate(2026, 12, 14), Occurrence(time(14, 0), time(14, 0)).lastDayIn(ZONE))
    }

    @Test
    fun aDayEndIsItsOwnDay() {
        assertEquals(LocalDate(2026, 12, 16), Occurrence(PartialDate.Day(2026, 12, 14, VILNIUS), PartialDate.Day(2026, 12, 16, VILNIUS)).lastDayIn(ZONE))
    }

    @Test
    fun aDayStartEndingAtMidnightEndsTheDayBefore() {
        assertEquals(LocalDate(2026, 12, 14), Occurrence(PartialDate.Day(2026, 12, 14, VILNIUS), time(15, 0)).lastDayIn(ZONE))
    }

    @Test
    fun noEndOrAnImpreciseEndHasNoLastDay() {
        assertNull(Occurrence(time(13, 22)).lastDayIn(ZONE))
        assertNull(Occurrence(time(13, 22), PartialDate.Month(2026, 12, VILNIUS)).lastDayIn(ZONE))
    }

    @Test
    fun theMidnightIsTheViewersMidnight() {
        val occurrence = Occurrence(time(13, 22), time(14, 2))
        assertEquals(LocalDate(2026, 12, 14), occurrence.lastDayIn(ZONE))
        assertEquals(LocalDate(2026, 12, 13), occurrence.lastDayIn(TimeZone.UTC))
    }

    @Test
    fun aLongOccurrenceRunsToItsLastDay() {
        val exhibition = Occurrence(PartialDate.Day(2026, 1, 10, VILNIUS), PartialDate.Day(2026, 9, 30, VILNIUS))

        assertEquals(LocalDate(2026, 1, 10)..LocalDate(2026, 9, 30), exhibition.daysIn(ZONE))
    }

    @Test
    fun theDaysOfAnOccurrenceAreTheViewers() {
        assertEquals(LocalDate(2026, 12, 14)..LocalDate(2026, 12, 14), Occurrence(time(14, 1)).daysIn(ZONE))
        assertEquals(LocalDate(2026, 12, 13)..LocalDate(2026, 12, 13), Occurrence(time(14, 1)).daysIn(TimeZone.of("Europe/London")))
        assertNull(Occurrence(PartialDate.Month(2026, 12, VILNIUS)).daysIn(ZONE))
    }
}
