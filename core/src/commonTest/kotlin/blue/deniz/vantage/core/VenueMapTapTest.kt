package blue.deniz.vantage.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val ZOOM = 17.0

private fun square(south: Double, west: Double, size: Double) = listOf(
    MapPosition(south, west),
    MapPosition(south, west + size),
    MapPosition(south + size, west + size),
    MapPosition(south + size, west),
    MapPosition(south, west),
)

private fun area(name: String?, vararg rings: List<MapPosition>, level: Int? = null) =
    VenueFeature(VenueShape.Areas(listOf(rings.toList())), name, level = level)

private val grounds = area("Grounds", square(54.0, 25.0, 0.004))
private val hall = area("Hall", square(54.001, 25.001, 0.001), level = 0)
private val loft = area("Loft", square(54.001, 25.001, 0.001), level = 1)
private val shed = area(null, square(54.003, 25.003, 0.0005))
private val ring = area("Track", square(54.01, 25.01, 0.003), square(54.011, 25.011, 0.001))
private val path = VenueFeature(VenueShape.Line(listOf(MapPosition(54.0035, 25.0), MapPosition(54.0035, 25.002))), "Path")
private val door = VenueFeature(VenueShape.Spot(MapPosition(54.0015, 25.0015)), "Door", level = 0)
private val map = VenueMap(listOf(grounds, hall, loft, shed, ring, path, door))

private fun tapped(latitude: Double, longitude: Double, level: Int = 0) = map.namedFeatureAt(MapPosition(latitude, longitude), level, ZOOM)?.name

class VenueMapTapTest {
    @Test
    fun theSmallestAreaUnderTheTapWins() {
        assertEquals("Hall", tapped(54.0012, 25.0012))
        assertEquals("Grounds", tapped(54.0005, 25.0005))
    }

    @Test
    fun onlyTheShownLevelAndFeaturesWithoutOneAreTappable() {
        assertEquals("Loft", tapped(54.0012, 25.0012, level = 1))
        assertEquals("Grounds", tapped(54.0012, 25.0012, level = 2))
    }

    @Test
    fun unnamedFeaturesAreNotTappable() {
        assertEquals("Grounds", tapped(54.00325, 25.00325))
    }

    @Test
    fun spotsAndLinesAreReachedFromNearby() {
        assertEquals("Door", tapped(54.00152, 25.00152))
        assertEquals("Path", tapped(54.00351, 25.001))
    }

    @Test
    fun emptyMapAndHolesHaveNothing() {
        assertNull(tapped(54.02, 25.02))
        assertNull(tapped(54.0115, 25.0115))
        assertEquals("Track", tapped(54.0105, 25.0105))
    }
}
