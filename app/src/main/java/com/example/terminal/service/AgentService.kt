package com.example.terminal.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.terminal.MainActivity
import com.example.terminal.R
import com.example.terminal.ShellHandler
import com.example.terminal.network.TelegramClient
import kotlinx.coroutines.*
import org.json.JSONObject

class AgentService : Service() {

    private val serviceJob = Job()
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)
    private lateinit var shellHandler: ShellHandler
    private var lastUpdateId = 0

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        // We initialize ShellHandler with null for now, or we'll need a better way to get API Key
        // Actually, ShellHandler reads BuildConfig.GEMINI_API_KEY if we pass it correctly
        shellHandler = ShellHandler(this, com.example.terminal.BuildConfig.GEMINI_API_KEY)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = createNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(1, notification)
            }
        } catch (e: Exception) {
            logToFile("StartForeground Error: ${e.message}")
        }
        
        startTelegramPolling()
        
        return START_STICKY
    }

    private fun startTelegramPolling() {
        serviceScope.launch {
            while (isActive) {
                try {
                    val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
                    val token = prefs.getString("tg_token", "") ?: ""
                    val adminId = prefs.getString("tg_chat_id", "") ?: ""

                    if (token.isNotEmpty() && adminId.isNotEmpty()) {
                        // Refresh AI Config on every poll (or checks) to ensure switching works
                        val aiMode = prefs.getString("ai_mode", "cloud") ?: "cloud"
                        val localUrl = prefs.getString("local_url", "http://localhost:11434") ?: "http://localhost:11434"
                        val aiModel = prefs.getString("ai_model", "gemma:2b") ?: "gemma:2b"
                        shellHandler.updateAIConfig(aiMode, localUrl, aiModel)

                        val response = TelegramClient.getUpdates(token, lastUpdateId + 1)
                        if (response != null) {
                            parseAndProcessUpdates(response, token, adminId)
                        }
                    } else {
                        // Log only once every minute to avoid spamming? Or just log.
                        // Better: Log to file so we can debug.
                        // logToFile("Service Idle: Telegram Token or Chat ID is missing.")
                        // Too much spam. Just do nothing.
                        // user said "It is silent".
                    }
                } catch (e: Throwable) {
                    // Catch everything including OutOfMemory or StackOverflow to keep service alive if possible
                    logToFile("Polling Critical Error: ${e.message}")
                    e.printStackTrace()
                }
                delay(3000) // Poll every 3 seconds
            }
        }
    }

    private suspend fun parseAndProcessUpdates(jsonStr: String, token: String, adminId: String) {
        val root = JSONObject(jsonStr)
        if (!root.getBoolean("ok")) return
        
        val result = root.getJSONArray("result")
        for (i in 0 until result.length()) {
            val update = result.getJSONObject(i)
            lastUpdateId = update.getInt("update_id")
            
            val message = update.optJSONObject("message") ?: continue
            val chatId = message.getJSONObject("chat").getLong("id").toString()
            val text = message.optString("text", "")

            if (chatId == adminId && text.isNotEmpty()) {
                // Execute Command
                val output = shellHandler.executeCommand(text)
                // Send Back
                TelegramClient.sendMessage(token, adminId, "📟 Output:\n$output")
            } else if (text.isNotEmpty() && !chatId.equals("0")) {
                 // Unauthorized or unconfigured
                 TelegramClient.sendMessage(token, chatId, "⛔ Access Denied.\n Your ID: `$chatId`\n\nPlease add this ID in the App Settings.")
            }
        }
    }

    override fun onDestroy() {
        serviceJob.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }
    // ... rest of code (createNotification, etc) ...

    private fun createNotification(): Notification {
        val notificationIntent = Intent(this, MainActivity::class.java)
        val pendingIntent = PendingIntent.getActivity(
            this, 0, notificationIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Agent Lumina Active")
            .setContentText("Listening for commands...")
            .setSmallIcon(R.mipmap.ic_launcher) // Ensure this icon exists or use android.R.drawable.ic_dialog_info
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val serviceChannel = NotificationChannel(
                CHANNEL_ID,
                "Agent Service Channel",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(serviceChannel)
        }
    }

    private fun logToFile(message: String) {
        try {
            val file = java.io.File(filesDir, "agent_debug.log")
            val timestamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())
            file.appendText("[$timestamp] $message\n")
        } catch (e: Exception) {
            // Fallback
            android.util.Log.e("AgentService", "Failed to log to file: ${e.message}")
        }
    }

    companion object {
        const val CHANNEL_ID = "AgentServiceChannel"
    }
}
