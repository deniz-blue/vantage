package blue.deniz.vantage.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import blue.deniz.vantage.core.MapPosition
import blue.deniz.vantage.ui.handleEscapeKey
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.viewinterop.WebElementView
import blue.deniz.vantage.app.rememberAcrossNavigation
import blue.deniz.vantage.core.GeoArea
import blue.deniz.vantage.core.EventCollection
import blue.deniz.vantage.core.EventQuery
import blue.deniz.vantage.core.ResolvedEvent
import blue.deniz.vantage.core.VenueMap
import blue.deniz.vantage.core.expandedBy
import blue.deniz.vantage.storage.VenueMaps
import blue.deniz.vantage.ui.Radius
import blue.deniz.vantage.ui.rememberAnyBottomSheetOpen
import kotlinx.browser.document
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.w3c.dom.HTMLDivElement
import directory.evnt.Component
import kotlin.math.abs

private const val PIN_SOURCE_ID = "event-pins"
private const val PIN_LAYER_ID = "event-pins"
private const val VENUE_SPOT_SOURCE_ID = "venue-spot"
private const val VENUE_SPOT_LAYER_ID = "venue-spot"
private const val FIT_PADDING_PX = 48

private fun mapOptions(container: HTMLDivElement, style: String): JsAny =
    js("({ container: container, style: style, attributionControl: false, dragRotate: false, pitchWithRotate: false })")

private fun bundledMapLibreWorkerUrl(): String =
    js("new URL('../../../node_modules/maplibre-gl/dist/maplibre-gl-worker.mjs', import.meta.url).href")

private fun addMapLibreBaseCss(): Unit = js("""{
    if (document.getElementById('maplibre-base-css')) return;
    const style = document.createElement('style');
    style.id = 'maplibre-base-css';
    style.textContent = '.maplibregl-map{overflow:hidden;position:relative;-webkit-tap-highlight-color:transparent}'
        + '.maplibregl-canvas{position:absolute;left:0;top:0}'
        + '.maplibregl-canvas-container.maplibregl-interactive{cursor:grab}'
        + '.maplibregl-canvas-container.maplibregl-interactive:active{cursor:grabbing}'
        + '.vantage-map-levels{position:absolute;right:8px;top:8px;z-index:1;display:flex;flex-direction:column;max-height:calc(100% - 16px);overflow:hidden auto;pointer-events:auto;border-radius:10px;color:#e8e8ea;background:rgba(28,28,31,.88);border:1px solid rgba(255,255,255,.14)}'
        + '.vantage-map-levels button{all:unset;flex:none;width:32px;height:32px;display:flex;align-items:center;justify-content:center;font:600 13px sans-serif;font-variant-numeric:tabular-nums;cursor:pointer}'
        + '.vantage-map-levels button[aria-checked=true]{background:var(--vantage-accent);color:var(--vantage-on-accent)}'
        + '.vantage-map-levels button:focus-visible{outline:2px solid currentColor;outline-offset:-3px}';
    document.head.appendChild(style);
}""")

private fun addPinLayer(map: MapLibreMap, sourceId: String, layerId: String, color: String, radius: Int, outline: Int): Unit = js("""{
    map.addSource(sourceId, { type: 'geojson', data: { type: 'FeatureCollection', features: [] } });
    map.addLayer({ id: layerId, type: 'circle', source: sourceId, paint: {
        'circle-color': color, 'circle-radius': radius, 'circle-stroke-color': '#ffffff', 'circle-stroke-width': outline } });
}""")

private fun pointAtHoveredPins(map: MapLibreMap, layerId: String): Unit = js("""{
    map.on('mouseenter', layerId, () => { map.getCanvas().style.cursor = 'pointer'; });
    map.on('mouseleave', layerId, () => { map.getCanvas().style.cursor = ''; });
}""")

