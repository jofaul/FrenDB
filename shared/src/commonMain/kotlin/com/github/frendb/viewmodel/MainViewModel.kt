package com.github.frendb.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.frendb.AddTypeResult
import com.github.frendb.ConnectionUpdate
import com.github.frendb.DataRepository
import com.github.frendb.ImportSummary
import com.github.frendb.RelationDraft
import com.github.frendb.model.Connection
import com.github.frendb.model.Entity
import com.github.frendb.model.EntityType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.uuid.Uuid

/**
 * The app's only ViewModel. It is scoped to the activity (see NavApp), so
 * writes launched from a screen keep running after that screen is closed.
 */
class MainViewModel(
    private val repository: DataRepository,
) : ViewModel() {

    init {
        viewModelScope.launch {
            repository.ensureReady()
        }
    }

    private var recentlyDeleted: Pair<Entity, List<Connection>>? = null

    /** Deletes the entity and remembers its removed connections for [undoDelete]. */
    fun deleteEntityWithUndo(entity: Entity, onDeleted: () -> Unit) {
        viewModelScope.launch {
            val removedConnections = repository.deleteEntityWithRelations(entity)
            recentlyDeleted = entity to removedConnections
            onDeleted()
        }
    }

    /** Restores the most recently deleted entity together with its connections. */
    fun undoDelete() {
        viewModelScope.launch {
            recentlyDeleted?.let { (entity, connections) ->
                repository.restoreEntityWithRelations(entity, connections)
            }
            recentlyDeleted = null
        }
    }

    fun addEntityWithRelations(
        name: String,
        type: String,
        details: String?,
        relations: List<RelationDraft>,
    ) {
        viewModelScope.launch {
            repository.addEntityWithRelations(name, type, details, relations)
        }
    }

    fun updateEntityWithRelations(
        entity: Entity,
        name: String,
        type: String,
        details: String?,
        relationsToAdd: List<RelationDraft>,
        connectionsToUpdate: List<ConnectionUpdate>,
        connectionsToRemove: List<Connection>,
    ) {
        viewModelScope.launch {
            repository.updateEntityWithRelations(
                entity, name, type, details, relationsToAdd, connectionsToUpdate, connectionsToRemove
            )
        }
    }

    /** Replaces all data with the sample dataset. */
    fun loadTestData(onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repository.loadTestData()
            onDone()
        }
    }

    fun deleteAllData(onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repository.deleteAllData()
            recentlyDeleted = null
            onDone()
        }
    }

    fun addEntityType(name: String, description: String?, onResult: (AddTypeResult) -> Unit = {}) {
        viewModelScope.launch {
            onResult(repository.addEntityType(name, description))
        }
    }

    fun deleteEntityType(type: EntityType, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            onResult(repository.deleteEntityType(type))
        }
    }

    /** Produces backup file contents; [onResult] gets null if that failed. */
    fun exportBackup(onResult: (String?) -> Unit) {
        viewModelScope.launch {
            val text = try {
                repository.exportBackup()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            onResult(text)
        }
    }

    /** Replaces all data with a backup; [onResult] gets a failure if [text] is not a valid backup. */
    fun importBackup(text: String, onResult: (Result<ImportSummary>) -> Unit) {
        viewModelScope.launch {
            val result = try {
                Result.success(repository.importBackup(text))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            if (result.isSuccess) recentlyDeleted = null
            onResult(result)
        }
    }

    val mapScreenUiState: StateFlow<MapScreenUiState> =
        repository.getEntities().combine(repository.getConnections()) { entities, connections ->
            MapScreenUiState(entities = entities, connections = connections, isLoaded = true)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(TIMEOUT_MILLIS),
            initialValue = MapScreenUiState(),
        )

    val listScreenUiState: StateFlow<ListScreenUiState> = repository.getEntities().map { entities ->
        ListScreenUiState(entities = entities, isLoaded = true)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(TIMEOUT_MILLIS),
        initialValue = ListScreenUiState(),
    )

    val entityTypes: StateFlow<List<EntityType>> = repository.getEntityTypes().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(TIMEOUT_MILLIS),
        initialValue = emptyList(),
    )

    val currentUserId: StateFlow<Uuid?> = repository.currentUserId

    val personEntities: StateFlow<List<Entity>> = repository.getPersonEntities().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(TIMEOUT_MILLIS),
        initialValue = emptyList(),
    )

    fun setCurrentUser(id: Uuid?) {
        repository.setCurrentUserId(id)
    }
}

data class ListScreenUiState(
    val entities: List<Entity> = listOf(),
    /** False until the database delivered its first result. */
    val isLoaded: Boolean = false,
)

data class MapScreenUiState(
    val entities: List<Entity> = listOf(),
    val connections: List<Connection> = listOf(),
    /** False until the database delivered its first result. */
    val isLoaded: Boolean = false,
)

private const val TIMEOUT_MILLIS = 5_000L
