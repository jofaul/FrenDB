package com.github.frendb

import android.content.SharedPreferences
import com.github.frendb.db.AppDatabase
import com.github.frendb.db.ConnectionDao
import com.github.frendb.db.DebugDao
import com.github.frendb.db.EntityDao
import com.github.frendb.db.EntityTypeDao
import com.github.frendb.db.UserDao
import com.github.frendb.model.Connection
import com.github.frendb.model.Entity
import com.github.frendb.model.User
import com.github.frendb.backup.Backup
import com.github.frendb.model.EntityType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import kotlin.uuid.Uuid

class DataRepositoryTest {

    private lateinit var prefs: SharedPreferences
    private lateinit var prefsEditor: SharedPreferences.Editor
    private lateinit var database: AppDatabase
    private lateinit var entityDao: EntityDao
    private lateinit var connectionDao: ConnectionDao
    private lateinit var entityTypeDao: EntityTypeDao
    private lateinit var userDao: UserDao
    private lateinit var debugDao: DebugDao
    private lateinit var repository: DataRepository

    private val testUser = User(name = "test", id = Uuid.random())

    @Before
    fun setup() {
        prefs = mockk(relaxed = true)
        prefsEditor = mockk(relaxed = true)
        every { prefs.edit() } returns prefsEditor
        every { prefsEditor.putString(any(), any()) } returns prefsEditor
        every { prefsEditor.putInt(any(), any()) } returns prefsEditor
        every { prefs.getString(any(), null) } returns null
        every { prefs.getInt(any(), any()) } returns 0

        entityDao = mockk(relaxed = true)
        connectionDao = mockk(relaxed = true)
        entityTypeDao = mockk(relaxed = true)
        userDao = mockk(relaxed = true)
        debugDao = mockk(relaxed = true)

        // Relaxed mocks hand out child mocks instead of null; be explicit.
        coEvery { entityDao.getById(any(), any()) } returns null
        coEvery { entityDao.getByName(any()) } returns emptyList()
        coEvery { entityDao.count() } returns 0
        coEvery { connectionDao.findDuplicate(any(), any(), any()) } returns null
        coEvery { connectionDao.getAllReferencingEntity(any()) } returns emptyList()
        coEvery { entityTypeDao.getByName(any()) } returns null
        coEvery { userDao.getById(any()) } returns null

        database = mockk(relaxed = true)
        every { database.entityDao() } returns entityDao
        every { database.connectionDao() } returns connectionDao
        every { database.entityTypeDao() } returns entityTypeDao
        every { database.userDao() } returns userDao
        every { database.debugDao() } returns debugDao

        repository = DataRepository(
            user = testUser,
            database = database,
            prefs = prefs,
            runTransaction = { block -> block() },
        )
    }

    // --- Current user ---

    @Test
    fun `currentUserId defaults to null when no pref stored`() = runTest {
        assertNull(repository.currentUserId.value)
    }

    @Test
    fun `setCurrentUserId updates flow and persists to prefs`() = runTest {
        val id = Uuid.random()
        repository.setCurrentUserId(id)

        assertEquals(id, repository.currentUserId.value)
        verify { prefsEditor.putString("current_user_id", id.toString()) }
        verify { prefsEditor.apply() }
    }

    @Test
    fun `setCurrentUserId null clears pref`() = runTest {
        repository.setCurrentUserId(null)
        assertNull(repository.currentUserId.value)
        verify { prefsEditor.putString("current_user_id", null) }
    }

    // --- Query flows ---

    @Test
    fun `getPersonEntities filters only Person type`() = runTest {
        val alice = Entity(creatorId = testUser.id, name = "Alice", type = "Person")
        val school = Entity(creatorId = testUser.id, name = "School", type = "School")
        every { entityDao.getAllAsFlow() } returns flowOf(listOf(alice, school))

        val result = repository.getPersonEntities()
        val list = mutableListOf<List<Entity>>()
        result.collect { list.add(it) }

        assertEquals(1, list.last().size)
        assertEquals("Alice", list.last()[0].name)
    }

