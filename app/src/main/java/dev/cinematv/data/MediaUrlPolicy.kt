package dev.cinematv.data

import dev.cinematv.BuildConfig
import java.net.URI

/**
 * URL policy for untrusted provider payloads that reach playback or image loaders.
 *
 * Playback URLs must be absolute HTTP(S) addresses (LAN and loopback HTTP remain valid).
 * Artwork may additionally be an app-owned `android.resource://` asset so bundled fixtures
 * and future built-in artwork keep working, while `file://`, `content://`, `javascript:`
 * and third-party resource authorities are dropped.
 */
object MediaUrlPolicy {
    fun isPlayableUrl(value: String): Boolean = SourceResolutionPolicy.usableUrl(value.trim())

    fun artworkUrl(value: String, packageName: String = BuildConfig.APPLICATION_ID): String {
        val cleaned = value.trim()
        if (cleaned.isEmpty()) return ""
        return if (isAllowedArtworkUrl(cleaned, packageName)) cleaned else ""
    }

    fun isAllowedArtworkUrl(value: String, packageName: String = BuildConfig.APPLICATION_ID): Boolean =
        runCatching {
            val uri = URI(value.trim())
            when (uri.scheme?.lowercase()) {
                "http", "https" -> !uri.host.isNullOrBlank() &&
                    uri.userInfo == null &&
                    (uri.port == -1 || uri.port in 1..65_535)
                "android.resource" -> uri.rawUserInfo == null &&
                    !uri.authority.isNullOrBlank() &&
                    uri.authority.equals(packageName, ignoreCase = true) &&
                    !uri.path.isNullOrBlank() &&
                    uri.rawQuery == null && uri.rawFragment == null
                else -> false
            }
        }.getOrDefault(false)
}
