package com.github.frendb.di

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.github.frendb.db.AppDatabase
import com.github.frendb.db.DATABASE_NAME

class Factory(
    private val app: Application,
) {

    fun createRoomDatabase(): AppDatabase {
        val dbFile = app.getDatabasePath(DATABASE_NAME)
        return Room
            .databaseBuilder<AppDatabase>(
                context = app,
                name = dbFile.absolutePath,
            )
            .build()
    }

    val prefs by lazy {
        app.getSharedPreferences("frendb_prefs", Context.MODE_PRIVATE)
    }
}
