package com.example.vayuai.call

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.util.Log
// 🔥 Unused import ko bhi hata diya hai

class CallCommandHandler(
    private val context: Context,
    private val tts: TextToSpeech
) {
    companion object {
        var isCallActive = false
        var isRinging = false
    }

    private var isTtsSpeaking = false
    private val handler = Handler(Looper.getMainLooper())
    private var timeoutRunnable: Runnable? = null

    private val PICK_KEYWORDS = setOf("pick", "utha", "uthalo", "uthao", "accept", "receive", "haan", "han", "yes", "ok", "okay", "lelo")
    private val CUT_KEYWORDS = setOf("cut", "kaat", "kaatdo", "kat", "reject", "no", "nahi", "na", "decline", "end", "stop", "bus", "hat")

    fun startCallMode(callerName: String) {
        if (isCallActive) return
        isCallActive = true
        isRinging = true
        isTtsSpeaking = true

        tts.setSpeechRate(0.85f)
        val message = "Sir, $callerName ka call aa raha hai. Pick karu ya cut kar du?"
        tts.speak(message, TextToSpeech.QUEUE_FLUSH, null, "call_announce_utterance")

        tts.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                isTtsSpeaking = false
                if (isRinging) enableMicLoop()
            }
            override fun onError(utteranceId: String?) {
                isTtsSpeaking = false
                if (isRinging) enableMicLoop()
            }
        })

        handler.postDelayed({ if (isTtsSpeaking && isRinging) { isTtsSpeaking = false; enableMicLoop() } }, 3500)
        handler.postDelayed({ stopCallMode() }, 120000)
    }

    fun processText(text: String) {
        if (!isCallActive || isTtsSpeaking) return

        val lowerText = text.lowercase().trim()
        Log.d("CallHandler", "Processing Call Command: '$lowerText'")

        val isPick = PICK_KEYWORDS.any { lowerText.contains(it) }
        val isCut = CUT_KEYWORDS.any { lowerText.contains(it) }

        if (isPick) {
            stopCallMode()
            tts.speak("Call pick kar raha hoon", TextToSpeech.QUEUE_FLUSH, null, null)
            executePick()
        } else if (isCut) {
            stopCallMode()
            tts.speak("Call cut kar raha hoon", TextToSpeech.QUEUE_FLUSH, null, null)
            executeCut()
        } else {
            // Ignore unmatched words silently (Prevents echo loop)
            Log.d("CallHandler", "Ignoring non-call command")
        }
    }

    fun stopRinging() {
        isRinging = false
        if (isCallActive) {
            Log.d("CallHandler", "Call stopped ringing, turning off call mic.")
            stopCallMode()
        }
    }

    private fun enableMicLoop() {
        if (isCallActive && isRinging && !isTtsSpeaking) {
            val intent = Intent("VAYU_FORCE_LISTEN")
            intent.setPackage(context.packageName)
            context.sendBroadcast(intent)
        }
    }

    // 🔥 NAYA FIX: Purana reader hat gaya hai, ab sirf CallActionHandler bacha hai
    private fun executePick() {
        Log.d("CallHandler", "Executing Pick Call via CallActionHandler")
        CallActionHandler(context).pickCall()
    }

    // 🔥 NAYA FIX: Purana reader hat gaya hai, ab sirf CallActionHandler bacha hai
    private fun executeCut() {
        Log.d("CallHandler", "Executing End Call via CallActionHandler")
        CallActionHandler(context).endCall()
    }

    fun stopCallMode() {
        isCallActive = false
        isRinging = false
        isTtsSpeaking = false
        handler.removeCallbacksAndMessages(null)
        Log.d("CallHandler", "Call mode completely stopped")
    }

    fun isActive(): Boolean = isCallActive

    fun cleanup() { stopCallMode() }
}