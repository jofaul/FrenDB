package com.github.frendb.di

import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.github.frendb.DataRepository
import com.github.frendb.model.User
import com.github.frendb.viewmodel.MainViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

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
            prefs = factory.prefs,
        )
    }

    val mainViewModelFactory = viewModelFactory {
        initializer {
            MainViewModel(repository = dataRepository)
        }
    }
}
