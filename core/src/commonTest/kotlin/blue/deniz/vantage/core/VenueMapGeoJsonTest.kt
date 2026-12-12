package blue.deniz.vantage.core

import directory.evnt.OpenEvnt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val SQUARE = "[[[25.0,54.0],[25.002,54.0],[25.002,54.001],[25.0,54.001],[25.0,54.0]]]"

private fun collection(vararg features: String) = """{"type":"FeatureCollection","attribution":"x","features":[${features.joinToString(",")}]}"""

private fun feature(type: String, coordinates: String, properties: String = "{}") =
    """{"type":"Feature","geometry":{"type":"$type","coordinates":$coordinates},"properties":$properties}"""

private fun parsed(vararg features: String) = assertNotNull(parseVenueMapGeoJsonText(collection(*features)))

private fun venueWith(componentFields: String) = OpenEvnt.parse(
    """{"v":"0.2","id":"urn:x:v","name":{"en":"V"},"venue":{"components":[{"${'$'}type":"$VENUE_MAP_COMPONENT_TYPE",$componentFields}]}}""",
).venue!!

class VenueMapGeoJsonTest {
    @Test
    fun readsTheFourGeometriesWithTheirProperties() {
        val map = parsed(
            feature("Polygon", SQUARE, """{"name":"Hall","kind":"building","level":1,"colour":"red"}"""),
            feature("MultiPolygon", "[$SQUARE,$SQUARE]", """{"kind":"water"}"""),
            feature("LineString", "[[25.0,54.0],[25.001,54.001,120]]", """{"kind":"path"}"""),
            feature("Point", "[25.001,54.0005]", """{"kind":"entrance","level":0}"""),
        )
        val (hall, pond, path, door) = map.features
        assertEquals(listOf("Hall", "building", 1), listOf(hall.name, hall.kind, hall.level))
        assertEquals(5, assertIs<VenueShape.Areas>(hall.shape).polygons.single().single().size)
        assertEquals(2, assertIs<VenueShape.Areas>(pond.shape).polygons.size)
        assertNull(pond.name)
        assertNull(pond.level)
        assertEquals(MapPosition(54.001, 25.001), assertIs<VenueShape.Line>(path.shape).positions.last())
        assertEquals(MapPosition(54.0005, 25.001), assertIs<VenueShape.Spot>(door.shape).position)
        assertEquals(GeoArea(south = 54.0, west = 25.0, north = 54.001, east = 25.002), map.bounds)
    }

    @Test
    fun leavesOutFeaturesItCannotDraw() {
        val map = parsed(
            feature("GeometryCollection", "[]"),
            feature("LineString", "[[25.0,54.0]]"),
            feature("Polygon", "[[[25.0,54.0],[25.1,54.0],[25.0,54.0]]]"),
            feature("Point", "[200.0,54.0]"),
            feature("Point", """["25.0","54.0"]"""),
            """{"type":"Feature","geometry":null,"properties":null}""",
            feature("Point", "[25.0,54.0]", """{"level":"2","name":" "}"""),
        )
        assertEquals(listOf(VenueFeature(VenueShape.Spot(MapPosition(54.0, 25.0)))), map.features)
    }

    @Test
    fun readsNothingFromWhatIsNotAFeatureCollection() {
        for (text in listOf("", "<html>", "[]", "{}", """{"type":"Feature"}""", collection(), """{"type":"FeatureCollection"}""")) {
            assertNull(parseVenueMapGeoJsonText(text), text)
        }
    }

    @Test
    fun offersLevelsOnlyWhenSomethingIsAboveOrBelowTheGround() {
        val ground = feature("Point", "[25.0,54.0]", """{"level":0}""")
        val outdoors = feature("Point", "[25.0,54.0]")
        assertEquals(emptyList(), parsed(ground, outdoors).pickableLevels)

        val upstairs = feature("Point", "[25.0,54.0]", """{"level":2}""")
        val cellar = feature("Point", "[25.0,54.0]", """{"level":-1}""")
        val map = parsed(outdoors, upstairs, cellar)
        assertEquals(listOf(2, 0, -1), map.pickableLevels)
        assertEquals(listOf(null, 2), map.featuresShownOnLevel(2).map { it.level })
        assertEquals(listOf<Int?>(null), map.featuresShownOnLevel(GROUND_LEVEL).map { it.level })
    }

    @Test
    fun takesInlineDataOverAnAddress() {
        val inline = venueWith(""""url":"https://example.com/venue.geojson","data":${collection(feature("Point", "[25.0,54.0]"))}""")
        val source = assertIs<VenueMapSource.Inline>(inline.mapSource)
        assertNotNull(parseVenueMapGeoJson(source.geoJson))
    }

    @Test
    fun downloadsOnlyFromHttps() {
        assertEquals(VenueMapSource.Download("https://example.com/v.geojson"), venueWith(""""url":"https://example.com/v.geojson","data":null""").mapSource)
        assertNull(venueWith(""""url":"http://example.com/v.geojson"""").mapSource)
        assertNull(venueWith(""""url":7""").mapSource)
    }

    @Test
    fun measuresAnAreaOnScreenAndFindsItsMiddle() {
        val square = parsed(feature("Polygon", SQUARE)).features.single().shape as VenueShape.Areas
        val centre = square.centreOfLargestArea()
        assertTrue(kotlin.math.abs(centre.latitude - 54.0005) < 1e-9 && kotlin.math.abs(centre.longitude - 25.001) < 1e-9)
        val bounds = square.positions.boundingArea()
        assertEquals(2 * bounds.widthInMapPoints(17.0), bounds.widthInMapPoints(18.0), 1e-9)
        assertTrue(bounds.heightInMapPoints(17.0) in 0.8 * bounds.widthInMapPoints(17.0)..0.9 * bounds.widthInMapPoints(17.0))
    }
}
