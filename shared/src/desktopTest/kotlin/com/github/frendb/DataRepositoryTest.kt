package com.github.frendb

import com.github.frendb.backup.Backup
import com.github.frendb.db.AppDatabase
import com.github.frendb.model.Connection
import com.github.frendb.model.Entity
import com.github.frendb.model.EntityType
import com.github.frendb.model.User
import com.github.frendb.sync.SyncOperation
import com.github.frendb.sync.SyncTable
import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

/** Runs the repository against a real in-memory Room database. */
class DataRepositoryTest {

    private lateinit var database: AppDatabase
    private lateinit var settings: MapSettings
    private lateinit var clock: TestClock
    private lateinit var repository: DataRepository

    private val testUser = User(name = "test", id = Uuid.random())

    @BeforeTest
    fun setup() = runTest {
        database = inMemoryDatabase()
        settings = MapSettings()
        clock = TestClock()
        repository = newRepository()
        repository.ensureReady()
    }

    @AfterTest
    fun tearDown() {
        database.close()
    }

    private fun newRepository() = DataRepository(
        user = testUser,
        database = database,
        settings = settings,
        clock = clock,
    )

    private suspend fun entity(name: String, type: String = "Person"): Entity {
        val e = Entity(creatorId = testUser.id, name = name, type = type)
        database.entityDao().insert(e)
        return e
    }

    private suspend fun connection(a: Entity, b: Entity, via: Entity, details: String? = null): Connection {
        val c = Connection(creatorId = testUser.id, entityA = a.id, entityB = b.id, connectingEntity = via.id, details = details)
        database.connectionDao().insert(c)
        return c
    }

    private suspend fun outbox() = database.syncOutboxDao().getAll()

    // --- Current user ---

    @Test
    fun currentUserIdDefaultsToNullWhenNothingStored() {
        assertNull(repository.currentUserId.value)
    }

    @Test
    fun setCurrentUserIdUpdatesFlowAndPersists() {
        val id = Uuid.random()
        repository.setCurrentUserId(id)

        assertEquals(id, repository.currentUserId.value)
        assertEquals(id.toString(), settings.getStringOrNull("current_user_id"))
        // A new repository (next app start) reads it back.
        assertEquals(id, newRepository().currentUserId.value)
    }

    @Test
    fun setCurrentUserIdNullClearsTheStoredValue() {
        repository.setCurrentUserId(Uuid.random())
        repository.setCurrentUserId(null)
        assertNull(repository.currentUserId.value)
        assertNull(settings.getStringOrNull("current_user_id"))
    }

    // --- Queries ---

    @Test
    fun getPersonEntitiesFiltersOnlyPersons() = runTest {
        entity("Alice")
        entity("Riverside High", "School")

        val persons = repository.getPersonEntities().first()

        assertEquals(listOf("Alice"), persons.map { it.name })
    }

    @Test
    fun getEntityReturnsTheEntityOfTheLocalUser() = runTest {
        val alice = entity("Alice")
        assertEquals(alice, repository.getEntity(alice.id))
        assertNull(repository.getEntity(Uuid.random()))
    }

    // --- Setup & test data ---

    @Test
    fun ensureReadyRegistersTheUserAndDefaultTypesButNoSampleData() = runTest {
        assertNotNull(database.userDao().getById(testUser.id))
        assertEquals(DEFAULT_ENTITY_TYPES.map { it.name }.sorted(), database.entityTypeDao().getAll().map { it.name })
        assertEquals(0, database.entityDao().count())
        assertTrue(outbox().isEmpty(), "default rows exist everywhere and are not synced")
    }

    @Test
    fun ensureReadyIsIdempotent() = runTest {
        repository.ensureReady()
        repository.ensureReady()
        assertEquals(DEFAULT_ENTITY_TYPES.size, database.entityTypeDao().getAll().size)
    }

    @Test
    fun loadTestDataReplacesEverythingWithTheSampleDataset() = runTest {
        entity("Someone")
        repository.loadTestData()

        val names = database.entityDao().getAll().map { it.name }
        assertTrue("Alice" in names && "Chess Club" in names)
        assertTrue("Someone" !in names)
        assertTrue(database.connectionDao().getAll().isNotEmpty())
        assertEquals(listOf(SyncOperation.FULL_REPLACE), outbox().map { it.operation })
    }

