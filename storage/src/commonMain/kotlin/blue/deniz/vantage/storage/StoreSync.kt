package blue.deniz.vantage.storage

import androidx.room3.withWriteTransaction
import blue.deniz.vantage.core.EventSource
import blue.deniz.vantage.core.JsonPatchException
import blue.deniz.vantage.core.SmallsyncAccess
import blue.deniz.vantage.core.SmallsyncChange
import blue.deniz.vantage.core.SmallsyncClient
import blue.deniz.vantage.core.SmallsyncEntry
import blue.deniz.vantage.core.SmallsyncException
import blue.deniz.vantage.core.SmallsyncOperation
import blue.deniz.vantage.core.SmallsyncSessionEndedException
import blue.deniz.vantage.core.SmallsyncSignInException
import blue.deniz.vantage.core.SmallsyncStoreInfo
import blue.deniz.vantage.core.jsonPointerOf
import blue.deniz.vantage.core.patched
import directory.evnt.OpenEvnt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

data class SyncStatus(
    val storeUrl: String,
    val lastSyncedAt: Instant?,
    val isSyncing: Boolean,
    val problem: String?,
    val isAccessRefused: Boolean,
    val usesSignIn: Boolean,
    val waitingChanges: Int,
    val syncedEvents: Int,
    val syncedTags: Int,
)

data class SignInProgress(val isFinishing: Boolean = false, val problem: String? = null)

private data class SyncActivity(
    val isSyncing: Boolean = false,
    val problem: String? = null,
    val isAccessRefused: Boolean = false,
    val waitingChanges: Int = 0,
)

private val SYNCED_TABLES = arrayOf(
    "events", "event_cache", "tags", "tag_parents", "event_tags", "markers", "periods", "credentials", "followed_stores", "hidden_calendar_events",
)
private const val MAX_ROUNDS = 4
private const val PARALLEL_FETCHES = 6
private val PULL_FROM_START_AFTER = 365.days

private class StoreStartedOver : Exception()

private class DocumentEdit(val before: JsonElement, val after: JsonElement)

