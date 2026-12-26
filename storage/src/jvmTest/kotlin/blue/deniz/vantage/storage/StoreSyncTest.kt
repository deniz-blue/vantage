package blue.deniz.vantage.storage

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import blue.deniz.vantage.core.CalendarMarker
import blue.deniz.vantage.core.EventFetcher
import blue.deniz.vantage.core.EventResolver
import blue.deniz.vantage.core.EventFormat
import blue.deniz.vantage.core.EventSource
import blue.deniz.vantage.core.FolioClient
import blue.deniz.vantage.core.SmallsyncClient
import blue.deniz.vantage.core.SmallsyncOAuth
import blue.deniz.vantage.core.ResolvedEvent
import blue.deniz.vantage.core.SmallsyncException
import blue.deniz.vantage.core.SubscribedCalendar
import blue.deniz.vantage.core.patched
import directory.evnt.OpenEvnt
import directory.evnt.PartialDate
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.content.TextContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

private const val STORE = "https://sync.test/deniz/"
private const val TOKEN = "t0k"
private const val WEB_EVENT = "https://events.test/party.evnt.json"
private const val REDIRECT_URI = "lt.tsx.vantage:/smallsync/signed-in"

private class FakeStore {
    private class Row(val seq: Long, val op: String, val type: String, val id: String, val value: JsonElement?)

    private val log = mutableListOf<Row>()
    private val keys = mutableMapOf<String, Long>()
    private var nextSeq = 1L

    @OptIn(ExperimentalUuidApi::class)
    var uuid = Uuid.random().toString()
        private set

    private var restoredAt: Long? = null

    var pullsFromStart = 0

    var webEvent = """{"v":"0.2","id":"$WEB_EVENT","name":{"en":"Party"},"occurrences":[{"start":"2026-11-28T20:00[Europe/Vilnius]"}]}"""

    @OptIn(ExperimentalUuidApi::class)
    fun startOver() {
        log.clear()
        keys.clear()
        uuid = Uuid.random().toString()
    }

    fun dropDeletes() {
        val gone = log.map { it.type to it.id }.filter { (type, id) -> valueOf(type, id) == null }.toSet()
        log.removeAll { it.type to it.id in gone }
    }

    fun backUp(): () -> Unit {
        val rows = log.toList()
        val knownKeys = keys.toMap()
        val seq = nextSeq
        return {
            log.clear()
            log += rows
            keys.clear()
            keys += knownKeys
            nextSeq = seq
            restoredAt = (restoredAt ?: 0) + 1
        }
    }

    fun valueOf(type: String, id: String): JsonElement? {
        var value: JsonElement? = null
        for (row in log.filter { it.type == type && it.id == id }) {
            value = when (row.op) {
                "set" -> row.value
                "patch" -> value!!.patched(row.value as JsonArray)
                else -> null
            }
        }
        return value
    }

    fun ids(type: String) = log.filter { it.type == type }.map { it.id }.distinct().filter { valueOf(type, it) != null }

    fun write(op: String, type: String, id: String, value: JsonElement?): String? {
        val current = valueOf(type, id)
        val error = when (op) {
            "set" -> null
            "patch" -> if (current == null) "missing" else runCatching { current.patched(value as JsonArray) }.exceptionOrNull()?.let { "test-failed" }
            else -> if (current == null) "missing" else null
        }
        if (error == null) log += Row(nextSeq++, op, type, id, value)
        return error
    }

    val signIn = FakeSignInServer(STORE)
    val folio = mutableMapOf<String, String>()
    var folioIsUnreachable = false
    var beforeAnswering: suspend (HttpRequestData) -> Unit = {}

    val logLength get() = log.size

    fun syncAsVersionThatMergesWholeDocuments(id: String, base: JsonElement, local: JsonElement) {
        val remote = valueOf(VantageRecordTypes.EVENT, id)!!
        val change = changeBetween(RecordKey(VantageRecordTypes.EVENT, id), remote, mergedRecord(base, local, remote))
        assertNull(write("patch", VantageRecordTypes.EVENT, id, change.value))
    }

    private fun MockRequestHandleScope.answerFolio(request: HttpRequestData): HttpResponseData {
        if (folioIsUnreachable) throw IOException("Unable to resolve host")
        val url = "https://folio.test/events/f1.evnt.json"
        fun stored() = JsonObject(Json.parseToJsonElement((request.body as TextContent).text).jsonObject + ("id" to JsonPrimitive(url))).toString()
        return when (request.method) {
            HttpMethod.Post -> {
                folio[url] = stored()
                respond("""{"id":"f1","edit_token":"k1"}""", HttpStatusCode.Created)
            }
            HttpMethod.Put -> {
                folio[url] = stored()
                respond(folio.getValue(url))
            }
            else -> folio[url]?.let { respond(it) } ?: respond("", HttpStatusCode.NotFound)
        }
    }

