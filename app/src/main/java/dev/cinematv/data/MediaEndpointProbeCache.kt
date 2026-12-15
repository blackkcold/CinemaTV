package dev.cinematv.data

import java.security.MessageDigest
import java.util.LinkedHashMap

/**
 * Short lived, process local hints for successful media byte checks. Keys are SHA-256 digests,
 * so signed URLs and query tokens are never retained in cache entries or diagnostics.
 * Negative, restricted and unknown results are deliberately never cached.
 */
internal class MediaEndpointProbeCache(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private data class Entry(val result: MediaEndpointProbe, val checkedAtMs: Long, val expiresAtMs: Long)

    private val entries = object : LinkedHashMap<String, Entry>(16, 0.75f, true) {}

    init {
        require(maxEntries > 0)
        require(ttlMs > 0L)
    }

    @Synchronized
    fun get(url: String): MediaEndpointProbe? {
        val key = key(url)
        val entry = entries[key] ?: return null
        if (nowMs() >= entry.expiresAtMs) {
            entries.remove(key)
            return null
        }
        return entry.result
    }

    @Synchronized
    fun record(url: String, result: MediaEndpointProbe) {
        if (result.disposition !in setOf(
                MediaEndpointDisposition.MEDIA_BYTES_AVAILABLE,
                MediaEndpointDisposition.HLS_PLAYLIST_AVAILABLE,
            )) return
        val now = nowMs()
        entries[key(url)] = Entry(result, now, now + ttlMs)
        while (entries.size > maxEntries) entries.entries.iterator().run {
            if (hasNext()) { next(); remove() }
        }
    }

    /** Timestamp used only to order already known candidates; it exposes no endpoint details. */
    @Synchronized
    fun successfulAt(url: String): Long? {
        val key = key(url)
        val entry = entries[key] ?: return null
        if (nowMs() >= entry.expiresAtMs) {
            entries.remove(key)
            return null
        }
        return entry.checkedAtMs
    }

    @Synchronized
    fun clear() = entries.clear()

    @Synchronized
    fun invalidate(url: String) { entries.remove(key(url)) }

    private fun key(url: String): String = MessageDigest.getInstance("SHA-256")
        .digest(url.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    companion object {
        const val DEFAULT_MAX_ENTRIES = 128
        const val DEFAULT_TTL_MS = 30_000L
    }
}
