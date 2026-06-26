package com.example.vayuai.call

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.telecom.TelecomManager
import android.view.accessibility.AccessibilityNodeInfo
import com.example.vayuai.focus.FocusModeManager

class CallActionHandler(private val context: Context) {

    fun pickCall() {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioManager.ringerMode = AudioManager.RINGER_MODE_NORMAL
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
                telecomManager.acceptRingingCall()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun endCall() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
                telecomManager.endCall()
                return
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        // Fallback: Simulate pressing the power button via Accessibility (if needed later)
    }

    // AccessibilityService se button click simulate karna (backup method)
    fun performCallActionViaAccessibility(service: AccessibilityService, action: String) {
        val rootNode = service.rootInActiveWindow ?: return

        when (action) {
            "pick" -> {
                // "Answer" button dhundo
                val answerNode = findNodeByText(rootNode, "Answer")
                    ?: findNodeByText(rootNode, "Pick up")
                    ?: findNodeByText(rootNode, "उठाएं")

                answerNode?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            "cut" -> {
                // "Decline" ya "End call" button dhundo
                val declineNode = findNodeByText(rootNode, "Decline")
                    ?: findNodeByText(rootNode, "Cut")
                    ?: findNodeByText(rootNode, "End call")
                    ?: findNodeByText(rootNode, "काटें")

                declineNode?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
        }
        rootNode.recycle()
    }

    private fun findNodeByText(root: AccessibilityNodeInfo, text: String): AccessibilityNodeInfo? {
        val nodes = root.findAccessibilityNodeInfosByText(text)
        return nodes.firstOrNull()
    }

    fun muteRingtone() {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioManager.ringerMode = AudioManager.RINGER_MODE_SILENT
    }

    fun unmuteRingtone() {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioManager.ringerMode = AudioManager.RINGER_MODE_NORMAL
    }
}