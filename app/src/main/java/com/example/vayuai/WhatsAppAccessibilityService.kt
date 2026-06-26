package com.example.vayuai

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class WhatsAppAccessibilityService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Agar event WhatsApp se nahi hai ya humein auto-send nahi karna, toh waapas jao
        if (event == null || event.packageName != "com.whatsapp") return

        if (AutoSendManager.isAutoSendPending) {
            val rootNode = rootInActiveWindow ?: return

            // WhatsApp ka "Send" button dhoondho (Iska ID generally yahi hota hai)
            val sendButtonList = rootNode.findAccessibilityNodeInfosByViewId("com.whatsapp:id/send")

            if (sendButtonList.isNotEmpty()) {
                val sendButton = sendButtonList[0]
                if (sendButton.isClickable) {
                    // Send Button daba do!
                    sendButton.performAction(AccessibilityNodeInfo.ACTION_CLICK)

                    // Button dabane ke baad flag wapas false kar do taaki baar-baar na dabe
                    AutoSendManager.isAutoSendPending = false
                }
            }
        }
    }

    override fun onInterrupt() {
        // Agar system service ko rok de
    }
}