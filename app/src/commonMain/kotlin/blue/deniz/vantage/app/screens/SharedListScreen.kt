package blue.deniz.vantage.app.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import blue.deniz.vantage.app.AddedEvent
import blue.deniz.vantage.app.AppState
import blue.deniz.vantage.app.Route
import blue.deniz.vantage.app.rememberShareText
import blue.deniz.vantage.app.ui.UNTITLED_EVENT
import blue.deniz.vantage.app.ui.leastUsedTagColor
import blue.deniz.vantage.app.ui.translatedName
import blue.deniz.vantage.core.EventsLink
import blue.deniz.vantage.core.ResolvedEvent
import blue.deniz.vantage.core.SharedList
import blue.deniz.vantage.core.nextOrLastOccurrenceAt
import blue.deniz.vantage.ui.AppIcons
import blue.deniz.vantage.ui.Button
import blue.deniz.vantage.ui.ContentMaxWidth
import blue.deniz.vantage.ui.Icon
import blue.deniz.vantage.ui.IconButton
import blue.deniz.vantage.ui.IconSize
import blue.deniz.vantage.ui.ListRow
import blue.deniz.vantage.ui.ListSection
import blue.deniz.vantage.ui.ScreenHeader
import blue.deniz.vantage.ui.Spacing
import blue.deniz.vantage.ui.Spinner
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
fun SharedListScreen(state: AppState, list: SharedList) {
    val links = remember(list) { list.events.map { ResolvedEvent.fromEventsLinkIntent(it) ?: ResolvedEvent() } }
    val events = rememberResolvedEvents(state, links)
    val share = rememberShareText()
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }

    fun addToMyEvents() {
        adding = true
        scope.launch {
            val ids = events.mapNotNull { event ->
                when (val added = state.addEvent(event)) {
                    is AddedEvent.Added -> added.id
                    is AddedEvent.AlreadyStored -> added.id
                    is AddedEvent.Failed -> null
                }
            }
            val tags = state.store.observeTags().first()
            val tagId = tags.firstOrNull { it.name.equals(list.name, ignoreCase = true) }?.id ?: state.store.addTag(list.name, leastUsedTagColor(tags))
            state.store.tagEvents(ids, tagId)
            adding = false
            state.showEventsTagged(tagId)
        }
    }

    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        ScreenHeader(
            list.name,
            onBack = { state.navigator.goBack() },
            actions = { IconButton(AppIcons.Share, "Share", onClick = { share(EventsLink.shareLinkTo(list)) }) },
        )
        Column(Modifier.weight(1f).widthIn(max = ContentMaxWidth).verticalScroll(rememberScrollState())) {
            ListSection(Modifier.padding(top = Spacing.sm)) {
                for ((index, event) in events.withIndex()) {
                    SharedListEventRow(state, event, onClick = { state.navigator.open(Route.EventFromLink(list.events[index])) })
                }
            }
        }
        Button(
            "Add to My Events",
            onClick = ::addToMyEvents,
            modifier = Modifier.widthIn(max = ContentMaxWidth).fillMaxWidth().padding(horizontal = Spacing.md, vertical = Spacing.sm).navigationBarsPadding(),
            primary = true,
            busy = adding,
            enabled = !adding && events.any { it.data != null },
        )
    }
}

@Composable
private fun rememberResolvedEvents(state: AppState, links: List<ResolvedEvent>): List<ResolvedEvent> =
    produceState(links.map { state.previews.lastResolved(it) ?: it }, links) {
        for ((index, link) in links.withIndex()) launch {
            val resolved = state.previews.resolve(link)
            value = value.mapIndexed { position, shown -> if (position == index) resolved else shown }
        }
    }.value

@Composable
private fun SharedListEventRow(state: AppState, event: ResolvedEvent, onClick: () -> Unit) {
    val data = event.data
    val day = data?.nextOrLastOccurrenceAt(state.now)?.start?.let(state.formatting::formatShortDay)
    ListRow(
        data?.translatedName(state.preferredLanguages) ?: UNTITLED_EVENT.takeIf { data != null } ?: EventsLink.intentFor(event.source)?.let { it.url ?: it.at } ?: UNTITLED_EVENT,
        supporting = day,
        onClick = onClick,
        leading = {
            when {
                data != null -> Icon(AppIcons.Calendar, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                event.error != null -> Icon(AppIcons.AlertTriangle, tint = MaterialTheme.colorScheme.error)
                else -> Spinner(IconSize.md)
            }
        },
        trailing = { Icon(AppIcons.ChevronRight, size = IconSize.sm, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
    )
}
