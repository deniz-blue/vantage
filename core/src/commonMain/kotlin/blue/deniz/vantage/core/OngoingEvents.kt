package blue.deniz.vantage.core

import directory.evnt.Occurrence
import directory.evnt.OpenEvnt
import directory.evnt.PartialDate
import kotlinx.datetime.LocalTime
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

val OPEN_ENDED_ONGOING_LIMIT = 12.hours

val Occurrence.isOpenEnded: Boolean get() = start is PartialDate.Time && end == null

fun Occurrence.ongoingRange(timeOfDayForDayOnlyStarts: LocalTime): TimeRange? {
    val range = timeRange() ?: return null
    val start = this.start
    return when {
        start is PartialDate.Day -> range.copy(start = start.instantAt(timeOfDayForDayOnlyStarts).takeIf { it < range.end } ?: range.start)
        isOpenEnded -> range.copy(end = range.start + OPEN_ENDED_ONGOING_LIMIT)
        else -> range
    }
}

fun OpenEvnt.ongoingOccurrenceAt(
    now: Instant,
    timeOfDayForDayOnlyStarts: LocalTime,
    isEnded: (Occurrence) -> Boolean = { false },
): Occurrence? = occurrencesThatCanBeOngoing().firstOrNull { it.ongoingRange(timeOfDayForDayOnlyStarts)?.contains(now) == true && !isEnded(it) }

fun OpenEvnt.nextOngoingChangeAfter(now: Instant, timeOfDayForDayOnlyStarts: LocalTime): Instant? = occurrencesThatCanBeOngoing()
    .mapNotNull { it.ongoingRange(timeOfDayForDayOnlyStarts) }
    .flatMap { listOf(it.start, it.end) }
    .filter { it > now }
    .minOrNull()

data class OngoingAndUpcoming(val ongoing: List<ResolvedEvent>, val upcoming: List<ResolvedEvent>)

fun ongoingAndUpcoming(
    events: List<ResolvedEvent>,
    now: Instant,
    timeOfDayForDayOnlyStarts: LocalTime,
    upcomingShown: Int,
): OngoingAndUpcoming {
    val (ongoing, others) = events.partition { it.data?.ongoingOccurrenceAt(now, timeOfDayForDayOnlyStarts) != null }
    val upcoming = others.mapNotNull { event ->
        val range = event.data?.nextOccurrenceAt(now)?.ongoingRange(timeOfDayForDayOnlyStarts)
        range?.takeIf { it.start > now }?.let { event to it.start }
    }
    return OngoingAndUpcoming(ongoing, upcoming.sortedBy { it.second }.take(upcomingShown).map { it.first })
}

private fun OpenEvnt.occurrencesThatCanBeOngoing(): List<Occurrence> {
    if (status == OpenEvnt.Status.Postponed) return emptyList()
    return occurrences.orEmpty()
        .filterNot(::isCancelledOn)
        .filter { it.start is PartialDate.Time || it.start is PartialDate.Day }
}

class EndedOngoingEvents(private val read: () -> String?, private val write: (String?) -> Unit) {
    fun isEnded(key: String): Boolean = key in keys()

    fun end(key: String) = write(keys().plus(key).joinToString(SEPARATOR))

    fun retainOnly(activeKeys: Set<String>) {
        val kept = keys().filter { it in activeKeys }
        if (kept.size != keys().size) write(kept.takeIf { it.isNotEmpty() }?.joinToString(SEPARATOR))
    }

    private fun keys(): Set<String> = read()?.split(SEPARATOR)?.filter { it.isNotEmpty() }?.toSet().orEmpty()

    private companion object {
        const val SEPARATOR = "\n"
    }
}
