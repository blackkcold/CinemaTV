package dev.cinematv.ui.tv.components

import dev.cinematv.data.MediaItem
import dev.cinematv.ui.shared.presentationKey
import org.junit.Assert.assertEquals
import org.junit.Test

class ArtworkPrefetchTest {
    private fun item(id: String, art: String = "https://example.com/$id.jpg") =
        MediaItem(id = id, title = id, backdrop = art)

    @Test fun onlyAdjacentDistinctValidArtIsPrefetchedWithinCapacity() {
        val items = listOf(item("a"), item("b"), item("c"), item("d"))
        val indices = artworkIndices(items)
        val key = items[1].presentationKey
        assertEquals(emptyList<String>(), adjacentArtworkUrls(items, indices, key, 0))
        assertEquals(listOf(items[0].backdrop), adjacentArtworkUrls(items, indices, key, 1))
        assertEquals(listOf(items[0].backdrop, items[2].backdrop), adjacentArtworkUrls(items, indices, key, 2))
        assertEquals(emptyList<String>(), adjacentArtworkUrls(items, indices, "stale", 2))
        val duplicates = listOf(item("a"), item("b"), item("c", items[0].backdrop))
        assertEquals(listOf(items[0].backdrop),
            adjacentArtworkUrls(duplicates, artworkIndices(duplicates), key, 2))
        val invalid = listOf(item("a", "file:///private/image"), item("b"), item("c"))
        assertEquals(listOf(items[2].backdrop),
            adjacentArtworkUrls(invalid, artworkIndices(invalid), key, 2))
    }

    @Test fun replacementWithSameKeyUsesNewArtworkAndMissingKeyDoesNotResolve() {
        val original = listOf(item("a"), item("b"), item("c"))
        val replacement = listOf(item("a", "https://example.com/new.jpg"), item("b"))
        val key = original[1].presentationKey
        assertEquals(listOf(replacement[0].backdrop),
            adjacentArtworkUrls(replacement, artworkIndices(replacement), key, 2))
        assertEquals(emptyList<String>(),
            adjacentArtworkUrls(replacement, artworkIndices(replacement), original[2].presentationKey, 2))
    }
}
