package com.github.frendb.viewmodel

import com.github.frendb.DataRepository
import com.github.frendb.RelationDraft
import com.github.frendb.model.Connection
import com.github.frendb.model.Entity
import com.github.frendb.model.EntityType
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import kotlin.uuid.Uuid

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    private lateinit var repository: DataRepository
    private lateinit var viewModel: MainViewModel

    private val entitiesFlow = MutableStateFlow<List<Entity>>(emptyList())
    private val connectionsFlow = MutableStateFlow<List<Connection>>(emptyList())
    private val entityTypesFlow = MutableStateFlow<List<EntityType>>(emptyList())
    private val currentUserFlow = MutableStateFlow<Uuid?>(null)

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)

        repository = mockk(relaxed = true)
        every { repository.getEntities() } returns entitiesFlow
        every { repository.getConnections() } returns connectionsFlow
        every { repository.getEntityTypes() } returns entityTypesFlow
        every { repository.getPersonEntities() } returns flowOf(emptyList())
        every { repository.currentUserId } returns currentUserFlow

        viewModel = MainViewModel(repository)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `init prepares the database without seeding`() = runTest {
        coVerify { repository.ensureReady() }
        coVerify(exactly = 0) { repository.loadTestData() }
    }

    @Test
    fun `ui state reports loaded once data arrives`() = runTest {
        assertEquals(true, viewModel.mapScreenUiState.first { it.isLoaded }.isLoaded)
    }

    @Test
    fun `mapScreenUiState combines entities and connections`() = runTest {
        val entity = Entity(creatorId = Uuid.random(), name = "A", type = "Person")
        val conn = Connection(
            creatorId = entity.creatorId, entityA = entity.id,
            entityB = Uuid.random(), connectingEntity = Uuid.random()
        )

        entitiesFlow.value = listOf(entity)
        connectionsFlow.value = listOf(conn)

        val state = viewModel.mapScreenUiState.first()
        assertEquals(listOf(entity), state.entities)
        assertEquals(listOf(conn), state.connections)
    }

    @Test
    fun `listScreenUiState exposes entities`() = runTest {
        val entity = Entity(creatorId = Uuid.random(), name = "A", type = "Person")
        entitiesFlow.value = listOf(entity)

        assertEquals(listOf(entity), viewModel.listScreenUiState.first().entities)
    }

    @Test
    fun `entityTypes flow is exposed`() = runTest {
        val type = EntityType("Person", "A person")
        entityTypesFlow.value = listOf(type)

        assertEquals(listOf(type), viewModel.entityTypes.first())
    }

    @Test
    fun `setCurrentUser delegates to repository`() {
        val id = Uuid.random()
        viewModel.setCurrentUser(id)
        verify { repository.setCurrentUserId(id) }
    }

    @Test
    fun `setCurrentUser null clears user`() {
        viewModel.setCurrentUser(null)
        verify { repository.setCurrentUserId(null) }
    }

    @Test
    fun `currentUserId mirrors repository flow`() = runTest {
        val id = Uuid.random()
        currentUserFlow.value = id
        assertEquals(id, viewModel.currentUserId.value)

        currentUserFlow.value = null
        assertNull(viewModel.currentUserId.value)
    }

    @Test
    fun `deleteEntityWithUndo snapshots removed connections and calls onDeleted`() = runTest {
        val entity = Entity(creatorId = Uuid.random(), name = "A", type = "Person")
        val removedConnection = Connection(
            creatorId = entity.creatorId, entityA = entity.id,
            entityB = Uuid.random(), connectingEntity = Uuid.random()
        )
        coEvery { repository.deleteEntityWithRelations(entity) } returns listOf(removedConnection)
        var callbackCalled = false

        viewModel.deleteEntityWithUndo(entity) { callbackCalled = true }

        coVerify { repository.deleteEntityWithRelations(entity) }
        assertEquals(true, callbackCalled)
    }

    @Test
    fun `undoDelete restores entity and its connections`() = runTest {
        val entity = Entity(creatorId = Uuid.random(), name = "A", type = "Person")
        val removedConnection = Connection(
            creatorId = entity.creatorId, entityA = entity.id,
            entityB = Uuid.random(), connectingEntity = Uuid.random()
        )
        coEvery { repository.deleteEntityWithRelations(entity) } returns listOf(removedConnection)

        viewModel.deleteEntityWithUndo(entity) {}
        viewModel.undoDelete()

        coVerify { repository.restoreEntityWithRelations(entity, listOf(removedConnection)) }
    }

    @Test
    fun `undoDelete without prior delete does nothing`() = runTest {
        viewModel.undoDelete()

        coVerify(exactly = 0) { repository.restoreEntityWithRelations(any(), any()) }
    }

    @Test
    fun `addEntityWithRelations delegates to repository`() = runTest {
        val relations = listOf(
            RelationDraft(Uuid.random(), Uuid.random(), null)
        )
        viewModel.addEntityWithRelations("New", "Person", "d", relations)
        coVerify { repository.addEntityWithRelations("New", "Person", "d", relations) }
    }

    @Test
    fun `updateEntityWithRelations delegates to repository`() = runTest {
        val entity = Entity(creatorId = Uuid.random(), name = "A", type = "Person")
        val toAdd = listOf(RelationDraft(Uuid.random(), Uuid.random(), null))
        val toRemove = listOf(
            Connection(creatorId = entity.creatorId, entityA = entity.id, entityB = Uuid.random(), connectingEntity = Uuid.random())
        )
        viewModel.updateEntityWithRelations(entity, "B", "School", null, toAdd, emptyList(), toRemove)
        coVerify {
            repository.updateEntityWithRelations(entity, "B", "School", null, toAdd, emptyList(), toRemove)
        }
    }

    @Test
    fun `loadTestData calls repository and onDone callback`() = runTest {
        var doneCalled = false
        viewModel.loadTestData { doneCalled = true }
        coVerify { repository.loadTestData() }
        assertEquals(true, doneCalled)
    }

    @Test
    fun `deleteAllData calls repository and onDone callback`() = runTest {
        var doneCalled = false
        viewModel.deleteAllData { doneCalled = true }
        coVerify { repository.deleteAllData() }
        assertEquals(true, doneCalled)
    }

    @Test
    fun `importBackup reports invalid files as failure`() = runTest {
        coEvery { repository.importBackup(any()) } throws IllegalArgumentException("nope")
        var result: Result<*>? = null
        viewModel.importBackup("garbage") { result = it }
        assertEquals(true, result?.isFailure)
    }
}
