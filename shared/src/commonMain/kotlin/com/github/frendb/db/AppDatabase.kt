package com.github.frendb.db

import androidx.room3.AutoMigration
import androidx.room3.ColumnTypeConverter
import androidx.room3.ColumnTypeConverters
import androidx.room3.ConstructedBy
import androidx.room3.Database
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import com.github.frendb.model.Connection
import com.github.frendb.model.DuplicateEntity
import com.github.frendb.model.Entity
import com.github.frendb.model.EntityType
import com.github.frendb.model.User
import com.github.frendb.sync.SyncOutboxDao
import com.github.frendb.sync.SyncOutboxEntry
import com.github.frendb.sync.SyncStateDao
import com.github.frendb.sync.SyncStateEntry
import kotlinx.datetime.LocalDate
import kotlin.uuid.Uuid

/**
 * Version history:
 * 1. Initial schema (Android-only app, Room 2).
 * 2. Sync preparation: `updated_at` on every data table, the `sync_outbox` change log and
 *    the `sync_state` key/value table.
 */
@Database(
    entities = [
        User::class,
        EntityType::class,
        Entity::class,
        Connection::class,
        DuplicateEntity::class,
        SyncOutboxEntry::class,
        SyncStateEntry::class,
    ],
    version = 2,
    autoMigrations = [AutoMigration(from = 1, to = 2)],
)
@ColumnTypeConverters(Converters::class)
@ConstructedBy(AppDatabaseConstructor::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun entityDao(): EntityDao
    abstract fun entityTypeDao(): EntityTypeDao
    abstract fun connectionDao(): ConnectionDao
    abstract fun debugDao(): DebugDao
    abstract fun syncOutboxDao(): SyncOutboxDao
    abstract fun syncStateDao(): SyncStateDao
}

// The Room compiler generates the `actual` implementations.
@Suppress("KotlinNoActualForExpect")
expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase> {
    override fun initialize(): AppDatabase
}

const val DATABASE_NAME = "frendb.db"

class Converters {
    @ColumnTypeConverter
    fun stringToUuid(value: String?): Uuid? = value?.let { Uuid.parse(it) }

    @ColumnTypeConverter
    fun uuidToString(uuid: Uuid?): String? = uuid?.toString()

    @ColumnTypeConverter
    fun stringToDate(value: String?): LocalDate? = value?.let { LocalDate.parse(it) }

    @ColumnTypeConverter
    fun dateToString(date: LocalDate?): String? = date?.toString()
}
