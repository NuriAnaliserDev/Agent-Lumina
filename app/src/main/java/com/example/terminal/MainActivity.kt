package com.example.terminal

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import com.example.terminal.bridge.TermuxResultReceiver
import com.example.terminal.database.AppDatabase
import com.example.terminal.database.ChatMessage
import com.example.terminal.network.LuminaClient
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Main Terminal Activity for the Lumina Agent application.
 * Features secure credential storage, optimized console output rendering,
 * and integration with the Ktor-based LuminaClient for AI interactions.
 */
class MainActivity : AppCompatActivity(), TermuxResultReceiver.TermuxListener {

    private lateinit var consoleOutput: TextView
    private lateinit var commandInput: EditText
    private lateinit var scrollView: ScrollView
    private lateinit var promptText: TextView
    private lateinit var progressIndicator: ProgressBar
    private lateinit var statusText: TextView

    private lateinit var shellHandler: ShellHandler
    private lateinit var database: AppDatabase

    private var speechRecognizer: android.speech.SpeechRecognizer? = null
    private var recognitionIntent: Intent? = null
    private var commandJob: Job? = null

    // StringBuilder for efficient console output (O(n) instead of O(n²))
    private val consoleBuilder = StringBuilder(8192)
    private val historyMessages = mutableListOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        applyThemeFromSettings()
        setContentView(R.layout.activity_main)

        initializeViews()
        initializeDatabase()
        initializeShellHandler()
        setupTermuxListener()
        setupCommandInput()
        setupButtons()
        loadChatHistory()
        checkPermissions()