    @Test
    fun deleteAllDataWipesButKeepsTheAppUsable() = runTest {
        val alice = entity("Alice")
        repository.setCurrentUserId(alice.id)
        repository.addEntityType("Club", null)

        repository.deleteAllData()

        assertEquals(0, database.entityDao().count())
        assertNotNull(database.userDao().getById(testUser.id))
        assertEquals(DEFAULT_ENTITY_TYPES.size, database.entityTypeDao().getAll().size)
        assertNull(repository.currentUserId.value)
        // Older pending changes are dropped in favour of one full replace.
        assertEquals(listOf(SyncOperation.FULL_REPLACE), outbox().map { it.operation })
    }

    // --- Entity types ---

    @Test
    fun addEntityTypeRejectsBlankAndDuplicateNames() = runTest {
        assertEquals(AddTypeResult.Blank, repository.addEntityType("  ", null))
        assertEquals(AddTypeResult.AlreadyExists, repository.addEntityType("person", null))
        assertEquals(AddTypeResult.Added, repository.addEntityType(" Hobby ", " "))

        val hobby = database.entityTypeDao().getByName("Hobby")
        assertEquals(EntityType("Hobby", null, updatedAt = clock.millis), hobby)
        assertEquals(listOf(SyncTable.ENTITY_TYPE to "Hobby"), outbox().map { it.tableName to it.rowKey })
    }

    @Test
    fun deleteEntityTypeRefusesTypesThatAreInUse() = runTest {
        repository.addEntityType("Club", null)
        repository.addEntityType("Hobby", null)
        entity("Chess", "Club")

        assertEquals(false, repository.deleteEntityType(EntityType("Club")))
        assertEquals(false, repository.deleteEntityType(EntityType("Person")))
        assertEquals(true, repository.deleteEntityType(EntityType("Hobby")))
        assertNotNull(database.entityTypeDao().getByName("Club"))
        assertNull(database.entityTypeDao().getByName("Hobby"))
        assertEquals(SyncOperation.DELETE, outbox().last().operation)
    }

    // --- Backup ---

    @Test
    fun exportAndImportRoundTripKeepsEntitiesAndValidConnections() = runTest {
        val foreignUser = Uuid.random()
        val a = Entity(creatorId = foreignUser, name = "A", type = "Person")
        val b = Entity(creatorId = foreignUser, name = "B", type = "Club")
        val ok = Connection(
            creatorId = foreignUser, entityA = a.id, entityB = b.id, connectingEntity = b.id,
            startDate = LocalDate(2020, 1, 2),
        )
        val dangling = Connection(
            creatorId = foreignUser, entityA = a.id, entityB = Uuid.random(), connectingEntity = b.id,
        )
        val text = Backup.encode(
            Backup(entityTypes = listOf(EntityType("Person")), entities = listOf(a, b), connections = listOf(ok, dangling))
        )
        entity("Will be replaced")

        val summary = repository.importBackup(text)

        assertEquals(2, summary.entities)
        assertEquals(1, summary.connections)
        // Rows are adopted by the local user; missing types are created.
        assertEquals(setOf("A", "B"), database.entityDao().getAll().map { it.name }.toSet())
        assertTrue(database.entityDao().getAll().all { it.creatorId == testUser.id })
        assertNotNull(database.entityTypeDao().getByName("Club"))
        val imported = database.connectionDao().getAll().single()
        assertEquals(ok.id, imported.id)
        assertEquals(LocalDate(2020, 1, 2), imported.startDate)
        assertEquals(listOf(SyncOperation.FULL_REPLACE), outbox().map { it.operation })

        // And the export contains what was imported.
        val exported = Backup.decode(repository.exportBackup())
        assertEquals(setOf(a.id, b.id), exported.entities.map { it.id }.toSet())
        assertEquals(listOf(ok.id), exported.connections.map { it.id })
    }

    @Test
    fun importBackupRejectsFilesThatAreNotBackups() = runTest {
        assertFailsWith<IllegalArgumentException> { repository.importBackup("{\"hello\": 1}") }
    }

    @Test
    fun importBackupLeavesDataAloneWhenTheFileIsInvalid() = runTest {
        entity("Alice")
        runCatching { repository.importBackup("not json") }
        assertEquals(1, database.entityDao().count())
    }

    @Test
    fun oldBackupsWithoutUpdatedAtStillImport() = runTest {
        val id = Uuid.random()
        val text = """
            {"format": "frendb-backup", "version": 1,
             "entity_types": [{"name": "Person", "description": "A person"}],
             "entities": [{"id": "$id", "creator_id": "${Uuid.random()}", "name": "Old", "type": "Person"}],
             "connections": []}
        """.trimIndent()

        assertEquals(1, repository.importBackup(text).entities)
        assertEquals("Old", repository.getEntity(id)?.name)
    }

