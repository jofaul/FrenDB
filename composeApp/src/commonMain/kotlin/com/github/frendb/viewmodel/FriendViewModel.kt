package com.github.frendb.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.github.frendb.DataRepository
import com.github.frendb.model.Friend
import kotlinx.coroutines.flow.*

class FriendViewModel(
    private val friendId: Long,
    private val repository: DataRepository,
) : ViewModel() {
    sealed class State {
        data object Loading : State()

        data class Content(
            val friend: Friend,
        ) : State()
    }

    val state = combine(
        flow { emit(repository.getFriend(friendId)) }.filterNotNull(),
    ) { friend ->
        State.Content(friend = friend[0])
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = State.Loading,
    )

    companion object {
        val FRIEND_ID_KEY = CreationExtras.Key<Long>()
    }
}