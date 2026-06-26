package com.example.vayuai

import java.util.UUID

data class AccessibilityCommand(
    val id: String = UUID.randomUUID().toString(),
    val type: CommandType,
    val contactName: String? = null,
    val message: String? = null,
    val originalTranscript: String // CRITICAL: Used to filter out voice text
) {
    enum class CommandType {
        SEND_WHATSAPP,
        SEND_SMS,
        NONE
    }
}