package com.github.frendb.sync

import io.ktor.client.call.NoTransformationFoundException
import io.ktor.serialization.ContentConvertException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.IOException
import kotlinx.serialization.SerializationException

/** Why a sync or a connection attempt failed, for the UI. */
sealed interface SyncError {
    /** The server rejected the token (deleted account or rotated token). */
    data object Unauthorized : SyncError

    /** The URL answers, but not like a FrenDB server. */
    data object NotAServer : SyncError

    /** The server could not be reached (offline, wrong host, timeout). */
    data object Unreachable : SyncError

    data class Server(val status: Int) : SyncError
    data class Other(val message: String?) : SyncError
}

fun Throwable.toSyncError(): SyncError = when (this) {
    is SyncUnauthorizedException -> SyncError.Unauthorized
    is SyncServerException -> if (status == 404) SyncError.NotAServer else SyncError.Server(status)
    is NoTransformationFoundException, is ContentConvertException, is SerializationException -> SyncError.NotAServer
    is IOException -> SyncError.Unreachable
    else -> SyncError.Other(message)
}

/** Everything the settings screen shows about sync. */
data class SyncStatus(
    /** Null: sync is off. */
    val connection: SyncConnection? = null,
    val syncing: Boolean = false,
    val lastSyncAt: Long? = null,
    val pendingChanges: Int = 0,
    /** The last sync's error; cleared by the next successful sync. */
    val error: SyncError? = null,
)

sealed interface ConnectResult {
    data class Connected(val accountName: String) : ConnectResult
    data class Failed(val error: SyncError) : ConnectResult
}

/**
 * Decides when to sync while the app runs: right after starting, [changeDelayMillis] after
 * local changes, every [periodMillis], and when asked ([requestSync]). After a failure it
 * retries with a growing delay (30 s up to [periodMillis]). Nothing happens while no server
 * is connected.
 */
class SyncScheduler(
    private val engine: SyncEngine,
    private val settings: SyncSettings,
    private val scope: CoroutineScope,
    private val apiFactory: (serverUrl: String, token: String) -> SyncApi = ::KtorSyncApi,
    private val periodMillis: Long = 5 * 60_000L,
    private val changeDelayMillis: Long = 2_000L,
) {
    private val syncing = MutableStateFlow(false)
    private val lastError = MutableStateFlow<SyncError?>(null)
    private val wakeUp = Channel<Unit>(Channel.CONFLATED)
    private var started = false
    private var cachedApi: Pair<SyncConnection, SyncApi>? = null

    val status: Flow<SyncStatus> = combine(
        settings.connection, syncing, lastError, engine.pendingChanges, engine.lastSyncAt,
    ) { connection, syncing, error, pending, lastSync ->
        SyncStatus(connection, syncing, lastSync, pending, error)
    }

    /** Starts syncing in the background. Safe to call more than once. */
    @OptIn(FlowPreview::class)
    fun start() {
        if (started) return
        started = true
        scope.launch { loop() }
        scope.launch {
            engine.pendingChanges
                .filter { it > 0 }
                .debounce(changeDelayMillis)
                .collect { requestSync() }
        }
    }

    /** Syncs as soon as possible (if connected). */
    fun requestSync() {
        wakeUp.trySend(Unit)
    }

    /**
     * Checks [serverUrl] and [token] with the server and, if they work, starts syncing with
     * that account. A different account (or server) than before starts with a merge.
     */
    suspend fun connect(serverUrl: String, token: String): ConnectResult {
        val url = normalizeServerUrl(serverUrl)
        val trimmedToken = token.trim()
        val api = apiFactory(url, trimmedToken)
        return try {
            val account = api.account()
            val previous = settings.connection.value
            if (previous == null || previous.serverUrl != url || previous.accountName != account.name) {
                engine.reset()
            }
            settings.save(SyncConnection(url, trimmedToken, account.name))
            lastError.value = null
            requestSync()
            ConnectResult.Connected(account.name)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ConnectResult.Failed(e.toSyncError())
        } finally {
            (api as? AutoCloseable)?.close()
        }
    }

    /** Stops syncing. Local data stays; the server keeps its copy. */
    suspend fun disconnect() {
        settings.clear()
        engine.reset()
        lastError.value = null
    }

    private suspend fun loop() {
        var failures = 0
        while (true) {
            val connection = settings.connection.value
            if (connection == null) {
                failures = 0
                wakeUp.receive()
                continue
            }
            failures = if (syncOnce(connection)) 0 else failures + 1
            val wait = if (failures == 0) periodMillis else retryDelay(failures)
            withTimeoutOrNull(wait) { wakeUp.receive() }
        }
    }

    private fun retryDelay(failures: Int): Long =
        (30_000L shl (failures - 1).coerceAtMost(10)).coerceAtMost(periodMillis)

    /** One sync; returns whether it worked. */
    private suspend fun syncOnce(connection: SyncConnection): Boolean {
        syncing.value = true
        val result = try {
            engine.syncNow(apiFor(connection))
        } finally {
            syncing.value = false
        }
        // Disconnected meanwhile: the result no longer matters.
        if (settings.connection.value != connection) return true
        return when (result) {
            is SyncResult.Success -> {
                lastError.value = null
                true
            }
            is SyncResult.Failed -> {
                lastError.value = result.error.toSyncError()
                false
            }
        }
    }

    private fun apiFor(connection: SyncConnection): SyncApi {
        cachedApi?.let { (cachedFor, api) ->
            if (cachedFor == connection) return api
            (api as? AutoCloseable)?.close()
        }
        return apiFactory(connection.serverUrl, connection.token).also { cachedApi = connection to it }
    }
}
