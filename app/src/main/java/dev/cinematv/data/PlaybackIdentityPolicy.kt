package dev.cinematv.data

import java.text.Normalizer
import java.util.Locale

enum class WorkIdentityEvidence { TRUSTED_METADATA, STRICT_CATALOG_CANDIDATE, CONFLICT, UNKNOWN }
enum class EpisodeIdentityEvidence { TRUSTED_LABEL, USER_CONFIRMED, CANDIDATE_ONLY, CONFLICT, UNKNOWN }

data class CrossSourceEpisodeMatch(
    val work: WorkIdentityEvidence,
    val episode: EpisodeIdentityEvidence,
    val sourceEpisodeKey: String?,
    val candidateEpisodeKey: String?,
    /** Automatic switching before a first frame is permitted only on explicit same-work/episode evidence. */
    val mayAutoSwitchBeforeFirstFrame: Boolean,
    /** Cross-source time-axis continuity needs an explicit verified mapping; never inferred from names. */
    val mayAutoSwitchDuringPlayback: Boolean
)

/** Persist only an explicit pair of source-scoped episode keys, never URLs or titles. */
data class ConfirmedEpisodeMapping(
    val firstEpisodeKey: String,
    val secondEpisodeKey: String,
    val sameTimelineConfirmed: Boolean,
    val confirmedAtEpochMs: Long
) {
    fun matches(first: String, second: String): Boolean =
        (firstEpisodeKey == first && secondEpisodeKey == second) ||
            (firstEpisodeKey == second && secondEpisodeKey == first)
}

/**
 * Cross-source playback matching is deliberately stricter than search/display grouping.
 * Provider episode IDs are source-local, array positions are never identity, and local work
 * associations are display-only. A title/year/people match may suggest a candidate but cannot
 * authorize an automatic switch.
 */
object PlaybackIdentityPolicy {
    /** A short-lived, per-resolution index. It is never cached globally and carries no URLs. */
    class ListingIndex internal constructor(
        private val episodeKeys: List<String?>,
        private val normalizedUniqueNames: List<String?>,
    ) {
        fun episodeKey(index: Int): String? = episodeKeys.getOrNull(index)
        fun meaningfulLabel(index: Int): String? = normalizedUniqueNames.getOrNull(index)
            ?.takeUnless(PlaybackIdentityPolicy::genericLabel)
    }

    fun evaluate(
        current: MediaItem,
        currentEpisode: Int,
        candidate: MediaItem,
        candidateEpisode: Int,
        confirmedMapping: ConfirmedEpisodeMapping? = null
    ): CrossSourceEpisodeMatch = evaluateIndexed(
        current, currentEpisode, candidate, candidateEpisode,
        listingIndex(current), listingIndex(candidate), confirmedMapping,
    )

    fun evaluateIndexed(
        current: MediaItem,
        currentEpisode: Int,
        candidate: MediaItem,
        candidateEpisode: Int,
        currentIndex: ListingIndex,
        candidateIndex: ListingIndex,
        confirmedMapping: ConfirmedEpisodeMapping? = null,
        knownWorkEvidence: WorkIdentityEvidence? = null,
    ): CrossSourceEpisodeMatch {
        val currentKey = currentIndex.episodeKey(currentEpisode)
        val candidateKey = candidateIndex.episodeKey(candidateEpisode)
        val workEvidence = knownWorkEvidence ?: workEvidence(current, candidate)
        val crossesSource = current.source?.url != null && candidate.source?.url != null &&
            current.source.url != candidate.source.url
        val episodeEvidence = when {
            workEvidence == WorkIdentityEvidence.CONFLICT -> EpisodeIdentityEvidence.CONFLICT
            !crossesSource -> EpisodeIdentityEvidence.UNKNOWN
            currentEpisode !in current.episodes.indices || candidateEpisode !in candidate.episodes.indices ->
                EpisodeIdentityEvidence.UNKNOWN
            currentKey != null && candidateKey != null && confirmedMapping?.matches(currentKey, candidateKey) == true ->
                EpisodeIdentityEvidence.USER_CONFIRMED
            workEvidence == WorkIdentityEvidence.TRUSTED_METADATA &&
                sameEpisodeLabelIndexed(current, currentEpisode, candidate, candidateEpisode, currentIndex, candidateIndex) ->
                EpisodeIdentityEvidence.TRUSTED_LABEL
            workEvidence in setOf(WorkIdentityEvidence.TRUSTED_METADATA, WorkIdentityEvidence.STRICT_CATALOG_CANDIDATE) ->
                EpisodeIdentityEvidence.CANDIDATE_ONLY
            else -> EpisodeIdentityEvidence.UNKNOWN
        }
        val autoBeforeFrame = episodeEvidence == EpisodeIdentityEvidence.USER_CONFIRMED ||
            (episodeEvidence == EpisodeIdentityEvidence.TRUSTED_LABEL && workEvidence == WorkIdentityEvidence.TRUSTED_METADATA)
        return CrossSourceEpisodeMatch(
            work = workEvidence,
            episode = episodeEvidence,
            sourceEpisodeKey = currentKey,
            candidateEpisodeKey = candidateKey,
            mayAutoSwitchBeforeFirstFrame = autoBeforeFrame,
            mayAutoSwitchDuringPlayback = episodeEvidence == EpisodeIdentityEvidence.USER_CONFIRMED &&
                confirmedMapping?.sameTimelineConfirmed == true
        )
    }

