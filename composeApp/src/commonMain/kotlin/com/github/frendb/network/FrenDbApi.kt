package com.github.frendb.network

import com.github.frendb.model.FriendResponse
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.request.*
import kotlin.coroutines.cancellation.CancellationException

interface FrenDbApi {
    suspend fun getData(pageNumber: Int = 0): FriendResponse
}

class FrenDbNetworkApi(
    private val client: HttpClient,
    private val apiUrl: String,
) : FrenDbApi {
    override suspend fun getData(pageNumber: Int): FriendResponse {
        val url = "$apiUrl/$pageNumber.json"
        return try {
            client.get(url).body()
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            e.printStackTrace()

            FriendResponse(emptyList(), 0, 0)
        }
    }
}