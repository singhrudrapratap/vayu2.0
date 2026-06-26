package com.example.vayuai.call

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract

object ContactResolver {

    fun getContactName(context: Context, phoneNumber: String): String {
        if (phoneNumber.isBlank()) return "Unknown Number"

        // PhoneLookup zyada smart hai numbers match karne mein (+91, spaces wagera khud handle karta hai)
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(phoneNumber))
        val projection = arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME)

        context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(ContactsContract.PhoneLookup.DISPLAY_NAME)
                return cursor.getString(nameIndex) ?: phoneNumber
            }
        }
        return phoneNumber
    }

    fun getPhoneNumber(context: Context, contactName: String): String? {
        if (contactName.isBlank()) return null

        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
        )
        // Sab kuch fetch karo jisme ye word ho, hum Kotlin mein perfect match nikalenge
        val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
        val selectionArgs = arrayOf("%$contactName%")

        var exactMatch: String? = null
        var startsWithWordMatch: String? = null
        var startsWithMatch: String? = null
        var containsWordMatch: String? = null
        var partialMatch: String? = null

        // Emojis aur symbols ko hata ke clean text match karenge
        val searchClean = contactName.lowercase().replace(Regex("[^a-z0-9 ]"), "").trim()

        context.contentResolver.query(uri, projection, selection, selectionArgs, null)?.use { cursor ->
            val numberIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
            val nameIndex = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)

            while (cursor.moveToNext()) {
                val currentName = cursor.getString(nameIndex) ?: ""
                val currentNumber = cursor.getString(numberIndex)

                val nameClean = currentName.lowercase().replace(Regex("[^a-z0-9 ]"), "").trim()

                // 1. Exact Match ("papa" == "papa")
                if (nameClean == searchClean) {
                    exactMatch = currentNumber
                    break
                }
                // 2. Starts With Word ("papa jio")
                else if (nameClean.startsWith("$searchClean ")) {
                    if (startsWithWordMatch == null) startsWithWordMatch = currentNumber
                }
                // 3. Starts With Partial ("papaji")
                else if (nameClean.startsWith(searchClean)) {
                    if (startsWithMatch == null) startsWithMatch = currentNumber
                }
                // 4. Contains as a separate word ("karan ke papa")
                else if (nameClean.split(" ").contains(searchClean)) {
                    if (containsWordMatch == null) containsWordMatch = currentNumber
                }
                // 5. Fallback Partial ("manish" contains "man")
                else {
                    if (partialMatch == null) partialMatch = currentNumber
                }
            }
        }

        // Return Highest Priority Match
        return exactMatch ?: startsWithWordMatch ?: startsWithMatch ?: containsWordMatch ?: partialMatch
    }
}