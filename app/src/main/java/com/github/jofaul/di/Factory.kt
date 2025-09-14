package com.github.frendb.di

import android.app.Application
import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.github.frendb.db.AppDatabase
import com.github.frendb.db.DATABASE_NAME
import com.github.frendb.network.FrenDbApi
import kotlinx.coroutines.Dispatchers

class Factory(
    private val app: Application,
) {
    fun createRoomDatabase(): AppDatabase {
        val dbFile = app.getDatabasePath(DATABASE_NAME)
        return Room
            .databaseBuilder<AppDatabase>(
                context = app,
                name = dbFile.absolutePath,
            ).setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()
    }

    fun createApi(): FrenDbApi =
        FrenDbNetworkApi(
            client = HttpClient {
                install(ContentNegotiation) {
                    json(json, contentType = ContentType.Any)
                }
            },
            // TODO actual apiUrl
            apiUrl = "https://localhost:8080/friends",
        )

    val json = Json { ignoreUnknownKeys = true }

}