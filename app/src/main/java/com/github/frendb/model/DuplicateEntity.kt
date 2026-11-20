package com.github.frendb.model

import androidx.room.ColumnInfo
import androidx.room.ForeignKey
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

@Serializable
@androidx.room.Entity(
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
        androidx.room.Index(value = ["creator_id"]),
        androidx.room.Index(value = ["entity_id", "creator_id"]),
        androidx.room.Index(value = ["duplicate_entity_id", "creator_id"]),
    ]
)
data class DuplicateEntity(
    @SerialName("id") val id: Uuid = Uuid.random(),
    @SerialName("creator_id") @ColumnInfo(name = "creator_id") val creatorId: Uuid,
    @SerialName("entity_id") @ColumnInfo(name = "entity_id") val entityId: Uuid,
    @SerialName("duplicate_entity_id") @ColumnInfo(name = "duplicate_entity_id") val duplicateEntityId: Uuid,
)