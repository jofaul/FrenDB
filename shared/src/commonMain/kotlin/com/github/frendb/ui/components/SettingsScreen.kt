package com.github.frendb.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.frendb.AddTypeResult
import com.github.frendb.DEFAULT_ENTITY_TYPES
import com.github.frendb.LocalAppContainer
import com.github.frendb.resources.*
import com.github.frendb.ui.rememberBackupExporter
import com.github.frendb.ui.todayIsoDate
import io.github.vinceglb.filekit.dialogs.FileKitType
import io.github.vinceglb.filekit.dialogs.compose.rememberFilePickerLauncher
import io.github.vinceglb.filekit.readString
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import com.github.frendb.sync.ConnectResult
import com.github.frendb.sync.SyncError
import com.github.frendb.viewmodel.MainViewModel
import com.github.frendb.viewmodel.SyncViewModel
import kotlinx.coroutines.launch

/** Confirmation dialogs the settings screen can show. */
private enum class PendingAction { LoadTestData, DeleteAll, Import, Disconnect }

@Composable
fun SettingsScreen(
    onClickBack: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    viewModel: MainViewModel = viewModel(
        factory = LocalAppContainer.current.mainViewModelFactory,
    ),
    syncViewModel: SyncViewModel = viewModel(
        factory = LocalAppContainer.current.syncViewModelFactory,
    ),
) {
    val topAppBarScrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val scope = rememberCoroutineScope()

    val currentUserId by viewModel.currentUserId.collectAsState()
    val personEntities by viewModel.personEntities.collectAsState()
    val entityTypes by viewModel.entityTypes.collectAsState()
    val listState by viewModel.listScreenUiState.collectAsState()
    var userPickerExpanded by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<PendingAction?>(null) }
    var pendingImportText by remember { mutableStateOf<String?>(null) }
    var newTypeName by rememberSaveable { mutableStateOf("") }
    var newTypeError by remember { mutableStateOf<StringResource?>(null) }
    val syncStatus by syncViewModel.status.collectAsState()
    val connecting by syncViewModel.connecting.collectAsState()
    var connectError by remember { mutableStateOf<SyncError?>(null) }
    val synced = syncStatus.connection != null

    val selectedUserName = personEntities.find { it.id == currentUserId }?.name
    val usage = remember(listState.entities) { listState.entities.groupingBy { it.type }.eachCount() }

    fun message(text: StringResource, vararg args: Any) {
        scope.launch {
            val resolved = getString(text, *args)
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(resolved)
        }
    }

    val exportBackup = rememberBackupExporter { ok ->
        message(if (ok) Res.string.export_done else Res.string.export_failed)
    }

    val importLauncher = rememberFilePickerLauncher(type = FileKitType.File()) { file ->
        if (file == null) return@rememberFilePickerLauncher
        scope.launch {
            val text = runCatching { file.readString() }.getOrNull()
            if (text == null) {
                message(Res.string.import_failed)
            } else {
                pendingImportText = text
                pendingAction = PendingAction.Import
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                scrollBehavior = topAppBarScrollBehavior,
                title = {
                    Text(text = stringResource(Res.string.title_settings))
                },
                navigationIcon = {
                    IconButton(onClick = onClickBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(Res.string.action_back),
                        )
                    }
                },
            )
        },
    ) { paddingValues ->
        Column(
            modifier = modifier
                .nestedScroll(topAppBarScrollBehavior.nestedScrollConnection)
                .padding(paddingValues)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            // --- Map focus ---
            SectionTitle(stringResource(Res.string.label_current_user))
            Text(
                text = stringResource(Res.string.current_user_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ExposedDropdownMenuBox(
                expanded = userPickerExpanded,
                onExpandedChange = { userPickerExpanded = it },
            ) {
                OutlinedTextField(
                    value = selectedUserName ?: "",
                    onValueChange = {},
                    readOnly = true,
                    leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = userPickerExpanded) },
                    placeholder = { Text(stringResource(Res.string.no_user_selected)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                )
                ExposedDropdownMenu(
                    expanded = userPickerExpanded,
                    onDismissRequest = { userPickerExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(Res.string.no_user_selected)) },
                        onClick = {
                            viewModel.setCurrentUser(null)
                            userPickerExpanded = false
                        },
                    )
                    personEntities.sortedBy { it.name.lowercase() }.forEach { person ->
                        DropdownMenuItem(
                            text = { Text(person.name) },
                            onClick = {
                                viewModel.setCurrentUser(person.id)
                                userPickerExpanded = false
                            },
                        )
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            // --- Entity types ---
            SectionTitle(stringResource(Res.string.section_entity_types))
            entityTypes.forEach { type ->
                val count = usage[type.name] ?: 0
                val builtIn = DEFAULT_ENTITY_TYPES.any { it.name == type.name }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    EntityTypeBadge(type = type.name)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(type.name, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = pluralStringResource(Res.plurals.type_usage_count, count, count),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!builtIn) {
                        IconButton(
                            enabled = count == 0,
                            onClick = {
                                viewModel.deleteEntityType(type) { deleted ->
                                    if (!deleted) message(Res.string.type_in_use)
                                }
                            },
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(Res.string.action_delete))
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newTypeName,
                    onValueChange = { newTypeName = it; newTypeError = null },
                    label = { Text(stringResource(Res.string.label_new_type)) },
                    singleLine = true,
                    isError = newTypeError != null,
                    supportingText = newTypeError?.let { error -> { Text(stringResource(error)) } },
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                FilledTonalIconButton(
                    enabled = newTypeName.isNotBlank(),
                    onClick = {
                        viewModel.addEntityType(newTypeName, null) { result ->
                            when (result) {
                                AddTypeResult.Added -> newTypeName = ""
                                AddTypeResult.AlreadyExists ->
                                    newTypeError = Res.string.error_type_exists
                                AddTypeResult.Blank ->
                                    newTypeError = Res.string.error_name_required
                            }
                        }
                    },
                ) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(Res.string.action_add))
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            // --- Sync ---
            SyncSection(
                status = syncStatus,
                connecting = connecting,
                connectError = connectError,
                onConnect = { url, token ->
                    connectError = null
                    syncViewModel.connect(url, token) { result ->
                        when (result) {
                            is ConnectResult.Connected -> message(Res.string.sync_connected_done, result.accountName)
                            is ConnectResult.Failed -> connectError = result.error
                        }
                    }
                },
                onSyncNow = syncViewModel::syncNow,
                onDisconnect = { pendingAction = PendingAction.Disconnect },
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            // --- Data ---
            SectionTitle(stringResource(Res.string.section_data))
            Text(
                text = stringResource(if (synced) Res.string.data_synced_hint else Res.string.data_offline_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SettingsButton(
                icon = Icons.Default.Download,
                text = stringResource(Res.string.export_backup),
                onClick = {
                    viewModel.exportBackup { text ->
                        if (text == null) message(Res.string.export_failed)
                        else exportBackup("frendb-backup-${todayIsoDate()}.json", text)
                    }
                },
            )
            SettingsButton(
                icon = Icons.Default.Upload,
                text = stringResource(Res.string.import_backup),
                onClick = { importLauncher.launch() },
            )
            SettingsButton(
                icon = Icons.Default.Science,
                text = stringResource(Res.string.load_test_data),
                onClick = { pendingAction = PendingAction.LoadTestData },
            )
            SettingsButton(
                icon = Icons.Default.DeleteForever,
                text = stringResource(Res.string.delete_all_data),
                destructive = true,
                onClick = { pendingAction = PendingAction.DeleteAll },
            )
        }

        // Replacing all data also replaces it on the other synced devices.
        val replaceWarning = if (synced) "\n\n" + stringResource(Res.string.sync_replace_warning) else ""
        when (pendingAction) {
            PendingAction.LoadTestData -> ConfirmDialog(
                title = stringResource(Res.string.load_test_data),
                text = stringResource(Res.string.load_test_data_confirm) + replaceWarning,
                confirmLabel = stringResource(Res.string.action_load),
                onConfirm = {
                    pendingAction = null
                    viewModel.loadTestData { message(Res.string.load_test_data_done) }
                },
                onDismiss = { pendingAction = null },
            )
            PendingAction.DeleteAll -> ConfirmDialog(
                title = stringResource(Res.string.delete_all_data),
                text = stringResource(Res.string.delete_all_data_confirm) + replaceWarning,
                confirmLabel = stringResource(Res.string.action_delete),
                destructive = true,
                onConfirm = {
                    pendingAction = null
                    viewModel.deleteAllData { message(Res.string.delete_all_data_done) }
                },
                onDismiss = { pendingAction = null },
            )
            PendingAction.Import -> ConfirmDialog(
                title = stringResource(Res.string.import_backup),
                text = stringResource(Res.string.import_confirm) + replaceWarning,
                confirmLabel = stringResource(Res.string.action_import),
                onConfirm = {
                    val text = pendingImportText
                    pendingAction = null
                    pendingImportText = null
                    if (text != null) {
                        viewModel.importBackup(text) { result ->
                            result.fold(
                                onSuccess = {
                                    message(Res.string.import_done, it.entities, it.connections)
                                },
                                onFailure = { message(Res.string.import_invalid) },
                            )
                        }
                    }
                },
                onDismiss = {
                    pendingAction = null
                    pendingImportText = null
                },
            )
            PendingAction.Disconnect -> ConfirmDialog(
                title = stringResource(Res.string.action_disconnect),
                text = stringResource(Res.string.sync_disconnect_confirm),
                confirmLabel = stringResource(Res.string.action_disconnect),
                onConfirm = {
                    pendingAction = null
                    syncViewModel.disconnect()
                },
                onDismiss = { pendingAction = null },
            )
            null -> Unit
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text = text, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun SettingsButton(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit,
    destructive: Boolean = false,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = if (destructive) {
            ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
        } else {
            ButtonDefaults.outlinedButtonColors()
        },
    ) {
        Icon(imageVector = icon, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(text = text, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = if (destructive) {
                    ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                } else {
                    ButtonDefaults.textButtonColors()
                },
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.action_cancel))
            }
        },
    )
}
