package com.github.frendb.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.frendb.ConnectionUpdate
import com.github.frendb.DataRepository
import com.github.frendb.RelationDraft
import com.github.frendb.model.Connection
import com.github.frendb.model.Entity
import com.github.frendb.model.EntityType
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.uuid.Uuid

class MainViewModel(
    private val repository: DataRepository,
) : ViewModel() {

    init {
        viewModelScope.launch {
            repository.ensureSeeded()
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

    fun resetTestData(onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repository.resetTestData()
            onDone()
        }
    }

    val mapScreenUiState: StateFlow<MapScreenUiState> =
        repository.getEntities().combine(repository.getConnections()) { entities, connections ->
            MapScreenUiState(entities = entities, connections = connections)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(TIMEOUT_MILLIS),
            initialValue = MapScreenUiState(),
        )

    val listScreenUiState: StateFlow<ListScreenUiState> = repository.getEntities().map { entities ->
        ListScreenUiState(entities = entities)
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
)

data class MapScreenUiState(
    val entities: List<Entity> = listOf(),
    val connections: List<Connection> = listOf(),
)

private const val TIMEOUT_MILLIS = 5_000L