    fun MockRequestHandleScope.answer(request: HttpRequestData) = with(signIn) { answerSignIn(request) } ?: answerStore(request)

    private fun MockRequestHandleScope.answerStore(request: HttpRequestData) = when {
        request.url.toString() == WEB_EVENT -> respond(webEvent)
        request.url.host == "folio.test" -> answerFolio(request)
        !request.url.toString().startsWith(STORE) -> respond("", HttpStatusCode.NotFound)
        request.headers[HttpHeaders.Authorization] != "Bearer $TOKEN" && !signIn.accepts(request.headers[HttpHeaders.Authorization]) ->
            respond("""{"error":"unauthorized","message":"bad token"}""", HttpStatusCode.Unauthorized)
        request.url.encodedPath.endsWith("/pull") -> {
            val since = request.url.parameters["since"]!!.toLong()
            val types = request.url.parameters["types"]!!.split(",")
            if (since == 0L) pullsFromStart++
            val entries = buildJsonArray {
                log.filter { it.seq > since && it.type in types }.take(2).forEach { row ->
                    add(buildJsonObject {
                        put("seq", row.seq)
                        put("op", row.op)
                        put("type", row.type)
                        put("id", row.id)
                        put("at", 0)
                        row.value?.let { put("value", it) }
                    })
                }
            }
            respond(buildJsonObject { put("entries", entries) }.toString())
        }
        request.url.encodedPath.endsWith("/push") -> {
            val body = Json.parseToJsonElement((request.body as TextContent).text).jsonObject
            val results = buildJsonArray {
                for (entry in body.getValue("entries").jsonArray.map { it.jsonObject }) {
                    val key = entry["key"]?.jsonPrimitive?.content
                    val known = key?.let { keys[it] }
                    if (known != null) {
                        add(buildJsonObject { put("seq", known) })
                        continue
                    }
                    val error = write(
                        entry.getValue("op").jsonPrimitive.content,
                        entry.getValue("type").jsonPrimitive.content,
                        entry.getValue("id").jsonPrimitive.content,
                        entry["value"],
                    )
                    if (error == null) key?.let { keys[it] = nextSeq - 1 }
                    add(buildJsonObject { if (error == null) put("seq", nextSeq - 1) else put("error", error) })
                }
            }
            respond(buildJsonObject { put("results", results) }.toString())
        }
        else -> respond(buildJsonObject { put("\$type", "blue.deniz.smallsync#0"); put("uuid", uuid); restoredAt?.let { put("restoredAt", it) }; put("sse", false) }.toString())
    }
}

private class SettableClock : Clock {
    var ahead = Duration.ZERO

    override fun now(): Instant = Clock.System.now() + ahead
}

private class Device(server: FakeStore) {
    private val client = HttpClient(MockEngine) {
        engine {
            dispatcher = Dispatchers.Unconfined
            addHandler { request ->
                server.beforeAnswering(request)
                with(server) { answer(request) }
            }
        }
    }
    val database = Room.inMemoryDatabaseBuilder<VantageDatabase>()
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .build()
    val store = EventStore(database, EventResolver(EventFetcher(client)), FolioClient(client, "https://folio.test"))
    val secrets = MemorySecretStorage()
    val clock = SettableClock()
    val sync = StoreSync(database, store, SmallsyncClient(client), SmallsyncSessions(secrets, SmallsyncOAuth(client)), clock)

    suspend fun names(): List<String> = store.observeList().first().mapNotNull { it.data?.name?.get("en") }.sorted()
}

private fun made(name: String) =
    OpenEvnt.parse(Json.parseToJsonElement("""{"v":"0.2","id":"urn:x:${name.replace(" ", "-")}","name":{"en":"$name"},"occurrences":[{"start":"2026-11-26T13:45[Europe/Vilnius]"}]}"""))

class StoreSyncTest {
    private val server = FakeStore()
    private val phone = Device(server)
    private val laptop = Device(server)

    @AfterTest
    fun close() {
        phone.database.close()
        laptop.database.close()
    }

