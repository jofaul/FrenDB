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
import androidx.compose.runtime.LaunchedEffect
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
import kotlin.uuid.Uuid

@Composable
fun EditDialog(
    entityId: Uuid,
    onClickBack: () -> Unit,
    modifier: Modifier = Modifier,
    backGuards: BackGuardRegistry? = null,
    viewModel: MainViewModel = viewModel(
        factory = LocalAppContainer.current.mainViewModelFactory,
    ),
) {
    val topAppBarScrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val entityTypes by viewModel.entityTypes.collectAsState()
    val mapState by viewModel.mapScreenUiState.collectAsState()
    var showDiscardDialog by remember { mutableStateOf(false) }
    val dirtyState = remember { mutableStateOf(false) }

    // Always edited from the current DB state, not a navigation snapshot.
    val entity = mapState.entities.find { it.id == entityId }

    // The entity may have been deleted elsewhere; close instead of editing a ghost.
    LaunchedEffect(mapState.isLoaded, mapState.entities, entityId) {
        if (mapState.isLoaded && entity == null) {
            dirtyState.value = false
            onClickBack()
        }
    }

    // Existing connections for this entity
    val existingRelations = entity?.let { e ->
        mapState.connections.filter { it.entityA == e.id || it.entityB == e.id }
    } ?: emptyList()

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
                title = {
                    Text(text = stringResource(Res.string.title_edit, entity?.name ?: ""))
                },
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
        if (entity != null) {
            EntityFormContent(
                initialName = entity.name,
                initialType = entity.type,
                initialDetails = entity.details ?: "",
                existingRelations = existingRelations,
                selfEntityId = entity.id,
                allEntities = mapState.entities,
                entityTypes = entityTypes,
                onSave = { name, type, details, relationsToAdd, connectionsToUpdate, connectionsToRemove ->
                    viewModel.updateEntityWithRelations(
                        entity = entity,
                        name = name,
                        type = type,
                        details = details,
                        relationsToAdd = relationsToAdd,
                        connectionsToUpdate = connectionsToUpdate,
                        connectionsToRemove = connectionsToRemove,
                    )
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
        }

        if (showDiscardDialog) {
            DiscardChangesDialog(
                onDiscard = {
                    showDiscardDialog = false
                    dirtyState.value = false
                    onClickBack()
                },
                onKeepEditing = { showDiscardDialog = false },
            )
        }
    }
}