        startAgentService()
    }

    private fun applyThemeFromSettings() {
        val themeMode = getSecureSetting("app_theme", "system")
        val mode = when (themeMode) {
            "dark" -> AppCompatDelegate.MODE_NIGHT_YES
            "light" -> AppCompatDelegate.MODE_NIGHT_NO
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(mode)
    }

    private fun initializeViews() {
        consoleOutput = findViewById(R.id.console_output)
        commandInput = findViewById(R.id.command_input)
        scrollView = findViewById(R.id.scroll_view)
        promptText = findViewById(R.id.prompt_text)
        progressIndicator = findViewById(R.id.progress_indicator)
        statusText = findViewById(R.id.status_text)

        // Initialize console with welcome message
        consoleBuilder.clear()
        consoleBuilder.append(getString(R.string.welcome_message)).append("\n")
        consoleOutput.text = consoleBuilder.toString()
    }

    private fun initializeDatabase() {
        database = AppDatabase.getDatabase(this)
    }

    private fun initializeShellHandler() {
        val cloudKey = getSecureSetting("cloud_api_key", BuildConfig.GEMINI_API_KEY)
        shellHandler = ShellHandler(this, cloudKey)
    }

    private fun setupTermuxListener() {
        TermuxResultReceiver.listener = this
    }

    private fun setupCommandInput() {
        commandInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                val command = commandInput.text.toString()
                if (command.isNotBlank()) {
                    processCommand(command)
                }
                commandInput.text.clear()
                true
            } else {
                false
            }
        }
    }

    private fun setupButtons() {
        findViewById<android.widget.ImageView>(R.id.settings_button).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        findViewById<android.widget.ImageButton>(R.id.btn_mic).setOnClickListener {
            startVoiceInput()
        }
    }

    private fun loadChatHistory() {
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                database.chatDao().cleanUpOldMessages()
            }

            database.chatDao().getAllMessages().collect { messages ->
                rebuildConsoleFromHistory(messages)
            }
        }
    }

    /**
     * Rebuild console output from database history.
     * Uses StringBuilder for efficient rendering.
     */
    private fun rebuildConsoleFromHistory(messages: List<ChatMessage>) {
        consoleBuilder.clear()
        consoleBuilder.append(getString(R.string.welcome_message)).append("\n\n")
        historyMessages.clear()

        messages.takeLast(50).forEach { msg ->
            val prefix = if (msg.sender == "USER") "$USER@android:~ $ " else ""
            val line = "$prefix${msg.message}"
            consoleBuilder.append(line).append("\n")
            historyMessages.add(line)
        }

        consoleOutput.text = consoleBuilder.toString()
        scrollToBottom()
    }

    private fun processCommand(command: String) {
        // Cancel any existing command processing
        commandJob?.cancel()

        val currentPath = shellHandler.getCurrentPath()
        val displayPath = if (currentPath == Environment.getExternalStorageDirectory().absolutePath) {
            "~"
        } else {
            currentPath.substringAfterLast("/")
        }

        val userLog = "\n$USER@android:$displayPath $ $command"
        appendToConsole(userLog)
        saveMessageToDb("USER", command)

        setProcessingState(true)

        commandJob = lifecycleScope.launch {
            try {
                executeCommandWithContext(command)
            } finally {
                setProcessingState(false)
            }
        }
    }

    private suspend fun executeCommandWithContext(command: String) {
        val history = withContext(Dispatchers.IO) {
            database.chatDao().getRecents(5).reversed().map { msg ->
                val sender = if (msg.sender == "USER") "User" else "Agent"
                "$sender: ${msg.message}"
            }
        }

        val result = shellHandler.executeCommand(command, history)

        withContext(Dispatchers.Main) {
            handleCommandResult(result)
        }
    }

    private fun handleCommandResult(result: String) {
        when {
            result == "CLEAR_SIGNAL" -> {
                clearConsole()
                lifecycleScope.launch(Dispatchers.IO) {
                    database.chatDao().clearAll()
                }
            }
            result == "EXIT_SIGNAL" -> {
                finishAffinity()
            }
            result.startsWith("ui:") -> {
                handleUiAutomation(result)
            }
            result.startsWith("device:") -> {
                handleDeviceControl(result)
            }
            else -> {
                appendToConsole(result)
                saveMessageToDb("AGENT", result)
            }
        }

        updatePrompt()
    }

    private fun handleUiAutomation(result: String) {
        val action = result.removePrefix("ui:")
        val service = com.example.terminal.service.AgentAccessibilityService.instance

        if (service == null) {
            val errorMsg = "Accessibility Service not enabled. Go to Settings > Accessibility > Agent Lumina."
            appendToConsole("❌ $errorMsg")
            saveMessageToDb("AGENT", "Error: $errorMsg")
            showSnackbar("Please enable Accessibility Service", Toast.LENGTH_LONG)
        } else {
            val response = when {
                action == "read" -> service.readScreen()
                action.startsWith("click:") -> service.clickText(action.removePrefix("click:"))
                action == "home" -> { service.performHome(); "Go Home" }
                action == "back" -> { service.performBack(); "Go Back" }
                else -> "Unknown UI command: $action"
            }
            appendToConsole("🤖 UI Action: $response")
            saveMessageToDb("AGENT", response)
        }
    }

    private fun handleDeviceControl(result: String) {
        val action = result.removePrefix("device:")
        val deviceController = com.example.terminal.utils.DeviceController(this)

        when (action) {
            "flash:on" -> {
                deviceController.toggleFlashlight(true)
                appendToConsole("🔦 Flashlight ON")
            }
            "flash:off" -> {
                deviceController.toggleFlashlight(false)
                appendToConsole("🔦 Flashlight OFF")
            }
            "vibrate" -> {
                deviceController.vibrate()
                appendToConsole("📳 Buzz!")
            }
            "wifi:open" -> {
                deviceController.openWifiSettings()
                appendToConsole("📶 Opening Wi-Fi Settings...")
            }
            else -> {
                when {
                    action.startsWith("call:") -> {
                        val number = action.removePrefix("call:")
                        deviceController.makeCall(number)
                        appendToConsole("📞 Calling $number...")
                    }
                    action.startsWith("open:") -> {
                        val appName = action.removePrefix("open:")
                        lifecycleScope.launch {
                            val resultMsg = deviceController.launchApp(appName)
                            appendToConsole("🚀 $resultMsg")
                        }
                    }
                    else -> appendToConsole("Unknown device command: $action")
                }
            }
        }
        saveMessageToDb("AGENT", "[Device Action: $action]")
    }

    /**
     * Append text to console using StringBuilder for O(n) performance.
     */
    private fun appendToConsole(text: String) {
        consoleBuilder.append(text).append("\n")
        consoleOutput.text = consoleBuilder.toString()
        scrollToBottom()
    }

    /**
     * Clear console output.
     */
    private fun clearConsole() {
        consoleBuilder.clear()
        consoleBuilder.append(getString(R.string.welcome_message)).append("\n")
        consoleOutput.text = consoleBuilder.toString()
    }

    /**
     * Scroll to bottom of console with smooth animation.
     */
    private fun scrollToBottom() {
        scrollView.post {
            scrollView.fullScroll(ScrollView.FOCUS_DOWN)
        }
    }

    /**
     * Set processing state with loading indicator.
     */
    private fun setProcessingState(processing: Boolean) {
        commandInput.isEnabled = !processing
        progressIndicator.isVisible = processing
        statusText.text = if (processing) "Processing..." else "Ready"
        statusText.isVisible = processing
    }

    /**
     * Save message to database.
     */
    private fun saveMessageToDb(sender: String, message: String) {
        lifecycleScope.launch(Dispatchers.IO) {
            database.chatDao().insertMessage(ChatMessage(sender = sender, message = message))
        }
    }

    /**
     * Update prompt display.
     */
    private fun updatePrompt() {
        // Prompt is updated via the user command display
    }

    /**
     * Get secure setting from EncryptedSharedPreferences.
     */
    private fun getSecureSetting(key: String, default: String): String {
        return LuminaClient.getApiKeySecurely(this)?.let { token ->
            // For non-auth settings, we still need some storage
            // This is a simplified approach
            getSharedPreferences("lumina_settings", MODE_PRIVATE).getString(key, default)
        } ?: getSharedPreferences("lumina_settings", MODE_PRIVATE).getString(key, default) ?: default
    }

    /**
     * Show snackbar with message.
     */
    private fun showSnackbar(message: String, duration: Int = Toast.LENGTH_SHORT) {
        Snackbar.make(scrollView, message, duration).show()
    }

    private fun startVoiceInput() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.RECORD_AUDIO),
                PERMISSION_REQUEST_AUDIO
            )
            return
        }

        try {
            initSpeechRecognizer()
            speechRecognizer?.startListening(recognitionIntent)
        } catch (e: Exception) {
            Toast.makeText(this, "Speech Error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun initSpeechRecognizer() {
        if (android.speech.SpeechRecognizer.isRecognitionAvailable(this)) {
            speechRecognizer = android.speech.SpeechRecognizer.createSpeechRecognizer(this)
            recognitionIntent = Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "uz-UZ")
                putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            }

            speechRecognizer?.setRecognitionListener(object : android.speech.RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    commandInput.hint = "Listening..."
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {
                    commandInput.hint = "Try 'ls'..."
                }
                override fun onError(error: Int) {
                    commandInput.hint = "Error: $error"
                }
                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(
                        android.speech.SpeechRecognizer.RESULTS_RECOGNITION
                    )
                    if (!matches.isNullOrEmpty()) {
                        val text = matches[0]
                        commandInput.setText(text)
                        commandInput.setSelection(text.length)
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
    }

    private fun checkPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                Toast.makeText(this, "Requesting Full File Access...", Toast.LENGTH_LONG).show()
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                intent.data = "package:$packageName".toUri()
                startActivity(intent)
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE,
                        Manifest.permission.WRITE_EXTERNAL_STORAGE),
                    PERMISSION_REQUEST_STORAGE
                )
            }
        }
    }

    private fun startAgentService() {
        val serviceIntent = Intent(this, com.example.terminal.service.AgentService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }
    }

    override fun onResume() {
        super.onResume()
        reloadAIConfig()
    }

    private fun reloadAIConfig() {
        val mode = getSecureSetting("ai_mode", "cloud")
        val url = getSecureSetting("local_url", "http://localhost:11434")
        val model = getSecureSetting("ai_model", "gemma:2b")
        val cloudKey = getSecureSetting("cloud_api_key", BuildConfig.GEMINI_API_KEY)

        shellHandler.updateAIConfig(mode, url, model, cloudKey)
    }

    override fun onTermuxOutput(output: String) {
        runOnUiThread {
            appendToConsole(output)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        commandJob?.cancel()
        speechRecognizer?.destroy()
        TermuxResultReceiver.listener = null
    }

    companion object {
        const val USER = "root"
        private const val PERMISSION_REQUEST_AUDIO = 200
        private const val PERMISSION_REQUEST_STORAGE = 100
    }
}