    /** Stable only inside one listing. Exact signed URLs are not durable mapping keys. */
    fun persistentEpisodeKey(item: MediaItem, index: Int): String? {
        return listingIndex(item).episodeKey(index)
    }

    /** Precompute unique IDs, normalized labels and the ordered-list fingerprint once per work. */
    fun listingIndex(item: MediaItem): ListingIndex {
        val size = item.episodes.size
        if (size == 0 || size > MAX_LISTING_EPISODES) return ListingIndex(emptyList(), emptyList())
        val rawIds = List(size) { index -> boundedEpisodeValue(item.episodeIds.getOrNull(index), MAX_EPISODE_ID_LENGTH) }
        val rawNames = List(size) { index -> boundedEpisodeValue(item.episodeNames.getOrNull(index), MAX_EPISODE_LABEL_LENGTH) }
        val normalizedIds = rawIds.map(::normalize)
        val normalizedNames = rawNames.map(::normalize)
        val uniqueIds = uniqueOnly(rawIds, normalizedIds)
        val uniqueNames = uniqueOnly(rawNames, normalizedNames)
        val versionAndSeason = if (!item.mediaTypeKnown || item.source == null) null else {
            val season = if (item.isTv) item.seasonNumber?.takeIf { it > 0 }?.toString()
                else if (size == 1) "movie" else null
            season?.let { MediaDomainMapper.versionId(item) to it }
        }
        // A user-confirmed mapping belongs to this exact ordered listing. Count and ordering are
        // part of the digest so an insertion, deletion, reorder or renamed/reidentified episode
        // forces confirmation again. The digest contains no URL, title or provider payload.
        val listingSignature = buildString {
            append(size)
            for (index in 0 until size) append('|').append(index).append(':')
                .append(normalizedIds[index]).append(':').append(normalizedNames[index])
        }
        val listingDigest = MediaDomainMapper.shortDigest(listingSignature)
        val workSignature = listOf(
            normalize(item.title).take(MAX_WORK_TEXT_LENGTH),
            item.year.trim().take(4),
            if (item.mediaTypeKnown) if (item.isTv) "tv" else "movie" else "unknown",
            trustedIds(item).toSortedMap().entries.take(MAX_WORK_IDS)
                .joinToString("|") { "${it.key}:${it.value.take(MAX_WORK_TEXT_LENGTH)}" },
            item.actors.asSequence().take(MAX_WORK_ACTORS).map(::normalize)
                .filter(String::isNotBlank).sorted().joinToString("|"),
        ).joinToString("#")
        val workDigest = MediaDomainMapper.shortDigest(workSignature)
        val keys = List(size) { index ->
            val (version, season) = versionAndSeason ?: return@List null
            val identity = uniqueIds[index]?.let { "provider:$it" }
                ?: uniqueNames[index]?.takeUnless(::genericLabel)?.let { "label:$it" }
                ?: if (!item.isTv && size == 1) "single-movie" else return@List null
            listOf(version, season, MediaDomainMapper.shortDigest("$workDigest|$listingDigest|$identity")).joinToString("|")
        }
        return ListingIndex(keys, uniqueNames)
    }

    private fun uniqueOnly(raw: List<String>, normalized: List<String>): List<String?> {
        val counts = normalized.asSequence().filter(String::isNotBlank).groupingBy { it }.eachCount()
        return raw.indices.map { index ->
            val key = normalized[index]
            raw[index].takeIf { key.isNotBlank() && counts[key] == 1 }
        }
    }

    private fun boundedEpisodeValue(value: String?, maxLength: Int): String =
        value?.trim()?.takeIf { it.isNotBlank() && it.length <= maxLength }.orEmpty()

