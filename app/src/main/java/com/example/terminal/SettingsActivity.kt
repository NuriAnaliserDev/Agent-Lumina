package com.example.terminal

import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class SettingsActivity : AppCompatActivity() {

    private lateinit var radioGroupAi: RadioGroup
    private lateinit var radioCloud: RadioButton
    private lateinit var radioLocal: RadioButton
    
    private lateinit var radioGroupTheme: RadioGroup
    private lateinit var radioThemeSystem: RadioButton
    private lateinit var radioThemeDark: RadioButton
    private lateinit var radioThemeLight: RadioButton

    private lateinit var layoutLocal: View
    private lateinit var etLocalUrl: EditText
    private lateinit var etAiModel: EditText
    private lateinit var etTgToken: EditText
    private lateinit var etTgChatId: EditText
    private lateinit var btnSave: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        // UI Initialization
        radioGroupAi = findViewById(R.id.radio_group_ai_mode)
        radioCloud = findViewById(R.id.radio_cloud)
        radioLocal = findViewById(R.id.radio_local)
        
        radioGroupTheme = findViewById(R.id.radio_group_theme)
        radioThemeSystem = findViewById(R.id.radio_theme_system)
        radioThemeDark = findViewById(R.id.radio_theme_dark)
        radioThemeLight = findViewById(R.id.radio_theme_light)

        layoutLocal = findViewById(R.id.layout_local_config)
        etLocalUrl = findViewById(R.id.et_local_url)
        etAiModel = findViewById(R.id.et_ai_model)
        
        etTgToken = findViewById(R.id.et_tg_token)
        etTgChatId = findViewById(R.id.et_tg_chat_id)
        
        btnSave = findViewById(R.id.btn_save)
        val btnScan = findViewById<Button>(R.id.btn_scan)

        loadSettings()

        radioGroupAi.setOnCheckedChangeListener { _, checkedId ->
            if (checkedId == R.id.radio_local) {
                layoutLocal.visibility = View.VISIBLE
            } else {
                layoutLocal.visibility = View.GONE
            }
        }

        btnScan.setOnClickListener {
            Toast.makeText(this, getString(R.string.scan_toast_start), Toast.LENGTH_SHORT).show()
            lifecycleScope.launch(kotlinx.coroutines.Dispatchers.Main) {
                btnScan.isEnabled = false
                val serverIp = com.example.terminal.network.NetworkScanner.findOllamaServer(this@SettingsActivity)
                
                if (serverIp != null) {
                    etLocalUrl.setText(serverIp)
                    Toast.makeText(this@SettingsActivity, getString(R.string.scan_toast_found, serverIp), Toast.LENGTH_LONG).show()
                    
                    // Auto-detect Model
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        val models = com.example.terminal.network.OllamaClient.getTags(serverIp)
                        val bestModel = models.firstOrNull { it.contains("gemma") || it.contains("mistral") } ?: models.firstOrNull()
                        if (bestModel != null) {
                            runOnUiThread { etAiModel.setText(bestModel) }
                        }
                    }
                } else {
                    Toast.makeText(this@SettingsActivity, getString(R.string.scan_toast_not_found), Toast.LENGTH_LONG).show()
                }
                btnScan.isEnabled = true
            }
        }

        val btnWizard = findViewById<Button>(R.id.btn_setup_wizard)
        btnWizard.setOnClickListener {
            showSetupWizard()
        }

        val btnTestTelegram = findViewById<Button>(R.id.btn_test_telegram)
        btnTestTelegram.setOnClickListener {
            val token = etTgToken.text.toString()
            val chatId = etTgChatId.text.toString()

            if (token.isBlank() || chatId.isBlank()) {
                Toast.makeText(this, "Enter Token and Chat ID first!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            Toast.makeText(this, "Sending Test Message...", Toast.LENGTH_SHORT).show()
            lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    val result = com.example.terminal.network.TelegramClient.sendMessage(token, chatId, "✅ Test Connection Successful!\nAgent Lumina is online.")
                    runOnUiThread {
                        if (result) {
                            Toast.makeText(this@SettingsActivity, "Success! Check Telegram.", Toast.LENGTH_LONG).show()
                        } else {
                            Toast.makeText(this@SettingsActivity, "Failed to send message.", Toast.LENGTH_LONG).show()
                        }
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        Toast.makeText(this@SettingsActivity, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        btnSave.setOnClickListener {
            saveSettings()
        }

        findViewById<Button>(R.id.btn_lumina_account).setOnClickListener {
            startActivity(android.content.Intent(this, AuthActivity::class.java))
        }
    }

    private fun showSetupWizard() {
        val isTermuxInstalled = try {
            packageManager.getPackageInfo("com.termux", 0)
            true
        } catch (e: Exception) {
            false
        }

        if (!isTermuxInstalled) {
            // Step 1: Install Termux
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(getString(R.string.wizard_step1_title))
                .setMessage(getString(R.string.wizard_step1_msg))
                .setPositiveButton(getString(R.string.wizard_btn_install)) { _, _ ->
                    try {
                        startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=com.termux")))
                    } catch (e: Exception) {
                        startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://f-droid.org/packages/com.termux/")))
                    }
                }
                .setNegativeButton(getString(R.string.cancel), null)
                .show()
        } else {
            // Step 2: Setup Ollama
            val cmd = "pkg update -y && pkg install ollama -y && ollama serve"
            androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(getString(R.string.wizard_step2_title))
                .setMessage(getString(R.string.wizard_step2_msg, cmd))
                .setPositiveButton(getString(R.string.wizard_btn_copy_open)) { _, _ ->
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    val clip = android.content.ClipData.newPlainText("Ollama Setup", cmd)
                    clipboard.setPrimaryClip(clip)
                    
                    Toast.makeText(this, getString(R.string.wizard_toast_copied), Toast.LENGTH_LONG).show()
                    
                    val launchIntent = packageManager.getLaunchIntentForPackage("com.termux")
                    if (launchIntent != null) startActivity(launchIntent)
                }
                .setNeutralButton(getString(R.string.wizard_btn_copy_only)) { _, _ ->
                     val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    val clip = android.content.ClipData.newPlainText("Ollama Setup", cmd)
                    clipboard.setPrimaryClip(clip)
                    Toast.makeText(this, getString(R.string.wizard_toast_simple_copied), Toast.LENGTH_SHORT).show()
                }
                .show()
        }
    }

    private fun loadSettings() {
        val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        
        // Load AI Settings
        val mode = prefs.getString("ai_mode", "cloud")
        val url = prefs.getString("local_url", "http://localhost:11434")
        val model = prefs.getString("ai_model", "gemma:2b") // Default to gemma

        if (mode == "local") {
            radioLocal.isChecked = true
            layoutLocal.visibility = View.VISIBLE
        } else {
            radioCloud.isChecked = true
            layoutLocal.visibility = View.GONE
        }
        etLocalUrl.setText(url)
        etAiModel.setText(model)

        // Load Theme Settings
        val theme = prefs.getString("app_theme", "system")
        when (theme) {
            "dark" -> radioThemeDark.isChecked = true
            "light" -> radioThemeLight.isChecked = true
            else -> radioThemeSystem.isChecked = true
        }

        // Load Telegram Settings
        etTgToken.setText(prefs.getString("tg_token", ""))
        etTgChatId.setText(prefs.getString("tg_chat_id", ""))
    }

    private fun saveSettings() {
        val prefs = getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
        val editor = prefs.edit()

        // Save AI
        val aiMode = if (radioLocal.isChecked) "local" else "cloud"
        editor.putString("ai_mode", aiMode)
        editor.putString("local_url", etLocalUrl.text.toString())
        editor.putString("ai_model", etAiModel.text.toString())
        
        // Save Theme
        val themeMode = when (radioGroupTheme.checkedRadioButtonId) {
            R.id.radio_theme_dark -> "dark"
            R.id.radio_theme_light -> "light"
            else -> "system"
        }
        editor.putString("app_theme", themeMode)

        // Save Telegram
        editor.putString("tg_token", etTgToken.text.toString())
        editor.putString("tg_chat_id", etTgChatId.text.toString())
        
        editor.apply()
        
        applyTheme(themeMode)
        
        Toast.makeText(this, "Settings Saved", Toast.LENGTH_SHORT).show()
        // No finish() here, let user see change or manually return
    }

    private fun applyTheme(themeMode: String) {
        val mode = when (themeMode) {
            "dark" -> AppCompatDelegate.MODE_NIGHT_YES
            "light" -> AppCompatDelegate.MODE_NIGHT_NO
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(mode)
        delegate.applyDayNight()
    }
}