    @Test
    fun anEventMadeOnOneDeviceShowsUpOnTheOtherWithItsTags() = runTest {
        val id = phone.store.addLocal(made("Give and Share"))
        val tag = phone.store.addTag("Uni", "#a78bfa")
        phone.store.tagEvent(id, tag)
        phone.sync.connect(STORE, TOKEN)
        laptop.sync.connect(STORE, TOKEN)

        assertEquals(listOf("Give and Share"), laptop.names())
        assertEquals(listOf("Uni"), laptop.store.observeTagsOf(id).first().map { it.name })
        assertEquals("#a78bfa", laptop.store.observeTags().first().single().color)
    }

    @Test
    fun componentsVantageDoesNotKnowSurviveSyncingAndEditingOnBothDevices() = runTest {
        val original = Json.parseToJsonElement(EVENT_WITH_UNKNOWN_COMPONENTS)
        val id = phone.store.addLocal(OpenEvnt.parse(original))
        phone.sync.connect(STORE, TOKEN)
        laptop.sync.connect(STORE, TOKEN)

        val received = laptop.store.find(id)!!.data!!
        assertEquals(unknownComponentsIn(original), unknownComponentsIn(received.toJson()))

        laptop.store.saveEdited(id, received.copy(name = mapOf("en" to "Renamed on the laptop")))
        laptop.sync.sync()
        phone.sync.sync()

        val returned = phone.store.find(id)!!.data!!
        assertEquals("Renamed on the laptop", returned.name["en"])
        assertEquals(unknownComponentsIn(original), unknownComponentsIn(returned.toJson()))
    }

    @Test
    fun aRemoteEventIsFetchedByTheDeviceThatReceivesIt() = runTest {
        phone.store.addFromLink(WEB_EVENT)
        phone.sync.connect(STORE, TOKEN)
        laptop.sync.connect(STORE, TOKEN)

        val received = laptop.store.observeList().first().single()
        assertEquals(EventSource.Http(WEB_EVENT), received.source)
        assertEquals("Party", received.data?.name?.get("en"))
        assertNull(server.valueOf(VantageRecordTypes.EVENT, received.id!!)!!.jsonObject["document"])
    }

    @Test
    fun editsToDifferentFieldsOfOneRecordBothSurvive() = runTest {
        val tag = phone.store.addTag("Uni")
        phone.sync.connect(STORE, TOKEN)
        laptop.sync.connect(STORE, TOKEN)

        phone.store.renameTag(tag, "University")
        laptop.store.recolorTag(tag, "#f472b6")
        phone.sync.sync()
        laptop.sync.sync()
        phone.sync.sync()

        for (device in listOf(phone, laptop)) {
            val synced = device.store.observeTags().first().single()
            assertEquals("University", synced.name)
            assertEquals("#f472b6", synced.color)
        }
    }

    @Test
    fun whenBothDevicesChangeTheSameFieldTheLaterSyncWins() = runTest {
        val tag = phone.store.addTag("Uni")
        phone.sync.connect(STORE, TOKEN)
        laptop.sync.connect(STORE, TOKEN)

        phone.store.renameTag(tag, "From the phone")
        laptop.store.renameTag(tag, "From the laptop")
        phone.sync.sync()
        laptop.sync.sync()
        phone.sync.sync()

        assertEquals("From the laptop", phone.store.observeTags().first().single().name)
        assertEquals("From the laptop", server.valueOf(VantageRecordTypes.TAG, tag)!!.jsonObject["name"]!!.jsonPrimitive.content)
    }

    @Test
    fun removingAnEventRemovesItAndItsTagsEverywhere() = runTest {
        val id = phone.store.addLocal(made("Gone soon"))
        phone.store.tagEvent(id, phone.store.addTag("Uni"))
        phone.sync.connect(STORE, TOKEN)
        laptop.sync.connect(STORE, TOKEN)

        laptop.store.remove(id)
        laptop.sync.sync()
        phone.sync.sync()

        assertEquals(emptyList<String>(), phone.names())
        assertEquals(emptyList(), server.ids(VantageRecordTypes.EVENT))
        assertEquals(emptyList(), server.ids(VantageRecordTypes.TAGGING))
        assertEquals(1, server.ids(VantageRecordTypes.TAG).size)
    }

    @Test
    fun anEventWrittenByAnotherClientIsReadAndItsLaterPatchApplied() = runTest {
        phone.sync.connect(STORE, TOKEN)
        val document = Json.parseToJsonElement(made("Give and Share").toJson().toString())
        server.write(
            "set",
            VantageRecordTypes.EVENT,
            "e1",
            buildJsonObject {
                put("source", buildJsonObject { put("type", "local") })
                put("format", "directory.evnt.event")
                put("createdAt", "2026-11-17T16:00:00Z")
                put("document", document)
            },
        )
        phone.sync.sync()
        assertEquals(listOf("Give and Share"), phone.names())

        val renamed = JsonObject(document.jsonObject + ("name" to buildJsonObject { put("en", "Thursday Giveaway") }))
        val patch = buildJsonArray {
            add(buildJsonObject { put("op", "test"); put("path", "/document"); put("value", document) })
            add(buildJsonObject { put("op", "replace"); put("path", "/document"); put("value", renamed) })
        }
        assertNull(server.write("patch", VantageRecordTypes.EVENT, "e1", patch))
        phone.sync.sync()
        assertEquals(listOf("Thursday Giveaway"), phone.names())
    }

