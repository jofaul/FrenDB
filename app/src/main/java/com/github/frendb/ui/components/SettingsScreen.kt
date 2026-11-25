package com.github.frendb.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.ExposedDropdownMenu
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.frendb.AddTypeResult
import com.github.frendb.DEFAULT_ENTITY_TYPES
import com.github.frendb.LocalAppContainer
import com.github.frendb.R
import com.github.frendb.viewmodel.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** Confirmation dialogs the settings screen can show. */
private enum class PendingAction { LoadTestData, DeleteAll, Import }

@Composable
fun SettingsScreen(
    onClickBack: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    viewModel: MainViewModel = viewModel(
        factory = LocalAppContainer.current.mainViewModelFactory,
    ),
) {
    val topAppBarScrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val resources = LocalResources.current

    val currentUserId by viewModel.currentUserId.collectAsState()
    val personEntities by viewModel.personEntities.collectAsState()
    val entityTypes by viewModel.entityTypes.collectAsState()
    val listState by viewModel.listScreenUiState.collectAsState()
    var userPickerExpanded by remember { mutableStateOf(false) }
    var pendingAction by remember { mutableStateOf<PendingAction?>(null) }
    var pendingImportText by remember { mutableStateOf<String?>(null) }
    var newTypeName by rememberSaveable { mutableStateOf("") }
    var newTypeError by remember { mutableStateOf<String?>(null) }

    val selectedUserName = personEntities.find { it.id == currentUserId }?.name
    val usage = remember(listState.entities) { listState.entities.groupingBy { it.type }.eachCount() }

    fun message(text: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(text)
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        viewModel.exportBackup { text ->
            scope.launch {
                val ok = text != null && withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri, "wt")?.use {
                            it.write(text.toByteArray(Charsets.UTF_8))
                        } != null
                    }.getOrDefault(false)
                }
                message(resources.getString(if (ok) R.string.export_done else R.string.export_failed))
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
                }.getOrNull()
            }
            if (text == null) {
                message(resources.getString(R.string.import_failed))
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
                    Text(text = stringResource(R.string.title_settings))
                },
                navigationIcon = {
                    IconButton(onClick = onClickBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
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
            SectionTitle(stringResource(R.string.label_current_user))
            Text(
                text = stringResource(R.string.current_user_hint),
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
                    placeholder = { Text(stringResource(R.string.no_user_selected)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                )
                ExposedDropdownMenu(
                    expanded = userPickerExpanded,
                    onDismissRequest = { userPickerExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.no_user_selected)) },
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
            SectionTitle(stringResource(R.string.section_entity_types))
            entityTypes.forEach { type ->
                val count = usage[type.name] ?: 0
                val builtIn = DEFAULT_ENTITY_TYPES.any { it.name == type.name }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    EntityTypeBadge(type = type.name)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(type.name, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = pluralStringResource(R.plurals.type_usage_count, count, count),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!builtIn) {
                        IconButton(
                            enabled = count == 0,
                            onClick = {
                                viewModel.deleteEntityType(type) { deleted ->
                                    if (!deleted) message(resources.getString(R.string.type_in_use))
                                }
                            },
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.action_delete))
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newTypeName,
                    onValueChange = { newTypeName = it; newTypeError = null },
                    label = { Text(stringResource(R.string.label_new_type)) },
                    singleLine = true,
                    isError = newTypeError != null,
                    supportingText = newTypeError?.let { { Text(it) } },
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
                                    newTypeError = resources.getString(R.string.error_type_exists)
                                AddTypeResult.Blank ->
                                    newTypeError = resources.getString(R.string.error_name_required)
                            }
                        }
                    },
                ) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.action_add))
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            // --- Data ---
            SectionTitle(stringResource(R.string.section_data))
            Text(
                text = stringResource(R.string.data_offline_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SettingsButton(
                icon = Icons.Default.Download,
                text = stringResource(R.string.export_backup),
                onClick = { exportLauncher.launch("frendb-backup-${LocalDate.now()}.json") },
            )
            SettingsButton(
                icon = Icons.Default.Upload,
                text = stringResource(R.string.import_backup),
                onClick = { importLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
            )
            SettingsButton(
                icon = Icons.Default.Science,
                text = stringResource(R.string.load_test_data),
                onClick = { pendingAction = PendingAction.LoadTestData },
            )
            SettingsButton(
                icon = Icons.Default.DeleteForever,
                text = stringResource(R.string.delete_all_data),
                destructive = true,
                onClick = { pendingAction = PendingAction.DeleteAll },
            )
        }

        when (pendingAction) {
            PendingAction.LoadTestData -> ConfirmDialog(
                title = stringResource(R.string.load_test_data),
                text = stringResource(R.string.load_test_data_confirm),
                confirmLabel = stringResource(R.string.action_load),
                onConfirm = {
                    pendingAction = null
                    viewModel.loadTestData { message(resources.getString(R.string.load_test_data_done)) }
                },
                onDismiss = { pendingAction = null },
            )
            PendingAction.DeleteAll -> ConfirmDialog(
                title = stringResource(R.string.delete_all_data),
                text = stringResource(R.string.delete_all_data_confirm),
                confirmLabel = stringResource(R.string.action_delete),
                destructive = true,
                onConfirm = {
                    pendingAction = null
                    viewModel.deleteAllData { message(resources.getString(R.string.delete_all_data_done)) }
                },
                onDismiss = { pendingAction = null },
            )
            PendingAction.Import -> ConfirmDialog(
                title = stringResource(R.string.import_backup),
                text = stringResource(R.string.import_confirm),
                confirmLabel = stringResource(R.string.action_import),
                onConfirm = {
                    val text = pendingImportText
                    pendingAction = null
                    pendingImportText = null
                    if (text != null) {
                        viewModel.importBackup(text) { result ->
                            result.fold(
                                onSuccess = {
                                    message(resources.getString(R.string.import_done, it.entities, it.connections))
                                },
                                onFailure = { message(resources.getString(R.string.import_invalid)) },
                            )
                        }
                    }
                },
                onDismiss = {
                    pendingAction = null
                    pendingImportText = null
                },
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
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}
