package com.github.frendb.model

import androidx.room3.ColumnInfo
import androidx.room3.ForeignKey
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.datetime.LocalDate
import kotlin.uuid.Uuid

@Serializable
@androidx.room3.Entity(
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
            parentColumns = arrayOf("id", "creator_id"),
            childColumns = arrayOf("entity_a", "creator_id"),
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = Entity::class,
            parentColumns = arrayOf("id", "creator_id"),
            childColumns = arrayOf("entity_b", "creator_id"),
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = Entity::class,
            parentColumns = arrayOf("id", "creator_id"),
            childColumns = arrayOf("connecting_entity", "creator_id"),
            onDelete = ForeignKey.CASCADE
        ),
    ],
    indices = [
        androidx.room3.Index(value = ["creator_id"]),
        androidx.room3.Index(value = ["entity_a", "creator_id"]),
        androidx.room3.Index(value = ["entity_b", "creator_id"]),
        androidx.room3.Index(value = ["connecting_entity", "creator_id"]),
    ]
)
data class Connection(
    @SerialName("id") val id: Uuid = Uuid.random(),
    @SerialName("creator_id") @ColumnInfo(name = "creator_id") val creatorId: Uuid,
    @SerialName("entity_a") @ColumnInfo(name = "entity_a") val entityA: Uuid,
    @SerialName("entity_b") @ColumnInfo(name = "entity_b") val entityB: Uuid,
    @SerialName("connecting_entity") @ColumnInfo(name = "connecting_entity") val connectingEntity: Uuid,
    @SerialName("start_date") @ColumnInfo(name = "start_date") val startDate: LocalDate? = null,
    @SerialName("end_date") @ColumnInfo(name = "end_date") val endDate: LocalDate? = null,
    @SerialName("details") val details: String? = null,
    /** Last local or remote modification (epoch millis), for sync conflict resolution. */
    @SerialName("updated_at") @ColumnInfo(name = "updated_at", defaultValue = "0") val updatedAt: Long = 0,
)
