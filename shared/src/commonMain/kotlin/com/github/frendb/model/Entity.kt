package com.github.frendb.model

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

@Serializable
@Entity(
    primaryKeys = ["id", "creator_id"],
    foreignKeys = [ForeignKey(
        entity = EntityType::class,
        parentColumns = arrayOf("name"),
        childColumns = arrayOf("type"),
        onDelete = ForeignKey.CASCADE
    ), ForeignKey(
        entity = User::class,
        parentColumns = arrayOf("id"),
        childColumns = arrayOf("creator_id"),
        onDelete = ForeignKey.CASCADE
    )],
    indices = [androidx.room3.Index(value = ["creator_id"])]
)
data class Entity(
    @SerialName("id") val id: Uuid = Uuid.random(),
    @SerialName("creator_id") @ColumnInfo(name = "creator_id") val creatorId: Uuid,
    @SerialName("name") val name: String,
    @SerialName("type") @ColumnInfo(index = true) val type: String,
    @SerialName("details") val details: String? = null,
    /** Last local or remote modification (epoch millis), for sync conflict resolution. */
    @SerialName("updated_at") @ColumnInfo(name = "updated_at", defaultValue = "0") val updatedAt: Long = 0,
)
