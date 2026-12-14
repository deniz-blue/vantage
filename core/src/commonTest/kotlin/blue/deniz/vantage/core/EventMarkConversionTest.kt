package blue.deniz.vantage.core

import directory.evnt.Activity
import directory.evnt.Component
import directory.evnt.Media
import directory.evnt.Occurrence
import directory.evnt.OpenEvnt
import directory.evnt.PartialDate
import directory.evnt.Venue
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EventMarkConversionTest {
    private fun date(text: String) = PartialDate.parse("$text[Europe/Vilnius]")

    private fun localEvent(
        name: Map<String, String> = mapOf("en" to "Doors Open"),
        occurrences: List<Occurrence>? = listOf(Occurrence(start = date("2026-12-14"))),
        status: OpenEvnt.Status? = null,
        venue: Venue? = null,
        components: List<Component>? = null,
        source: EventSource = EventSource.Local(),
        error: EventError? = null,
    ) = ResolvedEvent(
        id = "stored",
        source = source,
        data = OpenEvnt(id = "urn:uuid:1", name = name, status = status, venue = venue, occurrences = occurrences, components = components),
        parseError = error,
    )

    private fun ResolvedEvent.mark(isTagged: Boolean = false) = convertedToMark("mark", isTagged)

    @Test
    fun aBareDayBecomesAMarkerOnThatDay() {
        assertEquals(CalendarMarker("mark", "Doors Open", date("2026-12-14")), localEvent().mark())
    }

    @Test
    fun aBareTimeBecomesAMarkerAtThatTime() {
        val event = localEvent(occurrences = listOf(Occurrence(start = date("2026-12-14T18:30"))))
        assertEquals(CalendarMarker("mark", "Doors Open", date("2026-12-14T18:30")), event.mark())
    }

    @Test
    fun anEndAfterTheStartMakesAPeriod() {
        val days = localEvent(occurrences = listOf(Occurrence(start = date("2026-12-14"), end = date("2026-12-20"))))
        assertEquals(CalendarPeriod("mark", "Doors Open", date("2026-12-14"), date("2026-12-20")), days.mark())
        val times = localEvent(occurrences = listOf(Occurrence(start = date("2026-12-14T18:00"), end = date("2026-12-14T21:00"))))
        assertEquals(CalendarPeriod("mark", "Doors Open", date("2026-12-14T18:00"), date("2026-12-14T21:00")), times.mark())
        val oneDay = localEvent(occurrences = listOf(Occurrence(start = date("2026-12-14"), end = date("2026-12-14"))))
        assertEquals(CalendarPeriod("mark", "Doors Open", date("2026-12-14"), date("2026-12-14")), oneDay.mark())
    }

    @Test
    fun anOccurrenceThatNeitherMarkNorPeriodCanHoldGivesNothing() {
        fun occurrence(start: String?, end: String? = null) = localEvent(occurrences = listOf(Occurrence(start?.let(::date), end?.let(::date))))
        assertNull(occurrence(null).mark())
        assertNull(occurrence("2026-12").mark())
        assertNull(occurrence("2026").mark())
        assertNull(occurrence("2026-12-14", "2026-12").mark())
        assertNull(occurrence("2026-12-14", "2026-12-13").mark())
        assertNull(occurrence("2026-12-14T18:00", "2026-12-14T18:00").mark())
        assertNull(occurrence("2026-12-14T18:00", "2026-12-14T17:00").mark())
    }

    @Test
    fun anEventWithNoOccurrenceOrSeveralGivesNothing() {
        assertNull(localEvent(occurrences = null).mark())
        assertNull(localEvent(occurrences = emptyList()).mark())
        val two = listOf(Occurrence(start = date("2026-12-14")), Occurrence(start = date("2026-12-21")))
        assertNull(localEvent(occurrences = two).mark())
    }

    @Test
    fun anythingElseTheEventHoldsBlocksTheConversion() {
        val text = mapOf("en" to "x")
        val blockers = mapOf(
            "status" to localEvent(status = OpenEvnt.Status.Uncertain),
            "venue" to localEvent(venue = Venue(name = text)),
            "empty venue" to localEvent(venue = Venue()),
            "occurrence status" to localEvent(occurrences = listOf(Occurrence(start = date("2026-12-14"), status = Occurrence.Status.Cancelled))),
            "activity" to localEvent(occurrences = listOf(Occurrence(start = date("2026-12-14"), activities = listOf(Activity(text))))),
            "occurrence component" to localEvent(occurrences = listOf(Occurrence(start = date("2026-12-14"), components = listOf(Component.PlainText(text))))),
            "description" to localEvent(components = listOf(Component.MarkdownText(text))),
            "plain text" to localEvent(components = listOf(Component.PlainText(text))),
            "link" to localEvent(components = listOf(Component.Link("https://example.com"))),
            "source" to localEvent(components = listOf(Component.Source("https://example.com"))),
            "image" to localEvent(components = listOf(Component.SplashMedia(Media(listOf(Media.Source("https://example.com/a.png")))))),
            "languages" to localEvent(components = listOf(Component.Languages(listOf(Component.Languages.Language("en"))))),
            "place id" to localEvent(components = listOf(Component.PlaceId("osm", "1"))),
            "relation" to localEvent(components = listOf(Component.Relation(Component.Relation.PARENT, "urn:uuid:2"))),
            "coordinates" to localEvent(components = listOf(Component.Coordinates(54.68, 25.28))),
            "organizer" to localEvent(components = listOf(Component.Unknown("lt.tsx.protocal.organizer#0", JsonObject(emptyMap())))),
            "unknown component" to localEvent(components = listOf(Component.Unknown("example.thing#0", JsonObject(emptyMap())))),
            "name in two languages" to localEvent(name = mapOf("en" to "Doors Open", "lt" to "Durys")),
        )
        for ((reason, event) in blockers) assertNull(event.mark(), reason)
        assertNotNull(localEvent(components = emptyList()).mark())
    }

    @Test
    fun aNameWithNoTextGivesNothingAndOneLanguageKeepsItsText() {
        assertNull(localEvent(name = emptyMap()).mark())
        assertNull(localEvent(name = mapOf("en" to "  ")).mark())
        assertEquals("Doors Open", localEvent(name = mapOf("lt" to "  Doors Open ", "en" to "")).mark()?.label)
    }

    @Test
    fun onlyAnEventMadeHereAndWithoutTagsIsConverted() {
        assertNull(localEvent().mark(isTagged = true))
        assertNull(localEvent(source = EventSource.Http("https://example.com/event.json")).mark())
        assertNull(localEvent(source = EventSource.Folio("abc")).mark())
        assertNull(localEvent(source = EventSource.Unknown).mark())
        assertNull(localEvent(error = EventError(EventError.Kind.Parse, "broken")).mark())
        assertNull(ResolvedEvent(id = "unread", source = EventSource.Local()).mark())
    }

    @Test
    fun aMarkerBecomesAnEventWithOneOccurrenceAndNoEnd() {
        val event = CalendarMarker("m", "Lunch", date("2026-12-14T12:00")).convertedToEvent(listOf("lt", "en"), eventId = "urn:uuid:new")
        assertEquals(OpenEvnt(id = "urn:uuid:new", name = mapOf("lt" to "Lunch"), occurrences = listOf(Occurrence(start = date("2026-12-14T12:00")))), event)
        assertEquals(emptyList(), OpenEvnt.issuesOf(event.toJson()))
    }

    @Test
    fun aPeriodBecomesAnEventWithOneOccurrenceFromStartToEnd() {
        val event = CalendarPeriod("p", "AS week", date("2026-12-14"), date("2026-12-20")).convertedToEvent(listOf("en"))
        assertEquals(listOf(Occurrence(start = date("2026-12-14"), end = date("2026-12-20"))), event.occurrences)
        assertEquals(mapOf("en" to "AS week"), event.name)
        assertTrue(event.id.startsWith("urn:uuid:"))
        assertEquals(emptyList(), OpenEvnt.issuesOf(event.toJson()))
    }

    @Test
    fun aMarkConvertedToAnEventAndBackIsTheSameMark() {
        val marks = listOf(
            CalendarMarker("m", "Lunch", date("2026-12-14T12:00")),
            CalendarMarker("d", "Doors Open", date("2026-12-14")),
            CalendarPeriod("w", "AS week", date("2026-12-14"), date("2026-12-20")),
            CalendarPeriod("r", "Report rush", date("2027-01-17T18:00"), date("2027-01-19")),
        )
        for (mark in marks) {
            val event = ResolvedEvent(id = "stored", source = EventSource.Local(), data = mark.convertedToEvent(listOf("en")))
            assertEquals(mark, event.convertedToMark(mark.id, isTagged = false))
        }
    }
}
