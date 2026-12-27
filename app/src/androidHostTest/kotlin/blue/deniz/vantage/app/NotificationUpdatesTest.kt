package blue.deniz.vantage.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class NotificationUpdatesTest {
    private val now = Instant.parse("2026-12-27T12:00:00Z")

    @Test
    fun aProgressRefreshNeverWakesThePhone() {
        assertEquals(NotificationUpdates(now + 2.days, now + 5.minutes), notificationUpdates(now, now + 3.days, now + 2.days, showsProgress = true))
        assertEquals(NotificationUpdates(null, now + 5.minutes), notificationUpdates(now, null, null, showsProgress = true))
    }

    @Test
    fun remindersAndStartsStillWakeIt() {
        assertEquals(NotificationUpdates(now + 1.days, null), notificationUpdates(now, now + 1.days, now + 2.days, showsProgress = false))
        assertEquals(NotificationUpdates(null, null), notificationUpdates(now, null, null, showsProgress = false))
    }
}