    @Test
    fun `getEntity delegates to dao with user id`() = runTest {
        val id = Uuid.random()
        val entity = Entity(creatorId = testUser.id, name = "X", type = "Person")
        coEvery { entityDao.getById(id, testUser.id) } returns entity

        val result = repository.getEntity(id)

        assertEquals(entity, result)
    }

    // --- Setup & test data ---

    @Test
    fun `ensureReady registers the user and default types but no sample data`() = runTest {
        repository.ensureReady()

        coVerify { userDao.insert(testUser) }
        coVerify(exactly = DEFAULT_ENTITY_TYPES.size) { entityTypeDao.insert(any()) }
        coVerify(exactly = 0) { entityDao.insert(any()) }
        coVerify(exactly = 0) { connectionDao.insert(any()) }
    }

    @Test
    fun `ensureReady skips rows that already exist`() = runTest {
        coEvery { userDao.getById(testUser.id) } returns testUser
        coEvery { entityTypeDao.getByName(any()) } answers { EntityType(firstArg()) }

        repository.ensureReady()

        coVerify(exactly = 0) { userDao.insert(any()) }
        coVerify(exactly = 0) { entityTypeDao.insert(any()) }
    }

    @Test
    fun `loadTestData wipes and inserts the sample dataset`() = runTest {
        repository.loadTestData()

        coVerify { debugDao.deleteAllConnections() }
        coVerify { debugDao.deleteAllEntities() }
        coVerify(atLeast = 1) { entityDao.insert(any()) }
        coVerify(atLeast = 1) { connectionDao.insert(any()) }
        coVerify(atLeast = 1) { entityTypeDao.insert(any()) }
    }

    @Test
    fun `deleteAllData wipes but keeps the app usable`() = runTest {
        repository.setCurrentUserId(Uuid.random())

        repository.deleteAllData()

        coVerify { debugDao.deleteAllEntities() }
        coVerify { debugDao.deleteAllEntityTypes() }
        coVerify(exactly = 0) { debugDao.deleteAllUsers() }
        coVerify(exactly = DEFAULT_ENTITY_TYPES.size) { entityTypeDao.insert(any()) }
        coVerify(exactly = 0) { entityDao.insert(any()) }
        assertNull(repository.currentUserId.value)
    }

    // --- Entity types ---

    @Test
    fun `addEntityType rejects blank and duplicate names`() = runTest {
        coEvery { entityTypeDao.getAll() } returns listOf(EntityType("Club"))

        assertEquals(AddTypeResult.Blank, repository.addEntityType("  ", null))
        assertEquals(AddTypeResult.AlreadyExists, repository.addEntityType("club", null))
        assertEquals(AddTypeResult.Added, repository.addEntityType(" Hobby ", null))
        coVerify(exactly = 1) { entityTypeDao.insert(EntityType("Hobby", null)) }
    }

    @Test
    fun `deleteEntityType refuses types that are in use`() = runTest {
        coEvery { entityTypeDao.usageCount("Club") } returns 2
        coEvery { entityTypeDao.usageCount("Hobby") } returns 0

        assertEquals(false, repository.deleteEntityType(EntityType("Club")))
        assertEquals(true, repository.deleteEntityType(EntityType("Hobby")))
        coVerify(exactly = 1) { entityTypeDao.delete(any()) }
    }

    // --- Backup ---

    @Test
    fun `export and import round trip keeps entities and valid connections`() = runTest {
        val foreignUser = Uuid.random()
        val a = Entity(creatorId = foreignUser, name = "A", type = "Person")
        val b = Entity(creatorId = foreignUser, name = "B", type = "Club")
        val ok = Connection(
            creatorId = foreignUser, entityA = a.id, entityB = b.id, connectingEntity = b.id,
            startDate = LocalDate.of(2020, 1, 2),
        )
        val dangling = Connection(
            creatorId = foreignUser, entityA = a.id, entityB = Uuid.random(), connectingEntity = b.id,
        )
        coEvery { entityTypeDao.getAll() } returns listOf(EntityType("Person"))
        coEvery { entityDao.getAll() } returns listOf(a, b)
        coEvery { connectionDao.getAll() } returns listOf(ok, dangling)

        val text = repository.exportBackup()
        val summary = repository.importBackup(text)

        assertEquals(2, summary.entities)
        assertEquals(1, summary.connections)
        coVerify { debugDao.deleteAllEntities() }
        // Rows are adopted by the local user; missing types are created.
        coVerify { entityDao.insert(a.copy(creatorId = testUser.id)) }
        coVerify { entityTypeDao.insert(EntityType("Club")) }
        coVerify { connectionDao.insert(ok.copy(creatorId = testUser.id)) }
    }

