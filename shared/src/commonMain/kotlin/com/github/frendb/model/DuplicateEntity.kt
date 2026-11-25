package com.github.frendb.model

import androidx.room3.ColumnInfo
import androidx.room3.ForeignKey
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

@Serializable
@androidx.room3.Entity(
    tableName = "duplicate_entities",
    primaryKeys = ["id", "creator_id", "entity_id", "duplicate_entity_id"],
    foreignKeys = [
        ForeignKey(
            entity = User::class,
            parentColumns = arrayOf("id"),
            childColumns = arrayOf("creator_id"),
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = Entity::class,
            parentColumns = arrayOf("id", "creator_id"),
            childColumns = arrayOf("entity_id", "creator_id"),
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = Entity::class,
            parentColumns = arrayOf("id", "creator_id"),
            childColumns = arrayOf("duplicate_entity_id", "creator_id"),
            onDelete = ForeignKey.CASCADE
        ),
    ],
    indices = [
        androidx.room3.Index(value = ["creator_id"]),
        androidx.room3.Index(value = ["entity_id", "creator_id"]),
        androidx.room3.Index(value = ["duplicate_entity_id", "creator_id"]),
    ]
)
data class DuplicateEntity(
    @SerialName("id") val id: Uuid = Uuid.random(),
    @SerialName("creator_id") @ColumnInfo(name = "creator_id") val creatorId: Uuid,
    @SerialName("entity_id") @ColumnInfo(name = "entity_id") val entityId: Uuid,
    @SerialName("duplicate_entity_id") @ColumnInfo(name = "duplicate_entity_id") val duplicateEntityId: Uuid,
    /** Last local or remote modification (epoch millis), for sync conflict resolution. */
    @SerialName("updated_at") @ColumnInfo(name = "updated_at", defaultValue = "0") val updatedAt: Long = 0,
)
