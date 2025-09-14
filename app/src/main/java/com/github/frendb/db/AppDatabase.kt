package com.github.frendb.db

import androidx.room.Database
import androidx.room.RoomDatabase
import com.github.frendb.model.Connection
import com.github.frendb.model.DuplicateEntity
import com.github.frendb.model.Entity
import com.github.frendb.model.EntityType
import com.github.frendb.model.User

@Database(entities = [User::class, EntityType::class, Entity::class, Connection::class, DuplicateEntity::class], version = 1)
abstract class AppDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun entityDao(): EntityDao
    abstract fun entityTypeDao(): EntityTypeDao
    abstract fun connectionDao(): ConnectionDao
    abstract fun debugDao(): DebugDao
}

internal const val DATABASE_NAME = "frendb.db"
