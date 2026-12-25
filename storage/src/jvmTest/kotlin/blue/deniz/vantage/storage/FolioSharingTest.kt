package blue.deniz.vantage.storage

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import blue.deniz.vantage.core.EventException
import blue.deniz.vantage.core.EventFetcher
import blue.deniz.vantage.core.EventFormat
import blue.deniz.vantage.core.EventResolver
import blue.deniz.vantage.core.EventSource
import blue.deniz.vantage.core.FolioClient
import blue.deniz.vantage.core.ResolvedEvent
import directory.evnt.OpenEvnt
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.IOException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

private const val FOLIO = "https://folio.test"
private const val SHARED_URL = "$FOLIO/events/f1.evnt.json"
private const val EDIT_TOKEN = "k1"

private class FakeFolio {
    val documents = mutableMapOf<String, String>()
    val requests = mutableListOf<String>()
    var refusesUploads = false
    var refusesEdits = false
    var isUnreachable = false
    var whileCreating: suspend () -> Unit = {}
    var whileReplacing: suspend () -> Unit = {}
    var whileReading: suspend () -> Unit = {}

    suspend fun MockRequestHandleScope.answer(request: HttpRequestData) = when {
        isUnreachable -> throw IOException("Unable to resolve host")
        request.method == HttpMethod.Post && refusesUploads ->
            respond("""{"error":"Invalid evnt schema payload","details":[{"path":["name"],"message":"Required"}]}""", HttpStatusCode.BadRequest)
        request.method == HttpMethod.Post && request.url.toString() == "$FOLIO/events" -> {
            requests += "POST"
            documents[SHARED_URL] = withId(bodyOf(request))
            whileCreating()
            respond("""{"id":"f1","edit_token":"$EDIT_TOKEN"}""", HttpStatusCode.Created)
        }
        request.method == HttpMethod.Put && request.headers[HttpHeaders.Authorization] != "Bearer $EDIT_TOKEN" ->
            respond("""{"error":"Invalid edit token"}""", HttpStatusCode.Forbidden)
        request.method == HttpMethod.Put -> {
            requests += "PUT"
            val refuses = refusesEdits
            whileReplacing()
            if (refuses) {
                respond("""{"error":"Invalid evnt schema payload"}""", HttpStatusCode.BadRequest)
            } else {
                documents[SHARED_URL] = withId(bodyOf(request))
                respond(documents.getValue(SHARED_URL))
            }
        }
        else -> {
            val found = documents[request.url.toString()]
            whileReading()
            found?.let { respond(it) } ?: respond("""{"error":"Event not found"}""", HttpStatusCode.NotFound)
        }
    }

    private fun bodyOf(request: HttpRequestData) = (request.body as TextContent).text

    private fun withId(json: String) = JsonObject(Json.parseToJsonElement(json).jsonObject + ("id" to JsonPrimitive(SHARED_URL))).toString()
}

private class HookedClock : Clock {
    var beforeNextRead: (() -> Unit)? = null

    override fun now(): Instant {
        val hook = beforeNextRead
        beforeNextRead = null
        hook?.invoke()
        return Clock.System.now()
    }
}

private class ProcessKilled : Error()

private fun made(name: String) =
    OpenEvnt.parse(Json.parseToJsonElement("""{"v":"0.2","id":"urn:uuid:7","name":{"en":"$name"},"occurrences":[{"start":"2026-11-07T19:00[Europe/Vilnius]"}]}"""))

class FolioSharingTest {
    private val folio = FakeFolio()

    private val client = HttpClient(MockEngine { request -> with(folio) { answer(request) } })

    private val database = Room.inMemoryDatabaseBuilder<VantageDatabase>()
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .build()

    private val clock = HookedClock()

    private val store = EventStore(database, EventResolver(EventFetcher(client)), FolioClient(client, FOLIO), clock = clock)

    private suspend fun uploaded(): String = store.addLocal(made("Movie night")).also { store.uploadToFolio(it) }

    private suspend fun nameOf(id: String) = store.find(id)?.data?.name?.get("en")

    private fun nameOnFolio() = OpenEvnt.parse(Json.parseToJsonElement(folio.documents.getValue(SHARED_URL))).name["en"]

    @AfterTest
    fun close() = database.close()

    @Test
    fun uploadingKeepsTheEditToken() = runTest {
        val id = store.addLocal(made("Movie night"))
        assertEquals(EventSource.Folio("f1", FOLIO), store.uploadToFolio(id))
        val shared = assertNotNull(store.find(id))
        assertEquals(EventSource.Folio("f1", FOLIO), shared.source)
        assertEquals(EDIT_TOKEN, shared.editToken)
        assertEquals(SHARED_URL, shared.data?.id)
        assertEquals("Movie night", shared.data?.name?.get("en"))
    }

