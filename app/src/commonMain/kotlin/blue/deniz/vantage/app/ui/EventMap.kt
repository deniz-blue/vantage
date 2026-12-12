package blue.deniz.vantage.app.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.unit.Dp
import blue.deniz.vantage.core.EventSource
import blue.deniz.vantage.core.GeoArea
import blue.deniz.vantage.core.EventCollection
import blue.deniz.vantage.core.EventQuery
import blue.deniz.vantage.core.MapPosition
import blue.deniz.vantage.core.ResolvedEvent
import blue.deniz.vantage.core.VenueMap
import blue.deniz.vantage.core.coordinates
import blue.deniz.vantage.storage.VenueMaps
import blue.deniz.vantage.ui.Radius
import directory.evnt.Component

const val MAP_STYLE_URL = "https://tiles.openfreemap.org/styles/dark"

private const val SMALLEST_FITTED_SPAN_DEGREES = 0.02
const val MAP_EVENT_LIMIT = 500
const val MY_LOCATION_ZOOM = 11.0
const val SPOT_PICKER_ZOOM = 16.5
const val SPOT_PREVIEW_ZOOM = 14.0
const val SAME_SPOT_DEGREES = 1e-6
const val VENUE_MAP_FIT_PADDING = 20
const val VENUE_MAP_REACH_DEGREES = 0.01
const val FULLSCREEN_VENUE_MAP_FIT_PADDING = 44
val FEATURE_NAME_CHIP_RADIUS = Radius.lg

object EventPinShape {
    const val RADIUS = 7
    const val OUTLINE = 2
    const val DIAMETER = 2 * (RADIUS + OUTLINE)
}

object SpotPinShape {
    const val WIDTH = 34
    const val HEIGHT = 44
    const val TIP_Y = 43
    const val PATH = "M17 43c-1-6-15-15-15-26a15 15 0 0 1 30 0c0 11-14 20-15 26z"
    const val DOT_CENTRE = 17f
    const val DOT_RADIUS = 5.5f
    const val OUTLINE = 2f
}

class ExpansionFromPreview(private val previewBounds: () -> Rect, private val progress: () -> Float) {
    fun frameWithin(fullBounds: Rect): ExpandingMapFrame {
        val done = progress().coerceIn(0f, 1f)
        val preview = previewBounds()
        val unchanged = ExpandingMapFrame(done, scale = 1f, Offset.Zero, Rect(Offset.Zero, fullBounds.size))
        if (done == 1f || preview.isEmpty || fullBounds.isEmpty) return unchanged
        val window = lerp(preview, fullBounds, done)
        val scale = maxOf(window.width / fullBounds.width, window.height / fullBounds.height)
        val visibleSize = window.size / scale
        val centred = Offset((fullBounds.width - visibleSize.width) / 2, (fullBounds.height - visibleSize.height) / 2)
        return ExpandingMapFrame(done, scale, window.center - fullBounds.center, Rect(centred, visibleSize))
    }
}

data class ExpandingMapFrame(val progress: Float, val scale: Float, val offset: Offset, val visiblePart: Rect) {
    val isExpanding get() = progress < 1f

    fun cornerRadius(previewRadius: Float) = previewRadius * (1f - progress) / scale
}

data class MapCamera(val latitude: Double, val longitude: Double, val zoom: Double)

class MapPin(val markerId: String, val latitude: Double, val longitude: Double, val event: ResolvedEvent)

private fun ResolvedEvent.markerId(): String? = id ?: (source as? EventSource.Remote)?.location

fun pinsOf(events: List<ResolvedEvent>): List<MapPin> = events.mapNotNull { event ->
    val markerId = event.markerId() ?: return@mapNotNull null
    val coordinates = event.data?.venue?.coordinates ?: return@mapNotNull null
    MapPin(markerId, coordinates.latitude, coordinates.longitude, event)
}.distinctBy { it.markerId }

fun areaAround(pins: List<MapPin>): GeoArea? {
    if (pins.isEmpty()) return null
    val halfHeight = maxOf(pins.maxOf { it.latitude } - pins.minOf { it.latitude }, SMALLEST_FITTED_SPAN_DEGREES) / 2
    val halfWidth = maxOf(pins.maxOf { it.longitude } - pins.minOf { it.longitude }, SMALLEST_FITTED_SPAN_DEGREES) / 2
    val centerLatitude = (pins.maxOf { it.latitude } + pins.minOf { it.latitude }) / 2
    val centerLongitude = (pins.maxOf { it.longitude } + pins.minOf { it.longitude }) / 2
    return GeoArea(
        south = centerLatitude - halfHeight,
        west = centerLongitude - halfWidth,
        north = centerLatitude + halfHeight,
        east = centerLongitude + halfWidth,
    )
}

@Composable
expect fun SpotPickerMap(
    center: Component.Coordinates,
    onMoved: (Component.Coordinates) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
)

@Composable
expect fun SpotPreviewMap(
    spot: Component.Coordinates,
    venueMap: VenueMap?,
    shownLevel: Int,
    onPickLevel: (Int) -> Unit,
    onClickLabel: String,
    onClick: () -> Unit,
    coveredByViewer: Boolean,
    modifier: Modifier = Modifier,
)

@Composable
expect fun FullscreenVenueMap(
    spot: Component.Coordinates,
    venueMap: VenueMap,
    shownLevel: Int,
    onPickLevel: (Int) -> Unit,
    onTap: (MapPosition, zoom: Double) -> Unit,
    expansion: ExpansionFromPreview,
    topBarHeight: Dp,
    featureNameChipBounds: Rect?,
    modifier: Modifier = Modifier,
)

@Composable
expect fun EventMap(
    events: EventCollection,
    query: EventQuery,
    venueMaps: VenueMaps,
    start: MapCamera?,
    onOpenEvent: (ResolvedEvent) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(),
)
