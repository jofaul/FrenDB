package com.github.frendb.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.github.frendb.model.Friend
import kotlinx.coroutines.flow.Flow

@Dao
interface FriendDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(friend: Friend)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(friends: List<Friend>)

    @Query("SELECT * FROM friend WHERE id = :id")
    suspend fun getbyId(id: Long): Friend?

    @Query("SELECT * FROM friend")
    suspend fun getAll(): List<Friend>

    @Query("SELECT COUNT(*) as count FROM friend")
    suspend fun count(): Int

    @Query("SELECT * FROM friend")
    fun getAllAsFlow(): Flow<List<Friend>>
}