private fun setSourceData(map: MapLibreMap, sourceId: String, geoJson: String): Unit =
    js("{ const source = map.getSource(sourceId); if (source) source.setData(JSON.parse(geoJson)); }")

private fun fitMapTo(map: MapLibreMap, west: Double, south: Double, east: Double, north: Double, padding: Int): Unit =
    js("map.fitBounds([[west, south], [east, north]], { padding: padding, animate: false })")

private fun jumpMapTo(map: MapLibreMap, latitude: Double, longitude: Double, zoom: Double): Unit =
    js("map.jumpTo({ center: [longitude, latitude], zoom: zoom })")

private fun zoomOf(map: MapLibreMap): Double = js("map.getZoom()")

private fun visibleSouth(map: MapLibreMap): Double = js("map.getBounds().getSouth()")
private fun visibleWest(map: MapLibreMap): Double = js("Math.max(-180, map.getBounds().getWest())")
private fun visibleNorth(map: MapLibreMap): Double = js("map.getBounds().getNorth()")
private fun visibleEast(map: MapLibreMap): Double = js("Math.min(180, map.getBounds().getEast())")

private fun clickedMarkerId(event: JsAny): String? =
    js("(event.features && event.features.length) ? String(event.features[0].properties.markerId) : null")

private fun visibleAreaOf(map: MapLibreMap) =
    GeoArea(south = visibleSouth(map), west = visibleWest(map), north = visibleNorth(map), east = visibleEast(map))

private fun geoJsonOf(pins: List<MapPin>): String = buildJsonObject {
    put("type", "FeatureCollection")
    putJsonArray("features") {
        for (pin in pins) add(buildJsonObject {
            put("type", "Feature")
            putJsonObject("geometry") {
                put("type", "Point")
                putJsonArray("coordinates") { add(pin.longitude); add(pin.latitude) }
            }
            putJsonObject("properties") { put("markerId", pin.markerId) }
        })
    }
}.toString()

private fun cssColor(argb: Int) = "#" + (argb and 0xFFFFFF).toString(16).padStart(6, '0')

private fun spotPinSvg(fill: String, dot: String) =
    """<svg viewBox="0 0 ${SpotPinShape.WIDTH} ${SpotPinShape.HEIGHT}" width="${SpotPinShape.WIDTH}" height="${SpotPinShape.HEIGHT}">""" +
        """<path d="${SpotPinShape.PATH}" fill="$fill" stroke="#ffffff" stroke-width="${SpotPinShape.OUTLINE}"/>""" +
        """<circle cx="${SpotPinShape.DOT_CENTRE}" cy="${SpotPinShape.DOT_CENTRE}" r="${SpotPinShape.DOT_RADIUS}" fill="$dot"/></svg>"""

private fun addSpotPin(container: HTMLDivElement, svg: String, tipY: Int): Unit = js("""{
    const dot = document.createElement('div');
    dot.className = 'vantage-spot';
    dot.style.cssText = 'position:absolute;left:50%;top:50%;z-index:1;width:6px;height:6px;border-radius:3px;background:rgba(0,0,0,.6);transform:translate(-50%,-50%);pointer-events:none';
    const pin = document.createElement('div');
    pin.className = 'vantage-spot';
    pin.style.cssText = 'position:absolute;left:50%;top:50%;z-index:1;line-height:0;transform:translate(-50%,-' + tipY + 'px);pointer-events:none';
    pin.innerHTML = svg;
    container.append(dot, pin);
}""")

private fun showSpotPin(container: HTMLDivElement, shown: Boolean): Unit =
    js("{ container.querySelectorAll('.vantage-spot').forEach(part => { part.style.display = shown ? '' : 'none'; }); }")

private fun centreLatitude(map: MapLibreMap): Double = js("map.getCenter().lat")
private fun centreLongitude(map: MapLibreMap): Double = js("map.getCenter().lng")
private fun centreMapOn(map: MapLibreMap, latitude: Double, longitude: Double): Unit = js("map.jumpTo({ center: [longitude, latitude] })")

