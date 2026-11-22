package blue.deniz.vantage.app

import blue.deniz.vantage.app.ui.EventFormatting
import blue.deniz.vantage.app.ui.UNTITLED_EVENT
import blue.deniz.vantage.app.ui.translatedName
import blue.deniz.vantage.app.ui.venueLine
import blue.deniz.vantage.core.ResolvedEvent
import blue.deniz.vantage.core.StartReminder
import blue.deniz.vantage.core.nextOngoingChangeAfter
import blue.deniz.vantage.core.ongoingOccurrenceAt
import blue.deniz.vantage.core.startRemindersAfter
import blue.deniz.vantage.core.startRemindersDue
import blue.deniz.vantage.core.timeRange
import blue.deniz.vantage.storage.EventListQuery
import blue.deniz.vantage.storage.EventStore
import directory.evnt.Occurrence
import directory.evnt.PartialDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

private const val START_REMINDERS_SHOWN_UNTIL_KEY = "startRemindersShownUntil"

data class EventNotification(val key: String, val eventId: String, val title: String, val text: String, val endsAt: Instant? = null)

interface EventNotifier {
    fun showStartReminder(notification: EventNotification)

    fun replaceOngoingEvents(notifications: List<EventNotification>)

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

    suspend fun update() = updating.withLock {
        val now = clock.now()
        val reminders = settings.startReminders
        val showsOngoing = settings.showsOngoingEvent
        val events = store.observeList(EventListQuery(from = now)).first().filterNot { it.cameFromPhoneCalendar() }
        val languages = settings.preferredLanguages
        val formatting = EventFormatting(settings.timeZone, now.toLocalDateTime(settings.timeZone).date)
        val shownUntil = storage.read(START_REMINDERS_SHOWN_UNTIL_KEY)?.let(Instant::parseOrNull) ?: now

        for (event in events) {
            for (reminder in event.data?.startRemindersDue(shownUntil, now, reminders).orEmpty()) {
                event.notification(reminder.occurrence, languages, formatting.startReminderText(reminder))?.let(notifier::showStartReminder)
            }
        }
        storage.write(START_REMINDERS_SHOWN_UNTIL_KEY, now.toString())

        val ongoing = if (!showsOngoing) emptyList() else events.mapNotNull { event ->
            val occurrence = event.data?.ongoingOccurrenceAt(now) ?: return@mapNotNull null
            event.notification(occurrence, languages, formatting.ongoingText(occurrence))?.copy(endsAt = occurrence.timeRange()?.end)
        }
        notifier.replaceOngoingEvents(ongoing)

        val nextReminder = events.mapNotNull { it.data?.startRemindersAfter(now, reminders)?.firstOrNull()?.remindAt }.minOrNull()
        val nextOngoingChange = if (showsOngoing) events.mapNotNull { it.data?.nextOngoingChangeAfter(now) }.minOrNull() else null
        notifier.updateAgainAt(listOfNotNull(nextReminder, nextOngoingChange).minOrNull())
    }
}

private fun ResolvedEvent.notification(occurrence: Occurrence, languages: List<String>, timeText: String?): EventNotification? {
    val id = id ?: return null
    val event = data ?: return null
    val text = listOfNotNull(timeText, event.venueLine(languages)).joinToString(" · ")
    return EventNotification("$id ${occurrence.start}", id, event.translatedName(languages) ?: UNTITLED_EVENT, text)
}

private fun EventFormatting.startReminderText(reminder: StartReminder): String? {
    val start = reminder.occurrence.start ?: return null
    return listOfNotNull(formatShortDay(start), (start as? PartialDate.Time)?.let(::formatTime)).joinToString(" · ")
}

private fun EventFormatting.ongoingText(occurrence: Occurrence): String? = when (val end = occurrence.end) {
    is PartialDate.Time -> if (localDateOf(end) == today) "Until ${formatTime(end)}" else "Until ${formatWeekdayAndTime(end)}"
    else -> untilText(occurrence)
}
