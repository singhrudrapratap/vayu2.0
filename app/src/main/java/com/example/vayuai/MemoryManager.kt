package com.example.vayuai

import android.content.Context
import android.util.Log
import androidx.room.Room
import java.util.Locale

class MemoryManager(context: Context) {

    private val TAG = "VayuMemory"

    private val db = Room.databaseBuilder(
        context.applicationContext,
        AppDatabase::class.java,
        "vayu_memory_db"
    ).allowMainThreadQueries()
        .build()

    private val dao = db.memoryDao()

    // ========== SAVE MEMORY ==========
    fun saveMemory(rawText: String): String {
        Log.d(TAG, "📝 RAW INPUT: $rawText")

        val cleaned = cleanText(rawText)
        Log.d(TAG, "🧹 CLEANED: '$cleaned'")

        if (cleaned.isEmpty()) {
            Log.e(TAG, "❌ CLEANED IS EMPTY - CANNOT SAVE")
            return "Kuchh yaad rakhne layak nahi mila"
        }

        val (title, content) = extractTitleContent(cleaned)
        Log.d(TAG, "🏷️ TITLE: '$title' | CONTENT: '$content'")

        val keywords = generateKeywords(title, content)
        Log.d(TAG, "🔑 KEYWORDS: $keywords")

        val memory = Memory(
            type = detectType(cleaned),
            title = title,
            content = content,
            keywords = keywords
        )

        try {
            dao.insert(memory)
            Log.d(TAG, "✅ SAVED SUCCESS: ID=${memory.id}")
            return "Yaad kar liya: $title"
        } catch (e: Exception) {
            Log.e(TAG, "❌ SAVE FAILED: ${e.message}")
            return "Error: ${e.message}"
        }
    }

    // ========== SEARCH MEMORY ==========
    fun searchMemory(query: String): String? {
        Log.d(TAG, "🔍 RAW SEARCH QUERY: '$query'")

        val cleanQuery = cleanSearchQuery(query)
        Log.d(TAG, "🔍 CLEANED SEARCH QUERY: '$cleanQuery'")

        val memories = dao.getAll()
        Log.d(TAG, "📊 TOTAL MEMORIES IN DB: ${memories.size}")

        if (memories.isEmpty()) {
            Log.w(TAG, "⚠️ DATABASE EMPTY - NOTHING TO SEARCH")
            return null
        }

        memories.forEachIndexed { index, memory ->
            Log.d(TAG, "💾 MEMORY #$index: ${memory.title} | ${memory.content} | ${memory.keywords}")
        }

        val result = findBestMatch(cleanQuery, memories)
        Log.d(TAG, "🎯 SEARCH RESULT: ${result ?: "NULL"}")
        return result
    }

    // ========== CLEAR ALL ==========
    fun clearAll() {
        Log.d(TAG, "🗑️ CLEARING ALL MEMORIES")
        dao.deleteAll()
    }

    // ========== GET ALL ==========
    fun getAllMemories(): List<Memory> = dao.getAll()

    // ========== PRIVATE HELPERS ==========

    private fun cleanText(text: String): String {
        var result = text.lowercase(Locale.ENGLISH)

        result = result.replace("vayu", "")
        result = result.replace("bhaiyu", "")
        result = result.replace("bhai", "")

        result = result.replace("yaad rakhna", "")
        result = result.replace("yaad rakh", "")
        result = result.replace("note kar lo", "")
        result = result.replace("note kar", "")
        result = result.replace("save kar lo", "")
        result = result.replace("save kar", "")

        result = result.replace("please", "")
        result = result.replace("pls", "")

        result = result.replace(Regex("\\bki\\b"), "")

        result = result.replace(Regex("\\s+"), " ")

        return result.trim()
    }

    private fun cleanSearchQuery(text: String): String {
        var result = text.lowercase(Locale.ENGLISH)

        result = result.replace("vayu", "")
        result = result.replace("bhaiyu", "")
        result = result.replace("bhai", "")

        result = result.replace("kahan hai", "")
        result = result.replace("kya tha", "")
        result = result.replace("yaad hai", "")
        result = result.replace("kya hai", "")
        result = result.replace("batao", "")
        result = result.replace("kaun hai", "")
        result = result.replace("batana", "")
        result = result.replace("bata", "")

        result = result.replace(Regex("\\s+"), " ")

        return result.trim()
    }

