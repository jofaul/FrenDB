package com.github.frendb.ui.components

import android.annotation.SuppressLint
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.ui.NavDisplay
import com.github.frendb.LocalAppContainer
import com.github.frendb.di.AppContainer
import com.github.frendb.di.Factory
import com.github.frendb.model.Entity
import com.github.frendb.model.User
import com.github.frendb.ui.theme.FrenDBTheme
import kotlinx.coroutines.launch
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
data class EditDialogKey(val entity: Entity) : NavKey

@Serializable
data class DeleteDialogKey(val entity: Entity) : NavKey

@Serializable
data class DetailsScreenKey(val entity: Entity) : NavKey

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val factory = Factory(this.application)
        val user = User(name = "jonathan", id = Uuid.parse("536990ad-ffff-47b2-b6d3-b69dcb50fb6d"))
        val container = AppContainer(
            user = user,
            factory = factory
        )

        createTestData(factory, user, true)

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

    @SuppressLint("RestrictedApi")
    private fun createTestData(factory: Factory, user: User, deleteAll: Boolean = false) {
        val database = factory.createRoomDatabase()

        database.getCoroutineScope().launch {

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
                        backStack.add(ListScreenKey)
                    },
                    onSettingsClick = {
                        backStack.add(SettingsScreenKey)
                    },
                    onAddClick = {
                        backStack.add(AddDialogKey)
                    },
                    onEntityClick = {
                        backStack.add(DetailsScreenKey(it))
                    },
                    onEditClick = {
                        backStack.add(EditDialogKey(it))
                    },
                    onDeleteClick = {
                        backStack.add(DeleteDialogKey(it))
                    },
                )
            }
            entry<ListScreenKey> {
                ListScreen(
                    onMapClick = {
                        backStack.removeIf { it is ListScreenKey }
                        backStack.add(MapScreenKey)
                    },
                    onSettingsClick = {
                        backStack.add(SettingsScreenKey)
                    },
                    onAddClick = {
                        backStack.add(AddDialogKey)
                    },
                    onEntityClick = {
                        backStack.add(DetailsScreenKey(it))
                    },
                    onEditClick = {
                        backStack.add(EditDialogKey(it))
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
                    entity = it.entity,
                    onClickBack = {
                        backStack.removeIf { it is EditDialogKey }
                    }
                )
            }
            entry<DetailsScreenKey> {
                DetailsDialog(
                    entity = it.entity,
                    onClickBack = {
                        backStack.removeIf { it is DetailsScreenKey }
                    }
                )
            }
            entry<AddDialogKey> {
                AddDialog(
                    onClickBack = {
                        backStack.removeIf { it is AddDialogKey }
                    }
                )
            }
            entry<DeleteDialogKey> {
                DeleteDialog(
                    entity = it.entity,
                    onDismissRequest = {
                        backStack.removeIf { key -> key is DeleteDialogKey }
                    },
                    onConfirmation = {
                        backStack.removeIf { key -> key is DeleteDialogKey }
                    }
                )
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
