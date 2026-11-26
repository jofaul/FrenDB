package com.github.frendb.db

import androidx.room3.Dao
import androidx.room3.Delete
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Update
import androidx.room3.Upsert
import com.github.frendb.model.Connection
import kotlinx.coroutines.flow.Flow
import kotlin.uuid.Uuid

@Dao
interface ConnectionDao {
    @Insert
    suspend fun insert(connection: Connection)

    @Update
    suspend fun update(connection: Connection)

    @Delete
    suspend fun delete(connection: Connection)

    @Upsert
    suspend fun upsert(connection: Connection)

    @Query("select * from connection where id = :id limit 1")
    suspend fun getById(id: Uuid): Connection?

    @Query("select * from connection")
    fun getAllAsFlow(): Flow<List<Connection>>

    @Query("select * from connection")
    suspend fun getAll(): List<Connection>

    /** All connections that reference [id] as either endpoint or as the connecting context. */
    @Query("select * from connection where :id in (entity_a, entity_b, connecting_entity)")
    suspend fun getAllReferencingEntity(id: Uuid): List<Connection>

    /** Returns an existing connection between [a] and [b] (in either order) made via [via]. */
    @Query(
        "select * from connection where connecting_entity = :via and " +
            "((entity_a = :a and entity_b = :b) or (entity_a = :b and entity_b = :a)) limit 1"
    )
    suspend fun findDuplicate(a: Uuid, b: Uuid, via: Uuid): Connection?
}
