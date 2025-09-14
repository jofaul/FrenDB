package com.github.frendb.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import com.github.frendb.model.User
import kotlin.uuid.Uuid

@Dao
interface UserDao {
    @Insert
    suspend fun insert(user: User)

    @Delete
    suspend fun delete(user: User)

    @Query("select * from user where id = :id")
    suspend fun getById(id: Uuid): User?

    @Query("select * from user where name = :name")
    suspend fun getByName(name: String): User?
}