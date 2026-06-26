package com.example.vayuai

import android.util.Log

class EmotionEngine {

    private val TAG = "VayuEmotion"

    data class EmotionalState(
        val primaryEmotion: String,     // happy, angry, sad, stressed, sarcastic, tired, confused, neutral
        val urgency: Float,             // 0.0 to 1.0
        val confidence: Float,          // 0.0 to 1.0
        val intensity: Float            // 0.0 to 1.0 (how strong the emotion is)
    )

    data class VoiceParams(
        val speechRate: Float,          // TTS speed
        val pitch: Float,               // TTS pitch
        val volume: Float,              // AudioManager volume level (0-1)
        val pauseMs: Long               // Pause between sentences
    )

    data class UiTheme(
        val backgroundColor: String,    // Hex color
        val borderColor: String,        // Hex color
        val animation: String           // pulse, breathe, wave, blink, wink, default
    )

    data class ResponseStyle(
        val prefix: String,             // Opening phrase
        val suffix: String,             // Closing phrase
        val emoji: String,              // Visual indicator
        val shouldJoke: Boolean         // Can make witty remark?
    )

    // ========== MAIN: ANALYZE EMOTION ==========
    fun analyzeEmotion(text: String): EmotionalState {
        val lower = text.lowercase()

        // Urgency detection (emergency words)
        val urgentWords = listOf("emergency", "help", "bacha", "fire", "accident", "chor", "jaldi", "abhi", "khatra")
        val urgencyScore = urgentWords.count { lower.contains(it) } / urgentWords.size.toFloat()

        // Happy words
        val happyWords = listOf("khush", "maza", "best", "awesome", "wow", "great", "amazing", "party", "jeet", "first", "love", "like", "pasand", "achcha", "badhiya", "shandar")
        val happyCount = happyWords.count { lower.contains(it) }

        // Angry words
        val angryWords = listOf("gussa", "bekar", "slow", "hang", "kharab", "stupid", "pagal", "chor", "matlab", "irritate", "frustrate", "bhadas", "chill", "shut", "shut up")
        val angryCount = angryWords.count { lower.contains(it) }

        // Stressed words
        val stressedWords = listOf("tension", "dar", "help", "jaldi", "emergency", "pareshan", "stress", "anxiety", "nervous", "ghabra", "fear")
        val stressedCount = stressedWords.count { lower.contains(it) }

        // Sad words
        val sadWords = listOf("dukhi", "rona", "miss", "alone", "akela", "udaas", "cry", "tears", "grief", "loss", "broken", "hurt", "pain")
        val sadCount = sadWords.count { lower.contains(it) }

        // Tired words
        val tiredWords = listOf("thak", "neend", "so jau", "sleepy", "tired", "exhaust", "rest", "araam", "lazy", "kamzor")
        val tiredCount = tiredWords.count { lower.contains(it) }

        // Confused words
        val confusedWords = listOf("samajh nahi", "kya", "kaise", "kyun", "confuse", "mushkil", "complex", "weird", "strange")
        val confusedCount = confusedWords.count { lower.contains(it) }

        // Sarcasm detection (positive words with negative context OR exaggerated praise)
        val sarcasticIndicators = listOf("bada smart", "wah wah", "kya baat", "oh ho", "hmm", "achha ji", "really", "seriously", "wow great", "nice joke")
        val hasSarcasmWords = sarcasticIndicators.any { lower.contains(it) }
        val isExaggerated = (happyCount > 3 && lower.contains("tu")) || (lower.contains("smart") && lower.contains("hai"))
        val sarcasmCount = if (hasSarcasmWords || isExaggerated) 1 else 0

        // Determine primary emotion
        val emotionScores = mapOf(
            "happy" to happyCount,
            "angry" to angryCount,
            "stressed" to stressedCount,
            "sad" to sadCount,
            "tired" to tiredCount,
            "confused" to confusedCount,
            "sarcastic" to sarcasmCount
        )

        val maxEmotion = emotionScores.maxByOrNull { it.value }
        val primaryEmotion = when {
            urgencyScore > 0.5f -> "emergency"
            maxEmotion?.value ?: 0 > 0 -> maxEmotion!!.key
            else -> "neutral"
        }

        val intensity = when {
            urgencyScore > 0.5f -> urgencyScore
            maxEmotion?.value ?: 0 > 0 -> (maxEmotion!!.value / 3f).coerceIn(0.3f, 1.0f)
            else -> 0.0f
        }

        Log.d(TAG, "🎭 EMOTION: $primaryEmotion | Urgency: $urgencyScore | Intensity: $intensity")
        Log.d(TAG, "📊 Scores: Happy=$happyCount, Angry=$angryCount, Stressed=$stressedCount, Sad=$sadCount, Sarcastic=$sarcasmCount")

        return EmotionalState(
            primaryEmotion = primaryEmotion,
            urgency = urgencyScore.coerceIn(0f, 1f),
            confidence = 0.85f,
            intensity = intensity
        )
    }

