package blue.deniz.vantage.core

import directory.evnt.Component
import directory.evnt.Venue
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow

const val VENUE_MAP_COMPONENT_TYPE = "lt.tsx.vantage.geojson#0"
const val GROUND_LEVEL = 0

private const val MAP_TILE_POINTS = 512.0
private const val SPOT_TAP_REACH_POINTS = 16.0
private const val LINE_TAP_REACH_POINTS = 8.0

sealed interface VenueMapSource {
    data class Inline(val geoJson: JsonElement) : VenueMapSource

    data class Download(val url: String) : VenueMapSource
}

val Venue.mapSource: VenueMapSource?
    get() {
        val fields = components.orEmpty()
            .filterIsInstance<Component.Unknown>()
            .firstOrNull { it.typeId == VENUE_MAP_COMPONENT_TYPE }
            ?.fields ?: return null
        fields["data"]?.takeUnless { it is JsonNull }?.let { return VenueMapSource.Inline(it) }
        return fields["url"].stringOrNull()?.takeIf { it.startsWith("https://", ignoreCase = true) }?.let(VenueMapSource::Download)
    }

data class MapPosition(val latitude: Double, val longitude: Double)

sealed interface VenueShape {
    val positions: List<MapPosition>

    data class Areas(val polygons: List<List<List<MapPosition>>>) : VenueShape {
        override val positions get() = polygons.flatten().flatten()
    }

    data class Line(override val positions: List<MapPosition>) : VenueShape

    data class Spot(val position: MapPosition) : VenueShape {
        override val positions get() = listOf(position)
    }
}

data class VenueFeature(val shape: VenueShape, val name: String? = null, val kind: String? = null, val level: Int? = null)

data class VenueMap(val features: List<VenueFeature>) {
    val bounds: GeoArea get() = features.flatMap { it.shape.positions }.boundingArea()

    val pickableLevels: List<Int>
        get() {
            val levels = features.mapNotNull { it.level }
            if (levels.all { it == GROUND_LEVEL }) return emptyList()
            return (levels + GROUND_LEVEL).distinct().sortedDescending()
        }

    fun featuresShownOnLevel(level: Int): List<VenueFeature> = features.filter { it.level == null || it.level == level }

    fun namedFeatureAt(position: MapPosition, level: Int, zoom: Double): VenueFeature? {
        val named = featuresShownOnLevel(level).filter { it.name != null }
        fun withSmallest(measure: (VenueShape) -> Double?) =
            named.mapNotNull { feature -> measure(feature.shape)?.let { feature to it } }.minByOrNull { it.second }?.first
        return withSmallest { shape ->
            (shape as? VenueShape.Spot)?.let { position.mapPointsToSegment(it.position, it.position, zoom) }?.takeIf { it <= SPOT_TAP_REACH_POINTS }
        } ?: withSmallest { shape ->
            (shape as? VenueShape.Line)?.positions?.zipWithNext()?.minOf { position.mapPointsToSegment(it.first, it.second, zoom) }?.takeIf { it <= LINE_TAP_REACH_POINTS }
        } ?: withSmallest { shape -> (shape as? VenueShape.Areas)?.sizeOfPolygonAt(position) }
    }
}

fun List<MapPosition>.boundingArea() =
    GeoArea(south = minOf { it.latitude }, west = minOf { it.longitude }, north = maxOf { it.latitude }, east = maxOf { it.longitude })

private fun mapPointsPerDegreeOfLongitude(zoom: Double) = MAP_TILE_POINTS * 2.0.pow(zoom) / 360

fun GeoArea.widthInMapPoints(zoom: Double): Double = (east - west) * mapPointsPerDegreeOfLongitude(zoom)

fun GeoArea.heightInMapPoints(zoom: Double): Double =
    (north - south) / cos((north + south) / 2 * PI / 180) * mapPointsPerDegreeOfLongitude(zoom)

fun GeoArea.expandedBy(degrees: Double) = GeoArea(
    south = (south - degrees).coerceAtLeast(-90.0),
    west = (west - degrees).coerceAtLeast(-180.0),
    north = (north + degrees).coerceAtMost(90.0),
    east = (east + degrees).coerceAtMost(180.0),
)

fun VenueShape.Areas.centreOfLargestArea(): MapPosition =
    polygons.map { it.first() }.maxBy { abs(it.doubledSignedArea()) }.centroid()

private fun MapPosition.towards(other: MapPosition, fraction: Double) =
    MapPosition(latitude + (other.latitude - latitude) * fraction, longitude + (other.longitude - longitude) * fraction)

private fun MapPosition.mapPointsToSegment(start: MapPosition, end: MapPosition, zoom: Double): Double {
    val acrossScale = mapPointsPerDegreeOfLongitude(zoom)
    val upScale = acrossScale / cos(latitude * PI / 180)
    val startAcross = (start.longitude - longitude) * acrossScale
    val startUp = (start.latitude - latitude) * upScale
    val across = (end.longitude - start.longitude) * acrossScale
    val up = (end.latitude - start.latitude) * upScale
    val squaredLength = across * across + up * up
    val along = if (squaredLength == 0.0) 0.0 else (-(startAcross * across + startUp * up) / squaredLength).coerceIn(0.0, 1.0)
    return hypot(startAcross + across * along, startUp + up * along)
}

private fun List<MapPosition>.encloses(position: MapPosition): Boolean =
    zip(drop(1) + first()).count { (from, to) ->
        (from.latitude > position.latitude) != (to.latitude > position.latitude) &&
            position.longitude < from.towards(to, (position.latitude - from.latitude) / (to.latitude - from.latitude)).longitude
    } % 2 == 1

private fun VenueShape.Areas.sizeOfPolygonAt(position: MapPosition): Double? =
    polygons.filter { rings -> rings.count { it.encloses(position) } % 2 == 1 }.minOfOrNull { abs(it.first().doubledSignedArea()) }

private fun List<MapPosition>.edgesFromFirst(): List<Pair<MapPosition, MapPosition>> {
    val origin = first()
    val moved = map { MapPosition(it.latitude - origin.latitude, it.longitude - origin.longitude) }
    return moved.zip(moved.drop(1) + moved.first())
}

private fun cross(edge: Pair<MapPosition, MapPosition>) =
    edge.first.longitude * edge.second.latitude - edge.second.longitude * edge.first.latitude

private fun List<MapPosition>.doubledSignedArea(): Double = edgesFromFirst().sumOf(::cross)

private fun List<MapPosition>.centroid(): MapPosition {
    val area = doubledSignedArea()
    if (area == 0.0) return MapPosition(sumOf { it.latitude } / size, sumOf { it.longitude } / size)
    val edges = edgesFromFirst()
    val latitude = edges.sumOf { (it.first.latitude + it.second.latitude) * cross(it) } / (3 * area)
    val longitude = edges.sumOf { (it.first.longitude + it.second.longitude) * cross(it) } / (3 * area)
    return MapPosition(first().latitude + latitude, first().longitude + longitude)
}
