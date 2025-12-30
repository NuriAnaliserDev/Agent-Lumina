package com.example.terminal.network

import android.content.Context
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * Lumina API Client with retry logic and error handling
 * Uses EncryptedSharedPreferences for secure storage
 */
object LuminaClient {

    private const val TAG = "LuminaClient"
    private const val DEFAULT_BASE_URL = "https://agent-lumina-api.onrender.com"
    
    // Retry configuration
    private const val MAX_RETRIES = 3
    private const val INITIAL_DELAY_MS = 1000L  // 1 second
    private const val MAX_DELAY_MS = 10000L     // 10 seconds
    private const val BACKOFF_MULTIPLIER = 2.0

    /**
     * Register new user - returns auth result with token and API key
     */
    suspend fun register(email: String, pass: String): AuthResult? = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("email", email)
            put("password", pass)
        }
        
        val response = postWithRetry("$DEFAULT_BASE_URL/v1/auth/register", payload)
        response?.let { json ->
            val token = json.optString("access_token")
            val apiKey = json.optString("api_key")
            
            if (token.isNotEmpty() && apiKey.isNotEmpty()) {
                AuthResult(token, apiKey)
            } else null
        }
    }

    /**
     * Login user - returns auth result with token and API key
     */
    suspend fun login(email: String, pass: String): AuthResult? = withContext(Dispatchers.IO) {
        // OAuth2 form-data format
        val postData = "username=$email&password=$pass"
        val response = postFormWithRetry("$DEFAULT_BASE_URL/v1/auth/login", postData)
        
        response?.let { json ->
            val token = json.optString("access_token")
            val apiKey = json.optString("api_key")
            
            if (token.isNotEmpty()) {
                // If no API key in login response, generate one
                val finalApiKey = if (apiKey.isNotEmpty()) {
                    apiKey
                } else {
                    generateApiKeyWithRetry(token) ?: ""
                }
                AuthResult(token, finalApiKey)
            } else null
        }
    }

    /**
     * Generate API key for user
     */
    private suspend fun generateApiKeyWithRetry(token: String): String? = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("label", "Android Device Key")
        }
        
        val response = postWithRetry("$DEFAULT_BASE_URL/v1/keys", payload, bearerToken = token)
        response?.optString("key") ?: response?.optString("api_key")
    }

    /**
     * Generate command using AI
     */
    suspend fun generateCommand(
        apiKey: String, 
        prompt: String, 
        model: String = "gemini-1.5-flash"
    ): GenerationResult = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("contents", org.json.JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "user")
                    put("parts", org.json.JSONArray().apply {
                        put(JSONObject().apply {
                            put("text", prompt)
                        })
                    })
                })
            })
        }
        
        val response = postWithRetry(
            "$DEFAULT_BASE_URL/v1/models/$model:generateContent",
            payload,
            apiKey = apiKey
        )
        
        if (response != null) {
            val candidates = response.optJSONArray("candidates")
            if (candidates != null && candidates.length() > 0) {
                val content = candidates.getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .optString("text", "")
                
                GenerationResult.Success(content)
            } else {
                GenerationResult.Error("No response from AI")
            }
        } else {
            GenerationResult.Error("Failed to connect to API")
        }
    }

    /**
     * Post request with exponential backoff retry
     */
    private suspend fun postWithRetry(
        urlStr: String,
        json: JSONObject,
        bearerToken: String? = null,
        apiKey: String? = null,
        retryCount: Int = 0
    ): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val result = postRequest(urlStr, json, bearerToken, apiKey)
            if (result != null) {
                Log.d(TAG, "Request successful on attempt ${retryCount + 1}")
                result
            } else if (retryCount < MAX_RETRIES) {
                val delayMs = calculateDelay(retryCount)
                Log.w(TAG, "Request failed, retrying in ${delayMs}ms (attempt ${retryCount + 1}/$MAX_RETRIES)")
                delay(delayMs)
                postWithRetry(urlStr, json, bearerToken, apiKey, retryCount + 1)
            } else {
                Log.e(TAG, "Request failed after $MAX_RETRIES attempts")
                null
            }
        } catch (e: SocketTimeoutException) {
            handleRetryException(urlStr, e, retryCount)
        } catch (e: UnknownHostException) {
            handleRetryException(urlStr, e, retryCount)
        } catch (e: Exception) {
            Log.e(TAG, "Request failed with exception", e)
            null
        }
    }

    /**
     * Post form data with retry
     */
    private suspend fun postFormWithRetry(
        urlStr: String,
        formData: String,
        retryCount: Int = 0
    ): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val result = postFormRequest(urlStr, formData)
            if (result != null) {
                result
            } else if (retryCount < MAX_RETRIES) {
                val delayMs = calculateDelay(retryCount)
                delay(delayMs)
                postFormWithRetry(urlStr, formData, retryCount + 1)
            } else {
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "Form request failed", e)
            null
        }
    }

    private fun calculateDelay(retryCount: Int): Long {
        val delay = INITIAL_DELAY_MS * Math.pow(BACKOFF_MULTIPLIER.toDouble(), retryCount.toDouble())
        return minOf(delay.toLong(), MAX_DELAY_MS)
    }

    private suspend fun <T> handleRetryException(
        urlStr: String,
        e: Exception,
        retryCount: Int
    ): T? {
        Log.w(TAG, "Network exception on attempt $retryCount", e)
        return if (retryCount < MAX_RETRIES) {
            val delayMs = calculateDelay(retryCount)
            delay(delayMs)
            null  // Will be caught by retry logic
        } else {
            Log.e(TAG, "Max retries reached for $urlStr")
            null
        }
    }

    /**
     * Core POST request implementation
     */
    private fun postRequest(
        urlStr: String,
        json: JSONObject,
        bearerToken: String? = null,
        apiKey: String? = null
    ): JSONObject? {
        var connection: HttpURLConnection? = null
        
        return try {
            val url = URL(urlStr)
            connection = url.openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Accept", "application/json")
            
            if (bearerToken != null) {
                connection.setRequestProperty("Authorization", "Bearer $bearerToken")
            }
            if (apiKey != null) {
                connection.setRequestProperty("x-api-key", apiKey)
            }
            
            connection.connectTimeout = 15000
            connection.readTimeout = 60000  // 60 seconds for AI responses
            connection.doOutput = true

            val writer = OutputStreamWriter(connection.outputStream)
            writer.write(json.toString())
            writer.flush()
            writer.close()

            val responseCode = connection.responseCode
            
            if (responseCode in 200..299) {
                val inputStream = connection.inputStream
                val reader = BufferedReader(InputStreamReader(inputStream))
                val response = StringBuilder()
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    response.append(line)
                }
                reader.close()
                JSONObject(response.toString())
            } else {
                Log.w(TAG, "HTTP $responseCode for $urlStr")
                // Try to read error stream
                val errorStream = connection.errorStream
                if (errorStream != null) {
                    val reader = BufferedReader(InputStreamReader(errorStream))
                    val response = StringBuilder()
                    var line: String?
                    while (reader.readLine().also { line = it } != null) {
                        response.append(line)
                    }
                    reader.close()
                    Log.w(TAG, "Error response: $response")
                }
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "POST request failed for $urlStr", e)
            null
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Form-encoded POST request
     */
    private fun postFormRequest(urlStr: String, formData: String): JSONObject? {
        var connection: HttpURLConnection? = null
        
        return try {
            val url = URL(urlStr)
            connection = url.openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            connection.doOutput = true
            connection.connectTimeout = 15000
            connection.readTimeout = 30000

            val writer = OutputStreamWriter(connection.outputStream)
            writer.write(formData)
            writer.flush()
            writer.close()

            if (connection.responseCode == 200) {
                val reader = BufferedReader(InputStreamReader(connection.inputStream))
                val response = StringBuilder()
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    response.append(line)
                }
                reader.close()
                JSONObject(response.toString())
            } else {
                null
            }
        } catch (e: Exception) {
            Log.e(TAG, "Form request failed", e)
            null
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Save API key securely using EncryptedSharedPreferences
     */
    fun saveApiKeySecurely(context: Context, apiKey: String, token: String): Boolean {
        return try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()

            val encryptedPrefs = EncryptedSharedPreferences.create(
                context,
                "lumina_auth_prefs",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )

            encryptedPrefs.edit()
                .putString("api_key", apiKey)
                .putString("auth_token", token)
                .putLong("key_created_at", System.currentTimeMillis())
                .apply()

            Log.d(TAG, "API key saved securely")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save API key securely", e)
            false
        }
    }

    /**
     * Retrieve API key from secure storage
     */
    fun getApiKeySecurely(context: Context): String? {
        return try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()

            val encryptedPrefs = EncryptedSharedPreferences.create(
                context,
                "lumina_auth_prefs",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )

            encryptedPrefs.getString("api_key", null)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to retrieve API key", e)
            null
        }
    }

    /**
     * Check if user is authenticated
     */
    fun isAuthenticated(context: Context): Boolean {
        return getApiKeySecurely(context) != null
    }

    /**
     * Clear authentication data
     */
    fun clearAuth(context: Context) {
        try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()

            val encryptedPrefs = EncryptedSharedPreferences.create(
                context,
                "lumina_auth_prefs",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )

            encryptedPrefs.edit().clear().apply()
            Log.d(TAG, "Auth data cleared")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clear auth data", e)
        }
    }
}

/**
 * Authentication result data class
 */
data class AuthResult(
    val token: String,
    val apiKey: String
)

/**
 * Generation result sealed class
 */
sealed class GenerationResult {
    data class Success(val content: String) : GenerationResult()
    data class Error(val message: String) : GenerationResult()
}
