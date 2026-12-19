package com.github.frendb.sync.protocol

import kotlinx.datetime.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.uuid.Uuid

/*
 * The FrenDB sync protocol (version 1).
 *
 * A device syncs by pushing its local changes, then pulling everything that changed on the
 * server since its last pull:
 *
 * - `POST api/v1/sync/push` with a [PushRequest], answering a [PushResponse].
 * - `GET  api/v1/sync/pull?cursor=…`, answering a [PullResponse].
 * - `GET  api/v1/account`, answering an [AccountResponse] (used to check a token).
 *
 * All calls need `Authorization: Bearer <token>`. Field names are snake_case and match the
 * app's backup format.
 *
 * Conflicts are resolved by the server with last-write-wins per row on `updated_at` (see the
 * README's "Sync" section). Timestamps are epoch milliseconds.
 */

/** Paths relative to the server's base URL. */
object SyncPaths {
    const val HEALTH = "health"
    const val ACCOUNT = "api/v1/account"
    const val PUSH = "api/v1/sync/push"
    const val PULL = "api/v1/sync/pull"
}

/** Table names used in [DeletionDto.table]. They match the app's Room table names. */
object SyncTables {
    const val ENTITY_TYPE = "entity_type"
    const val ENTITY = "entity"
    const val CONNECTION = "connection"

    val ALL = listOf(ENTITY_TYPE, ENTITY, CONNECTION)
}

/** JSON settings used on both sides of the wire. */
val SyncJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}

@Serializable
data class EntityTypeRow(
    @SerialName("name") val name: String,
    @SerialName("description") val description: String? = null,
    @SerialName("updated_at") val updatedAt: Long = 0,
)

@Serializable
data class EntityRow(
    @SerialName("id") val id: Uuid,
    @SerialName("creator_id") val creatorId: Uuid,
    @SerialName("name") val name: String,
    @SerialName("type") val type: String,
    @SerialName("details") val details: String? = null,
    @SerialName("updated_at") val updatedAt: Long = 0,
)

@Serializable
data class ConnectionRow(
    @SerialName("id") val id: Uuid,
    @SerialName("creator_id") val creatorId: Uuid,
    @SerialName("entity_a") val entityA: Uuid,
    @SerialName("entity_b") val entityB: Uuid,
    @SerialName("connecting_entity") val connectingEntity: Uuid,
    @SerialName("start_date") val startDate: LocalDate? = null,
    @SerialName("end_date") val endDate: LocalDate? = null,
    @SerialName("details") val details: String? = null,
    @SerialName("updated_at") val updatedAt: Long = 0,
)

/** A set of live rows, e.g. changes to push, a snapshot, or what a pull returns. */
@Serializable
data class RowSet(
    @SerialName("entity_types") val entityTypes: List<EntityTypeRow> = emptyList(),
    @SerialName("entities") val entities: List<EntityRow> = emptyList(),
    @SerialName("connections") val connections: List<ConnectionRow> = emptyList(),
) {
    val size: Int get() = entityTypes.size + entities.size + connections.size
    fun isEmpty(): Boolean = size == 0
}

/** A deleted row: its table, its key (entity/connection id or type name) and when it was deleted. */
@Serializable
data class DeletionDto(
    @SerialName("table") val table: String,
    @SerialName("key") val key: String,
    @SerialName("deleted_at") val deletedAt: Long,
)

@Serializable
data class PushRequest(
    /** Identifies the installation, for logging. */
    @SerialName("client_id") val clientId: String,
    /** Rows created or changed on the device (the last state of each). */
    @SerialName("upserts") val upserts: RowSet = RowSet(),
    /** Rows deleted on the device. */
    @SerialName("deletions") val deletions: List<DeletionDto> = emptyList(),
    /**
     * Set when the device replaced all its data (backup import, test data, delete all).
     * The server makes the account's data equal to this snapshot, except for rows changed
     * after [snapshotAt]. Applied before [upserts] and [deletions].
     */
    @SerialName("snapshot") val snapshot: RowSet? = null,
    @SerialName("snapshot_at") val snapshotAt: Long? = null,
)

@Serializable
data class PushResponse(
    /** True once the server has stored the push; the device may then clear its outbox. */
    @SerialName("accepted") val accepted: Boolean,
    /** Changes that won and were stored. */
    @SerialName("applied") val applied: Int = 0,
    /** Changes that lost to a newer version on the server; the next pull brings the winner. */
    @SerialName("rejected") val rejected: Int = 0,
)

@Serializable
data class PullResponse(
    /** Pass this to the next pull. */
    @SerialName("cursor") val cursor: String,
    /** The server's clock (epoch millis), for information. */
    @SerialName("server_time") val serverTime: Long = 0,
    /** Live rows changed since the requested cursor. */
    @SerialName("upserts") val upserts: RowSet = RowSet(),
    /** Rows deleted since the requested cursor. */
    @SerialName("deletions") val deletions: List<DeletionDto> = emptyList(),
)

@Serializable
data class AccountResponse(
    @SerialName("name") val name: String,
)

@Serializable
data class ErrorResponse(
    @SerialName("error") val error: String,
)
