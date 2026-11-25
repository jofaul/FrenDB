package com.github.frendb.sync

import com.github.frendb.model.Connection
import com.github.frendb.model.Entity
import com.github.frendb.model.EntityType
import kotlinx.serialization.json.Json
import kotlin.time.Clock

/** JSON settings shared by the outbox payloads and the sync API. */
val SyncJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}

/**
 * Records local changes in the sync outbox. Must be called inside the transaction that
 * makes the change (see [com.github.frendb.DataRepository]).
 */
class SyncRecorder(
    private val outbox: SyncOutboxDao,
    private val clock: Clock = Clock.System,
) {
    private fun now() = clock.now().toEpochMilliseconds()

    suspend fun upserted(entity: Entity) = record(
        SyncTable.ENTITY, entity.id.toString(), SyncOperation.UPSERT,
        SyncJson.encodeToString(Entity.serializer(), entity),
    )

    suspend fun deleted(entity: Entity) = record(
        SyncTable.ENTITY, entity.id.toString(), SyncOperation.DELETE,
        SyncJson.encodeToString(Entity.serializer(), entity),
    )

    suspend fun upserted(connection: Connection) = record(
        SyncTable.CONNECTION, connection.id.toString(), SyncOperation.UPSERT,
        SyncJson.encodeToString(Connection.serializer(), connection),
    )

    suspend fun deleted(connection: Connection) = record(
        SyncTable.CONNECTION, connection.id.toString(), SyncOperation.DELETE,
        SyncJson.encodeToString(Connection.serializer(), connection),
    )

    suspend fun upserted(type: EntityType) = record(
        SyncTable.ENTITY_TYPE, type.name, SyncOperation.UPSERT,
        SyncJson.encodeToString(EntityType.serializer(), type),
    )

    suspend fun deleted(type: EntityType) = record(
        SyncTable.ENTITY_TYPE, type.name, SyncOperation.DELETE,
        SyncJson.encodeToString(EntityType.serializer(), type),
    )

    /**
     * All data was replaced. Pending row changes are obsolete, so they are dropped and a
     * single marker tells the sync engine to push a full snapshot.
     */
    suspend fun fullReplace() {
        outbox.deleteAll()
        record(SyncTable.ALL, "*", SyncOperation.FULL_REPLACE, "")
    }

    private suspend fun record(table: String, key: String, op: SyncOperation, payload: String) {
        outbox.insert(
            SyncOutboxEntry(
                tableName = table,
                rowKey = key,
                operation = op,
                payload = payload,
                createdAt = now(),
            )
        )
    }
}
