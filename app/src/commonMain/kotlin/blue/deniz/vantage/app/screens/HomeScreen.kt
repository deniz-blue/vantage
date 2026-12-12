package blue.deniz.vantage.app.screens

import androidx.compose.ui.platform.LocalUriHandler
import blue.deniz.vantage.ui.growsIntoEventPage
import blue.deniz.vantage.ui.LoadingSpinner
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import blue.deniz.vantage.app.collectAcrossSession
import blue.deniz.vantage.app.AppState
import blue.deniz.vantage.app.EventCardStyle
import blue.deniz.vantage.app.HomeTile
import blue.deniz.vantage.app.offersAndroidAppTile
import blue.deniz.vantage.app.EventsView
import blue.deniz.vantage.app.Route
import blue.deniz.vantage.ui.ListPlaceholder
import blue.deniz.vantage.app.ui.shortLabel
import blue.deniz.vantage.ui.AppIcons
import blue.deniz.vantage.app.ui.AgendaEventCard
import blue.deniz.vantage.app.ui.EventCard
import blue.deniz.vantage.app.ui.EventPosterCard
import blue.deniz.vantage.app.ui.EventTicketCard
import blue.deniz.vantage.ui.LocalTabBarHeight
import blue.deniz.vantage.ui.backdropSource
import blue.deniz.vantage.ui.LocalBackdrop
import blue.deniz.vantage.ui.ContentUnderOverlay
import blue.deniz.vantage.ui.FailureRow
import blue.deniz.vantage.ui.Icon
import blue.deniz.vantage.ui.IconButton
import blue.deniz.vantage.ui.ListRow
import blue.deniz.vantage.ui.Radius
import blue.deniz.vantage.ui.ScreenHeader
import blue.deniz.vantage.ui.SectionTitle
import blue.deniz.vantage.ui.Spacing
import blue.deniz.vantage.ui.Text
import blue.deniz.vantage.core.AppSchemes
import blue.deniz.vantage.core.TimeFilter
import blue.deniz.vantage.core.coordinates
import blue.deniz.vantage.core.EventFeed
import blue.deniz.vantage.core.EventsLink
import blue.deniz.vantage.core.ResolvedEvent
import blue.deniz.vantage.core.WeatherCondition
import blue.deniz.vantage.core.WeatherForecast
import blue.deniz.vantage.core.upcomingAt
import blue.deniz.vantage.storage.EventListQuery
import io.ktor.http.parseUrl
import kotlin.math.roundToInt
import kotlinx.datetime.format.DayOfWeekNames
import androidx.compose.ui.graphics.Color
import blue.deniz.vantage.app.ui.InclusionFilter
import blue.deniz.vantage.ui.ContentMaxWidth
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.clickable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import blue.deniz.vantage.app.NamedPlace
import blue.deniz.vantage.core.Place
import blue.deniz.vantage.ui.Card
import blue.deniz.vantage.app.ui.UNTITLED_EVENT
import blue.deniz.vantage.app.ui.translatedName
import blue.deniz.vantage.core.nextOccurrenceAt
import blue.deniz.vantage.core.ongoingRange
import kotlinx.datetime.LocalTime
import directory.evnt.PartialDate
import kotlin.time.Instant

private val WEATHER_ICON_SIZE = 40.dp
private const val WEATHER_DAYS_SHOWN = 3
internal const val ANDROID_EARLY_ACCESS_URL = "https://${AppSchemes.WEB_HOST}/android"

internal fun HomeTile.title(tagNames: Map<String, String>): String = when (this) {
    is HomeTile.UpcomingEvents -> tagIds.mapNotNull(tagNames::get).sorted().let { names ->
        if (names.isEmpty()) "Upcoming Events" else "Upcoming in ${names.joinToString()}"
    }
    is HomeTile.Weather -> weatherTitle(place)
    is HomeTile.AtAGlance -> "At a Glance"
    is HomeTile.AndroidApp -> "Vantage for Android"
    is HomeTile.Feed -> "From ${feedName(feed)}"
}

private fun weatherTitle(place: NamedPlace?) = place?.let { "Weather in ${it.name}" } ?: "Weather"

private fun feedName(feed: EventFeed) = when (feed) {
    is EventFeed.OpenEvntIndex -> parseUrl(feed.url)?.host?.removePrefix("www.") ?: feed.url
    is EventFeed.AtRepository -> "@${feed.repo}"
}