    private fun extractTitleContent(cleaned: String): Pair<String, String> {

        // 🔥 NAYA SUPER-STRONG CHECK (Jo tune abhi bheja hai) 🔥
        if (cleaned.contains("ka naam") || cleaned.contains("ka name")) {
            val parts = cleaned.split("ka naam", "ka name")
            if (parts.size >= 2) {
                val title = parts[0].trim() + " ka Naam"
                val content = parts[1].replace("hai", "").trim()
                Log.d(TAG, "SUPER CHECK MATCH: '$title' | '$content'")
                return Pair(title.replaceFirstChar { it.uppercase() }, content)
            }
        }

        return when {
            // 🔥🔥 MERA NAAM 🔥🔥
            cleaned.contains("mera naam") || cleaned.contains("my name") -> {
                val name = when {
                    cleaned.contains("mera naam") -> cleaned.substringAfter("mera naam").trim()
                    cleaned.contains("my name") -> cleaned.substringAfter("my name").trim()
                    else -> cleaned
                }
                val cleanName = name.replace(Regex("\\s+hai\\s*$"), "").trim()
                Log.d(TAG, "👤 MERA NAAM: '$cleanName'")
                Pair("Mera Naam - $cleanName", cleanName)
            }

            // 🔥🔥 MUMMY/MAA/MOM KA NAAM 🔥🔥
            cleaned.contains("mummy") || cleaned.contains("maa") || cleaned.contains("mom") || cleaned.contains("mother") -> {
                val relation = when {
                    cleaned.contains("mummy") -> "Mummy"
                    cleaned.contains("maa") -> "Maa"
                    cleaned.contains("mom") -> "Mom"
                    else -> "Mother"
                }
                val name = cleaned.substringAfter(relation.lowercase()).trim()
                    .replace("ka naam", "")
                    .replace("ka name", "")
                    .replace("hai", "")
                    .trim()
                Log.d(TAG, "👩 $relation KA NAAM: '$name'")
                Pair("$relation ka Naam - $name", name)
            }

            // 🔥🔥 PAPA/DAD/FATHER KA NAAM 🔥🔥
            cleaned.contains("papa") || cleaned.contains("dad") || cleaned.contains("father") -> {
                val relation = when {
                    cleaned.contains("papa") -> "Papa"
                    cleaned.contains("dad") -> "Dad"
                    else -> "Father"
                }
                val name = cleaned.substringAfter(relation.lowercase()).trim()
                    .replace("ka naam", "")
                    .replace("ka name", "")
                    .replace("hai", "")
                    .trim()
                Log.d(TAG, "👨 $relation KA NAAM: '$name'")
                Pair("$relation ka Naam - $name", name)
            }

            // 🔥🔥 BROTHER/BAHEN/DIDI KA NAAM 🔥🔥
            cleaned.contains("bhai") || cleaned.contains("brother") || cleaned.contains("behen") || cleaned.contains("didi") || cleaned.contains("sister") -> {
                val relation = when {
                    cleaned.contains("bhai") -> "Bhai"
                    cleaned.contains("brother") -> "Brother"
                    cleaned.contains("behen") -> "Behen"
                    cleaned.contains("didi") -> "Didi"
                    else -> "Sister"
                }
                val name = cleaned.substringAfter(relation.lowercase()).trim()
                    .replace("ka naam", "")
                    .replace("ka name", "")
                    .replace("hai", "")
                    .trim()
                Log.d(TAG, "👦 $relation KA NAAM: '$name'")
                Pair("$relation ka Naam - $name", name)
            }

            cleaned.contains("password") || cleaned.contains("pass") || cleaned.contains("pin") || cleaned.contains("pwd") -> {
                Pair("Password", cleaned)
            }

            cleaned.contains("exam") || cleaned.contains("test") || cleaned.contains("paper") || cleaned.contains("quiz") -> {
                val title = if (cleaned.contains("kal")) "Kal ka Exam"
                else if (cleaned.contains("aaj")) "Aaj ka Exam"
                else "Exam Yaad Rakha"
                Pair(title, cleaned)
            }

            cleaned.contains("birthday") || cleaned.contains("janam") || cleaned.contains("janmdin") || cleaned.contains("dob") -> {
                Pair("Birthday", cleaned)
            }

            cleaned.contains("address") || cleaned.contains("pata") || cleaned.contains("ghar") || cleaned.contains("gali") -> {
                Pair("Address", cleaned)
            }

            cleaned.contains("number") || cleaned.contains("phone") || cleaned.contains("mobile") || cleaned.contains("contact") -> {
                Pair("Phone Number", cleaned)
            }

            cleaned.contains("email") || cleaned.contains("mail") -> {
                Pair("Email", cleaned)
            }

            else -> {
                val words = cleaned.split(" ").filter { it.isNotEmpty() }
                val title = if (words.size >= 3) words.take(3).joinToString(" ") else words.joinToString(" ")
                Pair(title.replaceFirstChar { it.uppercase() }, cleaned)
            }
        }
    }

