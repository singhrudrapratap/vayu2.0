package com.example.vayuai.focus

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

class AppRestrictionManager(private val focusModeManager: FocusModeManager) {

    fun handleWindowChange(service: AccessibilityService, event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        val packageName = event.packageName?.toString() ?: return

        if (focusModeManager.isAppBlocked(packageName)) {
            // Home screen pe bhejo
            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            service.startActivity(homeIntent)
        }
    }
}