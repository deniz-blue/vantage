package blue.deniz.vantage.core

import directory.evnt.OpenEvnt
import directory.evnt.PartialDate
import kotlinx.datetime.LocalTime
import kotlin.time.Duration
import kotlin.time.Instant

data class StartReminderSettings(val leadsBeforeStart: Set<Duration>, val timeOfDayForDayOnlyStarts: LocalTime?)

data class StartReminder(val start: PartialDate, val remindAt: Instant, val usefulUntil: Instant)

fun OpenEvnt.startRemindersAfter(now: Instant, settings: StartReminderSettings): List<StartReminder> =
    startRemindersAfter(remindableStarts(), now, settings)

fun OpenEvnt.startRemindersDue(after: Instant, now: Instant, settings: StartReminderSettings): List<StartReminder> =
    startRemindersDue(remindableStarts(), after, now, settings)

fun CalendarMarker.startRemindersAfter(now: Instant, settings: StartReminderSettings): List<StartReminder> =
    startRemindersAfter(listOf(at), now, settings)

fun CalendarMarker.startRemindersDue(after: Instant, now: Instant, settings: StartReminderSettings): List<StartReminder> =
    startRemindersDue(listOf(at), after, now, settings)

private fun OpenEvnt.remindableStarts(): List<PartialDate> {
    if (status == OpenEvnt.Status.Postponed) return emptyList()
    return occurrences.orEmpty().filterNot(::isCancelledOn).mapNotNull { it.start }
}

private fun startRemindersAfter(starts: List<PartialDate>, now: Instant, settings: StartReminderSettings): List<StartReminder> =
    starts
        .flatMap { it.startReminders(settings) }
        .filter { it.remindAt > now }
        .distinct()
        .sortedBy { it.remindAt }

private fun startRemindersDue(starts: List<PartialDate>, after: Instant, now: Instant, settings: StartReminderSettings): List<StartReminder> =
    startRemindersAfter(starts, after, settings)
        .filter { it.remindAt <= now && now < it.usefulUntil }
        .groupBy { it.start }
        .map { (_, due) -> due.last() }

private fun PartialDate.startReminders(settings: StartReminderSettings): List<StartReminder> = when (this) {
    is PartialDate.Time -> settings.leadsBeforeStart.map { StartReminder(this, startInstant - it, startInstant) }
    is PartialDate.Day -> listOfNotNull(
        settings.timeOfDayForDayOnlyStarts?.let { StartReminder(this, instantAt(it), endInstant) },
    )
    else -> emptyList()
}
