package com.github.frendb.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "entity_type")
data class EntityType(
    @PrimaryKey @SerialName("name") val name: String,

    @SerialName("description") val description: String? = null
)