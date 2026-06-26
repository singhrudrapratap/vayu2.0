package com.example.vayuai.focus

import android.content.Context
import android.content.Intent

enum class FocusMode {
    NORMAL, STUDY, DRIVING
}

class FocusModeManager(private val context: Context) {

    private val prefs = context.getSharedPreferences("vayu_focus", Context.MODE_PRIVATE)

    companion object {
        const val ACTION_MODE_CHANGED = "com.example.vayuai.MODE_CHANGED"
        const val KEY_CURRENT_MODE = "current_focus_mode"

        // Study mode mein in apps ko khulne nahi dega (Instagram, WhatsApp, Snapchat, etc.)
        val BLOCKED_APPS_STUDY = setOf(
            "com.whatsapp", "com.instagram.android", "com.facebook.katana",
            "com.snapchat.android", "com.twitter.android", "com.zhiliaoapp.musically"
        )
    }

    fun getCurrentMode(): FocusMode {
        val name = prefs.getString(KEY_CURRENT_MODE, FocusMode.NORMAL.name)
        return try { FocusMode.valueOf(name!!) } catch (e: Exception) { FocusMode.NORMAL }
    }

    fun setMode(mode: FocusMode) {
        prefs.edit().putString(KEY_CURRENT_MODE, mode.name).apply()
        context.sendBroadcast(Intent(ACTION_MODE_CHANGED).apply {
            putExtra("mode", mode.name)
            setPackage(context.packageName) // Ensure it only broadcasts within the app
        })
    }

    fun isAppBlocked(packageName: String): Boolean {
        return getCurrentMode() == FocusMode.STUDY && BLOCKED_APPS_STUDY.contains(packageName)
    }

    fun shouldUseShortReplies(): Boolean = getCurrentMode() == FocusMode.DRIVING
    fun shouldBlockVisualOutput(): Boolean = getCurrentMode() == FocusMode.DRIVING
    fun isStrictMode(): Boolean = getCurrentMode() == FocusMode.STUDY
}