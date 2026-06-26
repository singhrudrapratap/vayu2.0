package com.example.vayuai

import android.animation.Animator
import android.content.Context
import android.graphics.PixelFormat
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class VayuOverlayManager(private val context: Context) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var overlayView: View? = null
    private var currentAnimator: Animator? = null

    // Dedicated scope for overlay. SupervisorJob ensures one child failure
    // doesn't kill the whole overlay system.
    private val overlayScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun show(layoutResId: Int) {
        overlayScope.launch {
            // Always clean up first to prevent "IllegalStateException: already added"
            hide()

            val view = LayoutInflater.from(context).inflate(layoutResId, null)
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            )

            try {
                windowManager.addView(view, params)
                overlayView = view
                startListeningAnimation(view)
            } catch (e: Exception) {
                // Log: Overlay permission denied or other WM error
            }
        }
    }

    fun hide() {
        // Must run on Main thread
        overlayScope.launch {
            currentAnimator?.cancel()
            currentAnimator = null

            overlayView?.let { view ->
                try {
                    windowManager.removeView(view)
                } catch (e: IllegalArgumentException) {
                    // View was already removed (race condition). Safe to ignore.
                }
                overlayView = null
            }
        }
    }

    /**
     * Observes the task executor and auto-hides when all tasks finish.
     */
    fun bindToExecutor(executor: VayuTaskExecutor) {
        overlayScope.launch {
            executor.state
                .filter { it == VayuTaskExecutor.ExecutionState.COMPLETED || it == VayuTaskExecutor.ExecutionState.ERROR }
                .first() // Suspends until terminal state

            delay(400) // Let user see the final visual state
            hide()
        }
    }

    fun destroy() {
        overlayScope.cancel()
        // Final cleanup
        try {
            overlayView?.let { windowManager.removeView(it) }
        } catch (_: Exception) {}
        overlayView = null
    }

    private fun startListeningAnimation(view: View) {
        // Your existing animation logic here
        // Assign to currentAnimator so we can cancel it on hide()
    }
}