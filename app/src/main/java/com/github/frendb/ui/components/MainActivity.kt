package com.github.frendb.ui.components

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.ui.NavDisplay
import com.github.frendb.App
import com.github.frendb.LocalAppContainer
import com.github.frendb.viewmodel.MainViewModel
import com.github.frendb.ui.theme.FrenDBTheme
import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

@Serializable
data object MapScreenKey : NavKey

@Serializable
data object ListScreenKey : NavKey

@Serializable
data object SettingsScreenKey : NavKey

@Serializable
data object AddDialogKey : NavKey

@Serializable
data class EditDialogKey(val entityId: Uuid) : NavKey

@Serializable
data class DeleteDialogKey(val entityId: Uuid) : NavKey

@Serializable
data class DetailsScreenKey(val entityId: Uuid) : NavKey

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as App).container

        setContent {
            CompositionLocalProvider(
                LocalAppContainer provides container,
            ) {
                FrenDBTheme {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background,
                    ) {
                        NavApp()
                    }
                }
            }
        }
    }
}

@Composable
fun NavApp() {
    val backStack = rememberNavBackStack(MapScreenKey)

    val entryProvider = entryProvider<NavKey>(
        { key -> NavEntry(key) { } },
        {
            entry<MapScreenKey> {
                MapScreen(
                    onListClick = {
                        // Map stays the root; List is pushed once, never duplicated.
                        backStack.removeIf { it is ListScreenKey }
                        backStack.add(ListScreenKey)
                    },
                    onSettingsClick = {
                        backStack.add(SettingsScreenKey)
                    },
                    onAddClick = {
                        backStack.add(AddDialogKey)
                    },
                    onEntityClick = {
                        backStack.add(DetailsScreenKey(it.id))
                    },
                    onEditClick = {
                        backStack.add(EditDialogKey(it.id))
                    },
                    onDeleteClick = {
                        backStack.add(DeleteDialogKey(it.id))
                    },
                )
            }
            entry<ListScreenKey> {
                ListScreen(
                    onMapClick = {
                        // Removes List and reveals the Map root; no duplicates accumulate.
                        backStack.removeIf { it is ListScreenKey }
                    },
                    onSettingsClick = {
                        backStack.add(SettingsScreenKey)
                    },
                    onAddClick = {
                        backStack.add(AddDialogKey)
                    },
                    onEntityClick = {
                        backStack.add(DetailsScreenKey(it.id))
                    },
                    onEditClick = {
                        backStack.add(EditDialogKey(it.id))
                    },
                )
            }
            entry<SettingsScreenKey> {
                SettingsScreen(
                    onClickBack = {
                        backStack.removeIf { it is SettingsScreenKey }
                    }
                )
            }
            entry<EditDialogKey> {
                EditDialog(
                    entityId = it.entityId,
                    onClickBack = {
                        backStack.removeIf { key -> key is EditDialogKey && key.entityId == it.entityId }
                    }
                )
            }
            entry<DetailsScreenKey> {
                DetailsDialog(
                    entityId = it.entityId,
                    onClickBack = {
                        backStack.removeIf { key -> key is DetailsScreenKey && key.entityId == it.entityId }
                    },
                    onEntityClick = { relatedEntity ->
                        backStack.add(DetailsScreenKey(relatedEntity.id))
                    },
                    onEditClick = { entityToEdit ->
                        backStack.add(EditDialogKey(entityToEdit.id))
                    },
                )
            }
            entry<AddDialogKey> {
                AddDialog(
                    onClickBack = {
                        backStack.removeIf { it is AddDialogKey }
                    }
                )
            }
            entry<DeleteDialogKey> { key ->
                val viewModel: MainViewModel = viewModel(
                    factory = LocalAppContainer.current.mainViewModelFactory,
                )
                val mapState by viewModel.mapScreenUiState.collectAsState()
                val entity = mapState.entities.find { it.id == key.entityId }

                // The entity may already be gone (or not loaded yet); only dismiss once
                // we know it is really missing.
                LaunchedEffect(mapState.entities, key.entityId) {
                    if (mapState.entities.isNotEmpty() && entity == null) {
                        backStack.removeIf { it is DeleteDialogKey && it.entityId == key.entityId }
                    }
                }

                if (entity != null) {
                    DeleteDialog(
                        entity = entity,
                        onDismissRequest = {
                            backStack.removeIf { it is DeleteDialogKey && it.entityId == key.entityId }
                        },
                        onConfirmation = {
                            viewModel.deleteEntityWithUndo(it) {}
                            backStack.removeIf { it is DeleteDialogKey && it.entityId == key.entityId }
                        },
                    )
                }
            }
        }
    )

    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeLastOrNull() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        sceneStrategies = listOf(SinglePaneSceneStrategy()),
        entryProvider = entryProvider,
    )
}
