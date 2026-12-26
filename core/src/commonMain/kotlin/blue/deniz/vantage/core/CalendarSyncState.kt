package blue.deniz.vantage.core

import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.serialization.Serializable

@Serializable
data class CalendarSyncState(
    val calendar: SubscribedCalendar,
    val attemptedAt: Instant,
    val retryNotBefore: Instant? = null,
    val failure: String? = null,
    val name: String? = null,
)

private val NETWORK_CALENDAR_SYNC_INTERVAL = 1.hours
private val PHONE_CALENDAR_SYNC_INTERVAL = SHORTEST_REFRESH_INTERVAL
private val LONGEST_SERVER_ASKED_WAIT = 1.days

fun SubscribedCalendar.isDueForSync(last: CalendarSyncState?, now: Instant): Boolean {
    if (last == null || now < last.attemptedAt) return true
    val interval = if (this is SubscribedCalendar.OnDevice) PHONE_CALENDAR_SYNC_INTERVAL else NETWORK_CALENDAR_SYNC_INTERVAL
    val serverAskedWait = last.retryNotBefore?.let { it - last.attemptedAt }?.coerceAtMost(LONGEST_SERVER_ASKED_WAIT) ?: Duration.ZERO
    return now - last.attemptedAt >= maxOf(interval, serverAskedWait)
}
