package com.example.terminal.network

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

object TelegramClient {

    fun getUpdates(token: String, offset: Int): String? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("https://api.telegram.org/bot$token/getUpdates?offset=$offset&timeout=3")
            conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 10000 // 10 seconds
            conn.readTimeout = 10000 // 10 seconds
            
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            val reader = BufferedReader(InputStreamReader(stream))
            val response = reader.readText()
            reader.close()
            
            if (conn.responseCode !in 200..299) {
                // Log the error response from Telegram
                 android.util.Log.e("TelegramClient", "Telegram Error ${conn.responseCode}: $response")
                 // We might want to return it to show the user, or just return null but log it.
                 // Ideally AgentService should see this. For now, let's return null but log heavily.
                 return null
            }
            response
        } catch (e: Exception) {
            e.printStackTrace()
            android.util.Log.e("TelegramClient", "Connection Error: ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    fun sendMessage(token: String, chatId: String, text: String): Boolean {
        // We make it synchronous (blocking) here, but intended to be called from background thread
        // Or make it suspend if we want to be Kotlin-idiomatic
        try {
            // Chunk long messages (Telegram limit is 4096)
            val chunks = text.chunked(4000)
            for (chunk in chunks) {
                val encodedText = java.net.URLEncoder.encode(chunk, "UTF-8")
                val url = URL("https://api.telegram.org/bot$token/sendMessage?chat_id=$chatId&text=$encodedText")
                val conn = url.openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.connectTimeout = 10000 
                conn.readTimeout = 10000
                
                val responseCode = conn.responseCode
                if (responseCode !in 200..299) {
                    val errorStream = conn.errorStream
                    val errorResponse = errorStream?.bufferedReader()?.use { it.readText() } ?: "No error body"
                    android.util.Log.e("TelegramClient", "Send Message Error $responseCode: $errorResponse")
                }
                conn.disconnect()
            }
            return true
        } catch (e: Exception) {
            e.printStackTrace()
            return false
        }
    }
}
