package com.github.frendb.ui.components

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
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
import com.github.frendb.R
import com.github.frendb.model.Entity
import kotlinx.coroutines.launch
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
    // One ViewModel for the whole app, owned by the activity: writes started
    // from a screen must survive that screen being popped off the back stack.
    val viewModel: MainViewModel = viewModel(
        factory = LocalAppContainer.current.mainViewModelFactory,
    )
    val snackbarHostState = remember { SnackbarHostState() }
    val appScope = rememberCoroutineScope()
    val resources = LocalResources.current
    var pendingDelete by remember { mutableStateOf<Entity?>(null) }
    // Back interceptors of screens with unsaved changes, by their key.
    val backGuards = remember { mutableStateMapOf<NavKey, () -> Unit>() }
    fun guardsFor(key: NavKey) = BackGuardRegistry { guard ->
        if (guard == null) backGuards.remove(key) else backGuards[key] = guard
    }

    /** Pops [key] if it is on top; repeated calls (e.g. back + auto-close) never pop more. */
    fun pop(key: NavKey) {
        if (backStack.size > 1 && backStack.lastOrNull() == key) backStack.removeLastOrNull()
    }

    fun push(key: NavKey) {
        if (backStack.lastOrNull() != key) backStack.add(key)
    }

    fun confirmDelete(entity: Entity) {
        viewModel.deleteEntityWithUndo(entity) {
            appScope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                val result = snackbarHostState.showSnackbar(
                    message = resources.getString(R.string.deleted, entity.name),
                    actionLabel = resources.getString(R.string.undo),
                    withDismissAction = true,
                    duration = SnackbarDuration.Long,
                )
                if (result == SnackbarResult.ActionPerformed) viewModel.undoDelete()
            }
        }
    }

    // Map and List are tabs of the bottom bar: switch with a quick crossfade
    // instead of the default push animation.
    val tabTransition = remember {
        NavDisplay.transitionSpec { fadeIn(tween(150)) togetherWith fadeOut(tween(150)) } +
            NavDisplay.popTransitionSpec { fadeIn(tween(150)) togetherWith fadeOut(tween(150)) }
    }

    val entryProvider = entryProvider<NavKey>(
        { key -> NavEntry(key) { } },
        {
            entry<MapScreenKey>(metadata = tabTransition) {
                MapScreen(
                    onListClick = {
                        // Map stays the root; List is pushed once, never duplicated.
                        backStack.removeIf { it is ListScreenKey }
                        backStack.add(ListScreenKey)
                    },
                    onSettingsClick = { push(SettingsScreenKey) },
                    onAddClick = { push(AddDialogKey) },
                    onEntityClick = { push(DetailsScreenKey(it.id)) },
                    onEditClick = { push(EditDialogKey(it.id)) },
                    onDeleteClick = { pendingDelete = it },
                    snackbarHostState = snackbarHostState,
                    viewModel = viewModel,
                )
            }
            entry<ListScreenKey>(metadata = tabTransition) {
                ListScreen(
                    onMapClick = {
                        // Removes List and reveals the Map root; no duplicates accumulate.
                        backStack.removeIf { it is ListScreenKey }
                    },
                    onSettingsClick = { push(SettingsScreenKey) },
                    onAddClick = { push(AddDialogKey) },
                    onEntityClick = { push(DetailsScreenKey(it.id)) },
                    onEditClick = { push(EditDialogKey(it.id)) },
                    onDeleteClick = { pendingDelete = it },
                    snackbarHostState = snackbarHostState,
                    viewModel = viewModel,
                )
            }
            entry<SettingsScreenKey> { key ->
                SettingsScreen(
                    onClickBack = { pop(key) },
                    snackbarHostState = snackbarHostState,
                    viewModel = viewModel,
                )
            }
            entry<EditDialogKey> { key ->
                EditDialog(
                    entityId = key.entityId,
                    onClickBack = { pop(key) },
                    backGuards = remember(key) { guardsFor(key) },
                    viewModel = viewModel,
                )
            }
            entry<DetailsScreenKey> { key ->
                DetailsDialog(
                    entityId = key.entityId,
                    onClickBack = { pop(key) },
                    onEntityClick = { relatedEntity -> push(DetailsScreenKey(relatedEntity.id)) },
                    onEditClick = { entityToEdit -> push(EditDialogKey(entityToEdit.id)) },
                    onDeleteClick = { pendingDelete = it },
                    snackbarHostState = snackbarHostState,
                    viewModel = viewModel,
                )
            }
            entry<AddDialogKey> { key ->
                AddDialog(
                    onClickBack = { pop(key) },
                    backGuards = remember(key) { guardsFor(key) },
                    viewModel = viewModel,
                )
            }
        }
    )

    NavDisplay(
        backStack = backStack,
        onBack = {
            val guard = backStack.lastOrNull()?.let { backGuards[it] }
            when {
                guard != null -> guard()
                backStack.size > 1 -> backStack.removeLastOrNull()
            }
        },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        sceneStrategies = listOf(SinglePaneSceneStrategy()),
        entryProvider = entryProvider,
    )

    pendingDelete?.let { entity ->
        DeleteDialog(
            entity = entity,
            onDismissRequest = { pendingDelete = null },
            onConfirmation = {
                pendingDelete = null
                confirmDelete(it)
            },
        )
    }
}
