package com.github.frendb.sync

import com.russhwolf.settings.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The server this device syncs with. */
data class SyncConnection(
    /** Normalized base URL (see [normalizeServerUrl]). */
    val serverUrl: String,
    val token: String,
    /** The account's name as the server reported it. */
    val accountName: String,
)

/**
 * Persists the [SyncConnection] in the platform's preferences. No connection means sync is
 * off and the app works offline only, as before.
 */
class SyncSettings(private val settings: Settings) {
    private val _connection = MutableStateFlow(load())
    val connection: StateFlow<SyncConnection?> = _connection.asStateFlow()

    fun save(connection: SyncConnection) {
        settings.putString(KEY_URL, connection.serverUrl)
        settings.putString(KEY_TOKEN, connection.token)
        settings.putString(KEY_ACCOUNT, connection.accountName)
        _connection.value = connection
    }

    fun clear() {
        listOf(KEY_URL, KEY_TOKEN, KEY_ACCOUNT).forEach(settings::remove)
        _connection.value = null
    }

    private fun load(): SyncConnection? {
        val url = settings.getStringOrNull(KEY_URL) ?: return null
        val token = settings.getStringOrNull(KEY_TOKEN) ?: return null
        return SyncConnection(url, token, settings.getStringOrNull(KEY_ACCOUNT) ?: "")
    }

    private companion object {
        const val KEY_URL = "sync_server_url"
        const val KEY_TOKEN = "sync_token"
        const val KEY_ACCOUNT = "sync_account_name"
    }
}
