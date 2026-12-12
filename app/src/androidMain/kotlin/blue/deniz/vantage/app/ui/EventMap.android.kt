package blue.deniz.vantage.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.geometry.CornerRadius
import blue.deniz.vantage.core.MapPosition
import blue.deniz.vantage.ui.Radius
import kotlinx.coroutines.flow.first
import androidx.compose.ui.graphics.vector.PathParser
import directory.evnt.Component
import kotlin.math.abs
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import blue.deniz.vantage.app.rememberAcrossNavigation
import blue.deniz.vantage.core.GeoArea
import blue.deniz.vantage.core.EventCollection
import blue.deniz.vantage.core.EventQuery
import blue.deniz.vantage.core.ResolvedEvent
import blue.deniz.vantage.core.VenueMap
import blue.deniz.vantage.core.expandedBy
import blue.deniz.vantage.storage.VenueMaps
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.maplibre.compose.camera.CameraFit
import org.maplibre.compose.camera.CameraPosition
import org.maplibre.compose.expressions.dsl.const
import org.maplibre.compose.interaction.ClickResult
import org.maplibre.compose.interaction.MapInteractions
import org.maplibre.compose.layers.CircleLayer
import org.maplibre.compose.map.AndroidRenderMode
import org.maplibre.compose.map.MapUiOptions
import org.maplibre.compose.map.MaplibreMap
import org.maplibre.compose.map.rememberMapState
import org.maplibre.compose.overlay.DisappearingCompassButton
import org.maplibre.compose.overlay.DisappearingScaleBar
import org.maplibre.compose.overlay.MapOverlay
import org.maplibre.compose.sources.GeoJsonData
import org.maplibre.compose.sources.rememberGeoJsonSource
import org.maplibre.compose.style.BaseStyle
import org.maplibre.compose.util.DpPadding
import org.maplibre.compose.util.VisibleBounds
import org.maplibre.spatialk.geojson.BoundingBox
import org.maplibre.spatialk.geojson.Feature
import org.maplibre.spatialk.geojson.FeatureCollection
import org.maplibre.spatialk.geojson.Point
import org.maplibre.spatialk.geojson.Position

private const val MARKER_ID_PROPERTY = "markerId"
private val SPOT_DOT_SIZE = 6.dp
private const val SPOT_DOT_ALPHA = 0.6f
private const val PIN_LAYER_ID = "event-pins"
private const val VENUE_SPOT_LAYER_ID = "venue-spot"
private val PIN_RADIUS = EventPinShape.RADIUS.dp
private val PIN_OUTLINE = EventPinShape.OUTLINE.dp
private val FIT_PADDING = 48.dp

private fun VisibleBounds.toGeoArea() = GeoArea(
    south = southwest.latitude,
    west = southwest.longitude.coerceIn(-180.0, 180.0),
    north = northeast.latitude,
    east = northeast.longitude.coerceIn(-180.0, 180.0),
)

private fun GeoArea.toBoundingBox() = BoundingBox(west = west, south = south, east = east, north = north)

private fun featuresOf(pins: List<MapPin>) = FeatureCollection(
    pins.map { pin -> Feature(Point(Position(pin.longitude, pin.latitude)), buildJsonObject { put(MARKER_ID_PROPERTY, pin.markerId) }) },
)