class StoreSync(
    private val database: VantageDatabase,
    private val store: EventStore,
    private val client: SmallsyncClient,
    private val sessions: SmallsyncSessions,
    private val clock: Clock = Clock.System,
) {
    private val dao get() = database.sync()
    private val running = Mutex()
    private val activity = MutableStateFlow(SyncActivity())
    private val progress = MutableStateFlow(SignInProgress())
    val signInProgress: StateFlow<SignInProgress> = progress.asStateFlow()

    fun observeStatus(): Flow<SyncStatus?> =
        combine(dao.observeStore(), dao.observeRecordCounts(), activity) { connection, counts, activity ->
            connection ?: return@combine null
            val countByType = counts.associate { it.type to it.count }
            SyncStatus(
                storeUrl = connection.url,
                lastSyncedAt = connection.lastSyncedAt,
                isSyncing = activity.isSyncing,
                problem = activity.problem,
                isAccessRefused = activity.isAccessRefused,
                usesSignIn = connection.token == null,
                waitingChanges = activity.waitingChanges,
                syncedEvents = countByType[VantageRecordTypes.EVENT] ?: 0,
                syncedTags = countByType[VantageRecordTypes.TAG] ?: 0,
            )
        }

    fun observeLocalChanges(): Flow<Unit> = database.invalidationTracker.createFlow(*SYNCED_TABLES).map { }

    suspend fun connect(storeUrl: String, token: String) {
        val trimmedToken = token.trim()
        val access = SmallsyncAccess(storeUrl, trimmedToken)
        client.describeStore(access)
        running.withLock {
            replaceConnection(access.normalizedStoreUrl, trimmedToken)
            sessions.end()
        }
        sync()
    }

    suspend fun startSignIn(storeUrl: String, redirectUri: String): String {
        progress.value = SignInProgress()
        return sessions.startSignIn(storeUrl, redirectUri)
    }

    suspend fun finishSignIn(redirectedTo: String) {
        progress.value = SignInProgress(isFinishing = true)
        try {
            running.withLock {
                val storeUrl = sessions.finishSignIn(redirectedTo)
                val connection = dao.store()
                if (connection == null || connection.url != storeUrl || connection.token != null) replaceConnection(storeUrl, token = null)
                activity.value = SyncActivity()
            }
        } catch (cancelled: CancellationException) {
            progress.value = SignInProgress()
            throw cancelled
        } catch (failed: Exception) {
            progress.value = SignInProgress(problem = signInProblemOf(failed))
            return
        }
        progress.value = SignInProgress()
        sync()
    }

    suspend fun changeToken(token: String) {
        val connection = dao.store() ?: return
        client.describeStore(SmallsyncAccess(connection.url, token.trim()))
        running.withLock { dao.saveStore(connection.copy(token = token.trim())) }
        sync()
    }

    suspend fun disconnect(): Unit = running.withLock {
        withContext(NonCancellable) {
            database.withWriteTransaction {
                dao.deleteStore()
                dao.deleteAllRecords()
            }
            activity.value = SyncActivity()
            progress.value = SignInProgress()
            sessions.end()
        }
    }

    suspend fun sync() = running.withLock {
        if (dao.store() == null) return@withLock
        activity.update { it.copy(isSyncing = true) }
        try {
            var rounds = 0
            var hasRenewedAccess = false
            while (rounds < MAX_ROUNDS) {
                try {
                    if (!syncRound()) break
                    rounds++
                } catch (refused: SmallsyncException) {
                    if (!refused.isTokenRefused || hasRenewedAccess || !expireAccessToken()) throw refused
                    hasRenewedAccess = true
                }
            }
            activity.value = SyncActivity()
        } catch (cancelled: CancellationException) {
            activity.update { it.copy(isSyncing = false) }
            throw cancelled
        } catch (failed: Exception) {
            val isAccessRefused = failed is SmallsyncSessionEndedException || (failed as? SmallsyncException)?.isTokenRefused == true
            activity.value = SyncActivity(
                problem = if (isAccessRefused && dao.store()?.token == null) "Signed Out" else syncProblemOf(failed),
                isAccessRefused = isAccessRefused,
                waitingChanges = countWaitingChanges(),
            )
        }
    }

    private suspend fun replaceConnection(storeUrl: String, token: String?) {
        database.withWriteTransaction {
            dao.deleteStore()
            dao.deleteAllRecords()
            dao.saveStore(SyncStoreEntity(storeUrl, token, storeUuid = null, storeRestoredAt = null, lastSeq = 0, lastSyncedAt = null))
        }
        activity.value = SyncActivity()
    }

    private suspend fun expireAccessToken(): Boolean {
        val connection = dao.store() ?: return false
        if (connection.token != null) return false
        sessions.expireAccessToken(connection.url)
        return true
    }

    private suspend fun countWaitingChanges(): Int {
        val synced = dao.allRecords().associateBy { RecordKey(it.type, it.id) }
        val local = database.currentRecords()
        return (synced.keys + local.keys).count { key ->
            val row = synced[key]
            row?.isAppliedHere != false && local[key] != row?.value?.let(recordJson::parseToJsonElement)
        }
    }

    private suspend fun syncRound(): Boolean {
        var connection = dao.store() ?: return false
        val access = SmallsyncAccess(connection.url, connection.token ?: sessions.accessToken(connection.url))
        val info = client.describeStore(access)
        val pullsFromStart = connection.lastSyncedAt?.let { clock.now() - it > PULL_FROM_START_AFTER } == true
        val isDifferentHistory = info.uuid != connection.storeUuid || info.restoredAt != connection.storeRestoredAt
        if (isDifferentHistory) {
            connection = startOver(connection, info)
        } else if (pullsFromStart) {
            connection = connection.copy(lastSeq = 0)
        }
        val pulled = client.pull(access, connection.lastSeq, VantageRecordTypes.all)
        val syncedRows = dao.allRecords().associateBy { RecordKey(it.type, it.id) }
        val base = syncedRows.mapValues { recordJson.parseToJsonElement(it.value.value) }
        val server = try {
            if (connection.lastSeq == 0L) base.mapValues<RecordKey, JsonElement, JsonElement?> { null } + serverValuesAfter(pulled, emptyMap())
            else serverValuesAfter(pulled, base)
        } catch (_: JsonPatchException) {
            dao.saveStore(connection.copy(lastSeq = 0))
            return true
        }
        val now = clock.now()
        fun mergedWith(local: Map<RecordKey, JsonElement>) = mergeRound(base, local, server) { syncedRows[it]?.isAppliedHere ?: true }

        val writer = RecordWriter(database, store, now)
        val expected = mergedWith(database.currentRecords())
        val prepared = prepareEvents(writer, expected.writes)
        val round = database.withWriteTransaction<MergedRound?> {
            val round = mergedWith(database.currentRecords())
            val stillPrepared = preparedFor(writer, round.writes, expected.writes, prepared) ?: return@withWriteTransaction null
            val writes = round.writes
            val applied = HashMap<RecordKey, Boolean>()
            for ((key, value) in writes.entries.sortedBy { writeOrder(it.key.type, it.value == null) }) {
                applied[key] = writer.write(key, value, stillPrepared[key])
            }
            for ((key, value) in writes) {
                if (key.type == VantageRecordTypes.TAG && value != null && applied[key] == true) writer.saveTagParents(key.id, value)
            }
            for ((id, edit) in round.editsMadeBeforeUpload) store.queueEditMadeBeforeUpload(id, edit.before, edit.after)
            for (key in server.keys + writes.keys) {
                val remote = if (key in server) server[key] else base[key]
                if (remote == null) {
                    dao.deleteRecord(key.type, key.id)
                } else if (key in server || key in applied) {
                    val isAppliedHere = applied[key] ?: syncedRows[key]?.isAppliedHere ?: true
                    dao.saveRecords(listOf(SyncedRecordEntity(key.type, key.id, remote.toString(), isAppliedHere)))
                }
            }
            dao.saveStore(connection.copy(lastSeq = pulled.lastOrNull()?.seq ?: connection.lastSeq, lastSyncedAt = now))
            round
        } ?: return true

        if (round.changes.isNotEmpty()) client.push(access, round.changes)
        return round.changes.isNotEmpty() || writer.mergedTwins
    }

    private suspend fun preparedFor(
        writer: RecordWriter,
        writes: Map<RecordKey, JsonElement?>,
        expectedWrites: Map<RecordKey, JsonElement?>,
        prepared: Map<RecordKey, PreparedEvent>,
    ): Map<RecordKey, PreparedEvent>? {
        val current = prepared.toMutableMap()
        for ((key, value) in writes) {
            if (key.type != VantageRecordTypes.EVENT || value == null || value == expectedWrites[key]) continue
            if (writer.needsFetch(key.id, value)) return null
            val event = writer.prepareEvent(key.id, value)
            if (event == null) current.remove(key) else current[key] = event
        }
        return current
    }

    private suspend fun startOver(connection: SyncStoreEntity, info: SmallsyncStoreInfo): SyncStoreEntity {
        val restarted = connection.copy(storeUuid = info.uuid, storeRestoredAt = info.restoredAt, lastSeq = 0)
        database.withWriteTransaction {
            dao.deleteAllRecords()
            dao.saveStore(restarted)
        }
        return restarted
    }

    private suspend fun prepareEvents(writer: RecordWriter, writes: Map<RecordKey, JsonElement?>): Map<RecordKey, PreparedEvent> = coroutineScope {
        val fetches = Semaphore(PARALLEL_FETCHES)
        writes.entries
            .filter { it.key.type == VantageRecordTypes.EVENT && it.value != null }
            .map { (key, value) -> async { fetches.withPermit { writer.prepareEvent(key.id, value!!)?.let { key to it } } } }
            .awaitAll()
            .filterNotNull()
            .toMap()
    }
}