@OptIn(ExperimentalComposeUiApi::class)
@Composable
actual fun SpotPickerMap(
    center: Component.Coordinates,
    onMoved: (Component.Coordinates) -> Unit,
    modifier: Modifier,
    contentPadding: PaddingValues,
) {
    val currentOnMoved by rememberUpdatedState(onMoved)
    val pinSvg = spotPinSvg(cssColor(MaterialTheme.colorScheme.primary.toArgb()), cssColor(MaterialTheme.colorScheme.surface.toArgb()))
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    val container = remember {
        addMapLibreBaseCss()
        setWorkerUrl(bundledMapLibreWorkerUrl())
        val created = document.createElement("div") as HTMLDivElement
        created.style.width = "100%"
        created.style.height = "100%"
        addSpotPin(created, pinSvg, SpotPinShape.TIP_Y)
        created
    }
    DisposableEffect(container) {
        val created = MapLibreMap(mapOptions(container, MAP_STYLE_URL))
        jumpMapTo(created, center.latitude, center.longitude, SPOT_PICKER_ZOOM)
        created.on("moveend") { currentOnMoved(Component.Coordinates(centreLatitude(created), centreLongitude(created))) }
        map = created
        onDispose { created.remove() }
    }
    LaunchedEffect(map, center) {
        val shown = map ?: return@LaunchedEffect
        if (abs(centreLatitude(shown) - center.latitude) > SAME_SPOT_DEGREES || abs(centreLongitude(shown) - center.longitude) > SAME_SPOT_DEGREES) {
            centreMapOn(shown, center.latitude, center.longitude)
        }
    }
    WebElementView(factory = { container }, modifier = modifier.padding(contentPadding))
}

private fun stillMapOptions(container: HTMLDivElement, style: String, latitude: Double, longitude: Double, zoom: Double): JsAny =
    js("({ container: container, style: style, attributionControl: false, interactive: false, center: [longitude, latitude], zoom: zoom })")

private fun roundCorners(container: HTMLDivElement, radius: Int): Unit =
    js("{ container.style.borderRadius = radius + 'px'; }")

private fun sendMapPointerToCompose(container: HTMLDivElement): Unit =
    js("{ container.parentElement.style.pointerEvents = 'none'; }")

@OptIn(ExperimentalComposeUiApi::class)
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
    val accent = cssColor(MaterialTheme.colorScheme.primary.toArgb())
    val onAccent = cssColor(MaterialTheme.colorScheme.onPrimary.toArgb())
    val pinSvg = spotPinSvg(accent, cssColor(MaterialTheme.colorScheme.surface.toArgb()))
    val currentOnPickLevel by rememberUpdatedState(onPickLevel)
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleLoaded by remember { mutableStateOf(false) }
    var zoom by remember { mutableStateOf(SPOT_PREVIEW_ZOOM) }
    var sizeChanges by remember { mutableStateOf(0) }
    val container = remember {
        addMapLibreBaseCss()
        setWorkerUrl(bundledMapLibreWorkerUrl())
        val created = document.createElement("div") as HTMLDivElement
        created.style.width = "100%"
        created.style.height = "100%"
        roundCorners(created, Radius.lg.value.toInt())
        addSpotPin(created, pinSvg, SpotPinShape.TIP_Y)
        created
    }
    DisposableEffect(container, spot) {
        val created = MapLibreMap(stillMapOptions(container, MAP_STYLE_URL, spot.latitude, spot.longitude, SPOT_PREVIEW_ZOOM))
        created.on("load") {
            addVenueLayers(created)
            styleLoaded = true
        }
        created.on("resize") { sizeChanges++ }
        map = created
        onDispose {
            map = null
            styleLoaded = false
            created.remove()
        }
    }
    LaunchedEffect(map, venueMap, sizeChanges) {
        val shown = map ?: return@LaunchedEffect
        val bounds = venueMap?.bounds ?: return@LaunchedEffect
        fitMapTo(shown, bounds.west, bounds.south, bounds.east, bounds.north, VENUE_MAP_FIT_PADDING)
        zoom = zoomOf(shown)
    }
    LaunchedEffect(map, styleLoaded, venueMap, shownLevel, zoom) {
        val shown = map?.takeIf { styleLoaded } ?: return@LaunchedEffect
        setSourceData(shown, VenueDrawing.SOURCE_ID, venueDrawingGeoJson(listOfNotNull(venueMap), steppedZoom(zoom), shownLevel))
    }
    LaunchedEffect(container, venueMap, shownLevel, accent, onAccent) {
        showSpotPin(container, venueMap == null)
        showLevelPicker(container, venueMap?.pickableLevels.orEmpty(), shownLevel, accent, onAccent) { currentOnPickLevel(it) }
    }
    LaunchedEffect(container, coveredByViewer) { showElement(container, !coveredByViewer) }
    Box(modifier.pointerHoverIcon(PointerIcon.Hand).clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onClick)) {
        WebElementView(factory = { container }, modifier = Modifier.fillMaxSize(), update = ::sendMapPointerToCompose)
    }
}

