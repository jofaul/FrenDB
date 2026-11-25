package com.github.frendb.ui.components

import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import org.jetbrains.compose.resources.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.frendb.LocalAppContainer
import com.github.frendb.resources.*
import com.github.frendb.viewmodel.MainViewModel

@Composable
fun AddDialog(
    onClickBack: () -> Unit,
    modifier: Modifier = Modifier,
    backGuards: BackGuardRegistry? = null,
    viewModel: MainViewModel = viewModel(
        factory = LocalAppContainer.current.mainViewModelFactory,
    ),
) {
    val topAppBarScrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val entityTypes by viewModel.entityTypes.collectAsState()
    val allEntities by viewModel.listScreenUiState.collectAsState()
    var showDiscardDialog by remember { mutableStateOf(false) }
    val dirtyState = remember { mutableStateOf(false) }

    fun handleBack() {
        if (dirtyState.value) {
            showDiscardDialog = true
        } else {
            onClickBack()
        }
    }

    // System back / predictive back must ask before throwing edits away, too.
    UnsavedChangesBackHandler(backGuards, enabled = dirtyState.value) { handleBack() }

    Scaffold(
        topBar = {
            TopAppBar(
                scrollBehavior = topAppBarScrollBehavior,
                title = { Text(text = stringResource(Res.string.title_add_entity)) },
                navigationIcon = {
                    IconButton(onClick = { handleBack() }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(Res.string.action_back),
                        )
                    }
                },
            )
        },
    ) { paddingValues ->
        EntityFormContent(
            initialName = "",
            initialType = null,
            initialDetails = "",
            existingRelations = emptyList(),
            selfEntityId = null,
            allEntities = allEntities.entities,
            entityTypes = entityTypes,
            onSave = { name, type, details, relations, _, _ ->
                viewModel.addEntityWithRelations(name, type, details, relations)
                onClickBack()
            },
            onBack = { handleBack() },
            dirtyState = dirtyState,
            modifier = modifier
                .nestedScroll(topAppBarScrollBehavior.nestedScrollConnection)
                .padding(paddingValues)
                .consumeWindowInsets(paddingValues)
                .imePadding(),
        )

        if (showDiscardDialog) {
            DiscardChangesDialog(
                onDiscard = {
                    showDiscardDialog = false
                    onClickBack()
                },
                onKeepEditing = { showDiscardDialog = false },
            )
        }
    }
}