    @Test(expected = IllegalArgumentException::class)
    fun `importBackup rejects files that are not backups`() = runTest {
        repository.importBackup("{\"hello\": 1}")
    }

    @Test
    fun `importBackup leaves data alone when the file is invalid`() = runTest {
        runCatching { repository.importBackup("not json") }
        coVerify(exactly = 0) { debugDao.deleteAllEntities() }
    }

    @Test
    fun `backup format is versioned`() {
        val text = Backup.encode(Backup())
        assertTrue(text.contains("frendb-backup"))
    }

    // --- Adding entities ---

    @Test
    fun `addEntityWithRelations inserts entity and dated connections`() = runTest {
        val otherId = Uuid.random()
        val viaId = Uuid.random()
        val start = LocalDate.of(2015, 3, 1)
        val end = LocalDate.of(2018, 6, 15)
        val relations = listOf(
            RelationDraft(otherEntityId = otherId, connectingEntityId = viaId, details = "friend", startDate = start, endDate = end),
        )

        repository.addEntityWithRelations("New", "Person", null, relations)

        val entitySlot = slot<Entity>()
        val connectionSlot = slot<Connection>()
        coVerify { entityDao.insert(capture(entitySlot)) }
        coVerify { connectionDao.insert(capture(connectionSlot)) }
        assertEquals("New", entitySlot.captured.name)
        assertEquals(testUser.id, connectionSlot.captured.creatorId)
        assertEquals(entitySlot.captured.id, connectionSlot.captured.entityA)
        assertEquals(otherId, connectionSlot.captured.entityB)
        assertEquals(viaId, connectionSlot.captured.connectingEntity)
        assertEquals(start, connectionSlot.captured.startDate)
        assertEquals(end, connectionSlot.captured.endDate)
        assertEquals("friend", connectionSlot.captured.details)
    }

    @Test
    fun `addEntityWithRelations skips relations that already exist`() = runTest {
        val viaId = Uuid.random()
        val otherViaId = Uuid.random()
        val existing = Connection(
            creatorId = testUser.id,
            id = Uuid.random(),
            entityA = Uuid.random(),
            entityB = Uuid.random(),
            connectingEntity = viaId,
        )
        coEvery { connectionDao.findDuplicate(any(), any(), viaId) } returns existing

        val relations = listOf(
            RelationDraft(otherEntityId = Uuid.random(), connectingEntityId = viaId, details = null), // duplicate
            RelationDraft(otherEntityId = Uuid.random(), connectingEntityId = otherViaId, details = null), // new
        )
        repository.addEntityWithRelations("New", "Person", null, relations)

        coVerify(exactly = 1) { connectionDao.insert(any()) }
    }

    // --- Updating entities ---

    @Test
    fun `updateEntityWithRelations updates entity, removes and adds connections`() = runTest {
        val entity = Entity(creatorId = testUser.id, name = "Old", type = "Person")
        val toRemove = Connection(
            creatorId = testUser.id, entityA = entity.id,
            entityB = Uuid.random(), connectingEntity = Uuid.random()
        )
        val toAdd = RelationDraft(
            otherEntityId = Uuid.random(), connectingEntityId = Uuid.random(), details = null
        )

        repository.updateEntityWithRelations(
            entity, "New", "School", "d", listOf(toAdd), emptyList(), listOf(toRemove)
        )

        coVerify { entityDao.update(match { it.name == "New" && it.type == "School" }) }
        coVerify(exactly = 1) { connectionDao.delete(toRemove) }
        coVerify(exactly = 1) { connectionDao.insert(any()) }
    }

