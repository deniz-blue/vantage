package blue.deniz.vantage.core

import directory.evnt.Component
import directory.evnt.OpenEvnt
import directory.evnt.Venue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val LATITUDE_DEGREES_PER_METER = 1.0 / 111_195

class SamePlaceTest {
    private fun at(metersNorth: Double, uncertainty: Double? = null, vararg others: Component) = Venue(
        components = listOf(Component.Coordinates(54.9117 + metersNorth * LATITUDE_DEGREES_PER_METER, 24.8121, uncertainty)) + others,
    )

    private fun identified(type: String, id: String) = Venue(components = listOf(Component.PlaceId(type, id)))

    @Test
    fun aSharedPlaceIdIsTheSamePlaceHoweverFarApartTheCoordinatesAre() {
        val here = at(0.0, null, Component.PlaceId("osm", "node/1"))
        assertTrue(here.isSamePlaceAs(at(5_000.0, null, Component.PlaceId("osm", "node/1"))))
        assertTrue(identified("osm", "node/1").isSamePlaceAs(here))
    }

    @Test
    fun aPlaceIdMustMatchInBothTypeAndId() {
        assertFalse(identified("osm", "node/1").isSamePlaceAs(identified("google", "node/1")))
        assertFalse(identified("osm", "node/1").isSamePlaceAs(identified("osm", "node/2")))
    }

    @Test
    fun differentPlaceIdsStillMatchByDistance() {
        assertTrue(at(0.0, null, Component.PlaceId("osm", "node/1")).isSamePlaceAs(at(20.0, null, Component.PlaceId("osm", "way/2"))))
    }

    @Test
    fun coordinatesWithinAHundredMetersAreTheSamePlace() {
        assertTrue(at(0.0).isSamePlaceAs(at(99.0)))
        assertFalse(at(0.0).isSamePlaceAs(at(101.0)))
    }

    @Test
    fun theLargerUncertaintyWidensTheDistance() {
        assertTrue(at(0.0, 50.0).isSamePlaceAs(at(400.0, 500.0)))
        assertTrue(at(0.0, 500.0).isSamePlaceAs(at(400.0)))
        assertFalse(at(0.0, 300.0).isSamePlaceAs(at(400.0, 300.0)))
    }

    @Test
    fun aSmallUncertaintyDoesNotNarrowTheDistance() {
        assertTrue(at(0.0, 5.0).isSamePlaceAs(at(80.0, 5.0)))
    }

    @Test
    fun matchingNamesAndAddressesAloneAreNotTheSamePlace() {
        val written = Venue(name = mapOf("en" to "Hall B"), address = "Gedimino pr. 9")
        assertFalse(written.isSamePlaceAs(written))
        assertFalse(written.isSamePlaceAs(at(0.0)))
    }

    @Test
    fun otherEventsAtAPlaceLeaveOutTheViewedOne() {
        fun event(id: String, venue: Venue?) = ResolvedEvent(id = id, data = OpenEvnt(id = id, name = emptyMap(), venue = venue))
        val events = listOf(event("viewed", at(0.0)), event("near", at(30.0)), event("far", at(900.0)), event("nowhere", null), ResolvedEvent(id = "unread"))
        assertEquals(setOf("near"), events.idsOfOtherEventsAt(at(0.0), "viewed"))
        assertEquals(setOf("viewed", "near"), events.idsOfOtherEventsAt(at(0.0), null))
    }
}
