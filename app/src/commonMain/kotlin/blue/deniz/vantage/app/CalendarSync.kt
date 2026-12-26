package blue.deniz.vantage.app

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import blue.deniz.vantage.app.screens.LoadState
import blue.deniz.vantage.app.screens.loadCatching
import blue.deniz.vantage.core.CalendarLinkAnswer
import blue.deniz.vantage.core.CalendarLinkReader
import blue.deniz.vantage.core.CalendarSyncState
import blue.deniz.vantage.core.DeviceCalendars
import blue.deniz.vantage.core.EventException
import blue.deniz.vantage.core.EventSource
import blue.deniz.vantage.core.SmallsyncException
import blue.deniz.vantage.core.SubscribedCalendar
import blue.deniz.vantage.core.isDueForSync
import blue.deniz.vantage.storage.EventStore
import blue.deniz.vantage.storage.FollowedStoreSync
import blue.deniz.vantage.storage.ForgottenCalendar
import directory.evnt.convert.ConvertOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.todayIn
import kotlin.time.Clock
import kotlin.time.Instant

private const val SYNCED_DAYS_BEFORE_TODAY = 180
private const val SYNCED_DAYS_AFTER_TODAY = 400

class RemovedSubscription(val position: Int, val forgotten: ForgottenCalendar)

