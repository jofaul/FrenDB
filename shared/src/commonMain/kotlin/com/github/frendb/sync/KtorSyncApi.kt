package com.github.frendb.sync

import com.github.frendb.sync.protocol.AccountResponse
import com.github.frendb.sync.protocol.ErrorResponse
import com.github.frendb.sync.protocol.PullResponse
import com.github.frendb.sync.protocol.PushRequest
import com.github.frendb.sync.protocol.PushResponse
import com.github.frendb.sync.protocol.SyncJson
import com.github.frendb.sync.protocol.SyncPaths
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
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json

/**
 * [SyncApi] over HTTP. [client] must point at the server's base URL and send the token;
 * [createSyncHttpClient] builds such a client. The engine (OkHttp, Darwin, Java, Js) comes
 * from the platform's dependencies.
 */
class KtorSyncApi(private val client: HttpClient) : SyncApi, AutoCloseable {

    constructor(serverUrl: String, token: String) : this(createSyncHttpClient(serverUrl, token))

    override suspend fun account(): AccountResponse =
        client.get(SyncPaths.ACCOUNT).checked().body()

    override suspend fun push(request: PushRequest): PushResponse =
        client.post(SyncPaths.PUSH) {
            contentType(ContentType.Application.Json)
            setBody(request)
        }.checked().body()

    override suspend fun pull(cursor: String?): PullResponse =
        client.get(SyncPaths.PULL) {
            if (cursor != null) parameter("cursor", cursor)
        }.checked().body()

    override fun close() = client.close()

    private suspend fun HttpResponse.checked(): HttpResponse {
        if (status == HttpStatusCode.Unauthorized) throw SyncUnauthorizedException()
        if (!status.isSuccess()) {
            val message = runCatching { body<ErrorResponse>().error }.getOrNull()
            throw SyncServerException(status.value, message)
        }
        return this
    }
}

/** An HTTP client for the server at [serverUrl] that authenticates with [token]. */
fun createSyncHttpClient(serverUrl: String, token: String): HttpClient = HttpClient {
    install(ContentNegotiation) { json(SyncJson) }
    install(HttpTimeout) {
        requestTimeoutMillis = 60_000
        connectTimeoutMillis = 15_000
    }
    defaultRequest {
        url(normalizeServerUrl(serverUrl))
        bearerAuth(token)
    }
}

/**
 * Turns what the user typed into a base URL: trims it, adds `https://` if no scheme is given
 * and ends it with `/`, so the API paths resolve below it (e.g. `https://example.com/frendb/`).
 */
fun normalizeServerUrl(input: String): String {
    val trimmed = input.trim()
    val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
    return if (withScheme.endsWith("/")) withScheme else "$withScheme/"
}
