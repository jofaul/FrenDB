package com.github.frendb.server

import com.github.frendb.server.testing.TestDatabase
import com.github.frendb.server.testing.TestPostgres
import com.github.frendb.sync.protocol.ConnectionRow
import com.github.frendb.sync.protocol.DeletionDto
import com.github.frendb.sync.protocol.EntityRow
import com.github.frendb.sync.protocol.EntityTypeRow
import com.github.frendb.sync.protocol.PullResponse
import com.github.frendb.sync.protocol.PushRequest
import com.github.frendb.sync.protocol.PushResponse
import com.github.frendb.sync.protocol.RowSet
import com.github.frendb.sync.protocol.SyncTables
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

class TestClock(var millis: Long = 1_000_000L) : Clock {
    override fun now(): Instant = Instant.fromEpochMilliseconds(millis)
}

class SyncStoreTest {
    private lateinit var database: TestDatabase
    private lateinit var store: SyncStore
    private lateinit var account: Account
    private val clock = TestClock()
    private val creator = Uuid.random()

    @BeforeTest
    fun setup() {
        database = TestPostgres.newDatabase()
        store = SyncStore(database.db, clock)
        account = AccountStore(database.db).create("alice").first
    }

    @AfterTest
    fun tearDown() = database.close()

    // --- Helpers ---

    private fun entity(name: String, at: Long, id: Uuid = Uuid.random(), type: String = "Person") =
        EntityRow(id = id, creatorId = creator, name = name, type = type, updatedAt = at)

    private fun connection(a: EntityRow, b: EntityRow, via: EntityRow, at: Long, id: Uuid = Uuid.random()) =
        ConnectionRow(
            id = id, creatorId = creator, entityA = a.id, entityB = b.id, connectingEntity = via.id,
            startDate = LocalDate(2020, 1, 1), updatedAt = at,
        )

    private fun push(
        entities: List<EntityRow> = emptyList(),
        connections: List<ConnectionRow> = emptyList(),
        types: List<EntityTypeRow> = emptyList(),
        deletions: List<DeletionDto> = emptyList(),
        to: Account = account,
    ): PushResponse = runBlocking {
        store.push(to, PushRequest("test", RowSet(types, entities, connections), deletions))
    }

    private fun pull(cursor: String? = null, from: Account = account): PullResponse =
        runBlocking { store.pull(from, cursor) }

    private fun deleted(table: String, key: Any, at: Long) = DeletionDto(table, key.toString(), at)

    // --- Basics ---

    @Test
    fun pushedRowsArePulledOnceWithACursor() {
        val alice = entity("Alice", 100)
        val bob = entity("Bob", 100)
        val school = entity("School", 100, type = "School")
        val knows = connection(alice, bob, school, 100)

        val response = push(listOf(alice, bob, school), listOf(knows), listOf(EntityTypeRow("Club", "A club", 100)))

        assertEquals(PushResponse(accepted = true, applied = 5, rejected = 0), response)
        val first = pull()
        assertEquals(setOf(alice, bob, school), first.upserts.entities.toSet())
        assertEquals(listOf(knows), first.upserts.connections)
        assertEquals(listOf(EntityTypeRow("Club", "A club", 100)), first.upserts.entityTypes)
        assertTrue(first.deletions.isEmpty())
        assertTrue(pull(first.cursor).upserts.isEmpty(), "nothing new since the cursor")
    }

    @Test
    fun accountsAreIsolated() {
        val bobAccount = AccountStore(database.db).create("bob").first
        push(listOf(entity("Alice's friend", 100)))

        assertTrue(pull(from = bobAccount).upserts.isEmpty())
        assertEquals(1, pull().upserts.entities.size)
    }

    @Test
    fun anUnknownOrFutureCursorMeansEverything() {
        push(listOf(entity("Alice", 100)))
        assertEquals(1, pull("999").upserts.entities.size)
        assertEquals(1, pull("not-a-number").upserts.entities.size)
    }

    // --- Last write wins ---

    @Test
    fun aNewerEditWinsAndAnOlderOneLoses() {
        val alice = entity("Alice", 100)
        push(listOf(alice))
        val cursor = pull().cursor

        // A device with an older version pushes: it loses, and the winner is re-sent.
        val stale = push(listOf(alice.copy(name = "Stale", updatedAt = 90)))
        assertEquals(1, stale.rejected)
        assertEquals(listOf(alice), pull(cursor).upserts.entities)

        val newer = push(listOf(alice.copy(name = "Alice B.", updatedAt = 110)))
        assertEquals(1, newer.applied)
        assertEquals("Alice B.", pull().upserts.entities.single().name)
    }

