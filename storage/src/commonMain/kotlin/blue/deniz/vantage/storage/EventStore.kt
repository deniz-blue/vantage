package blue.deniz.vantage.storage

import blue.deniz.vantage.core.EventDifference
import blue.deniz.vantage.core.differencesFrom
import blue.deniz.vantage.core.isDueForRefresh
import blue.deniz.vantage.core.CalendarEntry
import blue.deniz.vantage.core.CalendarMark
import blue.deniz.vantage.core.CalendarMarker
import blue.deniz.vantage.core.CalendarPeriod
import blue.deniz.vantage.core.EventException
import blue.deniz.vantage.core.EventFormat
import blue.deniz.vantage.core.EventIdentity
import blue.deniz.vantage.core.EventResolver
import blue.deniz.vantage.core.EventSource
import blue.deniz.vantage.core.EventSourceType
import blue.deniz.vantage.core.FolioClient
import blue.deniz.vantage.core.canUploadToFolio
import blue.deniz.vantage.core.documentUri
import blue.deniz.vantage.core.ResolvedEvent
import kotlin.time.Instant
import blue.deniz.vantage.core.Revision
import blue.deniz.vantage.core.SubscribedCalendar
import blue.deniz.vantage.core.timeRanges
import directory.evnt.OpenEvnt
import directory.evnt.translate
import kotlinx.serialization.json.JsonElement
import androidx.room3.withWriteTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

private fun ResolvedEvent.withEditTokenFrom(credentials: List<CredentialEntity>): ResolvedEvent {
    val source = source as? EventSource.Folio ?: return this
    val secret = credentials.firstOrNull { it.url == source.location }?.secret as? CredentialSecret.Token
    return copy(editToken = secret?.token)
}

private fun Exception.meansNoAnswer(): Boolean = when (this) {
    is EventException -> error.status.let { it != null && (it >= 500 || it == 408 || it == 429) }
    is IllegalStateException, is IllegalArgumentException -> false
    else -> true
}

internal fun StoredEvent.toResolvedEvent() = ResolvedEvent(
    id = event.id,
    source = event.source,
    format = event.format,
    raw = cache?.raw,
    data = cache?.data,
    fetchError = cache?.fetchError,
    parseError = cache?.parseError,
    revision = cache?.revision ?: Revision(),
    updatedAt = cache?.fetchedAt,
    fetchAttemptedAt = cache?.fetchAttemptedAt,
    fetchNotBefore = cache?.fetchNotBefore,
)

class RemovedEvent internal constructor(
    internal val stored: StoredEvent,
    internal val timeRanges: List<EventTimeRangeEntity>,
    internal val tagLinks: List<EventTagEntity>,
    internal val pendingUpload: PendingUploadEntity? = null,
) {
    val source: EventSource get() = stored.event.source
}

data class HiddenCalendarEvent(val source: EventSource.Calendar, val title: String?, val startsAt: Instant?)

class ForgottenCalendar internal constructor(
    val calendar: SubscribedCalendar,
    internal val events: List<RemovedEvent>,
    internal val hidden: List<HiddenCalendarEventEntity>,
)

class FollowedEvent(val uid: String, val event: ResolvedEvent)

private class UnsentEdit(val upload: PendingUploadEntity, val eventBefore: StoredEvent, val timeRangesBefore: List<EventTimeRangeEntity>)

private class UnsentCopy(val upload: PendingUploadEntity, val stored: StoredEvent, val timeRanges: List<EventTimeRangeEntity>)

internal class Placement(val keptId: String, val mergedTwins: Boolean)

class RemovedTag internal constructor(
    val tag: TagEntity,
    internal val eventLinks: List<EventTagEntity>,
    internal val parentLinks: List<TagParentEntity>,
)

