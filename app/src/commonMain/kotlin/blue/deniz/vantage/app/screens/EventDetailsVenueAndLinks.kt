package blue.deniz.vantage.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import blue.deniz.vantage.app.AppState
import blue.deniz.vantage.app.CopyOption
import blue.deniz.vantage.app.CopyOptionsButton
import blue.deniz.vantage.app.CopyOptionsPage
import blue.deniz.vantage.app.Route
import blue.deniz.vantage.app.rememberSystemMapOpener
import blue.deniz.vantage.ui.AppIcons
import blue.deniz.vantage.app.ui.addressLine
import blue.deniz.vantage.app.ui.addressLineWithFlag
import blue.deniz.vantage.app.ui.SpotPreviewMap
import blue.deniz.vantage.app.ui.RefreshedVenueMap
import blue.deniz.vantage.app.ui.rememberRefreshedVenueMap
import blue.deniz.vantage.ui.BottomSheet
import blue.deniz.vantage.ui.ControlHeight
import blue.deniz.vantage.ui.DISABLED_ALPHA
import blue.deniz.vantage.app.ui.contentLayoutDirection
import blue.deniz.vantage.ui.Icon
import blue.deniz.vantage.ui.IconOverLabelButton
import blue.deniz.vantage.ui.IconSize
import blue.deniz.vantage.ui.Spinner
import blue.deniz.vantage.ui.ListRow
import blue.deniz.vantage.ui.dividerAboveInListSection
import blue.deniz.vantage.ui.ListRowPadding
import blue.deniz.vantage.ui.ListSection
import blue.deniz.vantage.ui.Radius
import blue.deniz.vantage.ui.SheetTitle
import blue.deniz.vantage.ui.Spacing
import blue.deniz.vantage.ui.MenuItem
import blue.deniz.vantage.ui.PageAboveSheets
import blue.deniz.vantage.ui.Text
import blue.deniz.vantage.core.coordinates
import blue.deniz.vantage.app.ui.linkText
import blue.deniz.vantage.app.ui.translatedName
import blue.deniz.vantage.app.ui.LinkText
import blue.deniz.vantage.core.MapLinks
import blue.deniz.vantage.core.GROUND_LEVEL
import blue.deniz.vantage.core.MapPlace
import blue.deniz.vantage.core.VenueMap
import blue.deniz.vantage.core.mapSource
import directory.evnt.Component
import directory.evnt.Venue
import androidx.compose.ui.draw.alpha

private val MAP_PREVIEW_HEIGHT = 168.dp
private val VENUE_MAP_PREVIEW_HEIGHT = 280.dp

@Composable
internal fun VenueCard(state: AppState, venue: Venue, viewedEventId: String?) {
    val preferredLanguages = state.preferredLanguages
    val name = venue.translatedName(preferredLanguages)
    var showingDetails by rememberSaveable { mutableStateOf(false) }
    val addressLine = venue.addressLine(preferredLanguages)
    val otherEventsHere = rememberOtherEventIdsAt(state, venue, viewedEventId).size
    ListRow(
        name ?: addressLine ?: "Unnamed Place",
        leading = { DetailTile { Icon(AppIcons.MapPin, tint = MaterialTheme.colorScheme.onSurfaceVariant) } },
        supporting = addressLine.takeIf { name != null },
        onClick = { showingDetails = true },
        layoutDirection = (name ?: addressLine).orEmpty().contentLayoutDirection(),
    )
    BottomSheet(visible = showingDetails, onDismiss = { showingDetails = false }) {
        VenueDetails(
            venue, rememberRefreshedVenueMap(state.venueMaps, venue, viewedEventId), name, venue.addressLineWithFlag(preferredLanguages), otherEventsHere,
            onOpenOtherEventsHere = { state.navigator.open(Route.OtherEventsAtVenue(venue, viewedEventId)) },
        )
    }
}

private enum class VenuePage { Maps, Copy }

