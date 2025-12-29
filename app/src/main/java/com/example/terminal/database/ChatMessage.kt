package com.example.terminal.database

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "chat_history")
data class ChatMessage(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val sender: String, // "USER" or "AGENT"
    val message: String,
    val timestamp: Long = System.currentTimeMillis()
)
