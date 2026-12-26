package blue.deniz.vantage.storage

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import blue.deniz.vantage.core.EventFetcher
import blue.deniz.vantage.core.EventFormat
import blue.deniz.vantage.core.EventResolver
import blue.deniz.vantage.core.EventSource
import blue.deniz.vantage.core.FolioClient
import blue.deniz.vantage.core.ResolvedEvent
import blue.deniz.vantage.core.SmallsyncClient
import blue.deniz.vantage.core.SubscribedCalendar
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

private const val STORE = "https://protocal.test/calendars/abc/"

private fun documentAt(url: String, name: String) =
    """{"v":"0.2","id":"$url","name":{"en":"$name"},"occurrences":[{"start":"2026-12-01[Europe/Vilnius]"}]}"""

class FollowedStoreSyncTest {
    private class Entry(val op: String, val id: String, val value: JsonElement?)

    private val follow = SubscribedCalendar.Store(STORE)
    private val pages = mutableMapOf<String, String>()
    private val log = mutableListOf<Entry>()
    private val requests = mutableListOf<HttpRequestData>()

    private val client = HttpClient(MockEngine { request ->
        requests += request
        val url = request.url.toString()
        when {
            !url.startsWith(STORE) -> pages[url]?.let { respond(it) } ?: respond("gone", HttpStatusCode.NotFound)
            request.method == HttpMethod.Post -> respond("""{"error":"forbidden","message":"read only"}""", HttpStatusCode.Forbidden)
            request.url.encodedPath.endsWith("/pull") -> {
                val since = request.url.parameters["since"]!!.toInt()
                val entries = buildJsonArray {
                    log.withIndex().filter { it.index + 1 > since }.take(2).forEach { (index, entry) ->
                        add(buildJsonObject {
                            put("seq", index + 1)
                            put("op", entry.op)
                            put("type", VantageRecordTypes.EVENT)
                            put("id", entry.id)
                            put("at", 0)
                            entry.value?.let { put("value", it) }
                        })
                    }
                }
                respond(buildJsonObject { put("entries", entries) }.toString())
            }
            else -> respond(buildJsonObject { put("\$type", "blue.deniz.smallsync#0"); put("uuid", "u1"); put("sse", false) }.toString())
        }
    })

    private val database = Room.inMemoryDatabaseBuilder<VantageDatabase>()
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .build()

    private val clock = object : Clock {
        var now = Instant.parse("2026-11-01T00:00:00Z")
        override fun now() = now
    }

    private val store = EventStore(database, EventResolver(EventFetcher(client), clock = clock), FolioClient(client), clock = clock)
    private val followedStores = FollowedStoreSync(store, SmallsyncClient(client), clock)

    @AfterTest
    fun close() = database.close()

    private fun publish(recordId: String, source: EventSource, document: String? = null) {
        val record = EventRecord(source, EventFormat.OpenEvnt, Instant.parse("2026-11-01T00:00:00Z"), document?.let { recordJson.parseToJsonElement(it) })
        log += Entry("set", recordId, recordJson.encodeToJsonElement(EventRecord.serializer(), record))
    }

    private fun publishLink(name: String): String {
        val url = "https://events.test/${name.lowercase()}.evnt.json"
        pages[url] = documentAt(url, name)
        publish("link-${name.lowercase()}", EventSource.Http(url))
        return url
    }

    private suspend fun names() = store.observeList(EventListQuery()).first().map { it.data?.name?.get("en") }.sortedBy { it }

    private fun followedAs(uid: String) = EventSource.Calendar(follow, uid)

