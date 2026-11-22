package com.github.frendb

import android.app.Application
import androidx.compose.runtime.staticCompositionLocalOf
import com.github.frendb.di.AppContainer
import com.github.frendb.di.Factory
import com.github.frendb.model.User
import kotlin.uuid.Uuid

class App : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(
            // TODO: replace with a proper local-user onboarding/config before going online.
            user = User(name = "jonathan", id = Uuid.parse(LOCAL_USER_ID)),
            factory = Factory(this),
        )
    }

    private companion object {
        /** Stable identity so existing rows keep referencing the same creator. */
        const val LOCAL_USER_ID = "536990ad-ffff-47b2-b6d3-b69dcb50fb6d"
    }
}

/**
 * Allows retrieving the AppContainer, which represents a DI graph everywhere from a composable.
 * Because the [AppContainer] is effectively a singleton, we can use static composition local,
 * because it won't change during the app execution.
 */
val LocalAppContainer =
    staticCompositionLocalOf<AppContainer> { error("No AppContainer provided!") }
