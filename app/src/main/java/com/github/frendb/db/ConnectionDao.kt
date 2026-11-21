package com.github.frendb.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import com.github.frendb.model.Connection
import kotlinx.coroutines.flow.Flow
import kotlin.uuid.Uuid

@Dao
interface ConnectionDao {
    @Insert
    suspend fun insert(connection: Connection)

    @Delete
    suspend fun delete(connection: Connection)

    @Query("select * from connection where :id in (entity_a, entity_b)")
    suspend fun getAllForEntity(id: Uuid): List<Connection>

    @Query("select * from connection where :id in (entity_a, entity_b)")
    fun getAllForEntityAsFlow(id: Uuid): Flow<List<Connection>>

    @Query("select * from connection where connecting_entity = :id")
    suspend fun getAllForConnectingEntity(id: Uuid): List<Connection>

    @Query("select * from connection")
    fun getAllAsFlow(): Flow<List<Connection>>

    @Query("select count(*) from connection")
    suspend fun count(): Int
}
