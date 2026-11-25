package com.github.frendb.db

import androidx.room3.Dao
import androidx.room3.Query

@Dao
interface DebugDao {
    @Query("delete from connection")
    suspend fun deleteAllConnections()

    @Query("delete from duplicate_entities")
    suspend fun deleteAllDuplicates()

    @Query("delete from entity")
    suspend fun deleteAllEntities()

    @Query("delete from entity_type")
    suspend fun deleteAllEntityTypes()

    @Query("delete from user")
    suspend fun deleteAllUsers()
}