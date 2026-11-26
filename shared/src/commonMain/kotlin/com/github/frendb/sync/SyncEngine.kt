package com.github.frendb.sync

import androidx.room3.withWriteTransaction
import com.github.frendb.backup.Backup
import com.github.frendb.db.AppDatabase
import com.github.frendb.model.User
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlin.time.Clock
import kotlin.uuid.Uuid

/**
 * Sync settings. Sync is off by default; the app is offline-first and works without it.
 * [clientId] identifies this installation to the server.
 */
data class SyncConfig(
    val enabled: Boolean = false,
    val baseUrl: String? = null,
    val authToken: String? = null,
    val clientId: String = "",
) {
    companion object {
        val Disabled = SyncConfig()
    }
}

sealed interface SyncResult {
    data object Disabled : SyncResult
    data class Success(val pushed: Int, val pulled: Int) : SyncResult
    data class Failed(val error: Throwable) : SyncResult
}

/**
 * Pushes the outbox to a [SyncApi] and applies the server's changes locally with
 * last-write-wins on `updated_at`. Nothing triggers it automatically yet; call [syncNow]
 * (e.g. from a "Sync now" button or a periodic job) once a server exists.
 */
class SyncEngine(
    private val database: AppDatabase,
    private val api: SyncApi,
    private val config: SyncConfig,
    private val clock: Clock = Clock.System,
) {
    private val mutex = Mutex()

    /** Number of local changes not yet pushed. */
    val pendingChanges: Flow<Int> = database.syncOutboxDao().countAsFlow()

    suspend fun syncNow(): SyncResult {
        if (!config.enabled) return SyncResult.Disabled
        return mutex.withLock {
            try {
                val pushed = push()
                val pulled = pull()
                database.syncStateDao().put(
                    SyncStateEntry(SyncStateKeys.LAST_SYNC_AT, clock.now().toEpochMilliseconds().toString())
                )
                SyncResult.Success(pushed = pushed, pulled = pulled)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SyncResult.Failed(e)
            }
        }
    }

    private suspend fun push(): Int {
        val outbox = database.syncOutboxDao().getAll()
        if (outbox.isEmpty()) return 0
        val lastFullReplace = outbox.indexOfLast { it.operation == SyncOperation.FULL_REPLACE }
        val snapshot = if (lastFullReplace >= 0) currentSnapshot() else null
        val changes = outbox
            .drop(lastFullReplace + 1)
            .map { it.toDto() }
        val response = api.push(PushRequest(clientId = config.clientId, snapshot = snapshot, changes = changes))
        check(response.accepted) { "Server did not accept the changes" }
        // Changes made while pushing have larger ids and stay queued.
        database.syncOutboxDao().deleteUpTo(outbox.last().id)
        return outbox.size
    }

    private suspend fun currentSnapshot(): Backup = database.withWriteTransaction {
        Backup(
            entityTypes = database.entityTypeDao().getAll(),
            entities = database.entityDao().getAll(),
            connections = database.connectionDao().getAll(),
        )
    }

    private suspend fun pull(): Int {
        val cursor = database.syncStateDao().get(SyncStateKeys.LAST_PULL_CURSOR)
        val response = api.pull(cursor)
        val applied = database.withWriteTransaction { applyRemote(response) }
        database.syncStateDao().put(SyncStateEntry(SyncStateKeys.LAST_PULL_CURSOR, response.cursor))
        return applied
    }

    /** Applies remote rows without recording them in the outbox. Returns how many were applied. */
    private suspend fun applyRemote(response: PullResponse): Int {
        val types = database.entityTypeDao()
        val entities = database.entityDao()
        val connections = database.connectionDao()
        var applied = 0

        suspend fun ensureCreator(id: Uuid) {
            if (database.userDao().getById(id) == null) database.userDao().insert(User(id = id, name = "remote"))
        }

        response.entityTypes.forEach { remote ->
            val local = types.getByName(remote.name)
            if (local == null || local.updatedAt <= remote.updatedAt) {
                types.upsert(remote); applied++
            }
        }
        response.entities.forEach { remote ->
            val local = entities.getById(remote.id, remote.creatorId)
            if (local == null || local.updatedAt <= remote.updatedAt) {
                ensureCreator(remote.creatorId)
                if (types.getByName(remote.type) == null) types.insert(com.github.frendb.model.EntityType(remote.type))
                entities.upsert(remote); applied++
            }
        }
        response.connections.forEach { remote ->
            val local = connections.getById(remote.id)
            if (local == null || local.updatedAt <= remote.updatedAt) {
                ensureCreator(remote.creatorId)
                connections.upsert(remote); applied++
            }
        }
        // Connections first: deleting an entity cascades to its connections anyway.
        response.deletions.sortedBy { if (it.table == SyncTable.CONNECTION) 0 else 1 }.forEach { deletion ->
            when (deletion.table) {
                SyncTable.CONNECTION -> connections.getById(Uuid.parse(deletion.key))
                    ?.takeIf { it.updatedAt <= deletion.deletedAt }
                    ?.let { connections.delete(it); applied++ }
                SyncTable.ENTITY -> entities.getAllById(Uuid.parse(deletion.key))
                    .filter { it.updatedAt <= deletion.deletedAt }
                    .forEach { entities.delete(it); applied++ }
                SyncTable.ENTITY_TYPE -> types.getByName(deletion.key)
                    ?.takeIf { it.updatedAt <= deletion.deletedAt && types.usageCount(it.name) == 0 }
                    ?.let { types.delete(it); applied++ }
            }
        }
        return applied
    }

    private fun SyncOutboxEntry.toDto() = ChangeDto(
        table = tableName,
        key = rowKey,
        op = operation,
        row = payload.takeIf { it.isNotEmpty() }?.let { Json.parseToJsonElement(it) },
        changedAt = createdAt,
    )
}
