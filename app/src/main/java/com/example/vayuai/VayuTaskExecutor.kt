package com.example.vayuai

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

class VayuTaskExecutor(
    private val scope: CoroutineScope,
    private val context: Context,
    private val onStateChange: (ExecutionState) -> Unit = {}
) {
    private val taskChannel = Channel<VayuTask>(Channel.Factory.UNLIMITED)

    enum class ExecutionState { IDLE, EXECUTING, COMPLETED, ERROR }

    private val _state = MutableStateFlow(ExecutionState.IDLE)
    val state: StateFlow<ExecutionState> = _state.asStateFlow()

    init {
        // Single consumer = strict sequential execution
        scope.launch {
            for (task in taskChannel) {
                _state.value = ExecutionState.EXECUTING
                val result = executeTask(task)
                if (result.isFailure) {
                    _state.value = ExecutionState.ERROR
                    // TODO: Log to Crashlytics
                }
            }
            // Channel closed or scope cancelled
            _state.value = ExecutionState.COMPLETED
            onStateChange(ExecutionState.COMPLETED)
        }
    }

    private suspend fun executeTask(task: VayuTask): Result<Unit> {
        return try {
            withTimeout(30000) { // Safety net
                when (task) {
                    is VayuTask.ActivityTask -> launchActivity(task)
                    is VayuTask.AccessibilityTask -> executeAccessibilityTask(task)
                    is VayuTask.SystemTask -> task.action()
                }
            }
        } catch (e: TimeoutCancellationException) {
            Result.failure(e)
        }
    }

    private suspend fun launchActivity(task: VayuTask.ActivityTask): Result<Unit> {
        return withContext(Dispatchers.Main) {
            try {
                val intent = task.intentBuilder().apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    // Prevent the new activity from immediately finishing the previous one
                    addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
                }
                context.startActivity(intent)

                // SMART DELAY: Wait for the activity to actually resume.
                // If you register ActivityLifecycleCallbacks in your Application class,
                // you can observe the real transition and eliminate guessing.
                if (task.waitForTransition) {
                    // Option A: Observe actual activity transition (best)
                    // awaitActivityResumed(intent.component?.className)

                    // Option B: Minimum safety delay (still needed as fallback)
                    delay(task.minimumDelayMs)
                }
                Result.success(Unit)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    private suspend fun executeAccessibilityTask(task: VayuTask.AccessibilityTask): Result<Unit> {
        // Publish command to shared state
        AccessibilityBridge.setCommand(task.command)

        // Block until accessibility service signals completion
        val success = AccessibilityBridge.awaitCompletion(
            commandId = task.command.id,
            timeoutMs = 15000
        )
        return if (success) Result.success(Unit)
        else Result.failure(Exception("Accessibility task failed or timed out"))
    }

    fun enqueue(tasks: List<VayuTask>) {
        tasks.forEach { taskChannel.trySend(it) }
    }

    fun enqueue(task: VayuTask) {
        taskChannel.trySend(task)
    }

    fun shutdown() {
        taskChannel.close()
    }
}