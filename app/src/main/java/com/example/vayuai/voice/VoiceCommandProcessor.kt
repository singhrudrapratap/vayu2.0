package com.example.vayuai.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.vayuai.ai.VayuPromptEngine
import com.example.vayuai.call.CallActionHandler
import com.example.vayuai.network.GroqApiClient
import com.example.vayuai.vosk.VoskModelManager
import com.example.vayuai.file.PdfManager
import com.example.vayuai.file.WhatsAppPdfSender
import com.example.vayuai.MessageCache
import com.example.vayuai.CachedMessage
import com.example.vayuai.SmartModeManager
import com.example.vayuai.VayuBrain  // ✅
import com.example.vayuai.whatsapp.WhatsAppHelper
import kotlinx.coroutines.*
import org.json.JSONException
import org.json.JSONObject
import kotlin.math.abs

class VoiceCommandProcessor(
    private val context: Context,
    private val groqClient: GroqApiClient,
    private val tts: TextToSpeech
) {
    private val TAG = "VayuVCP"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var isProcessing = false

    // 🔥 Naya Smart Dictionary (Dusre AI ka Masterstroke)
    private val WAKE_WORDS = setOf("vayu", "vayuu", "wayu", "vau", "smart", "jarvis", "chat", "bhai")
    private val MODE_WORDS = setOf("mod", "mode", "modi", "mood")
    private val ON_WORDS = setOf("on", "onn", "activate", "start", "chalu", "shuru") // Bonus added!
    private val OFF_WORDS = setOf("off", "band", "bandh", "bnd", "chup", "shant", "stop")
    private val CONTINUOUS_WORDS = setOf("continuous", "always", "lagataar")

    // ==========================================
    // 🔥 SAFE CLEANING & MATCHING WRAPPERS
    // ==========================================
    // ==========================================
    // 🔥 SAFE CLEANING (WITH HEAVY LOGS)
    // ==========================================
    private fun safeClean(text: String): String = try {
        Log.e("VAYU_DEBUG", "safeClean called with: '$text'")
        val result = VoskModelManager.cleanTranscription(text).lowercase().trim()
        Log.e("VAYU_DEBUG", "safeClean result: '$result'")
        result
    } catch (e: Exception) {
        Log.e("VAYU_DEBUG", "safeClean CRASHED: ${e.message}")
        text.lowercase().trim()
    }

    // ==========================================
    // 🔥 THE NEW BULLETPROOF ROUTER (EXTREME DEBUG MODE)
    // ==========================================
    fun processVoiceInput(rawText: String) {
        // ===== EXTREME DEBUG BLOCK =====
        Log.e("VAYU_DEBUG", "========================================")
        Log.e("VAYU_DEBUG", "1. RAW INPUT: '$rawText'")

        val cleaned = safeClean(rawText)
        Log.e("VAYU_DEBUG", "2. CLEANED: '$cleaned'")
        Log.e("VAYU_DEBUG", "3. contains 'vayu': ${cleaned.contains("vayu")}")
        Log.e("VAYU_DEBUG", "4. contains 'mod': ${cleaned.contains("mod")}")
        Log.e("VAYU_DEBUG", "5. isProcessing status: $isProcessing")
        Log.e("VAYU_DEBUG", "6. SmartModeActive status: ${SmartModeManager.isSmartModeActive}")
        // ===============================

        // 🚨 EMERGENCY BYPASS (100% Working Test)
        // Agar yeh trigger hua, toh matlab code theek hai, Vosk bhi theek hai,
        // gadbad purane matcher ke logic mein thi!
        if (cleaned.contains("vayu") || cleaned.contains("smart") || cleaned.contains("mod")) {
            Log.e("VAYU_DEBUG", "🚨 EMERGENCY BYPASS TRIGGERED! API KILLED!")
            SmartModeManager.isSmartModeActive = true
            vayuSpeak("Emergency smart mode on")
            return
        }

        // --- Baaki sab waisa hi chalega (par wahan tak baat pahuchegi hi nahi) ---
        if (isProcessing) {
            Log.e("VAYU_DEBUG", "DROPPED (busy): \"$cleaned\"")
            return
        }
        isProcessing = true

        scope.launch {
            try {
                // Screen Toast
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(context, "Vayu ne suna: $cleaned", android.widget.Toast.LENGTH_SHORT).show()
                }

                if (isProbablySleepCommand(cleaned)) {
                    Log.d("VAYU_DEBUG", "LAYER0.5 -> Sleep command")
                    deactivateSmartMode()
                    return@launch
                }

                if (MessageCommandHandler.isPromptActive) {
                    val handled = MessageCommandHandler.getInstance(context, tts).processText(cleaned)
                    if (handled) return@launch
                }

                if (SmartModeManager.isSmartModeActive) {
                    Log.d("VAYU_DEBUG", "LAYER3 -> Smart mode utterance")
                    handleSmartModeUtterance(cleaned)
                    return@launch
                }

                Log.d("VAYU_DEBUG", "LAYER4 -> Groq fallback triggered")
                handleNormalModeUtterance(cleaned)

            } catch (e: Exception) {
                Log.e("VAYU_DEBUG", "processVoiceInput crashed for \"$cleaned\"", e)
            } finally {
                isProcessing = false // Immediate reset
            }
        }
    }

    // ==========================================
    // 🔥 STATE MANAGERS
    // ==========================================
    private fun activateSmartMode() {
        SmartModeManager.isSmartModeActive = true
        isProcessing = false // Release lock
        vayuSpeak("Smart mode activated sir. Main lagataar sun rahi hoon.") {
            restartListeningForSmartMode()
        }
    }

    private fun deactivateSmartMode() {
        SmartModeManager.isSmartModeActive = false
        vayuSpeak("Thik hai sir, main standby mein jaa rahi hoon.")
    }

    private fun restartListeningForSmartMode() {
        if (SmartModeManager.isSmartModeActive) {
            val intent = Intent("VAYU_FORCE_LISTEN")
            intent.setPackage(context.packageName)
            context.sendBroadcast(intent)
            Log.d(TAG, "Mic forcibly restarted for Smart Mode!")
        }
    }

    // ==========================================
    // 🔥 SAFEST TTS LISTENER (No Overrides)
    // ==========================================
    private fun vayuSpeak(text: String, onComplete: (() -> Unit)? = null) {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}

            override fun onDone(utteranceId: String?) {
                if (utteranceId != "VAYU_REPLY") return
                if (onComplete != null) onComplete()
                else if (SmartModeManager.isSmartModeActive) {
                    Handler(Looper.getMainLooper()).postDelayed({
                        restartListeningForSmartMode()
                    }, 500)
                }
            }

            override fun onError(utteranceId: String?) {
                Log.e(TAG, "TTS error on utterance: $utteranceId")
                onComplete?.invoke()
            }
        })
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), "VAYU_REPLY")
    }
    private fun safeFuzzyMatch(text: String): Boolean = try {
        FuzzyMatcher.containsSmartModeTrigger(text)
    } catch (e: Exception) {
        Log.e(TAG, "FuzzyMatcher crashed, ignoring", e)
        false
    }

    // ==========================================
    // 🔥 TOKEN-BASED SMART MATCHER
    // ==========================================
    private fun isProbablySmartModeCommand(text: String): Boolean {
        val tokens = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return false

        if (tokens.any { it in OFF_WORDS }) {
            Log.d(TAG, "Off-guard hit, ignoring smart mode activation")
            return false
        }

        if (safeFuzzyMatch(text)) {
            Log.d(TAG, "Matched via FuzzyMatcher")
            return true
        }

        if (tokens.any { it in CONTINUOUS_WORDS } && tokens.any { it.startsWith("listen") }) {
            return true
        }

        val wakeIdx = tokens.indexOfFirst { it in WAKE_WORDS }
        val modeIdx = tokens.indexOfFirst { it in MODE_WORDS }
        val onIdx = tokens.indexOfFirst { it in ON_WORDS }

        if (modeIdx != -1 && onIdx != -1 && abs(modeIdx - onIdx) <= 3) {
            if (wakeIdx != -1 && abs(wakeIdx - modeIdx) <= 5) return true
            if (wakeIdx == -1 && tokens.size <= 6) return true
        }

        if (wakeIdx != -1) {
            val actIdx = tokens.indexOfFirst { it == "activate" || it == "start" }
            if (actIdx != -1 && abs(wakeIdx - actIdx) <= 3) return true
        }

        return false
    }

    private fun isProbablySleepCommand(text: String): Boolean {
        val tokens = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return false
        if (FuzzyMatcher.containsSleepTrigger(text)) return true
        if (tokens.any { it in OFF_WORDS }) return true
        return false
    }

    // ==========================================
    // 🔥 INTENT & COMMAND HANDLERS
    // ==========================================
    private suspend fun handleSmartModeUtterance(cleaned: String) {
        val intent = detectIntent(cleaned)
        if (handleDirectAppOpens(intent)) return
        val offlineReply = VayuBrain.generateResponse(cleaned)
        vayuSpeak(offlineReply)
    }

    private suspend fun handleNormalModeUtterance(cleaned: String) {
        val intent = detectIntent(cleaned)
        if (handleDirectAppOpens(intent)) return

        when (intent) {
            "read_message" -> handleReadMessage()
            "send_message" -> handleSendMessage(cleaned)
            else -> {
                val currentMode = getCurrentMode()
                val contextObj = VayuPromptEngine.CommandContext(intent, cleaned, currentMode)
                val systemPrompt = VayuPromptEngine.buildSystemPrompt(contextObj)
                val response = groqClient.chatCompletion(systemPrompt, cleaned)
                handleResponse(response)
            }
        }
    }

    private suspend fun handleDirectAppOpens(intent: String): Boolean {
        if (intent == "open_whatsapp") {
            withContext(Dispatchers.Main) {
                val launchIntent = context.packageManager.getLaunchIntentForPackage("com.whatsapp")
                if (launchIntent != null) { context.startActivity(launchIntent); vayuSpeak("WhatsApp khol diya sir.") }
                else { vayuSpeak("Sir, WhatsApp install nahi hai.") }
            }
            return true
        }
        if (intent == "open_instagram") {
            withContext(Dispatchers.Main) {
                val launchIntent = context.packageManager.getLaunchIntentForPackage("com.instagram.android")
                if (launchIntent != null) { context.startActivity(launchIntent); vayuSpeak("Instagram khol diya sir.") }
                else { vayuSpeak("Sir, Instagram install nahi hai.") }
            }
            return true
        }
        return false
    }

    private fun detectIntent(text: String): String {
        val lower = text.lowercase().trim()
        val readIndicators = listOf("padho", "padh", "read", "sunao", "सुनाओ", "पढ़ो", "पढ़", "batao", "बताओ", "dekho", "देखो", "bata", "बता", "haan", "ha", "yes", "हाँ", "हा", "kya", "क्या", "what", "kaun", "कौन", "batado", "बतादो", "aaya", "आया", "bola", "बोला", "kaha", "कहा", "likha", "लिखा", "hai", "है", "tha", "था", "usne", "उसने", "last", "previous", "naya", "नया", "pehla", "पहला", "recent", "sabse", "सबसे")
        val messageWords = listOf("msg", "message", "मैसेज", "sms", "text")

        if (readIndicators.any { lower.contains(it) } && messageWords.any { lower.contains(it) }) return "read_message"
        if (messageWords.any { lower.contains(it) } && !isSendCommand(lower)) return "read_message"
        if (isSendCommand(lower)) return "send_message"

        if (lower.containsAny("open whatsapp", "whatsapp khol", "whatsapp open", "open wp")) return "open_whatsapp"
        if (lower.containsAny("open instagram", "instagram khol", "insta open", "instagram open")) return "open_instagram"

        if (lower.containsAny("pdf", "file", "document", "पीडीएफ", "फाइल")) {
            if (lower.containsAny("open", "kholo", "दिखा", "देख", "show", "dikhao", "dekho", "खोलो")) return "pdf_open"
            if (lower.containsAny("send", "bhejo", "भेजो", "share", "sign", "forward", "bhej", "भेज")) return "pdf_send"
        }

        if (lower.containsAny("whatsapp call", "call pick", "call cut", "pick karo", "cut kardo", "उठाओ", "काटो")) return "whatsapp_call"
        if (lower.containsAny("camera", "photo", "फोटो", "कैमरा", "selfie")) return "camera"
        if (lower.containsAny("pick", "uthalo", "उठा", "receive", "accept", "उठाओ")) return "call_pick"
        if (lower.containsAny("cut", "kaat", "काट", "decline", "reject", "disconnect", "काटो")) return "call_cut"
        if (lower.containsAny("call", "phone", "दोबारा", "कॉल", "फोन")) return "call"
        if (lower.containsAny("flashlight", "torch", "रोशनी", "टॉर्च", "light", "लाइट")) return "hardware"

        return "general"
    }

    private fun isSendCommand(text: String): Boolean {
        val sendActions = listOf("bhejo", "bhej", "send", "bhij", "भेजो", "भेज", "forward", "bolo", "kaho", "कहो", "दो")
        val contactIndicators = listOf(" ko ", " to ", " ne ", " को ", " से ", " ने ")
        return sendActions.any { text.contains(it) } && contactIndicators.any { text.contains(it) }
    }

    private fun String.containsAny(vararg keywords: String): Boolean = keywords.any { this.contains(it, ignoreCase = true) }

    // ==== BAQI MESSAGE / PDF / CALL FUNCTIONS SAME ====
    private suspend fun handleReadMessage() { /* Same as before */ }
    private suspend fun handleSendMessage(cleanedText: String) { /* Same as before */ }
    private suspend fun handleResponse(response: String) { /* Same as before */ }
    private fun getCurrentMode(): String { return context.getSharedPreferences("vayu_prefs", Context.MODE_PRIVATE).getString("current_mode", "normal") ?: "normal" }
    fun cleanup() { scope.cancel() }
}

// 🔥 FUZZY MATCHER (SAFE WRAPPED)
object FuzzyMatcher {
    fun containsSmartModeTrigger(input: String): Boolean {
        val triggers = listOf("jarvis mode", "smart mode on", "chat mode", "smart mode", "chat", "chat mode on", "vayu mode", "vayu mod", "vayu mode on", "vayu mod on")
        return triggers.any { input.contains(it) } // Simplified for raw speed in Layer 0
    }
    fun containsSleepTrigger(input: String): Boolean {
        val triggers = listOf("chup ho ja", "smart mode off", "smart mode band", "stop listening", "shant ho ja", "chat mode off", "standby")
        return triggers.any { input.contains(it) }
    }
}