    @Test
    fun aStoreThatStartsOverGetsEveryRecordBack() = runTest {
        phone.store.addLocal(made("Kept"))
        phone.store.addTag("Uni")
        phone.sync.connect(STORE, TOKEN)
        server.startOver()

        phone.sync.sync()

        assertEquals(1, server.ids(VantageRecordTypes.EVENT).size)
        assertEquals(1, server.ids(VantageRecordTypes.TAG).size)
    }

    @Test
    fun aRestoredStoreGetsBackWhatTheBackupWasMissingAfterOneStartOver() = runTest {
        phone.store.addTag("Uni")
        phone.sync.connect(STORE, TOKEN)
        val restore = server.backUp()
        phone.store.addLocal(made("Newer than the backup"))
        phone.sync.sync()
        restore()
        assertEquals(emptyList(), server.ids(VantageRecordTypes.EVENT))
        server.pullsFromStart = 0

        phone.sync.sync()
        phone.sync.sync()

        assertEquals(1, server.ids(VantageRecordTypes.EVENT).size)
        assertEquals(1, server.ids(VantageRecordTypes.TAG).size)
        assertEquals(listOf("Newer than the backup"), phone.names())
        assertEquals(1, server.pullsFromStart)
    }

    @Test
    fun aStoreThatSendsNoRestoredAtIsNotPulledFromStartAgain() = runTest {
        phone.store.addTag("Uni")
        phone.sync.connect(STORE, TOKEN)
        server.pullsFromStart = 0

        phone.sync.sync()
        phone.sync.sync()

        assertEquals(0, server.pullsFromStart)
    }

    @Test
    fun aDeviceWithNothingNewLeavesTheStoreAlone() = runTest {
        phone.store.addLocal(made("Once"))
        phone.sync.connect(STORE, TOKEN)
        val before = server.ids(VantageRecordTypes.EVENT)
        phone.sync.sync()
        laptop.sync.connect(STORE, TOKEN)
        laptop.sync.sync()
        phone.sync.sync()
        assertEquals(before, server.ids(VantageRecordTypes.EVENT))
        assertEquals(0, phone.sync.observeStatus().first()!!.waitingChanges)
    }

    @Test
    fun testEventsAndTagsOfThemStayOnTheDevice() = runTest {
        val id = phone.store.addTestEvent(made("Test"))
        phone.store.tagEvent(id, phone.store.addTag("Uni"))
        phone.sync.connect(STORE, TOKEN)
        assertEquals(emptyList(), server.ids(VantageRecordTypes.EVENT))
        assertEquals(emptyList(), server.ids(VantageRecordTypes.TAGGING))
    }

    @Test
    fun aRefusedTokenStopsConnectingAndIsReportedOnSync() = runTest {
        assertFailsWith<SmallsyncException> { phone.sync.connect(STORE, "wrong") }
        assertNull(phone.sync.observeStatus().first())

        phone.store.addLocal(made("Waiting"))
        phone.sync.connect(STORE, TOKEN)
        phone.database.sync().saveStore(phone.database.sync().store()!!.copy(token = "wrong"))
        phone.store.addLocal(made("Also waiting"))
        phone.sync.sync()

        val status = assertNotNull(phone.sync.observeStatus().first())
        assertTrue(status.isAccessRefused)
        assertEquals("Token refused", status.problem)
        assertEquals(1, status.waitingChanges)
    }

    @Test
    fun loginsAndFolioTokensSyncAsCredentials() = runTest {
        phone.database.credentials().upsert(CredentialEntity("c1", "https://dav.test/", CredentialSecret.Login("deniz", "pw"), kotlin.time.Clock.System.now()))
        phone.sync.connect(STORE, TOKEN)
        laptop.sync.connect(STORE, TOKEN)
        assertEquals(CredentialSecret.Login("deniz", "pw"), laptop.database.credentials().all().single().secret)
        assertEquals("login", server.valueOf(VantageRecordTypes.CREDENTIAL, "c1")!!.jsonObject["secret"]!!.jsonObject["type"]!!.jsonPrimitive.content)
    }

