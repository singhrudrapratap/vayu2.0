package com.example.vayuai

import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import java.util.*

class VayuNotificationReader : NotificationListenerService(), TextToSpeech.OnInitListener {
    private lateinit var tts: TextToSpeech

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val prefs = getSharedPreferences("VayuPrefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("read_messages", false)) return

        val packageName = sbn?.packageName
        val sender = sbn?.notification?.extras?.getString("android.title")

        if (sender != null && sender != "WhatsApp" && sender != "Instagram") {
            if (packageName == "com.whatsapp") speak("Sir, WhatsApp par $sender ka message aaya hai.")
            else if (packageName == "com.instagram.android") speak("Sir, Instagram par $sender ne message kiya hai.")
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts.language = Locale("hi", "IN")
            tts.setSpeechRate(0.85f)
        }
    }
    private fun speak(text: String) { tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, null) }
    override fun onDestroy() { if (::tts.isInitialized) tts.shutdown(); super.onDestroy() }
}