@Composable
private fun VenueDetails(
    venue: Venue,
    venueMap: RefreshedVenueMap,
    name: String?,
    addressLine: String?,
    otherEventsHere: Int,
    onOpenOtherEventsHere: () -> Unit,
) {
    val place = remember(venue, name) { MapPlace.of(venue, name) }
    val copyOptions = listOfNotNull(
        venue.address?.let { address -> CopyOption("Address", address) { address } },
        venue.coordinates?.let { "${it.latitude}, ${it.longitude}" }?.let { CopyOption("Coordinates", it) { it } },
    )
    var page by rememberSaveable { mutableStateOf<VenuePage?>(null) }
    val openInSystemMaps = rememberSystemMapOpener()
    val openInMaps: (() -> Unit)? = place?.let { target ->
        { if (openInSystemMaps != null) openInSystemMaps(target) else page = VenuePage.Maps }
    }
    when (page) {
        VenuePage.Maps -> if (place != null) OpenInMapsPage(place, onBack = { page = null })
        VenuePage.Copy -> CopyOptionsPage(copyOptions, onBack = { page = null })
        null -> {
            venue.coordinates?.let {
                val height = if (venue.mapSource == null) MAP_PREVIEW_HEIGHT else VENUE_MAP_PREVIEW_HEIGHT
                VenueMapPreview(it, venueMap.map, name ?: addressLine ?: "Unnamed Place", height, onOpenMaps = { openInMaps?.invoke() })
            }
            Column(Modifier.padding(horizontal = Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    SheetTitle(name ?: addressLine ?: "Unnamed Place", Modifier.weight(1f))
                    AnimatedVisibility(venueMap.isDownloadingFirstCopy) { Spinner(IconSize.md, MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                if (name != null) addressLine?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium) }
            }
            VenueButtons(copyOptions, onOpenMaps = openInMaps, onOpenCopyPage = { page = VenuePage.Copy })
            if (otherEventsHere > 0) OtherEventsHereRow(otherEventsHere, onOpenOtherEventsHere)
        }
    }
}

@Composable
private fun VenueMapPreview(spot: Component.Coordinates, venueMap: VenueMap?, venueName: String, height: Dp, onOpenMaps: () -> Unit) {
    var shownLevel by rememberSaveable { mutableStateOf(GROUND_LEVEL) }
    var viewingFullscreen by rememberSaveable { mutableStateOf(false) }
    var coveredByViewer by remember { mutableStateOf(false) }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    SpotPreviewMap(
        spot,
        venueMap,
        shownLevel,
        onPickLevel = { shownLevel = it },
        onClickLabel = if (venueMap == null) "Open in Maps" else "View Map",
        onClick = { if (venueMap == null) onOpenMaps() else viewingFullscreen = true },
        coveredByViewer,
        Modifier
            .padding(horizontal = Spacing.md)
            .fillMaxWidth()
            .height(height)
            .onGloballyPositioned { bounds = it.boundsInRoot() }
            .clip(RoundedCornerShape(Radius.lg))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    )
    if (viewingFullscreen && venueMap != null) {
        PageAboveSheets {
            VenueMapViewer(
                spot,
                venueMap,
                venueName,
                shownLevel,
                onPickLevel = { shownLevel = it },
                previewBounds = { bounds },
                onCoversScreenChanged = { coveredByViewer = it },
                onClosed = { viewingFullscreen = false },
            )
        }
    }
}

@Composable
private fun VenueButtons(copyOptions: List<CopyOption>, onOpenMaps: (() -> Unit)?, onOpenCopyPage: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.md), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        if (onOpenMaps != null) IconOverLabelButton("Open in Maps", AppIcons.Map, onOpenMaps, Modifier.weight(2f), primary = true)
        if (copyOptions.isNotEmpty()) CopyOptionsButton(copyOptions, onOpenCopyPage, Modifier.weight(1f))
    }
}

@Composable
private fun OtherEventsHereRow(count: Int, onClick: () -> Unit) {
    ListRow(
        "Other events here",
        icon = AppIcons.Calendar,
        onClick = onClick,
        trailing = {
            Text("$count", style = MaterialTheme.typography.bodyMedium)
            Icon(AppIcons.ChevronRight, Modifier.padding(start = Spacing.xs))
        },
    )
}

@Composable
private fun OpenInMapsPage(place: MapPlace, onBack: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    PickerHeader("Open in Maps", onBack, Modifier.padding(horizontal = Spacing.md))
    Column {
        MenuItem("Google Maps", onClick = { uriHandler.openUri(MapLinks.googleMaps(place)) }, leadingIcon = AppIcons.Map, trailingIcon = AppIcons.ExternalLink)
        MenuItem("OpenStreetMap", onClick = { uriHandler.openUri(MapLinks.openStreetMap(place)) }, leadingIcon = AppIcons.Map, trailingIcon = AppIcons.ExternalLink)
    }
}

@Composable
internal fun LinkSection(links: List<Component.Link>, preferredLanguages: List<String>, onLongPress: (url: String, title: String?) -> Unit, atColumnTop: Boolean = false) {
    if (links.isEmpty()) return
    val uriHandler = LocalUriHandler.current
    ListSection(Modifier.padding(top = if (atColumnTop) 0.dp else Spacing.md), title = "Links") {
        for (link in links) {
            LinkButton(
                link.linkText(preferredLanguages),
                onClick = { uriHandler.openUri(link.url) },
                onLongClick = { onLongPress(link.url, link.translatedName(preferredLanguages)) },
                enabled = link.disabled != true,
            )
        }
    }
}

@Composable
internal fun LinkButton(text: LinkText, onClick: () -> Unit, onLongClick: () -> Unit, enabled: Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .dividerAboveInListSection()
            .heightIn(min = ControlHeight.md)
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .combinedClickable(enabled = enabled, role = Role.Button, onLongClick = onLongClick, onClick = onClick)
            .padding(horizontal = ListRowPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        Icon(AppIcons.ExternalLink, size = IconSize.xs, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text.headline, maxLines = 1, style = MaterialTheme.typography.bodyMedium)
        text.supporting?.let {
            Text(it, Modifier.weight(1f, fill = false), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, style = MaterialTheme.typography.bodySmall)
        }
    }
}