    private fun partyAsFollowedEvent() =
        FollowedEvent(WEB_EVENT, ResolvedEvent(source = EventSource.Http(WEB_EVENT), format = EventFormat.OpenEvnt, data = OpenEvnt.parse(Json.parseToJsonElement(server.webEvent))))

    @Test
    fun aFollowedStoreReachesTheOtherDeviceAndUnfollowingDoesToo() = runTest {
        val follow = SubscribedCalendar.Store("https://protocal.test/calendars/abc/")
        phone.store.followStore(follow)
        phone.sync.connect(STORE, TOKEN)
        laptop.sync.connect(STORE, TOKEN)
        assertEquals(listOf(follow), laptop.store.followedStores())
        assertEquals(listOf(follow.url), server.ids(VantageRecordTypes.FOLLOW))

        laptop.store.forgetCalendar(follow)
        laptop.sync.sync()
        phone.sync.sync()
        assertEquals(emptyList(), phone.store.followedStores())
        assertEquals(emptyList(), server.ids(VantageRecordTypes.FOLLOW))
    }

    @Test
    fun hidingAFollowedEventHidesItOnTheOtherDeviceToo() = runTest {
        val follow = SubscribedCalendar.Store("https://protocal.test/calendars/abc/")
        val party = listOf(partyAsFollowedEvent())
        for (device in listOf(phone, laptop)) {
            device.store.followStore(follow)
            device.store.syncFollowedStore(follow, party, emptySet())
        }
        phone.store.remove(assertNotNull(phone.store.findStoredCopyId(ResolvedEvent(source = EventSource.Calendar(follow, WEB_EVENT)))))
        phone.sync.connect(STORE, TOKEN)
        laptop.sync.connect(STORE, TOKEN)

        assertEquals(emptyList(), laptop.names())
        assertEquals(listOf("Party"), laptop.store.observeHiddenCalendarEvents().first().map { it.title })
        assertEquals(emptyList(), server.ids(VantageRecordTypes.EVENT))

        laptop.store.unhideCalendarEvent(EventSource.Calendar(follow, WEB_EVENT))
        laptop.sync.sync()
        phone.sync.sync()
        assertEquals(emptyList(), phone.store.observeHiddenCalendarEvents().first())
    }

    @Test
    fun twoDevicesThatAddedTheSameLinkEndWithOneEventHoldingBothTags() = runTest {
        phone.store.addFromLink(WEB_EVENT)
        laptop.store.addFromLink(WEB_EVENT)
        phone.store.tagEvent(phone.store.observeList().first().single().id!!, phone.store.addTag("Phone tag"))
        laptop.store.tagEvent(laptop.store.observeList().first().single().id!!, laptop.store.addTag("Laptop tag"))

        phone.sync.connect(STORE, TOKEN)
        laptop.sync.connect(STORE, TOKEN)
        phone.sync.sync()
        laptop.sync.sync()
        phone.sync.sync()

        for (device in listOf(phone, laptop)) {
            assertEquals(listOf("Party"), device.names())
            assertEquals(setOf("Phone tag", "Laptop tag"), device.store.observeTagsOf(device.store.observeList().first().single().id!!).first().map { it.name }.toSet())
        }
        assertEquals(1, server.ids(VantageRecordTypes.EVENT).size)
    }

    private suspend fun Device.signIn() = sync.finishSignIn(server.signIn.approve(sync.startSignIn(STORE, REDIRECT_URI)))

    private suspend fun Device.status() = assertNotNull(sync.observeStatus().first())

    @Test
    fun signingInSyncsWithoutAStoredToken() = runTest {
        phone.store.addLocal(made("Signed in"))
        phone.signIn()

        assertEquals(1, server.ids(VantageRecordTypes.EVENT).size)
        assertNull(phone.database.sync().store()!!.token)
        assertTrue(phone.status().usesSignIn)
        assertNull(phone.status().problem)
        assertEquals(SignInProgress(), phone.sync.signInProgress.value)
    }

    @Test
    fun aRefusedAccessTokenIsRenewedOnceAndTheNextRenewalUsesTheNewRefreshToken() = runTest {
        phone.signIn()
        server.signIn.expireAccessTokens()
        phone.store.addLocal(made("After an hour"))
        phone.sync.sync()
        server.signIn.expireAccessTokens()
        phone.store.addLocal(made("After two hours"))
        phone.sync.sync()

        assertEquals(2, server.signIn.renewals)
        assertEquals(2, server.ids(VantageRecordTypes.EVENT).size)
        assertNull(phone.status().problem)
    }

