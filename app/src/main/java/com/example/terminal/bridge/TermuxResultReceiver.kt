package com.example.terminal.bridge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

class TermuxResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == "com.example.terminal.TERMUX_RESULT") {
            val stdout = intent.getStringExtra("com.termux.RUN_COMMAND_STDOUT") ?: ""
            val stderr = intent.getStringExtra("com.termux.RUN_COMMAND_STDERR") ?: ""
            val exitCode = intent.getIntExtra("com.termux.RUN_COMMAND_EXIT_CODE", -1)

            val output = StringBuilder()
            if (stdout.isNotEmpty()) output.append(stdout)
            if (stderr.isNotEmpty()) output.append("\nError:\n").append(stderr)
            // if (exitCode != 0) output.append("\n[Exit Code: $exitCode]")

            Log.d("TermuxResult", "Received Output: $output")
            
            // Notify UI
            listener?.onTermuxOutput(output.toString())
        }
    }

    interface TermuxListener {
        fun onTermuxOutput(output: String)
    }

    companion object {
        var listener: TermuxListener? = null
    }
}
