package com.example.vayuai

import android.content.Context
import android.util.Log

object VayuBrain {

    // Naye mode mein brain hamesha ready hai kyunki koi heavy file load nahi karni!
    var isBrainReady = true

    // Dummy load function taaki doosri files mein error na aaye jahan ye call hota tha
    suspend fun loadBrain(context: Context) {
        Log.d("VayuBrain", "🧠 Offline Scanner Mode Active! Engine is 0MB and lightning fast!")
    }

    // 🧠 The Offline Keyword Scanner (Extreme Fast Mode)
    // 🧠 The Offline MULTI-TASK Scanner (Super Jarvis Mode)
    suspend fun generateResponse(prompt: String): String {
        Log.d("VayuBrain", "🧠 Vayu Multi-Scan kar raha hai: $prompt")
        val text = prompt.lowercase().trim()

        // Ek khali list banayenge jisme saare tasks daalenge
        val taskList = mutableListOf<String>()

        // 🔥 ACTION CHECKS (Ab 'else if' nahi, sirf 'if' chalega taaki sab scan ho)
        if (text.contains("net on") || text.contains("wifi on")) {
            taskList.add("\"wifi_on\"")
        }
        if (text.contains("net off") || text.contains("wifi off")) {
            taskList.add("\"wifi_off\"")
        }
        if (text.contains("bluetooth on")) {
            taskList.add("\"bluetooth_on\"")
        }
        if (text.contains("shivam ko hello") || text.contains("message shivam")) {
            taskList.add("\"msg_shivam_hello\"")
        }
        if (text.contains("youtube on") || text.contains("youtube khol") || text.contains("open youtube")) {
            taskList.add("\"open_youtube\"")
        }
        // Tu yahan aise hi apne saare task add kar sakta hai!

        // 🔀 DECISION TIME
        if (taskList.isNotEmpty()) {
            // Agar list mein task mile, toh ek Array (JSON List) banakar bhejo
            // Output kaisa dikhega: {"type": "action", "intents": ["wifi_on", "msg_shivam_hello", "open_youtube"]}
            val jsonArrayString =
                taskList.joinToString(separator = ", ", prefix = "[", postfix = "]")
            Log.d("VayuBrain", "🎯 Multi-Task Mili: $jsonArrayString")
            return "{\"type\": \"action\", \"intents\": $jsonArrayString}"
        } else {
            // Agar koi keyword nahi mila, toh seedha Cloud API ko bhejo
            Log.d("VayuBrain", "🌐 Action nahi mila, routing to Cloud API...")
            return "{\"type\": \"question\", \"intents\": []}"
        }

    }
} // <-- 🔥 BAS YE WALA BRACKET MISSING THA! 🔥