    @Test
    fun aDeadSignInShowsSignedOutAndSigningInAgainCarriesOn() = runTest {
        phone.store.addTag("Uni")
        phone.signIn()
        server.signIn.endSession()
        phone.store.addTag("Home")
        phone.sync.sync()

        assertEquals("Signed Out", phone.status().problem)
        assertTrue(phone.status().isAccessRefused)
        assertEquals(1, phone.status().waitingChanges)
        phone.sync.sync()
        assertEquals("Signed Out", phone.status().problem)

        server.pullsFromStart = 0
        phone.signIn()
        assertNull(phone.status().problem)
        assertEquals(2, server.ids(VantageRecordTypes.TAG).size)
        assertEquals(0, server.pullsFromStart)
    }

    @Test
    fun disconnectingRevokesTheSignInAndForgetsIt() = runTest {
        phone.signIn()
        phone.sync.disconnect()

        assertEquals(1, server.signIn.revocations)
        assertEquals(emptyMap(), phone.secrets.values.filterKeys { it == "smallsyncSession" })
        assertNull(phone.sync.observeStatus().first())
    }

    @Test
    fun disconnectingFromAScreenThatClosesStillRevokes() = runTest {
        phone.signIn()
        val disconnecting = launch(start = CoroutineStart.UNDISPATCHED) { phone.sync.disconnect() }
        disconnecting.cancel()
        disconnecting.join()

        assertEquals(1, server.signIn.revocations)
        assertNull(phone.sync.observeStatus().first())
    }

    @Test
    fun connectingWithATokenForgetsAnEarlierSignIn() = runTest {
        phone.signIn()
        phone.sync.connect(STORE, TOKEN)

        assertEquals(1, server.signIn.revocations)
        assertEquals(TOKEN, phone.database.sync().store()!!.token)
    }

    @Test
    fun aCancelledSignInLeavesNothingConnected() = runTest {
        val state = Url(phone.sync.startSignIn(STORE, REDIRECT_URI)).parameters["state"]
        phone.sync.finishSignIn("$REDIRECT_URI?error=access_denied&state=$state")

        assertEquals("Sign-in cancelled", phone.sync.signInProgress.value.problem)
        assertNull(phone.sync.observeStatus().first())
    }

    @Test
    fun aReplyToAnotherSignInIsRefused() = runTest {
        phone.sync.startSignIn(STORE, REDIRECT_URI)
        phone.sync.finishSignIn("$REDIRECT_URI?code=stolen&state=other")

        assertEquals("Sign-in expired", phone.sync.signInProgress.value.problem)
        assertNull(phone.sync.observeStatus().first())
    }

    @Test
    fun aDeviceAwayForOverAYearDoesNotBringBackWhatWasDeletedElsewhere() = runTest {
        val longAgo = phone.store.addLocal(made("Deleted long ago"))
        val lately = phone.store.addLocal(made("Deleted lately"))
        phone.sync.connect(STORE, TOKEN)
        laptop.sync.connect(STORE, TOKEN)
        laptop.store.remove(longAgo)
        laptop.sync.sync()
        server.dropDeletes()
        laptop.store.remove(lately)
        laptop.sync.sync()
        phone.store.addLocal(made("Not pushed yet"))
        phone.clock.ahead = 400.days

        phone.sync.sync()

        assertEquals(listOf("Not pushed yet"), phone.names())
        assertEquals(1, server.ids(VantageRecordTypes.EVENT).size)
    }

    @Test
    fun aPatchThatDoesNotApplyDoesNotBringBackWhatWasDeletedElsewhere() = runTest {
        val id = phone.store.addLocal(made("Deleted"))
        val tag = phone.store.addTag("Uni")
        phone.sync.connect(STORE, TOKEN)
        laptop.sync.connect(STORE, TOKEN)
        laptop.store.remove(id)
        laptop.store.renameTag(tag, "University")
        laptop.sync.sync()
        phone.database.sync().deleteRecord(VantageRecordTypes.TAG, tag)

        phone.sync.sync()

        assertEquals(emptyList<String>(), phone.names())
        assertEquals(emptyList(), server.ids(VantageRecordTypes.EVENT))
    }

    private fun party(
        name: String = """"en":"Party"""",
        time: String = "13:45",
        venue: String = """"address":"Gedimino pr. 9","countryCode":"LT"""",
        links: String = "",
    ) = OpenEvnt.parse(
        Json.parseToJsonElement(
            """{"v":"0.2","id":"urn:x:party","name":{$name},"venue":{$venue},"occurrences":[{"start":"2026-11-26T$time[Europe/Vilnius]"}],"components":[$links]}""",
        ),
    )