@OptIn(ExperimentalComposeUiApi::class, ExperimentalCoroutinesApi::class)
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
    val bottomSheetOpen by rememberAnyBottomSheetOpen()
    var pins by rememberAcrossNavigation("map pins") { mutableStateOf(emptyList<MapPin>()) }
    val currentPins by rememberUpdatedState(pins)
    val currentOnOpenEvent by rememberUpdatedState(onOpenEvent)
    val pinColor = cssColor(MaterialTheme.colorScheme.primary.toArgb())
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleLoaded by remember { mutableStateOf(false) }
    val visibleArea = remember { MutableStateFlow<GeoArea?>(null) }
    val maps = rememberVenueMapsWithoutNetwork(venueMaps, pins)
    var zoom by remember { mutableStateOf(0.0) }

    LaunchedEffect(events, query) {
        visibleArea.filterNotNull()
            .distinctUntilChanged()
            .flatMapLatest { area -> events.list(query.copy(area = area.expandedBy(VENUE_MAP_REACH_DEGREES)), MAP_EVENT_LIMIT) }
            .collect { listing -> pins = pinsOf(listing.events) }
    }

    var fittedToPins by remember { mutableStateOf(start != null) }
    LaunchedEffect(map, styleLoaded, pins) {
        val shown = map?.takeIf { styleLoaded } ?: return@LaunchedEffect
        setSourceData(shown, PIN_SOURCE_ID, geoJsonOf(pins))
        if (fittedToPins) return@LaunchedEffect
        val area = areaAround(pins) ?: return@LaunchedEffect
        fittedToPins = true
        fitMapTo(shown, area.west, area.south, area.east, area.north, FIT_PADDING_PX)
    }

    LaunchedEffect(map, styleLoaded, maps, zoom) {
        val shown = map?.takeIf { styleLoaded } ?: return@LaunchedEffect
        setSourceData(shown, VenueDrawing.SOURCE_ID, venueDrawingGeoJson(maps.largerThanEventPinAt(zoom), zoom))
    }

    val container = remember {
        addMapLibreBaseCss()
        setWorkerUrl(bundledMapLibreWorkerUrl())
        val created = document.createElement("div") as HTMLDivElement
        created.style.width = "100%"
        created.style.height = "100%"
        created
    }

    DisposableEffect(container) {
        val created = MapLibreMap(mapOptions(container, MAP_STYLE_URL))
        start?.let { jumpMapTo(created, it.latitude, it.longitude, it.zoom) }
        created.on("load") {
            addVenueLayers(created)
            addPinLayer(created, PIN_SOURCE_ID, PIN_LAYER_ID, pinColor, EventPinShape.RADIUS, EventPinShape.OUTLINE)
            pointAtHoveredPins(created, PIN_LAYER_ID)
            styleLoaded = true
            zoom = steppedZoom(zoomOf(created))
            visibleArea.value = visibleAreaOf(created)
        }
        created.on("moveend") {
            zoom = steppedZoom(zoomOf(created))
            visibleArea.value = visibleAreaOf(created)
        }
        created.on("click", PIN_LAYER_ID) { event ->
            val markerId = clickedMarkerId(event)
            currentPins.firstOrNull { it.markerId == markerId }?.let { currentOnOpenEvent(it.event) }
        }
        map = created
        onDispose { created.remove() }
    }

    if (!bottomSheetOpen) {
        WebElementView(factory = { container }, modifier = modifier.padding(contentPadding))
    }
}

