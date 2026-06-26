package com.example.vayuai

object VayuStateManager {
    var isMessagePromptActive = false
    var pendingSenderName: String = ""

    fun clearState() {
        isMessagePromptActive = false
        pendingSenderName = ""
    }
}