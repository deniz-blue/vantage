package blue.deniz.vantage.app

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import blue.deniz.vantage.ui.TypographyStyle
import blue.deniz.vantage.core.StartReminderSettings
import blue.deniz.vantage.core.CalendarSyncState
import blue.deniz.vantage.core.SubscribedCalendar
import kotlinx.datetime.IllegalTimeZoneException
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

const val DEFAULT_CONTENT_LANGUAGE = "en"
val DEFAULT_TIME_OF_DAY_FOR_DAY_ONLY_STARTS = LocalTime(9, 0)
private const val CONTENT_LANGUAGE_KEY = "contentLanguage"
private const val TIME_ZONE_KEY = "timeZone"
private const val HOME_TILES_KEY = "homeTiles"
private const val SUBSCRIBED_CALENDARS_KEY = "subscribedCalendars"
private const val TEST_EVENTS_SHOWN_KEY = "testEventsShown"
private const val NOTIFIES_ABOUT_CHANGES_KEY = "notifiesAboutChanges"
private const val START_REMINDER_LEADS_KEY = "startReminderLeadMinutes"
private const val DAY_ONLY_START_REMINDER_TIME_KEY = "dayOnlyStartReminderTime"
private const val SHOWS_ONGOING_EVENT_KEY = "showsOngoingEvent"
private const val COPIES_EVENTS_TO_PHONE_CALENDAR_KEY = "copiesEventsToPhoneCalendar"
private const val THEME_ACCENT_KEY = "themeAccent"
private const val MY_LOCATION_KEY = "myLocation"
private const val SETUP_FINISHED_KEY = "setupFinished"
private const val CALENDAR_SYNC_STATES_KEY = "calendarSyncStates"
private const val EVENTS_VIEW_KEY_PREFIX = "eventsView."
private const val FONT_SIZE_KEY_PREFIX = "fontSize."
private val subscribedCalendarsJson = ListSerializer(SubscribedCalendar.serializer())
private val calendarSyncStatesJson = ListSerializer(CalendarSyncState.serializer())

enum class ThemeAccent(val storedName: String) {
    Purple("purple"),
    Pink("pink"),
    Blue("blue"),
    Green("green"),
    Orange("orange"),
    Wallpaper("wallpaper"),
}

interface KeyValueStorage {
    fun read(key: String): String?
    fun write(key: String, value: String?)
    fun keys(): Set<String>
}

private val PORTABLE_KEYS = setOf(
    CONTENT_LANGUAGE_KEY,
    TIME_ZONE_KEY,
    HOME_TILES_KEY,
    SUBSCRIBED_CALENDARS_KEY,
    THEME_ACCENT_KEY,
    MY_LOCATION_KEY,
)

private fun isPortableKey(key: String) =
    key in PORTABLE_KEYS || key.startsWith(EVENTS_VIEW_KEY_PREFIX) || key.startsWith(FONT_SIZE_KEY_PREFIX)

@Stable
class AppSettings(private val storage: KeyValueStorage, timeZoneAtStart: TimeZone) {
    var detectedTimeZone by mutableStateOf(timeZoneAtStart)
        private set
    var contentLanguage by mutableStateOf(DEFAULT_CONTENT_LANGUAGE)
        private set
    val preferredLanguages get() = listOf(contentLanguage, DEFAULT_CONTENT_LANGUAGE).distinct()
    var chosenTimeZone by mutableStateOf<TimeZone?>(null)
        private set
    val timeZone get() = chosenTimeZone ?: detectedTimeZone
    var homeTiles by mutableStateOf(DEFAULT_HOME_TILES)
        private set
    var subscribedCalendars by mutableStateOf(emptyList<SubscribedCalendar>())
        private set
    var calendarSyncStates by mutableStateOf(emptyMap<SubscribedCalendar, CalendarSyncState>())
        private set
    var testEventsShown by mutableStateOf(false)
        private set
    var notifiesAboutChanges by mutableStateOf(false)
        private set
    var startReminders by mutableStateOf(StartReminderSettings(emptySet(), null))
        private set
    var showsOngoingEvent by mutableStateOf(false)
        private set
    val timeOfDayDayOnlyEventsBecomeOngoing get() = startReminders.timeOfDayForDayOnlyStarts ?: DEFAULT_TIME_OF_DAY_FOR_DAY_ONLY_STARTS
    var copiesEventsToPhoneCalendar by mutableStateOf(false)
        private set
    val anyNotificationsOn
        get() = notifiesAboutChanges || showsOngoingEvent ||
            startReminders.leadsBeforeStart.isNotEmpty() || startReminders.timeOfDayForDayOnlyStarts != null
    var themeAccent by mutableStateOf(ThemeAccent.Purple)
        private set
    var myLocation by mutableStateOf<NamedPlace?>(null)
        private set
    var setupFinished by mutableStateOf(false)
        private set
    var fontSizes by mutableStateOf(emptyMap<TypographyStyle, Int>())
        private set
    private val eventsViews = mutableStateMapOf<String, EventsView>()

