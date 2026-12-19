package com.github.frendb.sync

import androidx.room3.withWriteTransaction
import com.github.frendb.db.AppDatabase
import com.github.frendb.model.EntityType
import com.github.frendb.model.User
import com.github.frendb.sync.protocol.DeletionDto
import com.github.frendb.sync.protocol.PullResponse
import com.github.frendb.sync.protocol.PushRequest
import com.github.frendb.sync.protocol.RowSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock
import kotlin.uuid.Uuid

sealed interface SyncResult {
    /** [pushed] local changes were sent and [pulled] server changes applied. */
    data class Success(val pushed: Int, val pulled: Int) : SyncResult
    data class Failed(val error: Throwable) : SyncResult
}

/**
 * Syncs the local database with the server: first pushes the outbox, then pulls what changed
 * on the server since the last pull. The server resolves conflicts (last-write-wins per row,
 * see `SyncStore` in `:server`), so its versions are applied as they come, except for rows
 * that changed locally since the push; those are pushed (and resolved) on the next sync.
 *
 * The first sync with an account uploads all local rows (a merge, never a replace), which
 * also covers data created before the outbox existed.
 *
 * [SyncScheduler] decides when to sync; this class does one sync at a time.
 */
class SyncEngine(
    private val database: AppDatabase,
    /** Identifies this installation to the server (for its logs). */
    private val clientId: String,
    private val clock: Clock = Clock.System,
) {
    private val mutex = Mutex()
    private val outbox get() = database.syncOutboxDao()
    private val state get() = database.syncStateDao()

    /** Number of local changes not yet pushed. */
    val pendingChanges: Flow<Int> = database.syncOutboxDao().countAsFlow()

    /** Epoch millis of the last successful sync, if any. */
    val lastSyncAt: Flow<Long?> =
        database.syncStateDao().getAsFlow(SyncStateKeys.LAST_SYNC_AT).map { it?.toLongOrNull() }

    suspend fun syncNow(api: SyncApi): SyncResult = mutex.withLock {
        try {
            val pushed = if (state.get(SyncStateKeys.INITIAL_UPLOAD_DONE) == "true") push(api) else initialUpload(api)
            val pulled = pull(api)
            state.put(SyncStateEntry(SyncStateKeys.LAST_SYNC_AT, clock.now().toEpochMilliseconds().toString()))
            SyncResult.Success(pushed = pushed, pulled = pulled)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SyncResult.Failed(e)
        }
    }

    /**
     * Forgets the progress with the current account (cursor, first-sync flag), e.g. when
     * disconnecting. Local data and pending changes stay; the next connection merges again.
     */
    suspend fun reset() = mutex.withLock {
        state.delete(
            listOf(SyncStateKeys.LAST_PULL_CURSOR, SyncStateKeys.LAST_SYNC_AT, SyncStateKeys.INITIAL_UPLOAD_DONE)
        )
    }

    // --- Push ---

    private class PreparedPush(val request: PushRequest, val lastOutboxId: Long, val changes: Int)

    private suspend fun push(api: SyncApi): Int {
        val prepared: PreparedPush = database.withWriteTransaction<PreparedPush?> { preparePush(initial = false) }
            ?: return 0
        send(api, prepared)
        return prepared.changes
    }

    /** First sync with an account: merge everything this device has into it. */
    private suspend fun initialUpload(api: SyncApi): Int {
        val prepared = database.withWriteTransaction<PreparedPush?> { preparePush(initial = true) }!!
        send(api, prepared)
        state.put(SyncStateEntry(SyncStateKeys.INITIAL_UPLOAD_DONE, "true"))
        return prepared.changes
    }

    private suspend fun send(api: SyncApi, prepared: PreparedPush) {
        val response = api.push(prepared.request)
        check(response.accepted) { "The server did not accept the changes" }
        // Changes made while pushing have larger ids and stay queued for the next sync.
        outbox.deleteUpTo(prepared.lastOutboxId)
    }

    /**
     * Builds a push from the outbox; null if there is nothing to push. Only the last change per
     * row counts, and upserts send the row as it is now. A full replace sends a snapshot of all
     * data. With [initial], all rows are sent as plain upserts instead (a merge).
     */
    private suspend fun preparePush(initial: Boolean): PreparedPush? {
        val entries = outbox.getAll()
        if (entries.isEmpty() && !initial) return null
        val lastReplace = entries.indexOfLast { it.operation == SyncOperation.FULL_REPLACE }
        val replace = entries.getOrNull(lastReplace)?.takeIf { !initial }
        val latest = entries.drop(lastReplace + 1).associateBy { it.tableName to it.rowKey }.values
        val deletions = latest
            .filter { it.operation == SyncOperation.DELETE }
            .map { DeletionDto(table = it.tableName, key = it.rowKey, deletedAt = it.createdAt) }

        val request = when {
            initial -> PushRequest(clientId = clientId, upserts = allRows(), deletions = deletions)
            replace != null -> PushRequest(
                clientId = clientId,
                snapshot = allRows(),
                snapshotAt = replace.createdAt,
                deletions = deletions,
            )
            else -> PushRequest(
                clientId = clientId,
                upserts = currentRows(latest.filter { it.operation == SyncOperation.UPSERT }),
                deletions = deletions,
            )
        }
        return PreparedPush(request, lastOutboxId = entries.lastOrNull()?.id ?: 0, changes = entries.size)
    }

    private suspend fun allRows() = RowSet(
        entityTypes = database.entityTypeDao().getAll().map { it.toRow() },
        entities = database.entityDao().getAll().map { it.toRow() },
        connections = database.connectionDao().getAll().map { it.toRow() },
    )

    /** The current state of the rows [entries] are about (rows deleted since are left out). */
    private suspend fun currentRows(entries: List<SyncOutboxEntry>): RowSet {
        fun keys(table: String) = entries.filter { it.tableName == table }.map { it.rowKey }
        return RowSet(
            entityTypes = keys(SyncTable.ENTITY_TYPE).mapNotNull { database.entityTypeDao().getByName(it)?.toRow() },
            entities = keys(SyncTable.ENTITY).mapNotNull(::parseUuid)
                .flatMap { database.entityDao().getAllById(it) }
                .map { it.toRow() },
            connections = keys(SyncTable.CONNECTION).mapNotNull(::parseUuid)
                .mapNotNull { database.connectionDao().getById(it)?.toRow() },
        )
    }

    // --- Pull ---

    private suspend fun pull(api: SyncApi): Int {
        // A full replace made during this sync must reach the server before anything is
        // applied over it; the cursor stays, so the next sync pulls these changes.
        if (outbox.hasFullReplace()) return 0
        val response = api.pull(state.get(SyncStateKeys.LAST_PULL_CURSOR))
        return database.withWriteTransaction {
            if (outbox.hasFullReplace()) {
                0
            } else {
                val applied = applyRemote(response)
                state.put(SyncStateEntry(SyncStateKeys.LAST_PULL_CURSOR, response.cursor))
                applied
            }
        }
    }

    /**
     * Applies the server's rows without recording them in the outbox. Rows with an unpushed
     * local change are left alone. Returns how many rows were applied.
     */
    private suspend fun applyRemote(response: PullResponse): Int {
        val types = database.entityTypeDao()
        val entities = database.entityDao()
        val connections = database.connectionDao()
        val pending = outbox.pendingRows().map { it.tableName to it.rowKey }.toSet()
        fun isPending(table: String, key: String) = (table to key) in pending
        var applied = 0

        suspend fun ensureCreator(id: Uuid) {
            if (database.userDao().getById(id) == null) database.userDao().insert(User(id = id, name = "remote"))
        }

        for (row in response.upserts.entityTypes) {
            if (isPending(SyncTable.ENTITY_TYPE, row.name)) continue
            types.upsert(row.toModel())
            applied++
        }
        for (row in response.upserts.entities) {
            if (isPending(SyncTable.ENTITY, row.id.toString())) continue
            ensureCreator(row.creatorId)
            // Types are not synced as dependencies; create a missing one locally.
            if (types.getByName(row.type) == null) types.insert(EntityType(row.type))
            entities.upsert(row.toModel())
            applied++
        }
        for (row in response.upserts.connections) {
            if (isPending(SyncTable.CONNECTION, row.id.toString())) continue
            // An entry it needs was deleted here and the delete is not pushed yet: the server
            // will delete this connection once it gets that delete.
            val complete = listOf(row.entityA, row.entityB, row.connectingEntity)
                .all { entities.getById(it, row.creatorId) != null }
            if (!complete) continue
            ensureCreator(row.creatorId)
            connections.upsert(row.toModel())
            applied++
        }
        // Connections first; deleting an entity removes its connections anyway.
        val order = listOf(SyncTable.CONNECTION, SyncTable.ENTITY, SyncTable.ENTITY_TYPE)
        for (deletion in response.deletions.sortedBy { order.indexOf(it.table) }) {
            if (isPending(deletion.table, deletion.key)) continue
            when (deletion.table) {
                SyncTable.CONNECTION -> parseUuid(deletion.key)?.let { connections.getById(it) }
                    ?.let { connections.delete(it); applied++ }
                SyncTable.ENTITY -> parseUuid(deletion.key)?.let { entities.getAllById(it) }
                    ?.forEach { entities.delete(it); applied++ }
                // Deleting a type that is still used here would delete its entries (cascade).
                SyncTable.ENTITY_TYPE -> types.getByName(deletion.key)
                    ?.takeIf { types.usageCount(it.name) == 0 }
                    ?.let { types.delete(it); applied++ }
            }
        }
        return applied
    }

    private fun parseUuid(key: String): Uuid? = runCatching { Uuid.parse(key) }.getOrNull()
}
