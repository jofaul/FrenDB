package com.github.frendb

import android.content.Context
import androidx.room3.Room
import com.github.frendb.db.AppDatabase
import com.github.frendb.db.DATABASE_NAME
import androidx.sqlite.driver.AndroidSQLiteDriver
import kotlinx.coroutines.Dispatchers
import com.github.frendb.di.PlatformDependencies
import com.russhwolf.settings.SharedPreferencesSettings

/**
 * Android dependencies. The database file and the preferences file keep the names the
 * Android-only app used, so existing installs keep their data.
 */
fun androidPlatformDependencies(context: Context): PlatformDependencies {
    val app = context.applicationContext
    val dbFile = app.getDatabasePath(DATABASE_NAME)
    return PlatformDependencies(
        databaseBuilder = Room.databaseBuilder<AppDatabase>(context = app, name = dbFile.absolutePath)
            // The system SQLite, as the Android-only app (Room 2) used.
            .setDriver(AndroidSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO),
        settings = SharedPreferencesSettings(app.getSharedPreferences("frendb_prefs", Context.MODE_PRIVATE)),
    )
}
