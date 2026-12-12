package blue.deniz.vantage.app

import blue.deniz.vantage.app.ui.EventFormatting
import blue.deniz.vantage.app.ui.UNTITLED_EVENT
import blue.deniz.vantage.app.ui.translatedName
import blue.deniz.vantage.app.ui.venueLine
import blue.deniz.vantage.core.EndedOngoingEvents
import blue.deniz.vantage.core.OPEN_ENDED_ONGOING_LIMIT
import blue.deniz.vantage.core.ResolvedEvent
import blue.deniz.vantage.core.StartReminder
import blue.deniz.vantage.core.isOpenEnded
import blue.deniz.vantage.core.nextOngoingChangeAfter
import blue.deniz.vantage.core.ongoingOccurrenceAt
import blue.deniz.vantage.core.ongoingRange
import blue.deniz.vantage.core.startRemindersAfter
import blue.deniz.vantage.core.startRemindersDue
import blue.deniz.vantage.storage.EventListQuery
import blue.deniz.vantage.storage.EventStore
import directory.evnt.Occurrence
import directory.evnt.PartialDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalTime
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

private const val START_REMINDERS_SHOWN_UNTIL_KEY = "startRemindersShownUntil"
private const val ENDED_ONGOING_EVENTS_KEY = "endedOngoingEvents"
private val ONGOING_PROGRESS_REFRESH_INTERVAL = 5.minutes

data class EventNotification(val key: String, val eventId: String, val title: String, val text: String)

data class OngoingEventNotification(
    val key: String,
    val eventId: String,
    val name: String,
    val detail: String,
    val startsAt: Instant,
    val endsAt: Instant?,
    val timesOutAt: Instant,
)

interface EventNotifier {
    fun showStartReminder(notification: EventNotification)

    fun replaceOngoingEvents(notifications: List<OngoingEventNotification>)

    fun updateAgainAt(at: Instant?)
}

class EventNotifications(
    private val store: EventStore,
    private val settings: AppSettings,
    private val storage: KeyValueStorage,
    private val notifier: EventNotifier,
    private val clock: Clock,
) {
    private val updating = Mutex()
    private val endedOngoingEvents = EndedOngoingEvents({ storage.read(ENDED_ONGOING_EVENTS_KEY) }, { storage.write(ENDED_ONGOING_EVENTS_KEY, it) })

    suspend fun update() = updating.withLock { refresh() }

    suspend fun endOngoingEvent(key: String) = updating.withLock {
        endedOngoingEvents.end(key)
        refresh()
    }

    private suspend fun refresh() {
        val now = clock.now()
        val reminders = settings.startReminders
        val showsOngoing = settings.showsOngoingEvent
        val timeOfDayForDayOnlyStarts = settings.timeOfDayDayOnlyEventsBecomeOngoing
        val events = store.observeList(EventListQuery(from = now - OPEN_ENDED_ONGOING_LIMIT)).first().filterNot { it.cameFromPhoneCalendar() }
        val languages = settings.preferredLanguages
        val formatting = EventFormatting(settings.timeZone, now.toLocalDateTime(settings.timeZone).date)
        val shownUntil = storage.read(START_REMINDERS_SHOWN_UNTIL_KEY)?.let(Instant::parseOrNull) ?: now

        for (event in events) {
            for (reminder in event.data?.startRemindersDue(shownUntil, now, reminders).orEmpty()) {
                event.notification(reminder.occurrence, languages, formatting.startReminderText(reminder))?.let(notifier::showStartReminder)
            }
        }
        storage.write(START_REMINDERS_SHOWN_UNTIL_KEY, now.toString())

        endedOngoingEvents.retainOnly(events.flatMap { event -> event.data?.occurrences.orEmpty().map { event.key(it) } }.toSet())
        val ongoing = if (!showsOngoing) emptyList() else events.mapNotNull { event ->
            val occurrence = event.data?.ongoingOccurrenceAt(now, timeOfDayForDayOnlyStarts) { endedOngoingEvents.isEnded(event.key(it)) } ?: return@mapNotNull null
            event.ongoingNotification(occurrence, timeOfDayForDayOnlyStarts, languages, formatting.ongoingText(occurrence))
        }
        notifier.replaceOngoingEvents(ongoing)

        val nextReminder = events.mapNotNull { it.data?.startRemindersAfter(now, reminders)?.firstOrNull()?.remindAt }.minOrNull()
        val nextOngoingChange = if (showsOngoing) events.mapNotNull { it.data?.nextOngoingChangeAfter(now, timeOfDayForDayOnlyStarts) }.minOrNull() else null
        val nextProgressRefresh = if (ongoing.any { it.endsAt != null }) now + ONGOING_PROGRESS_REFRESH_INTERVAL else null
        notifier.updateAgainAt(listOfNotNull(nextReminder, nextOngoingChange, nextProgressRefresh).minOrNull())
    }
}

private fun ResolvedEvent.key(occurrence: Occurrence) = "$id ${occurrence.start}"

private fun ResolvedEvent.notification(occurrence: Occurrence, languages: List<String>, timeText: String?): EventNotification? {
    val id = id ?: return null
    val event = data ?: return null
    val text = listOfNotNull(timeText, event.venueLine(languages)).joinToString(" · ")
    return EventNotification(key(occurrence), id, event.translatedName(languages) ?: UNTITLED_EVENT, text)
}

private fun ResolvedEvent.ongoingNotification(
    occurrence: Occurrence,
    timeOfDayForDayOnlyStarts: LocalTime,
    languages: List<String>,
    timeText: String?,
): OngoingEventNotification? {
    val id = id ?: return null
    val event = data ?: return null
    val range = occurrence.ongoingRange(timeOfDayForDayOnlyStarts) ?: return null
    return OngoingEventNotification(
        key = key(occurrence),
        eventId = id,
        name = event.translatedName(languages) ?: UNTITLED_EVENT,
        detail = listOfNotNull(timeText, event.venueLine(languages)).joinToString(" · "),
        startsAt = range.start,
        endsAt = if (occurrence.isOpenEnded) null else range.end,
        timesOutAt = range.end,
    )
}

private fun EventFormatting.startReminderText(reminder: StartReminder): String? {
    val start = reminder.occurrence.start ?: return null
    return listOfNotNull(formatShortDay(start), (start as? PartialDate.Time)?.let(::formatTime)).joinToString(" · ")
}

private fun EventFormatting.ongoingText(occurrence: Occurrence): String? = when (val end = occurrence.end) {
    null -> (occurrence.start as? PartialDate.Time)?.let { start ->
        if (localDateOf(start) == today) "Since ${formatTime(start)}" else "Since ${formatWeekdayAndTime(start)}"
    }
    is PartialDate.Time -> if (localDateOf(end) == today) "Until ${formatTime(end)}" else "Until ${formatWeekdayAndTime(end)}"
    else -> untilText(occurrence)
}