class EventStore(
    private val database: VantageDatabase,
    val resolver: EventResolver,
    private val folio: FolioClient,
    private val preferredLanguages: List<String> = listOf("en"),
    private val clock: Clock = Clock.System,
) {
    private val events get() = database.events()
    private val tags get() = database.tags()
    private val hiddenCalendarEvents get() = database.hiddenCalendarEvents()
    private val followedStoreRows get() = database.followedStores()
    private val credentials get() = database.credentials()
    private val pendingUploads get() = database.pendingUploads()
    private val uploading = Mutex()
    private val sourceChange = Mutex()
    private val testEventsShownState = MutableStateFlow(false)

    var testEventsShown: Boolean
        get() = testEventsShownState.value
        set(value) {
            testEventsShownState.value = value
        }

    internal fun cacheOf(id: String, event: ResolvedEvent) = EventCacheEntity(
        eventId = id,
        raw = event.raw,
        data = event.data,
        title = event.data?.name?.translate(preferredLanguages),
        fetchError = event.fetchError,
        parseError = event.parseError,
        revision = event.revision,
        fetchedAt = event.updatedAt,
        fetchAttemptedAt = event.fetchAttemptedAt,
        fetchNotBefore = event.fetchNotBefore,
    )

    internal fun timeRangesOf(id: String, event: ResolvedEvent) =
        event.data?.timeRanges().orEmpty().map { EventTimeRangeEntity(id, it.start, it.end, it.sortsAt) }

    @OptIn(ExperimentalUuidApi::class)
    suspend fun add(event: ResolvedEvent): String {
        val id = Uuid.random().toString()
        val placement = place(
            EventEntity(id = id, source = event.source, format = event.format, createdAt = clock.now()),
            cacheOf(id, event),
            timeRangesOf(id, event),
            documentId = event.data?.id,
        )
        saveEditTokenOf(event)
        return placement.keptId
    }

    private fun StoredEvent.identity() = EventIdentity.of(event.source, cache?.data?.id)

    private suspend fun findTwins(identity: EventIdentity, except: String? = null): List<StoredEvent> {
        val ids = buildSet {
            identity.documentUri?.let { addAll(events.idsWithDocumentUri(it)) }
            identity.claimedId?.let { addAll(events.idsOfDocumentsWithId(it)) }
        } - setOfNotNull(except)
        return ids.mapNotNull { events.findEvent(it) }.filter { it.identity().isSameEventAs(identity) }
    }

    internal suspend fun place(
        candidate: EventEntity,
        cache: EventCacheEntity?,
        timeRanges: List<EventTimeRangeEntity>,
        documentId: String?,
        tagIds: Collection<String> = emptyList(),
    ): Placement = database.withWriteTransaction {
        val twins = findTwins(EventIdentity.of(candidate.source, documentId), except = candidate.id)
        val keptId = (twins.map { it.event.rank to it.event.id } + (candidate.rank to candidate.id)).minBy { it.first }.second
        val carried = tagIds.toMutableSet()
        val newestUpload = (twins.map { it.event.id } + candidate.id).mapNotNull { pendingUploads.find(it) }.maxByOrNull { it.queuedAt }
        val unsent = newestUpload?.takeIf { it.eventId != keptId }?.let { upload ->
            events.findEvent(upload.eventId)?.let { UnsentCopy(upload, it, events.timeRangesOf(upload.eventId)) }
        }
        for (twin in twins.filter { it.event.id != keptId }) {
            tags.tagLinksOf(twin.event.id).mapTo(carried) { it.tagId }
            events.deleteEvent(twin.event.id)
        }
        val candidateExists = events.findEvent(candidate.id) != null
        when {
            keptId != candidate.id -> if (candidateExists) {
                tags.tagLinksOf(candidate.id).mapTo(carried) { it.tagId }
                events.deleteEvent(candidate.id)
            }
            candidateExists -> {
                events.updateEvent(candidate)
                cache?.let { events.saveCache(it, timeRanges) }
            }
            cache != null -> events.insertEventWithCache(candidate, cache, timeRanges)
            else -> events.insertEvent(candidate)
        }
        carried.forEach { tags.tagEvent(EventTagEntity(keptId, it)) }
        unsent?.let { moveUnsentCopy(it, keptId) }
        Placement(keptId, mergedTwins = twins.isNotEmpty())
    }

    private suspend fun moveUnsentCopy(unsent: UnsentCopy, keptId: String) {
        events.updateSource(keptId, unsent.stored.event.source)
        events.updateFormat(keptId, unsent.stored.event.format)
        unsent.stored.cache?.let { cache -> events.saveCache(cache.copy(eventId = keptId), unsent.timeRanges.map { it.copy(eventId = keptId) }) }
        pendingUploads.save(unsent.upload.copy(eventId = keptId))
    }

    internal suspend fun queueEditMadeBeforeUpload(id: String, documentBefore: JsonElement, editedDocument: JsonElement) {
        val stored = events.findEvent(id) ?: return
        val source = stored.event.source as? EventSource.Folio ?: return
        val uploadedDocument = stored.cache?.raw?.let(::documentOf) ?: documentBefore
        save(folioEventOf(id, source, mergedDocument(documentBefore, editedDocument, uploadedDocument).toString()))
        queueUpload(id, PendingUploadKind.Replace)
    }

    private suspend fun saveEditTokenOf(event: ResolvedEvent) {
        val source = event.source as? EventSource.Folio ?: return
        saveEditToken(source, event.editToken ?: return)
    }

    @OptIn(ExperimentalUuidApi::class)
    private suspend fun saveEditToken(source: EventSource.Folio, editToken: String) {
        val url = source.location
        val id = credentials.findByUrl(url)?.id ?: Uuid.random().toString()
        credentials.upsert(CredentialEntity(id, url, CredentialSecret.Token(editToken), clock.now()))
    }

    private suspend fun storedEditTokenOf(source: EventSource.Folio): String? =
        (credentials.findByUrl(source.location)?.secret as? CredentialSecret.Token)?.token

    private suspend fun ResolvedEvent.withStoredEditToken(): ResolvedEvent {
        val source = source as? EventSource.Folio ?: return this
        return copy(editToken = storedEditTokenOf(source))
    }

    suspend fun addFromLink(text: String): String? =
        ResolvedEvent.fromLink(text)?.let { add(resolver.resolve(it)) }

    suspend fun previewLink(link: String): LinkPreview {
        val recognized = ResolvedEvent.fromLink(link) ?: return LinkPreview.NotAnEvent("Not a link Vantage can read")
        storedPreviewOf(recognized)?.let { return it }
        val resolved = resolver.resolve(recognized)
        storedPreviewOf(resolved)?.let { return it }
        val problem = resolved.error?.message ?: "No event at this link".takeIf { resolved.data == null }
        return when {
            problem == null -> LinkPreview.New(resolved)
            recognized.format == EventFormat.Unknown -> LinkPreview.NotAnEvent(problem)
            else -> LinkPreview.Broken(resolved, problem)
        }
    }

    suspend fun save(event: ResolvedEvent) {
        val id = requireNotNull(event.id) { "Only a stored event can be saved" }
        events.updateFormat(id, event.format)
        events.saveCache(cacheOf(id, event), timeRangesOf(id, event))
    }

    private fun localEventOf(data: OpenEvnt, isTestEvent: Boolean = false) = ResolvedEvent(
        source = EventSource.Local(isTestEvent),
        format = EventFormat.OpenEvnt,
        raw = data.toJson().toString(),
        data = data,
        updatedAt = clock.now(),
    )

    suspend fun addLocal(data: OpenEvnt): String = add(localEventOf(data))

    suspend fun addTestEvent(data: OpenEvnt): String = add(localEventOf(data, isTestEvent = true))

    suspend fun addToFolio(data: OpenEvnt): String {
        val id = database.withWriteTransaction { addLocal(data).also { queueUpload(it, PendingUploadKind.Create) } }
        try {
            uploadToFolio(id)
        } catch (failed: Exception) {
            withContext(NonCancellable) { if (events.findEvent(id)?.event?.source is EventSource.Local) events.deleteEvent(id) }
            throw failed
        }
        return id
    }

    suspend fun removeTestEvents() {
        val ids = events.allEvents().filter { (it.event.source as? EventSource.Local)?.isTestEvent == true }.map { it.event.id }
        events.applyEventChanges(EventChanges(added = emptyList(), changed = emptyList(), removedIds = ids))
    }

    suspend fun syncCalendar(calendar: SubscribedCalendar, entries: List<CalendarEntry>) {
        val stored = storedEventsOf(calendar)
        val hidden = hiddenUidsOf(calendar)
        val now = clock.now()
        val added = mutableListOf<EventWrite>()
        val changed = mutableListOf<CacheWrite>()
        for (entry in entries.distinctBy { it.uid }.filterNot { it.uid in hidden }) {
            val existing = stored[entry.uid]
            val event = ResolvedEvent(
                id = existing?.event?.id,
                source = EventSource.Calendar(calendar, entry.uid),
                format = EventFormat.OpenEvnt,
                raw = entry.event.toJson().toString(),
                data = entry.event,
                updatedAt = now,
            )
            when {
                existing == null -> added += addedWrite(event, now)
                existing.cache?.data != entry.event -> changed += CacheWrite(cacheOf(existing.event.id, event), timeRangesOf(existing.event.id, event), replacedAt = now)
            }
        }
        val uids = entries.mapTo(HashSet()) { it.uid }
        events.applyEventChanges(EventChanges(added, changed, stored.filterKeys { it !in uids }.values.map { it.event.id }))
    }

    @OptIn(ExperimentalUuidApi::class)
    private fun addedWrite(event: ResolvedEvent, createdAt: Instant): EventWrite {
        val id = Uuid.random().toString()
        return EventWrite(EventEntity(id = id, source = event.source, format = event.format, createdAt = createdAt), cacheOf(id, event), timeRangesOf(id, event))
    }

    internal suspend fun followedCopies(follow: SubscribedCalendar.Store): Map<String, ResolvedEvent> =
        storedEventsOf(follow).mapValues { it.value.toResolvedEvent() }

    suspend fun syncFollowedStore(follow: SubscribedCalendar.Store, followed: List<FollowedEvent>, unreadUids: Set<String>) {
        database.withWriteTransaction {
            placeUnderTheirAddresses(follow)
            val stored = storedEventsOf(follow)
            val hidden = hiddenUidsOf(follow)
            val now = clock.now()
            val added = mutableListOf<EventWrite>()
            val changed = mutableListOf<CacheWrite>()
            val removed = mutableListOf<String>()
            val taken = mutableListOf<EventIdentity>()
            for (entry in followed.distinctBy { it.uid }.filterNot { it.uid in hidden }) {
                val identity = EventIdentity.of(entry.event.source, entry.event.data?.id)
                val existing = stored[entry.uid]
                val heldElsewhere = taken.any { it.isSameEventAs(identity) } ||
                    findTwins(identity).any { (it.event.source as? EventSource.Calendar)?.calendar != follow }
                if (heldElsewhere) {
                    existing?.let { removed += it.event.id }
                    continue
                }
                taken += identity
                val event = entry.event.copy(id = existing?.event?.id, source = EventSource.Calendar(follow, entry.uid), updatedAt = now)
                val cache = existing?.cache
                when {
                    existing == null -> added += addedWrite(event, now)
                    cache?.data != event.data -> changed += CacheWrite(cacheOf(existing.event.id, event), timeRangesOf(existing.event.id, event), replacedAt = now)
                    cache != null && cache.fetchAttemptedAt != event.fetchAttemptedAt -> events.upsertCache(cache.withFetchStateOf(entry.event))
                }
            }
            val listed = followed.mapTo(HashSet()) { it.uid } + unreadUids
            removed += stored.filterKeys { it !in listed }.values.map { it.event.id }
            events.applyEventChanges(EventChanges(added, changed, removed))
        }
    }

    private suspend fun placeUnderTheirAddresses(follow: SubscribedCalendar.Store) {
        for (stored in storedEventsOf(follow).values) {
            val address = stored.event.source.documentUri
            if (stored.event.documentUri == address) continue
            place(stored.event.copy(documentUri = address), stored.cache, events.timeRangesOf(stored.event.id), stored.cache?.data?.id)
        }
    }

    suspend fun keepFollowedEventsAsOwn(calendar: SubscribedCalendar.Link) {
        database.withWriteTransaction {
            for (stored in storedEventsOf(calendar).values) {
                val uid = (stored.event.source as EventSource.Calendar).uid
                val source = ResolvedEvent.fromLink(uid)?.source?.takeIf { it is EventSource.Remote } ?: EventSource.Local()
                place(stored.event.copy(source = source, documentUri = source.documentUri), stored.cache, events.timeRangesOf(stored.event.id), stored.cache?.data?.id)
            }
            hiddenCalendarEvents.all().filter { (it.source as? EventSource.Calendar)?.calendar == calendar }.forEach { hiddenCalendarEvents.delete(it.source) }
        }
    }

    fun observeFollowedStores(): Flow<List<SubscribedCalendar.Store>> =
        followedStoreRows.observeAll().map { rows -> rows.map { SubscribedCalendar.Store(it.url) } }

    suspend fun followedStores(): List<SubscribedCalendar.Store> = followedStoreRows.all().map { SubscribedCalendar.Store(it.url) }

    suspend fun followStore(follow: SubscribedCalendar.Store) = followedStoreRows.add(FollowedStoreEntity(follow.url))

    suspend fun forgetCalendar(calendar: SubscribedCalendar): ForgottenCalendar {
        val stored = storedEventsOf(calendar).values
        val hidden = hiddenCalendarEvents.all().filter { (it.source as? EventSource.Calendar)?.calendar == calendar }
        val forgotten = ForgottenCalendar(
            calendar,
            stored.map { RemovedEvent(it, events.timeRangesOf(it.event.id), tags.tagLinksOf(it.event.id)) },
            hidden,
        )
        events.applyEventChanges(EventChanges(emptyList(), emptyList(), stored.map { it.event.id }))
        hidden.forEach { hiddenCalendarEvents.delete(it.source) }
        if (calendar is SubscribedCalendar.Store) followedStoreRows.delete(calendar.url)
        return forgotten
    }

    suspend fun restoreCalendar(forgotten: ForgottenCalendar) {
        (forgotten.calendar as? SubscribedCalendar.Store)?.let { followStore(it) }
        forgotten.hidden.forEach { hiddenCalendarEvents.upsert(it) }
        forgotten.events.forEach { reinsert(it) }
    }

    fun observeHiddenCalendarEvents(): Flow<List<HiddenCalendarEvent>> =
        hiddenCalendarEvents.observeAll().map { rows -> rows.mapNotNull { row -> (row.source as? EventSource.Calendar)?.let { HiddenCalendarEvent(it, row.title, row.startsAt) } } }

    suspend fun unhideCalendarEvent(source: EventSource.Calendar) = hiddenCalendarEvents.delete(source)

    private suspend fun hiddenUidsOf(calendar: SubscribedCalendar): Set<String> =
        hiddenCalendarEvents.allSources().mapNotNullTo(HashSet()) { source -> (source as? EventSource.Calendar)?.takeIf { it.calendar == calendar }?.uid }

    suspend fun countEventsOf(calendar: SubscribedCalendar): Int = storedEventsOf(calendar).size

    private suspend fun storedEventsOf(calendar: SubscribedCalendar): Map<String, StoredEvent> =
        events.allEvents()
            .mapNotNull { stored -> (stored.event.source as? EventSource.Calendar)?.takeIf { it.calendar == calendar }?.let { it.uid to stored } }
            .toMap()

    suspend fun saveEdited(id: String, data: OpenEvnt) {
        val folioSource = sourceChange.withLock {
            val stored = checkNotNull(events.findEvent(id)) { "No event with id $id" }
            when (val source = stored.event.source) {
                is EventSource.Local -> {
                    save(localEventOf(data).copy(id = id))
                    if (pendingUploads.find(id) != null) queueUpload(id, PendingUploadKind.Create)
                    null
                }
                is EventSource.Folio -> source
                else -> error("Only an event made on this device can be edited")
            }
        }
        if (folioSource != null) saveEditedOnFolio(id, folioSource, data)
    }

    private suspend fun saveEditedOnFolio(id: String, source: EventSource.Folio, data: OpenEvnt) {
        checkNotNull(storedEditTokenOf(source)) { "This event has no editing token here" }
        val json = data.toJson().toString()
        val unsent = database.withWriteTransaction<UnsentEdit?> {
            val isAlreadyQueued = pendingUploads.find(id) != null
            val eventBefore = checkNotNull(events.findEvent(id)) { "No event with id $id" }
            val timeRangesBefore = events.timeRangesOf(id)
            save(folioEventOf(id, source, json))
            queueUpload(id, PendingUploadKind.Replace)
            if (isAlreadyQueued) null else UnsentEdit(checkNotNull(pendingUploads.find(id)), eventBefore, timeRangesBefore)
        } ?: return
        try {
            uploading.withLock { pendingUploads.find(id)?.takeIf { it.queuedAt == unsent.upload.queuedAt }?.let { upload(it) } }
        } catch (failed: Exception) {
            if (failed !is CancellationException && failed.meansNoAnswer()) return recordProblem(unsent.upload, failed.message, isStuck = false)
            withContext(NonCancellable) { undo(unsent) }
            throw failed
        }
    }

    private suspend fun storeFolioAnswer(sent: PendingUploadEntity, answer: ResolvedEvent) = database.withWriteTransaction {
        if (pendingUploads.find(sent.eventId)?.queuedAt != sent.queuedAt) return@withWriteTransaction
        save(answer)
        pendingUploads.delete(sent.eventId)
    }

    private suspend fun recordProblem(sent: PendingUploadEntity, problem: String?, isStuck: Boolean) = database.withWriteTransaction {
        val current = pendingUploads.find(sent.eventId)?.takeIf { it.queuedAt == sent.queuedAt } ?: return@withWriteTransaction
        pendingUploads.save(current.copy(problem = problem, isStuck = isStuck))
    }

    private suspend fun undo(unsent: UnsentEdit) = database.withWriteTransaction {
        val id = unsent.upload.eventId
        if (pendingUploads.find(id)?.queuedAt != unsent.upload.queuedAt) return@withWriteTransaction
        events.updateFormat(id, unsent.eventBefore.event.format)
        unsent.eventBefore.cache?.let { events.saveCache(it, unsent.timeRangesBefore) }
        pendingUploads.delete(id)
    }

    private fun folioEventOf(id: String, source: EventSource.Folio, raw: String): ResolvedEvent =
        resolver.parse(ResolvedEvent(id, source, EventFormat.OpenEvnt, raw, updatedAt = clock.now()))

    suspend fun uploadToFolio(id: String): EventSource.Folio? = uploading.withLock {
        val stored = checkNotNull(events.findEvent(id)) { "No event with id $id" }
        (stored.event.source as? EventSource.Folio)?.let { return@withLock it }
        check(stored.event.source.canUploadToFolio) { "Only an event made on this device can be uploaded" }
        val raw = checkNotNull(stored.cache?.raw) { "This event has no data to upload" }
        try {
            createOnFolio(id, raw)
        } catch (failed: Exception) {
            if (failed is CancellationException || !failed.meansNoAnswer()) throw failed
            queueUpload(id, PendingUploadKind.Create, failed)
            null
        }
    }

    private suspend fun createOnFolio(id: String, raw: String): EventSource.Folio {
        val uploaded = folio.create(raw)
        withContext(NonCancellable) {
            sourceChange.withLock {
                database.withWriteTransaction {
                    events.updateSource(id, uploaded.source)
                    uploaded.editToken?.let { saveEditToken(uploaded.source, it) }
                    val current = events.findEvent(id)
                    if (current != null && current.cache?.raw != raw) pendingUploads.save(PendingUploadEntity(id, PendingUploadKind.Replace, clock.now()))
                    else pendingUploads.delete(id)
                }
            }
        }
        refresh(id)
        return uploaded.source
    }

    private suspend fun queueUpload(eventId: String, kind: PendingUploadKind, failed: Exception? = null) {
        val queuedKind = if (pendingUploads.find(eventId)?.kind == PendingUploadKind.Create) PendingUploadKind.Create else kind
        pendingUploads.save(PendingUploadEntity(eventId, queuedKind, clock.now(), failed?.message))
    }

    fun observePendingUpload(eventId: String): Flow<PendingUploadEntity?> = pendingUploads.observe(eventId)

    fun observePendingUploads(): Flow<List<PendingUploadEntity>> = pendingUploads.observeAll()

    fun observeUploadsToRetry(): Flow<Set<String>> = pendingUploads.observeEventIdsToRetry().map { it.toSet() }

    suspend fun hasUploadsToRetry(): Boolean = pendingUploads.all().any { !it.isStuck }

    suspend fun uploadPending() = uploading.withLock {
        for (pending in pendingUploads.all()) {
            if (pending.isStuck) continue
            try {
                upload(pending)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failed: Exception) {
                recordProblem(pending, failed.message ?: "No answer", isStuck = !failed.meansNoAnswer())
            }
        }
    }

    private suspend fun upload(pending: PendingUploadEntity) {
        val id = pending.eventId
        val stored = events.findEvent(id) ?: return pendingUploads.delete(id)
        val raw = checkNotNull(stored.cache?.raw) { "This event has no data to upload" }
        val source = stored.event.source
        when {
            source is EventSource.Folio -> {
                val editToken = checkNotNull(storedEditTokenOf(source)) { "This event has no editing token here" }
                storeFolioAnswer(pending, folioEventOf(id, source, folio.replace(source, editToken, raw)))
            }
            source.canUploadToFolio -> createOnFolio(id, raw)
            else -> pendingUploads.delete(id)
        }
    }

    suspend fun retryUpload(eventId: String) {
        val pending = pendingUploads.find(eventId) ?: return
        pendingUploads.save(pending.copy(isStuck = false))
        uploadPending()
    }

    suspend fun discardPendingUpload(eventId: String) {
        val pending = pendingUploads.find(eventId) ?: return
        pendingUploads.delete(eventId)
        if (pending.kind == PendingUploadKind.Replace) refresh(eventId)
    }

    suspend fun refresh(id: String): ResolvedEvent? {
        val stored = events.findEvent(id) ?: return null
        if (pendingUploads.find(id) != null) return stored.toResolvedEvent()
        val refreshed = resolver.refresh(stored.toResolvedEvent())
        return database.withWriteTransaction {
            val current = events.findEvent(id) ?: return@withWriteTransaction null
            val changedMeanwhile = current.event.source != stored.event.source || current.cache?.raw != stored.cache?.raw
            if (changedMeanwhile || pendingUploads.find(id) != null) return@withWriteTransaction current.toResolvedEvent()
            events.updateFormat(id, refreshed.format)
            events.saveCacheKeepingSeenVersion(cacheOf(id, refreshed), timeRangesOf(id, refreshed), replacedAt = clock.now())
            refreshed
        }
    }

    var onRemoteChange: suspend (ChangedEvent) -> Unit = {}
    private val refreshingDueEvents = Mutex()

    suspend fun refreshDueRemoteEvents(): List<ChangedEvent> = refreshingDueEvents.withLock {
        val now = clock.now()
        events.idsOfEventsWithADocumentUri().mapNotNull { id -> refreshIfDue(id, now)?.also { onRemoteChange(it) } }
    }

    private suspend fun refreshIfDue(id: String, now: Instant): ChangedEvent? {
        val stored = events.findEvent(id)?.takeIf { it.event.source is EventSource.Remote } ?: return null
        if (!stored.toResolvedEvent().isDueForRefresh(now)) return null
        val refreshed = refresh(id)?.takeIf { it.fetchError == null } ?: return null
        val before = stored.cache?.data ?: return null
        val after = refreshed.data ?: return null
        return after.differencesFrom(before).takeIf { it.isNotEmpty() }?.let { ChangedEvent(id, after, it) }
    }

    suspend fun markChangesSeen(id: String) = events.forgetSeenVersion(id)

    fun observeMarkers(): Flow<List<CalendarMarker>> = database.markers().observeAll().map { rows -> rows.map { it.toMarker() } }

    fun observePeriods(): Flow<List<CalendarPeriod>> = database.periods().observeAll().map { rows -> rows.map { it.toPeriod() } }

    suspend fun findMarker(id: String): CalendarMarker? = database.markers().find(id)?.toMarker()

    suspend fun findPeriod(id: String): CalendarPeriod? = database.periods().find(id)?.toPeriod()

    suspend fun saveMarker(marker: CalendarMarker) =
        database.markers().upsert(MarkerEntity(marker.id, marker.label, marker.at, marker.instant))

    suspend fun savePeriod(period: CalendarPeriod) =
        database.periods().upsert(PeriodEntity(period.id, period.label, period.start, period.end, period.startsAt, period.endsAt))

    suspend fun findMark(id: String): CalendarMark? = findMarker(id) ?: findPeriod(id)

    suspend fun saveMark(mark: CalendarMark) = when (mark) {
        is CalendarMarker -> saveMarker(mark)
        is CalendarPeriod -> savePeriod(mark)
    }

    suspend fun removeMark(mark: CalendarMark) {
        when (mark) {
            is CalendarMarker -> removeMarker(mark.id)
            is CalendarPeriod -> removePeriod(mark.id)
        }
    }

    suspend fun removeMarker(id: String): CalendarMarker? = findMarker(id)?.also { database.markers().delete(id) }

    suspend fun removePeriod(id: String): CalendarPeriod? = findPeriod(id)?.also { database.periods().delete(id) }

    fun observeUnseenDifferences(): Flow<Map<String, List<EventDifference>>> =
        events.observeSeenAndCurrentEvents().map { rows ->
            rows.mapNotNull { row -> row.differences().takeIf { it.isNotEmpty() }?.let { row.eventId to it } }.toMap()
        }

    fun observeUnseenDifferencesOf(id: String): Flow<List<EventDifference>> =
        events.observeSeenAndCurrentEvent(id).map { it?.differences().orEmpty() }

    private fun SeenAndCurrentEvent.differences(): List<EventDifference> = currentData?.differencesFrom(seenData).orEmpty()

    suspend fun remove(id: String): RemovedEvent? {
        val stored = events.findEvent(id) ?: return null
        val removed = RemovedEvent(stored, events.timeRangesOf(id), tags.tagLinksOf(id), pendingUploads.find(id))
        events.deleteEvent(id)
        (stored.event.source as? EventSource.Calendar)?.let { source ->
            hiddenCalendarEvents.upsert(HiddenCalendarEventEntity(source, stored.cache?.title, removed.timeRanges.minOfOrNull { it.startsAt }))
        }
        return removed
    }

    suspend fun restore(removed: RemovedEvent) {
        (removed.source as? EventSource.Calendar)?.let { hiddenCalendarEvents.delete(it) }
        reinsert(removed)
    }

    private suspend fun reinsert(removed: RemovedEvent) {
        val stored = removed.stored
        if (events.findEvent(stored.event.id) != null) return
        val tagIds = removed.tagLinks.map { it.tagId }.filter { tags.find(it) != null }
        place(stored.event, stored.cache, removed.timeRanges, stored.cache?.data?.id, tagIds)
        removed.pendingUpload?.takeIf { events.findEvent(it.eventId) != null }?.let { pendingUploads.save(it) }
    }

    suspend fun removeAll() = events.deleteAllEvents()

    suspend fun find(id: String): ResolvedEvent? = events.findEvent(id)?.toResolvedEvent()?.withStoredEditToken()

    suspend fun findStoredCopyId(event: ResolvedEvent): String? = when (event.source) {
        EventSource.Unknown -> null
        is EventSource.Local -> event.data?.let { events.findEventIdBySourceAndDocumentId(event.source, it.id) }
        is EventSource.Calendar -> events.findEventIdBySource(event.source)
        is EventSource.Remote -> findTwins(EventIdentity.of(event.source, event.data?.id)).minByOrNull { it.event.rank }?.event?.id
    }

    private suspend fun storedPreviewOf(event: ResolvedEvent): LinkPreview.AlreadyStored? {
        val id = findStoredCopyId(event) ?: return null
        saveEditTokenOf(event)
        return LinkPreview.AlreadyStored(id, find(id) ?: return null)
    }

    fun observe(id: String): Flow<ResolvedEvent?> =
        events.observeEvent(id).combine(credentials.observeAll()) { stored, all -> stored?.toResolvedEvent()?.withEditTokenFrom(all) }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeList(query: EventListQuery = EventListQuery()): Flow<List<ResolvedEvent>> =
        testEventsShownState.flatMapLatest { shown -> events.observeEvents(query.toRawQuery(includesTestEvents = shown)) }
            .map { rows -> rows.map { it.toResolvedEvent() } }

    fun observeIds(query: EventListQuery): Flow<List<String>> = observeList(query).map { events -> events.mapNotNull { it.id } }

    fun observeTags(): Flow<List<TagEntity>> = tags.observeAll()

    fun observeTagsOf(eventId: String): Flow<List<TagEntity>> = tags.observeTagsOf(eventId)

    fun observeTagsByEvent(): Flow<Map<String, List<TagEntity>>> =
        tags.observeTagsOfAllEvents().map { links -> links.groupBy({ it.eventId }, { it.tag }) }

    fun observeSourceTypes(): Flow<List<EventSourceType>> =
        events.observeSourceTypeNames().map { names -> EventSourceType.entries.filter { it.serialName in names } }

    fun observeTagsWithEventCounts(): Flow<List<TagWithEventCount>> = tags.observeAllWithEventCounts()

    @OptIn(ExperimentalUuidApi::class)
    suspend fun addTag(name: String, color: String? = null): String {
        val id = Uuid.random().toString()
        tags.upsert(TagEntity(id, name.trim(), color, updatedAt = clock.now()))
        return id
    }

    suspend fun renameTag(id: String, name: String) {
        val tag = tags.find(id) ?: return
        tags.upsert(tag.copy(name = name.trim(), updatedAt = clock.now()))
    }

    suspend fun recolorTag(id: String, color: String?) {
        val tag = tags.find(id) ?: return
        tags.upsert(tag.copy(color = color, updatedAt = clock.now()))
    }

    suspend fun deleteTag(id: String): RemovedTag? {
        val tag = tags.find(id) ?: return null
        val removed = RemovedTag(tag, tags.eventLinksOf(id), tags.parentLinksOf(id))
        tags.delete(id)
        return removed
    }

    suspend fun restoreTag(removed: RemovedTag) {
        if (tags.find(removed.tag.id) != null) return
        tags.upsert(removed.tag)
        removed.eventLinks.filter { events.findEvent(it.eventId) != null }.forEach { tags.tagEvent(it) }
        removed.parentLinks.filter { tags.find(it.parentId) != null && tags.find(it.childId) != null }.forEach { tags.addParent(it) }
    }

    suspend fun tagEvent(eventId: String, tagId: String) = tagEvents(listOf(eventId), tagId)

    suspend fun untagEvent(eventId: String, tagId: String) = untagEvents(listOf(eventId), tagId)

    suspend fun tagEvents(eventIds: Collection<String>, tagId: String) = eventIds.forEach { tags.tagEvent(EventTagEntity(it, tagId)) }

    suspend fun untagEvents(eventIds: Collection<String>, tagId: String) = eventIds.forEach { tags.untagEvent(EventTagEntity(it, tagId)) }

    suspend fun exportBackup(): Backup {
        val tagIdsByEvent = tags.observeTagsOfAllEvents().first().groupBy({ it.eventId }, { it.tag.id })
        val parentIdsByTag = tags.observeParents().first().groupBy({ it.childId }, { it.parentId })
        return Backup(
            exportedAt = clock.now(),
            events = events.allEvents().filter { it.event.source.isPortable() }.map { stored ->
                BackupEvent(
                    id = stored.event.id,
                    source = stored.event.source,
                    format = stored.event.format,
                    createdAt = stored.event.createdAt,
                    document = stored.cache?.raw?.let(::documentOf),
                    tags = tagIdsByEvent[stored.event.id].orEmpty(),
                )
            },
            tags = tags.observeAll().first().map { BackupTag(it.id, it.name, it.color, it.updatedAt, parentIdsByTag[it.id].orEmpty()) },
            markers = observeMarkers().first(),
            periods = observePeriods().first(),
            hiddenCalendarEvents = hiddenCalendarEvents.all().map { BackupHiddenCalendarEvent(it.source, it.title, it.startsAt) },
            followedStores = followedStores().map { it.url },
        )
    }

    suspend fun importBackup(backup: Backup) {
        backup.tags.forEach { tags.upsert(TagEntity(it.id, it.name, it.color, it.updatedAt)) }
        val tagIds = tags.observeAll().first().mapTo(HashSet()) { it.id }
        backup.tags.forEach { tag -> tag.parents.filter { it in tagIds }.forEach { tags.addParent(TagParentEntity(it, tag.id)) } }
        for (event in backup.events.filter { it.source.isPortable() }) {
            val resolved = resolver.parse(
                ResolvedEvent(
                    id = event.id,
                    source = event.source,
                    format = event.format,
                    raw = event.raw,
                    updatedAt = clock.now().takeIf { event.source !is EventSource.Remote },
                ),
            )
            val kept = event.tags.filter { it in tagIds }
            val existed = events.findEvent(event.id) != null
            val keptId = place(
                EventEntity(event.id, event.source, resolved.format, event.createdAt),
                cacheOf(event.id, resolved),
                timeRangesOf(event.id, resolved),
                documentId = resolved.data?.id,
                tagIds = kept,
            ).keptId
            if (existed && keptId == event.id) tags.tagLinksOf(keptId).filter { it.tagId !in kept }.forEach { tags.untagEvent(it) }
        }
        backup.markers.forEach { saveMarker(it) }
        backup.periods.forEach { savePeriod(it) }
        backup.hiddenCalendarEvents.forEach { hiddenCalendarEvents.upsert(HiddenCalendarEventEntity(it.source, it.title, it.startsAt)) }
        backup.followedStores.forEach { followStore(SubscribedCalendar.Store(it)) }
    }
}

private fun EventCacheEntity.withFetchStateOf(event: ResolvedEvent) = copy(
    fetchError = event.fetchError,
    parseError = event.parseError,
    revision = event.revision,
    fetchedAt = event.updatedAt,
    fetchAttemptedAt = event.fetchAttemptedAt,
    fetchNotBefore = event.fetchNotBefore,
)

private fun MarkerEntity.toMarker() = CalendarMarker(id, label, at)

private fun PeriodEntity.toPeriod() = CalendarPeriod(id, label, start, end)