fun syncProblemOf(failed: Exception): String = when {
    failed is SmallsyncException && failed.isTokenRefused -> "Token refused"
    failed is SmallsyncException -> failed.message ?: "The store answered ${failed.status}"
    else -> failed.message ?: "Can't reach the store"
}

fun signInProblemOf(failed: Exception): String = when (failed) {
    is SmallsyncSignInException -> failed.message.orEmpty()
    else -> "Sign-in failed"
}

private fun writeOrder(type: String, isRemoval: Boolean): Int {
    val order = listOf(
        VantageRecordTypes.TAG,
        VantageRecordTypes.EVENT,
        VantageRecordTypes.TAGGING,
        VantageRecordTypes.MARKER,
        VantageRecordTypes.PERIOD,
        VantageRecordTypes.CREDENTIAL,
        VantageRecordTypes.FOLLOW,
        VantageRecordTypes.HIDDEN_FOLLOWED_EVENT,
    )
    val index = order.indexOf(type)
    return if (isRemoval) order.size * 2 - index else index
}

internal fun serverValuesAfter(pulled: List<SmallsyncEntry>, base: Map<RecordKey, JsonElement>): Map<RecordKey, JsonElement?> {
    val values = LinkedHashMap<RecordKey, JsonElement?>()
    for (entry in pulled) {
        val key = RecordKey(entry.type, entry.id)
        val before = if (key in values) values[key] else base[key]
        values[key] = when (entry.op) {
            SmallsyncOperation.Set -> entry.value
            SmallsyncOperation.Delete -> null
            SmallsyncOperation.Patch -> {
                val operations = entry.value as? JsonArray ?: throw JsonPatchException("A patch entry has no operations")
                (before ?: throw JsonPatchException("A patch for a record this device doesn't have")).patched(operations)
            }
        }
    }
    return values
}

private class MergedRound(
    val writes: Map<RecordKey, JsonElement?>,
    val changes: List<SmallsyncChange>,
    val editsMadeBeforeUpload: Map<String, DocumentEdit>,
)

