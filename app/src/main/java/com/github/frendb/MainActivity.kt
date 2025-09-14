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
import com.github.frendb.ui.components.StartScreen
import com.github.frendb.ui.theme.FrenDBTheme
import kotlinx.serialization.Serializable


@Serializable
data object StartScreenKey : NavKey

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = AppContainer(
            user = User(name = "jonathan"),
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
    val backStack = rememberNavBackStack(StartScreenKey)

    NavDisplay(
        backStack = backStack,
        entryDecorators = listOf(
            rememberSceneSetupNavEntryDecorator(),
            rememberSavedStateNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        onBack = { keysToRemove -> repeat(keysToRemove) { backStack.removeLastOrNull() } },
        entryProvider = entryProvider {
            entry<StartScreenKey> {
                StartScreen(
//                    onFruittieClick = {
//                        backStack.add(FruittieScreenKey(it.id))
//                    },
//                    onClickViewCart = {
//                        backStack.add(CartScreenKey)
//                    },
                )
            }
//            entry<FruittieScreenKey> { fruittie ->
//                FruittieScreen(
//                    fruittieId = fruittie.id,
//                    onNavBarBack = {
//                        backStack.removeIf { it is FruittieScreenKey }
//                    },
//                )
//            }
//            entry<CartScreenKey> {
//                CartScreen(
//                    onNavBarBack = {
//                        backStack.removeIf { it is CartScreenKey }
//                    },
//                )
//            }
        },
    )
}