    init {
        readStoredValues()
    }

    private fun readStoredValues() {
        contentLanguage = storage.read(CONTENT_LANGUAGE_KEY) ?: DEFAULT_CONTENT_LANGUAGE
        chosenTimeZone = storage.read(TIME_ZONE_KEY)?.let(::timeZoneOrNull)
        homeTiles = storage.read(HOME_TILES_KEY)?.let(::homeTilesOfJson) ?: DEFAULT_HOME_TILES
        subscribedCalendars = storage.read(SUBSCRIBED_CALENDARS_KEY)?.let(::subscribedCalendarsOfJson).orEmpty()
        calendarSyncStates = storage.read(CALENDAR_SYNC_STATES_KEY)?.let(::calendarSyncStatesOfJson).orEmpty().associateBy { it.calendar }
        testEventsShown = storage.read(TEST_EVENTS_SHOWN_KEY) == "true"
        notifiesAboutChanges = storage.read(NOTIFIES_ABOUT_CHANGES_KEY) == "true"
        startReminders = StartReminderSettings(
            leadsBeforeStart = storage.read(START_REMINDER_LEADS_KEY)?.let(::leadsOfStored).orEmpty(),
            timeOfDayForDayOnlyStarts = storage.read(DAY_ONLY_START_REMINDER_TIME_KEY)?.let(::localTimeOrNull),
        )
        showsOngoingEvent = storage.read(SHOWS_ONGOING_EVENT_KEY) == "true"
        copiesEventsToPhoneCalendar = storage.read(COPIES_EVENTS_TO_PHONE_CALENDAR_KEY) == "true"
        themeAccent = ThemeAccent.entries.find { it.storedName == storage.read(THEME_ACCENT_KEY) } ?: ThemeAccent.Purple
        myLocation = storage.read(MY_LOCATION_KEY)?.let(::namedPlaceOfJson)
        setupFinished = storage.read(SETUP_FINISHED_KEY) == "true"
        fontSizes = TypographyStyle.entries.mapNotNull { style -> storage.read(FONT_SIZE_KEY_PREFIX + style.name)?.toIntOrNull()?.let { style to it } }.toMap()
        eventsViews.clear()
    }

    fun portableValues(): Map<String, String> {
        val values = storage.keys().filter(::isPortableKey).mapNotNull { key -> storage.read(key)?.let { key to it } }.toMap()
        val links = subscribedCalendars.filterNot { it is SubscribedCalendar.OnDevice }
        return if (links.isEmpty()) values - SUBSCRIBED_CALENDARS_KEY
        else values + (SUBSCRIBED_CALENDARS_KEY to Json.encodeToString(subscribedCalendarsJson, links))
    }

    fun replacePortableValues(values: Map<String, String>) {
        values.filterKeys(::isPortableKey).forEach { (key, value) ->
            if (key == SUBSCRIBED_CALENDARS_KEY) addSubscribedCalendarsOf(value) else storage.write(key, value)
        }
        readStoredValues()
    }

    private fun addSubscribedCalendarsOf(json: String) {
        val added = subscribedCalendarsOfJson(json).orEmpty().filterNot { it is SubscribedCalendar.OnDevice }
        changeSubscribedCalendars((subscribedCalendars + added).distinct())
    }

    fun eventsViewOf(screen: String, default: EventsView): EventsView =
        (eventsViews[screen] ?: EventsView.entries.find { it.storedName == storage.read(EVENTS_VIEW_KEY_PREFIX + screen) })
            ?.takeIf { it in eventsViewsOn(screen) } ?: default

    fun changeEventsView(screen: String, view: EventsView) {
        eventsViews[screen] = view
        storage.write(EVENTS_VIEW_KEY_PREFIX + screen, view.storedName)
    }

    fun changeFontSize(style: TypographyStyle, size: Int?) {
        fontSizes = if (size == null) fontSizes - style else fontSizes + (style to size)
        storage.write(FONT_SIZE_KEY_PREFIX + style.name, size?.toString())
    }

