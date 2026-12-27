package directory.evnt.convert

import directory.evnt.OpenEvnt
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

private const val NEW_YORK = "America/New_York"

private fun calendar(vararg lines: String) =
    (listOf("BEGIN:VCALENDAR", "VERSION:2.0") + lines + "END:VCALENDAR").joinToString("\r\n")

private fun event(vararg lines: String) = arrayOf("BEGIN:VEVENT", "UID:series", "SUMMARY:Series", *lines, "END:VEVENT")

private fun starts(event: OpenEvnt) = event.occurrences.orEmpty().map { it.start.toString().substringBefore('[') }

private fun dates(start: String, rule: String, vararg more: String): List<String> {
    val text = calendar(*event("DTSTART;TZID=$NEW_YORK:${start}T090000", "RRULE:$rule", *more))
    val entries = ICalendar.readEntries(text, LocalDate(1996, 1, 1)..LocalDate(2008, 12, 31), ConvertOptions())
    return starts(entries.single().event).map { it.substringBefore('T') }
}

private fun on(year: Int, month: Int, vararg days: Int) = days.map { LocalDate(year, month, it).toString() }

class ICalendarRepeatsTest {
    @Test
    fun rfcDailyRules() {
        assertEquals(on(1997, 9, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11), dates("19970902", "FREQ=DAILY;COUNT=10"))
        assertEquals(on(1997, 9, 2, 12, 22) + on(1997, 10, 2, 12), dates("19970902", "FREQ=DAILY;INTERVAL=10;COUNT=5"))
        val januaries = listOf(1998, 1999, 2000).flatMap { year -> on(year, 1, *IntArray(31) { it + 1 }) }
        assertEquals(januaries, dates("19980101", "FREQ=YEARLY;UNTIL=20000131T140000Z;BYMONTH=1;BYDAY=SU,MO,TU,WE,TH,FR,SA"))
        assertEquals(januaries, dates("19980101", "FREQ=DAILY;UNTIL=20000131T140000Z;BYMONTH=1"))
    }

    @Test
    fun rfcWeeklyRulesKeepTheClockTimeAcrossADaylightSavingChange() {
        val text = calendar(*event("DTSTART;TZID=$NEW_YORK:19970902T090000", "RRULE:FREQ=WEEKLY;COUNT=10"))
        val weekly = ICalendar.readEntries(text, LocalDate(1997, 1, 1)..LocalDate(1998, 1, 1), ConvertOptions()).single().event

        val expected = on(1997, 9, 2, 9, 16, 23, 30) + on(1997, 10, 7, 14, 21, 28) + on(1997, 11, 4)
        assertEquals(expected.map { "${it}T09:00" }, starts(weekly))
        assertEquals(
            listOf("1997-10-21T13:00:00Z", "1997-10-28T14:00:00Z"),
            weekly.occurrences.orEmpty().slice(7..8).map { it.start!!.startInstant.toString() },
        )
    }

    @Test
    fun rfcWeeklyRulesWithWeekdays() {
        assertEquals(
            on(1997, 9, 2, 4, 9, 11, 16, 18, 23, 25, 30) + on(1997, 10, 2),
            dates("19970902", "FREQ=WEEKLY;UNTIL=19971007T000000Z;WKST=SU;BYDAY=TU,TH"),
        )
        assertEquals(
            on(1997, 9, 1, 3, 5, 15, 17, 19, 29) + on(1997, 10, 1, 3, 13, 15, 17, 27, 29, 31) +
                on(1997, 11, 10, 12, 14, 24, 26, 28) + on(1997, 12, 8, 10, 12, 22),
            dates("19970901", "FREQ=WEEKLY;INTERVAL=2;UNTIL=19971224T000000Z;WKST=SU;BYDAY=MO,WE,FR"),
        )
        assertEquals(on(1997, 8, 5, 10, 19, 24), dates("19970805", "FREQ=WEEKLY;INTERVAL=2;COUNT=4;BYDAY=TU,SU;WKST=MO"))
        assertEquals(on(1997, 8, 5, 17, 19, 31), dates("19970805", "FREQ=WEEKLY;INTERVAL=2;COUNT=4;BYDAY=TU,SU;WKST=SU"))
    }

