package com.github.frendb.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import com.github.frendb.model.Entity
import com.github.frendb.model.EntityType
import kotlin.uuid.ExperimentalUuidApi

@Dao
interface EntityTypeDao {
    @Insert
    suspend fun insert(entityType: EntityType)

    @Delete
    suspend fun delete(entityType: EntityType)
}