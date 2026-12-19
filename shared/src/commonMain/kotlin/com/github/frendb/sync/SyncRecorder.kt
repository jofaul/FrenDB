package com.github.frendb.sync

import com.github.frendb.model.Connection
import com.github.frendb.model.Entity
import com.github.frendb.model.EntityType
import com.github.frendb.sync.protocol.SyncJson

/**
 * Records local changes in the sync outbox. Must be called inside the transaction that
 * makes the change (see [com.github.frendb.DataRepository]), so the outbox never misses or
 * invents a change.
 */
class SyncRecorder(private val outbox: SyncOutboxDao) {

    suspend fun upserted(entity: Entity) = record(
        SyncTable.ENTITY, entity.id.toString(), SyncOperation.UPSERT,
        SyncJson.encodeToString(Entity.serializer(), entity), entity.updatedAt,
    )

    /** [entity] was deleted at [at] (epoch millis). */
    suspend fun deleted(entity: Entity, at: Long) = record(
        SyncTable.ENTITY, entity.id.toString(), SyncOperation.DELETE,
        SyncJson.encodeToString(Entity.serializer(), entity), at,
    )

    suspend fun upserted(connection: Connection) = record(
        SyncTable.CONNECTION, connection.id.toString(), SyncOperation.UPSERT,
        SyncJson.encodeToString(Connection.serializer(), connection), connection.updatedAt,
    )

    suspend fun deleted(connection: Connection, at: Long) = record(
        SyncTable.CONNECTION, connection.id.toString(), SyncOperation.DELETE,
        SyncJson.encodeToString(Connection.serializer(), connection), at,
    )

    suspend fun upserted(type: EntityType) = record(
        SyncTable.ENTITY_TYPE, type.name, SyncOperation.UPSERT,
        SyncJson.encodeToString(EntityType.serializer(), type), type.updatedAt,
    )

    suspend fun deleted(type: EntityType, at: Long) = record(
        SyncTable.ENTITY_TYPE, type.name, SyncOperation.DELETE,
        SyncJson.encodeToString(EntityType.serializer(), type), at,
    )

    /**
     * All data was replaced at [at]. Pending row changes are obsolete, so they are dropped and
     * a single marker tells the sync engine to push a full snapshot.
     */
    suspend fun fullReplace(at: Long) {
        outbox.deleteAll()
        record(SyncTable.ALL, "*", SyncOperation.FULL_REPLACE, "", at)
    }

    private suspend fun record(table: String, key: String, op: SyncOperation, payload: String, at: Long) {
        outbox.insert(
            SyncOutboxEntry(
                tableName = table,
                rowKey = key,
                operation = op,
                payload = payload,
                createdAt = at,
            )
        )
    }
}
