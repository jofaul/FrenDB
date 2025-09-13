package com.github.frendb.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.frendb.model.Friend
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(
//    private val repository: DataRepository,
) : ViewModel() {
    init {
//        Logger.v { "MainViewModel created" }
    }

    override fun onCleared() {
        super.onCleared()
//        Logger.v { "MainViewModel cleared" }
    }

//    val homeUiState: StateFlow<HomeUiState> =
//        repository
//            .getData()
//            .combine() { friends ->
//                HomeUiState(
//                    friends = friends,
//                )
//            }.stateIn(
//                scope = viewModelScope,
//                started = SharingStarted.WhileSubscribed(TIMEOUT_MILLIS),
//                initialValue = HomeUiState(),
//            )

    fun addItemToCart(friend: Friend) {
        viewModelScope.launch {
//            repository.addToCart(friend)
        }
    }
}

/**
 * Ui State for the home screen
 */
data class HomeUiState(
    val friends: List<Friend> = listOf(),
)

private const val TIMEOUT_MILLIS = 5_000L