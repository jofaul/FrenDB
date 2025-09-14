package com.github.frendb.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.github.frendb.DataRepository
import com.github.frendb.model.Entity
import kotlinx.coroutines.flow.*
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

@OptIn(ExperimentalUuidApi::class)
class FriendViewModel(
    private val entityId: Uuid,
    private val repository: DataRepository,
) : ViewModel() {
    sealed class State {
        data object Loading : State()

        data class Content(
            val entity: Entity,
        ) : State()
    }

    val state = combine(
        flow { emit(repository.getEntity(entityId)) }.filterNotNull(),
    ) { friend ->
        State.Content(entity = friend[0])
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = State.Loading,
    )

    companion object {
        val FRIEND_ID_KEY = CreationExtras.Key<Uuid>()
    }
}