package com.github.frendb.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.sql.Date
import kotlin.uuid.Uuid

@Serializable
@Entity(
    primaryKeys = ["id", "creator_id"],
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
            childColumns = arrayOf("entity_a"),
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = Entity::class,
            parentColumns = arrayOf("id"),
            childColumns = arrayOf("entity_b"),
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = Entity::class,
            parentColumns = arrayOf("id"),
            childColumns = arrayOf("connecting_entity"),
            onDelete = ForeignKey.CASCADE
        ),
    ],
)
data class Connection(
    @SerialName("id") val id: Uuid = Uuid.random(),
    @SerialName("creator_id") @ColumnInfo(name = "creator_id") val creatorId: Uuid,
    @SerialName("entity_a") @ColumnInfo(name = "entity_a") val entityA: Uuid,
    @SerialName("entity_b") @ColumnInfo(name = "entity_b") val entityB: Uuid,
    @SerialName("connecting_entity") @ColumnInfo(name = "connecting_entity") val connectingEntity: Uuid,
    @SerialName("start_date") @ColumnInfo(name = "start_date") val startDate: Date? = null,
    @SerialName("end_date") @ColumnInfo(name = "end_date") val endDate: Date? = null,
    @SerialName("details") val details: String? = null,
)