package com.example.vayuai

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.*

class VayuAccessibilityService : AccessibilityService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        // === GATE 1: Do absolutely nothing unless a command is pending ===
        val command = AccessibilityBridge.pendingCommand.value ?: return

        // === GATE 2: Only process WhatsApp window events ===
        if (event.packageName?.toString()?.contains("whatsapp") != true) return

        val rootNode = rootInActiveWindow ?: return

        // === GATE 3: Detect and destroy the "parrot" text ===
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
            val newText = event.text?.joinToString("") ?: ""
            if (newText.contains(command.originalTranscript as CharSequence, ignoreCase = true) ||
                (command.originalTranscript as CharSequence).contains(newText, ignoreCase = true)
            ) {
                clearTextField(event.source)
                rootNode.recycle()
                return
            }
        }

        // === EXECUTE REAL COMMAND ===
        when (command.type) {
            AccessibilityCommand.CommandType.SEND_WHATSAPP -> {
                performWhatsAppSend(rootNode, command)
            }
            else -> {
                AccessibilityBridge.signalCompletion(command.id, false)
            }
        }
        rootNode.recycle()
    }

    private fun performWhatsAppSend(rootNode: AccessibilityNodeInfo, command: AccessibilityCommand) {
        val textFields = rootNode.findAccessibilityNodeInfosByViewId("com.whatsapp:id/entry")
            ?: rootNode.findAccessibilityNodeInfosByViewId("com.whatsapp:id/et_text")
            ?: rootNode.findAccessibilityNodeInfosByViewId("com.whatsapp:id/compose")

        val textField = textFields?.firstOrNull()
        if (textField == null) {
            AccessibilityBridge.signalCompletion(command.id, false)
            return
        }

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, command.message)
        }
        textField.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)

        val sendButtons = rootNode.findAccessibilityNodeInfosByViewId("com.whatsapp:id/send")
            ?: rootNode.findAccessibilityNodeInfosByViewId("com.whatsapp:id/send_button")

        val sent = sendButtons?.firstOrNull()?.performAction(AccessibilityNodeInfo.ACTION_CLICK) ?: false

        textField.recycle()
        sendButtons?.forEach { it.recycle() }
        AccessibilityBridge.signalCompletion(command.id, sent)
    }

    private fun clearTextField(node: AccessibilityNodeInfo?) {
        node?.let {
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
            }
            it.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            it.recycle()
        }
    }

    // WhatsApp call pick/cut logic
    fun handleWhatsAppCall(isPick: Boolean) {
        isPickAction = isPick
        callActionRetries = 0
        if (callActionHandler == null) {
            callActionHandler = Handler(Looper.getMainLooper())
        }
        callActionRunnable = Runnable { performCallAction() }
        callActionHandler?.post(callActionRunnable!!)
    }

    private fun performCallAction() {
        callActionRetries++
        if (callActionRetries > 15) return

        val rootNode = rootInActiveWindow ?: return
        val targetIds = if (isPickAction) {
            listOf("com.whatsapp:id/answer", "com.whatsapp:id/call_answer", "com.whatsapp:id/btn_accept")
        } else {
            listOf("com.whatsapp:id/reject", "com.whatsapp:id/call_reject", "com.whatsapp:id/btn_decline")
        }

        for (id in targetIds) {
            rootNode.findAccessibilityNodeInfosByViewId(id)?.firstOrNull()?.let {
                if (it.isClickable) {
                    it.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    return
                }
            }
        }
        callActionHandler?.postDelayed(callActionRunnable!!, 400)
    }

    override fun onInterrupt() {
        AccessibilityBridge.clear()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        callActionHandler?.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        var instance: VayuAccessibilityService? = null
        private var isPickAction = false
        private var callActionHandler: Handler? = null
        private var callActionRunnable: Runnable? = null
        private var callActionRetries = 0
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }
}