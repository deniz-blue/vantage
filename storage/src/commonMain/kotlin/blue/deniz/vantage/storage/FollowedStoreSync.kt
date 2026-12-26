package blue.deniz.vantage.storage

import blue.deniz.vantage.core.EventSource
import blue.deniz.vantage.core.ResolvedEvent
import blue.deniz.vantage.core.SmallsyncAccess
import blue.deniz.vantage.core.SmallsyncClient
import blue.deniz.vantage.core.SubscribedCalendar
import blue.deniz.vantage.core.isDueForRefresh
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.time.Clock

private const val PARALLEL_FETCHES = 8

class FollowedStoreSync(private val store: EventStore, private val client: SmallsyncClient, private val clock: Clock = Clock.System) {
    suspend fun sync(follow: SubscribedCalendar.Store, onlyDueEvents: Boolean = false): Int {
        val pulled = client.pull(SmallsyncAccess(follow.url), since = 0, types = listOf(VantageRecordTypes.EVENT))
        val records = serverValuesAfter(pulled, emptyMap()).mapNotNull { (key, value) ->
            val record = value?.let { decodeRecord(EventRecord.serializer(), it) } ?: return@mapNotNull null
            (key.id to record).takeIf { record.source is EventSource.Remote || record.source is EventSource.Local }
        }
        val copies = store.followedCopies(follow)
        val fetches = Semaphore(PARALLEL_FETCHES)
        val read = coroutineScope {
            records.map { (id, record) -> async { fetches.withPermit { read(id, record, copies, onlyDueEvents) } } }.awaitAll()
        }
        store.syncFollowedStore(follow, read.mapNotNull { it.followed }, unreadUids = read.filter { it.followed == null }.mapTo(HashSet()) { it.uid })
        return read.count { it.failed }
    }

    private class Read(val uid: String, val followed: FollowedEvent?, val failed: Boolean)

    private suspend fun read(id: String, record: EventRecord, copies: Map<String, ResolvedEvent>, onlyDueEvents: Boolean): Read {
        val source = record.source
        val uid = (source as? EventSource.Remote)?.location ?: id
        val copy = copies[uid]?.takeIf { source is EventSource.Remote }?.copy(source = source)
        if (copy != null && onlyDueEvents && !copy.isDueForRefresh(clock.now())) return Read(uid, FollowedEvent(uid, copy), failed = false)
        val event = ResolvedEvent(source = source, format = record.format, raw = record.document?.let(::rawOf))
        val resolved = when {
            copy != null -> store.resolver.refresh(copy)
            source is EventSource.Remote -> store.resolver.resolve(event)
            else -> store.resolver.parse(event)
        }
        val followed = resolved.takeIf { it.data != null }?.let { FollowedEvent(uid, it) }
        return Read(uid, followed, failed = followed == null || resolved.fetchError != null)
    }
}
