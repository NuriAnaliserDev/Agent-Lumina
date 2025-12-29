package com.example.terminal.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.Service
import android.content.Intent
import android.graphics.Path
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class AgentAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.d(TAG, "AgentAccessibilityService Connected")
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // We can passively listen here, but for now we act on command.
    }

    override fun onInterrupt() {
        Log.d(TAG, "AgentAccessibilityService Interrupted")
        instance = null
    }

    override fun onDestroy() {
        super.onDestroy()
        instance = null
    }

    // --- Command Interface ---

    fun performGlobal(action: Int): Boolean {
        return performGlobalAction(action)
    }

    fun performHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun performBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun performRecents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)

    fun readScreen(): String {
        val root = rootInActiveWindow ?: return "Screen not active or restricted."
        val sb = StringBuilder()
        traverseNode(root, sb)
        return sb.toString()
    }

    private fun traverseNode(node: AccessibilityNodeInfo?, sb: StringBuilder) {
        if (node == null) return
        
        if (node.text != null && node.text.isNotEmpty()) {
            sb.append(node.text).append("\n")
        }
        
        // Content Description (often used for Images/Buttons)
        if (node.contentDescription != null && node.contentDescription.isNotEmpty()) {
             sb.append("[Desc: ${node.contentDescription}]\n")
        }

        for (i in 0 until node.childCount) {
            traverseNode(node.getChild(i), sb)
        }
    }

    fun clickText(targetText: String): String {
        val root = rootInActiveWindow ?: return "Error: No active window."
        val nodes = root.findAccessibilityNodeInfosByText(targetText)
        
        if (nodes.isNullOrEmpty()) {
            return "Error: Element with text '$targetText' not found."
        }
        
        // Try to click the first matching node or its parent
        for (node in nodes) {
            if (performClick(node)) {
                return "Clicked on '$targetText'"
            }
        }
        return "Found '$targetText' but acts (click) failed."
    }

    private fun performClick(node: AccessibilityNodeInfo?): Boolean {
        if (node == null) return false
        
        if (node.isClickable) {
            return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }
        
        // Make parent clickable?
        return performClick(node.parent)
    }

    companion object {
        var instance: AgentAccessibilityService? = null
        private const val TAG = "AgentAccessibility"
    }
}