    @Test
    fun editingAnUploadedEventSendsItToFolio() = runTest {
        val id = store.addLocal(made("Movie night"))
        store.uploadToFolio(id)
        store.saveEdited(id, made("Movie night, moved"))
        assertEquals(listOf("POST", "PUT"), folio.requests)
        assertTrue(folio.documents.getValue(SHARED_URL).contains("Movie night, moved"))
        val saved = assertNotNull(store.find(id))
        assertEquals("Movie night, moved", saved.data?.name?.get("en"))
        assertEquals(SHARED_URL, saved.data?.id)
    }

    @Test
    fun aRefusedEditKeepsTheEventAsItWas() = runTest {
        val id = store.add(ResolvedEvent(source = EventSource.Folio("f1", FOLIO), format = EventFormat.OpenEvnt, editToken = "wrong"))
        val before = store.find(id)
        val failure = assertFailsWith<EventException> { store.saveEdited(id, made("Hijacked")) }
        assertEquals("Invalid edit token", failure.message)
        assertEquals(403, failure.error.status)
        assertEquals(before, store.find(id))
    }

    @Test
    fun anEventMadeOnFolioIsStoredAsAFolioEvent() = runTest {
        val id = store.addToFolio(made("Movie night"))
        assertEquals(listOf("POST"), folio.requests)
        val made = assertNotNull(store.find(id))
        assertEquals(EventSource.Folio("f1", FOLIO), made.source)
        assertEquals(EDIT_TOKEN, made.editToken)
        assertEquals(SHARED_URL, made.data?.id)
        assertEquals("Movie night", made.data?.name?.get("en"))
    }

    @Test
    fun openingTheEditLinkOfAFollowedEventGivesItTheTokenInsteadOfAddingACopy() = runTest {
        val followed = EventSource.Folio("f1")
        val id = store.add(ResolvedEvent(source = followed, format = EventFormat.OpenEvnt))
        assertEquals(null, store.find(id)?.editToken)

        val preview = store.previewLink(followed.editLink(EDIT_TOKEN))

        assertEquals(id, (preview as LinkPreview.AlreadyStored).id)
        assertEquals(EDIT_TOKEN, store.find(id)?.editToken)
        assertEquals(1, store.observeList().first().size)
    }

    @Test
    fun aRefusedUploadAddsNothing() = runTest {
        folio.refusesUploads = true
        val failure = assertFailsWith<EventException> { store.addToFolio(made("Movie night")) }
        assertEquals("Invalid evnt schema payload\nname Required", failure.message)
        assertEquals(emptyList(), store.observeList().first())
    }

    @Test
    fun aTestEventIsNotUploaded() = runTest {
        val id = store.addTestEvent(made("Test"))
        assertFailsWith<IllegalStateException> { store.uploadToFolio(id) }
        assertEquals(emptyList(), folio.requests)
    }

    @Test
    fun anEditMadeWithoutAConnectionIsKeptAndUploadedLater() = runTest {
        val id = store.addLocal(made("Movie night"))
        store.uploadToFolio(id)
        folio.isUnreachable = true

        store.saveEdited(id, made("Movie night, moved"))
        store.refresh(id)
        store.uploadPending()

        assertEquals("Movie night, moved", store.find(id)?.data?.name?.get("en"))
        assertEquals("Unable to resolve host", store.observePendingUpload(id).first()?.problem)
        folio.isUnreachable = false
        store.uploadPending()
        assertEquals(listOf("POST", "PUT"), folio.requests)
        assertTrue(folio.documents.getValue(SHARED_URL).contains("Movie night, moved"))
        assertNull(store.observePendingUpload(id).first())
    }

    @Test
    fun anEventMadeOnFolioWithoutAConnectionBecomesAFolioEventOnceUploaded() = runTest {
        folio.isUnreachable = true
        val id = store.addToFolio(made("Movie night"))
        store.saveEdited(id, made("Movie night, moved"))
        assertEquals(EventSource.Local(), store.find(id)?.source)
        assertEquals(PendingUploadKind.Create, store.observePendingUpload(id).first()?.kind)

        folio.isUnreachable = false
        store.uploadPending()

        val uploaded = assertNotNull(store.find(id))
        assertEquals(EventSource.Folio("f1", FOLIO), uploaded.source)
        assertEquals(EDIT_TOKEN, uploaded.editToken)
        assertEquals(listOf("POST"), folio.requests)
        assertTrue(folio.documents.getValue(SHARED_URL).contains("Movie night, moved"))
        assertNull(store.observePendingUpload(id).first())
    }

