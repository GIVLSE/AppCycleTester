package com.sequmio.givlse.data

/** Short-lived, bounded process cache. No cached data authorizes a write.
 * Generation tokens prevent an in-flight request repopulating invalidated data.
 */
internal object CloudReadCache {
    private const val TTL_MS = 120_000L
    private const val MAX_ENTRIES = 80
    private data class Key(val uid: String, val name: String)
    private data class Entry(val value: Any, val expires: Long)
    private val entries = LinkedHashMap<Key, Entry>(16, 0.75f, true)
    private var generation = 0L
    @Synchronized fun token(): Long = generation
    @Suppress("UNCHECKED_CAST")
    @Synchronized fun <T : Any> get(uid: String, name: String): T? {
        val key = Key(uid, name)
        val entry = entries[key] ?: return null
        if (entry.expires <= android.os.SystemClock.elapsedRealtime()) {
            entries.remove(key)
            return null
        }
        return entry.value as T
    }
    @Synchronized fun put(uid: String, name: String, value: Any, token: Long) {
        if (token != generation) return
        entries[Key(uid, name)] = Entry(value, android.os.SystemClock.elapsedRealtime() + TTL_MS)
        while (entries.size > MAX_ENTRIES) entries.remove(entries.keys.first())
    }
    @Synchronized fun invalidateAll() {
        generation++
        entries.clear()
    }
    @Synchronized fun invalidate(uid: String) {
        generation++
        entries.keys.removeAll { it.uid == uid }
    }
}
