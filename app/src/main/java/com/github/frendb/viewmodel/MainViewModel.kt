package com.github.frendb.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.frendb.DataRepository
import com.github.frendb.model.Entity
import com.github.frendb.ui.data.EntityListUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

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

    val homeUiState: StateFlow<HomeUiState> = repository.getData().map { entities ->
        HomeUiState(
            entities = entities,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(TIMEOUT_MILLIS),
        initialValue = HomeUiState(),
    )
}

/**
 * Ui State for the home screen
 */
data class HomeUiState(
    val entities: List<Entity> = listOf(),
)

private const val TIMEOUT_MILLIS = 5_000L