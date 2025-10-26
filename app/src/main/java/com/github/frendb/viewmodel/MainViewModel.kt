package com.github.frendb.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.frendb.DataRepository
import com.github.frendb.model.Connection
import com.github.frendb.model.Entity
import com.github.frendb.ui.components.MapScreen
import com.github.frendb.ui.data.EntityListUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(
    private val repository: DataRepository,
) : ViewModel() {
    private val _uiState = MutableStateFlow(EntityListUiState())
    val uiState: StateFlow<EntityListUiState> = _uiState.asStateFlow()

    init {
        // ?
    }

    override fun onCleared() {
        super.onCleared()
    }

    private var recentlyDeletedEntity: Entity? = null

    fun deleteEntityWithUndo(entity: Entity, onDeleted: () -> Unit) {
        viewModelScope.launch {
            repository.deleteEntity(entity)
            recentlyDeletedEntity = entity
            onDeleted()
        }
    }

    fun undoDelete() {
        viewModelScope.launch {
            recentlyDeletedEntity?.let {
                repository.insertEntity(it)
                recentlyDeletedEntity = null
            }
        }
    }


    fun deleteEntity(entity: Entity) {
        viewModelScope.launch {
            repository.deleteEntity(entity)
        }
    }

    val mapScreenUiState: StateFlow<MapScreenUiState> =
        repository.getEntities().combine(repository.getConnections()) {
            entities, connections ->
            MapScreenUiState(
                entities = entities,
                connections = connections,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(TIMEOUT_MILLIS),
            initialValue = MapScreenUiState(),
        )

    val listScreenUiState: StateFlow<ListScreenUiState> = repository.getEntities().map { entities ->
        ListScreenUiState(
            entities = entities,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(TIMEOUT_MILLIS),
        initialValue = ListScreenUiState(),
    )
}

/**
 * Ui State for the home screen
 */
data class ListScreenUiState(
    val entities: List<Entity> = listOf(),
)

data class MapScreenUiState(
    val entities: List<Entity> = listOf(),
    val connections: List<Connection> = listOf(),
)

private const val TIMEOUT_MILLIS = 5_000L