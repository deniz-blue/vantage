package blue.deniz.vantage.core

import directory.evnt.Component
import directory.evnt.Venue
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private const val SAME_PLACE_RADIUS_METERS = 100.0
private const val EARTH_RADIUS_METERS = 6_371_000.0

fun Venue.isSamePlaceAs(other: Venue): Boolean {
    if (placeIds.any { it in other.placeIds }) return true
    val here = coordinates ?: return false
    val there = other.coordinates ?: return false
    val radius = maxOf(SAME_PLACE_RADIUS_METERS, here.uncertainty ?: 0.0, there.uncertainty ?: 0.0)
    return here.metersTo(there) <= radius
}

fun List<ResolvedEvent>.idsOfOtherEventsAt(venue: Venue, viewedEventId: String?): Set<String> =
    filter { it.id != viewedEventId && it.data?.venue?.isSamePlaceAs(venue) == true }.mapNotNull { it.id }.toSet()

private val Venue.placeIds: List<Component.PlaceId>
    get() = components.orEmpty().filterIsInstance<Component.PlaceId>()

private fun Component.Coordinates.metersTo(other: Component.Coordinates): Double {
    val latitudeHalfChord = sin((other.latitude - latitude).toRadians() / 2)
    val longitudeHalfChord = sin((other.longitude - longitude).toRadians() / 2)
    val haversine = latitudeHalfChord * latitudeHalfChord +
        cos(latitude.toRadians()) * cos(other.latitude.toRadians()) * longitudeHalfChord * longitudeHalfChord
    return 2 * EARTH_RADIUS_METERS * asin(sqrt(haversine.coerceAtMost(1.0)))
}

private fun Double.toRadians() = this * PI / 180
