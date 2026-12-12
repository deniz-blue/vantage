package blue.deniz.vantage.storage

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import blue.deniz.vantage.core.EventFetcher
import blue.deniz.vantage.core.EventResolver
import blue.deniz.vantage.core.FolioClient
import directory.evnt.OpenEvnt
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

private fun unknown(where: String) =
    """{"${'$'}type":"test.example.$where#0","text":"kept","nothing":null,"data":{"type":"FeatureCollection","features":[],"deep":[1,2.5,true]}}"""

internal val EVENT_WITH_UNKNOWN_COMPONENTS = """
    {"v":"0.2","id":"urn:x:unknown","name":{"en":"Meet"},
    "venue":{"name":{"en":"Yard"},"components":[${unknown("venue")}]},
    "occurrences":[{"start":"2026-12-12[Europe/Vilnius]","components":[${unknown("occurrence")}]}],
    "components":[${unknown("event")}]}
"""

internal fun unknownComponentsIn(document: JsonElement): List<JsonElement> {
    val event = document.jsonObject
    val owners = listOf(event.getValue("venue"), event.getValue("occurrences").jsonArray.single(), event)
    return owners.map { it.jsonObject.getValue("components").jsonArray.single() }
}

class UnknownComponentsTest {
    private val client = HttpClient(MockEngine { respond("gone", HttpStatusCode.NotFound) })

    private fun database() = Room.inMemoryDatabaseBuilder<VantageDatabase>()
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .build()

    private val database = database()
    private val restored = database()

    private fun storeOf(database: VantageDatabase) = EventStore(database, EventResolver(EventFetcher(client)), FolioClient(client))

    @AfterTest
    fun close() {
        database.close()
        restored.close()
    }

    @Test
    fun componentsVantageDoesNotKnowSurviveStorageEditingAndBackup() = runTest {
        val original = Json.parseToJsonElement(EVENT_WITH_UNKNOWN_COMPONENTS)
        val store = storeOf(database)
        val id = store.addLocal(OpenEvnt.parse(original))

        val stored = store.find(id)!!
        store.saveEdited(id, stored.data!!.copy(name = mapOf("en" to "Renamed meet")))

        val edited = store.find(id)!!
        assertEquals(unknownComponentsIn(original), unknownComponentsIn(Json.parseToJsonElement(edited.raw!!)))
        assertEquals(unknownComponentsIn(original), unknownComponentsIn(edited.data!!.toJson()))

        val other = storeOf(restored)
        other.importBackup(Backup.fromJson(store.exportBackup().toJson()))
        assertEquals(unknownComponentsIn(original), unknownComponentsIn(other.find(id)!!.data!!.toJson()))
    }
}
