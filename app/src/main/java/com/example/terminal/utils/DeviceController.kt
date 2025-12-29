package com.example.terminal.utils

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.widget.Toast

class DeviceController(private val context: Context) {

    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator

    fun toggleFlashlight(enable: Boolean) {
        try {
            val cameraId = cameraManager.cameraIdList[0] // Usually back camera
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                cameraManager.setTorchMode(cameraId, enable)
            }
        } catch (e: Exception) {
            Toast.makeText(context, "Error toggling flashlight: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun vibrate(durationMs: Long = 200) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(durationMs)
        }
    }

    fun openWifiSettings() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val panelIntent = Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
                context.startActivity(panelIntent)
            } else {
                 val intent = Intent(Settings.ACTION_WIFI_SETTINGS)
                 context.startActivity(intent)
            }
        } catch (e: Exception) {
             Toast.makeText(context, "Unable to open Wi-Fi settings", Toast.LENGTH_SHORT).show()
        }
    }

    fun makeCall(phoneNumber: String) {
        try {
            val intent = Intent(Intent.ACTION_CALL)
            intent.data = android.net.Uri.parse("tel:$phoneNumber")
            intent.flags = Intent.FLAG_ACTIVITY_NEW_TASK
            context.startActivity(intent)
        } catch (e: SecurityException) {
            Toast.makeText(context, "Permission denied for calling", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(context, "Error Calling: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    suspend fun launchApp(appName: String): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val pm = context.packageManager
        // optimize: GET_META_DATA might be slow, usually meant for specific checks. 
        // using 0 or MATCH_DEFAULT_ONLY might be faster if we just want titles.
        val packages = pm.getInstalledApplications(android.content.pm.PackageManager.GET_META_DATA)

        var bestMatch: String? = null
        var bestMatchPackage: String? = null

        // Simple fuzzy search
        for (app in packages) {
            val label = pm.getApplicationLabel(app).toString()
            if (label.contains(appName, ignoreCase = true)) {
                // Heuristic: Exact match is better than partial
                if (label.equals(appName, ignoreCase = true)) {
                    bestMatch = label
                    bestMatchPackage = app.packageName
                    break 
                }
                // Keep first partial match
                if (bestMatch == null) {
                    bestMatch = label
                    bestMatchPackage = app.packageName
                }
            }
        }

        if (bestMatchPackage != null) {
            try {
                val launchIntent = pm.getLaunchIntentForPackage(bestMatchPackage)
                if (launchIntent != null) {
                    launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(launchIntent)
                    "Launching $bestMatch..."
                } else {
                    "App found ($bestMatch) but cannot be launched."
                }
            } catch (e: Exception) {
                "Error launching app: ${e.message}"
            }
        } else {
            "App '$appName' not found installed on this phone."
        }
    }
}
