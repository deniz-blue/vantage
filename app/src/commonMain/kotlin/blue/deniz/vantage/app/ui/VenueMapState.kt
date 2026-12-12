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
import blue.deniz.vantage.storage.VenueMaps
import directory.evnt.Venue

@Composable
fun rememberRefreshedVenueMap(venueMaps: VenueMaps, venue: Venue, eventId: String?): VenueMap? {
    var shown by remember(venue, eventId) { mutableStateOf<VenueMap?>(null) }
    LaunchedEffect(venueMaps, venue, eventId) {
        shown = venueMaps.readWithoutNetwork(venue)
        venueMaps.download(venue, eventId)?.let { shown = it }
    }
    return shown
}

@Composable
fun rememberVenueMapsWithoutNetwork(venueMaps: VenueMaps, pins: List<MapPin>): List<VenueMap> {
    val maps by produceState(emptyList<VenueMap>(), venueMaps, pins) {
        value = pins.mapNotNull { pin -> pin.event.data?.venue?.let { venueMaps.readWithoutNetwork(it) } }.distinct()
    }
    return maps
}

fun levelLabel(level: Int): String = if (level == GROUND_LEVEL) "G" else level.toString()
