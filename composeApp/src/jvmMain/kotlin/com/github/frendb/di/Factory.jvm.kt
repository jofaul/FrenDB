package com.github.frendb.di

import androidx.room.Room
import com.github.frendb.db.AppDatabase
import com.github.frendb.network.FrenDbApi
import java.io.File

actual class Factory {

    actual fun createRoomDatabase(): AppDatabase {
        val dbFile = File("./db/", "my_room.db")
        return Room.databaseBuilder<AppDatabase>(
            name = dbFile.absolutePath,
        ).build()
    }

    actual fun createApi(): FrenDbApi = commonCreateApi()
}