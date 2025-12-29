package com.example.terminal

import android.content.Context
import android.os.Environment
import com.example.terminal.bridge.TermuxBridge
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader

class ShellHandler(private val context: Context, apiKey: String) {

    private var currentDirectory: File = Environment.getExternalStorageDirectory()
    private val gitHandler = GitHandler(context)
    private val aiHandler = AIHandler(apiKey)

    init {
        val prefs = context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        val mode = prefs.getString("ai_mode", "cloud") ?: "cloud"
        val url = prefs.getString("local_url", "http://localhost:11434") ?: "http://localhost:11434"
        val model = prefs.getString("ai_model", "gemma:2b") ?: "gemma:2b"
        aiHandler.setConfig(mode, url, model)
    }

    fun updateAIConfig(mode: String, localUrl: String, model: String, cloudApiKey: String? = null) {
        aiHandler.setConfig(mode, localUrl, model)
        cloudApiKey?.let { aiHandler.updateApiKey(it) }
    }

    fun getCurrentPath(): String {
        return currentDirectory.absolutePath
    }

    suspend fun executeCommand(commandInput: String, chatHistory: List<String> = emptyList(), fromAI: Boolean = false): String {
        val parts = commandInput.trim().split("\\s+".toRegex())
        if (parts.isEmpty() || parts[0].isEmpty()) return ""

        val cmd = parts[0]
        val args = parts.drop(1)

        // Known Shell Commands
        return when (cmd) {
            "cd" -> handleChangeDirectory(args)
            "git" -> gitHandler.executeGitCommand(currentDirectory, args)
            "ls" -> handleListFiles()
            "mkdir" -> handleMakeDirectory(args)
            "rm" -> handleRemoveFile(args)
            "cat" -> handleCatFile(args)
            "tx", "termux" -> {
                // Send command to Termux
                val termuxCmd = args.joinToString(" ")
                if (termuxCmd.isBlank()) return "Usage: tx <command>\n"
                
                TermuxBridge.executeCommand(context, termuxCmd, workDir = currentDirectory.absolutePath)
                "Sent to Termux: $termuxCmd\n(Check Termux app for output)\n"
            }
            "help" -> getHelpMessage()
            "clear" -> "CLEAR_SIGNAL"
            "exit" -> "EXIT_SIGNAL"
            else -> {
                // Device Control Commands (intercepted before system fallback)
                if (cmd.startsWith("device:")) {
                    val controller = com.example.terminal.utils.DeviceController(context)
                    val action = cmd.removePrefix("device:")
                    return when {
                        action == "flash:on" -> { controller.toggleFlashlight(true); "Flashlight ON" }
                        action == "flash:off" -> { controller.toggleFlashlight(false); "Flashlight OFF" }
                        action == "vibrate" -> { controller.vibrate(); "Vibrating..." }
                        action == "wifi:open" -> { controller.openWifiSettings(); "Opening WiFi Settings..." }
                        action.startsWith("call:") -> {
                            val number = action.removePrefix("call:")
                            controller.makeCall(number)
                            "Calling $number..."
                        }
                        action.startsWith("open:") -> {
                            val appName = action.removePrefix("open:").replace("_", " ")
                            controller.launchApp(appName)
                        }
                        else -> "Unknown device command: $action"
                    } + "\n"
                }

                // Fallback: AI Agent (Smart Handling)
                
                // CRITICAL SAFETY CHECK: Prevent Infinite Recursion, BUT allow valid system commands
                if (fromAI) {
                     // If we are here, it means the command is NOT one of our custom internal commands (cd, ls, git, etc.)
                     // So it must be a raw system command (like printf, am, input, etc.) that the AI wants to run.
                     return runSystemCommand(parts)
                }

                // If it looks like a system command (contains pipes, redirection, or starts with known bins), try system.
                // But for now, user wants "Agent" feel. So default to AI.
                
                val prompt = commandInput
                val fileList = currentDirectory.list()?.toList() ?: emptyList()
                val generatedCmd = aiHandler.generateCommand(prompt, currentDirectory, fileList, chatHistory)

                if (generatedCmd.startsWith("AI Error:") || generatedCmd.startsWith("Error:")) {
                     generatedCmd
                } else if (generatedCmd.startsWith("echo \"")) {
                    // Chat response: "echo "Hello"" -> "Hello"
                    generatedCmd.removePrefix("echo \"").removeSuffix("\"").trim()
                } else {
                    // It generated a command (shell or tx)
                    // Auto-execute it?
                    // "Default to AI" means we treat the user input as a prompt, get a command, and run it.
                    // But if AI returns "tx pkg install", we run that.
                   
                    // Security Check: Maybe show the command to user? 
                    // User said: "Hech qanday kod kiritilmaydi shunchaki yozadi sen esa uni aytganini qilasan" (Just write, you do it).
                    // So we EXECUTE it.
                    executeCommand(generatedCmd, chatHistory, fromAI = true) 
                }
            }
        }
    }

