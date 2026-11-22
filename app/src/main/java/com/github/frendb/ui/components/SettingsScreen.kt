package com.github.frendb.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.frendb.LocalAppContainer
import com.github.frendb.R
import com.github.frendb.viewmodel.MainViewModel
import kotlinx.coroutines.launch
import kotlin.uuid.Uuid

@Composable
fun SettingsScreen(
    onClickBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MainViewModel = viewModel(
        factory = LocalAppContainer.current.mainViewModelFactory,
    ),
) {
    val topAppBarScrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val showConfirmDialog = remember { mutableStateOf(false) }

    val currentUserId by viewModel.currentUserId.collectAsState()
    val personEntities by viewModel.personEntities.collectAsState()
    var userPickerExpanded by remember { mutableStateOf(false) }

    val selectedUserName = personEntities.find { it.id == currentUserId }?.name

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
                            contentDescription = "Back"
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            // Current user picker
            Text(
                text = stringResource(R.string.label_current_user),
                style = MaterialTheme.typography.titleMedium,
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
                    personEntities.forEach { person ->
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

            // Reset test data button
            Button(
                onClick = { showConfirmDialog.value = true }
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = null,
                )
                Text(
                    text = stringResource(R.string.reset_test_data),
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }

        if (showConfirmDialog.value) {
            AlertDialog(
                onDismissRequest = { showConfirmDialog.value = false },
                title = { Text(text = stringResource(R.string.reset_test_data)) },
                text = { Text(text = stringResource(R.string.reset_test_data_confirm)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showConfirmDialog.value = false
                            viewModel.resetTestData {
                                scope.launch {
                                    snackbarHostState.showSnackbar(
                                        message = context.getString(R.string.reset_done),
                                        duration = SnackbarDuration.Short,
                                    )
                                }
                            }
                        }
                    ) {
                        Text(text = stringResource(R.string.action_reset))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showConfirmDialog.value = false }) {
                        Text(text = stringResource(R.string.action_cancel))
                    }
                }
            )
        }
    }
}
