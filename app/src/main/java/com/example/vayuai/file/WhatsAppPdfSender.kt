package com.example.vayuai.file

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.core.content.FileProvider
import com.example.vayuai.call.ContactResolver
import java.io.File

object WhatsAppPdfSender {

    /**
     * Contact name se seedha WhatsApp chat kholke PDF bhejo
     * "Papa" → Papa ka chat khulega → PDF attached
     */
    fun sendPdfToContact(context: Context, file: File, contactName: String): Boolean {
        val phoneNumber = ContactResolver.getPhoneNumber(context, contactName)

        return if (phoneNumber != null) {
            val formattedNumber = formatNumber(phoneNumber)
            sendPdfDirectToChat(context, file, formattedNumber, contactName)
        } else {
            Toast.makeText(context, "$contactName ka number phone book mein nahi mila", Toast.LENGTH_LONG).show()
            false
        }
    }

    /**
     * Seedha specific WhatsApp chat kholke PDF bhejo
     */
    private fun sendPdfDirectToChat(context: Context, file: File, phoneNumber: String, contactName: String): Boolean {
        if (!file.exists()) {
            Toast.makeText(context, "File exist nahi karti", Toast.LENGTH_SHORT).show()
            return false
        }

        return try {
            val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
            } else {
                Uri.fromFile(file)
            }

            // Method 1: WhatsApp direct chat with attachment
            // wa.me API se seedha chat khulta hai
            val whatsappIntent = Intent(Intent.ACTION_VIEW).apply {
                data = Uri.parse("https://wa.me/$phoneNumber?text=")
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                setPackage("com.whatsapp")
            }

            try {
                context.startActivity(whatsappIntent)
                Toast.makeText(context, "$contactName ka chat khul raha hai...", Toast.LENGTH_SHORT).show()
                return true
            } catch (e: Exception) {
                // Method 1 fail → Method 2 try karo
            }

            // Method 2: WhatsApp Business ya alternate package
            val whatsappBusinessIntent = Intent(Intent.ACTION_VIEW).apply {
                data = Uri.parse("https://wa.me/$phoneNumber")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                setPackage("com.whatsapp.w4b")
            }

            try {
                context.startActivity(whatsappBusinessIntent)
                Toast.makeText(context, "$contactName ka chat khul raha hai (WhatsApp Business)...", Toast.LENGTH_SHORT).show()
                return true
            } catch (e: Exception) {
                // Method 2 fail → Method 3
            }

            // Method 3: Generic share with specific contact hint
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra("jid", "$phoneNumber@s.whatsapp.net")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                setPackage("com.whatsapp")
            }

            try {
                context.startActivity(sendIntent)
                return true
            } catch (e: Exception) {
                // Final fallback
            }

            // Method 4: Browser se wa.me kholo
            val browserIntent = Intent(Intent.ACTION_VIEW).apply {
                data = Uri.parse("https://wa.me/$phoneNumber")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            context.startActivity(browserIntent)
            Toast.makeText(context, "$contactName ka chat khula. Ab PDF attach karke bhejo.", Toast.LENGTH_LONG).show()
            true

        } catch (e: Exception) {
            e.printStackTrace()
            Toast.makeText(context, "Error: ${e.message}", Toast.LENGTH_LONG).show()
            false
        }
    }

    /**
     * Seedha WhatsApp chat kholne ka method (without PDF)
     * Sirf contact ka chat khul jayega
     */
    fun openWhatsAppChat(context: Context, contactName: String): Boolean {
        val phoneNumber = ContactResolver.getPhoneNumber(context, contactName)

        return if (phoneNumber != null) {
            val formattedNumber = formatNumber(phoneNumber)
            openWhatsAppChatDirect(context, formattedNumber, contactName)
        } else {
            Toast.makeText(context, "$contactName ka number nahi mila", Toast.LENGTH_LONG).show()
            false
        }
    }

    private fun openWhatsAppChatDirect(context: Context, phoneNumber: String, contactName: String): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                data = Uri.parse("https://wa.me/$phoneNumber")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                setPackage("com.whatsapp")
            }

            try {
                context.startActivity(intent)
                Toast.makeText(context, "$contactName ka chat khul raha hai...", Toast.LENGTH_SHORT).show()
                true
            } catch (e: Exception) {
                // WhatsApp nahi mila toh browser se kholo
                val browserIntent = Intent(Intent.ACTION_VIEW).apply {
                    data = Uri.parse("https://wa.me/$phoneNumber")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(browserIntent)
                true
            }
        } catch (e: Exception) {
            Toast.makeText(context, "WhatsApp open nahi ho raha: ${e.message}", Toast.LENGTH_SHORT).show()
            false
        }
    }

    private fun formatNumber(num: String): String {
        return when {
            num.startsWith("+") -> num.replace("+", "")
            num.startsWith("0") -> "91${num.substring(1)}"
            num.length == 10 -> "91$num"
            else -> num
        }
    }
}