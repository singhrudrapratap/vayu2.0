package com.example.vayuai.call

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.telephony.TelephonyManager
import com.example.vayuai.focus.FocusModeManager

class CallStateManager(
    private val context: Context,
    private val focusModeManager: FocusModeManager,
    private val callCommandHandler: CallCommandHandler
) {
    private var lastState = TelephonyManager.CALL_STATE_IDLE
    private var callerName: String = "Unknown"
    private var incomingNumber: String = ""

    // 🔥 FIX: Android ka naya call detect karne ka sabse solid tareeqa
    private val callReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == TelephonyManager.ACTION_PHONE_STATE_CHANGED) {
                val stateStr = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
                val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER) ?: ""

                when (stateStr) {
                    TelephonyManager.EXTRA_STATE_RINGING -> {
                        if (lastState != TelephonyManager.CALL_STATE_RINGING) {
                            lastState = TelephonyManager.CALL_STATE_RINGING
                            incomingNumber = number
                            // Naam dhoondho aur call mode start karo!
                            callerName = ContactResolver.getContactName(context!!, incomingNumber)
                            callCommandHandler.startCallMode(callerName)
                        }
                    }
                    TelephonyManager.EXTRA_STATE_OFFHOOK, TelephonyManager.EXTRA_STATE_IDLE -> {
                        if (lastState == TelephonyManager.CALL_STATE_RINGING) {
                            callCommandHandler.stopRinging()
                        }
                        lastState = if (stateStr == TelephonyManager.EXTRA_STATE_IDLE)
                            TelephonyManager.CALL_STATE_IDLE else TelephonyManager.CALL_STATE_OFFHOOK

                        incomingNumber = ""
                        callerName = "Unknown"
                    }
                }
            }
        }
    }

    fun startListening() {
        val filter = IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED)
        context.registerReceiver(callReceiver, filter)
    }

    fun stopListening() {
        try {
            context.unregisterReceiver(callReceiver)
        } catch (e: Exception) {}
        callCommandHandler.stopCallMode()
    }

    fun getLastCallerName(): String = callerName
    fun getLastCallerNumber(): String = incomingNumber
    fun isCallRinging(): Boolean = lastState == TelephonyManager.CALL_STATE_RINGING
}