package com.example.vayuai.voice

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log

class MessageCommandHandler private constructor(
    private val context: Context,
    private val tts: TextToSpeech
) {
    companion object {
        @Volatile
        private var instance: MessageCommandHandler? = null

        fun getInstance(context: Context, tts: TextToSpeech): MessageCommandHandler {
            return instance ?: synchronized(this) {
                instance ?: MessageCommandHandler(context, tts).also { instance = it }
            }
        }

        var isPromptActive = false
    }

    private var currentSender = ""
    private var currentAppName = ""
    private var currentContent = ""
    private var isTtsSpeaking = false
    private val handler = Handler(Looper.getMainLooper())

    private val YES_KEYWORDS = setOf(
        "haan", "han", "ha", "bata", "batao", "sunao", "padho", "padh", "yes", "ok", "okay", "bataao", "bolu", "bol",
        "हाँ", "हा", "बता", "बताओ", "सुनाओ", "पढ़ो", "पढ़", "ठीक", "बोलू", "बोल"
    )

    private val NO_KEYWORDS = setOf(
        "nahi", "nahin", "na", "mat", "no", "stop", "ignore", "chhod", "cancel", "chodo",
        "नहीं", "ना", "मत", "छोड़ो", "रहने दो", "बंद"
    )

    fun startMessagePrompt(senderName: String, appName: String, messageContent: String) {
        if (isPromptActive) return
        isPromptActive = true
        isTtsSpeaking = true

        currentSender = senderName
        currentAppName = appName
        currentContent = messageContent

        tts.setSpeechRate(1.0f)
        val promptMessage = "Sir, $senderName ka message aaya hai. Padh kar bolu?"
        tts.speak(promptMessage, TextToSpeech.QUEUE_FLUSH, null, "msg_prompt_utterance")

        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                isTtsSpeaking = false
                if (isPromptActive) enableMicLoop()
            }
            override fun onError(utteranceId: String?) {
                isTtsSpeaking = false
                if (isPromptActive) enableMicLoop()
            }
        })

        handler.postDelayed({
            if (isTtsSpeaking && isPromptActive) {
                isTtsSpeaking = false; enableMicLoop()
            }
        }, 4000)

        handler.postDelayed({ stopMessagePrompt() }, 30000)
    }

    fun processText(text: String): Boolean {
        // 🔥 FIX: Ab isTtsSpeaking check hata diya. Tu beech mein bol sakta hai!
        if (!isPromptActive) return false

        val lowerText = text.lowercase().trim()
        Log.d("MessagePromptHandler", "Processing Prompt Input: '$lowerText'")

        val isNo = NO_KEYWORDS.any { lowerText.contains(it) }
        val isYes = YES_KEYWORDS.any { lowerText.contains(it) }

        if (isNo) {
            if (isTtsSpeaking) tts.stop() // Bolna band karo
            stopMessagePrompt()
            tts.speak("Okay sir", TextToSpeech.QUEUE_FLUSH, null, null)
            return true
        } else if (isYes || lowerText.contains("message") || lowerText.contains("msg") || lowerText.contains("मैसेज")) {
            if (isTtsSpeaking) tts.stop() // Bolna band karo aur message padho
            val msgToSpeak = "Sir, $currentSender ne likha hai: $currentContent"
            stopMessagePrompt()
            tts.speak(msgToSpeak, TextToSpeech.QUEUE_FLUSH, null, null)
            return true
        }

        return false
    }

    private fun enableMicLoop() {
        if (isPromptActive && !isTtsSpeaking) {
            val intent = Intent("VAYU_FORCE_LISTEN")
            intent.setPackage(context.packageName)
            context.sendBroadcast(intent)
        }
    }

    fun stopMessagePrompt() {
        isPromptActive = false
        isTtsSpeaking = false
        handler.removeCallbacksAndMessages(null)
    }
}