    // --- Adding entities ---

    @Test
    fun addEntityWithRelationsInsertsEntityAndDatedConnections() = runTest {
        val other = entity("Bob")
        val via = entity("Uni", "School")
        val start = LocalDate(2015, 3, 1)
        val end = LocalDate(2018, 6, 15)

        repository.addEntityWithRelations(
            "New", "Person", null,
            listOf(RelationDraft(otherEntityId = other.id, connectingEntityId = via.id, details = "friend", startDate = start, endDate = end)),
        )

        val created = database.entityDao().getByName("New").single()
        assertEquals(clock.millis, created.updatedAt)
        val c = database.connectionDao().getAll().single()
        assertEquals(testUser.id, c.creatorId)
        assertEquals(created.id, c.entityA)
        assertEquals(other.id, c.entityB)
        assertEquals(via.id, c.connectingEntity)
        assertEquals(start, c.startDate)
        assertEquals(end, c.endDate)
        assertEquals("friend", c.details)
        assertEquals(
            listOf(SyncTable.ENTITY to created.id.toString(), SyncTable.CONNECTION to c.id.toString()),
            outbox().map { it.tableName to it.rowKey },
        )
    }

    @Test
    fun addEntityWithRelationsSkipsRelationsThatAlreadyExist() = runTest {
        val bob = entity("Bob")
        val carol = entity("Carol")
        val school = entity("School", "School")
        val park = entity("Park", "Place")
        repository.addEntityWithRelations("Alice", "Person", null, emptyList())
        val alice = database.entityDao().getByName("Alice").single()
        connection(alice, bob, school)

        repository.updateEntityWithRelations(
            alice, "Alice", "Person", null,
            relationsToAdd = listOf(
                RelationDraft(otherEntityId = bob.id, connectingEntityId = school.id, details = null), // duplicate
                RelationDraft(otherEntityId = carol.id, connectingEntityId = park.id, details = null), // new
            ),
            connectionsToUpdate = emptyList(),
            connectionsToRemove = emptyList(),
        )

        assertEquals(2, database.connectionDao().getAll().size)
    }

    // --- Updating entities ---

    @Test
    fun updateEntityWithRelationsUpdatesEntityRemovesAndAddsConnections() = runTest {
        val old = entity("Old")
        val bob = entity("Bob")
        val school = entity("School", "School")
        val toRemove = connection(old, bob, school)
        clock.advance()

        repository.updateEntityWithRelations(
            old, "New", "School", "d",
            relationsToAdd = listOf(RelationDraft(otherEntityId = bob.id, connectingEntityId = bob.id, details = null)),
            connectionsToUpdate = emptyList(),
            connectionsToRemove = listOf(toRemove),
        )

        val updated = repository.getEntity(old.id)!!
        assertEquals("New", updated.name)
        assertEquals("School", updated.type)
        assertEquals(clock.millis, updated.updatedAt)
        val remaining = database.connectionDao().getAll().single()
        assertTrue(remaining.id != toRemove.id)
        assertEquals(
            listOf(SyncOperation.UPSERT, SyncOperation.DELETE, SyncOperation.UPSERT),
            outbox().map { it.operation },
        )
    }

    @Test
    fun updateEntityWithRelationsUpdatesAConnectionInPlace() = runTest {
        val entity = entity("Old")
        val originalOther = entity("Original")
        val newOther = entity("NewOther")
        val oldVia = entity("OldVia", "Place")
        val newVia = entity("NewVia", "Place")
        val conn = Connection(
            creatorId = testUser.id,
            entityA = entity.id,
            entityB = originalOther.id,
            connectingEntity = oldVia.id,
            startDate = LocalDate(2010, 1, 1),
            endDate = LocalDate(2011, 1, 1),
        )
        database.connectionDao().insert(conn)
        val draft = RelationDraft(
            otherEntityId = newOther.id,
            connectingEntityId = newVia.id,
            details = "updated",
            startDate = LocalDate(2015, 5, 5),
            endDate = null,
        )

        repository.updateEntityWithRelations(
            entity, "Old", "Person", null, emptyList(), listOf(ConnectionUpdate(conn, draft)), emptyList()
        )

        val updated = database.connectionDao().getAll().single()
        assertEquals(conn.id, updated.id, "the same connection must be edited, not recreated")
        assertEquals(entity.id, updated.entityA)
        assertEquals(newOther.id, updated.entityB)
        assertEquals(newVia.id, updated.connectingEntity)
        assertEquals(LocalDate(2015, 5, 5), updated.startDate)
        assertNull(updated.endDate)
        assertEquals("updated", updated.details)
    }

