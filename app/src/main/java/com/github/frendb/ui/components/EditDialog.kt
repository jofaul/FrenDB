package com.github.frendb.ui.components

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
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import com.github.frendb.LocalAppContainer
import com.github.frendb.R
import com.github.frendb.model.Entity
import com.github.frendb.viewmodel.MainViewModel

@Composable
fun EditDialog(
    entity: Entity,
    onClickBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MainViewModel = viewModel(
        factory = LocalAppContainer.current.mainViewModelFactory,
    ),
) {
    val topAppBarScrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val entityTypes by viewModel.entityTypes.collectAsState()
    val mapState by viewModel.mapScreenUiState.collectAsState()
    var showDiscardDialog by remember { mutableStateOf(false) }
    val dirtyState = remember { androidx.compose.runtime.mutableStateOf(false) }

    // Existing connections for this entity
    val existingRelations = mapState.connections.filter {
        it.entityA == entity.id || it.entityB == entity.id
    }

    fun handleBack() {
        if (dirtyState.value) {
            showDiscardDialog = true
        } else {
            onClickBack()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                scrollBehavior = topAppBarScrollBehavior,
                title = { Text(text = stringResource(R.string.title_edit, entity.name)) },
                navigationIcon = {
                    IconButton(onClick = { handleBack() }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
            )
        },
    ) { paddingValues ->
        EntityFormContent(
            initialName = entity.name,
            initialType = entity.type,
            initialDetails = entity.details ?: "",
            existingRelations = existingRelations,
            selfEntityId = entity.id,
            allEntities = mapState.entities,
            entityTypes = entityTypes,
            onSave = { name, type, details, relationsToAdd, connectionsToRemove ->
                viewModel.updateEntityWithRelations(
                    entity = entity,
                    name = name,
                    type = type,
                    details = details,
                    relationsToAdd = relationsToAdd,
                    connectionsToRemove = connectionsToRemove,
                )
                onClickBack()
            },
            onBack = { handleBack() },
            dirtyState = dirtyState,
            modifier = modifier
                .nestedScroll(topAppBarScrollBehavior.nestedScrollConnection)
                .padding(paddingValues),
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
