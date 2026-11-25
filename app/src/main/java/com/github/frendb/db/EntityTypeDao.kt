package com.github.frendb.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.github.frendb.model.EntityType
import kotlinx.coroutines.flow.Flow

@Dao
interface EntityTypeDao {
    @Query("select * from entity_type where name = :name")
    suspend fun getByName(name: String): EntityType?

    @Query("select * from entity_type order by name")
    fun getAllAsFlow(): Flow<List<EntityType>>

    @Query("select * from entity_type order by name")
    suspend fun getAll(): List<EntityType>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entityType: EntityType)

    @Delete
    suspend fun delete(entityType: EntityType)

    /** Number of entities using the type [name]. Deleting a used type would cascade to them. */
    @Query("select count(*) from entity where type = :name")
    suspend fun usageCount(name: String): Int
}
