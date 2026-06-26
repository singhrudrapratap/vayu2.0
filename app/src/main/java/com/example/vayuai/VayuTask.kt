package com.example.vayuai

import android.content.Intent
import java.util.UUID

sealed class VayuTask {
    abstract val taskId: String

    data class ActivityTask(
        val intentBuilder: () -> Intent,
        val waitForTransition: Boolean = true,
        val minimumDelayMs: Long = 600L,
        override val taskId: String = UUID.randomUUID().toString()
    ) : VayuTask()

    data class AccessibilityTask(
        val command: AccessibilityCommand,
        override val taskId: String = UUID.randomUUID().toString()
    ) : VayuTask()

    data class SystemTask(
        val action: suspend () -> Result<Unit>,
        override val taskId: String = UUID.randomUUID().toString()
    ) : VayuTask()
}