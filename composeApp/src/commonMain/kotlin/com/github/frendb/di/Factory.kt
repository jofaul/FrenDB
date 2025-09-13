package com.github.frendb.di

import com.github.frendb.db.AppDatabase
import com.github.frendb.network.FrenDbApi
import com.github.frendb.network.FrenDbNetworkApi
import io.ktor.client.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.serialization.json.Json

expect class Factory {
    fun createRoomDatabase(): AppDatabase

    fun createApi(): FrenDbApi
}

internal fun commonCreateApi(): FrenDbApi =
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
