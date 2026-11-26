package com.github.frendb

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.github.frendb.di.AppContainer
import com.github.frendb.ui.FrenDBApp

fun main() {
    val container = AppContainer(desktopPlatformDependencies())
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = "FrenDB",
            state = rememberWindowState(width = 1100.dp, height = 800.dp),
        ) {
            FrenDBApp(container)
        }
    }
}
