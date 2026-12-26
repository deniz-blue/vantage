package blue.deniz.vantage.core

import directory.evnt.OpenEvnt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

val SHORTEST_REFRESH_INTERVAL = 15.minutes
private val LONGEST_REFRESH_INTERVAL = 1.days
private const val REFRESH_INTERVALS_PER_WAIT = 48
val REFRESHES_CONTINUE_AFTER_END = 30.days
private val SHORTEST_REFRESH_INTERVAL_AFTER_END = 6.hours
private val LONGEST_REFRESH_INTERVAL_AFTER_END = 2.days

fun refreshIntervalBefore(timeUntilStart: Duration): Duration =
    (timeUntilStart / REFRESH_INTERVALS_PER_WAIT).coerceIn(SHORTEST_REFRESH_INTERVAL, LONGEST_REFRESH_INTERVAL)

fun refreshIntervalAfter(timeSinceEnd: Duration): Duration =
    (timeSinceEnd / 2).coerceIn(SHORTEST_REFRESH_INTERVAL_AFTER_END, LONGEST_REFRESH_INTERVAL_AFTER_END)

fun OpenEvnt.timeUntilNextStart(now: Instant): Duration? =
    nextStartAt(now)?.let { (it - now).coerceAtLeast(Duration.ZERO) }

fun OpenEvnt.timeSinceLastEnd(now: Instant): Duration? =
    occurrences.orEmpty()
        .mapNotNull { occurrence -> (occurrence.end ?: occurrence.start)?.endInstant }
        .maxOrNull()
        ?.let { (now - it).coerceAtLeast(Duration.ZERO) }

fun ResolvedEvent.isDueForRefresh(now: Instant): Boolean {
    val lastAttempt = fetchAttemptedAt ?: updatedAt ?: return true
    val timeUntilStart = data?.timeUntilNextStart(now)
    val timeSinceEnd = data?.timeSinceLastEnd(now)
    val interval = when {
        timeUntilStart != null -> refreshIntervalBefore(timeUntilStart)
        timeSinceEnd == null -> LONGEST_REFRESH_INTERVAL
        timeSinceEnd < REFRESHES_CONTINUE_AFTER_END -> refreshIntervalAfter(timeSinceEnd)
        else -> return false
    }
    val serverAskedWait = fetchNotBefore?.let { it - lastAttempt }?.coerceAtMost(LONGEST_REFRESH_INTERVAL) ?: Duration.ZERO
    return now - lastAttempt >= maxOf(interval, serverAskedWait)
}