    @Test
    fun followsAStoreWithoutAToken() = runTest {
        val first = publishLink("Alpha")
        publishLink("Beta")
        publish("local-gamma", EventSource.Local(), documentAt("urn:example:gamma", "Gamma"))

        assertEquals(0, followedStores.sync(follow))
        assertEquals(listOf("Alpha", "Beta", "Gamma"), names())
        assertNotNull(store.findStoredCopyId(ResolvedEvent(source = followedAs(first))))
        assertEquals(3, store.countEventsOf(follow))
        assertTrue(requests.none { it.headers.contains(HttpHeaders.Authorization) })
        assertTrue(requests.none { it.method == HttpMethod.Post })
    }

    @Test
    fun aDueSyncOnlyFetchesTheEventsThatAreDueAndAnAskedForOneFetchesThemAll() = runTest {
        val alpha = publishLink("Alpha")
        fun fetches() = requests.count { it.url.toString() == alpha }.also { requests.clear() }
        followedStores.sync(follow)
        assertEquals(1, fetches())

        followedStores.sync(follow, onlyDueEvents = true)
        assertEquals(0, fetches())

        clock.now += 1.days
        followedStores.sync(follow, onlyDueEvents = true)
        assertEquals(1, fetches())
        followedStores.sync(follow, onlyDueEvents = true)
        assertEquals(0, fetches())

        pages[alpha] = documentAt(alpha, "Alpha Moved")
        followedStores.sync(follow)
        assertEquals(1, fetches())
        assertEquals(listOf("Alpha Moved"), names())
    }

    @Test
    fun anEventThatLeavesTheStoreLeavesTheCalendar() = runTest {
        val alpha = publishLink("Alpha")
        val beta = publishLink("Beta")
        followedStores.sync(follow)
        val alphaId = assertNotNull(store.findStoredCopyId(ResolvedEvent(source = followedAs(alpha))))

        log += Entry("delete", "link-beta", null)
        followedStores.sync(follow)
        assertEquals(listOf("Alpha"), names())
        assertEquals(alphaId, store.findStoredCopyId(ResolvedEvent(source = followedAs(alpha))))
        assertNull(store.findStoredCopyId(ResolvedEvent(source = followedAs(beta))))
    }

    @Test
    fun aHiddenEventStaysHiddenAndAnUnreadOneStays() = runTest {
        val alpha = publishLink("Alpha")
        val beta = publishLink("Beta")
        followedStores.sync(follow)
        store.remove(assertNotNull(store.findStoredCopyId(ResolvedEvent(source = followedAs(alpha)))))
        pages.remove(beta)

        assertEquals(1, followedStores.sync(follow))
        assertEquals(listOf("Beta"), names())
        assertEquals(listOf("Alpha"), store.observeHiddenCalendarEvents().first().map { it.title })
    }

    @Test
    fun anEventSheAlreadyHasIsNotFollowedAgain() = runTest {
        val alpha = publishLink("Alpha")
        val own = store.add(EventResolver(EventFetcher(client)).parse(ResolvedEvent(source = EventSource.Http(alpha), format = EventFormat.OpenEvnt, raw = pages.getValue(alpha))))

        followedStores.sync(follow)
        assertEquals(listOf("Alpha"), names())
        assertEquals(0, store.countEventsOf(follow))
        assertEquals(own, store.findStoredCopyId(ResolvedEvent(source = EventSource.Http(alpha))))
    }

    @Test
    fun addingAFollowedEventByItsLinkReplacesTheFollowedCopy() = runTest {
        val alpha = publishLink("Alpha")
        followedStores.sync(follow)
        assertEquals(1, store.countEventsOf(follow))

        val own = store.add(EventResolver(EventFetcher(client)).parse(ResolvedEvent(source = EventSource.Http(alpha), format = EventFormat.OpenEvnt, raw = pages.getValue(alpha))))
        assertEquals(listOf("Alpha"), names())
        assertEquals(0, store.countEventsOf(follow))
        assertEquals(EventSource.Http(alpha), store.find(own)?.source)

        followedStores.sync(follow)
        assertEquals(listOf("Alpha"), names())
        assertEquals(0, store.countEventsOf(follow))
    }
}