private fun mergeRound(
    base: Map<RecordKey, JsonElement>,
    local: Map<RecordKey, JsonElement>,
    server: Map<RecordKey, JsonElement?>,
    isAppliedHere: (RecordKey) -> Boolean,
): MergedRound {
    val writes = LinkedHashMap<RecordKey, JsonElement?>()
    val changes = mutableListOf<SmallsyncChange>()
    val editsMadeBeforeUpload = mutableMapOf<String, DocumentEdit>()
    for (key in base.keys + local.keys + server.keys) {
        val before = base[key]
        val remote = if (key in server) server[key] else before
        val current = if (isAppliedHere(key)) local[key] else before
        val merged = if (key.type == VantageRecordTypes.EVENT) mergedEventRecord(before, current, remote) else mergedRecord(before, current, remote)
        if (key.type == VantageRecordTypes.EVENT) editMadeBeforeUpload(before, current, merged)?.let { editsMadeBeforeUpload[key.id] = it }
        if (merged != current || !isAppliedHere(key)) writes[key] = merged
        if (merged != remote) changes += changeBetween(key, remote, merged)
    }
    return MergedRound(writes, changes, editsMadeBeforeUpload)
}

internal fun mergedRecord(before: JsonElement?, local: JsonElement?, remote: JsonElement?): JsonElement? = when {
    local == before -> remote
    remote == before -> local
    local == null || remote == null -> local
    local is JsonObject && remote is JsonObject -> {
        val previous = before as? JsonObject ?: JsonObject(emptyMap())
        val merged = remote.toMutableMap()
        for (field in previous.keys + local.keys) {
            if (local[field] == previous[field]) continue
            val value = local[field]
            if (value == null) merged.remove(field) else merged[field] = value
        }
        JsonObject(merged)
    }
    else -> local
}

internal fun mergedEventRecord(before: JsonElement?, local: JsonElement?, remote: JsonElement?): JsonElement? {
    val merged = mergedRecord(before, local, remote)
    if (merged !is JsonObject) return merged
    if (sourceIn(merged) is EventSource.Remote) return JsonObject(merged - "document")
    val previousDocument = documentIn(before) ?: return merged
    val localDocument = documentIn(local) ?: return merged
    val remoteDocument = documentIn(remote) ?: return merged
    return JsonObject(merged + ("document" to mergedDocument(previousDocument, localDocument, remoteDocument)))
}

private fun documentIn(record: JsonElement?): JsonObject? = (record as? JsonObject)?.get("document") as? JsonObject

private fun sourceIn(record: JsonElement?): EventSource? = record?.let { decodeRecord(EventRecord.serializer(), it)?.source }

private fun editMadeBeforeUpload(before: JsonElement?, local: JsonElement?, merged: JsonElement?): DocumentEdit? {
    if (sourceIn(local) !is EventSource.Local || sourceIn(merged) !is EventSource.Folio) return null
    val previousDocument = documentIn(before) ?: return null
    val localDocument = documentIn(local) ?: return null
    return DocumentEdit(previousDocument, localDocument).takeIf { previousDocument != localDocument }
}

internal fun mergedDocument(before: JsonElement, local: JsonElement, remote: JsonElement): JsonElement = when {
    local == before -> remote
    remote == before -> local
    else -> mergedByParts(before, local, remote)?.takeIf { OpenEvnt.issuesOf(it).isEmpty() } ?: local
}

private fun mergedByParts(before: JsonElement?, local: JsonElement?, remote: JsonElement?): JsonElement? = when {
    local == before -> remote
    remote == before -> local
    before is JsonObject && local is JsonObject && remote is JsonObject ->
        JsonObject((remote.keys + local.keys).mapNotNull { field -> mergedByParts(before[field], local[field], remote[field])?.let { field to it } }.toMap())
    else -> local
}

@OptIn(ExperimentalUuidApi::class)
internal fun changeBetween(key: RecordKey, remote: JsonElement?, wanted: JsonElement?): SmallsyncChange {
    val changeKey = Uuid.random().toString()
    return when {
        wanted == null -> SmallsyncChange(changeKey, SmallsyncOperation.Delete, key.type, key.id)
        remote is JsonObject && wanted is JsonObject -> SmallsyncChange(changeKey, SmallsyncOperation.Patch, key.type, key.id, patchBetween(remote, wanted))
        else -> SmallsyncChange(changeKey, SmallsyncOperation.Set, key.type, key.id, wanted)
    }
}

private fun patchBetween(remote: JsonObject, wanted: JsonObject): JsonArray {
    val operations = mutableListOf<JsonElement>()
    for (field in remote.keys + wanted.keys) {
        val old = remote[field]
        val new = wanted[field]
        if (old == new) continue
        val path = jsonPointerOf(field)
        if (old != null) operations += operation("test", path, old)
        operations += when {
            new == null -> operation("remove", path, null)
            old == null -> operation("add", path, new)
            else -> operation("replace", path, new)
        }
    }
    return JsonArray(operations)
}

private fun operation(name: String, path: String, value: JsonElement?) = buildJsonObject {
    put("op", name)
    put("path", path)
    if (value != null) put("value", value)
}
