package blue.deniz.vantage.app.ui

import blue.deniz.vantage.core.GROUND_LEVEL
import blue.deniz.vantage.core.GeoArea
import blue.deniz.vantage.core.MapPosition
import blue.deniz.vantage.core.VenueFeature
import blue.deniz.vantage.core.VenueMap
import blue.deniz.vantage.core.VenueShape
import blue.deniz.vantage.core.boundingArea
import blue.deniz.vantage.core.centreOfLargestArea
import blue.deniz.vantage.core.heightInMapPoints
import blue.deniz.vantage.core.widthInMapPoints
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.math.floor

object VenueDrawing {
    const val EMPTY = """{"type":"FeatureCollection","features":[]}"""
    const val SOURCE_ID = "venue-map"

    const val SHAPE = "shape"
    const val AREA = "area"
    const val DASHED = "dashed"
    const val LINE = "line"
    const val SPOT = "spot"
    const val LABEL = "label"
    const val SPOT_LABEL = "spot-label"
    const val LINE_LABEL = "line-label"

    const val FILL = "fill"
    const val STROKE = "stroke"
    const val TEXT = "text"

    const val FILL_OPACITY = 0.9f
    const val OUTLINE_WIDTH = 1.5f
    const val LINE_WIDTH = 3f
    const val DASH_LENGTH = 3f
    const val DASH_GAP = 2f
    const val SPOT_RADIUS = 4f
    const val SPOT_OUTLINE = 2f
    const val TEXT_SIZE = 11f
    const val TEXT_HALO = 1.2f
    const val TEXT_MAX_WIDTH_EMS = 30f
    const val SPOT_TEXT_OFFSET_EMS = 0.7f
    const val LINE_TEXT_OFFSET_EMS = -0.9f
    const val TEXT_FONT = "Noto Sans Regular"
    const val TEXT_COLOR = "#FFFFFF"
    const val TEXT_HALO_COLOR = "#0F0F11"
}

private const val ZOOM_STEPS_PER_LEVEL = 4
private const val TEXT_POINTS_PER_CHARACTER = 6.0
private const val TEXT_OVERHANG = 1.4
private const val GROUNDS_KIND = "grounds"
private const val NO_OUTLINE = "rgba(0,0,0,0)"

enum class VenueMapLabels { MainAreas, EveryNamedFeature }

private class VenueKindStyle(val kind: String, val fill: String, val stroke: String, val showsName: Boolean = false)

private val KIND_STYLES_FROM_BOTTOM = listOf(
    VenueKindStyle(GROUNDS_KIND, fill = "#A97DFF", stroke = "#A97DFF"),
    VenueKindStyle("water", fill = "#1F3566", stroke = "#4C6CAD", showsName = true),
    VenueKindStyle("parking", fill = "#3A3A40", stroke = "#A9A9AF", showsName = true),
    VenueKindStyle("terrace", fill = "#4B3F6B", stroke = NO_OUTLINE),
    VenueKindStyle("path", fill = "#D4D4D8", stroke = "#D4D4D8"),
    VenueKindStyle("pier", fill = "#77777E", stroke = "#A9A9AF"),
    VenueKindStyle("building", fill = "#8456E8", stroke = "#C4B0FF", showsName = true),
    VenueKindStyle("sauna", fill = "#A855C7", stroke = "#E2B6F2"),
    VenueKindStyle("entrance", fill = "#FFFFFF", stroke = "#0F0F11"),
)

private val OTHER_KIND_STYLE = VenueKindStyle("", fill = "#55555C", stroke = "#A9A9AF")

private val VenueFeature.style get() = KIND_STYLES_FROM_BOTTOM.firstOrNull { it.kind == kind } ?: OTHER_KIND_STYLE

private val VenueFeature.drawRank: Int
    get() = if (style === OTHER_KIND_STYLE) 1 else KIND_STYLES_FROM_BOTTOM.indexOf(style) * 2

private val VenueFeature.isOffTheGround get() = (level ?: GROUND_LEVEL) != GROUND_LEVEL

fun steppedZoom(zoom: Double): Double = floor(zoom * ZOOM_STEPS_PER_LEVEL) / ZOOM_STEPS_PER_LEVEL

fun List<VenueMap>.largerThanEventPinAt(zoom: Double): List<VenueMap> = filter {
    val bounds = it.bounds
    maxOf(bounds.widthInMapPoints(zoom), bounds.heightInMapPoints(zoom)) > EventPinShape.DIAMETER
}