    @Test
    fun onATieTheStoredVersionWins() {
        val alice = entity("Alice", 100)
        push(listOf(alice))

        val tie = push(listOf(alice.copy(name = "Other device")))

        assertEquals(1, tie.rejected)
        assertEquals("Alice", pull().upserts.entities.single().name)
    }

    @Test
    fun anIdenticalReplayChangesNothing() {
        val alice = entity("Alice", 100)
        push(listOf(alice))
        val cursor = pull().cursor

        val replay = push(listOf(alice))

        assertEquals(PushResponse(accepted = true, applied = 0, rejected = 0), replay)
        assertTrue(pull(cursor).upserts.isEmpty())
    }

    @Test
    fun timestampsFromTheFutureAreClampedToServerTime() {
        val alice = entity("Alice", clock.millis + 24 * 3600 * 1000L)
        push(listOf(alice))

        assertEquals(clock.millis, pull().upserts.entities.single().updatedAt)
    }

    // --- Deletes ---

    @Test
    fun aDeleteAfterTheLastEditWins() {
        val alice = entity("Alice", 100)
        push(listOf(alice))
        val cursor = pull().cursor

        push(deletions = listOf(deleted(SyncTables.ENTITY, alice.id, 120)))

        val changes = pull(cursor)
        assertEquals(listOf(DeletionDto(SyncTables.ENTITY, alice.id.toString(), 120)), changes.deletions)
        assertTrue(pull().upserts.entities.isEmpty())
    }

    @Test
    fun aDeleteBeatsAnEditWithTheSameTimestamp() {
        val alice = entity("Alice", 100)
        push(listOf(alice))
        push(deletions = listOf(deleted(SyncTables.ENTITY, alice.id, 100)))

        assertTrue(pull().upserts.entities.isEmpty())
    }

    @Test
    fun anEditAfterADeleteBringsTheRowBack() {
        val alice = entity("Alice", 100)
        push(listOf(alice))
        push(deletions = listOf(deleted(SyncTables.ENTITY, alice.id, 120)))

        // Another device edited Alice later, without knowing about the delete.
        push(listOf(alice.copy(details = "edited offline", updatedAt = 130)))

        assertEquals("edited offline", pull().upserts.entities.single().details)
    }

    @Test
    fun aDeleteOlderThanTheLastEditLosesAndTheRowIsResent() {
        val alice = entity("Alice", 100)
        push(listOf(alice.copy(updatedAt = 150)))
        val cursor = pull().cursor

        val response = push(deletions = listOf(deleted(SyncTables.ENTITY, alice.id, 120)))

        assertEquals(1, response.rejected)
        assertEquals(listOf(alice.copy(updatedAt = 150)), pull(cursor).upserts.entities)
    }

    @Test
    fun deletesOfUnknownRowsAreIgnored() {
        val response = push(deletions = listOf(deleted(SyncTables.ENTITY, Uuid.random(), 100)))
        assertEquals(PushResponse(accepted = true, applied = 0, rejected = 0), response)
    }

    @Test
    fun aBrokenDeletionIsAProtocolError() {
        assertFailsWith<ProtocolException> { push(deletions = listOf(DeletionDto("nope", "x", 1))) }
        assertFailsWith<ProtocolException> { push(deletions = listOf(DeletionDto(SyncTables.ENTITY, "x", 1))) }
    }

    // --- Integrity ---

    @Test
    fun deletingAnEntityDeletesItsConnections() {
        val alice = entity("Alice", 100)
        val bob = entity("Bob", 100)
        val school = entity("School", 100, type = "School")
        val knows = connection(alice, bob, school, 100)
        push(listOf(alice, bob, school), listOf(knows))
        val cursor = pull().cursor

        push(deletions = listOf(deleted(SyncTables.ENTITY, school.id, 200)))

        val changes = pull(cursor)
        assertEquals(
            setOf(
                DeletionDto(SyncTables.ENTITY, school.id.toString(), 200),
                DeletionDto(SyncTables.CONNECTION, knows.id.toString(), 200),
            ),
            changes.deletions.toSet(),
        )
    }

