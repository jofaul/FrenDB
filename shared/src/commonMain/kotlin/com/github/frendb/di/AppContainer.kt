package com.github.frendb.di

import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.room3.RoomDatabase
import com.github.frendb.DataRepository
import com.github.frendb.db.AppDatabase
import com.github.frendb.model.User
import com.github.frendb.sync.SyncEngine
import com.github.frendb.sync.SyncScheduler
import com.github.frendb.sync.SyncSettings
import com.github.frendb.viewmodel.MainViewModel
import com.github.frendb.viewmodel.SyncViewModel
import com.russhwolf.settings.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
) {
    /** For work that outlives screens, like background sync. Lives as long as the process. */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database: AppDatabase by lazy { platform.databaseBuilder.build() }

    val dataRepository: DataRepository by lazy {
        DataRepository(
            user = user,
            database = database,
            settings = platform.settings,
        )
    }

    /** The server connection (none until the user connects one in the settings). */
    val syncSettings: SyncSettings by lazy { SyncSettings(platform.settings) }

    val syncEngine: SyncEngine by lazy { SyncEngine(database = database, clientId = installationId()) }

    /** Syncs in the background while a server is connected; started by the app's UI. */
    val syncScheduler: SyncScheduler by lazy { SyncScheduler(syncEngine, syncSettings, appScope) }

    val mainViewModelFactory = viewModelFactory {
        initializer {
            MainViewModel(repository = dataRepository)
        }
    }

    val syncViewModelFactory = viewModelFactory {
        initializer {
            SyncViewModel(scheduler = syncScheduler)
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