@Stable
class CalendarSync(
    private val store: EventStore,
    private val links: CalendarLinkReader,
    private val followedStores: FollowedStoreSync,
    val deviceCalendars: DeviceCalendars?,
    private val settings: AppSettings,
    private val clock: Clock,
) {
    var syncing by mutableStateOf(false)
        private set
    var lastSyncedAt by mutableStateOf(settings.calendarSyncStates.values.maxOfOrNull { it.attemptedAt })
        private set
    val failures: Map<SubscribedCalendar, String>
        get() = settings.calendarSyncStates.values.mapNotNull { state -> state.failure?.let { state.calendar to it } }.toMap()
    val linkNames: Map<SubscribedCalendar, String>
        get() = settings.calendarSyncStates.values.mapNotNull { state -> state.name?.let { state.calendar to it } }.toMap()
    private val deviceCalendarColors = mutableStateMapOf<SubscribedCalendar.OnDevice, Int>()

    private val scope = MainScope()
    private val running = Mutex()

    init {
        scope.launch {
            var known: Set<SubscribedCalendar.Store>? = null
            store.observeFollowedStores().collect { follows ->
                val added = follows.toSet() - (known ?: follows.toSet())
                known = follows.toSet()
                if (added.isNotEmpty()) syncing { added.forEach { sync(it) } }
            }
        }
    }

    fun syncAll() {
        scope.launch { syncing { (settings.subscribedCalendars + store.followedStores()).forEach { sync(it) } } }
    }

    suspend fun syncDue(rereadsPhoneCalendars: Boolean = false) {
        if (dueCalendars(rereadsPhoneCalendars).isEmpty()) return
        syncing { dueCalendars(rereadsPhoneCalendars).forEach { sync(it, onlyDueEvents = true) } }
    }

    private suspend fun dueCalendars(rereadsPhoneCalendars: Boolean): List<SubscribedCalendar> {
        val now = clock.now()
        return (settings.subscribedCalendars + store.followedStores()).filter { calendar ->
            rereadsPhoneCalendars && calendar is SubscribedCalendar.OnDevice ||
                calendar.isDueForSync(settings.calendarSyncStates[calendar], now)
        }
    }

    fun subscribe(calendar: SubscribedCalendar) {
        if (calendar in settings.subscribedCalendars) return
        settings.changeSubscribedCalendars(settings.subscribedCalendars + calendar)
        scope.launch { syncing { sync(calendar) } }
    }

    fun follow(follow: SubscribedCalendar.Store) {
        scope.launch { store.followStore(follow) }
    }

    fun unsubscribe(calendar: SubscribedCalendar, onForgotten: (RemovedSubscription) -> Unit = {}) {
        val position = settings.subscribedCalendars.indexOf(calendar)
        if (calendar !is SubscribedCalendar.Store) settings.changeSubscribedCalendars(settings.subscribedCalendars - calendar)
        settings.changeCalendarSyncState(calendar, null)
        scope.launch { onForgotten(RemovedSubscription(position, running.withLock { store.forgetCalendar(calendar) })) }
    }

    suspend fun restore(removed: RemovedSubscription) {
        val calendar = removed.forgotten.calendar
        if (calendar in settings.subscribedCalendars) return
        running.withLock { store.restoreCalendar(removed.forgotten) }
        if (calendar is SubscribedCalendar.Store) return
        val subscribed = settings.subscribedCalendars
        settings.changeSubscribedCalendars(subscribed.toMutableList().apply { add(removed.position.coerceIn(0, subscribed.size), calendar) })
        syncing { sync(calendar) }
    }

    fun unhide(source: EventSource.Calendar) {
        scope.launch {
            syncing {
                store.unhideCalendarEvent(source)
                if (source.calendar is SubscribedCalendar.Store || source.calendar in settings.subscribedCalendars) sync(source.calendar)
            }
        }
    }

    fun colorOf(source: EventSource): Int? = ((source as? EventSource.Calendar)?.calendar as? SubscribedCalendar.OnDevice)?.let { deviceCalendarColors[it] }

    private suspend fun syncing(block: suspend () -> Unit) = running.withLock {
        syncing = true
        try {
            block()
            lastSyncedAt = clock.now()
        } finally {
            syncing = false
        }
    }

    private suspend fun sync(calendar: SubscribedCalendar, onlyDueEvents: Boolean = false) {
        val attemptedAt = clock.now()
        var unread = 0
        var name = settings.calendarSyncStates[calendar]?.name
        var retryNotBefore: Instant? = null
        val loaded = loadCatching {
            try {
                when (calendar) {
                    is SubscribedCalendar.Link -> name = syncLink(calendar) ?: name
                    is SubscribedCalendar.OnDevice -> syncPhoneCalendar(calendar)
                    is SubscribedCalendar.Store -> unread = followedStores.sync(calendar, onlyDueEvents)
                }
            } catch (failed: EventException) {
                retryNotBefore = failed.retryNotBefore
                throw failed
            } catch (failed: SmallsyncException) {
                retryNotBefore = failed.retryNotBefore
                throw failed
            }
        }
        val failure = when {
            loaded is LoadState.Failed -> loaded.message
            unread == 1 -> "Couldn't read 1 event"
            unread > 1 -> "Couldn't read $unread events"
            else -> null
        }
        val isStillSubscribed = calendar is SubscribedCalendar.Store || calendar in settings.subscribedCalendars
        val state = CalendarSyncState(calendar, attemptedAt, retryNotBefore, failure, name)
        settings.changeCalendarSyncState(calendar, state.takeIf { isStillSubscribed })
    }

    private suspend fun syncLink(link: SubscribedCalendar.Link): String? {
        when (val answer = withContext(Dispatchers.Default) { links.read(link, syncedDays(), readOptions()) }) {
            is CalendarLinkAnswer.ICalendar -> {
                store.syncCalendar(link, answer.contents.entries)
                return answer.contents.name
            }
            CalendarLinkAnswer.OpenEvntIndex -> {
                store.keepFollowedEventsAsOwn(link)
                settings.changeSubscribedCalendars(settings.subscribedCalendars - link)
            }
            CalendarLinkAnswer.SmallsyncStore -> {
                store.followStore(SubscribedCalendar.Store.of(link.url))
                settings.changeSubscribedCalendars(settings.subscribedCalendars - link)
            }
        }
        return null
    }

    private suspend fun syncPhoneCalendar(calendar: SubscribedCalendar.OnDevice) {
        val device = deviceCalendars?.takeIf { it.hasPermission() } ?: return
        val zone = settings.timeZone
        val within = syncedDays()
        device.list().firstOrNull { it.id == calendar.calendarId }?.color?.let { deviceCalendarColors[calendar] = it }
        val entries = device.read(
            calendar.calendarId,
            within.start.atStartOfDayIn(zone),
            within.endInclusive.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone),
            readOptions(),
        )
        store.syncCalendar(calendar, entries)
    }

    private fun syncedDays(): ClosedRange<LocalDate> {
        val today = clock.todayIn(settings.timeZone)
        return today.minus(SYNCED_DAYS_BEFORE_TODAY, DateTimeUnit.DAY)..today.plus(SYNCED_DAYS_AFTER_TODAY, DateTimeUnit.DAY)
    }

    private fun readOptions() = ConvertOptions(language = settings.contentLanguage, timeZoneId = settings.timeZone.id)
}
