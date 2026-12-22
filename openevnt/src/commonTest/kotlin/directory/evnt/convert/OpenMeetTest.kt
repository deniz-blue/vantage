package directory.evnt.convert

import directory.evnt.Component
import directory.evnt.Media
import directory.evnt.Occurrence
import directory.evnt.OpenEvnt
import directory.evnt.PartialDate
import directory.evnt.Venue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val PAGE = "https://platform.openmeet.net/events/walk-abc123"

private fun read(json: String) = OpenMeet.read(json, ConvertOptions(id = PAGE)).also { assertEquals(emptyList(), OpenEvnt.issuesOf(it.toJson())) }

private fun date(text: String) = PartialDate.parse(text)

class OpenMeetTest {
    @Test
    fun readsAnEventMadeOnOpenMeet() {
        val event = read(
            """
            {
              "slug": "walk-abc123", "name": "Winter Walk", "type": "in-person", "status": "published",
              "description": "Bring **boots**.",
              "startDate": "2026-12-26T16:00:00.000Z", "endDate": "2026-12-26T19:00:00.000Z", "timeZone": "Europe/Vilnius",
              "location": "Vingis Park, Vilnius", "lat": 54.68, "lon": 25.24, "locationOnline": null,
              "image": { "path": "https://cdn.example.com/walk.jpg", "mimeType": "image/jpeg" }, "group": null
            }
            """,
        )

        assertEquals(PAGE, event.id)
        assertEquals(mapOf("en" to "Winter Walk"), event.name)
        assertNull(event.status)
        assertEquals(listOf(Occurrence(start = date("2026-12-26T18:00[Europe/Vilnius]"), end = date("2026-12-26T21:00[Europe/Vilnius]"))), event.occurrences)
        assertEquals(Venue(address = "Vingis Park, Vilnius", components = listOf(Component.Coordinates(54.68, 25.24))), event.venue)
        assertEquals(
            listOf(
                Component.SplashMedia(Media(sources = listOf(Media.Source("https://cdn.example.com/walk.jpg", "image/jpeg"))), listOf("background", "poster")),
                Component.PlainText(mapOf("en" to "Bring **boots**.")),
            ),
            event.components,
        )
    }

    @Test
    fun takesTheVenueNameLinksAndPictureFromTheAtprotoRecord() {
        val event = read(
            """
            {
              "slug": "walk-abc123", "name": "Toy Con", "status": "published", "sourceType": "bluesky",
              "sourceId": "at://did:plc:abc/community.lexicon.calendar.event/3my",
              "description": "No description provided",
              "startDate": "2028-10-20T05:00:00.000Z", "endDate": "2028-10-22T04:59:59.000Z", "timeZone": "UTC",
              "location": "Castine Center, Mandeville, LA", "lat": 30.35, "lon": -90.02,
              "atprotoRecord": {
                "${'$'}type": "community.lexicon.calendar.event", "name": "Toy Con", "timezone": "America/Chicago",
                "uris": [
                  { "uri": "https://fancons.example/toy-con", "name": "FanCons" },
                  { "uri": "https://platform.openmeet.net/events/walk-abc123", "name": "OpenMeet Event", "source": "net.openmeet" }
                ],
                "locations": [
                  { "${'$'}type": "community.lexicon.location.address", "name": "Castine Center", "country": "US" },
                  { "${'$'}type": "community.lexicon.location.geo", "latitude": "30.353575", "longitude": "-90.0234029" }
                ],
                "media": [ { "role": "thumbnail", "content": { "ref": { "${'$'}link": "bafkrei1" }, "mimeType": "image/jpeg" } } ]
              }
            }
            """,
        )

        assertEquals(listOf(Occurrence(start = date("2028-10-20T00:00[America/Chicago]"), end = date("2028-10-21T23:59[America/Chicago]"))), event.occurrences)
        assertEquals(
            Venue(mapOf("en" to "Castine Center"), "Castine Center, Mandeville, LA", "US", listOf(Component.Coordinates(30.35, -90.02))),
            event.venue,
        )
        assertEquals(
            listOf(
                Component.Link("https://fancons.example/toy-con", mapOf("en" to "FanCons")),
                Component.SplashMedia(
                    Media(sources = listOf(Media.Source("https://blobs.blue/did:plc:abc/blob/bafkrei1", "image/jpeg"))),
                    listOf("thumbnail", "background", "poster"),
                ),
            ),
            event.components,
        )
    }

    @Test
    fun aCancelledOnlineAllDayEventKeepsItsLink() {
        val event = read(
            """
            {
              "slug": "walk-abc123", "name": "Call", "type": "online", "status": "cancelled", "isAllDay": true,
              "startDate": "2026-12-26T00:00:00.000Z", "endDate": "2026-12-26T23:59:00.000Z", "timeZone": "UTC",
              "locationOnline": "https://meet.example.com/room"
            }
            """,
        )

        assertEquals(OpenEvnt.Status.Cancelled, event.status)
        assertEquals(listOf(Occurrence(start = date("2026-12-26[UTC]"))), event.occurrences)
        assertNull(event.venue)
        assertEquals(listOf(Component.Link("https://meet.example.com/room")), event.components)
    }
}
