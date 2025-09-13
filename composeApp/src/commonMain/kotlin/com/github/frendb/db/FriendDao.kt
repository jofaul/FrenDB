package com.github.frendb.db

import androidx.room.Dao
import androidx.room.Query
import com.github.frendb.model.Friend

@Dao
interface FriendDao {
    @Query("SELECT * FROM Todo")
    fun getAllFriends(): List<Friend>
}