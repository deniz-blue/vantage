package blue.deniz.vantage.core

import directory.evnt.Occurrence
import directory.evnt.OpenEvnt
import directory.evnt.PartialDate
import kotlin.time.Instant

fun OpenEvnt.ongoingOccurrenceAt(now: Instant): Occurrence? = occurrencesThatCanBeOngoing().firstOrNull { it.timeRange()?.contains(now) == true }

fun OpenEvnt.nextOngoingChangeAfter(now: Instant): Instant? = occurrencesThatCanBeOngoing()
    .mapNotNull { it.timeRange() }
    .flatMap { listOf(it.start, it.end) }
    .filter { it > now }
    .minOrNull()

private fun OpenEvnt.occurrencesThatCanBeOngoing(): List<Occurrence> {
    if (status == OpenEvnt.Status.Postponed) return emptyList()
    return occurrences.orEmpty()
        .filterNot(::isCancelledOn)
        .filter { it.start is PartialDate.Time || it.start is PartialDate.Day }
}
