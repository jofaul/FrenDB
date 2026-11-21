package com.github.frendb.di

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.github.frendb.db.AppDatabase
import com.github.frendb.db.DATABASE_NAME
import com.github.frendb.network.FrenDbApi
import com.github.frendb.network.FrenDbNetworkApi
import io.ktor.client.HttpClient
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

class Factory(
    private val app: Application,
) {

    fun createRoomDatabase(): AppDatabase {
        val dbFile = app.getDatabasePath(DATABASE_NAME)
        return Room
            .databaseBuilder<AppDatabase>(
                context = app,
                name = dbFile.absolutePath,
            )
            .fallbackToDestructiveMigration(dropAllTables = true)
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

    val prefs by lazy {
        app.getSharedPreferences("frendb_prefs", Context.MODE_PRIVATE)
    }

    val json = Json { ignoreUnknownKeys = true }

}
