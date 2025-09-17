package com.github.frendb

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
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entry
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSavedStateNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.navigation3.ui.rememberSceneSetupNavEntryDecorator
import com.github.frendb.di.AppContainer
import com.github.frendb.di.Factory
import com.github.frendb.model.User
import com.github.frendb.ui.components.AddScreen
import com.github.frendb.ui.components.DetailsScreen
import com.github.frendb.ui.components.EditScreen
import com.github.frendb.ui.components.ListScreen
import com.github.frendb.ui.components.MapScreen
import com.github.frendb.ui.components.SettingsScreen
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
data object AddScreenKey : NavKey

@Serializable
data class EditScreenKey(val id: Uuid) : NavKey

@Serializable
data class DetailsScreenKey(val id: Uuid) : NavKey

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = AppContainer(
            user = User(name = "jonathan", id = Uuid.parse("536990ad-ffff-47b2-b6d3-b69dcb50fb6d")),
            factory = Factory(this.application)
        )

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

    NavDisplay(
        backStack = backStack,
        entryDecorators = listOf(
            rememberSceneSetupNavEntryDecorator(),
            rememberSavedStateNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        onBack = { keysToRemove -> repeat(keysToRemove) { backStack.removeLastOrNull() } },
        entryProvider = entryProvider {
            entry<MapScreenKey> {
                MapScreen(
                    onMapClick = {},
                    onListClick = {
                        backStack.add(ListScreenKey)
                    },
                    onSettingsClick = {
                        backStack.add(SettingsScreenKey)
                    },
                    onAddClick = {
                        backStack.add(AddScreenKey)
                    },
                    onEditClick = {
                        backStack.add(EditScreenKey(it.id))
                    },
                    onEntityClick = {
                        backStack.add(DetailsScreenKey(it.id))
                    }
                )
            }
            entry<ListScreenKey> {
                ListScreen(
                    onMapClick = {
                        backStack.removeIf { it is ListScreenKey }
                        backStack.add(MapScreenKey)
                    },
                    onListClick = {},
                    onSettingsClick = {
                        backStack.add(SettingsScreenKey)
                    },
                    onAddClick = {
                        backStack.add(AddScreenKey)
                    },
                    onEditClick = {
                        backStack.add(EditScreenKey(it.id))
                    },
                    onEntityClick = {
                        backStack.add(DetailsScreenKey(it.id))
                    }
                )
            }
            entry<SettingsScreenKey> {
                SettingsScreen(
                    onClickBack = {
                        backStack.removeIf { it is SettingsScreenKey }
                    }
                )
            }
            entry<EditScreenKey> { entity ->
                EditScreen(
                    id = entity.id,
                    onClickBack = {
                        backStack.removeIf { it is EditScreenKey }
                    }
                )
            }
            entry<DetailsScreenKey> { entity ->
                DetailsScreen(
                    id = entity.id,
                    onClickBack = {
                        backStack.removeIf { it is DetailsScreenKey }
                    }
                )
            }
            entry<AddScreenKey> {
                AddScreen(
                    onClickBack = {
                        backStack.removeIf { it is AddScreenKey }
                    }
                )
            }
        },
    )
}