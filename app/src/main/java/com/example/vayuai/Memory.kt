package com.example.vayuai

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "memories")
data class Memory(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val type: String,        // general, reminder, password, birthday, name, contact, address
    val title: String,
    val content: String,
    val keywords: String,    // Comma separated for smart search
    val createdAt: Long = System.currentTimeMillis()
)