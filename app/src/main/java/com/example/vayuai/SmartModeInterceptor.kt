package com.example.vayuai

// ─────────────────────────────────────────────────────────────
// SmartModeInterceptor.kt
// A pure utility — no Android deps, fully unit-testable
// ─────────────────────────────────────────────────────────────
object SmartModeInterceptor {

    // Vosk mishears — cover every known phonetic variant
    private val TRIGGER_WORDS_PRIMARY = setOf(
        "vayu", "vaayu", "bayu", "wayu", "vai", "baju"
    )
    private val TRIGGER_WORDS_SECONDARY = setOf(
        "smart", "smarter", "start"         // "start mode on" is a common Vosk slip
    )
    private val MODE_WORDS = setOf(
        "mode", "mod", "modi", "mood", "node"
    )
    private val ACTIVATION_WORDS = setOf(
        "on", "activate", "start", "enable", "begin"
    )

    /**
     * Returns true if this text is a Smart Mode activation command.
     * Call this BEFORE any other processing. O(n) on token count — effectively free.
     */
    fun isSmartModeActivation(rawText: String): Boolean {
        val tokens = rawText
            .lowercase()
            .replace(Regex("[^a-z\\s]"), "")   // strip punctuation
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }

        val hasPrimary   = tokens.any { it in TRIGGER_WORDS_PRIMARY }
        val hasSecondary = tokens.any { it in TRIGGER_WORDS_SECONDARY }
        val hasMode      = tokens.any { it in MODE_WORDS }
        val hasActivate  = tokens.any { it in ACTIVATION_WORDS }

        // Must match (vayu OR smart-family) + mode-family + activation-family
        return (hasPrimary || hasSecondary) && hasMode && hasActivate
    }

    /**
     * Optional: also intercept deactivation so "vayu mode off"
     * never reaches Groq either.
     */
    fun isSmartModeDeactivation(rawText: String): Boolean {
        val tokens = rawText
            .lowercase()
            .replace(Regex("[^a-z\\s]"), "")
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }

        val hasTrigger   = tokens.any { it in TRIGGER_WORDS_PRIMARY || it in TRIGGER_WORDS_SECONDARY }
        val hasMode      = tokens.any { it in MODE_WORDS }
        val hasDeactivate = tokens.any { it in setOf("off", "stop", "disable", "end", "deactivate") }

        return hasTrigger && hasMode && hasDeactivate
    }
}