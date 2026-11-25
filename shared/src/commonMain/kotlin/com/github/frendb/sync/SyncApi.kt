package com.github.frendb.sync

import com.github.frendb.backup.Backup
import com.github.frendb.model.Connection
import com.github.frendb.model.Entity
import com.github.frendb.model.EntityType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * The server API the app will sync with. No server exists yet; the shapes below are the
 * client's proposal and can change once the API is designed. Field names follow the
 * snake_case names already used by the models and the backup format.
 */
interface SyncApi {
    /** Sends local changes. A [PushRequest.snapshot] replaces all of this user's server data first. */
    suspend fun push(request: PushRequest): PushResponse

    /** Fetches changes made elsewhere since [cursor] (null = everything). */
    suspend fun pull(cursor: String?): PullResponse
}

/** One outbox entry as sent to the server. */
@Serializable
data class ChangeDto(
    @SerialName("table") val table: String,
    @SerialName("key") val key: String,
    @SerialName("op") val op: SyncOperation,
    /** The row as JSON (for deletes, its last known state). */
    @SerialName("row") val row: JsonElement? = null,
    @SerialName("changed_at") val changedAt: Long,
)

@Serializable
data class PushRequest(
    @SerialName("client_id") val clientId: String,
    /** All local data; set when the outbox contains a [SyncOperation.FULL_REPLACE]. */
    @SerialName("snapshot") val snapshot: Backup? = null,
    @SerialName("changes") val changes: List<ChangeDto> = emptyList(),
)

@Serializable
data class PushResponse(
    /** Whether the server stored every change; the outbox is only cleared when true. */
    @SerialName("accepted") val accepted: Boolean,
)

/** A row deleted on the server. */
@Serializable
data class DeletionDto(
    @SerialName("table") val table: String,
    @SerialName("key") val key: String,
    @SerialName("deleted_at") val deletedAt: Long,
)

@Serializable
data class PullResponse(
    /** Pass this to the next [SyncApi.pull]. */
    @SerialName("cursor") val cursor: String? = null,
    @SerialName("entity_types") val entityTypes: List<EntityType> = emptyList(),
    @SerialName("entities") val entities: List<Entity> = emptyList(),
    @SerialName("connections") val connections: List<Connection> = emptyList(),
    @SerialName("deletions") val deletions: List<DeletionDto> = emptyList(),
)

/** Default API while no server exists: accepts nothing and returns nothing. */
object NoOpSyncApi : SyncApi {
    override suspend fun push(request: PushRequest) = PushResponse(accepted = false)
    override suspend fun pull(cursor: String?) = PullResponse(cursor = cursor)
}