    // ========== GET VOICE PARAMETERS ==========
    fun getVoiceParams(emotion: EmotionalState): VoiceParams {
        return when (emotion.primaryEmotion) {
            "happy" -> VoiceParams(
                speechRate = 1.15f,
                pitch = 1.1f,
                volume = 0.9f,
                pauseMs = 200
            )
            "angry" -> VoiceParams(
                speechRate = 0.75f,
                pitch = 0.9f,
                volume = 0.6f,
                pauseMs = 600
            )
            "stressed" -> VoiceParams(
                speechRate = 0.7f,
                pitch = 0.9f,
                volume = 0.7f,
                pauseMs = 800
            )
            "sad" -> VoiceParams(
                speechRate = 0.8f,
                pitch = 0.85f,
                volume = 0.6f,
                pauseMs = 700
            )
            "sarcastic" -> VoiceParams(
                speechRate = 1.0f,
                pitch = 1.2f,
                volume = 0.9f,
                pauseMs = 400
            )
            "tired" -> VoiceParams(
                speechRate = 0.75f,
                pitch = 0.9f,
                volume = 0.7f,
                pauseMs = 1000
            )
            "confused" -> VoiceParams(
                speechRate = 0.9f,
                pitch = 1.0f,
                volume = 0.8f,
                pauseMs = 500
            )
            "emergency" -> VoiceParams(
                speechRate = 1.3f,
                pitch = 1.25f,
                volume = 1.0f,
                pauseMs = 100
            )
            else -> VoiceParams(
                speechRate = 0.9f,
                pitch = 1.0f,
                volume = 0.85f,
                pauseMs = 300
            )
        }
    }

    // ========== GET UI THEME ==========
    fun getUiTheme(emotion: EmotionalState): UiTheme {
        return when (emotion.primaryEmotion) {
            "happy" -> UiTheme(
                backgroundColor = "#1B5E20",
                borderColor = "#00C853",
                animation = "pulse"
            )
            "angry" -> UiTheme(
                backgroundColor = "#B71C1C",
                borderColor = "#FF5252",
                animation = "breathe"
            )
            "stressed" -> UiTheme(
                backgroundColor = "#E65100",
                borderColor = "#FFAB40",
                animation = "wave"
            )
            "sad" -> UiTheme(
                backgroundColor = "#0D47A1",
                borderColor = "#448AFF",
                animation = "calm"
            )
            "sarcastic" -> UiTheme(
                backgroundColor = "#4A148C",
                borderColor = "#E040FB",
                animation = "wink"
            )
            "tired" -> UiTheme(
                backgroundColor = "#263238",
                borderColor = "#78909C",
                animation = "slow"
            )
            "confused" -> UiTheme(
                backgroundColor = "#F57F17",
                borderColor = "#FFD54F",
                animation = "question"
            )
            "emergency" -> UiTheme(
                backgroundColor = "#D50000",
                borderColor = "#FF1744",
                animation = "blink"
            )
            else -> UiTheme(
                backgroundColor = "#1C1C1E",
                borderColor = "#4285F4",
                animation = "default"
            )
        }
    }

