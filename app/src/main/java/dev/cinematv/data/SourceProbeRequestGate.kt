package dev.cinematv.data

/** Prevents late source checks from publishing after a newer check or source-list change. */
internal class SourceProbeRequestGate {
    private var nextGeneration = 0L
    private val active = mutableMapOf<String, Long>()

    fun begin(sourceUrl: String): Long = (++nextGeneration).also { active[sourceUrl] = it }

    fun isCurrent(sourceUrl: String, generation: Long): Boolean = active[sourceUrl] == generation

    fun finish(sourceUrl: String, generation: Long) {
        if (isCurrent(sourceUrl, generation)) active.remove(sourceUrl)
    }

    fun invalidate(sourceUrl: String) { active.remove(sourceUrl) }

    fun clear() { active.clear() }
}