@Composable
fun HomeScreen(state: AppState) {
    val tiles = state.settings.homeTiles.filter { offersAndroidAppTile || it !is HomeTile.AndroidApp }
    var weatherPlaceFor by rememberSaveable { mutableStateOf<String?>(null) }
    var choosingMyLocation by rememberSaveable { mutableStateOf(false) }

    val tags = collectAcrossSession("tags", null) { state.store.observeTags() }.orEmpty()
    val tagNames = tags.associate { it.id to it.name }

    Box(Modifier.fillMaxSize()) {
        ContentUnderOverlay(
            overlay = {
                ScreenHeader("Home", actions = {
                    IconButton(AppIcons.Rss, "Browse a Feed", onClick = { state.openChooseFeedSheet() })
                    IconButton(AppIcons.Plus, "New", onClick = { state.openNewEntrySheet() })
                })
            },
            modifier = Modifier.fillMaxSize(),
        ) { headerHeight ->
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val spaceBesideColumn = ((maxWidth - ContentMaxWidth) / 2).coerceAtLeast(0.dp)
                LazyColumn(
                    Modifier.fillMaxSize().backdropSource(LocalBackdrop.current),
                    contentPadding = PaddingValues(top = headerHeight, bottom = Spacing.md + LocalTabBarHeight.current),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    items(tiles, key = { it.id }) { tile ->
                        Column(Modifier.widthIn(max = ContentMaxWidth).fillMaxWidth().animateItem().animateContentSize()) {
                            when (tile) {
                                is HomeTile.UpcomingEvents -> UpcomingEventsTile(state, tile, tile.title(tagNames), spaceBesideColumn)
                                is HomeTile.Weather -> WeatherTile(state, tile, onChoosePlace = { weatherPlaceFor = tile.id })
                                is HomeTile.AtAGlance -> AtAGlanceTile(state, tile.title(tagNames), onChooseMyLocation = { choosingMyLocation = true })
                                is HomeTile.AndroidApp -> AndroidAppTile(tile.title(tagNames))
                                is HomeTile.Feed -> FeedTile(state, tile, tile.title(tagNames), spaceBesideColumn)
                            }
                        }
                    }
                    if (tiles.isEmpty()) {
                        item(key = "add") {
                            ListRow(
                                "Add Tile",
                                Modifier.widthIn(max = ContentMaxWidth).fillMaxWidth(),
                                icon = AppIcons.Plus,
                                onClick = { state.navigator.open(Route.HomeSettings) },
                            )
                        }
                    }
                }
            }
        }
    }

    WeatherPlaceSheet(state, weatherPlaceFor, onDismiss = { weatherPlaceFor = null })
    MyLocationSheet(state, choosingMyLocation, onDismiss = { choosingMyLocation = false })
}

