package com.github.frendb.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.github.frendb.DataRepository
import com.github.frendb.model.Entity
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlin.uuid.Uuid

class EntityViewModel(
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
    ) { entity ->
        State.Content(entity = entity[0])
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = State.Loading,
    )

    companion object {
        val ENTITY_ID_KEY = CreationExtras.Key<Uuid>()
    }
}