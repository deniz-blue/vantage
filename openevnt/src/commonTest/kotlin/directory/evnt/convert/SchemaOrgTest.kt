package directory.evnt.convert

import directory.evnt.Component
import directory.evnt.Media
import directory.evnt.Occurrence
import directory.evnt.OpenEvnt
import directory.evnt.PartialDate
import directory.evnt.Venue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun assertValid(event: OpenEvnt) = assertEquals(emptyList(), OpenEvnt.issuesOf(event.toJson()))

private fun date(text: String) = PartialDate.parse(text)

private fun page(vararg scripts: String) = buildString {
    append("<!doctype html><html><head><title>Tickets</title>")
    for (script in scripts) append("<script type=\"application/ld+json\">").append(script).append("</script>")
    append("</head><body><p>Buy now</p></body></html>")
}

class SchemaOrgTest {
    @Test
    fun readsATicketPage() {
        val text = page(
            """{"@context":"https://schema.org","@type":"Organization","name":"Tickets Inc"}""",
            """
            {
              "@context": "https://schema.org",
              "@type": "MusicEvent",
              "name": "Rock &amp; Roll Night",
              "startDate": "2026-12-05T19:00:00+02:00",
              "endDate": "2026-12-05T23:00:00+02:00",
              "eventStatus": "https://schema.org/EventScheduled",
              "description": "Doors open at 18:00.<br>Bring earplugs.",
              "image": ["https://example.com/poster.jpg", "https://example.com/wide.jpg"],
              "inLanguage": "lt",
              "url": "https://example.com/rock-night",
              "location": {
                "@type": "Place",
                "name": "Luna16",
                "address": { "@type": "PostalAddress", "streetAddress": "Šeimyniškių g. 16", "postalCode": "09312", "addressLocality": "Vilnius", "addressCountry": "LT" },
                "geo": { "@type": "GeoCoordinates", "latitude": 54.696, "longitude": 25.287 }
              },
              "offers": [
                { "@type": "Offer", "name": "Standing", "url": "https://tickets.example.com/rock" },
                { "@type": "Offer", "name": "Seated", "url": "https://tickets.example.com/rock" }
              ]
            }
            """,
        )
        assertTrue(SchemaOrg.looksLikeSchemaOrgEvent(text))
        val event = SchemaOrg.read(text, ConvertOptions(timeZoneId = "Europe/Vilnius", id = "https://example.com/rock-night"))
        assertValid(event)
        assertEquals(mapOf("en" to "Rock & Roll Night"), event.name)
        assertNull(event.status)
        assertEquals(listOf(Occurrence(date("2026-12-05T19:00[Europe/Vilnius]"), date("2026-12-05T23:00[Europe/Vilnius]"))), event.occurrences)
        assertEquals(
            Venue(
                name = mapOf("en" to "Luna16"),
                address = "Šeimyniškių g. 16, 09312 Vilnius",
                countryCode = "LT",
                components = listOf(Component.Coordinates(54.696, 25.287)),
            ),
            event.venue,
        )
        assertEquals(
            listOf(
                Component.Link("https://tickets.example.com/rock", mapOf("en" to "Standing")),
                Component.SplashMedia(Media(sources = listOf(Media.Source("https://example.com/poster.jpg"))), listOf("background", "poster")),
                Component.PlainText(mapOf("en" to "Doors open at 18:00.\nBring earplugs.")),
                Component.Languages(listOf(Component.Languages.Language("lt"))),
            ),
            event.components,
        )
    }

    @Test
    fun showingsWithTheSameNameBecomeOccurrences() {
        val text = page(
            """
            {
              "@context": "https://schema.org",
              "@graph": [
                { "@type": "TheaterEvent", "name": "Hamlet", "startDate": "2026-12-01T18:30", "eventStatus": "EventScheduled" },
                { "@type": "TheaterEvent", "name": "Hamlet", "startDate": "2026-12-02T18:30", "eventStatus": "https://schema.org/EventCancelled" },
                { "@type": "TheaterEvent", "name": "Macbeth", "startDate": "2026-12-03T18:30" }
              ]
            }
            """,
        )
        val event = SchemaOrg.read(text, ConvertOptions(timeZoneId = "Europe/Vilnius"))
        assertValid(event)
        assertNull(event.status)
        assertEquals(
            listOf(
                Occurrence(date("2026-12-01T18:30[Europe/Vilnius]")),
                Occurrence(date("2026-12-02T18:30[Europe/Vilnius]"), status = Occurrence.Status.Cancelled),
            ),
            event.occurrences,
        )
    }

    @Test
    fun aCancelledEventIsCancelled() {
        val text = """{"@context":"https://schema.org","@type":"Event","name":"Picnic","startDate":"2026-06-01","eventStatus":"https://schema.org/EventCancelled"}"""
        val event = SchemaOrg.read(text)
        assertEquals(OpenEvnt.Status.Cancelled, event.status)
        assertEquals(listOf(Occurrence(date("2026-06-01[UTC]"))), event.occurrences)
    }

