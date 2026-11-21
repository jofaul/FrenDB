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
import com.github.frendb.network.FrenDbApi
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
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
    private lateinit var api: FrenDbApi
    private lateinit var repository: DataRepository

    private val testUser = User(name = "test", id = Uuid.random())

    @Before
    fun setup() {
        prefs = mockk(relaxed = true)
        prefsEditor = mockk(relaxed = true)
        every { prefs.edit() } returns prefsEditor
        every { prefsEditor.putString(any(), any()) } returns prefsEditor
        every { prefs.getString(any(), null) } returns null

        entityDao = mockk(relaxed = true)
        connectionDao = mockk(relaxed = true)
        entityTypeDao = mockk(relaxed = true)
        userDao = mockk(relaxed = true)
        debugDao = mockk(relaxed = true)

        database = mockk(relaxed = true)
        every { database.entityDao() } returns entityDao
        every { database.connectionDao() } returns connectionDao
        every { database.entityTypeDao() } returns entityTypeDao
        every { database.userDao() } returns userDao
        every { database.debugDao() } returns debugDao

        api = mockk(relaxed = true)

        repository = DataRepository(
            user = testUser,
            api = api,
            database = database,
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            prefs = prefs,
            runTransaction = { block -> block() },
        )
    }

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
    fun `insertEntityByName creates entity with correct user id`() = runTest {
        coEvery { entityDao.insert(any()) } returns Unit

        val entity = repository.insertEntityByName("Test", "Person", "details")

        assertEquals(testUser.id, entity.creatorId)
        assertEquals("Test", entity.name)
        assertEquals("Person", entity.type)
        assertEquals("details", entity.details)
        coVerify { entityDao.insert(entity) }
    }

    @Test
    fun `addEntityWithRelations inserts entity and all connections`() = runTest {
        coEvery { entityDao.insert(any()) } returns Unit
        coEvery { connectionDao.insert(any()) } returns Unit

        val otherId = Uuid.random()
        val viaId = Uuid.random()
        val relations = listOf(
            RelationDraft(otherEntityId = otherId, connectingEntityId = viaId, details = "friend"),
            RelationDraft(otherEntityId = Uuid.random(), connectingEntityId = viaId, details = null),
        )

        repository.addEntityWithRelations("New", "Person", null, relations)

        coVerify(exactly = 1) { entityDao.insert(any()) }
        coVerify(exactly = 2) { connectionDao.insert(any()) }
    }

    @Test
    fun `updateEntityWithRelations updates entity, removes and adds connections`() = runTest {
        coEvery { entityDao.update(any()) } returns Unit
        coEvery { connectionDao.delete(any()) } returns Unit
        coEvery { connectionDao.insert(any()) } returns Unit

        val entity = Entity(creatorId = testUser.id, name = "Old", type = "Person")
        val toRemove = Connection(
            creatorId = testUser.id, entityA = entity.id,
            entityB = Uuid.random(), connectingEntity = Uuid.random()
        )
        val toAdd = RelationDraft(
            otherEntityId = Uuid.random(), connectingEntityId = Uuid.random(), details = null
        )

        repository.updateEntityWithRelations(entity, "New", "School", "d", listOf(toAdd), listOf(toRemove))

        coVerify { entityDao.update(match { it.name == "New" && it.type == "School" }) }
        coVerify(exactly = 1) { connectionDao.delete(toRemove) }
        coVerify(exactly = 1) { connectionDao.insert(any()) }
    }

    @Test
    fun `deleteEntity delegates to dao`() = runTest {
        val entity = Entity(creatorId = testUser.id, name = "X", type = "Person")
        coEvery { entityDao.delete(entity) } returns Unit

        repository.deleteEntity(entity)

        coVerify { entityDao.delete(entity) }
    }

    @Test
    fun `getEntity delegates to dao with user id`() = runTest {
        val id = Uuid.random()
        val entity = Entity(creatorId = testUser.id, name = "X", type = "Person")
        coEvery { entityDao.getById(id, testUser.id) } returns entity

        val result = repository.getEntity(id)

        assertEquals(entity, result)
    }
}
