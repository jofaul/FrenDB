package com.github.frendb.model

import androidx.room3.Entity
import androidx.room3.PrimaryKey
import androidx.room3.ColumnInfo
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "entity_type")
data class EntityType(
    @PrimaryKey @SerialName("name") val name: String,
    @SerialName("description") val description: String? = null,
    /** Last local or remote modification (epoch millis), for sync conflict resolution. */
    @SerialName("updated_at") @ColumnInfo(name = "updated_at", defaultValue = "0") val updatedAt: Long = 0,
)