    private fun detectType(text: String): String {
        return when {
            text.contains("password") || text.contains("pass") || text.contains("pin") || text.contains("pwd") -> "password"
            text.contains("exam") || text.contains("test") || text.contains("paper") || text.contains("quiz") || text.contains("kal") || text.contains("aaj") || text.contains("parso") -> "reminder"
            text.contains("birthday") || text.contains("janam") || text.contains("janmdin") || text.contains("dob") -> "birthday"
            text.contains("naam") || text.contains("name") -> "name"
            text.contains("address") || text.contains("pata") || text.contains("ghar") -> "address"
            text.contains("number") || text.contains("phone") || text.contains("mobile") || text.contains("contact") -> "contact"
            text.contains("email") || text.contains("mail") -> "email"
            else -> "general"
        }
    }

    private fun generateKeywords(title: String, content: String): String {
        val combined = "$title $content"
        val keywords = combined.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(" ")
            .filter { it.length > 2 }
            .distinct()
            .joinToString(",")

        Log.d(TAG, "🔑 GENERATED KEYWORDS: $keywords")
        return keywords
    }

    private fun findBestMatch(query: String, memories: List<Memory>): String? {
        // "kon", "kaun", "kya" jaise falto question words hata diye
        val queryWords = query.lowercase()
            .replace(Regex("\\b(kaun|kon|kya|kiska|kiski|kisne)\\b"), "")
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(" ")
            .filter { it.length > 2 } // "ka", "ki" ko hata dega

        Log.d(TAG, "🔍 QUERY WORDS AFTER CLEANING: $queryWords")

        if (queryWords.isEmpty()) {
            Log.w(TAG, "⚠️ QUERY WORDS EMPTY")
            return null
        }

        var bestMemory: Memory? = null
        var bestScore = 0

        for (memory in memories) {
            val allKeywords = memory.keywords.split(",").toSet()
            var score = 0
            var matchedWordsCount = 0

            for (qWord in queryWords) {
                var matched = false

                // 🔥🔥 CONTENT MATCH = 15 POINTS 🔥🔥
                if (memory.content.lowercase().contains(qWord)) {
                    score += 15
                    matched = true
                    Log.d(TAG, "✅ CONTENT MATCH: $qWord in ${memory.title} = +15")
                }

                // Exact keyword match = 10 points
                if (allKeywords.any { it == qWord }) {
                    score += 10
                    matched = true
                    Log.d(TAG, "✅ EXACT KEYWORD: $qWord in ${memory.title} = +10")
                }

                // Partial keyword match = 5 points
                if (allKeywords.any { it.contains(qWord) || qWord.contains(it) }) {
                    score += 5
                    matched = true
                    Log.d(TAG, "✅ PARTIAL KEYWORD: $qWord in ${memory.title} = +5")
                }

                // Title match = 8 points
                if (memory.title.lowercase().contains(qWord)) {
                    score += 8
                    matched = true
                    Log.d(TAG, "✅ TITLE MATCH: $qWord in ${memory.title} = +8")
                }

                if (matched) matchedWordsCount++
            }

            // 🔥 SUPER FALSE POSITIVE FIX 🔥
            // Agar query mein 2 ya usse zyada words hain aur sirf 1 match hua
            if (queryWords.size > 1 && matchedWordsCount <= 1) {
                score /= 3 // Penalty bohot bhayankar kar di (Score ko 3 se divide kar diya)
                Log.d(
                    TAG,
                    "⚠️ HEAVY PENALTY: Sirf $matchedWordsCount word match hua out of ${queryWords.size}. Score reduced to: $score"
                )
            }

            // Recent memory boost
            val daysOld = (System.currentTimeMillis() - memory.createdAt) / (1000 * 60 * 60 * 24)
            if (daysOld < 7) score += 3

            Log.d(TAG, "📊 MEMORY: '${memory.title}' | FINAL SCORE: $score")

            if (score > bestScore) {
                bestScore = score
                bestMemory = memory
            }
        }

        Log.d(TAG, "🏆 BEST SCORE: $bestScore | BEST: '${bestMemory?.title}'")

        // 🔥 THRESHOLD 20 KAR DIYA: Ab jab tak solid match nahi hoga, answer nahi aayega 🔥
        return if (bestScore >= 20) bestMemory?.content else null
    }
} // <- YE DEKH BHAI AAKHIRI BRACKET YAHAN HAI