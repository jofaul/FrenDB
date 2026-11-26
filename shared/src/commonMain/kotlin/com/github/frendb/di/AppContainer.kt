package com.github.frendb.di

import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.room3.RoomDatabase
import com.github.frendb.DataRepository
import com.github.frendb.db.AppDatabase
import com.github.frendb.model.User
import com.github.frendb.sync.KtorSyncApi
import com.github.frendb.sync.NoOpSyncApi
import com.github.frendb.sync.SyncConfig
import com.github.frendb.sync.SyncEngine
import com.github.frendb.viewmodel.MainViewModel
import com.russhwolf.settings.Settings
import kotlin.uuid.Uuid

/** What each platform's entry point provides to build the [AppContainer]. */
class PlatformDependencies(
    /** A builder with the platform's file location and SQLite driver set. */
    val databaseBuilder: RoomDatabase.Builder<AppDatabase>,
    /** Small key/value preferences (SharedPreferences, NSUserDefaults, java.util.prefs, localStorage). */
    val settings: Settings,
)

/** The app's dependency graph. Created once per process by the platform entry point. */
class AppContainer(
    private val platform: PlatformDependencies,
    private val user: User = LOCAL_USER,
    private val syncConfig: SyncConfig = SyncConfig.Disabled,
) {
    val database: AppDatabase by lazy { platform.databaseBuilder.build() }

    val dataRepository: DataRepository by lazy {
        DataRepository(
            user = user,
            database = database,
            settings = platform.settings,
        )
    }

    /** Prepared for a future server; disabled until [SyncConfig.enabled] is set. */
    val syncEngine: SyncEngine by lazy {
        val config = syncConfig.copy(clientId = syncConfig.clientId.ifEmpty { installationId() })
        val api = if (config.enabled && config.baseUrl != null) KtorSyncApi(config) else NoOpSyncApi
        SyncEngine(database = database, api = api, config = config)
    }

    val mainViewModelFactory = viewModelFactory {
        initializer {
            MainViewModel(repository = dataRepository)
        }
    }

    /** A random id per installation, created on first use. */
    private fun installationId(): String =
        platform.settings.getStringOrNull(PREF_INSTALLATION_ID)
            ?: Uuid.random().toString().also { platform.settings.putString(PREF_INSTALLATION_ID, it) }

    companion object {
        /** Stable identity so existing rows keep referencing the same creator. */
        const val LOCAL_USER_ID = "536990ad-ffff-47b2-b6d3-b69dcb50fb6d"

        /** The app has a single local owner for all rows until accounts exist. */
        val LOCAL_USER = User(name = "local", id = Uuid.parse(LOCAL_USER_ID))

        private const val PREF_INSTALLATION_ID = "installation_id"
    }
}
