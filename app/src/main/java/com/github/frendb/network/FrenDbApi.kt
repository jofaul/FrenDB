package com.github.frendb.network

import com.github.frendb.network.model.EntityResponse
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import kotlin.coroutines.cancellation.CancellationException

interface FrenDbApi {
    suspend fun getData(pageNumber: Int = 0): EntityResponse
}

class FrenDbNetworkApi(
    private val client: HttpClient,
    private val apiUrl: String,
) : FrenDbApi {
    override suspend fun getData(pageNumber: Int): EntityResponse {
        val url = "$apiUrl/$pageNumber.json"
        return try {
            client.get(url).body()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            e.printStackTrace()

            EntityResponse(emptyList(), 0, 0)
        }
    }
}