    @Test
    fun uploadingWithoutAConnectionQueuesTheEventUntilThereIsOne() = runTest {
        val id = store.addLocal(made("Movie night"))
        folio.isUnreachable = true

        assertNull(store.uploadToFolio(id))
        assertNull(store.uploadToFolio(id))

        assertEquals(EventSource.Local(), store.find(id)?.source)
        assertEquals(PendingUploadKind.Create, store.observePendingUpload(id).first()?.kind)
        assertEquals(setOf(id), store.observeUploadsToRetry().first())
        assertTrue(store.hasUploadsToRetry())

        folio.isUnreachable = false
        store.uploadPending()

        assertEquals(EventSource.Folio("f1", FOLIO), store.find(id)?.source)
        assertEquals(listOf("POST"), folio.requests)
        assertEquals(false, store.hasUploadsToRetry())
    }

    @Test
    fun anEditMadeWhileTheEventIsFirstUploadedReachesFolio() = runTest {
        val id = store.addLocal(made("Movie night"))
        folio.whileCreating = { store.saveEdited(id, made("Movie night, moved")) }

        assertEquals(EventSource.Folio("f1", FOLIO), store.uploadToFolio(id))
        assertEquals("Movie night, moved", store.find(id)?.data?.name?.get("en"))
        store.uploadPending()

        assertEquals(listOf("POST", "PUT"), folio.requests)
        assertTrue(folio.documents.getValue(SHARED_URL).contains("Movie night, moved"))
        assertEquals("Movie night, moved", store.find(id)?.data?.name?.get("en"))
        assertNull(store.observePendingUpload(id).first())
    }

    @Test
    fun anEditMadeWhileAQueuedEventIsUploadedReachesFolio() = runTest {
        folio.isUnreachable = true
        val id = store.addToFolio(made("Movie night"))
        folio.isUnreachable = false
        folio.whileCreating = { store.saveEdited(id, made("Movie night, moved")) }

        store.uploadPending()
        store.uploadPending()

        assertEquals(listOf("POST", "PUT"), folio.requests)
        assertTrue(folio.documents.getValue(SHARED_URL).contains("Movie night, moved"))
        assertNull(store.observePendingUpload(id).first())
    }

    @Test
    fun aRefusedUploadOfASavedEventIsNotQueued() = runTest {
        val id = store.addLocal(made("Movie night"))
        folio.refusesUploads = true

        assertFailsWith<EventException> { store.uploadToFolio(id) }

        assertNull(store.observePendingUpload(id).first())
    }

    @Test
    fun anEditRefusedOnceTheConnectionIsBackStopsRetryingAndCanBeDiscarded() = runTest {
        folio.documents[SHARED_URL] = """{"v":"0.2","id":"$SHARED_URL","name":{"en":"Movie night"},"occurrences":[{"start":"2026-11-07T19:00[Europe/Vilnius]"}]}"""
        val id = store.add(store.resolver.resolve(ResolvedEvent(source = EventSource.Folio("f1", FOLIO), format = EventFormat.OpenEvnt, editToken = "wrong")))
        folio.isUnreachable = true
        store.saveEdited(id, made("Hijacked"))
        folio.isUnreachable = false

        store.uploadPending()
        val refused = assertNotNull(store.observePendingUpload(id).first())
        assertTrue(refused.isStuck)
        assertEquals("Invalid edit token", refused.problem)
        assertEquals("Hijacked", store.find(id)?.data?.name?.get("en"))

        store.discardPendingUpload(id)
        assertNull(store.observePendingUpload(id).first())
        assertEquals("Movie night", store.find(id)?.data?.name?.get("en"))
    }

    @Test
    fun anEditMadeWhileTheEventIsRefreshedIsKept() = runTest {
        val id = uploaded()
        folio.whileReading = {
            folio.whileReading = {}
            folio.isUnreachable = true
            store.saveEdited(id, made("Movie night, moved"))
            folio.isUnreachable = false
        }

        store.refresh(id)
        assertEquals("Movie night, moved", nameOf(id))
        store.uploadPending()

        assertEquals("Movie night, moved", nameOf(id))
        assertEquals("Movie night, moved", nameOnFolio())
    }

    @Test
    fun aRefusalOfAnOlderVersionDoesNotStopANewerEdit() = runTest {
        val id = uploaded()
        folio.isUnreachable = true
        store.saveEdited(id, made("Movie nigt"))
        folio.isUnreachable = false
        folio.refusesEdits = true
        folio.whileReplacing = {
            folio.whileReplacing = {}
            folio.refusesEdits = false
            store.saveEdited(id, made("Movie night, moved"))
        }

        store.uploadPending()
        assertEquals(false, store.observePendingUpload(id).first()?.isStuck)
        store.uploadPending()

        assertEquals("Movie night, moved", nameOnFolio())
        assertNull(store.observePendingUpload(id).first())
    }