    // ... existing private methods ...

    private fun handleListFiles(): String {
        // ... (rest of the file remains similar, but need to be careful with replace)
        val files = currentDirectory.listFiles() ?: return ""
        val sb = StringBuilder()
        files.sortedBy { it.name }.forEach { file ->
            val indicator = if (file.isDirectory) "/" else ""
            sb.append("${file.name}$indicator\n")
        }
        return sb.toString()
    }
// ... rest of the file ...

    private fun handleMakeDirectory(args: List<String>): String {
        if (args.isEmpty()) return "usage: mkdir <dirname>\n"
        val dirName = args[0]
        val newDir = File(currentDirectory, dirName)
        return if (newDir.mkdirs()) {
             ""
        } else {
            "mkdir: cannot create directory '$dirName': File exists or permission denied\n"
        }
    }

    private fun handleRemoveFile(args: List<String>): String {
        if (args.isEmpty()) return "usage: rm <filename>\n"
        val targetName = args[0]
        val target = File(currentDirectory, targetName)
        
        if (!target.exists()) return "rm: cannot remove '$targetName': No such file or directory\n"
        
        return if (target.deleteRecursively()) {
            ""
        } else {
            "rm: cannot remove '$targetName': Permission denied\n"
        }
    }

    private fun handleCatFile(args: List<String>): String {
        if (args.isEmpty()) return "usage: cat <filename>\n"
        val fileName = args[0]
        val file = File(currentDirectory, fileName)
        
        if (!file.exists()) return "cat: $fileName: No such file or directory\n"
        if (file.isDirectory) return "cat: $fileName: Is a directory\n"
        
        // Use FileParser to handle both Text and Binary (PDF/Docx) files
        return try {
            val parsedData = com.example.terminal.utils.FileParser.parseFile(file)
            if (parsedData.error != null) {
                "cat: ${parsedData.error}\n"
            } else {
                // If it's an image, we can't show it in text console, but FileParser might return text description if we had OCR (future)
                // For now, FileParser returns empty text for images unless we implement ASCII art (maybe later)
                if (parsedData.text.isNullOrEmpty() && parsedData.image != null) {
                    "[Image File: Use 'Open' request to see it]\n"
                } else {
                    parsedData.text + "\n"
                }
            }
        } catch (e: Exception) {
            "cat: Error reading file: ${e.message}\n"
        }
    }

    private fun getHelpMessage(): String {
        return """
            🤖 **Agent Lumina Capabilities**

            Just ask me to do anything! Examples:

            🎮 **Creation**:
            - "Create a Snake game"
            - "Write a Python calculator"
            - "Make a To-Do list app in HTML"

            📱 **Device Control**:
            - "Turn on Flashlight"
            - "Open Telegram"
            - "Call 911" (Just kidding, but I can call numbers)
            - "Read the screen"

            📁 **Files & Analysis**:
            - "Where is my passport photo?"
            - "Analyze this PDF file"
            - "Summarize the notes.txt"

            You don't need to know commands. Just chat.
            (Technical: git, ls, cd, python are still available under the hood)
        """.trimIndent() + "\n"
    }

    private fun handleChangeDirectory(args: List<String>): String {
        if (args.isEmpty()) {
            currentDirectory = Environment.getExternalStorageDirectory()
            return ""
        }

        val targetPath = args[0]
        val newDir = if (targetPath.startsWith("/")) {
            File(targetPath)
        } else {
            if (targetPath == "..") {
                currentDirectory.parentFile ?: currentDirectory
            } else {
                File(currentDirectory, targetPath)
            }
        }

        return if (newDir.exists() && newDir.isDirectory) {
            currentDirectory = newDir
            ""
        } else {
            "cd: ${targetPath}: No such file or directory\n"
        }
    }

    private fun runSystemCommand(parts: List<String>): String {
        return try {
            // Reconstruct the full command string to handle arguments correctly
            // We need to use 'sh -c' to support redirection (>) and pipes (|)
            val fullCommand = parts.joinToString(" ")
            
            val processBuilder = ProcessBuilder("/system/bin/sh", "-c", fullCommand)
            processBuilder.directory(currentDirectory)
            processBuilder.redirectErrorStream(true)

            val process = processBuilder.start()
            val reader = BufferedReader(InputStreamReader(process.inputStream))
            val output = StringBuilder()

            var line: String?
            while (reader.readLine().also { line = it } != null) {
                output.append(line).append("\n")
            }

            process.waitFor()
            output.toString()
        } catch (e: Exception) {
            "Error: ${e.message}\n"
        }
    }
}