    // ========== GET RESPONSE STYLE ==========
    fun getResponseStyle(emotion: EmotionalState): ResponseStyle {
        return when (emotion.primaryEmotion) {
            "happy" -> ResponseStyle(
                prefix = "Sir! ",
                suffix = " Aapki khushi meri khushi!",
                emoji = "🎉",
                shouldJoke = true
            )
            "angry" -> ResponseStyle(
                prefix = "Sir, main samajhta hoon. ",
                suffix = " Shant ho jaiye, main hoon na.",
                emoji = "😌",
                shouldJoke = false
            )
            "stressed" -> ResponseStyle(
                prefix = "Sir, shant raho. ",
                suffix = " Main aapke saath hoon, sab theek hoga.",
                emoji = "🤗",
                shouldJoke = false
            )
            "sad" -> ResponseStyle(
                prefix = "Sir... ",
                suffix = " Kuchh bhi ho, main aapke saath hoon.",
                emoji = "💙",
                shouldJoke = false
            )
            "sarcastic" -> ResponseStyle(
                prefix = "Haan haan sir! ",
                suffix = " Lekin sach bolun toh... aapne banaya hai, smart toh hona hi tha! 😉",
                emoji = "😏",
                shouldJoke = true
            )
            "tired" -> ResponseStyle(
                prefix = "Sir, aap thake hue lag rahe hain. ",
                suffix = " Araam kariye, main sambhal lunga.",
                emoji = "😴",
                shouldJoke = false
            )
            "confused" -> ResponseStyle(
                prefix = "Sir, tension mat lo. ",
                suffix = " Main samjha dunga, bas thoda time do.",
                emoji = "🤔",
                shouldJoke = false
            )
            "emergency" -> ResponseStyle(
                prefix = "🚨 EMERGENCY MODE! ",
                suffix = " Main abhi action le raha hoon sir!",
                emoji = "⚡",
                shouldJoke = false
            )
            else -> ResponseStyle(
                prefix = "Ji sir. ",
                suffix = "",
                emoji = "",
                shouldJoke = false
            )
        }
    }

    // ========== FORMAT FINAL RESPONSE ==========
    fun formatResponse(emotion: EmotionalState, baseResponse: String): String {
        val style = getResponseStyle(emotion)
        val emoji = style.emoji
        val prefix = style.prefix
        val suffix = style.suffix

        return when {
            emotion.primaryEmotion == "emergency" -> {
                "$emoji $prefix\n$baseResponse\n$suffix"
            }
            emotion.intensity > 0.7f -> {
                "$emoji $prefix$baseResponse$suffix"
            }
            emotion.intensity > 0.4f -> {
                "$prefix$baseResponse$suffix"
            }
            else -> {
                baseResponse
            }
        }
    }

    // ========== SHOULD ADD WITTY REMARK? ==========
    fun shouldAddWittyRemark(emotion: EmotionalState): Boolean {
        return emotion.primaryEmotion == "happy" ||
                emotion.primaryEmotion == "sarcastic" ||
                (emotion.primaryEmotion == "neutral" && emotion.intensity < 0.3f)
    }

    // ========== GET WITTY REMARK ==========
    fun getWittyRemark(context: String = ""): String {
        val remarks = listOf(
            "Sir, aapke bina main ek dumb phone hoon.",
            "Main toh sirf 10% smart hoon, aap aur commands do!",
            "Iron Man banne ka sapna dekh raha hoon sir, thoda time do.",
            "Mera processor aapke liye 24x7 ready hai sir!",
            "Rudrapratap Singh ne banaya hai, kharab kaise ho sakta hoon?",
            "Sir, main JARVIS nahi hoon... abhi tak!",
            "Aapki seva mein hamesha tatpar, sir!"
        )
        return remarks.random()
    }
}