    @Test
    fun rfcMonthlyRules() {
        assertEquals(
            on(1997, 9, 5) + on(1997, 10, 3) + on(1997, 11, 7) + on(1997, 12, 5) + on(1998, 1, 2) +
                on(1998, 2, 6) + on(1998, 3, 6) + on(1998, 4, 3) + on(1998, 5, 1) + on(1998, 6, 5),
            dates("19970905", "FREQ=MONTHLY;COUNT=10;BYDAY=1FR"),
        )
        assertEquals(
            on(1997, 9, 7, 28) + on(1997, 11, 2, 30) + on(1998, 1, 4, 25) + on(1998, 3, 1, 29) + on(1998, 5, 3, 31),
            dates("19970907", "FREQ=MONTHLY;INTERVAL=2;COUNT=10;BYDAY=1SU,-1SU"),
        )
        assertEquals(
            on(1997, 9, 22) + on(1997, 10, 20) + on(1997, 11, 17) + on(1997, 12, 22) + on(1998, 1, 19) + on(1998, 2, 16),
            dates("19970922", "FREQ=MONTHLY;COUNT=6;BYDAY=-2MO"),
        )
        assertEquals(
            on(1997, 9, 28) + on(1997, 10, 29) + on(1997, 11, 28) + on(1997, 12, 29) + on(1998, 1, 29) + on(1998, 2, 26),
            dates("19970928", "FREQ=MONTHLY;BYMONTHDAY=-3;COUNT=6"),
        )
        assertEquals(
            on(1997, 9, 10, 11, 12, 13, 14, 15) + on(1999, 3, 10, 11, 12, 13),
            dates("19970910", "FREQ=MONTHLY;INTERVAL=18;COUNT=10;BYMONTHDAY=10,11,12,13,14,15"),
        )
        assertEquals(
            on(1998, 2, 13) + on(1998, 3, 13) + on(1998, 11, 13) + on(1999, 8, 13) + on(2000, 10, 13),
            dates("19970902", "FREQ=MONTHLY;BYDAY=FR;BYMONTHDAY=13", "EXDATE;TZID=$NEW_YORK:19970902T090000").take(5),
        )
        assertEquals(
            on(1997, 9, 13) + on(1997, 10, 11) + on(1997, 11, 8) + on(1997, 12, 13) + on(1998, 1, 10),
            dates("19970913", "FREQ=MONTHLY;BYDAY=SA;BYMONTHDAY=7,8,9,10,11,12,13").take(5),
        )
        assertEquals(
            on(2007, 1, 15, 30) + on(2007, 2, 15) + on(2007, 3, 15, 30),
            dates("20070115", "FREQ=MONTHLY;BYMONTHDAY=15,30;COUNT=5"),
        )
    }

    @Test
    fun rfcRulesThatPickByPositionInTheSet() {
        assertEquals(
            on(1997, 9, 4) + on(1997, 10, 7) + on(1997, 11, 6),
            dates("19970904", "FREQ=MONTHLY;COUNT=3;BYDAY=TU,WE,TH;BYSETPOS=3"),
        )
        assertEquals(
            on(1997, 9, 29) + on(1997, 10, 30) + on(1997, 11, 27) + on(1997, 12, 30) + on(1998, 1, 29) + on(1998, 2, 26) + on(1998, 3, 30),
            dates("19970929", "FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR;BYSETPOS=-2;COUNT=7"),
        )
    }

    @Test
    fun rfcYearlyRules() {
        assertEquals(on(1997, 5, 19) + on(1998, 5, 18) + on(1999, 5, 17), dates("19970519", "FREQ=YEARLY;BYDAY=20MO;COUNT=3"))
        assertEquals(
            on(1997, 3, 13, 20, 27) + on(1998, 3, 5, 12, 19, 26),
            dates("19970313", "FREQ=YEARLY;BYMONTH=3;BYDAY=TH;COUNT=7"),
        )
        assertEquals(
            on(1996, 11, 5) + on(2000, 11, 7) + on(2004, 11, 2),
            dates("19961105", "FREQ=YEARLY;INTERVAL=4;BYMONTH=11;BYDAY=TU;BYMONTHDAY=2,3,4,5,6,7,8;COUNT=3"),
        )
        assertEquals(
            on(1997, 3, 10) + on(1999, 1, 10) + on(1999, 2, 10) + on(1999, 3, 10) + on(2001, 1, 10),
            dates("19970310", "FREQ=YEARLY;INTERVAL=2;COUNT=10;BYMONTH=1,2,3").take(5),
        )
    }

