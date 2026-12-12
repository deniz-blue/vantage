package blue.deniz.vantage.storage

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import blue.deniz.vantage.core.EventFetcher
import blue.deniz.vantage.core.EventResolver
import blue.deniz.vantage.core.FolioClient
import blue.deniz.vantage.core.VENUE_MAP_COMPONENT_TYPE
import directory.evnt.OpenEvnt
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

private const val MAP_URL = "https://maps.test/venue.geojson"
private const val GEOJSON = """{"type":"FeatureCollection","features":[{"type":"Feature","geometry":{"type":"Point","coordinates":[25.0,54.0]},"properties":{}}]}"""

private fun eventWithMapAt(url: String) = OpenEvnt.parse(
    """{"v":"0.2","id":"urn:x:meet","name":{"en":"Meet"},"venue":{"components":[{"${'$'}type":"$VENUE_MAP_COMPONENT_TYPE","url":"$url"}]}}""",
)

class VenueMapsTest {
    private var served: String? = GEOJSON
    private var requests = 0

    private val client = HttpClient(MockEngine {
        requests++
        served?.let { body -> respond(body) } ?: respond("gone", HttpStatusCode.NotFound)
    })

    private val database = Room.inMemoryDatabaseBuilder<VantageDatabase>()
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .build()

    private val store = EventStore(database, EventResolver(EventFetcher(client)), FolioClient(client))
    private val maps = VenueMaps(database, client)

    private fun mapsAfterARestart() = VenueMaps(database, client)

    @AfterTest
    fun close() = database.close()

    @Test
    fun keepsTheLastReadableDownloadWithItsEvent() = runTest {
        val event = eventWithMapAt(MAP_URL)
        val venue = event.venue!!
        val id = store.addLocal(event)
        assertNull(maps.readWithoutNetwork(venue))
        assertEquals(0, requests)

        val downloaded = assertNotNull(maps.download(venue, id))
        assertEquals(downloaded, mapsAfterARestart().readWithoutNetwork(venue))

        served = "<html>"
        assertNull(maps.download(venue, id))
        served = null
        assertNull(maps.download(venue, id))
        assertEquals(downloaded, maps.readWithoutNetwork(venue))
        assertEquals(downloaded, mapsAfterARestart().readWithoutNetwork(venue))

        assertNull(maps.readWithoutNetwork(eventWithMapAt("https://maps.test/moved.geojson").venue!!))

        store.remove(id)
        assertNull(mapsAfterARestart().readWithoutNetwork(venue))
    }

    @Test
    fun remembersADownloadForAnEventThatIsNotStoredOnlyUntilARestart() = runTest {
        val venue = eventWithMapAt(MAP_URL).venue!!
        val downloaded = assertNotNull(maps.download(venue, null))
        assertNotNull(maps.download(venue, "not-stored"))
        assertEquals(downloaded, maps.readWithoutNetwork(venue))
        assertNull(mapsAfterARestart().readWithoutNetwork(venue))
    }
}
