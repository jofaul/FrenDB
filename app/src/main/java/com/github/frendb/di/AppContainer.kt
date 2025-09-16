package com.github.frendb.di

import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.github.frendb.DataRepository
import com.github.frendb.model.User
import com.github.frendb.viewmodel.EntityViewModel
import com.github.frendb.viewmodel.EntityViewModel.Companion.ENTITY_ID_KEY
import com.github.frendb.viewmodel.MainViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlin.uuid.ExperimentalUuidApi

@OptIn(ExperimentalUuidApi::class)
class AppContainer(
    private val user: User,
    private val factory: Factory,
) {
    val dataRepository: DataRepository by lazy {
        DataRepository(
            user = user,
            api = factory.createApi(),
            database = factory.createRoomDatabase(),
            scope = CoroutineScope(Dispatchers.Default + SupervisorJob()),
        )
    }

    val mainViewModelFactory = viewModelFactory {
        initializer {
            MainViewModel(repository = dataRepository)
        }
    }

    val entityViewModelFactory = viewModelFactory {
        initializer {
            // this: CreationExtras
            EntityViewModel(
                entityId = this[ENTITY_ID_KEY] ?: error("Expected friendId!"),
                repository = dataRepository,
            )
        }
    }
}