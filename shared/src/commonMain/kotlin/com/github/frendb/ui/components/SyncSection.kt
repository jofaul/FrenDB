package com.github.frendb.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.github.frendb.resources.Res
import com.github.frendb.resources.action_connect
import com.github.frendb.resources.action_disconnect
import com.github.frendb.resources.action_sync_now
import com.github.frendb.resources.label_access_token
import com.github.frendb.resources.label_server_url
import com.github.frendb.resources.section_sync
import com.github.frendb.resources.sync_connected
import com.github.frendb.resources.sync_error_not_a_server
import com.github.frendb.resources.sync_error_other
import com.github.frendb.resources.sync_error_server
import com.github.frendb.resources.sync_error_unauthorized
import com.github.frendb.resources.sync_error_unreachable
import com.github.frendb.resources.sync_hint
import com.github.frendb.resources.sync_pending_changes
import com.github.frendb.resources.sync_status_last
import com.github.frendb.resources.sync_status_never
import com.github.frendb.resources.sync_status_syncing
import com.github.frendb.resources.sync_token_hint
import com.github.frendb.sync.SyncError
import com.github.frendb.sync.SyncStatus
import com.github.frendb.ui.formatLocalizedDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * The settings' sync section: a form to connect to a server, or the connection's status
 * with "Sync now" and "Disconnect".
 */
@Composable
fun SyncSection(
    status: SyncStatus,
    connecting: Boolean,
    connectError: SyncError?,
    onConnect: (serverUrl: String, token: String) -> Unit,
    onSyncNow: () -> Unit,
    onDisconnect: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(text = stringResource(Res.string.section_sync), style = MaterialTheme.typography.titleMedium)
        val connection = status.connection
        if (connection == null) {
            ConnectForm(connecting, connectError, onConnect)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = when {
                        status.syncing -> Icons.Default.CloudSync
                        status.error != null -> Icons.Default.CloudOff
                        status.lastSyncAt != null -> Icons.Default.CloudDone
                        else -> Icons.Default.Cloud
                    },
                    contentDescription = null,
                    tint = if (status.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(Res.string.sync_connected, displayHost(connection.serverUrl), connection.accountName),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = when {
                            status.syncing -> stringResource(Res.string.sync_status_syncing)
                            status.lastSyncAt != null -> stringResource(Res.string.sync_status_last, formatSyncTime(status.lastSyncAt))
                            else -> stringResource(Res.string.sync_status_never)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (status.pendingChanges > 0) {
                        Text(
                            text = pluralStringResource(Res.plurals.sync_pending_changes, status.pendingChanges, status.pendingChanges),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    status.error?.let { error ->
                        Text(
                            text = syncErrorText(error),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onSyncNow, enabled = !status.syncing) {
                    Icon(Icons.Default.Sync, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(Res.string.action_sync_now))
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDisconnect) {
                    Text(stringResource(Res.string.action_disconnect))
                }
            }
        }
    }
}

@Composable
private fun ConnectForm(
    connecting: Boolean,
    connectError: SyncError?,
    onConnect: (serverUrl: String, token: String) -> Unit,
) {
    var serverUrl by rememberSaveable { mutableStateOf("") }
    var token by rememberSaveable { mutableStateOf("") }
    val canConnect = serverUrl.isNotBlank() && token.isNotBlank() && !connecting

    Text(
        text = stringResource(Res.string.sync_hint),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedTextField(
        value = serverUrl,
        onValueChange = { serverUrl = it },
        label = { Text(stringResource(Res.string.label_server_url)) },
        placeholder = { Text("https://frendb.example.com") },
        leadingIcon = { Icon(Icons.Default.Link, contentDescription = null) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = token,
        onValueChange = { token = it },
        label = { Text(stringResource(Res.string.label_access_token)) },
        leadingIcon = { Icon(Icons.Default.Key, contentDescription = null) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
        isError = connectError != null,
        supportingText = {
            Text(connectError?.let { syncErrorText(it) } ?: stringResource(Res.string.sync_token_hint))
        },
        modifier = Modifier.fillMaxWidth(),
    )
    Button(
        onClick = { onConnect(serverUrl, token) },
        enabled = canConnect,
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (connecting) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(stringResource(Res.string.action_connect))
    }
}

@Composable
private fun syncErrorText(error: SyncError): String = when (error) {
    SyncError.Unauthorized -> stringResource(Res.string.sync_error_unauthorized)
    SyncError.NotAServer -> stringResource(Res.string.sync_error_not_a_server)
    SyncError.Unreachable -> stringResource(Res.string.sync_error_unreachable)
    is SyncError.Server -> stringResource(Res.string.sync_error_server, error.status)
    is SyncError.Other -> stringResource(Res.string.sync_error_other, error.message ?: "?")
}

/** `https://frendb.example.com/` → `frendb.example.com`. */
internal fun displayHost(serverUrl: String): String =
    serverUrl.substringAfter("://").trimEnd('/')

/** Today: "14:05"; otherwise the localized date and the time. */
internal fun formatSyncTime(epochMillis: Long, now: Instant = Clock.System.now()): String {
    val zone = TimeZone.currentSystemDefault()
    val time = Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(zone)
    val clock = "${time.hour.toString().padStart(2, '0')}:${time.minute.toString().padStart(2, '0')}"
    return if (time.date == now.toLocalDateTime(zone).date) clock else "${formatLocalizedDate(time.date)}, $clock"
}
