package dev.cinematv.data

import org.json.JSONArray
import org.json.JSONObject

/** Opaque, bounded on-device user confirmations. No title, URL, account, or provider payload is stored. */
object PlaybackEpisodeMappingStore {
    const val MAX_ENTRIES = 300
    private val keyPattern = Regex("version:[0-9a-f]{64}\\|(?:movie|[1-9]\\d{0,9})\\|[0-9a-f]{16}")

    fun decode(raw: String?): List<ConfirmedEpisodeMapping>? {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            require(array.length() <= MAX_ENTRIES)
            (0 until array.length()).map { index ->
                val row = requireNotNull(array.optJSONObject(index))
                val first = row.optString("first")
                val second = row.optString("second")
                val time = row.optLong("confirmedAt", -1L)
                require(keyPattern.matches(first) && keyPattern.matches(second) && first != second && time >= 0L)
                ConfirmedEpisodeMapping(first, second, row.optBoolean("sameTimeline", false), time)
            }.distinctBy { canonicalPair(it.firstEpisodeKey, it.secondEpisodeKey) }
        }.getOrNull()
    }

    fun find(
        records: List<ConfirmedEpisodeMapping>,
        firstEpisodeKey: String,
        secondEpisodeKey: String
    ): ConfirmedEpisodeMapping? = records.firstOrNull { it.matches(firstEpisodeKey, secondEpisodeKey) }

    /** Returns null for corrupt input so saving never silently overwrites unreadable preferences. */
    fun upsert(raw: String?, mapping: ConfirmedEpisodeMapping): String? {
        if (!keyPattern.matches(mapping.firstEpisodeKey) || !keyPattern.matches(mapping.secondEpisodeKey) ||
            mapping.firstEpisodeKey == mapping.secondEpisodeKey || mapping.confirmedAtEpochMs < 0L) return null
        val existing = decode(raw) ?: return null
        val pair = canonicalPair(mapping.firstEpisodeKey, mapping.secondEpisodeKey)
        val next = (existing.filterNot { canonicalPair(it.firstEpisodeKey, it.secondEpisodeKey) == pair } + mapping)
            .sortedByDescending { it.confirmedAtEpochMs }
            .take(MAX_ENTRIES)
        val array = JSONArray()
        next.forEach { row ->
            array.put(JSONObject().put("first", row.firstEpisodeKey).put("second", row.secondEpisodeKey)
                .put("sameTimeline", row.sameTimelineConfirmed).put("confirmedAt", row.confirmedAtEpochMs))
        }
        return array.toString()
    }

    private fun canonicalPair(a: String, b: String): Pair<String, String> =
        if (a <= b) a to b else b to a
}
