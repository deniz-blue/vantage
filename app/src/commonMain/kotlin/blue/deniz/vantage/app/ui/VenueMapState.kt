package blue.deniz.vantage.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import blue.deniz.vantage.core.GROUND_LEVEL
import blue.deniz.vantage.core.VenueMap
import blue.deniz.vantage.core.VenueMapSource
import blue.deniz.vantage.core.mapSource
import blue.deniz.vantage.storage.VenueMaps
import directory.evnt.Venue

data class RefreshedVenueMap(val map: VenueMap?, val isDownloadingFirstCopy: Boolean)

@Composable
fun rememberRefreshedVenueMap(venueMaps: VenueMaps, venue: Venue, eventId: String?): RefreshedVenueMap {
    var refreshed by remember(venue, eventId) { mutableStateOf(RefreshedVenueMap(null, venue.mapSource is VenueMapSource.Download)) }
    LaunchedEffect(venueMaps, venue, eventId) {
        val kept = venueMaps.readWithoutNetwork(venue)
        refreshed = RefreshedVenueMap(kept, kept == null && venue.mapSource is VenueMapSource.Download)
        refreshed = RefreshedVenueMap(venueMaps.download(venue, eventId) ?: kept, false)
    }
    return refreshed
}

@Composable
fun rememberVenueMapsWithoutNetwork(venueMaps: VenueMaps, pins: List<MapPin>): List<VenueMap> {
    val maps by produceState(emptyList<VenueMap>(), venueMaps, pins) {
        value = pins.mapNotNull { pin -> pin.event.data?.venue?.let { venueMaps.readWithoutNetwork(it) } }.distinct()
    }
    return maps
}

fun levelLabel(level: Int): String = if (level == GROUND_LEVEL) "G" else level.toString()
