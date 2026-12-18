package dev.cinematv.data

import java.net.URI
import java.util.Locale

enum class MediaEndpointDisposition {
    MEDIA_BYTES_AVAILABLE, HLS_PLAYLIST_AVAILABLE, AUTH_RESTRICTED, TEMPORARY_FAILURE, UNKNOWN
}

/** Contains a bounded diagnosis only. It intentionally contains no URL, headers or body. */
data class MediaEndpointProbe(val disposition: MediaEndpointDisposition, val message: String) {
    val mayTryVerifiedAlternative: Boolean
        get() = disposition == MediaEndpointDisposition.TEMPORARY_FAILURE
}

/** Static response classifier used by the bounded, unauthenticated Range probe. */
object MediaEndpointProbePolicy {
    const val MAX_RANGE_BYTES = 64 * 1024
    const val MAX_PLAYLIST_BYTES = 256 * 1024

    fun looksLikeHlsPath(url: String): Boolean = runCatching {
        URI(url).path.orEmpty().lowercase(Locale.ROOT).endsWith(".m3u8")
    }.getOrDefault(false)

    fun classify(status: Int, contentType: String, url: String, body: ByteArray): MediaEndpointProbe {
        if (status == 401 || status == 403 || status == 407 || status == 429 || status == 451) {
            return MediaEndpointProbe(MediaEndpointDisposition.AUTH_RESTRICTED, "需要授权或请求受限")
        }
        if (status == 404 || status == 408 || status == 410 || status == 500 || status == 502 || status == 503 || status == 504) {
            return MediaEndpointProbe(MediaEndpointDisposition.TEMPORARY_FAILURE, "当前地址暂不可用")
        }
        if (status !in 200..299 || body.isEmpty()) {
            return MediaEndpointProbe(MediaEndpointDisposition.UNKNOWN, "暂时无法确认媒体地址")
        }
        val type = contentType.substringBefore(';').trim().lowercase(Locale.ROOT)
        val prefix = body.take(512).toByteArray().toString(Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
        val hlsExpected = type.contains("mpegurl") || looksLikeHlsPath(url) || prefix.startsWith("#EXTM3U")
        if (hlsExpected) {
            val playlist = body.toString(Charsets.UTF_8).removePrefix("\uFEFF").trimStart()
            val lines = playlist.lineSequence().map(String::trim).toList()
            if (lines.any(::hasEncryptedOrProtectedHlsTag)) {
                return MediaEndpointProbe(MediaEndpointDisposition.UNKNOWN,
                    "播放清单包含受保护内容，无法确认能否播放")
            }
            val entries = scanHlsEntries(lines)
            val valid = playlist.startsWith("#EXTM3U") && (entries.hasSegment || entries.hasVariant)
            return if (valid) MediaEndpointProbe(MediaEndpointDisposition.HLS_PLAYLIST_AVAILABLE, "媒体清单可读取，解码仍由播放器确认")
            else MediaEndpointProbe(MediaEndpointDisposition.UNKNOWN, "未能确认媒体清单格式")
        }
        val bytes = body
        val isMp4 = bytes.size >= 12 && bytes.copyOfRange(4, 8).contentEquals("ftyp".toByteArray())
        val isWebm = bytes.size >= 4 && bytes.copyOfRange(0, 4).contentEquals(byteArrayOf(0x1a, 0x45, 0xdf.toByte(), 0xa3.toByte()))
        val isTransportStream = bytes.size >= 377 && bytes[0] == 0x47.toByte() && bytes[188] == 0x47.toByte() && bytes[376] == 0x47.toByte()
        return if (isMp4 || isWebm || isTransportStream) {
            MediaEndpointProbe(MediaEndpointDisposition.MEDIA_BYTES_AVAILABLE, "媒体数据可读取，解码仍由播放器确认")
        } else MediaEndpointProbe(MediaEndpointDisposition.UNKNOWN, "响应不是已识别的媒体格式")
    }

    private data class HlsEntries(
        val hasSegment: Boolean,
        val hasVariant: Boolean,
        val firstEntry: String?
    )

    /**
     * HLS tags and their URI may have other tags (program date, discontinuity, byterange)
     * or blank lines between them. Consume the next non-comment line after each pending tag.
     */
    private fun scanHlsEntries(lines: List<String>): HlsEntries {
        var waitingForSegment = false
        var waitingForVariant = false
        var hasSegment = false
        var hasVariant = false
        var firstVariant: String? = null
        var firstSegment: String? = null
        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#")) {
                if (line.startsWith("#EXTINF:")) waitingForSegment = true
                else if (line.startsWith("#EXT-X-STREAM-INF:")) waitingForVariant = true
                continue
            }
            if (waitingForVariant) {
                hasVariant = true
                if (firstVariant == null) firstVariant = line
                waitingForVariant = false
            }
            if (waitingForSegment) {
                hasSegment = true
                if (firstSegment == null) firstSegment = line
                waitingForSegment = false
            }
        }
        return HlsEntries(hasSegment, hasVariant, firstVariant ?: firstSegment)
    }

    /** First media entry, preferring a variant playlist. The caller restricts it to same origin. */
    fun firstHlsEntry(baseUrl: String, body: ByteArray): String? = runCatching {
        val text = body.toString(Charsets.UTF_8).removePrefix("\uFEFF").trimStart()
        if (!text.startsWith("#EXTM3U")) return null
        val lines = text.lineSequence().map(String::trim).toList()
        if (lines.any(::hasEncryptedOrProtectedHlsTag)) return null
        val child = scanHlsEntries(lines).firstEntry ?: return null
        val base = URI(baseUrl)
        val resolved = base.resolve(child).normalize()
        if (resolved.scheme?.lowercase(Locale.ROOT) !in setOf("http", "https") ||
            resolved.host.isNullOrBlank() || resolved.userInfo != null) return null
        resolved.toASCIIString()
    }.getOrNull()

    fun sameOrigin(firstUrl: String, secondUrl: String): Boolean = runCatching {
        val first = URI(firstUrl)
        val second = URI(secondUrl)
        first.scheme.equals(second.scheme, ignoreCase = true) &&
            first.host.equals(second.host, ignoreCase = true) && effectivePort(first) == effectivePort(second)
    }.getOrDefault(false)

    private fun effectivePort(uri: URI): Int = when {
        uri.port > 0 -> uri.port
        uri.scheme.equals("https", ignoreCase = true) -> 443
        else -> 80
    }

    private fun hasEncryptedOrProtectedHlsTag(line: String): Boolean {
        if (line.startsWith("#EXT-X-SESSION-KEY:", ignoreCase = true)) return true
        if (!line.startsWith("#EXT-X-KEY:", ignoreCase = true)) return false
        val attributes = line.substringAfter(':').split(',').associate { part ->
            part.substringBefore('=').trim().uppercase(Locale.ROOT) to
                part.substringAfter('=', "").trim().trim('"')
        }
        val method = attributes["METHOD"]?.uppercase(Locale.ROOT)
        val keyFormat = attributes["KEYFORMAT"]?.lowercase(Locale.ROOT)
        return method != "NONE" || (!keyFormat.isNullOrBlank() && keyFormat != "identity")
    }
}
