package com.example.vayuai

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

class VayuAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val taskName = intent.getStringExtra("TASK_TITLE") ?: "kuch zaroori kaam"
        Log.d("VayuAlarm", "Time poora ho gaya! Task: $taskName")

        val speechIntent = Intent("VAYU_PLAY_REMINDER_VOICE")
        speechIntent.putExtra("TASK_TITLE", taskName)

        // 🔥 NAYA FIX: Android 14 ko batao ki ye signal sirf Vayu app ke liye hai
        speechIntent.setPackage(context.packageName)

        context.sendBroadcast(speechIntent)
    }
}