package com.github.frendb.model

import androidx.room3.Entity
import androidx.room3.PrimaryKey
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

@Serializable
@Entity
data class User(
    @PrimaryKey @SerialName("id") val id: Uuid = Uuid.random(),
    @SerialName("name") val name: String,
)