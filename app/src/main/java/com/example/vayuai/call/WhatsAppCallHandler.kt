package com.example.vayuai.call

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import android.util.Log
import com.example.vayuai.VayuAccessibilityService

class WhatsAppCallHandler(
    private val context: Context,
    private val tts: TextToSpeech
) {
    var isCallActive = false
    var currentCaller = ""

    // Incoming call notification ko store karo for action later
    private var lastCallSbn: StatusBarNotification? = null

    fun onNotificationPosted(sbn: StatusBarNotification) {
        val extras = sbn.notification.extras
        val title = extras.getString("android.title") ?: ""
        val text = extras.getString("android.text") ?: ""
        val isIncomingCall = sbn.packageName == "com.whatsapp" &&
                (text.contains("Incoming voice call") || text.contains("Incoming video call"))

        if (isIncomingCall && title.isNotBlank() && title != "WhatsApp") {
            currentCaller = title
            isCallActive = true
            lastCallSbn = sbn  // Notification store karo

            // Main service ko call aane ki khabar bhejo
            val intent = Intent("VAYU_CALL_INCOMING")
            intent.setPackage(context.packageName)
            intent.putExtra("caller_name", currentCaller)
            context.sendBroadcast(intent)
        }
    }

    fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName == "com.whatsapp" && isCallActive) {
            isCallActive = false
            currentCaller = ""
            lastCallSbn = null
            val intent = Intent("VAYU_CALL_STOPPED")
            intent.setPackage(context.packageName)
            context.sendBroadcast(intent)
        }
    }

    fun pickWhatsAppCall(): Boolean {
        if (!isCallActive) return false
        isCallActive = false
        
        // METHOD 1: Notification actions se click (Most reliable, heads-up notification ke buttons)
        if (tryNotificationAction(isPick = true)) return true

        // METHOD 2: Accessibility Service se find karo (Floating window ya full screen)
        val accessibilityService = VayuAccessibilityService.instance
        if (accessibilityService != null) {
            try {
                val intent = context.packageManager.getLaunchIntentForPackage("com.whatsapp")
                intent?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            } catch (e: Exception) {}
            Handler(Looper.getMainLooper()).postDelayed({
                accessibilityService.handleWhatsAppCall(isPick = true)
            }, 2000)
        }
        return true
    }

    fun cutWhatsAppCall(): Boolean {
        if (!isCallActive) return false
        isCallActive = false

        // METHOD 1: Notification actions se click
        if (tryNotificationAction(isPick = false)) return true

        // METHOD 2: Accessibility Service se find karo
        val accessibilityService = VayuAccessibilityService.instance
        if (accessibilityService != null) {
            try {
                val intent = context.packageManager.getLaunchIntentForPackage("com.whatsapp")
                intent?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            } catch (e: Exception) {}
            Handler(Looper.getMainLooper()).postDelayed({
                accessibilityService.handleWhatsAppCall(isPick = false)
            }, 2000)
        }
        return true
    }

    // 🎯 Notification action ko execute karega (Floating pe button click jaisa)
    private fun tryNotificationAction(isPick: Boolean): Boolean {
        val sbn = lastCallSbn ?: return false
        val notification = sbn.notification
        val actions = notification.actions ?: return false
        
        val targetActionTitle = if (isPick) "Answer" else "Decline"

        for (action in notification.actions) {
            if (action != null && action.title?.toString()?.contains(targetActionTitle, ignoreCase = true) == true) {
                try {
                    action.actionIntent?.send()
                    Log.d("WhatsAppCall", "✅ Notification action executed: ${action.title}")
                    return true
                } catch (e: PendingIntent.CanceledException) {
                    Log.e("WhatsAppCall", "❌ PendingIntent cancelled", e)
                }
            }
        }
        return false
    }

    fun cleanup() {
        lastCallSbn = null
    }
}
