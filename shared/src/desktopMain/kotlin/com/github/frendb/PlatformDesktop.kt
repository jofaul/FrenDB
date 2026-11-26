package com.github.frendb

import androidx.room3.Room
import com.github.frendb.db.AppDatabase
import com.github.frendb.db.DATABASE_NAME
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import com.github.frendb.di.PlatformDependencies
import com.russhwolf.settings.PreferencesSettings
import java.io.File
import java.util.prefs.Preferences

/** Where the desktop app keeps its database: `~/.frendb`, or `FRENDB_DATA_DIR` if set. */
fun desktopDataDir(): File =
    (System.getenv("FRENDB_DATA_DIR")?.let(::File) ?: File(System.getProperty("user.home"), ".frendb"))
        .apply { mkdirs() }

fun desktopPlatformDependencies(dataDir: File = desktopDataDir()): PlatformDependencies =
    PlatformDependencies(
        databaseBuilder = Room.databaseBuilder<AppDatabase>(name = File(dataDir, DATABASE_NAME).absolutePath)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO),
        settings = PreferencesSettings(Preferences.userRoot().node("com/github/frendb")),
    )
