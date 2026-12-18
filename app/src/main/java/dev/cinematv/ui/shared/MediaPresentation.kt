package dev.cinematv.ui.shared

import dev.cinematv.data.MediaItem
import dev.cinematv.data.RatingPolicy
import dev.cinematv.data.MediaDomainMapper
import dev.cinematv.data.MediaUrlPolicy
import dev.cinematv.data.ratings.Rating
import dev.cinematv.data.ratings.RatingKinds
import dev.cinematv.data.ratings.RatingRepository
import dev.cinematv.data.ratings.RatingSources
import java.util.Locale
import kotlin.math.roundToInt

/** Provider + id is stable across progressive search batches and route returns. */
val MediaItem.presentationKey: String get() = MediaDomainMapper.entryId(this)

val MediaItem.watchProgress: Float? get() = if (durationMs > 0L) (positionMs.toDouble() / durationMs).toFloat().coerceIn(0f, 1f) else null

/** Compact, nonzero progress text for short resumes and longer viewing sessions. */
fun formatPlaybackPosition(positionMs: Long): String {
    val totalSeconds = positionMs.coerceAtLeast(0L) / 1_000L
    if (totalSeconds == 0L) return "不到 1 秒"
    if (totalSeconds < 60L) return "$totalSeconds 秒"
    val totalMinutes = totalSeconds / 60L
    if (totalMinutes < 60L) {
        val seconds = totalSeconds % 60L
        return if (seconds == 0L) "$totalMinutes 分钟" else "$totalMinutes 分钟 $seconds 秒"
    }
    val totalHours = totalMinutes / 60L
    if (totalHours < 24L) {
        val minutes = totalMinutes % 60L
        return if (minutes == 0L) "$totalHours 小时" else "$totalHours 小时 $minutes 分钟"
    }
    val days = totalHours / 24L
    val hours = totalHours % 24L
    return if (hours == 0L) "$days 天" else "$days 天 $hours 小时"
}

fun MediaItem.metadataLine(includeRating: Boolean = true): String = listOf(
    year, category,
    if (includeRating) {
        RatingPolicy.score(this)?.let { "★ ${ratingSource.ifBlank { "来源评分" }} $rating" }.orEmpty()
    } else "",
    doubanRankLabel().orEmpty(),
    if (sourceCount > 1) "$sourceCount 个片源" else ""
).filter(String::isNotBlank).joinToString(" · ")

/** A chart position is shown only when the record actually carries one. */
fun MediaItem.doubanRankLabel(): String? =
    doubanTopRank?.takeIf { it in 1..250 }?.let { "TOP $it" }

/**
 * Search-only caption. It names the number of **grouped sources**, which is not a count of
 * verified-playable sources: no liveness probe backs this line.
 *
 * Search has no separate header row; the caption is the only rating surface. It therefore
 * carries up to two source-labelled scores in the same single line, so the grid geometry and
 * its row virtualization stay untouched.
 */
fun MediaItem.searchMetadataLine(
    primarySource: String? = null,
    nowMs: Long = System.currentTimeMillis(),
): String {
    val ratings = ratingViews(nowMs, primarySource, limit = 2)
    val ratingText = if (ratings.isEmpty()) {
        RatingPolicy.score(this, nowMs)?.let {
            "★ ${rating.trim()} ${ratingSource.ifBlank { "来源评分" }}"
        }.orEmpty()
    } else {
        ratings.joinToString(" · ") { "★ ${it.scoreText} ${it.sourceLabel}" }
    }
    return listOf(
        ratingText, year, category,
        if (sourceCount > 1) "$sourceCount 个来源" else ""
    ).filter(String::isNotBlank).joinToString(" · ")
}

/**
 * One source-labelled score for the detail strip. Scores are never averaged or relabelled:
 * each row keeps its own provider, score and scale.
 */
data class RatingView(
    val sourceKey: String,
    val sourceLabel: String,
    val kindLabel: String,
    val scoreText: String,
    val isPrimary: Boolean,
)

fun MediaItem.ratingViews(
    nowMs: Long = System.currentTimeMillis(),
    primarySource: String? = null,
    includeDouban: Boolean = true,
    limit: Int = 3,
): List<RatingView> {
    val ratings = RatingRepository.display(this, nowMs, includeDouban)
    if (ratings.isEmpty()) return emptyList()
    val preferred = primarySource?.let { source ->
        ratings.firstOrNull { RatingSources.normalize(it.source) == RatingSources.normalize(source) }
    }
    val ordered = if (preferred != null) listOf(preferred) + ratings.filter { it !== preferred } else ratings
    val primary = preferred ?: ratings.first()
    return ordered.take(limit).map { rating ->
        RatingView(
            sourceKey = RatingSources.normalize(rating.source),
            sourceLabel = RatingSources.label(rating.source),
            kindLabel = RatingKinds.label(rating.kind),
            scoreText = formatRatingScore(rating),
            isPrimary = rating === primary,
        )
    }
}

/** Ten-point scores keep one decimal; 100-point scores read as a percentage. */
private fun formatRatingScore(rating: Rating): String =
    if (rating.scale == 100) "${rating.score.roundToInt()}%" else String.format(Locale.ROOT, "%.1f", rating.score)

/**
 * A readable label for one selectable source/version. It never contains a URL or a credential.
 * [MediaDomainMapper.versionId] stays the identity; this is display text only.
 */
fun MediaItem.sourceOptionLabel(): String = buildString {
    append(source?.name?.takeIf(String::isNotBlank) ?: if (source == null) "元数据目录" else "片源")
    if (isTv) seasonNumber?.let { append(" · 第 $it 季") }
}

/**
 * Labels for a source row. A repeated label gets a "版本 N" suffix so two versions of one
 * provider are distinguishable; a single occurrence keeps the plain name.
 */
fun sourceOptionLabels(items: List<MediaItem>): List<Pair<MediaItem, String>> {
    val base = items.map { it.sourceOptionLabel() }
    val counts = base.groupingBy { it }.eachCount()
    val seen = mutableMapOf<String, Int>()
    return items.mapIndexed { index, item ->
        val label = base[index]
        if ((counts[label] ?: 0) > 1) {
            val ordinal = (seen[label] ?: 0) + 1
            seen[label] = ordinal
            item to "$label · 版本 $ordinal"
        } else item to label
    }
}

/** Narrow cards keep a valid score and its actual source ahead of optional detail. */
fun MediaItem.cardMetadataLine(): String = listOf(
    RatingPolicy.score(this)?.let { "★ ${rating.trim()} ${ratingSource.ifBlank { "来源评分" }}" }.orEmpty(),
    year, category,
    if (sourceCount > 1) "$sourceCount 个片源" else ""
).filter(String::isNotBlank).joinToString(" · ")

data class CatalogFilter(val category: String? = null, val year: String? = null, val ratedFirst: Boolean = false) {
    fun apply(items: List<MediaItem>): List<MediaItem> {
        val filtered = items.filter { (category == null || it.category == category) && (year == null || it.year == year) }
        return if (ratedFirst) filtered.sortedByDescending { RatingPolicy.score(it) ?: -1.0 } else filtered
    }
}

/** A poster is never a valid full-screen landscape fallback. */
fun landscapeArt(item: MediaItem?): String? =
    item?.backdrop?.let { MediaUrlPolicy.artworkUrl(it) }?.takeIf {
        it.startsWith("https://") || it.startsWith("http://") || it.startsWith("android.resource://")
    }
