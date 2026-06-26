package com.example.vayuai

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

@Dao
interface MemoryDao {
    @Insert
    fun insert(memory: Memory)

    @Query("DELETE FROM memories")
    fun deleteAll()

    @Query("SELECT * FROM memories ORDER BY createdAt DESC")
    fun getAll(): List<Memory>

    @Query("DELETE FROM memories WHERE id = :id")
    fun deleteById(id: String)
}