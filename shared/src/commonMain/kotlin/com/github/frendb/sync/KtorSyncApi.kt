package com.github.frendb.sync

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json

/**
 * [SyncApi] over HTTP. Endpoints are placeholders until the real API exists:
 * - `POST {baseUrl}/sync/push` with a [PushRequest] body, answering a [PushResponse]
 * - `GET  {baseUrl}/sync/pull?cursor=...`, answering a [PullResponse]
 *
 * The engine is picked from the platform's dependencies (OkHttp, Darwin, Java, Js).
 */
class KtorSyncApi(
    private val config: SyncConfig,
    private val client: HttpClient = createSyncHttpClient(config),
) : SyncApi {

    override suspend fun push(request: PushRequest): PushResponse {
        val response = client.post("sync/push") {
            contentType(ContentType.Application.Json)
            setBody(request)
        }
        if (!response.status.isSuccess()) error("Push failed: HTTP ${response.status.value}")
        return response.body()
    }

    override suspend fun pull(cursor: String?): PullResponse {
        val response = client.get("sync/pull") {
            if (cursor != null) parameter("cursor", cursor)
        }
        if (!response.status.isSuccess()) error("Pull failed: HTTP ${response.status.value}")
        return response.body()
    }
}

fun createSyncHttpClient(config: SyncConfig): HttpClient = HttpClient {
    install(ContentNegotiation) { json(SyncJson) }
    install(HttpTimeout) {
        requestTimeoutMillis = 30_000
        connectTimeoutMillis = 15_000
    }
    defaultRequest {
        val base = requireNotNull(config.baseUrl) { "SyncConfig.baseUrl is required for KtorSyncApi" }
        url(if (base.endsWith("/")) base else "$base/")
        config.authToken?.let { bearerAuth(it) }
    }
}
