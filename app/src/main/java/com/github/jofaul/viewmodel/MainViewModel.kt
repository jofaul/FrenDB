package com.github.frendb.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import co.touchlab.kermit.Logger
import com.github.frendb.DataRepository
import com.github.frendb.model.Friend
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class MainViewModel(
    private val repository: DataRepository,
) : ViewModel() {
    init {
        Logger.v { "MainViewModel created" }
    }

    override fun onCleared() {
        super.onCleared()
        Logger.v { "MainViewModel cleared" }
    }

    val homeUiState: StateFlow<HomeUiState> = repository.getData().map { friends ->
        HomeUiState(
            friends = friends,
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
    val friends: List<Friend> = listOf(),
)

private const val TIMEOUT_MILLIS = 5_000L