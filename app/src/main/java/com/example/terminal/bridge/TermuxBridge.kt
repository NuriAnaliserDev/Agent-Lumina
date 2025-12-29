package com.example.terminal.bridge

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.app.PendingIntent
import android.util.Log

object TermuxBridge {

    private const val TERMUX_SERVICE_NAME = "com.termux.app.RunCommandService"
    private const val TERMUX_PACKAGE_NAME = "com.termux"
    private const val ACTION_EXECUTE = "com.termux.RUN_COMMAND"
    private const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
    private const val EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH"
    private const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
    private const val EXTRA_PENDING_INTENT = "com.termux.RUN_COMMAND_PENDING_INTENT"

    fun executeCommand(context: Context, command: String, args: Array<String> = emptyArray(), workDir: String = "/data/data/com.termux/files/home") {
        // Create explicit intent for Termux Service
        val intent = Intent()
        intent.setClassName(TERMUX_PACKAGE_NAME, TERMUX_SERVICE_NAME)
        intent.action = ACTION_EXECUTE
        
        // Termux typically expects an executable path (e.g. /data/data/com.termux/files/usr/bin/bash)
        // To make it flexible, we usually run "bash -c 'your command'"
        
        intent.putExtra(EXTRA_COMMAND_PATH, "/data/data/com.termux/files/usr/bin/bash")
        
        // Construct the full command properly handled by bash
        // We need to quote arguments that contain spaces to prevent splitting
        val fullCommand = if (args.isEmpty()) {
            command 
        } else {
            val joinedArgs = args.joinToString(" ") { arg ->
                if (arg.contains(" ") && !arg.startsWith("'") && !arg.startsWith("\"")) {
                    "'$arg'"
                } else {
                    arg
                }
            }
            "$command $joinedArgs"
        }

        intent.putExtra(EXTRA_ARGUMENTS, arrayOf("-c", fullCommand))
        intent.putExtra(EXTRA_WORKDIR, workDir)

        // Setup PendingIntent to receive result
        val resultIntent = Intent(context, TermuxResultReceiver::class.java)
        resultIntent.action = "com.example.terminal.TERMUX_RESULT"
        
        // FLAG_MUTABLE is required for Termux to fill in the extras (stdout/stderr)
        val flags = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
             PendingIntent.FLAG_UPDATE_CURRENT
        }
        
        val pending = PendingIntent.getBroadcast(context, 0, resultIntent, flags)
        intent.putExtra(EXTRA_PENDING_INTENT, pending)

        try {
            // Must start foreground service for result to be reliable in newer Android
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                 context.startForegroundService(intent)
            } else {
                 context.startService(intent)
            }
            Log.d("TermuxBridge", "Sent command to Termux: $fullCommand")
        } catch (e: Exception) {
            Log.e("TermuxBridge", "Failed to start Termux service: ${e.message}")
            // Show error to user since they are debugging on device
            android.widget.Toast.makeText(context, "Termux Error: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
        }
    }
}
