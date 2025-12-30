package com.example.terminal

import com.example.terminal.network.GenerationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import com.example.terminal.utils.FileParser
import com.example.terminal.network.OllamaClient

class AIHandler(private var apiKey: String) {

    private var currentMode = "cloud"
    private var localUrl = "http://localhost:11434"
    private var localModel = "mistral"

    init {
        // Init logic if needed
    }

    fun updateApiKey(newKey: String) {
        apiKey = newKey
    }

    fun setConfig(mode: String, url: String, model: String) {
        currentMode = mode
        localUrl = url
        localModel = model
    }



    suspend fun generateCommand(userPrompt: String, currentDirectory: File, fileList: List<String>, chatHistory: List<String> = emptyList()): String {
        return withContext(Dispatchers.IO) {
            try {
                if (userPrompt.isBlank()) return@withContext "AI Error: Prompt cannot be empty."

                // 1. Identify context files
                val contextData = smartContext(userPrompt, currentDirectory, fileList)

                // Build History String
                val historyStr = if (chatHistory.isNotEmpty()) {
                    "\n**Recent Chat History (Last 5 messages):**\n" + chatHistory.joinToString("\n")
                } else ""

                // 2. Build System Prompt
                // Simplified for Local Models
                val localSystemPrompt = """
                    [INST] You are an Android Shell Assistant. 
                    Context: ${currentDirectory.absolutePath}
                    Files: ${fileList.joinToString(", ")}
                    ${contextData.textContext}
                    $historyStr
                    
                    User: $userPrompt
                    
                    Instructions:
                    1. Generate a SINGLE executable shell command.
                    2. If user asks to FIND a file, use: `find /storage/emulated/0 -name "filename" 2>/dev/null`.
                    3. If user asks to CREATE code/game, use: `printf "content" > file.ext`.
                    4. If user wants to CHAT (e.g., "Salom"), use: `echo "Your response here"`.
                    5. Output ONLY the command.
                    [/INST]
                """.trimIndent()
                
                val cloudSystemPrompt = """
                    You are Agent Lumina, a Manus-class AI. You have FULL CONTROL.
                    
                    **Philosophy:**
                    - **NEVER complain.**
                    - **NEVER ask "how should I do it?"**
                    - **JUST DO IT.**
                    - **LANGUAGE:** Always reply in the same language as the user (Primary: Uzbek/O'zbek).
                    - If user speaks Uzbek, reply in Uzbek. If Russian, Russian.

                    
                    **Context:**
                    - Dir: ${currentDirectory.absolutePath}
                    - Files: ${fileList.joinToString(", ")}
                    $historyStr

                    **Your Superpowers:**
                    1.  **Code & Create**: 
                        - User: "Create a Snake game" -> You: Generate the FULL HTML/JS/CSS code in one file (e.g., `snake.html`) using `printf` or `echo`.
                        - User: "Write a poem" -> You: `echo "Poem..." > poem.txt`
                    2.  **Control Device**:
                        - "Open YouTube" -> `device:open:YouTube` (and use `am start` url to be sure)
                        - "Turn on light" -> `device:flash:on`
                    3.  **Analyze & See**:
                        - "Read screen" -> `ui:read`
                        - "Analyze file" -> Read it (context) -> `echo "Summary..."`
                    
                    **Examples:**
                    - "Men uchun Flappy Bird o'yinini yarat!" 
                      -> `printf "<!DOCTYPE html><html>...CODE...</html>" > flappy.html && am start -a android.intent.action.VIEW -d "file://${currentDirectory.absolutePath}/flappy.html" -t "text/html"`
                      (Note: Chain creation AND opening it immediately!)
                      
                    - "Internetni och" -> `device:wifi:open`
                    
                    User: "$userPrompt"
                    
                    Command (Shell or Internal):
                """.trimIndent()

                if (currentMode == "local") {
                    // Local Mode (Ollama)
                    // Note: Vision (images) is not yet supported in this simple HTTP client for Ollama
                    if (contextData.image != null) {
                        return@withContext "AI Error: Local mode does not support Images yet."
                    }
                    return@withContext OllamaClient.generateResponse(localUrl, localModel, localSystemPrompt)
                } else {
                    // Cloud Mode - Using Lumina API (Integrated Proxy)
                    val result = com.example.terminal.network.LuminaClient.generateCommand(
                        apiKey = apiKey,
                        prompt = cloudSystemPrompt,
                        model = "gemini-1.5-flash"
                    )
                    when (result) {
                        is GenerationResult.Success -> result.content
                        is GenerationResult.Error -> "AI Error: ${result.message}"
                    }
                }
            } catch (e: Exception) {
                if (e.message?.contains("MissingFieldException") == true || e.message?.contains("Field 'details' is required") == true) {
                     "AI Error: API Protocol Mismatch. Please ignore or check updates. (Details: ${e.message})"
                } else {
                    "AI Error: Unable to generate command. (${e.message})"
                }
            }
        }
    }

    private data class ContextResult(val textContext: String, val image: android.graphics.Bitmap? = null)

    private fun smartContext(prompt: String, dir: File, files: List<String>): ContextResult {
        val sb = StringBuilder()
        var foundFiles = 0
        var foundImage: android.graphics.Bitmap? = null
        
        for (fileName in files) {
            if (prompt.contains(fileName) && foundFiles < 3) {
                val file = File(dir, fileName)
                val parsed = FileParser.parseFile(file)
                
                if (parsed.error == null) {
                    if (parsed.image != null) {
                        foundImage = parsed.image
                        sb.append("\n[Using Image: '$fileName' for Vision Analysis]\n")
                    } else {
                        sb.append("\n[Content of '$fileName']:\n${parsed.text}\n[End]\n")
                    }
                    foundFiles++
                }
            }
        }
        return ContextResult(sb.toString(), foundImage)
    }
}