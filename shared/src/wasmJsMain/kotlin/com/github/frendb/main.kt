package com.github.frendb

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import androidx.room3.Room
import androidx.sqlite.driver.web.WebWorkerSQLiteDriver
import com.github.frendb.db.AppDatabase
import com.github.frendb.db.DATABASE_NAME
import com.github.frendb.di.AppContainer
import com.github.frendb.di.PlatformDependencies
import com.github.frendb.ui.FrenDBApp
import com.russhwolf.settings.StorageSettings
import kotlinx.browser.document
import org.w3c.dom.Worker

/**
 * The SQLite WASM worker from the :sqliteWebWorker npm module. Written as
 * `new Worker(new URL(..., import.meta.url))` so webpack bundles the worker.
 */
private fun createSqliteWorker(): Worker =
    js("""new Worker(new URL("sqlite-wasm-worker/worker.js", import.meta.url), { type: "module" })""")

fun webPlatformDependencies(): PlatformDependencies = PlatformDependencies(
    databaseBuilder = Room.databaseBuilder<AppDatabase>(name = DATABASE_NAME)
        .setDriver(WebWorkerSQLiteDriver(createSqliteWorker())),
    settings = StorageSettings(),
)

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    val container = AppContainer(webPlatformDependencies())
    ComposeViewport(document.body!!) {
        FrenDBApp(container)
    }
}
