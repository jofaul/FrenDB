package com.github.frendb.network.model

import com.github.frendb.model.Entity
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// for api stuff, prob not needed yet just keeping it as example
@Serializable
data class EntityResponse(
    @SerialName("feed")
    val feed: List<Entity>,
    @SerialName("totalPages")
    val totalPages: Int,
    @SerialName("currentPage")
    val currentPage: Int,
)