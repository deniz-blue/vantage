package blue.deniz.vantage.storage

import blue.deniz.vantage.core.EventSource
import kotlin.time.Instant

internal data class EventRank(val isFollowed: Boolean, val createdAt: Instant, val id: String) : Comparable<EventRank> {
    override fun compareTo(other: EventRank) = compareValuesBy(this, other, EventRank::isFollowed, EventRank::createdAt, EventRank::id)
}

internal val EventEntity.rank get() = EventRank(source is EventSource.Calendar, createdAt, id)
