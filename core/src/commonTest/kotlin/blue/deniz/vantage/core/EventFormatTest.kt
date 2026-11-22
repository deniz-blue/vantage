package blue.deniz.vantage.core

import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

private const val EVENT_PAGE = """<html><head><script type="application/ld+json">{"@context":"https://schema.org","@type":"Event","name":"Picnic","startDate":"2026-06-01"}</script></head><body>Tickets</body></html>"""

class EventFormatTest {
    @Test
    fun aWebPageWithAnEventIsSchemaOrg() {
        assertEquals(EventFormat.SchemaOrg, inferEventFormat(EVENT_PAGE))
        assertEquals("Picnic", parseEvent(EVENT_PAGE, EventFormat.SchemaOrg, EventSource.Http("https://example.com/picnic")).name.values.single())
    }

    @Test
    fun aWebPageWithoutOneIsUnknown() {
        assertEquals(EventFormat.Unknown, inferEventFormat("<html><body>Picnic on Sunday</body></html>"))
    }

    @Test
    fun aFetchedWebPageKeepsOnlyItsEventData() = runTest {
        val server = FakeServer(mapOf("https://example.com/picnic" to { respond(EVENT_PAGE) }))
        val event = server.resolver().resolve(ResolvedEvent(source = EventSource.Http("https://example.com/picnic")))
        assertEquals(EventFormat.SchemaOrg, event.format)
        assertEquals("""[{"@context":"https://schema.org","@type":"Event","name":"Picnic","startDate":"2026-06-01"}]""", event.raw)
        assertEquals(mapOf("en" to "Picnic"), event.data?.name)
    }
}
