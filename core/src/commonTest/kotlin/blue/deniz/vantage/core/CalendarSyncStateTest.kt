package blue.deniz.vantage.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class CalendarSyncStateTest {
    private val now = Instant.parse("2026-12-27T12:00:00Z")
    private val link = SubscribedCalendar.Link("https://example.com/uni.ics")
    private val phoneCalendar = SubscribedCalendar.OnDevice(3)

    private fun readLast(ago: Duration, calendar: SubscribedCalendar = link, retryAfter: Duration? = null) =
        CalendarSyncState(calendar, attemptedAt = now - ago, retryNotBefore = retryAfter?.let { now - ago + it })

    @Test
    fun aCalendarNeverReadIsDue() {
        assertTrue(link.isDueForSync(null, now))
    }

    @Test
    fun aLinkIsReadAgainAfterAnHour() {
        assertFalse(link.isDueForSync(readLast(59.minutes), now))
        assertTrue(link.isDueForSync(readLast(1.hours), now))
    }

    @Test
    fun aPhoneCalendarIsReadAgainAfterAQuarterHour() {
        assertFalse(phoneCalendar.isDueForSync(readLast(14.minutes, phoneCalendar), now))
        assertTrue(phoneCalendar.isDueForSync(readLast(15.minutes, phoneCalendar), now))
    }

    @Test
    fun aServersRetryAfterIsWaitedOutForAtMostADay() {
        assertFalse(link.isDueForSync(readLast(2.hours, retryAfter = 3.hours), now))
        assertTrue(link.isDueForSync(readLast(3.hours, retryAfter = 3.hours), now))
        assertTrue(link.isDueForSync(readLast(1.days, retryAfter = 40.days), now))
    }

    @Test
    fun aClockSetBackDoesNotStopSyncing() {
        assertTrue(link.isDueForSync(readLast(-(2.days)), now))
    }
}
