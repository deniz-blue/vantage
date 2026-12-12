package blue.deniz.vantage.storage

import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import blue.deniz.vantage.core.EventIdentity
import blue.deniz.vantage.core.EventSource
import blue.deniz.vantage.core.documentUri
import kotlin.time.Instant

object AddEventDocumentUriAndFollowedStores : Migration(11, 12) {
    private class Row(val id: String, val source: EventSource, val rank: EventRank, val documentId: String?)

    override suspend fun migrate(connection: SQLiteConnection) {
        connection.execSQL("CREATE TABLE IF NOT EXISTS `followed_stores` (`url` TEXT NOT NULL, PRIMARY KEY(`url`))")
        connection.execSQL("ALTER TABLE events ADD COLUMN documentUri TEXT")
        val rows = readRows(connection)
        val survivorOf = survivorsOfDuplicates(rows)
        for ((loser, survivor) in survivorOf) connection.merge(loser, survivor)
        connection.prepare("UPDATE events SET documentUri = ? WHERE id = ?").closing { update ->
            for (row in rows.filter { it.id !in survivorOf }) {
                update.bindText(1, row.source.documentUri ?: continue)
                update.bindText(2, row.id)
                update.step()
                update.reset()
            }
        }
        connection.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_events_documentUri` ON `events` (`documentUri`)")
    }

    private suspend fun readRows(connection: SQLiteConnection) =
        connection.prepare("SELECT e.id, e.source, e.createdAt, json_extract(c.data, '$.id') FROM events e LEFT JOIN event_cache c ON c.eventId = e.id").closing { select ->
            buildList {
                while (select.step()) {
                    val id = select.getText(0)
                    val source = ColumnConverters.jsonToSource(select.getText(1))
                    val rank = EventRank(source is EventSource.Calendar, Instant.fromEpochMilliseconds(select.getLong(2)), id)
                    add(Row(id, source, rank, if (select.isNull(3)) null else select.getText(3)))
                }
            }
        }

    private fun survivorsOfDuplicates(rows: List<Row>): Map<String, String> {
        val survivorOf = LinkedHashMap<String, String>()
        val ownerOfUri = HashMap<String, String>()
        val ownerOfClaimedId = HashMap<String, String>()
        for (row in rows.sortedBy { it.rank }) {
            val identity = EventIdentity.of(row.source, row.documentId)
            val twin = identity.documentUri?.let(ownerOfUri::get) ?: identity.claimedId?.let(ownerOfClaimedId::get)
            if (twin != null) survivorOf[row.id] = twin
            val owner = twin ?: row.id
            identity.documentUri?.let { ownerOfUri.getOrPut(it) { owner } }
            identity.claimedId?.let { ownerOfClaimedId.getOrPut(it) { owner } }
        }
        return survivorOf
    }

    private suspend fun SQLiteConnection.merge(loser: String, survivor: String) {
        prepare("INSERT OR IGNORE INTO event_tags (eventId, tagId) SELECT ?, tagId FROM event_tags WHERE eventId = ?").closing { carry ->
            carry.bindText(1, survivor)
            carry.bindText(2, loser)
            carry.step()
        }
        for (table in listOf("event_tags", "event_cache", "event_time_ranges", "seen_event_versions", "pending_uploads")) {
            prepare("DELETE FROM $table WHERE eventId = ?").closing { delete ->
                delete.bindText(1, loser)
                delete.step()
            }
        }
        prepare("DELETE FROM events WHERE id = ?").closing { delete ->
            delete.bindText(1, loser)
            delete.step()
        }
    }
}