@Composable
private fun AtAGlanceTile(state: AppState, title: String, onChooseMyLocation: () -> Unit) {
    val marks = rememberLoadedCalendarMarks(state)
    val formatting = state.formatting
    val now = state.now
    val today = state.today
    val periods = remember(marks, formatting, now) { marks?.let { formatting.periodSpans(it.periodsAt(now)) } }.orEmpty()
    val query = remember(state.listsSplitAt) {
        EventListQuery(from = state.listsSplitAt, order = EventListQuery.Order.Start, limit = GLANCE_EVENTS_READ)
    }
    val events = collectAcrossSession("at a glance", query) { state.store.observeList(query) }.orEmpty()
    val timeOfDayForDayOnlyStarts = state.settings.timeOfDayDayOnlyEventsBecomeOngoing
    val (ongoing, upcoming) = remember(events, now, timeOfDayForDayOnlyStarts) { ongoingAndUpcoming(events, now, timeOfDayForDayOnlyStarts) }
    TileHeader(title)
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        if (periods.isNotEmpty()) {
            Column(Modifier.padding(horizontal = Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                for (span in periods) {
                    PeriodDayRow(span.item.label, span.dayNumberOf(today), span.dayCount) {
                        state.openMarkSheet(MarkSheetTarget(MarkKind.Period, span.item.id))
                    }
                }
            }
        }
        WeatherAt(state, rememberWeatherPlace(state, chosen = null), "Set My Location", onChooseMyLocation)
        if (ongoing.isNotEmpty() || upcoming.isNotEmpty()) {
            Column(Modifier.padding(horizontal = Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                for (event in ongoing) {
                    AgendaEventCard(
                        event,
                        formatting,
                        state.preferredLanguages,
                        now,
                        Modifier.growsIntoEventPage(event.id),
                        onClick = event.id?.let { id -> { state.openEvent(id, fromCard = true) } },
                        onLongClick = { state.openActionsSheet(event) },
                        accentColor = state.calendars.colorOf(event.source)?.let(::Color),
                    )
                }
                for (event in upcoming) GlanceEventRow(state, event, now)
            }
        }
    }
}

private const val GLANCE_EVENTS_READ = 20
private const val GLANCE_UPCOMING_SHOWN = 2

private fun ongoingAndUpcoming(
    events: List<ResolvedEvent>,
    now: Instant,
    timeOfDayForDayOnlyStarts: LocalTime,
): Pair<List<ResolvedEvent>, List<ResolvedEvent>> {
    val dated = events.mapNotNull { event -> event.data?.nextOccurrenceAt(now)?.ongoingRange(timeOfDayForDayOnlyStarts)?.let { event to it } }
    val (ongoing, upcoming) = dated.partition { (_, range) -> now in range }
    return ongoing.map { it.first } to upcoming.sortedBy { it.second.start }.take(GLANCE_UPCOMING_SHOWN).map { it.first }
}

@Composable
private fun GlanceEventRow(state: AppState, event: ResolvedEvent, now: Instant) {
    val formatting = state.formatting
    val start = remember(event.data, now) { event.data?.nextOccurrenceAt(now)?.start }
    val startText = start?.let { listOfNotNull(formatting.formatShortDay(it), (it as? PartialDate.Time)?.let(formatting::formatTime)).joinToString(" · ") }
    Card(
        Modifier.fillMaxWidth().growsIntoEventPage(event.id),
        onClick = event.id?.let { id -> { state.openEvent(id, fromCard = true) } },
        onLongClick = { state.openActionsSheet(event) },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(event.data?.translatedName(state.preferredLanguages) ?: UNTITLED_EVENT, Modifier.weight(1f), maxLines = 1, style = MaterialTheme.typography.bodyLarge)
            startText?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, style = MaterialTheme.typography.labelLarge) }
        }
    }
}

@Composable
private fun AndroidAppTile(title: String) {
    val uriHandler = LocalUriHandler.current
    TileHeader(title)
    ListRow(
        "Get Early Access",
        icon = AppIcons.Smartphone,
        supporting = "Install Vantage from Google Play",
        onClick = { uriHandler.openUri(ANDROID_EARLY_ACCESS_URL) },
    )
}

@Composable
private fun TileHeader(title: String, action: Pair<String, () -> Unit>? = null) {
    Row(
        Modifier.fillMaxWidth().padding(start = Spacing.md, end = Spacing.xs, top = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SectionTitle(title, Modifier.weight(1f).padding(vertical = Spacing.sm))
        action?.let { (label, onClick) -> TextButton(onClick = onClick) { Text(label) } }
    }
}

@Composable
private fun TileMessage(text: String) {
    ListPlaceholder(text, Modifier.padding(horizontal = Spacing.md))
}

private fun Modifier.extendPastSides(by: Dp) = layout { measurable, constraints ->
    val extra = by.roundToPx()
    if (extra == 0 || !constraints.hasBoundedWidth) {
        val placeable = measurable.measure(constraints)
        return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
    val placeable = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + 2 * extra, maxWidth = constraints.maxWidth + 2 * extra))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
}