    @Test
    fun `updateEntityWithRelations updates a connection in place preserving id and dates`() = runTest {
        val entity = Entity(creatorId = testUser.id, name = "Old", type = "Person")
        val connId = Uuid.random()
        val originalOtherId = Uuid.random()
        val newViaId = Uuid.random()
        val newOtherId = Uuid.random()
        val conn = Connection(
            creatorId = testUser.id,
            id = connId,
            entityA = entity.id,
            entityB = originalOtherId,
            connectingEntity = Uuid.random(),
            startDate = LocalDate.of(2010, 1, 1),
            endDate = LocalDate.of(2011, 1, 1),
        )
        val draft = RelationDraft(
            otherEntityId = newOtherId,
            connectingEntityId = newViaId,
            details = "updated",
            startDate = LocalDate.of(2015, 5, 5),
            endDate = null,
        )

        repository.updateEntityWithRelations(
            entity, "Old", "Person", null, emptyList(), listOf(ConnectionUpdate(conn, draft)), emptyList()
        )

        val connectionSlot = slot<Connection>()
        coVerify(exactly = 1) { connectionDao.update(capture(connectionSlot)) }
        val updated = connectionSlot.captured
        assertEquals("the same connection must be edited, not recreated", connId, updated.id)
        assertEquals(entity.id, updated.entityA)
        assertEquals(newOtherId, updated.entityB)
        assertEquals(newViaId, updated.connectingEntity)
        assertEquals(LocalDate.of(2015, 5, 5), updated.startDate)
        assertNull(updated.endDate)
        assertEquals("updated", updated.details)
    }

    // --- Deletion and undo ---

    @Test
    fun `deleteEntityWithRelations captures referencing connections and deletes`() = runTest {
        val entity = Entity(creatorId = testUser.id, name = "A", type = "Person")
        val aConn = Connection(creatorId = testUser.id, entityA = entity.id, entityB = Uuid.random(), connectingEntity = Uuid.random())
        val bConn = Connection(creatorId = testUser.id, entityA = Uuid.random(), entityB = entity.id, connectingEntity = entity.id)
        coEvery { connectionDao.getAllReferencingEntity(entity.id) } returns listOf(aConn, bConn)

        val removed = repository.deleteEntityWithRelations(entity)

        assertEquals(listOf(aConn, bConn), removed)
        coVerify { entityDao.delete(entity) }
    }

    @Test
    fun `restoreEntityWithRelations restores entity and intact connections`() = runTest {
        val entity = Entity(creatorId = testUser.id, name = "A", type = "Person")
        val other = Entity(creatorId = testUser.id, name = "B", type = "Person")
        val via = Entity(creatorId = testUser.id, name = "V", type = "Place")
        val conn = Connection(creatorId = testUser.id, entityA = entity.id, entityB = other.id, connectingEntity = via.id)
        coEvery { entityDao.getById(entity.id, testUser.id) } returns entity
        coEvery { entityDao.getById(other.id, testUser.id) } returns other
        coEvery { entityDao.getById(via.id, testUser.id) } returns via

        repository.restoreEntityWithRelations(entity, listOf(conn))

        coVerify { entityDao.insert(entity) }
        coVerify(exactly = 1) { connectionDao.insert(conn) }
    }

    @Test
    fun `restoreEntityWithRelations skips connections whose endpoints are gone`() = runTest {
        val entity = Entity(creatorId = testUser.id, name = "A", type = "Person")
        val conn = Connection(
            creatorId = testUser.id, entityA = entity.id,
            entityB = Uuid.random(), connectingEntity = Uuid.random(),
        )
        coEvery { entityDao.getById(any(), testUser.id) } returns null

        repository.restoreEntityWithRelations(entity, listOf(conn))

        coVerify { entityDao.insert(entity) }
        coVerify(exactly = 0) { connectionDao.insert(any()) }
    }
}