fun venueDrawingGeoJson(
    maps: List<VenueMap>,
    zoom: Double,
    level: Int = GROUND_LEVEL,
    labels: VenueMapLabels = VenueMapLabels.MainAreas,
    eventPin: MapPosition? = null,
): String {
    val features = maps.flatMap { it.featuresShownOnLevel(level) }.sortedWith(compareBy({ it.isOffTheGround }, { it.drawRank }))
    val namedInOrderOfClaimingSpace = features.sortedWith(compareBy({ it.kind == GROUNDS_KIND }, { !it.style.showsName }, { it.level == null }))
    return buildJsonObject {
        put("type", "FeatureCollection")
        put("features", JsonArray(features.map(::drawnShapeOf) + namedInOrderOfClaimingSpace.mapNotNull { drawnNameOf(it, zoom, labels, eventPin) }))
    }.toString()
}

private fun drawnShapeOf(feature: VenueFeature): JsonObject {
    val shape = feature.shape
    val drawnAs = when {
        shape is VenueShape.Spot -> VenueDrawing.SPOT
        feature.kind == GROUNDS_KIND -> VenueDrawing.DASHED
        shape is VenueShape.Line -> VenueDrawing.LINE
        else -> VenueDrawing.AREA
    }
    return geoJsonFeature(geometryOf(shape)) {
        put(VenueDrawing.SHAPE, drawnAs)
        put(VenueDrawing.FILL, feature.style.fill)
        put(VenueDrawing.STROKE, feature.style.stroke)
    }
}

private fun drawnNameOf(feature: VenueFeature, zoom: Double, labels: VenueMapLabels, eventPin: MapPosition?): JsonObject? {
    val name = feature.name ?: return null
    val shape = feature.shape
    if (labels == VenueMapLabels.MainAreas && !(feature.style.showsName && shape is VenueShape.Areas)) return null
    val (drawnAs, anchor) = when (shape) {
        is VenueShape.Areas -> {
            val bounds = shape.positions.boundingArea()
            val fits = textFitsWithin(name.length * TEXT_POINTS_PER_CHARACTER, bounds.widthInMapPoints(zoom)) &&
                textFitsWithin(VenueDrawing.TEXT_SIZE.toDouble(), bounds.heightInMapPoints(zoom))
            if (!fits) return null
            val centre = shape.centreOfLargestArea()
            VenueDrawing.LABEL to VenueShape.Spot(eventPin?.let { centre.clearOfPin(it, name, zoom) } ?: centre)
        }
        is VenueShape.Line -> VenueDrawing.LINE_LABEL to shape
        is VenueShape.Spot -> VenueDrawing.SPOT_LABEL to shape
    }
    return geoJsonFeature(geometryOf(anchor)) {
        put(VenueDrawing.SHAPE, drawnAs)
        put(VenueDrawing.TEXT, name)
    }
}

private fun MapPosition.clearOfPin(pin: MapPosition, text: String, zoom: Double): MapPosition {
    val gap = listOf(this, pin).boundingArea()
    val pinRadius = EventPinShape.DIAMETER / 2.0
    val covered = gap.widthInMapPoints(zoom) < text.length * TEXT_POINTS_PER_CHARACTER / 2 + pinRadius &&
        gap.heightInMapPoints(zoom) < VenueDrawing.TEXT_SIZE / 2 + pinRadius
    if (!covered) return this
    val pointsPerDegreeNorth = GeoArea(pin.latitude, pin.longitude, pin.latitude + 1, pin.longitude).heightInMapPoints(zoom)
    return MapPosition(pin.latitude + (pinRadius + VenueDrawing.TEXT_SIZE) / pointsPerDegreeNorth, pin.longitude)
}

private fun textFitsWithin(textPoints: Double, availablePoints: Double) = textPoints <= availablePoints * TEXT_OVERHANG

private fun geoJsonFeature(geometry: JsonObject, properties: JsonObjectBuilder.() -> Unit) = buildJsonObject {
    put("type", "Feature")
    put("geometry", geometry)
    putJsonObject("properties", properties)
}

private fun geometryOf(shape: VenueShape): JsonObject {
    val (type, coordinates) = when (shape) {
        is VenueShape.Spot -> "Point" to coordinatesOf(shape.position)
        is VenueShape.Line -> "LineString" to JsonArray(shape.positions.map(::coordinatesOf))
        is VenueShape.Areas -> "MultiPolygon" to JsonArray(shape.polygons.map { rings -> JsonArray(rings.map { JsonArray(it.map(::coordinatesOf)) }) })
    }
    return buildJsonObject {
        put("type", type)
        put("coordinates", coordinates)
    }
}

private fun coordinatesOf(position: MapPosition) = buildJsonArray {
    add(position.longitude)
    add(position.latitude)
}
