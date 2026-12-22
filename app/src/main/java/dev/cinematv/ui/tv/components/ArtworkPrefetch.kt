package dev.cinematv.ui.tv.components

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import coil3.imageLoader
import coil3.request.ImageRequest
import dev.cinematv.data.MediaItem
import dev.cinematv.ui.shared.*
import dev.cinematv.ui.tv.design.GlassQuality
import dev.cinematv.ui.tv.design.LocalTvEffects

/** Shared with BackdropLayer so prefetch keys and consumer keys describe one decode. */
internal const val BACKDROP_DECODE_WIDTH = 1600
internal const val BACKDROP_DECODE_HEIGHT = 900

/** Adjacent stills only, cancellable and disabled by the low-memory policy. */
@Composable
fun ArtworkPrefetch(items: List<MediaItem>, focused: MediaItem?) {
    val effects = LocalTvEffects.current
    if (effects.glass == GlassQuality.BASIC) return
    val context = LocalContext.current
    val environment = LocalGlassEnvironment.current
    val capacity = remember(context, environment?.api, environment?.lowRam, environment?.memoryClassMb) {
        if (environment == null) deviceProfile(context).artworkPrefetchCount
        else resolveDeviceProfile(environment.lowRam, environment.memoryClassMb, environment.api).artworkPrefetchCount
    }
    if (capacity == 0) return
    val indices = remember(items) { artworkIndices(items) }
    val urls = remember(items, indices, focused?.presentationKey, capacity) {
        adjacentArtworkUrls(items, indices, focused?.presentationKey, capacity)
    }
    DisposableEffect(urls) {
        // Same size as the consumer's request. Coil's memory cache key includes the size, so
        // prefetching at a different size warms the disk cache only and the frame that needs
        // the image still pays the decode.
        val requests = urls.map {
            context.imageLoader.enqueue(
                ImageRequest.Builder(context).data(it)
                    .size(BACKDROP_DECODE_WIDTH, BACKDROP_DECODE_HEIGHT).build(),
            )
        }
        onDispose { requests.forEach { it.dispose() } }
    }
}

/** Stable-key index rebuilt with the actual item list, including source changes. */
internal fun artworkIndices(items: List<MediaItem>): Map<String, Int> = buildMap {
    items.forEachIndexed { index, item ->
        val key = item.presentationKey
        if (key !in this) put(key, index)
    }
}

internal fun adjacentArtworkUrls(
    items: List<MediaItem>, indices: Map<String, Int>, focusedKey: String?, capacity: Int,
): List<String> {
    if (capacity <= 0) return emptyList()
    val index = focusedKey?.let(indices::get) ?: return emptyList()
    return listOf(index - 1, index + 1).mapNotNull { items.getOrNull(it)?.let(::landscapeArt) }
        .distinct().take(capacity)
}
