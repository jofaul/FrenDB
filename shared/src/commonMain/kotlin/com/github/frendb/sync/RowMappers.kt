package com.github.frendb.sync

import com.github.frendb.model.Connection
import com.github.frendb.model.Entity
import com.github.frendb.model.EntityType
import com.github.frendb.sync.protocol.ConnectionRow
import com.github.frendb.sync.protocol.EntityRow
import com.github.frendb.sync.protocol.EntityTypeRow

// Conversions between the app's Room models and the sync protocol's rows.

fun EntityType.toRow() = EntityTypeRow(name = name, description = description, updatedAt = updatedAt)

fun EntityTypeRow.toModel() = EntityType(name = name, description = description, updatedAt = updatedAt)

fun Entity.toRow() = EntityRow(
    id = id, creatorId = creatorId, name = name, type = type, details = details, updatedAt = updatedAt,
)

fun EntityRow.toModel() = Entity(
    id = id, creatorId = creatorId, name = name, type = type, details = details, updatedAt = updatedAt,
)

fun Connection.toRow() = ConnectionRow(
    id = id,
    creatorId = creatorId,
    entityA = entityA,
    entityB = entityB,
    connectingEntity = connectingEntity,
    startDate = startDate,
    endDate = endDate,
    details = details,
    updatedAt = updatedAt,
)

fun ConnectionRow.toModel() = Connection(
    id = id,
    creatorId = creatorId,
    entityA = entityA,
    entityB = entityB,
    connectingEntity = connectingEntity,
    startDate = startDate,
    endDate = endDate,
    details = details,
    updatedAt = updatedAt,
)
