package dev.cinematv.data

import java.net.URI

/**
 * Credential transport policy for LibreTV and the optional BFF.
 *
 * Media playback and public metadata may legitimately use plain HTTP on a local network,
 * so the app keeps cleartext transport available for media. Credentials are different:
 * LibreTV passwords, session cookies and BFF bearer tokens must not travel in cleartext
 * without an explicit, origin-scoped acknowledgement.
 */
object CredentialTransportPolicy {
    /**
     * Stable key for a configured base URL: lower-case scheme/host, effective port and a
     * trailing-slash-normalized path. Returns null for malformed or credential-bearing URLs.
     */
    fun originKey(raw: String): String? = runCatching {
        val uri = URI(raw.trim())
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.trim()?.takeIf { it.isNotBlank() }?.lowercase() ?: return null
        if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return null
        val port = effectivePort(uri, scheme)
        if (port !in 1..65_535) return null
        val path = (uri.rawPath ?: "").trimEnd('/')
        "$scheme://$host:$port$path"
    }.getOrNull()

    fun isLoopbackHost(host: String?): Boolean {
        val normalized = host?.trim()?.lowercase()
            ?.removePrefix("[")?.removeSuffix("]")
            ?.substringBefore('%') // zone ids do not change the address family
            ?.takeIf { it.isNotBlank() } ?: return false
        if (normalized == "localhost" || normalized.endsWith(".localhost")) return true
        if (normalized == "::1" || normalized == "0:0:0:0:0:0:0:1") return true
        val parts = normalized.split('.')
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull()?.takeIf { value -> value in 0..255 } ?: return false }
        return octets[0] == 127
    }

    fun isHttpsUrl(raw: String): Boolean = runCatching {
        val uri = URI(raw.trim())
        uri.scheme?.equals("https", ignoreCase = true) == true && !uri.host.isNullOrBlank()
    }.getOrDefault(false)

    fun isLoopbackHttpUrl(raw: String): Boolean = runCatching {
        val uri = URI(raw.trim())
        uri.scheme?.equals("http", ignoreCase = true) == true && isLoopbackHost(uri.host)
    }.getOrDefault(false)

    /**
     * True when credentials may be sent to [url]. HTTPS is always accepted. Plain HTTP is
     * accepted for loopback hosts without a prompt; any other HTTP origin requires the exact
     * normalized origin to have been acknowledged by the user. The same rule protects
     * LibreTV passwords/cookies and the optional BFF bearer token.
     */
    fun credentialsAllowed(url: String, acknowledgedOrigins: Set<String>): Boolean {
        val origin = originKey(url) ?: return false
        return when {
            origin.startsWith("https://") -> true
            isLoopbackHttpUrl(url) -> true
            else -> acknowledgedOrigins.any { acknowledged -> originKey(acknowledged) == origin }
        }
    }

    fun credentialsAllowed(url: String, acknowledgedOrigin: String?): Boolean =
        credentialsAllowed(url, if (acknowledgedOrigin == null) emptySet() else setOf(acknowledgedOrigin))

    /** Secure baseline with no user acknowledgement: HTTPS or loopback HTTP only. */
    fun metadataUrlAllowed(url: String): Boolean {
        val origin = originKey(url) ?: return false
        return origin.startsWith("https://") || isLoopbackHttpUrl(url)
    }

    /** BFF metadata credentials use the same origin-scoped acknowledgement as LibreTV. */
    fun metadataCredentialsAllowed(url: String, acknowledgedOrigins: Set<String>): Boolean =
        credentialsAllowed(url, acknowledgedOrigins)

    fun sameOrigin(first: String, second: String): Boolean {
        val left = originKey(first) ?: return false
        val right = originKey(second) ?: return false
        return left == right
    }

    private fun effectivePort(uri: URI, scheme: String): Int = when {
        uri.port > 0 -> uri.port
        scheme == "https" -> 443
        else -> 80
    }
}