    fun workEvidence(a: MediaItem, b: MediaItem): WorkIdentityEvidence {
        val yearA = a.year.trim()
        val yearB = b.year.trim()
        if (yearA.isNotBlank() && yearB.isNotBlank() && yearA != yearB &&
            isFourDigitYear(yearA) && isFourDigitYear(yearB)) return WorkIdentityEvidence.CONFLICT
        if ((a.mediaTypeKnown && b.mediaTypeKnown && a.isTv != b.isTv) ||
            (a.isTv && b.isTv && a.seasonNumber != null && b.seasonNumber != null && a.seasonNumber != b.seasonNumber)) {
            return WorkIdentityEvidence.CONFLICT
        }
        val idsA = trustedIds(a)
        val idsB = trustedIds(b)
        val commonNamespaces = idsA.keys.intersect(idsB.keys)
        if (commonNamespaces.any { namespace -> idsA[namespace] != idsB[namespace] }) {
            return WorkIdentityEvidence.CONFLICT
        }
        if (commonNamespaces.isNotEmpty()) return WorkIdentityEvidence.TRUSTED_METADATA
        val samePeople = meaningfulPeople(a.actors).intersect(meaningfulPeople(b.actors)).isNotEmpty()
        val exactKnownCatalogWork = a.mediaTypeKnown && b.mediaTypeKnown && a.isTv == b.isTv &&
            isFourDigitYear(yearA) && yearA == yearB &&
            normalize(a.title).isNotBlank() && normalize(a.title) == normalize(b.title) && samePeople
        return if (exactKnownCatalogWork) WorkIdentityEvidence.STRICT_CATALOG_CANDIDATE else WorkIdentityEvidence.UNKNOWN
    }

    private fun trustedIds(item: MediaItem): Map<String, String> = item.metadataIds.entries
        .mapNotNull { (namespace, id) ->
            val normalizedNamespace = namespace.trim().lowercase(Locale.ROOT)
            val normalizedId = id.trim()
            if (normalizedNamespace in MediaIdentity.TRUSTED_ID_NAMESPACES && normalizedId.isNotBlank())
                normalizedNamespace to normalizedId else null
        }.toMap()

    /** Same meaningful, unique episode label and known season. Callers still need work evidence. */
    fun sameEpisodeLabel(a: MediaItem, ai: Int, b: MediaItem, bi: Int): Boolean {
        return sameEpisodeLabelIndexed(a, ai, b, bi, listingIndex(a), listingIndex(b))
    }

    fun sameEpisodeLabelIndexed(
        a: MediaItem, ai: Int, b: MediaItem, bi: Int,
        aIndex: ListingIndex, bIndex: ListingIndex,
    ): Boolean {
        if (!a.isTv || !b.isTv || !a.mediaTypeKnown || !b.mediaTypeKnown) return false
        if (a.seasonNumber == null || b.seasonNumber == null || a.seasonNumber != b.seasonNumber) return false
        val nameA = aIndex.meaningfulLabel(ai) ?: return false
        val nameB = bIndex.meaningfulLabel(bi) ?: return false
        return nameA.isNotBlank() && nameA == nameB
    }

    /**
     * Whether a candidate episode is plausible enough to show for an explicit user decision.
     * This never authorizes automatic switching. A single-track movie is offered only when the
     * work itself already has affirmative evidence and both sides are known movies.
     */
    fun canOfferForUserConfirmation(a: MediaItem, ai: Int, b: MediaItem, bi: Int): Boolean {
        return canOfferForUserConfirmationIndexed(a, ai, b, bi,
            listingIndex(a), listingIndex(b), workEvidence(a, b))
    }

    fun canOfferForUserConfirmationIndexed(
        a: MediaItem, ai: Int, b: MediaItem, bi: Int,
        aIndex: ListingIndex, bIndex: ListingIndex,
        work: WorkIdentityEvidence,
    ): Boolean {
        if (work !in setOf(WorkIdentityEvidence.TRUSTED_METADATA,
                WorkIdentityEvidence.STRICT_CATALOG_CANDIDATE)) return false
        if (a.isTv && b.isTv) return sameEpisodeLabelIndexed(a, ai, b, bi, aIndex, bIndex)
        return a.mediaTypeKnown && b.mediaTypeKnown && !a.isTv && !b.isTv &&
            a.episodes.size == 1 && b.episodes.size == 1 && ai == 0 && bi == 0
    }

    private fun meaningfulPeople(values: List<String>): Set<String> = values.map(::normalize)
        .filter { it.length >= 2 && it !in setOf("未知", "佚名", "演员", "unknown", "null") }.toSet()

    private fun genericLabel(value: String): Boolean {
        val compact = normalize(value)
        return compact in setOf("正片", "正片片段", "预告", "预告片", "上集", "下集", "花絮", "片花", "trailer", "preview") ||
            Regex("(?i)(第\\s*\\d+\\s*集|第\\s*\\d+\\s*段|分段\\s*\\d+|episode\\s*\\d+|ep\\.?\\s*0*\\d+|part\\s*\\d+|\\d+)").matches(value.trim())
    }

    private fun normalize(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).replace(Regex("[\\p{P}\\p{Z}\\s]+"), "")

    private fun isFourDigitYear(value: String): Boolean = value.trim().matches(Regex("(?:19|20)\\d{2}"))

    const val MAX_LISTING_EPISODES = 600
    private const val MAX_EPISODE_ID_LENGTH = 256
    private const val MAX_EPISODE_LABEL_LENGTH = 512
    private const val MAX_WORK_TEXT_LENGTH = 256
    private const val MAX_WORK_IDS = 20
    private const val MAX_WORK_ACTORS = 30
}
