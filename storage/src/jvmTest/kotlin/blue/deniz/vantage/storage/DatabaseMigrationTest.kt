package blue.deniz.vantage.storage

import androidx.room3.Room
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import blue.deniz.vantage.core.EventFormat
import blue.deniz.vantage.core.EventSource
import blue.deniz.vantage.core.Revision
import directory.evnt.Occurrence
import directory.evnt.OpenEvnt
import directory.evnt.PartialDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

class DatabaseMigrationTest {
    private fun createVersion(version: Int, path: String) {
        val schema = Json.parseToJsonElement(File("schemas/blue.deniz.vantage.storage.VantageDatabase/$version.json").readText()).jsonObject["database"]!!.jsonObject
        val connection = BundledSQLiteDriver().open(path)
        for (entity in schema["entities"]!!.jsonArray.map { it.jsonObject }) {
            val table = entity["tableName"]!!.jsonPrimitive.content
            connection.execSQL(entity["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
            entity["indices"]?.jsonArray?.forEach { index ->
                connection.execSQL(index.jsonObject["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
            }
        }
        schema["setupQueries"]!!.jsonArray.forEach { connection.execSQL(it.jsonPrimitive.content) }
        connection.execSQL("PRAGMA user_version = $version")
        connection.close()
    }

    private fun createFirstVersion(path: String) {
        createVersion(1, path)
        BundledSQLiteDriver().open(path).apply {
            execSQL("INSERT INTO tags (id, name, color, updatedAt) VALUES ('t1', 'Anime', NULL, 0)")
            close()
        }
    }

    private fun day(day: Int) = PartialDate.Day(LocalDate(2026, 11, day), "Europe/Vilnius")

    private fun String.quoted() = "'" + replace("'", "''") + "'"

    @Test
    fun movingToVersionFiveDropsCancelledDatesFromTheTimeIndex() = runTest {
        val file = File.createTempFile("vantage-v4", ".db").apply { delete() }
        val cancelled = Occurrence(start = day(4), status = Occurrence.Status.Cancelled)
        val held = Occurrence(start = day(11))
        val event = OpenEvnt(id = "urn:uuid:test", name = mapOf("en" to "Weekly"), occurrences = listOf(cancelled, held))
        try {
            createVersion(4, file.path)
            BundledSQLiteDriver().open(file.path).apply {
                execSQL("INSERT INTO events (id, source, format, addedAt) VALUES ('e1', ${ColumnConverters.sourceToJson(EventSource.Local()).quoted()}, ${ColumnConverters.formatToName(EventFormat.OpenEvnt).quoted()}, 0)")
                execSQL("INSERT INTO event_cache (eventId, data, revision) VALUES ('e1', ${ColumnConverters.eventToJson(event).quoted()}, ${ColumnConverters.revisionToJson(Revision()).quoted()})")
                for (occurrence in listOf(cancelled, held)) {
                    val start = occurrence.start!!
                    execSQL("INSERT INTO event_time_ranges (eventId, startsAt, endsAt) VALUES ('e1', ${start.startInstant.toEpochMilliseconds()}, ${start.endInstant.toEpochMilliseconds()})")
                }
                close()
            }
            val database = Room.databaseBuilder<VantageDatabase>(file.path)
                .addMigrations(MoveFolioEditTokensToCredentials, AddEventDocumentUriAndFollowedStores)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
            val starts = database.events().timeRangesOf("e1").map { it.startsAt }
            assertEquals(listOf(Instant.parse("2026-11-10T22:00:00Z")), starts)
            database.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun movingToVersionSixKeepsWhenEachEventWasCreated() = runTest {
        val file = File.createTempFile("vantage-v5", ".db").apply { delete() }
        try {
            createVersion(5, file.path)
            BundledSQLiteDriver().open(file.path).apply {
                execSQL("INSERT INTO events (id, source, format, addedAt) VALUES ('e1', ${ColumnConverters.sourceToJson(EventSource.Local()).quoted()}, ${ColumnConverters.formatToName(EventFormat.OpenEvnt).quoted()}, 1794475263250)")
                close()
            }
            val database = Room.databaseBuilder<VantageDatabase>(file.path)
                .addMigrations(MoveFolioEditTokensToCredentials, AddEventDocumentUriAndFollowedStores)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
            assertEquals(Instant.fromEpochMilliseconds(1794475263250), database.events().findEvent("e1")?.event?.createdAt)
            database.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun movingToVersionSevenTakesFolioEditTokensOutOfTheSource() = runTest {
        val file = File.createTempFile("vantage-v6", ".db").apply { delete() }
        try {
            createVersion(6, file.path)
            BundledSQLiteDriver().open(file.path).apply {
                execSQL("""INSERT INTO events (id, source, format, createdAt) VALUES ('e1', '{"type":"folio","id":"f1","editToken":"t0k"}', ${ColumnConverters.formatToName(EventFormat.OpenEvnt).quoted()}, 0)""")
                execSQL("INSERT INTO credentials (id, url, username, password, updatedAt) VALUES ('c1', 'https://dav.example/', 'a', 'x', 0)")
                close()
            }
            val database = Room.databaseBuilder<VantageDatabase>(file.path)
                .addMigrations(MoveFolioEditTokensToCredentials, AddEventDocumentUriAndFollowedStores)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
            val folio = EventSource.Folio("f1")
            assertEquals("e1", database.events().findEventIdBySource(folio))
            assertEquals(CredentialSecret.Token("t0k"), database.credentials().findByUrl(folio.location)?.secret)
            assertEquals(CredentialSecret.Login("a", "x"), database.credentials().findByUrl("https://dav.example/")?.secret)
            database.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun movingToVersionTenSortsAMonthAtItsEnd() = runTest {
        val file = File.createTempFile("vantage-v9", ".db").apply { delete() }
        val month = PartialDate.Month(2027, 1, "UTC")
        val event = OpenEvnt(id = "urn:uuid:test", name = mapOf("en" to "January"), occurrences = listOf(Occurrence(start = month)))
        try {
            createVersion(9, file.path)
            BundledSQLiteDriver().open(file.path).apply {
                execSQL("INSERT INTO events (id, source, format, createdAt) VALUES ('e1', ${ColumnConverters.sourceToJson(EventSource.Local()).quoted()}, ${ColumnConverters.formatToName(EventFormat.OpenEvnt).quoted()}, 0)")
                execSQL("INSERT INTO event_cache (eventId, data, revision) VALUES ('e1', ${ColumnConverters.eventToJson(event).quoted()}, ${ColumnConverters.revisionToJson(Revision()).quoted()})")
                execSQL("INSERT INTO event_time_ranges (eventId, startsAt, endsAt) VALUES ('e1', ${month.startInstant.toEpochMilliseconds()}, ${month.endInstant.toEpochMilliseconds()})")
                close()
            }
            val database = Room.databaseBuilder<VantageDatabase>(file.path)
                .addMigrations(MoveFolioEditTokensToCredentials, AddEventDocumentUriAndFollowedStores)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
            assertEquals(listOf(Instant.parse("2027-02-01T00:00:00Z")), database.events().timeRangesOf("e1").map { it.sortsAt })
            database.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun opensADatabaseFromTheFirstVersion() = runTest {
        val file = File.createTempFile("vantage-v1", ".db").apply { delete() }
        try {
            createFirstVersion(file.path)
            val database = Room.databaseBuilder<VantageDatabase>(file.path)
                .addMigrations(MoveFolioEditTokensToCredentials, AddEventDocumentUriAndFollowedStores)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .build()
            assertEquals(listOf("Anime"), database.tags().observeAll().first().map { it.name })
            assertEquals(emptyList(), database.events().observeSeenAndCurrentEvents().first())
            database.close()
        } finally {
            file.delete()
        }
    }

    private fun documentWithId(id: String, name: String) =
        OpenEvnt(id = id, name = mapOf("en" to name), occurrences = listOf(Occurrence(start = day(10))))

    private fun SQLiteConnection.insertEvent(id: String, source: EventSource, createdAt: Long, document: OpenEvnt, vararg tags: String) {
        execSQL("INSERT INTO events (id, source, format, createdAt) VALUES (${id.quoted()}, ${ColumnConverters.sourceToJson(source).quoted()}, ${ColumnConverters.formatToName(EventFormat.OpenEvnt).quoted()}, $createdAt)")
        execSQL("INSERT INTO event_cache (eventId, data, revision) VALUES (${id.quoted()}, ${ColumnConverters.eventToJson(document).quoted()}, ${ColumnConverters.revisionToJson(Revision()).quoted()})")
        for (tag in tags) execSQL("INSERT OR IGNORE INTO tags (id, name, color, updatedAt) VALUES (${tag.quoted()}, ${tag.quoted()}, NULL, 0)")
        for (tag in tags) execSQL("INSERT INTO event_tags (eventId, tagId) VALUES (${id.quoted()}, ${tag.quoted()})")
    }

    private fun migratedFrom(path: String): VantageDatabase = Room.databaseBuilder<VantageDatabase>(path)
        .addMigrations(MoveFolioEditTokensToCredentials, AddEventDocumentUriAndFollowedStores)
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO)
        .build()

    @Test
    fun movingToVersionTwelveMergesTwoEventsFromTheSameUrl() = runTest {
        val file = File.createTempFile("vantage-v11", ".db").apply { delete() }
        val url = "https://example.com/picnic.evnt.json"
        val document = documentWithId(url, "Picnic")
        try {
            createVersion(11, file.path)
            BundledSQLiteDriver().open(file.path).apply {
                insertEvent("newer", EventSource.Http(url), 2000, document, "Outdoors")
                insertEvent("older", EventSource.Http(url), 1000, document, "Friends")
                insertEvent("other", EventSource.Http("https://example.com/other.evnt.json"), 3000, documentWithId("https://example.com/other.evnt.json", "Other"), "Friends")
                close()
            }
            val database = migratedFrom(file.path)
            assertEquals(setOf("older", "other"), database.events().allEvents().map { it.event.id }.toSet())
            assertEquals(setOf("Friends", "Outdoors"), database.tags().observeTagsOf("older").first().map { it.name }.toSet())
            assertEquals(url, database.events().findEvent("older")?.event?.documentUri)
            assertNull(database.events().findEvent("newer"))
            database.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun movingToVersionTwelveMergesEventsThatClaimTheSameIdOnTheirOwnSite() = runTest {
        val file = File.createTempFile("vantage-v11", ".db").apply { delete() }
        val id = "https://example.com/events/1"
        val document = documentWithId(id, "Picnic")
        try {
            createVersion(11, file.path)
            BundledSQLiteDriver().open(file.path).apply {
                insertEvent("feed", EventSource.Http("https://example.com/events/1?from=feed"), 1000, document, "Outdoors")
                insertEvent("direct", EventSource.Http("https://example.com/events/1.evnt.json"), 2000, document, "Friends")
                insertEvent("mirror", EventSource.Http("https://mirror.example/events/1.evnt.json"), 3000, document, "Mirrored")
                close()
            }
            val database = migratedFrom(file.path)
            assertEquals(setOf("feed", "mirror"), database.events().allEvents().map { it.event.id }.toSet())
            assertEquals(setOf("Friends", "Outdoors"), database.tags().observeTagsOf("feed").first().map { it.name }.toSet())
            assertEquals(setOf("Mirrored"), database.tags().observeTagsOf("mirror").first().map { it.name }.toSet())
            database.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun movingToVersionThirteenKeepsEventsAndStartsStoringVenueMaps() = runTest {
        val file = File.createTempFile("vantage-v12", ".db").apply { delete() }
        val url = "https://example.com/picnic.evnt.json"
        val followed = "https://example.com/calendars/friends/"
        val mapUrl = "https://example.com/venue.geojson"
        try {
            createVersion(12, file.path)
            BundledSQLiteDriver().open(file.path).apply {
                insertEvent("web", EventSource.Http(url), 1000, documentWithId(url, "Picnic"), "Friends")
                insertEvent("own", EventSource.Local(), 2000, documentWithId("urn:uuid:own", "Dinner"))
                execSQL("UPDATE events SET documentUri = ${url.quoted()} WHERE id = 'web'")
                execSQL("INSERT INTO followed_stores (url) VALUES (${followed.quoted()})")
                close()
            }
            val database = migratedFrom(file.path)
            assertEquals(
                mapOf("web" to "Picnic", "own" to "Dinner"),
                database.events().allEvents().associate { it.event.id to it.cache?.data?.name?.get("en") },
            )
            assertEquals(url, database.events().findEvent("web")?.event?.documentUri)
            assertEquals(listOf("Friends"), database.tags().observeTagsOf("web").first().map { it.name })
            assertEquals(listOf(followed), database.followedStores().all().map { it.url })
            val download = VenueMapDownloadEntity("web", mapUrl, "{}", Instant.fromEpochMilliseconds(3000))
            database.venueMapDownloads().upsert(download)
            assertEquals(download, database.venueMapDownloads().findNewestFrom(mapUrl))
            database.close()
        } finally {
            file.delete()
        }
    }

    @Test
    fun movingToVersionFourteenKeepsTheStoreConnection() = runTest {
        val file = File.createTempFile("vantage-v13", ".db").apply { delete() }
        try {
            createVersion(13, file.path)
            BundledSQLiteDriver().open(file.path).apply {
                execSQL("INSERT INTO sync_store (url, token, storeUuid, lastSeq, lastSyncedAt) VALUES ('https://sync.test/deniz/', 't0k', 'u1', 7, NULL)")
                close()
            }
            val database = migratedFrom(file.path)
            assertEquals(SyncStoreEntity("https://sync.test/deniz/", "t0k", "u1", storeRestoredAt = null, lastSeq = 7, lastSyncedAt = null), database.sync().store())
            database.close()
        } finally {
            file.delete()
        }
    }

    private fun SQLiteConnection.rows(sql: String): List<Map<String, String?>> {
        val statement = prepare(sql)
        try {
            return buildList {
                while (statement.step()) {
                    add((0 until statement.getColumnCount()).associate { statement.getColumnName(it) to if (statement.isNull(it)) null else statement.getText(it) })
                }
            }
        } finally {
            statement.close()
        }
    }

    private fun rowsOfEveryTable(path: String): Map<String, List<Map<String, String?>>> {
        val connection = BundledSQLiteDriver().open(path)
        try {
            assertEquals(listOf("ok"), connection.rows("PRAGMA integrity_check").map { it.values.single() })
            assertEquals(emptyList(), connection.rows("PRAGMA foreign_key_check"))
            return connection.rows("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' AND name != 'room_master_table'")
                .map { it.getValue("name")!! }
                .associateWith { table -> connection.rows("SELECT * FROM `$table`").sortedBy { it.toString() } }
        } finally {
            connection.close()
        }
    }

    private val picnicUrl = "https://example.com/picnic.evnt.json"
    private val shared = EventSource.Folio("f1")
    private val mapUrl = "https://example.com/venue.geojson"
    private val storeUrl = "https://sync.test/deniz/"

    private fun fillEveryTable(path: String) {
        BundledSQLiteDriver().open(path).apply {
            insertEvent("web", EventSource.Http(picnicUrl), 1000, documentWithId(picnicUrl, "Picnic"), "Friends")
            insertEvent("own", EventSource.Local(), 2000, documentWithId("urn:uuid:own", "Dinner"), "Outdoors")
            insertEvent("shared", shared, 3000, documentWithId(shared.location, "Party"), "Friends", "Outdoors")
            execSQL("UPDATE events SET documentUri = ${picnicUrl.quoted()} WHERE id = 'web'")
            execSQL("UPDATE events SET documentUri = ${shared.location.quoted()} WHERE id = 'shared'")
            execSQL("INSERT INTO event_time_ranges (eventId, startsAt, endsAt, sortsAt) VALUES ('own', 100, 200, 100)")
            execSQL("INSERT INTO tag_parents (parentId, childId) VALUES ('Friends', 'Outdoors')")
            execSQL("INSERT INTO credentials (id, url, secret, updatedAt) VALUES ('c1', 'https://dav.example/', ${ColumnConverters.secretToJson(CredentialSecret.Login("a", "x")).quoted()}, 1)")
            execSQL("INSERT INTO credentials (id, url, secret, updatedAt) VALUES ('c2', ${shared.location.quoted()}, ${ColumnConverters.secretToJson(CredentialSecret.Token("edit-f1")).quoted()}, 2)")
            execSQL("INSERT INTO seen_event_versions (eventId, data, replacedAt) VALUES ('web', ${ColumnConverters.eventToJson(documentWithId(picnicUrl, "Old picnic")).quoted()}, 500)")
            execSQL("INSERT INTO markers (id, label, at, atInstant) VALUES ('m1', 'Exam', ${day(12).toString().quoted()}, 1200)")
            execSQL("INSERT INTO periods (id, label, start, `end`, startsAt, endsAt) VALUES ('p1', 'Session', ${day(13).toString().quoted()}, ${day(20).toString().quoted()}, 1300, 2000)")
            execSQL("INSERT INTO hidden_calendar_events (source, title, startsAt) VALUES (${ColumnConverters.sourceToJson(EventSource.Http("https://example.com/hidden.evnt.json")).quoted()}, 'Lecture', 1500)")
            execSQL("INSERT INTO followed_stores (url) VALUES ('https://example.com/calendars/friends/')")
            execSQL("INSERT INTO sync_store (url, token, storeUuid, lastSeq, lastSyncedAt) VALUES (${storeUrl.quoted()}, 't0k', 'u1', 7, 900)")
            execSQL("""INSERT INTO synced_records (type, id, value, isAppliedHere) VALUES ('marker', 'm1', '{"label":"Exam"}', 1)""")
            execSQL("INSERT INTO pending_uploads (eventId, kind, queuedAt, problem, isStuck) VALUES ('own', 'Create', 4000, NULL, 0)")
            execSQL("INSERT INTO pending_uploads (eventId, kind, queuedAt, problem, isStuck) VALUES ('shared', 'Replace', 5000, 'Folio 403', 1)")
            execSQL("INSERT INTO venue_map_downloads (eventId, url, geoJson, downloadedAt) VALUES ('own', ${mapUrl.quoted()}, '{}', 3000)")
            close()
        }
    }

    private suspend fun assertReadable(database: VantageDatabase) {
        assertEquals(
            mapOf("web" to "Picnic", "own" to "Dinner", "shared" to "Party"),
            database.events().allEvents().associate { it.event.id to it.cache?.data?.name?.get("en") },
        )
        assertEquals(shared, database.events().findEvent("shared")?.event?.source)
        assertEquals(listOf(Instant.fromEpochMilliseconds(100)), database.events().timeRangesOf("own").map { it.startsAt })
        assertEquals(listOf("Old picnic"), database.events().observeSeenAndCurrentEvents().first().map { it.seenData.name["en"] })
        assertEquals(listOf("Friends", "Outdoors"), database.tags().observeTagsOf("shared").first().map { it.name })
        assertEquals(listOf(TagParentEntity("Friends", "Outdoors")), database.tags().allParentLinks())
        assertEquals(
            setOf(CredentialSecret.Login("a", "x"), CredentialSecret.Token("edit-f1")),
            database.credentials().all().map { it.secret }.toSet(),
        )
        assertEquals(listOf(day(12)), database.markers().all().map { it.at })
        assertEquals(listOf(day(13) to day(20)), database.periods().all().map { it.start to it.end })
        assertEquals(listOf("Lecture"), database.hiddenCalendarEvents().all().map { it.title })
        assertEquals(1, database.followedStores().all().size)
        assertEquals(1, database.sync().allRecords().size)
        assertEquals(
            listOf("own" to PendingUploadKind.Create, "shared" to PendingUploadKind.Replace),
            database.pendingUploads().all().map { it.eventId to it.kind },
        )
        assertEquals("{}", database.venueMapDownloads().findNewestFrom(mapUrl)?.geoJson)
    }

    private fun checkFilledDatabaseSurvives(version: Int, afterFilling: SQLiteConnection.() -> Unit = {}, expectedSyncStore: SyncStoreEntity) = runTest {
        val file = File.createTempFile("vantage-v$version", ".db").apply { delete() }
        try {
            createVersion(version, file.path)
            fillEveryTable(file.path)
            BundledSQLiteDriver().open(file.path).apply {
                afterFilling()
                close()
            }
            val before = rowsOfEveryTable(file.path)
            assertEquals(16, before.size)
            assertEquals(emptySet(), before.filterValues { it.isEmpty() }.keys)

            val database = migratedFrom(file.path)
            assertReadable(database)
            assertEquals(expectedSyncStore, database.sync().store())
            database.close()

            val after = rowsOfEveryTable(file.path)
            assertEquals(before.keys, after.keys)
            for ((table, rows) in before) {
                val columns = rows.first().keys
                assertEquals(rows, after.getValue(table).map { row -> row.filterKeys { it in columns } }, table)
                assertEquals(emptyList(), after.getValue(table).flatMap { row -> row.filterKeys { it !in columns }.values.filterNotNull() }, table)
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun aFilledVersionThirteenDatabaseKeepsEveryRow() = checkFilledDatabaseSurvives(
        13,
        expectedSyncStore = SyncStoreEntity(storeUrl, "t0k", "u1", storeRestoredAt = null, lastSeq = 7, lastSyncedAt = Instant.fromEpochMilliseconds(900)),
    )

    @Test
    fun aFilledVersionFourteenDatabaseKeepsEveryRow() = checkFilledDatabaseSurvives(
        14,
        afterFilling = { execSQL("UPDATE sync_store SET storeRestoredAt = 800") },
        expectedSyncStore = SyncStoreEntity(storeUrl, "t0k", "u1", storeRestoredAt = 800, lastSeq = 7, lastSyncedAt = Instant.fromEpochMilliseconds(900)),
    )
}