@OptIn(ExperimentalCoroutinesApi::class)
@Composable
actual fun EventMap(
    events: EventCollection,
    query: EventQuery,
    venueMaps: VenueMaps,
    start: MapCamera?,
    onOpenEvent: (ResolvedEvent) -> Unit,
    modifier: Modifier,
    contentPadding: PaddingValues,
) {
    var pins by rememberAcrossNavigation("map pins") { mutableStateOf(emptyList<MapPin>()) }
    val currentOnOpenEvent by rememberUpdatedState(onOpenEvent)
    val features = remember(pins) { featuresOf(pins) }
    val pinColor = MaterialTheme.colorScheme.primary
    val maps = rememberVenueMapsWithoutNetwork(venueMaps, pins)
    var venueDrawing by remember { mutableStateOf(VenueDrawing.EMPTY) }

    val mapState = rememberMapState(
        baseStyle = BaseStyle.Uri(MAP_STYLE_URL),
        initialCameraPosition = start?.let { CameraPosition(Position(it.longitude, it.latitude), zoom = it.zoom) } ?: CameraPosition(),
    ) {
        VenueMapLayers(venueDrawing)
        val pinSource = rememberGeoJsonSource(GeoJsonData.Features(features))
        CircleLayer(
            id = PIN_LAYER_ID,
            source = pinSource,
            color = const(pinColor),
            radius = const(PIN_RADIUS),
            strokeColor = const(Color.White),
            strokeWidth = const(PIN_OUTLINE),
            onClick = { clicked ->
                val markerId = clicked.firstNotNullOfOrNull { it.properties?.get(MARKER_ID_PROPERTY)?.jsonPrimitive?.contentOrNull }
                pins.firstOrNull { it.markerId == markerId }?.let { currentOnOpenEvent(it.event) }
                ClickResult.Consume
            },
        )
    }

    LaunchedEffect(mapState, maps) {
        snapshotFlow { steppedZoom(mapState.cameraPosition.zoom) }
            .distinctUntilChanged()
            .collect { venueDrawing = venueDrawingGeoJson(maps.largerThanEventPinAt(it), it) }
    }

    LaunchedEffect(mapState, events, query) {
        snapshotFlow { mapState.viewport?.takeIf { !mapState.isCameraMoving }?.visibleBounds }
            .filterNotNull()
            .map { it.toGeoArea() }
            .distinctUntilChanged()
            .flatMapLatest { area -> events.list(query.copy(area = area.expandedBy(VENUE_MAP_REACH_DEGREES)), MAP_EVENT_LIMIT) }
            .collect { listing -> pins = pinsOf(listing.events) }
    }

    var fittedToPins by remember(mapState) { mutableStateOf(start != null) }
    LaunchedEffect(mapState, pins) {
        if (fittedToPins) return@LaunchedEffect
        val area = areaAround(pins) ?: return@LaunchedEffect
        fittedToPins = true
        mapState.fitCameraToBounds(
            area.toBoundingBox(),
            CameraFit(fitPadding = DpPadding(FIT_PADDING, FIT_PADDING, FIT_PADDING, FIT_PADDING)),
        )
    }

    MaplibreMap(modifier, state = mapState) {
        Box(Modifier.fillMaxSize().padding(contentPadding).padding(MapOverlay.Spacing)) {
            DisappearingScaleBar(
                metersPerDp = { mapState.viewport?.metersPerDpAtCenter ?: 0.0 },
                zoom = { mapState.cameraPosition.zoom },
                modifier = Modifier.align(Alignment.TopStart),
            )
            DisappearingCompassButton(Modifier.align(Alignment.TopEnd))
        }
    }
}

@Composable
private fun SpotPin(modifier: Modifier = Modifier) {
    val fill = MaterialTheme.colorScheme.primary
    val dot = MaterialTheme.colorScheme.surface
    val pin = remember { PathParser().parsePathString(SpotPinShape.PATH).toPath() }
    Canvas(modifier.size(SpotPinShape.WIDTH.dp, SpotPinShape.HEIGHT.dp)) {
        scale(density, pivot = Offset.Zero) {
            drawPath(pin, fill)
            drawPath(pin, Color.White, style = Stroke(SpotPinShape.OUTLINE))
            drawCircle(dot, radius = SpotPinShape.DOT_RADIUS, center = Offset(SpotPinShape.DOT_CENTRE, SpotPinShape.DOT_CENTRE))
        }
    }
}

