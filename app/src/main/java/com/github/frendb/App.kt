package com.github.frendb

import android.app.Application
import androidx.compose.runtime.staticCompositionLocalOf
import com.github.frendb.di.AppContainer
import com.github.frendb.di.Factory
import com.github.frendb.model.User

class App : Application() {
    lateinit var container: AppContainer

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(
            user = User(name = "jonathan"),
            factory = Factory(this)
        )
    }
}

/**
 * Allows retrieving the AppContainer, which represents a DI graph everywhere from a composable.
 * Because the [AppContainer] is effectively a singleton, we can use static composition local,
 * because it won't change during the app execution.
 */
val LocalAppContainer =
    staticCompositionLocalOf<AppContainer> { error("No AppContainer provided!") }