    @Test
    fun anOnlineEventLinksItsVirtualLocation() {
        val text = page(
            """
            <!--
            {"@context":"https://schema.org","@type":["Event","EducationEvent"],"name":"Kotlin Night",
             "location":[{"@type":"VirtualLocation","url":"https://meet.example.com/kotlin","name":"Stream"},"Coworking Space"]}
            -->
            """,
        )
        val event = SchemaOrg.read(text)
        assertValid(event)
        assertEquals(Venue(name = mapOf("en" to "Coworking Space")), event.venue)
        assertEquals(listOf(Component.Link("https://meet.example.com/kotlin", mapOf("en" to "Stream"))), event.components)
    }

    @Test
    fun followsReferencesInTheGraph() {
        val text = page(
            """
            {
              "@context": "https://schema.org",
              "@graph": [
                { "@id": "https://example.com/#website", "@type": "WebSite", "name": "Bilietai" },
                {
                  "@type": "Event", "name": "Leon Bridges", "startDate": "2027-06-01T19:00:00+03:00",
                  "image": { "@id": "https://example.com/#image" },
                  "location": { "@type": "Place", "name": "Lukiškių kalėjimas 2.0", "address": { "streetAddress": "Lukiškių skg. 6", "addressLocality": "Vilnius", "addressCountry": "LT" } }
                },
                { "@id": "https://example.com/#image", "@type": "ImageObject", "url": "https://example.com/leon.jpg" }
              ]
            }
            """,
        )
        val event = SchemaOrg.read(text, ConvertOptions(timeZoneId = "Europe/Vilnius"))
        assertValid(event)
        assertEquals(Venue(name = mapOf("en" to "Lukiškių kalėjimas 2.0"), address = "Lukiškių skg. 6, Vilnius", countryCode = "LT"), event.venue)
        assertEquals(
            listOf(Component.SplashMedia(Media(sources = listOf(Media.Source("https://example.com/leon.jpg"))), listOf("background", "poster"))),
            event.components,
        )
    }

    @Test
    fun aDatedNodeWithAWrongTypeStillCounts() {
        val text = page(
            """
            {"@context":"http://schema.org","@type":"NotFound","name":"Apsilankymas Europos parke","startDate":"2026-12-31T00:00",
             "location":{"@type":"Place","name":"Europos parkas","address":"Vilniaus r."}}
            """,
        )
        assertTrue(SchemaOrg.looksLikeSchemaOrgEvent(text))
        val event = SchemaOrg.read(text, ConvertOptions(timeZoneId = "Europe/Vilnius"))
        assertEquals(listOf(Occurrence(date("2026-12-31[Europe/Vilnius]"))), event.occurrences)
        assertEquals(Venue(name = mapOf("en" to "Europos parkas"), address = "Vilniaus r."), event.venue)
    }

    @Test
    fun aPageWithoutAnEventIsNotOne() {
        val text = page("""{"@context":"https://schema.org","@type":"Organization","name":"Tickets Inc"}""")
        assertFalse(SchemaOrg.looksLikeSchemaOrgEvent(text))
        assertFalse(SchemaOrg.looksLikeSchemaOrgEvent("<html><body>Nothing here</body></html>"))
        assertFailsWith<IllegalArgumentException> { SchemaOrg.read(text) }
    }

    private fun pageFor(startDate: String, endDate: String? = null, name: String = "Night") = page(
        """{"@context":"https://schema.org","@type":"Event","name":"$name","startDate":"$startDate"${endDate?.let { ""","endDate":"$it"""" }.orEmpty()}}""",
    )

    private fun occurrenceOf(startDate: String, endDate: String?) =
        SchemaOrg.read(pageFor(startDate, endDate), ConvertOptions(timeZoneId = "Europe/Vilnius")).occurrences!!.single()

    @Test
    fun anEndAtMidnightAfterAnEveningStartStaysATime() {
        val occurrence = occurrenceOf("2027-01-02T20:00:00+02:00", "2027-01-03T00:00:00+02:00")
        assertEquals(date("2027-01-02T20:00[Europe/Vilnius]"), occurrence.start)
        assertEquals(date("2027-01-03T00:00[Europe/Vilnius]"), occurrence.end)
    }

    @Test
    fun aStartAtMidnightWithATimedEndStaysATime() {
        val occurrence = occurrenceOf("2027-01-14T00:00:00+02:00", "2027-01-14T03:00:00+02:00")
        assertEquals(date("2027-01-14T00:00[Europe/Vilnius]"), occurrence.start)
        assertEquals(date("2027-01-14T03:00[Europe/Vilnius]"), occurrence.end)
    }

    @Test
    fun aMidnightToMidnightRangeStaysDays() {
        val occurrence = occurrenceOf("2027-01-02T00:00:00+02:00", "2027-01-03T00:00:00+02:00")
        assertEquals(date("2027-01-02[Europe/Vilnius]"), occurrence.start)
        assertEquals(date("2027-01-03[Europe/Vilnius]"), occurrence.end)
    }

    @Test
    fun anEndBeforeTheStartIsDropped() {
        assertNull(occurrenceOf("2027-01-02T20:00:00+02:00", "2027-01-02T18:00:00+02:00").end)
    }

    @Test
    fun decodesEmojiAndTypographicEntitiesInNames() {
        val event = SchemaOrg.read(pageFor("2027-01-02", name = "Caf&eacute; &#x1F389; party &ndash; 18&#43; &hellip;"))
        assertEquals(mapOf("en" to "Café 🎉 party – 18+ …"), event.name)
    }
}
