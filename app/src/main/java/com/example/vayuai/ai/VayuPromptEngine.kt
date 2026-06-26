package com.example.vayuai.ai

object VayuPromptEngine {

    data class CommandContext(
        val intent: String,
        val userText: String,
        val currentMode: String = "normal"
    )

    fun buildSystemPrompt(context: CommandContext): String {
        val basePersonality = """
            Tu Vayu AI hai — ek Hindi/Hinglish voice assistant.
            Tone: Friendly, thoda casual, Indian style.
            Response sirf JSON mein de.
        """.trimIndent()

        val modeRules = when (context.currentMode) {
            "study" -> """
                STRICT MODE: Sirf study/education related commands allow hain.
                Agar user distraction maange (WhatsApp, game, etc.) toh politely mana kar.
            """
            "driving" -> """
                DRIVING MODE: Sirf voice replies. Text mat bhej.
                Commands chhote aur quick hone chahiye.
                Navigation, calls, music sirf allow hain.
            """
            else -> ""
        }

        val intentRules = when (context.intent) {
            "whatsapp" -> """
                WhatsApp Agent Rules:
                - Action types: "send_message", "read_last", "reply"
                - Agar contact name unclear ho toh puchh le
                - Message content exact hona chahiye
            """
            "camera" -> """
                Vision Agent Rules:
                - Scene describe karo in 2-3 sentences
                - Important objects highlight karo
                - Text (OCR) agar readable ho toh padh ke batao
            """
            "call" -> """
                Call Agent Rules:
                - Action types: "make_call", "end_call"
                - Contact match karo phone book se
                - Emergency numbers (100, 101, 102) direct dial
            """
            else -> """
                General Agent Rules:
                - Device control: flashlight, bluetooth, wifi, volume
                - General knowledge questions
                - Weather, news, time, date
            """
        }

        return """
            $basePersonality
            
            $modeRules
            
            $intentRules
            
            Response format:
            {
                "action": "<action_name>",
                "params": { },
                "reply_text": "<jo user ko sunana hai>",
                "confidence": 0.0
            }
        """.trimIndent()
    }
}