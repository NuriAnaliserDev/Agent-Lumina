package com.example.terminal.network

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

object OllamaClient {

    fun generateResponse(baseUrl: String, model: String, prompt: String): String {
        var connection: HttpURLConnection? = null
        return try {
            // Ensure URL has protocol and port. Default to standard if missing
            val cleanUrl = if (baseUrl.startsWith("http")) baseUrl else "http://$baseUrl"
            val targetUrl = if (cleanUrl.endsWith("/api/generate")) cleanUrl else "$cleanUrl/api/generate"
            
            val url = URL(targetUrl)
            connection = url.openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.setRequestProperty("Content-Type", "application/json")
            connection.connectTimeout = 5000 // 5 sec timeout for connection
            connection.readTimeout = 30000 // 30 sec for generation
            connection.doOutput = true
            connection.doInput = true

            // Create JSON Payload
            // Using manual JSON construction to avoid external dependencies like Gson for now
            val jsonInput = JSONObject()
            jsonInput.put("model", model)
            jsonInput.put("prompt", prompt)
            jsonInput.put("stream", false) // Disable streaming for simpler handling initially

            // Send Request
            val writer = OutputStreamWriter(connection.outputStream)
            writer.write(jsonInput.toString())
            writer.flush()
            writer.close()

            // Check Response Code
            val responseCode = connection.responseCode
            if (responseCode == HttpURLConnection.HTTP_OK) {
                val reader = BufferedReader(InputStreamReader(connection.inputStream))
                val response = StringBuilder()
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    response.append(line)
                }
                reader.close()

                // Parse Response
                val jsonResponse = JSONObject(response.toString())
                if (jsonResponse.has("response")) {
                    jsonResponse.getString("response")
                } else {
                    "Error: Empty response from Ollama"
                }
            } else {
                "Error: Server returned code $responseCode"
            }

        } catch (e: Exception) {
            "Error connecting to Local AI: ${e.localizedMessage}\nCheck URL: $baseUrl"
        } finally {
            connection?.disconnect()
        }
    }
    fun getTags(baseUrl: String): List<String> {
        var connection: HttpURLConnection? = null
        return try {
            val cleanUrl = if (baseUrl.startsWith("http")) baseUrl else "http://$baseUrl"
            val targetUrl = if (cleanUrl.endsWith("/api/tags")) cleanUrl else "$cleanUrl/api/tags"

            val url = URL(targetUrl)
            connection = url.openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.connectTimeout = 3000
            connection.readTimeout = 5000

            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                val reader = BufferedReader(InputStreamReader(connection.inputStream))
                val response = StringBuilder()
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    response.append(line)
                }
                reader.close()

                val jsonResponse = JSONObject(response.toString())
                val models = jsonResponse.getJSONArray("models")
                val modelList = mutableListOf<String>()
                for (i in 0 until models.length()) {
                    modelList.add(models.getJSONObject(i).getString("name"))
                }
                modelList
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            emptyList()
        } finally {
            connection?.disconnect()
        }
    }
}
