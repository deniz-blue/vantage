package blue.deniz.vantage.core

import directory.evnt.Occurrence
import directory.evnt.OpenEvnt
import directory.evnt.PartialDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

private val now = Instant.parse("2026-10-28T10:00:00Z")

private fun startingIn(wait: Duration, length: Duration = 2.hours) = OpenEvnt(
    id = "urn:uuid:test",
    name = mapOf("en" to "Test"),
    occurrences = listOf(Occurrence(start = PartialDate.fromInstant(now + wait, "Europe/Vilnius"), end = PartialDate.fromInstant(now + wait + length, "Europe/Vilnius"))),
)

private fun fetched(ago: Duration, event: OpenEvnt) = ResolvedEvent(data = event, updatedAt = now - ago)

class RefreshScheduleTest {
    @Test
    fun theIntervalShrinksAsTheStartGetsCloser() {
        assertEquals(1.days, refreshIntervalBefore(365.days))
        assertEquals(1.days, refreshIntervalBefore(60.days))
        assertEquals(3.5.hours, refreshIntervalBefore(7.days))
        assertEquals(30.minutes, refreshIntervalBefore(1.days))
        assertEquals(15.minutes, refreshIntervalBefore(2.hours))
        assertEquals(15.minutes, refreshIntervalBefore(Duration.ZERO))
    }

    @Test
    fun anEventTomorrowIsRefreshedHalfHourlyAndOneInTwoMonthsDaily() {
        assertTrue(fetched(31.minutes, startingIn(1.days)).isDueForRefresh(now))
        assertFalse(fetched(29.minutes, startingIn(1.days)).isDueForRefresh(now))
        assertFalse(fetched(23.hours, startingIn(60.days)).isDueForRefresh(now))
        assertTrue(fetched(25.hours, startingIn(60.days)).isDueForRefresh(now))
    }

    @Test
    fun anEventHappeningNowIsRefreshedMostOften() {
        assertTrue(fetched(16.minutes, startingIn((-1).hours)).isDueForRefresh(now))
        assertFalse(fetched(14.minutes, startingIn((-1).hours)).isDueForRefresh(now))
    }

    @Test
    fun anEventThatEndedThisMonthIsRefreshedLessOftenAsItRecedes() {
        assertEquals(6.hours, refreshIntervalAfter(Duration.ZERO))
        assertEquals(1.days, refreshIntervalAfter(2.days))
        assertEquals(2.days, refreshIntervalAfter(20.days))
        assertTrue(fetched(7.hours, startingIn((-3).hours)).isDueForRefresh(now))
        assertFalse(fetched(5.hours, startingIn((-3).hours)).isDueForRefresh(now))
        assertTrue(fetched(49.hours, startingIn((-10).days)).isDueForRefresh(now))
        assertFalse(fetched(47.hours, startingIn((-10).days)).isDueForRefresh(now))
    }

    @Test
    fun anEventThatEndedOverAMonthAgoIsNotDueAndOneNeverFetchedIs() {
        assertFalse(fetched(30.days, startingIn((-31).days)).isDueForRefresh(now))
        assertTrue(ResolvedEvent(data = startingIn(60.days)).isDueForRefresh(now))
    }

    @Test
    fun anEventWithoutDataOrWithoutDatesIsDueOnceADay() {
        val unread = ResolvedEvent(fetchAttemptedAt = now - 23.hours)
        val undated = fetched(23.hours, startingIn(1.hours).copy(occurrences = null))

        for (event in listOf(unread, undated)) {
            assertFalse(event.isDueForRefresh(now))
            assertTrue(event.isDueForRefresh(now + 1.hours))
        }
    }

    @Test
    fun aFailedFetchWaitsLikeASuccessfulOne() {
        val failedAnHourAgo = fetched(3.days, startingIn(60.days)).copy(fetchAttemptedAt = now - 1.hours)
        assertFalse(failedAnHourAgo.isDueForRefresh(now))
        assertTrue(failedAnHourAgo.copy(fetchAttemptedAt = now - 25.hours).isDueForRefresh(now))
    }

    @Test
    fun aServersRetryAfterIsKeptForAtMostADay() {
        val attempted = now - 20.minutes
        val askedForTwoHours = fetched(20.minutes, startingIn(1.hours)).copy(fetchAttemptedAt = attempted, fetchNotBefore = attempted + 2.hours)
        assertFalse(askedForTwoHours.isDueForRefresh(now))
        assertTrue(askedForTwoHours.isDueForRefresh(attempted + 2.hours))
        val askedForAMonth = askedForTwoHours.copy(fetchNotBefore = attempted + 30.days)
        assertFalse(askedForAMonth.isDueForRefresh(attempted + 23.hours))
        assertTrue(askedForAMonth.isDueForRefresh(attempted + 1.days))
    }
}
