package blue.deniz.vantage.core

import io.ktor.http.Url
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SharedListLinkTest {
    private val list = SharedList(
        "Summer & Cons",
        listOf(
            EventsLink.Intent(url = "https://example.com/a.evnt.json"),
            EventsLink.Intent(at = "at://did:plc:abc/directory.evnt.event/3k"),
            EventsLink.Intent(data = """{"v":"0.2","id":"urn:uuid:1","name":{"en":"Picnic"}}"""),
        ),
    )

    @Test
    fun aListLinkReadsBackAsTheSameList() {
        assertEquals(list, EventsLink.parseListLink(Url(EventsLink.shareLinkTo(list))))
    }

    @Test
    fun aListNeedsEventsAndAName() {
        assertNull(EventsLink.parseListLink(Url("https://eventsl.ink/list?name=Empty")))
        assertNull(EventsLink.parseListLink(Url("https://eventsl.ink/e?url=https%3A%2F%2Fexample.com%2Fa.evnt.json")))
        val unnamed = EventsLink.parseListLink(Url("https://eventsl.ink/list?e=https%3A%2F%2Feventsl.ink%2Fe%3Furl%3Dhttps%253A%252F%252Fexample.com%252Fa.evnt.json"))
        assertEquals("List", unnamed?.name)
        assertEquals(listOf(EventsLink.Intent(url = "https://example.com/a.evnt.json")), unnamed?.events)
    }

    @Test
    fun anEventWithoutAnAddressTravelsAsItsData() {
        val local = ResolvedEvent(source = EventSource.Local(), format = EventFormat.OpenEvnt, data = directory.evnt.OpenEvnt(id = "urn:uuid:1", name = mapOf("en" to "Picnic")))
        assertEquals(EventsLink.Intent(data = local.data?.toJson().toString()), EventsLink.intentFor(local))
    }
}