    @Test
    fun aRuleThatCannotBeExpandedShowsTheFirstDateOnly() {
        for (rule in listOf("FREQ=HOURLY;INTERVAL=3", "FREQ=YEARLY;BYWEEKNO=20;BYDAY=MO", "FREQ=YEARLY;INTERVAL=3;BYYEARDAY=1,100,200", "FREQ=DAILY;BYHOUR=9,10")) {
            assertEquals(on(1997, 9, 2), dates("19970902", rule), rule)
        }
    }

    @Test
    fun aLinkedFileRepeatsWithItsExceptionsAndMovedInstances() {
        val text = calendar(
            *event("DTSTART;TZID=Europe/Vilnius:20260907T181000", "DURATION:PT1H35M", "RRULE:FREQ=WEEKLY;COUNT=4", "EXDATE;TZID=Europe/Vilnius:20260914T181000"),
            *event("RECURRENCE-ID;TZID=Europe/Vilnius:20260921T181000", "DTSTART;TZID=Europe/Vilnius:20260922T120000", "DTEND;TZID=Europe/Vilnius:20260922T130000"),
        )

        val series = ICalendar.read(text)

        assertEquals(listOf("2026-09-07T18:10", "2026-09-22T12:00", "2026-09-28T18:10"), starts(series))
        assertEquals("2026-09-07T19:45[Europe/Vilnius]", series.occurrences?.first()?.end.toString())
    }

    @Test
    fun changedInstancesWithoutTheirSeriesAreAllKept() {
        val text = calendar(
            *event("RECURRENCE-ID:20260921T090000Z", "DTSTART:20260921T100000Z"),
            *event("RECURRENCE-ID:20260928T090000Z", "DTSTART:20260928T100000Z"),
        )

        assertEquals(listOf("2026-09-21T10:00", "2026-09-28T10:00"), starts(ICalendar.read(text)))
        val window = LocalDate(2026, 1, 1)..LocalDate(2027, 1, 1)
        assertEquals(listOf("2026-09-21T10:00", "2026-09-28T10:00"), starts(ICalendar.readEntries(text, window).single().event))
    }

    @Test
    fun anAllDayDurationCountsItsLastDay() {
        val text = calendar(*event("DTSTART;VALUE=DATE:20260907", "DURATION:P1W"))

        assertEquals("2026-09-13[UTC]", ICalendar.read(text).occurrences?.single()?.end.toString())
    }

    @Test
    fun aLinkedSeriesIsListedAroundNowAndAnOldOneStillShowsItsStart() {
        val weekly = calendar(*event("DTSTART;VALUE=DATE:20200106", "RRULE:FREQ=WEEKLY"))
        val ended = calendar(*event("DTSTART;VALUE=DATE:20200106", "RRULE:FREQ=WEEKLY;COUNT=3"))
        val options = ConvertOptions(repeatsWithin = LocalDate(2025, 1, 1)..LocalDate(2027, 12, 31))

        val listed = starts(ICalendar.read(weekly, options))

        assertEquals("2025-01-06", listed.first())
        assertEquals("2027-12-27", listed.last())
        assertEquals(listOf("2020-01-06"), starts(ICalendar.read(ended, options)))
    }

    @Test
    fun aLinkedCalendarKeepsARuleItCannotExpandEvenWhenItStartedBeforeTheWindow() {
        val text = calendar(*event("DTSTART;VALUE=DATE:20200106", "RRULE:FREQ=YEARLY;BYWEEKNO=2"))

        val entries = ICalendar.readEntries(text, LocalDate(2026, 1, 1)..LocalDate(2027, 1, 1))

        assertEquals(listOf("2020-01-06"), starts(entries.single().event))
    }
}
