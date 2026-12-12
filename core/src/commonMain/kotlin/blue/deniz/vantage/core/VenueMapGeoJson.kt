package blue.deniz.vantage.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

private const val SMALLEST_RING_POSITIONS = 4
private const val SMALLEST_LINE_POSITIONS = 2

fun parseVenueMapGeoJson(geoJson: JsonElement): VenueMap? {
    val collection = geoJson as? JsonObject ?: return null
    if (collection["type"].stringOrNull() != "FeatureCollection") return null
    val features = (collection["features"] as? JsonArray ?: return null).mapNotNull(::venueFeatureOf)
    return if (features.isEmpty()) null else VenueMap(features)
}

private fun venueFeatureOf(element: JsonElement): VenueFeature? {
    val feature = element as? JsonObject ?: return null
    val shape = (feature["geometry"] as? JsonObject)?.let(::venueShapeOf) ?: return null
    val properties = feature["properties"] as? JsonObject
    return VenueFeature(
        shape = shape,
        name = properties?.get("name").stringOrNull()?.takeIf { it.isNotBlank() },
        kind = properties?.get("kind").stringOrNull(),
        level = (properties?.get("level") as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull,
    )
}

private fun venueShapeOf(geometry: JsonObject): VenueShape? {
    val coordinates = geometry["coordinates"] as? JsonArray ?: return null
    return when (geometry["type"].stringOrNull()) {
        "Point" -> positionOf(coordinates)?.let(VenueShape::Spot)
        "LineString" -> positionsOf(coordinates, SMALLEST_LINE_POSITIONS)?.let(VenueShape::Line)
        "Polygon" -> ringsOf(coordinates)?.let { VenueShape.Areas(listOf(it)) }
        "MultiPolygon" -> allOrNone(coordinates) { (it as? JsonArray)?.let(::ringsOf) }?.let(VenueShape::Areas)
        else -> null
    }
}

private fun <T> allOrNone(elements: JsonArray, read: (JsonElement) -> T?): List<T>? {
    val values = elements.mapNotNull(read)
    return values.takeIf { it.isNotEmpty() && it.size == elements.size }
}

private fun ringsOf(polygon: JsonArray): List<List<MapPosition>>? =
    allOrNone(polygon) { ring -> (ring as? JsonArray)?.let { positionsOf(it, SMALLEST_RING_POSITIONS) } }

private fun positionsOf(elements: JsonArray, atLeast: Int): List<MapPosition>? =
    allOrNone(elements) { (it as? JsonArray)?.let(::positionOf) }?.takeIf { it.size >= atLeast }

private fun positionOf(pair: JsonArray): MapPosition? {
    val longitude = (pair.getOrNull(0) as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull ?: return null
    val latitude = (pair.getOrNull(1) as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull ?: return null
    if (longitude !in -180.0..180.0 || latitude !in -90.0..90.0) return null
    return MapPosition(latitude, longitude)
}