@Composable
actual fun SpotPickerMap(
    center: Component.Coordinates,
    onMoved: (Component.Coordinates) -> Unit,
    modifier: Modifier,
    contentPadding: PaddingValues,
) {
    val currentOnMoved by rememberUpdatedState(onMoved)
    val mapState = rememberMapState(
        baseStyle = BaseStyle.Uri(MAP_STYLE_URL),
        initialCameraPosition = CameraPosition(Position(center.longitude, center.latitude), zoom = SPOT_PICKER_ZOOM),
    )
    LaunchedEffect(mapState) {
        snapshotFlow { mapState.cameraPosition.center.takeIf { !mapState.isCameraMoving } }
            .filterNotNull()
            .distinctUntilChanged()
            .collect { currentOnMoved(Component.Coordinates(it.latitude, it.longitude)) }
    }
    LaunchedEffect(mapState, center) {
        val shown = mapState.cameraPosition.center
        if (abs(shown.latitude - center.latitude) > SAME_SPOT_DEGREES || abs(shown.longitude - center.longitude) > SAME_SPOT_DEGREES) {
            mapState.setCameraPosition(mapState.cameraPosition.copy(center = Position(center.longitude, center.latitude)))
        }
    }
    val layoutDirection = LocalLayoutDirection.current
    LaunchedEffect(mapState, contentPadding, layoutDirection) {
        val padding = DpPadding(
            left = contentPadding.calculateLeftPadding(layoutDirection),
            top = contentPadding.calculateTopPadding(),
            right = contentPadding.calculateRightPadding(layoutDirection),
            bottom = contentPadding.calculateBottomPadding(),
        )
        mapState.setCameraPosition(mapState.cameraPosition.copy(padding = padding))
    }
    MaplibreMap(modifier, state = mapState) {
        Box(Modifier.fillMaxSize().padding(contentPadding)) {
            CentredSpot(Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun CentredSpot(modifier: Modifier) {
    Box(modifier) {
        Box(Modifier.align(Alignment.Center).size(SPOT_DOT_SIZE).background(Color.Black.copy(alpha = SPOT_DOT_ALPHA), CircleShape))
        SpotPin(Modifier.align(Alignment.Center).offset(y = (SpotPinShape.HEIGHT / 2 - SpotPinShape.TIP_Y).dp))
    }
}

@Composable
actual fun SpotPreviewMap(
    spot: Component.Coordinates,
    venueMap: VenueMap?,
    shownLevel: Int,
    onPickLevel: (Int) -> Unit,
    onClickLabel: String,
    onClick: () -> Unit,
    coveredByViewer: Boolean,
    modifier: Modifier,
) {
    key(spot) {
        var venueDrawing by remember { mutableStateOf(VenueDrawing.EMPTY) }
        val mapState = rememberMapState(
            baseStyle = BaseStyle.Uri(MAP_STYLE_URL),
            initialCameraPosition = CameraPosition(Position(spot.longitude, spot.latitude), zoom = SPOT_PREVIEW_ZOOM),
        ) {
            VenueMapLayers(venueDrawing)
        }
        LaunchedEffect(mapState, venueMap) {
            val bounds = venueMap?.bounds ?: return@LaunchedEffect
            val padding = VENUE_MAP_FIT_PADDING.dp
            snapshotFlow { mapState.viewport?.size }
                .filterNotNull()
                .distinctUntilChanged()
                .collectLatest { mapState.fitCameraToBounds(bounds.toBoundingBox(), CameraFit(fitPadding = DpPadding(padding, padding, padding, padding))) }
        }
        LaunchedEffect(mapState, venueMap, shownLevel) {
            snapshotFlow { steppedZoom(mapState.cameraPosition.zoom) }
                .distinctUntilChanged()
                .collect { venueDrawing = venueDrawingGeoJson(listOfNotNull(venueMap), it, shownLevel) }
        }
        MaplibreMap(
            modifier,
            state = mapState,
            interactions = MapInteractions.None,
            uiOptions = MapUiOptions(MapUiOptions.None) { renderMode = AndroidRenderMode.Texture },
        ) {
            Box(Modifier.fillMaxSize().clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onClick))
            Box(Modifier.fillMaxSize()) {
                if (venueMap == null) CentredSpot(Modifier.fillMaxSize())
                val levels = venueMap?.pickableLevels.orEmpty()
                if (levels.isNotEmpty()) LevelPicker(levels, shownLevel, onPickLevel, Modifier.align(Alignment.TopEnd).padding(MapOverlay.Spacing))
            }
        }
    }
}

private class ClippedTo(private val visiblePart: Rect, private val cornerRadius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(visiblePart, CornerRadius(cornerRadius)))
}

@Composable
actual fun FullscreenVenueMap(
    spot: Component.Coordinates,
    venueMap: VenueMap,
    shownLevel: Int,
    onPickLevel: (Int) -> Unit,
    onTap: (MapPosition, zoom: Double) -> Unit,
    expansion: ExpansionFromPreview,
    topBarHeight: Dp,
    featureNameChipBounds: Rect?,
    modifier: Modifier,
) {
    val currentOnTap by rememberUpdatedState(onTap)
    val pinColor = MaterialTheme.colorScheme.primary
    val spotFeatures = remember(spot) { FeatureCollection(listOf(Feature(Point(Position(spot.longitude, spot.latitude)), buildJsonObject {}))) }
    var venueDrawing by remember { mutableStateOf(VenueDrawing.EMPTY) }
    val bounds = venueMap.bounds
    val mapState = rememberMapState(
        baseStyle = BaseStyle.Uri(MAP_STYLE_URL),
        initialCameraPosition = CameraPosition(Position((bounds.west + bounds.east) / 2, (bounds.south + bounds.north) / 2), zoom = SPOT_PICKER_ZOOM),
    ) {
        VenueMapLayers(venueDrawing)
        CircleLayer(
            id = VENUE_SPOT_LAYER_ID,
            source = rememberGeoJsonSource(GeoJsonData.Features(spotFeatures)),
            color = const(pinColor),
            radius = const(PIN_RADIUS),
            strokeColor = const(Color.White),
            strokeWidth = const(PIN_OUTLINE),
        )
    }
    LaunchedEffect(mapState, bounds, topBarHeight) {
        if (topBarHeight == 0.dp) return@LaunchedEffect
        snapshotFlow { mapState.viewport?.size }.filterNotNull().first()
        val padding = FULLSCREEN_VENUE_MAP_FIT_PADDING.dp
        mapState.fitCameraToBounds(bounds.toBoundingBox(), CameraFit(fitPadding = DpPadding(padding, topBarHeight + padding, padding, padding)))
    }
    LaunchedEffect(mapState, spot, venueMap, shownLevel) {
        snapshotFlow { steppedZoom(mapState.cameraPosition.zoom) }
            .distinctUntilChanged()
            .collect { venueDrawing = venueDrawingGeoJson(listOf(venueMap), it, shownLevel, VenueMapLabels.EveryNamedFeature, MapPosition(spot.latitude, spot.longitude)) }
    }
    val interactions = remember(mapState) {
        MapInteractions(MapInteractions.Standard) {
            camera {
                rotate { enabled = false }
                pitch { enabled = false }
            }
            callbacks {
                click {
                    onEvent { tap ->
                        tap.position?.let { currentOnTap(MapPosition(it.latitude, it.longitude), mapState.cameraPosition.zoom) }
                        ClickResult.Consume
                    }
                }
            }
        }
    }
    var fullBounds by remember { mutableStateOf(Rect.Zero) }
    Box(
        modifier
            .onGloballyPositioned { fullBounds = it.boundsInRoot() }
            .graphicsLayer {
                val frame = expansion.frameWithin(fullBounds)
                alpha = frame.progress
                scaleX = frame.scale
                scaleY = frame.scale
                translationX = frame.offset.x
                translationY = frame.offset.y
                clip = frame.isExpanding
                shape = ClippedTo(frame.visiblePart, frame.cornerRadius(Radius.lg.toPx()))
            },
    ) {
        MaplibreMap(
            Modifier.fillMaxSize(),
            state = mapState,
            interactions = interactions,
            uiOptions = MapUiOptions(MapUiOptions.Standard) {
                renderMode = AndroidRenderMode.Texture
                loadColor = Color.Black
            },
        ) {
            Box(Modifier.fillMaxSize()) {
                val levels = venueMap.pickableLevels
                if (levels.isNotEmpty()) LevelPicker(levels, shownLevel, onPickLevel, Modifier.align(Alignment.TopEnd).padding(top = topBarHeight).padding(MapOverlay.Spacing))
            }
        }
    }
}
