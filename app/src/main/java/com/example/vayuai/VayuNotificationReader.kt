package com.example.vayuai

import android.app.Notification
import android.content.Intent
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class VayuNotificationReader : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        // Sirf WhatsApp ke messages check karega
        if (sbn?.packageName == "com.whatsapp") {
            val extras = sbn.notification.extras
            val sender = extras.getString(Notification.EXTRA_TITLE) ?: return
            val message = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: return

            // "WhatsApp" ya "2 new messages" aisi faltu cheezein ignore karega
            if (sender == "WhatsApp" || message.contains("new messages")) return

            // Message aur bhejne wale ka naam chupke se save kar lega
            val prefs = getSharedPreferences("VayuPrefs", MODE_PRIVATE)
            prefs.edit().putString("last_msg_sender", sender).putString("last_msg_text", message).apply()

            // VayuBackgroundService ko ishara bhejega bolne ke liye
            val intent = Intent("VAYU_NEW_MESSAGE")
            intent.putExtra("sender", sender)
            sendBroadcast(intent)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        // Jab notification hategi tab kuch nahi karna
    }
}