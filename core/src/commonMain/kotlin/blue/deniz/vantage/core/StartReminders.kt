package blue.deniz.vantage.core

import directory.evnt.Occurrence
import directory.evnt.OpenEvnt
import directory.evnt.PartialDate
import kotlinx.datetime.LocalTime
import kotlin.time.Duration
import kotlin.time.Instant

data class StartReminderSettings(val leadsBeforeStart: Set<Duration>, val timeOfDayForDayOnlyStarts: LocalTime?)

data class StartReminder(val occurrence: Occurrence, val remindAt: Instant, val usefulUntil: Instant)

fun OpenEvnt.startRemindersAfter(now: Instant, settings: StartReminderSettings): List<StartReminder> {
    if (status == OpenEvnt.Status.Postponed) return emptyList()
    return occurrences.orEmpty()
        .filterNot(::isCancelledOn)
        .flatMap { it.startReminders(settings) }
        .filter { it.remindAt > now }
        .distinct()
        .sortedBy { it.remindAt }
}

fun OpenEvnt.startRemindersDue(after: Instant, now: Instant, settings: StartReminderSettings): List<StartReminder> =
    startRemindersAfter(after, settings)
        .filter { it.remindAt <= now && now < it.usefulUntil }
        .groupBy { it.occurrence }
        .map { (_, due) -> due.last() }

private fun Occurrence.startReminders(settings: StartReminderSettings): List<StartReminder> = when (val start = start) {
    is PartialDate.Time -> settings.leadsBeforeStart.map { StartReminder(this, start.startInstant - it, start.startInstant) }
    is PartialDate.Day -> listOfNotNull(
        settings.timeOfDayForDayOnlyStarts?.let {
            StartReminder(this, start.instantAt(it), start.endInstant)
        },
    )
    else -> emptyList()
}
