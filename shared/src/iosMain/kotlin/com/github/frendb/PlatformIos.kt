package com.github.frendb

import androidx.compose.ui.window.ComposeUIViewController
import androidx.room3.Room
import com.github.frendb.db.AppDatabase
import com.github.frendb.db.DATABASE_NAME
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import com.github.frendb.di.AppContainer
import com.github.frendb.di.PlatformDependencies
import com.github.frendb.ui.FrenDBApp
import com.russhwolf.settings.NSUserDefaultsSettings
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSURL
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUserDomainMask
import platform.UIKit.UIViewController

@OptIn(ExperimentalForeignApi::class)
private fun documentDirectory(): String {
    val url: NSURL? = NSFileManager.defaultManager.URLForDirectory(
        directory = NSDocumentDirectory,
        inDomain = NSUserDomainMask,
        appropriateForURL = null,
        create = true,
        error = null,
    )
    return requireNotNull(url?.path) { "No documents directory" }
}

fun iosPlatformDependencies(): PlatformDependencies = PlatformDependencies(
    databaseBuilder = Room.databaseBuilder<AppDatabase>(name = "${documentDirectory()}/$DATABASE_NAME")
        .setDriver(BundledSQLiteDriver())
        .setQueryCoroutineContext(Dispatchers.IO),
    settings = NSUserDefaultsSettings(NSUserDefaults.standardUserDefaults),
)

private val iosContainer by lazy { AppContainer(iosPlatformDependencies()) }

/** Entry point used by the Xcode project (see iosApp/). */
@Suppress("FunctionName", "unused")
fun MainViewController(): UIViewController = ComposeUIViewController { FrenDBApp(iosContainer) }