    fun changeMyLocation(place: NamedPlace?) {
        myLocation = place
        storage.write(MY_LOCATION_KEY, place?.let(::namedPlaceToJson))
    }

    fun changeThemeAccent(accent: ThemeAccent) {
        themeAccent = accent
        storage.write(THEME_ACCENT_KEY, accent.storedName.takeIf { accent != ThemeAccent.Purple })
    }

    fun changeContentLanguage(code: String) {
        contentLanguage = code
        storage.write(CONTENT_LANGUAGE_KEY, code.takeIf { it != DEFAULT_CONTENT_LANGUAGE })
    }

    fun detectTimeZone(zone: TimeZone) {
        detectedTimeZone = zone
    }

    fun changeTimeZone(zone: TimeZone) {
        chosenTimeZone = zone.takeIf { it != detectedTimeZone }
        storage.write(TIME_ZONE_KEY, chosenTimeZone?.id)
    }

    fun changeHomeTiles(tiles: List<HomeTile>) {
        homeTiles = tiles
        storage.write(HOME_TILES_KEY, homeTilesToJson(tiles))
    }

    fun changeSubscribedCalendars(calendars: List<SubscribedCalendar>) {
        subscribedCalendars = calendars
        storage.write(SUBSCRIBED_CALENDARS_KEY, Json.encodeToString(subscribedCalendarsJson, calendars).takeIf { calendars.isNotEmpty() })
    }

    fun changeCalendarSyncState(calendar: SubscribedCalendar, state: CalendarSyncState?) {
        calendarSyncStates = if (state == null) calendarSyncStates - calendar else calendarSyncStates + (calendar to state)
        val json = Json.encodeToString(calendarSyncStatesJson, calendarSyncStates.values.toList())
        storage.write(CALENDAR_SYNC_STATES_KEY, json.takeIf { calendarSyncStates.isNotEmpty() })
    }

    fun finishSetup() {
        setupFinished = true
        storage.write(SETUP_FINISHED_KEY, "true")
    }

    fun changeTestEventsShown(shown: Boolean) {
        testEventsShown = shown
        storage.write(TEST_EVENTS_SHOWN_KEY, "true".takeIf { shown })
    }

    fun changeNotifiesAboutChanges(notifies: Boolean) {
        notifiesAboutChanges = notifies
        storage.write(NOTIFIES_ABOUT_CHANGES_KEY, "true".takeIf { notifies })
    }

    fun changeStartReminderLeads(leads: Set<Duration>) {
        startReminders = startReminders.copy(leadsBeforeStart = leads)
        storage.write(START_REMINDER_LEADS_KEY, leads.sorted().joinToString(",") { it.inWholeMinutes.toString() }.takeIf { leads.isNotEmpty() })
    }

    fun changeDayOnlyStartReminderTime(time: LocalTime?) {
        startReminders = startReminders.copy(timeOfDayForDayOnlyStarts = time)
        storage.write(DAY_ONLY_START_REMINDER_TIME_KEY, time?.toString())
    }

    fun changeShowsOngoingEvent(shows: Boolean) {
        showsOngoingEvent = shows
        storage.write(SHOWS_ONGOING_EVENT_KEY, "true".takeIf { shows })
    }

    fun changeCopiesEventsToPhoneCalendar(copies: Boolean) {
        copiesEventsToPhoneCalendar = copies
        storage.write(COPIES_EVENTS_TO_PHONE_CALENDAR_KEY, "true".takeIf { copies })
    }
}

private fun timeZoneOrNull(id: String) = try {
    TimeZone.of(id)
} catch (_: IllegalTimeZoneException) {
    null
}

private fun leadsOfStored(text: String) = text.split(",").mapNotNull { it.toLongOrNull()?.minutes }.toSet()

private fun localTimeOrNull(text: String) = try {
    LocalTime.parse(text)
} catch (_: IllegalArgumentException) {
    null
}

private fun calendarSyncStatesOfJson(text: String) = try {
    Json.decodeFromString(calendarSyncStatesJson, text)
} catch (_: SerializationException) {
    null
} catch (_: IllegalArgumentException) {
    null
}

private fun subscribedCalendarsOfJson(text: String) = try {
    Json.decodeFromString(subscribedCalendarsJson, text)
} catch (_: SerializationException) {
    null
} catch (_: IllegalArgumentException) {
    null
}
