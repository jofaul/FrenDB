package com.github.frendb

import androidx.compose.runtime.staticCompositionLocalOf
import com.github.frendb.di.AppContainer

/**
 * Allows retrieving the AppContainer, which represents a DI graph everywhere from a composable.
 * Because the [AppContainer] is effectively a singleton, we can use static composition local,
 * because it won't change during the app execution.
 */
val LocalAppContainer =
    staticCompositionLocalOf<AppContainer> { error("No AppContainer provided!") }
