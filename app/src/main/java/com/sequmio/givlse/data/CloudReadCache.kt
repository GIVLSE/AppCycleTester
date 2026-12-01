package com.sequmio.givlse.data

/** Account-scoped short-lived cache. Cached data never authorizes a write.
 * Generation tokens prevent in-flight requests repopulating invalidated data.
 */
internal class BoundedCloudReadCache(
    private val nowMs: () -> Long,
    private val ttlMs: Long = 120_000L,
    private val maxEntries: Int = 48
) {
    private data class Key(val uid: String, val name: String)
    private data class Entry(val value: Any, val expires: Long)
    private val entries = LinkedHashMap<Key, Entry>(16, 0.75f, true)
    private var generation = 0L
    @Synchronized fun token(): Long = generation
    @Suppress("UNCHECKED_CAST")
    @Synchronized fun <T : Any> get(uid: String, name: String): T? {
        val key = Key(uid, name)
        val entry = entries[key] ?: return null
        if (entry.expires <= nowMs()) {
            entries.remove(key)
            return null
        }
        return entry.value as T
    }
    @Synchronized fun put(uid: String, name: String, value: Any, token: Long) {
        if (token != generation) return
        val now = nowMs()
        entries.entries.removeAll { it.value.expires <= now }
        entries.remove(Key(uid,name))
        // Report pages and catalog pages may contain large nested payloads.
        val prefix = when {
            name.startsWith("dashboard:") -> "dashboard:" to 2
            name.startsWith("catalog:") -> "catalog:" to 4
            else -> null
        }
        if (prefix != null) {
            val keys = entries.keys.filter { it.name.startsWith(prefix.first) }
            keys.take((keys.size - prefix.second + 1).coerceAtLeast(0)).forEach { entries.remove(it) }
        }
        entries[Key(uid, name)] = Entry(value, now + ttlMs)
        while (entries.size > maxEntries) entries.remove(entries.keys.first())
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

internal val CloudReadCache = BoundedCloudReadCache(
    nowMs = { System.nanoTime() / 1_000_000L }
)