    @Test
    fun anEditMadeWhileAnAnswerIsBeingStoredIsKept() = runTest {
        val id = uploaded()
        folio.isUnreachable = true
        store.saveEdited(id, made("Movie night, first"))
        folio.isUnreachable = false
        var edit: Job? = null
        folio.whileReplacing = {
            folio.whileReplacing = {}
            clock.beforeNextRead = {
                val started = CoroutineScope(Dispatchers.Default).launch { store.saveEdited(id, made("Movie night, second")) }
                runBlocking { withTimeoutOrNull(1000) { started.join() } }
                edit = started
            }
        }

        store.uploadPending()
        assertNotNull(edit).join()
        store.uploadPending()

        assertEquals("Movie night, second", nameOf(id))
        assertEquals("Movie night, second", nameOnFolio())
    }

    @Test
    fun anEditIsStillUploadedAfterTheProcessDiesWhileSendingIt() = runTest {
        val id = uploaded()
        folio.whileReplacing = {
            folio.whileReplacing = {}
            throw ProcessKilled()
        }

        assertFailsWith<ProcessKilled> { store.saveEdited(id, made("Movie night, moved")) }

        assertEquals("Movie night, moved", nameOf(id))
        store.uploadPending()
        assertEquals("Movie night, moved", nameOnFolio())
    }

    @Test
    fun aCancelledEditLeavesNothingBehind() = runTest {
        val id = uploaded()
        val sending = CompletableDeferred<Unit>()
        folio.whileReplacing = {
            sending.complete(Unit)
            awaitCancellation()
        }

        val edit = launch { store.saveEdited(id, made("Movie night, moved")) }
        sending.await()
        edit.cancelAndJoin()

        assertEquals("Movie night", nameOf(id))
        assertNull(store.observePendingUpload(id).first())
    }

    @Test
    fun aNewFolioEventIsStillThereAfterTheProcessDiesWhileSendingIt() = runTest {
        folio.whileCreating = { throw ProcessKilled() }

        assertFailsWith<ProcessKilled> { store.addToFolio(made("Movie night")) }

        val kept = store.observeList().first().single()
        assertEquals("Movie night", kept.data?.name?.get("en"))
        assertEquals(PendingUploadKind.Create, store.observePendingUpload(assertNotNull(kept.id)).first()?.kind)
    }

    @Test
    fun aCancelledNewFolioEventLeavesNothingBehind() = runTest {
        val sending = CompletableDeferred<Unit>()
        folio.whileCreating = {
            sending.complete(Unit)
            awaitCancellation()
        }

        val adding = launch { store.addToFolio(made("Movie night")) }
        sending.await()
        adding.cancelAndJoin()

        assertEquals(emptyList(), store.observeList().first())
    }

    @Test
    fun anEventMadeOnFolioKeepsItsContentWhenItCannotBeReadBack() = runTest {
        folio.whileReading = { throw IOException("Unable to resolve host") }

        val id = store.addToFolio(made("Movie night"))

        assertEquals(EventSource.Folio("f1", FOLIO), store.find(id)?.source)
        assertEquals("Movie night", nameOf(id))
    }

    @Test
    fun theEditTokenSurvivesTheProcessDyingRightAfterTheUpload() = runTest {
        folio.isUnreachable = true
        val id = store.addToFolio(made("Movie night"))
        folio.isUnreachable = false
        folio.whileCreating = {
            folio.whileCreating = {}
            clock.beforeNextRead = { throw ProcessKilled() }
        }

        assertFailsWith<ProcessKilled> { store.uploadPending() }
        store.uploadPending()

        assertEquals(EDIT_TOKEN, store.find(id)?.editToken)
    }

    @Test
    fun restoringARemovedEventRestoresItsQueuedUpload() = runTest {
        val id = uploaded()
        folio.isUnreachable = true
        store.saveEdited(id, made("Movie night, moved"))

        store.restore(assertNotNull(store.remove(id)))
        folio.isUnreachable = false
        store.uploadPending()

        assertEquals("Movie night, moved", nameOf(id))
        assertEquals("Movie night, moved", nameOnFolio())
    }

    private fun backupOfAnOlderCopy() = Backup(
        exportedAt = Clock.System.now(),
        events = listOf(BackupEvent("older", EventSource.Folio("f1", FOLIO), EventFormat.OpenEvnt, Instant.parse("2020-01-01T00:00:00Z"))),
    )

    @Test
    fun aQueuedEditSurvivesItsEventMergingIntoAnOlderCopy() = runTest {
        val id = uploaded()
        folio.isUnreachable = true
        store.saveEdited(id, made("Movie night, moved"))

        store.importBackup(backupOfAnOlderCopy())

        assertEquals("Movie night, moved", nameOf("older"))
        assertEquals(PendingUploadKind.Replace, store.observePendingUpload("older").first()?.kind)
        folio.isUnreachable = false
        store.uploadPending()
        assertEquals("Movie night, moved", nameOnFolio())
    }
}