    @Test
    fun aPersonTurnedIntoSomethingElseIsNoLongerTheCurrentUser() = runTest {
        val alice = entity("Alice")
        repository.setCurrentUserId(alice.id)

        repository.updateEntityWithRelations(alice, "Alice", "Place", null, emptyList(), emptyList(), emptyList())

        assertNull(repository.currentUserId.value)
    }

    // --- Sync timestamps ---

    @Test
    fun changesAreStampedAfterTheVersionTheyReplaceEvenWithASlowClock() = runTest {
        // A version from a device whose clock is ahead (e.g. pulled from the server).
        val future = clock.millis + 60_000
        val alice = Entity(creatorId = testUser.id, name = "Alice", type = "Person", updatedAt = future)
        database.entityDao().insert(alice)

        repository.updateEntityWithRelations(alice, "Alice B.", "Person", null, emptyList(), emptyList(), emptyList())
        val edited = repository.getEntity(alice.id)!!
        assertEquals(future + 1, edited.updatedAt)

        repository.deleteEntityWithRelations(edited)
        assertEquals(future + 2, outbox().last().createdAt, "the delete is stamped after the edit")

        repository.restoreEntityWithRelations(edited, emptyList())
        assertTrue(repository.getEntity(alice.id)!!.updatedAt > future + 2, "an undo wins over the delete")
    }

    @Test
    fun replacingAllDataIsStampedAfterEveryStoredRow() = runTest {
        val future = clock.millis + 60_000
        database.entityDao().insert(Entity(creatorId = testUser.id, name = "Alice", type = "Person", updatedAt = future))

        repository.deleteAllData()

        assertEquals(future + 1, outbox().single().createdAt)
    }

    // --- Deletion and undo ---

    @Test
    fun deleteEntityWithRelationsReturnsTheCascadedConnections() = runTest {
        val alice = entity("Alice")
        val bob = entity("Bob")
        val school = entity("School", "School")
        val aConn = connection(alice, bob, school)
        val bConn = connection(bob, school, alice)
        val unrelated = connection(bob, school, school)

        val removed = repository.deleteEntityWithRelations(alice)

        assertEquals(setOf(aConn.id, bConn.id), removed.map { it.id }.toSet())
        assertNull(repository.getEntity(alice.id))
        assertEquals(listOf(unrelated.id), database.connectionDao().getAll().map { it.id })
        val deletes = outbox().filter { it.operation == SyncOperation.DELETE }
        assertEquals(
            setOf(alice.id.toString(), aConn.id.toString(), bConn.id.toString()),
            deletes.map { it.rowKey }.toSet(),
        )
    }

    @Test
    fun restoreEntityWithRelationsRestoresEntityAndIntactConnections() = runTest {
        val alice = entity("Alice")
        val bob = entity("Bob")
        val school = entity("School", "School")
        val conn = connection(alice, bob, school)
        val removed = repository.deleteEntityWithRelations(alice)

        repository.restoreEntityWithRelations(alice, removed)

        assertEquals("Alice", repository.getEntity(alice.id)?.name)
        assertEquals(listOf(conn.id), database.connectionDao().getAll().map { it.id })
    }

    @Test
    fun restoreEntityWithRelationsSkipsConnectionsWhoseEndpointsAreGone() = runTest {
        val alice = entity("Alice")
        val bob = entity("Bob")
        val school = entity("School", "School")
        connection(alice, bob, school)
        val removed = repository.deleteEntityWithRelations(alice)
        repository.deleteEntityWithRelations(bob)

        repository.restoreEntityWithRelations(alice, removed)

        assertNotNull(repository.getEntity(alice.id))
        assertTrue(database.connectionDao().getAll().isEmpty())
    }

    @Test
    fun restoreRecreatesAMissingEntityType() = runTest {
        repository.addEntityType("Club", null)
        val chess = entity("Chess", "Club")
        repository.deleteEntityWithRelations(chess)
        repository.deleteEntityType(EntityType("Club"))

        repository.restoreEntityWithRelations(chess, emptyList())

        assertNotNull(database.entityTypeDao().getByName("Club"))
        assertNotNull(repository.getEntity(chess.id))
    }
}