private fun showElement(element: HTMLDivElement, shown: Boolean): Unit =
    js("{ element.style.visibility = shown ? '' : 'hidden'; }")

private fun confineMapToItsBoxAndShownParts(container: HTMLDivElement): Unit =
    js("{ container.parentElement.style.overflow = 'hidden'; container.parentElement.style.pointerEvents = 'none'; container.style.pointerEvents = 'auto'; }")

private fun onEscapeKey(container: HTMLDivElement, escape: () -> Unit): Unit =
    js("container.addEventListener('keydown', event => { if (event.key === 'Escape') escape(); })")

private fun onDragOrZoomByHand(map: MapLibreMap, moved: () -> Unit): Unit =
    js("map.on('movestart', event => { if (event.originalEvent) moved(); })")

private fun tappedLatitude(event: JsAny): Double = js("event.lngLat.lat")
private fun tappedLongitude(event: JsAny): Double = js("event.lngLat.lng")

private fun transformElement(element: HTMLDivElement, scale: Float, x: Float, y: Float, opacity: Float, clipPath: String): Unit = js("""{
    element.style.transform = 'translate(' + x + 'px, ' + y + 'px) scale(' + scale + ')';
    element.style.opacity = opacity;
    element.style.clipPath = clipPath;
}""")

private fun insetClipPath(visiblePart: Rect, full: Rect, cornerRadius: Float, density: Float) =
    "inset(${visiblePart.top / density}px ${(full.width - visiblePart.right) / density}px " +
        "${(full.height - visiblePart.bottom) / density}px ${visiblePart.left / density}px round ${cornerRadius}px)"

private fun clipPathAround(hole: Rect, full: Rect, cornerRadius: Float, density: Float): String {
    val left = hole.left / density
    val top = hole.top / density
    val right = hole.right / density
    val bottom = hole.bottom / density
    val radius = minOf(cornerRadius, (right - left) / 2, (bottom - top) / 2)
    fun corner(x: Float, y: Float) = "A$radius $radius 0 0 1 $x $y"
    return "path(evenodd, 'M0 0H${full.width / density}V${full.height / density}H0Z" +
        "M${left + radius} ${top}H${right - radius}${corner(right, top + radius)}V${bottom - radius}${corner(right - radius, bottom)}" +
        "H${left + radius}${corner(left, bottom - radius)}V${top + radius}${corner(left + radius, top)}Z')"
}

private fun spotGeoJson(spot: Component.Coordinates): String = buildJsonObject {
    put("type", "Feature")
    putJsonObject("geometry") {
        put("type", "Point")
        putJsonArray("coordinates") { add(spot.longitude); add(spot.latitude) }
    }
    putJsonObject("properties") {}
}.toString()

