package com.github.frendb.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

@Serializable
@Entity(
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
            parentColumns = arrayOf("id"),
            childColumns = arrayOf("entity_id"),
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = Entity::class,
            parentColumns = arrayOf("id"),
            childColumns = arrayOf("duplicate_entity_id"),
            onDelete = ForeignKey.CASCADE
        ),
    ]
)
data class DuplicateEntity(
    @SerialName("id") val id: Uuid = Uuid.random(),
    @SerialName("creator_id") @ColumnInfo(name = "creator_id") val creatorId: Uuid,
    @SerialName("entity_id") @ColumnInfo(name = "entity_id") val entityId: Uuid,
    @SerialName("duplicate_entity_id") @ColumnInfo(name = "duplicate_entity_id") val duplicateEntityId: Uuid,
)