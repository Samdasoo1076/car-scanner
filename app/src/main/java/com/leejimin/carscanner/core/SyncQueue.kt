package com.leejimin.carscanner.core

import android.content.Context

/** 로컬 전송 대기열을 담아 두는 곳. 시험에서는 메모리 구현을 쓴다. */
interface QueueStorage {
    fun load(): String?
    fun save(value: String)
}

/**
 * 보내지 못한 주행 기록을 앱 안에 쌓아 두는 대기열.
 *
 * 같은 기록 번호(clientId)는 한 번만 들어가므로 전송이 겹쳐도 서버에 두 건이 생기지 않는다.
 * 서버가 계속 거부하는 기록이 대기열을 막지 않도록 시도 횟수에 한도를 둔다.
 */
class SyncQueue(private val storage: QueueStorage, private val limit: Int = 40, private val maxAttempts: Int = 20) {

    private companion object {
        /** 인스턴스를 새로 만들어도 같은 파일을 고치므로 잠금은 하나를 함께 쓴다. */
        val LOCK = Any()
    }

    data class Entry(
        val clientId: String,
        val payload: String,
        val createdAt: Long,
        val attempts: Int,
        val lastError: String?
    )

    fun entries(): List<Entry> = read().sortedBy { it.createdAt }

    fun size(): Int = read().size

    /** 같은 번호가 이미 있으면 아무것도 하지 않고 false. */
    fun add(clientId: String, payload: String, createdAt: Long): Boolean {
        synchronized(LOCK) {
            val current = read().toMutableList()
            if (current.any { it.clientId == clientId }) return false
            current.add(Entry(clientId, payload, createdAt, 0, null))
            while (current.size > limit) {
                val oldest = current.minByOrNull { it.createdAt } ?: break
                current.remove(oldest)
            }
            write(current)
        }
        return true
    }

    fun remove(clientId: String) = synchronized(LOCK) {
        val current = read().toMutableList()
        if (current.removeAll { it.clientId == clientId }) write(current)
    }

    fun fail(clientId: String, error: String) = synchronized(LOCK) {
        val current = read().toMutableList()
        val index = current.indexOfFirst { it.clientId == clientId }
        if (index < 0) return@synchronized
        val entry = current[index]
        val attempts = entry.attempts + 1
        if (attempts >= maxAttempts) current.removeAt(index)
        else current[index] = entry.copy(attempts = attempts, lastError = error.take(160))
        write(current)
    }

    fun clear() = synchronized(LOCK) { storage.save("[]") }

    private fun read(): List<Entry> {
        val raw = storage.load() ?: return emptyList()
        val parsed = runCatching { Json.parse(raw) }.getOrNull() ?: return emptyList()
        return Values.list(parsed).mapNotNull { item ->
            val map = item as? Map<String, Any?> ?: return@mapNotNull null
            val clientId = Values.string(map, "clientId") ?: return@mapNotNull null
            val payload = Values.string(map, "payload") ?: return@mapNotNull null
            Entry(
                clientId = clientId,
                payload = payload,
                createdAt = Values.long(map, "createdAt") ?: 0L,
                attempts = Values.int(map, "attempts") ?: 0,
                lastError = Values.string(map, "lastError")
            )
        }
    }

    private fun write(entries: List<Entry>) {
        storage.save(Json.write(entries.map {
            linkedMapOf(
                "clientId" to it.clientId,
                "payload" to it.payload,
                "createdAt" to it.createdAt,
                "attempts" to it.attempts,
                "lastError" to it.lastError
            )
        }))
    }
}

/** 앱 전용 저장소(SharedPreferences)에 대기열을 둔다. */
class PrefsQueueStorage(context: Context) : QueueStorage {
    private val prefs = context.applicationContext.getSharedPreferences("car-scanner-sync", Context.MODE_PRIVATE)
    override fun load(): String? = prefs.getString("queue", null)
    override fun save(value: String) {
        prefs.edit().putString("queue", value).apply()
    }
}

/** 시험용 메모리 저장소. */
class MemoryQueueStorage(initial: String? = null) : QueueStorage {
    var value: String? = initial
    override fun load(): String? = value
    override fun save(value: String) {
        this.value = value
    }
}
