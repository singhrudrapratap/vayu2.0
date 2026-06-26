package com.example.vayuai

// 🔥 Ye saare IMPORTS add kiye hain taaki red lines na aayen
import android.app.Notification
import android.content.Context
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import android.util.Log
import com.example.vayuai.voice.MessageCommandHandler // 🔥 NAYA IMPORT: Interactive handler ke liye
import kotlinx.coroutines.*
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import android.speech.tts.UtteranceProgressListener
import android.content.Intent

class VayuNotificationService : NotificationListenerService() {

    private lateinit var tts: TextToSpeech
    private val messageCache = MessageCache.getInstance() // 🔥 Vayu ki memory connect ho gayi
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // Track which messages we've already announced to avoid duplicates
    private val announcedKeys = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    private val targetPackages = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "com.google.android.apps.messaging",
        "com.android.mms" // SMS ke liye
    )

    override fun onCreate() {
        super.onCreate()
        initTTS()
        startCacheCleanup()
        Log.d("VayuNotification", "Vayu Notification Service Started (Stateful & Interactive)")
    }

    private fun initTTS() {
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = tts.setLanguage(Locale("hi", "IN"))
                if (result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setSpeechRate(1.0f)
                    tts.setPitch(1.0f)
                }
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!shouldProcessNotification(sbn)) return

        val extras = sbn.notification.extras
        val sender = extractSender(extras, sbn) ?: return
        val message = extractMessage(extras) ?: return

        // "You" (Khud ke bheje messages) ko ignore karo
        if (sender.equals("You", ignoreCase = true)) return

        // Create unique key to prevent duplicate announcements
        val uniqueKey = "${sbn.packageName}_${sender}_${message.hashCode()}"

        if (announcedKeys.contains(uniqueKey)) return
        announcedKeys.add(uniqueKey)

        // 🔥 STEP 1: Message ko chupchaap Cache mein save karo
        val cachedMsg = messageCache.addMessage(sender, message, sbn.packageName)

        // 🔥 STEP 2: Interactive Prompt Chalu Karo (Naya Flow)
        announceSenderOnly(cachedMsg)
    }

    private fun shouldProcessNotification(sbn: StatusBarNotification): Boolean {
        if (sbn.packageName !in targetPackages) return false
        if (sbn.isOngoing) return false
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
        return isMessageReadingEnabled()
    }

    private fun extractSender(extras: Bundle, sbn: StatusBarNotification): String? {
        return extras.getString(Notification.EXTRA_TITLE)
            ?: extras.getString(Notification.EXTRA_CONVERSATION_TITLE)
            ?: extras.getParcelableArray(Notification.EXTRA_MESSAGES)
                ?.firstOrNull()
                ?.let { it as? Bundle }
                ?.getString("sender")
            ?: sbn.notification.tickerText?.toString()?.substringBefore(":")
    }

    private fun extractMessage(extras: Bundle): String? {
        return extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
    }

    // 👇👇👇 TERA NAYA INTERACTIVE FUNCTION 👇👇👇
    private fun announceSenderOnly(message: CachedMessage) {
        // State set karo
        VayuStateManager.isMessagePromptActive = true
        VayuStateManager.pendingSenderName = message.senderName

        val text = "Sir, ${message.senderName} ka message aaya hai. Padh kar bolu?"

        // TTS listener setup taaki bolne ke baad hi mic on ho
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                // Bolna khatam hua? Ab Mic on karo
                val intent = Intent("VAYU_FORCE_LISTEN")
                sendBroadcast(intent)
            }
            override fun onError(utteranceId: String?) {}
        })

        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "PROMPT_READ_MESSAGE")
    }
    // 👆👆👆 YAHAN TAK 👆👆👆

    private fun isMessageReadingEnabled(): Boolean {
        return getSharedPreferences("vayu_prefs", Context.MODE_PRIVATE)
            .getBoolean("message_announcements", true) // Default chalu rahega
    }

    private fun startCacheCleanup() {
        serviceScope.launch {
            while (isActive) {
                delay(60_000) // Har 1 minute baad check karega
                messageCache.cleanExpired()

                if (announcedKeys.size > 50) {
                    announcedKeys.clear() // Cache ko overfill hone se bachayega
                }
            }
        }
    }

    override fun onDestroy() {
        if (::tts.isInitialized) {
            tts.stop()
            tts.shutdown()
        }
        serviceScope.cancel()
        super.onDestroy()
    }
}