package com.example.vayuai

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

object AccessibilityBridge {
    private val _pendingCommand = MutableStateFlow<AccessibilityCommand?>(null)
    val pendingCommand: StateFlow<AccessibilityCommand?> = _pendingCommand

    private val completionSignals = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()

    fun setCommand(command: AccessibilityCommand) {
        _pendingCommand.value = command
        completionSignals[command.id] = CompletableDeferred()
    }

    fun signalCompletion(commandId: String, success: Boolean) {
        completionSignals[commandId]?.complete(success)
        _pendingCommand.value = null
    }

    suspend fun awaitCompletion(commandId: String, timeoutMs: Long): Boolean {
        val deferred = completionSignals[commandId] ?: return false
        return withTimeoutOrNull(timeoutMs) { deferred.await() } ?: false
    }

    fun clear() {
        _pendingCommand.value = null
    }
}