@OptIn(ExperimentalComposeUiApi::class)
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
    val accent = cssColor(MaterialTheme.colorScheme.primary.toArgb())
    val onAccent = cssColor(MaterialTheme.colorScheme.onPrimary.toArgb())
    val currentOnPickLevel by rememberUpdatedState(onPickLevel)
    val currentOnTap by rememberUpdatedState(onTap)
    val currentChipBounds by rememberUpdatedState(featureNameChipBounds)
    val density = LocalDensity.current.density
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var styleLoaded by remember { mutableStateOf(false) }
    var zoom by remember { mutableStateOf(SPOT_PICKER_ZOOM) }
    var sizeChanges by remember { mutableStateOf(0) }
    var movedByHand by remember { mutableStateOf(false) }
    var fullBounds by remember { mutableStateOf(Rect.Zero) }
    val bounds = venueMap.bounds
    val container = remember {
        addMapLibreBaseCss()
        setWorkerUrl(bundledMapLibreWorkerUrl())
        val created = document.createElement("div") as HTMLDivElement
        created.style.width = "100%"
        created.style.height = "100%"
        created.style.opacity = "0"
        onEscapeKey(created) { handleEscapeKey() }
        created
    }
    DisposableEffect(container) {
        val created = MapLibreMap(mapOptions(container, MAP_STYLE_URL))
        jumpMapTo(created, (bounds.south + bounds.north) / 2, (bounds.west + bounds.east) / 2, SPOT_PICKER_ZOOM)
        created.on("load") {
            addVenueLayers(created)
            addPinLayer(created, VENUE_SPOT_SOURCE_ID, VENUE_SPOT_LAYER_ID, accent, EventPinShape.RADIUS, EventPinShape.OUTLINE)
            setSourceData(created, VENUE_SPOT_SOURCE_ID, spotGeoJson(spot))
            styleLoaded = true
        }
        created.on("resize") { sizeChanges++ }
        created.on("zoomend") { zoom = steppedZoom(zoomOf(created)) }
        created.on("click") { event -> currentOnTap(MapPosition(tappedLatitude(event), tappedLongitude(event)), zoomOf(created)) }
        onDragOrZoomByHand(created) { movedByHand = true }
        map = created
        onDispose {
            map = null
            styleLoaded = false
            created.remove()
        }
    }
    LaunchedEffect(map, bounds, sizeChanges) {
        val shown = map?.takeUnless { movedByHand } ?: return@LaunchedEffect
        fitMapTo(shown, bounds.west, bounds.south, bounds.east, bounds.north, FULLSCREEN_VENUE_MAP_FIT_PADDING)
        zoom = steppedZoom(zoomOf(shown))
    }
    LaunchedEffect(map, styleLoaded, spot, venueMap, shownLevel, zoom) {
        val shown = map?.takeIf { styleLoaded } ?: return@LaunchedEffect
        val eventPin = MapPosition(spot.latitude, spot.longitude)
        setSourceData(shown, VenueDrawing.SOURCE_ID, venueDrawingGeoJson(listOf(venueMap), zoom, shownLevel, VenueMapLabels.EveryNamedFeature, eventPin))
    }
    LaunchedEffect(container, venueMap, shownLevel, accent, onAccent) {
        showLevelPicker(container, venueMap.pickableLevels, shownLevel, accent, onAccent) { currentOnPickLevel(it) }
    }
    LaunchedEffect(container, expansion, density) {
        snapshotFlow { Triple(expansion.frameWithin(fullBounds), fullBounds, currentChipBounds) }.collect { (frame, full, chip) ->
            val clipPath = when {
                frame.isExpanding -> insetClipPath(frame.visiblePart, full, frame.cornerRadius(Radius.lg.value), density)
                chip != null -> clipPathAround(chip.translate(-full.topLeft), full, FEATURE_NAME_CHIP_RADIUS.value, density)
                else -> "none"
            }
            val shownOpacity = if (full.isEmpty) 0f else frame.progress
            transformElement(container, frame.scale, frame.offset.x / density, frame.offset.y / density, shownOpacity, clipPath)
        }
    }
    Box(modifier.padding(top = topBarHeight).onGloballyPositioned { fullBounds = it.boundsInRoot() }) {
        WebElementView(factory = { container }, modifier = Modifier.fillMaxSize(), update = ::confineMapToItsBoxAndShownParts)
    }
}
