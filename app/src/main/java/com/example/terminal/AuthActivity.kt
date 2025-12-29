package com.example.terminal

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.terminal.network.LuminaClient
import kotlinx.coroutines.launch

/**
 * Authentication Activity for user registration and login.
 * Uses the Ktor-based LuminaClient with secure credential storage.
 */
class AuthActivity : AppCompatActivity() {

    private lateinit var etEmail: EditText
    private lateinit var etPassword: EditText
    private lateinit var btnRegister: Button
    private lateinit var btnLogin: Button
    private lateinit var tvStatus: TextView
    private lateinit var progressBar: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_auth)

        initializeViews()
        setupClickListeners()
        checkExistingAuth()
    }

    private fun initializeViews() {
        etEmail = findViewById(R.id.et_auth_email)
        etPassword = findViewById(R.id.et_auth_password)
        btnRegister = findViewById(R.id.btn_auth_register)
        btnLogin = findViewById(R.id.btn_auth_login)
        tvStatus = findViewById(R.id.tv_auth_status)
        progressBar = findViewById(R.id.progress_auth)
    }

    private fun setupClickListeners() {
        btnRegister.setOnClickListener {
            handleAuthentication(isRegister = true)
        }

        btnLogin.setOnClickListener {
            handleAuthentication(isRegister = false)
        }
    }

    /**
     * Check if user is already authenticated and navigate to main activity.
     */
    private fun checkExistingAuth() {
        if (LuminaClient.isAuthenticated(this)) {
            navigateToMain()
        }
    }

    /**
     * Handle authentication (registration or login).
     * The new LuminaClient handles both flows and returns AuthResult
     * containing both access_token and api_key.
     */
    private fun handleAuthentication(isRegister: Boolean) {
        val email = etEmail.text.toString().trim()
        val password = etPassword.text.toString().trim()

        if (!validateInput(email, password)) {
            return
        }

        setLoadingState(true)
        updateStatus(if (isRegister) "Creating your account..." else "Authenticating...")

        lifecycleScope.launch {
            val result = try {
                if (isRegister) {
                    LuminaClient.register(email, password)
                } else {
                    LuminaClient.login(email, password)
                }
            } catch (e: Exception) {
                null
            }

            handleAuthResult(result)
        }
    }

    /**
     * Handle the authentication result from LuminaClient.
     */
    private fun handleAuthResult(result: com.example.terminal.network.AuthResult?) {
        if (result != null && result.token.isNotEmpty() && result.apiKey.isNotEmpty()) {
            // Securely save credentials using EncryptedSharedPreferences
            val saved = LuminaClient.saveApiKeySecurely(
                context = this@AuthActivity,
                apiKey = result.apiKey,
                token = result.token
            )

            if (saved) {
                updateStatus("Authentication complete!")
                Toast.makeText(
                    this@AuthActivity,
                    "Welcome! Your API key is securely stored.",
                    Toast.LENGTH_LONG
                ).show()
                navigateToMain()
            } else {
                updateStatus("Error: Could not save credentials securely")
                Toast.makeText(
                    this@AuthActivity,
                    "Failed to save authentication data",
                    Toast.LENGTH_SHORT
                ).show()
            }
        } else {
            val errorMessage = when {
                result == null -> "Connection failed. Please check your network."
                result.token.isEmpty() -> "Authentication failed: Invalid credentials"
                else -> "Could not generate API key. Please try again."
            }
            updateStatus("Error: $errorMessage")
            Toast.makeText(this@AuthActivity, errorMessage, Toast.LENGTH_LONG).show()
        }

        setLoadingState(false)
    }

    /**
     * Validate user input before attempting authentication.
     */
    private fun validateInput(email: String, password: String): Boolean {
        when {
            email.isBlank() -> {
                etEmail.error = "Email is required"
                return false
            }
            !android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches() -> {
                etEmail.error = "Please enter a valid email"
                return false
            }
            password.isBlank() -> {
                etPassword.error = "Password is required"
                return false
            }
            password.length < 6 -> {
                etPassword.error = "Password must be at least 6 characters"
                return false
            }
        }
        return true
    }

    /**
     * Update loading state and UI elements accordingly.
     */
    private fun setLoadingState(loading: Boolean) {
        btnRegister.isEnabled = !loading
        btnLogin.isEnabled = !loading
        etEmail.isEnabled = !loading
        etPassword.isEnabled = !loading
        progressBar.visibility = if (loading) View.VISIBLE else View.GONE
    }

    /**
     * Update status text with optional animation.
     */
    private fun updateStatus(message: String) {
        tvStatus.text = message
    }

    /**
     * Navigate to the main terminal activity.
     */
    private fun navigateToMain() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        startActivity(intent)
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        // Clear any sensitive data from memory
        etEmail.text?.clear()
        etPassword.text?.clear()
    }
}
