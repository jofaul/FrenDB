package com.github.frendb.db

fun getDatabaseBuilder(): RoomDatabase.Builder<AppDatabase> {
    // this is a temporary file location for JVM, you might want to change it
    val dbFile = File("./db/", "my_room.db")
    return Room.databaseBuilder<AppDatabase>(
        name = dbFile.absolutePath,
    )
}