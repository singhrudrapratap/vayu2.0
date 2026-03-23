package com.example.vayuai

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class VayuAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val sharedPrefs = getSharedPreferences("VayuPrefs", Context.MODE_PRIVATE)
        val isVayuSending = sharedPrefs.getBoolean("vayu_sending_msg", false)

        if (isVayuSending && event?.packageName == "com.whatsapp") {
            Handler(Looper.getMainLooper()).postDelayed({ clickSendButton(3) }, 1000)
        }
    }

    private fun clickSendButton(retries: Int) {
        if (retries <= 0) {
            getSharedPreferences("VayuPrefs", Context.MODE_PRIVATE).edit().putBoolean("vayu_sending_msg", false).apply()
            return
        }

        val rootNode = rootInActiveWindow ?: return clickRetry(retries)

        val sendById = rootNode.findAccessibilityNodeInfosByViewId("com.whatsapp:id/send") ?: emptyList()
        val sendByTextEn = rootNode.findAccessibilityNodeInfosByText("Send") ?: emptyList()
        val sendByTextHi = rootNode.findAccessibilityNodeInfosByText("भेजें") ?: emptyList()

        val allNodes = sendById + sendByTextEn + sendByTextHi
        var isClicked = false

        for (node in allNodes) {
            if (node.isClickable || node.className == "android.widget.ImageButton") {
                node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                isClicked = true
                break
            }
        }

        if (isClicked) {
            getSharedPreferences("VayuPrefs", Context.MODE_PRIVATE).edit().putBoolean("vayu_sending_msg", false).apply()
        } else {
            clickRetry(retries)
        }
    }

    private fun clickRetry(retries: Int) {
        Handler(Looper.getMainLooper()).postDelayed({ clickSendButton(retries - 1) }, 500)
    }

    override fun onInterrupt() {}
}