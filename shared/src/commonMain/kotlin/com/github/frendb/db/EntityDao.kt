package com.github.frendb.db

import androidx.room3.Dao
import androidx.room3.Delete
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Update
import androidx.room3.Upsert
import com.github.frendb.model.Entity
import kotlinx.coroutines.flow.Flow
import kotlin.uuid.Uuid

@Dao
interface EntityDao {
    @Insert
    suspend fun insert(entity: Entity)

    @Update
    suspend fun update(entity: Entity)

    @Delete
    suspend fun delete(entity: Entity)

    @Upsert
    suspend fun upsert(entity: Entity)

    @Query("select count(*) from entity")
    suspend fun count(): Int

    @Query("select * from entity order by name collate nocase")
    fun getAllAsFlow(): Flow<List<Entity>>

    @Query("select * from entity")
    suspend fun getAll(): List<Entity>

    @Query("select * from entity where id = :id and creator_id = :creatorId")
    suspend fun getById(id: Uuid, creatorId: Uuid): Entity?

    @Query("select * from entity where id = :id")
    suspend fun getAllById(id: Uuid): List<Entity>

    @Query("select * from entity where name = :name")
    suspend fun getByName(name: String): List<Entity>
}