    @Test
    fun aConnectionAddedToAnEntityDeletedElsewhereIsDeleted() {
        val alice = entity("Alice", 100)
        val bob = entity("Bob", 100)
        push(listOf(alice, bob))
        // Phone deletes Bob ...
        push(deletions = listOf(deleted(SyncTables.ENTITY, bob.id, 200)))
        val cursor = pull().cursor

        // ... while the laptop, offline, added "Alice knows Bob via Bob".
        val knows = connection(alice, bob, bob, 150)
        push(connections = listOf(knows))

        val changes = pull(cursor)
        assertTrue(changes.upserts.connections.isEmpty())
        assertEquals(listOf(DeletionDto(SyncTables.CONNECTION, knows.id.toString(), 200)), changes.deletions)
    }

    @Test
    fun aConnectionToAnUnknownEntityIsDeleted() {
        val alice = entity("Alice", 100)
        push(listOf(alice))
        val ghost = entity("Never pushed", 100)

        val knows = connection(alice, ghost, alice, 100)
        push(connections = listOf(knows))

        assertEquals(listOf(DeletionDto(SyncTables.CONNECTION, knows.id.toString(), 100)), pull().deletions)
    }

    @Test
    fun aTypeInUseCannotBeDeleted() {
        val club = EntityTypeRow("Club", "A club", 100)
        push(listOf(entity("Chess club", 100, type = "Club")), types = listOf(club))
        val cursor = pull().cursor

        // Deleted on a device that had no Club entries yet.
        push(deletions = listOf(deleted(SyncTables.ENTITY_TYPE, "Club", 200)))

        val changes = pull(cursor)
        assertEquals(listOf(club.copy(updatedAt = 201)), changes.upserts.entityTypes)
        assertTrue(changes.deletions.isEmpty())
    }

    @Test
    fun anUnusedTypeCanBeDeleted() {
        push(types = listOf(EntityTypeRow("Club", null, 100)))
        push(deletions = listOf(deleted(SyncTables.ENTITY_TYPE, "Club", 200)))

        assertTrue(pull().upserts.entityTypes.isEmpty())
        assertEquals(listOf(DeletionDto(SyncTables.ENTITY_TYPE, "Club", 200)), pull().deletions)
    }

    // --- Full replace ---

    @Test
    fun aSnapshotReplacesEverythingNotChangedAfterIt() {
        val alice = entity("Alice", 100)
        val bob = entity("Bob", 100)
        val newerElsewhere = entity("Added later on another device", 300)
        push(listOf(alice, bob, newerElsewhere), types = listOf(EntityTypeRow("Club", null, 100)))

        val imported = entity("Imported", 200)
        val response = runBlocking {
            store.push(account, PushRequest("test", snapshot = RowSet(entities = listOf(imported)), snapshotAt = 200))
        }

        assertTrue(response.accepted)
        val all = pull()
        assertEquals(setOf("Imported", "Added later on another device"), all.upserts.entities.map { it.name }.toSet())
        assertTrue(all.upserts.entityTypes.isEmpty())
        assertTrue(DeletionDto(SyncTables.ENTITY, alice.id.toString(), 200) in all.deletions)
    }

    @Test
    fun replayingASnapshotKeepsChangesMadeAfterIt() {
        val request = PushRequest("test", snapshot = RowSet(entities = listOf(entity("Imported", 200))), snapshotAt = 200)
        runBlocking { store.push(account, request) }
        push(listOf(entity("Added after the import", 250)))

        // The first response got lost; the device sends the same push again.
        runBlocking { store.push(account, request) }

        assertEquals(setOf("Imported", "Added after the import"), pull().upserts.entities.map { it.name }.toSet())
    }

    // --- Cursor consistency ---

    @Test
    fun concurrentPushesAreNeverMissedByPulls() = runBlocking {
        val pushed = (1..40).map { entity("Person $it", 100L + it) }
        val seen = mutableSetOf<Uuid>()
        var cursor: String? = null

        coroutineScope {
            val pushes = pushed.chunked(2).map { rows ->
                async(Dispatchers.IO) { store.push(account, PushRequest("test", RowSet(entities = rows))) }
            }
            // A device pulling the whole time while others push.
            launch(Dispatchers.IO) {
                while (pushes.any { it.isActive }) {
                    val response = store.pull(account, cursor)
                    seen += response.upserts.entities.map { it.id }
                    cursor = response.cursor
                }
            }
            pushes.awaitAll()
        }
        seen += store.pull(account, cursor).upserts.entities.map { it.id }

        assertEquals(pushed.map { it.id }.toSet(), seen)
    }
}