@Composable
private fun TileEvents(
    state: AppState,
    events: List<ResolvedEvent>,
    layout: EventCardStyle,
    spaceBesideColumn: Dp,
    open: (ResolvedEvent) -> (() -> Unit)?,
    actions: (ResolvedEvent) -> (() -> Unit)? = { event -> { state.openActionsSheet(event) } },
) {
    val formatting = state.formatting
    val tagsByEvent = collectAcrossSession("tags by event", null) { state.store.observeTagsByEvent() }.orEmpty()
    val unseenDifferences = collectAcrossSession("unseen differences", null) { state.store.observeUnseenDifferences() }.orEmpty()
    if (layout == EventCardStyle.Posters || layout == EventCardStyle.Tickets) {
        val now = state.now
        val row = rememberLazyListState()
        LazyRow(
            Modifier.extendPastSides(spaceBesideColumn),
            state = row,
            contentPadding = PaddingValues(horizontal = Spacing.md + spaceBesideColumn),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            flingBehavior = rememberSnapFlingBehavior(row, SnapPosition.Start),
        ) {
            items(events, key = { it.id ?: it.hashCode() }) { event ->
                val changeLabel = unseenDifferences[event.id]?.shortLabel()
                when (layout) {
                    EventCardStyle.Posters -> EventPosterCard(event, formatting, state.preferredLanguages, now, Modifier.growsIntoEventPage(event.id), onClick = open(event), onLongClick = actions(event), changeLabel = changeLabel)
                    else -> EventTicketCard(event, formatting, state.preferredLanguages, now, Modifier.growsIntoEventPage(event.id), onClick = open(event), onLongClick = actions(event), changeLabel = changeLabel)
                }
            }
        }
        return
    }
    Column(Modifier.padding(horizontal = Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        val now = state.now
        for (event in events) {
            if (layout == EventCardStyle.Agenda) AgendaEventCard(
                event,
                formatting,
                state.preferredLanguages,
                now,
                Modifier.growsIntoEventPage(event.id),
                onClick = open(event),
                onLongClick = actions(event),
                tags = tagsByEvent[event.id].orEmpty(),
                changeLabel = unseenDifferences[event.id]?.shortLabel(),
                accentColor = state.calendars.colorOf(event.source)?.let(::Color),
            )
            else EventCard(
                event,
                formatting,
                state.preferredLanguages,
                Modifier.growsIntoEventPage(event.id),
                onClick = open(event),
                onOpenActions = actions(event),
                tags = tagsByEvent[event.id].orEmpty(),
                changeLabel = unseenDifferences[event.id]?.shortLabel(),
                accentColor = state.calendars.colorOf(event.source)?.let(::Color),
            )
        }
    }
}

@Composable
private fun UpcomingEventsTile(state: AppState, tile: HomeTile.UpcomingEvents, title: String, spaceBesideColumn: Dp) {
    val query = remember(tile.count, tile.tagIds, state.listsSplitAt) {
        EventListQuery(from = state.listsSplitAt, anyTagIds = tile.tagIds, order = EventListQuery.Order.Start, limit = tile.count)
    }
    val upcoming = collectAcrossSession("upcoming ${tile.id}", query) { state.store.observeList(query) }
    TileHeader(title, "See All" to {
        state.myEventsFilters.time = TimeFilter.Future
        state.myEventsFilters.tags = InclusionFilter(only = tile.tagIds.toSet())
        state.openMyEvents(EventsView.List)
    })
    val events = upcoming ?: return
    if (events.isEmpty()) {
        TileMessage("Nothing coming up")
        return
    }
    TileEvents(
        state,
        events,
        tile.layout,
        spaceBesideColumn,
        open = { event -> event.id?.let { id -> { state.openEvent(id, fromCard = true) } } },
    )
}

@Composable
private fun FeedTile(state: AppState, tile: HomeTile.Feed, title: String, spaceBesideColumn: Dp) {
    var attempt by remember { mutableIntStateOf(0) }
    val loaded by produceLoadState(tile.feed, attempt, last = { state.feeds.lastReadEvents(tile.feed) }) {
        state.feeds.readEvents(tile.feed)
    }
    TileHeader(title, "See All" to { state.navigator.open(Route.Feed(tile.feed)) })
    TileLoadState(loaded, onRetry = { attempt++ }) { listing ->
        val events = listing.upcomingAt(state.listsSplitAt).take(tile.count)
        if (events.isEmpty()) {
            TileMessage("Nothing coming up")
        } else {
            TileEvents(state, events, tile.layout, spaceBesideColumn, open = { event ->
                EventsLink.intentFor(event.source)?.let { intent -> { state.navigator.open(Route.EventFromLink(intent)) } }
            })
        }
    }
}

@Composable
private fun <T> TileLoadState(loaded: LoadState<T>, onRetry: () -> Unit, ready: @Composable (T) -> Unit) {
    AnimatedContent(
        loaded,
        contentKey = { it::class },
        transitionSpec = { fadeIn(tween(220, delayMillis = 90)) togetherWith fadeOut(tween(90)) using null },
    ) { shown ->
        Column {
            when (shown) {
                LoadState.Loading -> LoadingSpinner()
                is LoadState.Failed -> FailureRow(shown.message, onRetry, Modifier.padding(horizontal = Spacing.md))
                is LoadState.Ready -> ready(shown.value)
            }
        }
    }
}

private fun conditionLabel(condition: WeatherCondition) = when (condition) {
    WeatherCondition.Clear -> "Clear"
    WeatherCondition.PartlyCloudy -> "Partly Cloudy"
    WeatherCondition.Cloudy -> "Cloudy"
    WeatherCondition.Fog -> "Fog"
    WeatherCondition.Drizzle -> "Drizzle"
    WeatherCondition.Rain -> "Rain"
    WeatherCondition.Snow -> "Snow"
    WeatherCondition.Thunderstorm -> "Thunderstorm"
    WeatherCondition.Unknown -> "Unknown"
}

private fun conditionIcon(condition: WeatherCondition, isDay: Boolean = true) = when (condition) {
    WeatherCondition.Clear -> if (isDay) AppIcons.Sunny else AppIcons.ClearNight
    WeatherCondition.PartlyCloudy -> if (isDay) AppIcons.PartlyCloudy else AppIcons.PartlyCloudyNight
    WeatherCondition.Cloudy -> AppIcons.Cloudy
    WeatherCondition.Fog -> AppIcons.Fog
    WeatherCondition.Drizzle -> AppIcons.Drizzle
    WeatherCondition.Rain -> AppIcons.Rain
    WeatherCondition.Snow -> AppIcons.Snow
    WeatherCondition.Thunderstorm -> AppIcons.Thunderstorm
    WeatherCondition.Unknown -> AppIcons.Thermometer
}

private fun degrees(value: Double) = "${value.roundToInt()}°"

@Composable
private fun WeatherTile(state: AppState, tile: HomeTile.Weather, onChoosePlace: () -> Unit) {
    val place = rememberWeatherPlace(state, tile.place)
    TileHeader(weatherTitle((place as? LoadState.Ready)?.value))
    WeatherAt(state, place, "Choose a Place", onChoosePlace)
}

@Composable
private fun rememberWeatherPlace(state: AppState, chosen: NamedPlace?): LoadState<NamedPlace?> {
    val zoneId = state.settings.timeZone.id
    val known = chosen ?: state.settings.myLocation
    val place by produceState<LoadState<NamedPlace?>>(
        known?.let { LoadState.Ready(it) }
            ?: state.places.lastCityOfTimeZone(zoneId)?.toNamedPlace()?.let { LoadState.Ready(it) }
            ?: LoadState.Loading,
        zoneId,
        known,
    ) {
        value = if (known != null) LoadState.Ready(known) else loadCatching { state.places.cityOfTimeZone(zoneId)?.toNamedPlace() }
    }
    return place
}

@Composable
private fun WeatherAt(state: AppState, place: LoadState<NamedPlace?>, placeholder: String, onChoosePlace: () -> Unit) {
    val found = (place as? LoadState.Ready)?.value
    if (found == null) {
        if (place is LoadState.Loading) LoadingSpinner() else WeatherPlaceholder(placeholder, onChoosePlace)
        return
    }
    var attempt by remember { mutableIntStateOf(0) }
    val loaded by produceLoadState(found.latitude, found.longitude, attempt, last = { state.weather.lastForecastFor(found.latitude, found.longitude) }) {
        state.weather.forecastFor(found.latitude, found.longitude)
    }
    TileLoadState(loaded, onRetry = { attempt++ }) { WeatherSummary(it) }
}

private fun Place.toNamedPlace() = coordinates?.let { NamedPlace(name, it.latitude, it.longitude) }

@Composable
private fun WeatherPlaceholder(label: String, onChoosePlace: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.md)
            .clip(RoundedCornerShape(Radius.md))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(onClick = onChoosePlace)
            .padding(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Icon(AppIcons.Thermometer, size = WEATHER_ICON_SIZE, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun WeatherSummary(forecast: WeatherForecast) {
    val today = forecast.days.firstOrNull()
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.md)
            .clip(RoundedCornerShape(Radius.md))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Icon(conditionIcon(forecast.current.condition, forecast.current.isDay), size = WEATHER_ICON_SIZE, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(degrees(forecast.current.temperature), style = MaterialTheme.typography.headlineMedium)
            Text(
                listOfNotNull(
                    conditionLabel(forecast.current.condition),
                    today?.let { "${degrees(it.low)} to ${degrees(it.high)}" },
                ).joinToString(" · "),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        for (day in forecast.days.drop(1).take(WEATHER_DAYS_SHOWN)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(DayOfWeekNames.ENGLISH_ABBREVIATED.names[day.date.dayOfWeek.ordinal], style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.padding(top = Spacing.xs))
                Icon(conditionIcon(day.condition), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(degrees(day.high), style = MaterialTheme.typography.labelMedium)
                Text(degrees(day.low), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
