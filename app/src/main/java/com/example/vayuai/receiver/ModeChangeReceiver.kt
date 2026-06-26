package com.example.vayuai.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.speech.tts.TextToSpeech
import com.example.vayuai.focus.FocusMode
import com.example.vayuai.focus.FocusModeManager

class ModeChangeReceiver(private val tts: TextToSpeech? = null) : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == FocusModeManager.ACTION_MODE_CHANGED) {
            val modeName = intent.getStringExtra("mode") ?: FocusMode.NORMAL.name
            val mode = FocusMode.valueOf(modeName)

            val message = when (mode) {
                FocusMode.STUDY -> "Study mode on. WhatsApp aur Instagram block ho gaye hain. Padhai karo!"
                FocusMode.DRIVING -> "Driving mode on. Sirf voice commands. Safe chalao!"
                FocusMode.NORMAL -> "Normal mode on. Sab kuchh free hai."
            }

            tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, null)
        }
    }
}