    private fun link(path: String) = """{"${'$'}type":"directory.evnt.component.link#0","url":"https://events.test/$path"}"""

    private suspend fun sharedParty(): String {
        val id = phone.store.addLocal(party())
        phone.sync.connect(STORE, TOKEN)
        laptop.sync.connect(STORE, TOKEN)
        return id
    }

    private suspend fun editOnBothThenSync(id: String, onPhone: OpenEvnt, onLaptop: OpenEvnt) {
        phone.store.saveEdited(id, onPhone)
        laptop.store.saveEdited(id, onLaptop)
        phone.sync.sync()
        laptop.sync.sync()
        phone.sync.sync()
    }

    private suspend fun assertBothHave(id: String, expected: OpenEvnt) {
        assertEquals(expected, phone.store.find(id)?.data)
        assertEquals(expected, laptop.store.find(id)?.data)
    }

    private fun renamed(record: JsonElement, name: String): JsonElement {
        val document = record.jsonObject.getValue("document").jsonObject
        return JsonObject(record.jsonObject + ("document" to JsonObject(document + ("name" to buildJsonObject { put("en", name) }))))
    }

    @Test
    fun changesToDifferentPartsOfOneEventAreBothKept() = runTest {
        val id = sharedParty()

        editOnBothThenSync(id, party(time = "18:00"), party(name = """"en":"Birthday""""))

        assertBothHave(id, party(name = """"en":"Birthday"""", time = "18:00"))
    }

    @Test
    fun namesInDifferentLanguagesAddedOnTwoDevicesAreBothKept() = runTest {
        val id = sharedParty()

        editOnBothThenSync(id, party(name = """"en":"Party","lt":"Vakarėlis""""), party(name = """"en":"Birthday""""))

        assertBothHave(id, party(name = """"en":"Birthday","lt":"Vakarėlis""""))
    }

    @Test
    fun whenBothDevicesChangeOnePartOfAnEventTheLaterSyncWins() = runTest {
        val id = sharedParty()

        editOnBothThenSync(id, party(name = """"en":"From the phone"""", time = "18:00"), party(name = """"en":"From the laptop""""))

        assertBothHave(id, party(name = """"en":"From the laptop"""", time = "18:00"))
    }

    @Test
    fun aListChangedOnBothDevicesIsKeptWholeFromTheLaterSync() = runTest {
        val id = sharedParty()

        editOnBothThenSync(id, party(links = link("tickets")), party(links = link("map")))

        assertBothHave(id, party(links = link("map")))
    }

    @Test
    fun changesThatWouldNotMakeAValidEventTogetherAreNotMixed() = runTest {
        val id = sharedParty()

        editOnBothThenSync(id, party(venue = """"countryCode":"LT""""), party(venue = """"address":"Gedimino pr. 9""""))

        assertBothHave(id, party(venue = """"address":"Gedimino pr. 9""""))
    }

    @Test
    fun aChangeFromAVersionThatMergesWholeDocumentsIsMergedByParts() = runTest {
        val id = phone.store.addLocal(party())
        phone.sync.connect(STORE, TOKEN)
        val seenByOldVersion = server.valueOf(VantageRecordTypes.EVENT, id)!!
        server.syncAsVersionThatMergesWholeDocuments(id, seenByOldVersion, renamed(seenByOldVersion, "Birthday"))

        phone.store.saveEdited(id, party(time = "18:00"))
        phone.sync.sync()

        val expected = party(name = """"en":"Birthday"""", time = "18:00")
        assertEquals(expected, phone.store.find(id)?.data)
        assertEquals(expected, OpenEvnt.parse(server.valueOf(VantageRecordTypes.EVENT, id)!!.jsonObject.getValue("document")))
    }

    @Test
    fun aVersionThatMergesWholeDocumentsSyncingLastStillWinsAndSyncingSettles() = runTest {
        val id = phone.store.addLocal(party())
        phone.sync.connect(STORE, TOKEN)
        val seenByOldVersion = server.valueOf(VantageRecordTypes.EVENT, id)!!
        phone.store.saveEdited(id, party(time = "18:00"))
        phone.sync.sync()

        server.syncAsVersionThatMergesWholeDocuments(id, seenByOldVersion, renamed(seenByOldVersion, "Birthday"))
        phone.sync.sync()
        val settled = server.logLength
        phone.sync.sync()

        assertEquals(party(name = """"en":"Birthday""""), phone.store.find(id)?.data)
        assertEquals(settled, server.logLength)
    }

    @Test
    fun whatIsChangedHereWhileSyncingIsNotUndone() = runTest {
        val quiz = CalendarMarker("quiz", "Quiz", PartialDate.parse("2026-11-30[Europe/Vilnius]"))
        val id = sharedParty()
        phone.store.saveMarker(quiz)
        phone.sync.sync()
        laptop.sync.sync()
        laptop.store.saveMarker(quiz.copy(label = "Quiz moved"))
        laptop.store.saveEdited(id, party(name = """"en":"Birthday""""))
        laptop.store.addFromLink(WEB_EVENT)
        laptop.sync.sync()
        server.beforeAnswering = { request ->
            if (request.url.toString() == WEB_EVENT) {
                server.beforeAnswering = {}
                phone.store.removeMarker(quiz.id)
                phone.store.saveEdited(id, party(time = "18:00"))
            }
        }

        phone.sync.sync()

        val expected = party(name = """"en":"Birthday"""", time = "18:00")
        assertEquals(emptyList(), phone.store.observeMarkers().first())
        assertEquals(expected, phone.store.find(id)?.data)

        laptop.sync.sync()

        assertEquals(emptyList(), laptop.store.observeMarkers().first())
        assertBothHave(id, expected)
    }

    private suspend fun uploadOnLaptopThenSync(id: String, phoneCanReachFolio: Boolean) {
        laptop.store.uploadToFolio(id)
        laptop.sync.sync()
        server.folioIsUnreachable = !phoneCanReachFolio
        phone.sync.sync()
        server.folioIsUnreachable = false
        phone.store.uploadPending()
    }

    private fun onFolio() = OpenEvnt.parse(server.folio.values.single())

    @Test
    fun anEditReachesFolioWhenAnotherDeviceUploadedTheEvent() = runTest {
        val id = sharedParty()
        phone.store.saveEdited(id, party(name = """"en":"Birthday""""))
        laptop.store.saveEdited(id, party(time = "18:00"))

        uploadOnLaptopThenSync(id, phoneCanReachFolio = true)

        val expected = party(name = """"en":"Birthday"""", time = "18:00").copy(id = "https://folio.test/events/f1.evnt.json")
        assertEquals(expected, onFolio())
        assertEquals(expected, phone.store.find(id)?.data)
        assertNull(server.valueOf(VantageRecordTypes.EVENT, id)!!.jsonObject["document"])
    }

    @Test
    fun anEditReachesFolioEvenIfTheUploadedEventCouldNotBeReadWhileSyncing() = runTest {
        val id = sharedParty()
        phone.store.saveEdited(id, party(name = """"en":"Birthday""""))

        uploadOnLaptopThenSync(id, phoneCanReachFolio = false)

        assertEquals("Birthday", onFolio().name["en"])
    }

    @Test
    fun anUploadedEventThatCannotBeReadKeepsThisDevicesCopyUntilItCan() = runTest {
        val id = sharedParty()
        laptop.store.saveEdited(id, party(time = "18:00"))
        laptop.store.uploadToFolio(id)
        laptop.sync.sync()
        server.folioIsUnreachable = true

        phone.sync.sync()

        assertEquals(party().occurrences, phone.store.find(id)?.data?.occurrences)
        assertIs<EventSource.Folio>(phone.store.find(id)?.source)

        server.folioIsUnreachable = false
        phone.store.refresh(id)

        assertEquals(party(time = "18:00").occurrences, phone.store.find(id)?.data?.occurrences)
    }

    @Test
    fun anEventUploadedElsewhereWithoutLocalEditsQueuesNothing() = runTest {
        val id = sharedParty()

        uploadOnLaptopThenSync(id, phoneCanReachFolio = true)

        assertNull(phone.store.observePendingUpload(id).first())
    }

    @Test
    fun aCopyLeftOnAnUploadedEventByAnOlderVersionIsNotShownInsteadOfFolio() = runTest {
        val id = sharedParty()
        laptop.store.saveEdited(id, party(time = "18:00"))
        laptop.store.uploadToFolio(id)
        laptop.sync.sync()
        val uploaded = server.valueOf(VantageRecordTypes.EVENT, id)!!.jsonObject
        val leftOver = JsonObject(uploaded + ("document" to party().toJson()))
        server.write("patch", VantageRecordTypes.EVENT, id, changeBetween(RecordKey(VantageRecordTypes.EVENT, id), uploaded, leftOver).value)

        phone.sync.sync()

        assertEquals(party(time = "18:00").occurrences, phone.store.find(id)?.data?.occurrences)
        assertNull(server.valueOf(VantageRecordTypes.EVENT, id)!!.jsonObject["document"])
    }
}
