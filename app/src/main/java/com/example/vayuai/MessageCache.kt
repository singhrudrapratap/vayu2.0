package com.example.vayuai

// 🔥 Ye saare IMPORTS zaroori hain errors hatane ke liye
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

// Core data class - immutable, thread-safe
data class CachedMessage(
    val id: String = UUID.randomUUID().toString(),
    val senderName: String,
    val messageContent: String,
    val packageName: String,      // "com.whatsapp" or SMS
    val timestamp: Long = System.currentTimeMillis(),
    val state: MessageState = MessageState.ANNOUNCED
) {
    enum class MessageState {
        ANNOUNCED,    // Sirf naam announce kiya, content nahi
        READ,         // Content padh diya
        REPLYING      // Reply process mein hai
    }

    val isExpired: Boolean
        get() = System.currentTimeMillis() - timestamp > MessageCache.CACHE_TIMEOUT_MS

    val appName: String
        get() = when {
            packageName.contains("whatsapp") -> "WhatsApp"
            else -> "SMS"
        }
}

class MessageCache private constructor() {

    companion object {
        const val CACHE_TIMEOUT_MS = 3 * 60 * 1000L  // 🔥 3 minutes 
        private const val MAX_CACHE_SIZE = 5         // 🔥 Sirf latest 5 message yaad rakhega

        @Volatile
        private var instance: MessageCache? = null

        fun getInstance(): MessageCache {
            return instance ?: synchronized(this) {
                instance ?: MessageCache().also { instance = it }
            }
        }
    }

    // 🔥 Thread-safe cache using ConcurrentHashMap
    private val cache = ConcurrentHashMap<String, CachedMessage>()
    private val _cacheFlow = MutableStateFlow<List<CachedMessage>>(emptyList())
    val cacheFlow: StateFlow<List<CachedMessage>> = _cacheFlow.asStateFlow()

    // 🔥 Lock for state transitions
    private val stateLock = Any()

    /**
     * Add new message to cache. If same sender exists, overwrite.
     */
    fun addMessage(senderName: String, content: String, packageName: String): CachedMessage {
        val message = CachedMessage(
            senderName = senderName,
            messageContent = content,
            packageName = packageName
        )

        synchronized(stateLock) {
            // Remove old message from same sender
            cache.values.find { it.senderName.equals(senderName, ignoreCase = true) }?.let {
                cache.remove(it.id)
            }

            // Add new message
            cache[message.id] = message

            // Trim to max size (FIFO)
            if (cache.size > MAX_CACHE_SIZE) {
                cache.minByOrNull { it.value.timestamp }?.key?.let { cache.remove(it) }
            }

            updateFlow()
        }

        return message
    }

    /**
     * Find message by sender name (fuzzy match)
     */
    fun findBySender(senderQuery: String): CachedMessage? {
        cleanExpired()

        return cache.values.find {
            it.senderName.contains(senderQuery, ignoreCase = true) ||
                    senderQuery.contains(it.senderName, ignoreCase = true)
        }
    }

    /**
     * Get most recent unread message
     */
    fun getMostRecentUnread(): CachedMessage? {
        cleanExpired()

        return cache.values
            .filter { it.state == CachedMessage.MessageState.ANNOUNCED }
            .maxByOrNull { it.timestamp }
    }

    /**
     * Transition state: ANNOUNCED → READ
     */
    fun markAsRead(messageId: String): CachedMessage? {
        synchronized(stateLock) {
            val msg = cache[messageId] ?: return null
            val updated = msg.copy(state = CachedMessage.MessageState.READ)
            cache[messageId] = updated
            updateFlow()
            return updated
        }
    }

    /**
     * Transition state: READ → REPLYING
     */
    fun markAsReplying(messageId: String): CachedMessage? {
        synchronized(stateLock) {
            val msg = cache[messageId] ?: return null
            val updated = msg.copy(state = CachedMessage.MessageState.REPLYING)
            cache[messageId] = updated
            updateFlow()
            return updated
        }
    }

    /**
     * Remove specific message
     */
    fun remove(messageId: String) {
        synchronized(stateLock) {
            cache.remove(messageId)
            updateFlow()
        }
    }

    /**
     * Clear all expired messages
     */
    fun cleanExpired() {
        synchronized(stateLock) {
            val expired = cache.filterValues { it.isExpired }.keys
            expired.forEach { cache.remove(it) }
            if (expired.isNotEmpty()) updateFlow()
        }
    }

    /**
     * Clear entire cache
     */
    fun clear() {
        synchronized(stateLock) {
            cache.clear()
            updateFlow()
        }
    }

    private fun updateFlow() {
        _cacheFlow.value = cache.values.sortedByDescending { it.timestamp }
    }
}