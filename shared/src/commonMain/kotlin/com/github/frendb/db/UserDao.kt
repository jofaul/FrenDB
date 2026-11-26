package com.github.frendb.db

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import com.github.frendb.model.User
import kotlin.uuid.Uuid

@Dao
interface UserDao {
    @Insert
    suspend fun insert(user: User)

    @Query("select * from user where id = :id")
    suspend fun getById(id: Uuid): User?
}
