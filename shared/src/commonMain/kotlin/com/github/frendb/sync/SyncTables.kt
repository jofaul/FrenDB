package com.github.frendb.sync

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Entity
import androidx.room3.Insert
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Upsert
import com.github.frendb.sync.protocol.SyncTables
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

/**
 * Table names used in [SyncOutboxEntry.tableName]. They match the Room table names and the
 * names in the sync protocol.
 */
object SyncTable {
    const val ENTITY = SyncTables.ENTITY
    const val CONNECTION = SyncTables.CONNECTION
    const val ENTITY_TYPE = SyncTables.ENTITY_TYPE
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
    /** JSON of the row (for information; pushes read the current row); empty for [SyncOperation.FULL_REPLACE]. */
    @ColumnInfo(name = "payload") val payload: String,
    /**
     * When the change happened (epoch millis): the row's new `updated_at`, the time of a
     * delete, or the time of a full replace. Sent as `deleted_at` / `snapshot_at`.
     */
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/** The row an outbox entry is about. */
data class SyncRowKey(
    @ColumnInfo(name = "table_name") val tableName: String,
    @ColumnInfo(name = "row_key") val rowKey: String,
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

    /** Set once this device's data was merged into the connected account (first sync). */
    const val INITIAL_UPLOAD_DONE = "initial_upload_done"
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

    /** Rows with an unpushed change. */
    @Query("select distinct table_name, row_key from sync_outbox where op != 'FULL_REPLACE'")
    suspend fun pendingRows(): List<SyncRowKey>

    @Query("select exists(select 1 from sync_outbox where op = 'FULL_REPLACE')")
    suspend fun hasFullReplace(): Boolean

    @Query("delete from sync_outbox where id <= :maxId")
    suspend fun deleteUpTo(maxId: Long)

    @Query("delete from sync_outbox")
    suspend fun deleteAll()
}

@Dao
interface SyncStateDao {
    @Query("select value from sync_state where `key` = :key")
    suspend fun get(key: String): String?

    @Query("select value from sync_state where `key` = :key")
    fun getAsFlow(key: String): Flow<String?>

    @Upsert
    suspend fun put(entry: SyncStateEntry)

    @Query("delete from sync_state where `key` in (:keys)")
    suspend fun delete(keys: List<String>)
}
