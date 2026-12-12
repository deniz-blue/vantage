package blue.deniz.vantage.app.screens

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import blue.deniz.vantage.app.AppState
import blue.deniz.vantage.app.EventsView
import blue.deniz.vantage.app.collectAcrossSession
import blue.deniz.vantage.app.ui.translatedName
import blue.deniz.vantage.core.EventOrder
import blue.deniz.vantage.core.TimeFilter
import blue.deniz.vantage.core.idsOfOtherEventsAt
import blue.deniz.vantage.storage.EventListQuery
import blue.deniz.vantage.storage.eventsMatching
import blue.deniz.vantage.ui.ContentUnderOverlay
import blue.deniz.vantage.ui.FloatingControls
import blue.deniz.vantage.ui.FloatingHeader
import blue.deniz.vantage.ui.Spacing
import directory.evnt.Venue

@Composable
internal fun rememberOtherEventIdsAt(state: AppState, venue: Venue, viewedEventId: String?): Set<String> {
    val library = collectAcrossSession("all events", null) { state.store.observeList() }.orEmpty()
    return remember(library, venue, viewedEventId) { library.idsOfOtherEventsAt(venue, viewedEventId) }
}

@Composable
fun OtherEventsAtVenueScreen(state: AppState, venue: Venue, viewedEventId: String?) {
    val ids = rememberOtherEventIdsAt(state, venue, viewedEventId)
    val events = remember(ids) { state.store.eventsMatching(EventListQuery(ids = ids)) }
    val actions = remember(state) { StoredEventCardActions(state) }
    val title = venue.translatedName(state.preferredLanguages) ?: "Other events here"
    ContentUnderOverlay(
        overlay = {
            if (actions.isSelecting) {
                FloatingControls(backdrop = false) { EventSelectionBar(state, ids.toList(), EventListQuery.Order.Start) }
            } else {
                FloatingControls { FloatingHeader(title, onBack = { state.navigator.goBack() }) }
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) { overlayHeight ->
        EventsViewContent(
            state = state,
            screen = "events at $venue",
            view = EventsView.List,
            events = events,
            search = "",
            time = TimeFilter.All,
            order = EventOrder.Start,
            actions = actions,
            topPadding = overlayHeight,
            bottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + Spacing.md,
        )
    }
}
