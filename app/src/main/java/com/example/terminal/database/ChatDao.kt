package com.example.terminal.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatDao {
    @Query("SELECT * FROM chat_history ORDER BY timestamp ASC")
    fun getAllMessages(): Flow<List<ChatMessage>>

    @Insert
    suspend fun insertMessage(message: ChatMessage)

    // Optimization: Keep only valid messages to save space
    @Query("DELETE FROM chat_history WHERE id NOT IN (SELECT id FROM chat_history ORDER BY timestamp DESC LIMIT 1000)")
    suspend fun cleanUpOldMessages()

    @Query("DELETE FROM chat_history")
    suspend fun clearAll()

    @Query("SELECT * FROM chat_history ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecents(limit: Int): List<ChatMessage>
}
