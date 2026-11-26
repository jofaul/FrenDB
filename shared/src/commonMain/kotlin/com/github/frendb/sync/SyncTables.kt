package com.github.frendb.sync

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

/** Kind of change recorded in the outbox. */
enum class SyncOperation {
    /** The row was inserted or updated; [SyncOutboxEntry.payload] holds its JSON. */
    UPSERT,

    /** The row was deleted; [SyncOutboxEntry.payload] holds its last known JSON. */
    DELETE,

    /**
     * All data was replaced (import, delete all, test data). Earlier entries are obsolete;
     * the sync engine pushes a full snapshot instead.
     */
    FULL_REPLACE,
}

/** Table names used in [SyncOutboxEntry.tableName]. They match the Room table names. */
object SyncTable {
    const val ENTITY = "entity"
    const val CONNECTION = "connection"
    const val ENTITY_TYPE = "entity_type"
    const val ALL = "*"
}

/**
 * A local change that has not been pushed to the server yet. Entries are written in the
 * same transaction as the change itself, so the outbox never misses or invents a change.
 */
@Entity(tableName = "sync_outbox")
data class SyncOutboxEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "table_name") val tableName: String,
    /** Primary key of the changed row (entity/connection id, or the type name). */
    @ColumnInfo(name = "row_key") val rowKey: String,
    @ColumnInfo(name = "op") val operation: SyncOperation,
    /** JSON of the row (see [SyncJson]); empty for [SyncOperation.FULL_REPLACE]. */
    @ColumnInfo(name = "payload") val payload: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/** Small key/value store for sync bookkeeping, e.g. [SyncStateKeys.LAST_PULL_CURSOR]. */
@Entity(tableName = "sync_state")
data class SyncStateEntry(
    @PrimaryKey val key: String,
    val value: String?,
)

object SyncStateKeys {
    /** Opaque server cursor returned by the last successful pull. */
    const val LAST_PULL_CURSOR = "last_pull_cursor"

    /** Epoch millis of the last successful sync. */
    const val LAST_SYNC_AT = "last_sync_at"
}

@Dao
interface SyncOutboxDao {
    @Insert
    suspend fun insert(entry: SyncOutboxEntry)

    @Insert
    suspend fun insertAll(entries: List<SyncOutboxEntry>)

    @Query("select * from sync_outbox order by id limit :limit")
    suspend fun oldest(limit: Int): List<SyncOutboxEntry>

    @Query("select * from sync_outbox order by id")
    suspend fun getAll(): List<SyncOutboxEntry>

    @Query("select count(*) from sync_outbox")
    fun countAsFlow(): Flow<Int>

    @Query("delete from sync_outbox where id <= :maxId")
    suspend fun deleteUpTo(maxId: Long)

    @Query("delete from sync_outbox")
    suspend fun deleteAll()
}

@Dao
interface SyncStateDao {
    @Query("select value from sync_state where `key` = :key")
    suspend fun get(key: String): String?

    @Upsert
    suspend fun put(entry: SyncStateEntry)
}
