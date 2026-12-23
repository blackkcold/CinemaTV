package dev.cinematv.data

import android.content.Context
import dev.cinematv.BuildConfig
import dev.cinematv.data.library.LocalMediaLibrary
import dev.cinematv.data.ratings.Rating
import dev.cinematv.data.ratings.RatingKinds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.time.Instant
import java.util.Locale
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.CookieJar
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Only this layer knows LibreTV's upstream API schema.
 *
 * LibreTV search: POST /api/search { wd, sources, filterAdult }
 * LibreTV detail: GET /api/detail?id=...&source=<json>
 * Metadata catalog: explicitly configured BFF /v1/catalog (never LibreTV Douban proxy)
 * LibreTV live: GET /api/live/playlist?url=...
 *
 * IMPORTANT: supply sources you are authorized to use. The app does not ship any feeds.
 */
class LibreTvRepository(context: Context, val library: LocalMediaLibrary = LocalMediaLibrary(context)) {
    @Volatile var persistenceWarning: String = ""
        private set
    private val prefs = context.getSharedPreferences("cinema_settings", Context.MODE_PRIVATE)
    private val playbackMappingLock = Any()
    @Volatile private var playbackMappingsRaw: String? = null
    private var playbackMappingsCache: List<ConfirmedEpisodeMapping> = emptyList()
    private val connections = LibreTvConnectionSession(
        resolveServer(prefs.getString("server", ""), BuildConfig.LIBRETV_DEFAULT_SERVER)
    )
    private val subscriptionLock = Any()
    private val loadedSubscriptions = runCatching {
        SourceSubscriptionContract.decodeRecords(prefs.getString("source_subscriptions_v1", null))
    }
    @Volatile private var importedSubscriptions = loadedSubscriptions.getOrDefault(emptyList())
    val subscriptionStorageError: String get() = if (loadedSubscriptions.isFailure)
        "订阅资料无法读取，原始数据已保留；修复存储前不能覆盖导入。" else ""
    private val jsonClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(75, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .build()
    /** No cookies, auth headers, redirects, cache or automatic retries for the media-byte probe. */
    private val mediaProbeClient = OkHttpClient.Builder()
        .connectTimeout(2500, TimeUnit.MILLISECONDS)
        .readTimeout(2500, TimeUnit.MILLISECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .cache(null)
        .build()
    private val mediaProbeCache = MediaEndpointProbeCache()
    val server: String get() = connections.context().server

    private fun acknowledgedInsecureOrigins(): Set<String> {
        val stored = prefs.getStringSet(INSECURE_CREDENTIAL_ORIGINS, emptySet())?.toSet().orEmpty()
        val legacy = prefs.getString(LEGACY_INSECURE_CREDENTIAL_ORIGIN, null)
        return if (legacy.isNullOrBlank()) stored else stored + legacy
    }

    /** True when the current LibreTV endpoint may receive passwords or session cookies. */
    fun credentialsAllowed(serverUrl: String = server): Boolean =
        CredentialTransportPolicy.credentialsAllowed(serverUrl, acknowledgedInsecureOrigins())

    /** True when the optional BFF endpoint may receive its bearer token. */
    fun metadataCredentialsAllowed(serverUrl: String = metadataServer): Boolean =
        serverUrl.isBlank() || CredentialTransportPolicy.metadataCredentialsAllowed(serverUrl, acknowledgedInsecureOrigins())

    /** Record explicit user consent for one plain-HTTP origin carrying credentials. */
    fun acknowledgeInsecureCredentials(serverUrl: String = server) {
        val origin = CredentialTransportPolicy.originKey(serverUrl) ?: return
        val next = acknowledgedInsecureOrigins() + origin
        prefs.edit().putStringSet(INSECURE_CREDENTIAL_ORIGINS, next)
            .remove(LEGACY_INSECURE_CREDENTIAL_ORIGIN).apply()
    }

    fun connectionContext(): LibreTvConnection = connections.context()
    fun isCurrentConnection(context: LibreTvConnection): Boolean = connections.isCurrent(context)
    fun beginAuthentication(): LibreTvConnection {
        mediaProbeCache.clear()
        return connections.replace(server, clearSession = true)
    }
    fun isCurrentStatus(status: ServerStatus, context: LibreTvConnection): Boolean =
        status.connection == context && status.sessionRevision?.let { connections.isCurrent(context, it) } == true
    fun isCurrentConnectionError(error: Throwable, context: LibreTvConnection): Boolean {
        if (!isCurrentConnection(context)) return false
        if (error !is LibreTvHttpException || error.connection == null || error.sessionRevision == null) return true
        return error.connection == context && connections.isCurrent(context, error.sessionRevision)
    }

    val opticalGlassEnabled get() = prefs.getBoolean("optical_glass", false)
    val reducedMotion get() = prefs.getBoolean("reduced_motion", false)
    val tvFocusTabSwitch get() = prefs.getBoolean("tv_focus_tab_switch_v1", false)
    val glassQuality get() = prefs.getString("glass_quality", if (opticalGlassEnabled) "ENHANCED" else "AUTO") ?: "AUTO"
    val tvPerformancePreference get() = prefs.getString("tv_performance_preference", "SYSTEM") ?: "SYSTEM"
    /** Persisted visual language. Only the preference is stored; the resolved theme is not. */
    val visualTheme get() = prefs.getString("visual_theme", "AUTO") ?: "AUTO"
    /** Empty means automatic order; otherwise douban or tmdb. Display-only, never written back. */
    val primaryRatingSource get() = prefs.getString("primary_rating_source", "") ?: ""
    /** Safe source-switch preference. Unknown persisted values fall back in the ViewModel. */
    val smartPlaybackPreference get() = prefs.getString("smart_playback_preference_v1", "AUTO") ?: "AUTO"
    val playbackPreflightEnabled get() = prefs.getBoolean("playback_preflight_enabled_v1", true)

    fun setReducedMotion(enabled: Boolean) { prefs.edit().putBoolean("reduced_motion", enabled).apply() }
    fun setTvFocusTabSwitch(enabled: Boolean) { prefs.edit().putBoolean("tv_focus_tab_switch_v1", enabled).apply() }
    fun setGlassQuality(quality: String) { prefs.edit().putString("glass_quality", quality).apply() }
    fun setTvPerformancePreference(value: String) { prefs.edit().putString("tv_performance_preference", value).apply() }
    fun setVisualTheme(theme: String) { prefs.edit().putString("visual_theme", theme).apply() }
    fun setPrimaryRatingSource(source: String) { prefs.edit().putString("primary_rating_source", source).apply() }
    fun setSmartPlaybackPreference(value: String) {
        require(value in setOf("AUTO", "ASK", "MANUAL"))
        prefs.edit().putString("smart_playback_preference_v1", value).apply()
    }
    fun setPlaybackPreflightEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("playback_preflight_enabled_v1", enabled).apply()
    }

    private fun playbackMappings(): List<ConfirmedEpisodeMapping> = synchronized(playbackMappingLock) {
        val raw = prefs.getString("confirmed_playback_mappings_v1", null)
        if (raw != playbackMappingsRaw) {
            playbackMappingsCache = PlaybackEpisodeMappingStore.decode(raw).orEmpty()
            playbackMappingsRaw = raw
        }
        playbackMappingsCache
    }

    fun confirmedPlaybackEpisodeMapping(
        current: MediaItem, currentEpisode: Int, candidate: MediaItem, candidateEpisode: Int
    ): ConfirmedEpisodeMapping? {
        val currentKey = PlaybackIdentityPolicy.persistentEpisodeKey(current, currentEpisode) ?: return null
        val candidateKey = PlaybackIdentityPolicy.persistentEpisodeKey(candidate, candidateEpisode) ?: return null
        return confirmedPlaybackEpisodeMapping(currentKey, candidateKey)
    }

    internal fun confirmedPlaybackEpisodeMapping(currentKey: String?, candidateKey: String?): ConfirmedEpisodeMapping? {
        if (currentKey.isNullOrBlank() || candidateKey.isNullOrBlank()) return null
        return PlaybackEpisodeMappingStore.find(playbackMappings(), currentKey, candidateKey)
    }

    /** Persist an explicit source/episode pair; callers must invoke this only after user confirmation. */
    fun confirmPlaybackEpisodeMapping(
        current: MediaItem,
        currentEpisode: Int,
        candidate: MediaItem,
        candidateEpisode: Int,
        sameTimelineConfirmed: Boolean
    ): Boolean {
        if (current.source == null || candidate.source == null || current.source.url == candidate.source.url ||
            PlaybackIdentityPolicy.workEvidence(current, candidate) == WorkIdentityEvidence.CONFLICT) return false
        val currentKey = PlaybackIdentityPolicy.persistentEpisodeKey(current, currentEpisode) ?: return false
        val candidateKey = PlaybackIdentityPolicy.persistentEpisodeKey(candidate, candidateEpisode) ?: return false
        val mapping = ConfirmedEpisodeMapping(currentKey, candidateKey, sameTimelineConfirmed, System.currentTimeMillis())
        return synchronized(playbackMappingLock) {
            val raw = prefs.getString("confirmed_playback_mappings_v1", null)
            val encoded = PlaybackEpisodeMappingStore.upsert(raw, mapping) ?: return@synchronized false
            prefs.edit().putString("confirmed_playback_mappings_v1", encoded).apply()
            playbackMappingsRaw = encoded
            playbackMappingsCache = PlaybackEpisodeMappingStore.decode(encoded).orEmpty()
            true
        }
    }

    fun setOpticalGlass(enabled: Boolean) {
        prefs.edit().putBoolean("optical_glass", enabled).apply()
    }

    val isConnected get() = server.isNotBlank()
    private data class MetadataArt(val backdrop: String, val poster: String, val overview: String, val expiresAt: Long)
    private val metadataCache = ConcurrentHashMap<String, MetadataArt>()
    private val metadataMutex = Mutex()
    var metadataServer: String
        get() = prefs.getString("metadata_server", "") ?: ""
        private set(value) { prefs.edit().putString("metadata_server", value).apply() }
    @Volatile private var metadataAccessToken: String = ""
    val hasMetadataCatalog: Boolean get() = metadataServer.isNotBlank() && metadataAccessToken.isNotBlank() &&
        metadataCredentialsAllowed(metadataServer)

    private fun strings(value: Any?): List<String> = when (value) {
        is JSONArray -> (0 until value.length()).mapNotNull { value.optString(it).trim().takeIf(String::isNotBlank) }
        is String -> value.split(Regex("[,，/、;；]")).map(String::trim).filter(String::isNotBlank)
        else -> emptyList()
    }.distinct().take(50)

    private fun acquisition(value: JSONObject?): CatalogAcquisition? = value?.let { data ->
        fun text(name: String) = data.optString(name).trim().takeUnless { it.isBlank() || it == "null" }
        fun timestamp(name: String) = text(name)?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
        CatalogAcquisition(
            source = text("source")?.takeIf { it in setOf("network", "cache", "stale-cache") },
            fetchedAt = timestamp("fetchedAt"), stale = data.optBoolean("stale", false),
            complete = data.optBoolean("complete", false),
            expectedTotal = 250, // This acquisition contract is specifically Douban Top 250.
            availableTotal = data.optInt("availableTotal", 0).coerceIn(0, 250),
            warnings = strings(data.opt("warnings")), blocked = data.optBoolean("blocked", false),
            retryAt = timestamp("retryAt"), snapshotId = text("snapshotId"),
            refreshing = data.optBoolean("refreshing", false),
            state = when (text("state")) {
                "fresh" -> CatalogAcquisitionState.FRESH
                "refreshing" -> CatalogAcquisitionState.REFRESHING
                "partial" -> CatalogAcquisitionState.PARTIAL
                "rate_limited" -> CatalogAcquisitionState.RATE_LIMITED
                "access_blocked" -> CatalogAcquisitionState.ACCESS_BLOCKED
                "disabled" -> CatalogAcquisitionState.DISABLED
                else -> CatalogAcquisitionState.UNAVAILABLE
            }
        )
    }

    /** Only the configured BFF receives the explicit query. Viewing history stays on device. */
    suspend fun catalog(query: String = "", isTv: Boolean = false, offset: Int = 0, topOnly: Boolean = false): MetadataCatalog = withContext(Dispatchers.IO) {
        if (!hasMetadataCatalog) return@withContext MetadataCatalog()
        val conn = (URL(metadataServer + "/v1/catalog?type=${if (isTv) "tv" else "movie"}&limit=50&query=${encode(query.take(100))}" +
            (if (offset > 0) "&offset=$offset" else "") + (if (topOnly) "&chart=douban-top250" else ""))
            .openConnection() as HttpURLConnection).apply {
            connectTimeout = 4500
            readTimeout = 9000
            instanceFollowRedirects = false
            setRequestProperty("Authorization", "Bearer $metadataAccessToken")
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (conn.responseCode != 200) return@withContext MetadataCatalog()
            val body = conn.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(output.size() + count <= 1_048_576) { "元数据目录响应过大" }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            val root = JSONObject(String(body, Charsets.UTF_8))
            val acquisition = acquisition(root.optJSONObject("acquisition"))
            val provider = root.optString("provider").takeUnless { it == "null" }.orEmpty()
            val attribution = root.optString("attribution").takeUnless { it == "null" }.orEmpty()
            val license = root.optJSONObject("license")
            val expiry = runCatching { Instant.parse(license?.optString("expiresAt")).toEpochMilli() }.getOrDefault(0L)
            val licensed = license != null && expiry > System.currentTimeMillis()
            if (license != null && !licensed) return@withContext MetadataCatalog(provider = provider,
                attribution = attribution, acquisition = acquisition, licenseExpiresAt = expiry, licenseRejected = true)
            val items = parseArray(root.optJSONArray("items")) { item ->
                val title = item.optString("title").trim()
                // A catalog entry's media type must be explicit. Missing or illegal values
                // stay unknown instead of defaulting to "movie"; unknown entries are kept
                // searchable but never enter a HOME shelf.
                val type = item.optString("type").trim().lowercase(Locale.ROOT)
                val mediaTypeKnown = type == "movie" || type == "tv"
                val provider = item.optString("provider").ifBlank { root.optString("provider") }
                val ratingSource = item.optString("ratingSource").takeUnless { it == "null" }.orEmpty()
                val validRating = item.optDouble("ratingScale", 0.0) == 10.0 &&
                    item.optDouble("rating", -1.0) in 0.0..10.0 &&
                    (RatingPolicy.normalizeProvider(ratingSource) != "douban" || licensed)
                val structuredRatings = item.optJSONArray("ratings")?.let { array ->
                    (0 until array.length()).mapNotNull { index ->
                        val rating = array.optJSONObject(index) ?: return@mapNotNull null
                        val source = rating.optString("source").trim()
                        val kind = rating.optString("kind").trim()
                        val score = rating.optDouble("score", Double.NaN)
                        val scale = rating.optInt("scale", 0)
                        if (source.isBlank() || kind.isBlank() || !score.isFinite() || scale !in 1..100) {
                            null
                        } else {
                            Rating(
                                source = source, kind = kind, score = score, scale = scale,
                                votes = if (rating.isNull("votes")) null
                                    else rating.optInt("votes").takeIf { it >= 0 },
                                attribution = rating.optString("attribution"),
                                url = rating.optString("url"),
                                licenseExpiresAt = if (licensed) expiry else 0L,
                            )
                        }
                    }.take(8)
                }.orEmpty()
                if (title.isBlank()) null else MediaItem(
                    id = "catalog:$provider:${item.optString("id")}", title = title,
                    poster = MediaUrlPolicy.artworkUrl(item.optString("poster")),
                    backdrop = MediaUrlPolicy.artworkUrl(item.optString("backdrop")),
                    year = item.optString("year"), description = plainProviderText(item.optString("overview")),
                    category = item.optString("category"), isTv = type == "tv",
                    mediaTypeKnown = mediaTypeKnown,
                    rating = if (validRating) item.optString("rating") else "",
                    ratingSource = if (validRating) ratingSource else "",
                    aliases = strings(item.opt("aliases")), actors = strings(item.opt("actors")),
                    doubanTopRank = item.optInt("topRank", 0).takeIf {
                        licensed && RatingPolicy.normalizeProvider(item.optString("topSource")) == "douban" &&
                            RatingPolicy.normalizeProvider(ratingSource) == "douban" && it in 1..250
                    },
                    ratingLicenseExpiresAt = if (licensed) expiry else 0L,
                    catalogProvider = provider,
                    catalogAttribution = root.optString("attribution").takeUnless { it == "null" }.orEmpty(),
                    catalogLicenseExpiresAt = if (licensed) expiry else 0L,
                    metadataIds = if (provider.isNotBlank() && item.optString("providerId").isNotBlank())
                        mapOf(provider.lowercase() to item.optString("providerId")) else emptyMap(),
                    ratings = structuredRatings.ifEmpty {
                        if (validRating) listOf(
                            Rating(
                                source = RatingPolicy.normalizeProvider(ratingSource),
                                kind = RatingKinds.COMMUNITY,
                                score = item.optDouble("rating"),
                                scale = 10,
                                licenseExpiresAt = if (licensed) expiry else 0L,
                            ),
                        ) else emptyList()
                    }
                )
            }
            MetadataCatalog(items, provider, attribution, root.optString("status") == "available",
                if (root.isNull("nextOffset")) null else root.optInt("nextOffset", -1).takeIf { it > offset && it <= 4950 },
                acquisition = acquisition, licenseExpiresAt = if (licensed) expiry else 0L)
        } finally { conn.disconnect() }
    }

    /**
     * Optional operator-owned BFF. Access token remains in memory and must be
     * re-entered after process death rather than being persisted in plain text.
     */
    fun configureMetadata(address: String, token: String) {
        val cleaned = address.trim().trimEnd('/')
        require(cleaned.isBlank() || metadataCredentialsAllowed(cleaned)) {
            "BFF 地址必须使用 HTTPS，或先确认允许对此 HTTP 地址发送访问令牌"
        }
        metadataServer = cleaned
        metadataAccessToken = token.trim()
        metadataCache.clear()
    }

    suspend fun enrichMetadata(item: MediaItem): MediaItem = withContext(Dispatchers.IO) {
        val urlBase = metadataServer
        val token = metadataAccessToken
        if (urlBase.isBlank() || token.isBlank() || item.backdrop.isNotBlank() ||
            !metadataCredentialsAllowed(urlBase)) {
            return@withContext item
        }
        val cacheKey = listOf(item.title, item.year, if (item.isTv) "tv" else "movie").joinToString("|")
        val art = metadataMutex.withLock {
          metadataCache[cacheKey]?.takeIf { it.expiresAt > System.currentTimeMillis() } ?: run {
            val query = "/v1/metadata?title=${encode(item.title)}&year=${encode(item.year)}&type=${if (item.isTv) "tv" else "movie"}"
            val conn = (URL(urlBase + query).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4500
                readTimeout = 7500
                instanceFollowRedirects = false
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Accept", "application/json")
            }
            try {
                if (conn.responseCode != 200) return@withContext item
                val body = conn.inputStream.use { readBoundedBytes(it, 1_048_576) }
                val root = try { JSONObject(String(body, Charsets.UTF_8)) } catch (_: org.json.JSONException) {
                    throw LibreTvProtocolException("BFF 响应不是有效 JSON")
                }
                val data = root.optJSONObject("item")
                MetadataArt(MediaUrlPolicy.artworkUrl(data?.optString("backdrop").orEmpty()),
                    MediaUrlPolicy.artworkUrl(data?.optString("poster").orEmpty()),
                    data?.optString("overview").orEmpty(), System.currentTimeMillis() + if (data == null) 300000L else 3600000L)
                    .also {
                        if (metadataCache.size >= 96) metadataCache.keys.firstOrNull()?.let(metadataCache::remove)
                        metadataCache[cacheKey] = it
                    }
            } finally { conn.disconnect() }
          }
        }
        item.copy(
            backdrop = art.backdrop.ifBlank { MediaUrlPolicy.artworkUrl(item.backdrop) },
            poster = MediaUrlPolicy.artworkUrl(item.poster).ifBlank { art.poster },
            description = (item.description.ifBlank { art.overview }).let(::plainProviderText)
        )
    }

    @Volatile var defaultSources: List<TvSource> = emptyList()
        private set
    @Volatile var defaultLiveSources: List<LiveSource> = emptyList()
        private set
    @Volatile var defaultSubscriptions: List<SourceSubscription> = emptyList()
        private set

    fun configureServer(address: String) {
        val cleaned = address.trim().trimEnd('/')
        require(SourceResolutionPolicy.usableUrl(cleaned)) { "服务器地址必须是有效的 HTTP(S) 地址，且不能包含账户信息" }
        val previousOrigin = CredentialTransportPolicy.originKey(server)
        val nextOrigin = CredentialTransportPolicy.originKey(cleaned)
        connections.replace(cleaned) {
            prefs.edit().putString("server", cleaned).apply()
            if (previousOrigin != null && previousOrigin != nextOrigin) {
                val remaining = acknowledgedInsecureOrigins() - previousOrigin
                prefs.edit().putStringSet(INSECURE_CREDENTIAL_ORIGINS, remaining)
                    .remove(LEGACY_INSECURE_CREDENTIAL_ORIGIN).apply()
            }
            defaultSources = emptyList()
            defaultLiveSources = emptyList()
            defaultSubscriptions = emptyList()
            mediaProbeCache.clear()
        }
    }

    private fun encode(raw: String) = URLEncoder.encode(raw, "UTF-8")

    private data class JsonResponse(val body: JSONObject, val session: LibreTvRequestSession)

    private suspend fun request(path: String, method: String = "GET", body: JSONObject? = null,
        connection: LibreTvConnection = connectionContext()): JsonResponse {
        connections.check(connection)
        if (connection.server.isBlank()) throw IOException("请先配置 LibreTV 服务器")
        val requestSession = connections.snapshot(connection)
        val request = Request.Builder().url(connection.server + path)
            .header("Accept", "application/json")
            .method(method, body?.toString()?.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .apply {
                if (credentialsAllowed(connection.server)) requestSession.cookie?.let { header("Cookie", it) }
            }
            .build()
        return withCancellableCall(jsonClient.newCall(request)) { response ->
            val status = response.code
            currentCoroutineContext().ensureActive()
            val responseSession = connections.receive(requestSession, status,
                    if (credentialsAllowed(connection.server)) response.header("Set-Cookie") else null)
            val text = response.body?.byteStream()
                ?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                    val output = StringBuilder()
                    val buffer = CharArray(8192)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = reader.read(buffer)
                        if (count < 0) break
                        if (output.length + count > 4_194_304) throw LibreTvProtocolException("LibreTV 响应过大")
                        output.append(buffer, 0, count)
                    }
                    output.toString()
                }.orEmpty()
            if (status !in 200..299) {
                connections.check(responseSession)
                val message = runCatching { JSONObject(text).optString("error") }.getOrDefault("")
                throw LibreTvHttpException(status, message, connection, responseSession.revision)
            }
            val parsedBody = try {
                JSONObject(text)
            } catch (_: org.json.JSONException) {
                throw LibreTvProtocolException("LibreTV 响应不是有效 JSON")
            }
            connections.check(responseSession)
            JsonResponse(parsedBody, responseSession)
        }
    }

    private fun sourceFrom(j: JSONObject): TvSource? {
        val url = j.optString("url").trim()
        if (!SourceResolutionPolicy.usableUrl(url)) return null
        return TvSource(j.optString("key", url), j.optString("name", "未命名"), url,
            j.optString("detail").trim().takeIf(SourceResolutionPolicy::usableUrl).orEmpty())
    }

    private fun liveSourceFrom(j: JSONObject): LiveSource? {
        val url = j.optString("url").trim()
        if (!SourceResolutionPolicy.usableUrl(url)) return null
        return LiveSource(j.optString("key", url), j.optString("name", "直播订阅"), url,
            j.optString("epg").trim().takeIf(SourceResolutionPolicy::usableUrl).orEmpty())
    }

    private fun <T> parseArray(array: JSONArray?, parse: (JSONObject) -> T?): List<T> = buildList {
        if (array == null) return@buildList
        for (i in 0 until array.length()) array.optJSONObject(i)?.let(parse)?.let { add(it) }
    }

    private fun storedSources(): List<TvSource> {
        val arr = JSONArray(prefs.getString("sources", "[]") ?: "[]")
        return parseArray(arr, ::sourceFrom)
    }

    private fun storedLiveSources(): List<LiveSource> {
        val arr = JSONArray(prefs.getString("live_sources", "[]") ?: "[]")
        return parseArray(arr, ::liveSourceFrom)
    }

    private fun disabledSourceUrls(): Set<String> =
        prefs.getStringSet("disabled_sources", emptySet()) ?: emptySet()

    fun sources(): List<TvSource> = synchronized(subscriptionLock) {
        (storedSources() + importedSubscriptions.flatMap { it.snapshot.sources } + defaultSources)
            .distinctBy { it.url }.map { it.copy(enabled = it.url !in disabledSourceUrls()) }
    }

    fun setSourceEnabled(url: String, enabled: Boolean) = synchronized(subscriptionLock) {
        val updated = disabledSourceUrls().toMutableSet()
        if (enabled) updated.remove(url) else updated.add(url)
        prefs.edit().putStringSet("disabled_sources", updated).apply()
        mediaProbeCache.clear()
    }

    suspend fun probeSource(source: TvSource): SourceProbe = withContext(Dispatchers.IO) {
        val address = source.url + if (source.url.contains("?")) "&ac=list" else "?ac=list"
        val started = System.nanoTime()
        val conn = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 7000
            requestMethod = "GET"
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
        }
        try {
            val status = conn.responseCode
            val ms = (System.nanoTime() - started) / 1_000_000L
            val isJson = conn.contentType.orEmpty().contains("json", ignoreCase = true)
            SourceProbe(status in 200..299 && isJson, ms,
                if (status in 200..299 && isJson) "正常"
                else "HTTP $status / 非 JSON 接口")
        } finally { conn.disconnect() }
    }

    /**
     * Read a small unauthenticated byte range from a user-selected episode URL. This is a
     * reachability hint only, never a decoder/playability claim. Redirects are not followed and
     * no LibreTV cookies or credentials are forwarded to the media host.
     */
    suspend fun probeMediaEndpoint(url: String): MediaEndpointProbe = withContext(Dispatchers.IO) {
        if (!SourceResolutionPolicy.usableUrl(url)) {
            return@withContext MediaEndpointProbe(MediaEndpointDisposition.UNKNOWN, "媒体地址格式不受支持")
        }
        mediaProbeCache.get(url)?.let { return@withContext it }
        val first = fetchMediaProbe(url)
        val result = if (first.result.disposition != MediaEndpointDisposition.HLS_PLAYLIST_AVAILABLE) {
            first.result
        } else {
            val childUrl = MediaEndpointProbePolicy.firstHlsEntry(url, first.body)
                ?.takeIf { MediaEndpointProbePolicy.sameOrigin(url, it) }
            if (childUrl == null) {
                MediaEndpointProbe(MediaEndpointDisposition.UNKNOWN, "清单条目无法安全确认")
            } else {
                val child = fetchMediaProbe(childUrl)
                when (child.result.disposition) {
                    MediaEndpointDisposition.MEDIA_BYTES_AVAILABLE -> first.result
                    MediaEndpointDisposition.HLS_PLAYLIST_AVAILABLE -> {
                        val segmentUrl = MediaEndpointProbePolicy.firstHlsEntry(childUrl, child.body)
                            ?.takeIf { MediaEndpointProbePolicy.sameOrigin(url, it) }
                        if (segmentUrl == null) {
                            MediaEndpointProbe(MediaEndpointDisposition.UNKNOWN, "清单媒体条目无法确认")
                        } else {
                            val segment = fetchMediaProbe(segmentUrl)
                            if (segment.result.disposition == MediaEndpointDisposition.MEDIA_BYTES_AVAILABLE) first.result
                            else segment.result.takeIf { it.disposition == MediaEndpointDisposition.AUTH_RESTRICTED }
                                ?: MediaEndpointProbe(MediaEndpointDisposition.UNKNOWN, "清单中的媒体条目无法读取")
                        }
                    }
                    MediaEndpointDisposition.AUTH_RESTRICTED -> child.result
                    else -> MediaEndpointProbe(MediaEndpointDisposition.UNKNOWN, "清单中的媒体条目无法读取")
                }
            }
        }
        mediaProbeCache.record(url, result)
        result
    }

    /** Recent successful byte checks may order already discovered candidates; this is not a playability claim. */
    internal fun cachedMediaProbeAt(url: String): Long? = mediaProbeCache.successfulAt(url)

    internal fun clearMediaProbeCache() = mediaProbeCache.clear()

    internal fun invalidateMediaProbe(url: String) = mediaProbeCache.invalidate(url)

    private data class MediaProbePayload(val result: MediaEndpointProbe, val body: ByteArray)

    private suspend fun fetchMediaProbe(url: String): MediaProbePayload {
        if (!SourceResolutionPolicy.usableUrl(url)) return MediaProbePayload(
            MediaEndpointProbe(MediaEndpointDisposition.UNKNOWN, "媒体地址格式不受支持"), ByteArray(0))
        val request = Request.Builder().url(url)
            .header("Range", "bytes=0-${MediaEndpointProbePolicy.MAX_RANGE_BYTES - 1}")
            .header("Accept", "video/*, application/vnd.apple.mpegurl, application/x-mpegURL, */*")
            .get().build()
        val call = mediaProbeClient.newCall(request)
        return withCancellableCall(call) { response ->
            currentCoroutineContext().ensureActive()
            if (response.code !in 200..299) {
                return@withCancellableCall MediaProbePayload(MediaEndpointProbePolicy.classify(
                    response.code, response.header("Content-Type").orEmpty(), url, ByteArray(0)), ByteArray(0))
            }
            val contentType = response.header("Content-Type").orEmpty()
            val hlsHint = MediaEndpointProbePolicy.looksLikeHlsPath(url) ||
                contentType.contains("mpegurl", ignoreCase = true)
            val limit = if (hlsHint) MediaEndpointProbePolicy.MAX_PLAYLIST_BYTES
                else MediaEndpointProbePolicy.MAX_RANGE_BYTES
            val bytes = response.body?.byteStream()?.use { input ->
                val output = ByteArrayOutputStream(minOf(limit, 8192))
                val buffer = ByteArray(8192)
                while (output.size() < limit) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer, 0, minOf(buffer.size, limit - output.size()))
                    if (count < 0) break
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            } ?: ByteArray(0)
            MediaProbePayload(MediaEndpointProbePolicy.classify(response.code, contentType, url, bytes), bytes)
        }
    }
    fun liveSources(): List<LiveSource> = synchronized(subscriptionLock) {
        (storedLiveSources() + importedSubscriptions.flatMap { it.snapshot.liveSources } + defaultLiveSources).distinctBy { it.url }
    }

    fun isManualSource(url: String, live: Boolean = false): Boolean = synchronized(subscriptionLock) {
        if (live) storedLiveSources().any { it.url == url } else storedSources().any { it.url == url }
    }

    fun hasSourceFallback(url: String, live: Boolean = false): Boolean = synchronized(subscriptionLock) {
        if (live) defaultLiveSources.any { it.url == url } || importedSubscriptions.any { record -> record.snapshot.liveSources.any { it.url == url } }
        else defaultSources.any { it.url == url } || importedSubscriptions.any { record -> record.snapshot.sources.any { it.url == url } }
    }

    fun sourceSubscriptions(): List<SourceSubscriptionRecord> = importedSubscriptions

    suspend fun previewSourceSubscription(subscription: SourceSubscription,
        connection: LibreTvConnection = connectionContext()): SourceSubscriptionPreview = withContext(Dispatchers.IO) {
        check(subscriptionStorageError.isBlank()) { subscriptionStorageError }
        val normalized = SourceSubscriptionContract.normalize(subscription)
        val previous = importedSubscriptions.firstOrNull { it.subscription.url == normalized.url }
        require(previous != null || importedSubscriptions.size < SourceSubscriptionContract.MAX_SUBSCRIPTIONS) { "最多保存 20 个片源列表订阅" }
        val response = request("/api/source-list?url=${encode(normalized.url)}", connection = connection)
        val snapshot = SourceSubscriptionContract.decode(response.body)
        connections.check(response.session)
        SourceSubscriptionPreview(normalized.copy(name = normalized.name.ifBlank { snapshot.name }), snapshot,
            connection, response.session.revision, previous?.revision, System.currentTimeMillis(),
            SourceSubscriptionDiff.between(previous?.snapshot, snapshot))
    }

    /** Commit only the exact reviewed diff. Disabled URL preferences, manual sources and the library are independent. */
    suspend fun importSourceSubscription(preview: SourceSubscriptionPreview): SourceSubscriptionRecord = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        connections.withCurrent(preview.connection) {
            check(connections.isCurrent(preview.connection, preview.sessionRevision)) { "会话已变化，请重新预览订阅" }
            synchronized(subscriptionLock) {
                check(subscriptionStorageError.isBlank()) { subscriptionStorageError }
                val previous = importedSubscriptions.firstOrNull { it.subscription.url == preview.subscription.url }
                check(previous?.revision == preview.previousRevision) { "订阅已更新，请重新预览后确认" }
                require(previous != null || importedSubscriptions.size < SourceSubscriptionContract.MAX_SUBSCRIPTIONS) { "最多保存 20 个片源列表订阅" }
                val record = SourceSubscriptionRecord(preview.subscription, preview.snapshot, preview.fetchedAt,
                    java.util.UUID.randomUUID().toString())
                // Refresh is an in-place replacement: subscription order determines overlap precedence.
                val next = if (previous == null) importedSubscriptions + record else importedSubscriptions.map {
                    if (it.subscription.url == record.subscription.url) record else it
                }
                check(prefs.edit().putString("source_subscriptions_v1", SourceSubscriptionContract.encodeRecords(next)).commit()) {
                    "订阅保存失败，原有片源未改变"
                }
                importedSubscriptions = next
                mediaProbeCache.clear()
                record
            }
        }
    }

    /** Stop future subscription refreshes while retaining every imported source as a manual source. */
    suspend fun stopSourceSubscription(url: String) = withContext(Dispatchers.IO) {
        synchronized(subscriptionLock) {
            check(subscriptionStorageError.isBlank()) { subscriptionStorageError }
            val record = importedSubscriptions.firstOrNull { it.subscription.url == url } ?: return@synchronized
            val next = importedSubscriptions.filterNot { it.subscription.url == url }
            val vodOwners = importedSubscriptions.flatMap { owner -> owner.snapshot.sources.map { it.url to owner.subscription.url } }
                .distinctBy { it.first }.toMap()
            val liveOwners = importedSubscriptions.flatMap { owner -> owner.snapshot.liveSources.map { it.url to owner.subscription.url } }
                .distinctBy { it.first }.toMap()
            // A shadowed source from this record must never become a new manual override of an active subscription.
            val vod = (storedSources() + record.snapshot.sources.filter { vodOwners[it.url] == url }.map {
                it.copy(key = SourceSubscriptionContract.id("custom", it.url))
            }).distinctBy { it.url }
            val live = (storedLiveSources() + record.snapshot.liveSources.filter { liveOwners[it.url] == url }.map {
                it.copy(key = SourceSubscriptionContract.id("custom_live", it.url))
            }).distinctBy { it.url }
            check(prefs.edit().putString("source_subscriptions_v1", SourceSubscriptionContract.encodeRecords(next))
                .putString("sources", JSONArray(vod.map(::sourceJson)).toString())
                .putString("live_sources", JSONArray(live.map {
                    JSONObject().put("key", it.key).put("name", it.name).put("url", it.url).put("epg", it.epg)
                }).toString()).commit()) { "停止订阅未能保存，原有资料未改变" }
            importedSubscriptions = next
            mediaProbeCache.clear()
        }
    }

    fun addSource(name: String, url: String) = synchronized(subscriptionLock) {
        val item = TvSource(SourceSubscriptionContract.id("custom", url.trim()), name.trim(), url.trim())
        require(SourceResolutionPolicy.usableUrl(item.url)) { "点播源地址必须为有效的 HTTP(S) URL，且不能包含账户密码" }
        val stored = storedSources().filterNot { it.url == item.url } + item
        prefs.edit().putString("sources", JSONArray(stored.map { sourceJson(it) }).toString()).apply()
        mediaProbeCache.clear()
    }

    fun addLiveSource(name: String, url: String, epg: String = "") = synchronized(subscriptionLock) {
        val item = LiveSource(SourceSubscriptionContract.id("custom_live", url.trim()), name.trim(), url.trim(), epg.trim())
        require(SourceResolutionPolicy.usableUrl(item.url)) { "直播源地址必须为有效的 HTTP(S) URL，且不能包含账户密码" }
        require(item.epg.isBlank() || SourceResolutionPolicy.usableUrl(item.epg)) { "节目单地址必须为有效的 HTTP(S) URL，且不能包含账户密码" }
        val stored = storedLiveSources().filterNot { it.url == item.url } + item
        prefs.edit().putString("live_sources", JSONArray(stored.map {
            JSONObject().put("key", it.key).put("name", it.name).put("url", it.url).put("epg", it.epg)
        }).toString()).apply()
    }

    fun removeSource(url: String, live: Boolean = false) = synchronized(subscriptionLock) {
        if (live) {
            val arr = JSONArray(storedLiveSources().filterNot { it.url == url }.map {
                JSONObject().put("key", it.key).put("name", it.name).put("url", it.url).put("epg", it.epg)
            })
            prefs.edit().putString("live_sources", arr.toString()).apply()
        } else {
            prefs.edit().putString("sources", JSONArray(storedSources().filterNot { it.url == url }.map(::sourceJson)).toString()).apply()
            mediaProbeCache.clear()
        }
    }

    private fun sourceJson(it: TvSource) = JSONObject()
        .put("key", it.key).put("name", it.name).put("url", it.url).put("detail", it.detail)

    suspend fun status(connection: LibreTvConnection = connectionContext()): ServerStatus = withContext(Dispatchers.IO) {
        val response = request("/api/status", connection = connection)
        val root = response.body
        val vod = parseArray(root.optJSONArray("defaultSources"), ::sourceFrom)
        val live = parseArray(root.optJSONArray("defaultLiveSources"), ::liveSourceFrom)
        val subscriptions = SourceSubscriptionContract.advertised(root.optJSONArray("defaultSubscriptions"))
        connections.withCurrent(response.session) {
            if (defaultSources.map { it.url to it.enabled } != vod.map { it.url to it.enabled })
                mediaProbeCache.clear()
            defaultSources = vod
            defaultLiveSources = live
            defaultSubscriptions = subscriptions
            ServerStatus(root.optBoolean("passwordRequired"), root.optBoolean("verified"),
                sources(), liveSources(), root.optString("version"), connection, response.session.revision, subscriptions)
        }
    }

    suspend fun login(password: String, connection: LibreTvConnection = beginAuthentication()): Boolean = withContext(Dispatchers.IO) {
        require(credentialsAllowed(connection.server)) { "该服务器使用未加密的 HTTP；请确认后再发送登录凭据" }
        request("/api/auth", "POST", JSONObject().put("password", password), connection).body.optBoolean("success")
    }

    /**
     * Compatibility preview for callers without paging. Never use LibreTV's Douban
     * proxy: transport availability is not permission to acquire Douban data.
     * Scores and their provenance come only from the configured catalog decoder.
     * Personalization remains in RecommendationEngine and never leaves the device.
     */
    suspend fun recommend(isTv: Boolean = false, count: Int = 24): List<MediaItem> {
        if (count <= 0) return emptyList()
        val items = if (hasMetadataCatalog) {
            try {
                catalog(isTv = isTv).let { if (it.available) it.items else emptyList() }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
        } else emptyList()
        return items.ifEmpty { localItems().filter { it.isTv == isTv } }.take(count)
    }

    private fun mediaType(data: JSONObject): Boolean? = when {
        data.has("isTv") && !data.isNull("isTv") -> data.optBoolean("isTv")
        data.optString("type").lowercase() == "tv" -> true
        data.optString("type").lowercase() == "movie" -> false
        data.optString("typeName").trim() in setOf("电影", "动作片", "喜剧片", "爱情片", "科幻片", "恐怖片", "剧情片", "战争片") -> false
        data.optString("typeName").trim() in setOf("电视剧", "连续剧", "国产剧", "欧美剧", "日韩剧", "港台剧", "香港剧", "台湾剧", "日本剧", "韩国剧", "海外剧") -> true
        else -> null // Animation, documentary and variety may be films or series.
    }

    private fun decodeSearchList(items: JSONArray?, active: List<TvSource>): List<MediaItem> =
        parseArray(items) { j ->
            val name = j.optString("name")
            val source = SourceResponseIdentity.resolve(active, j.optString("sourceKey"), j.optString("sourceUrl"))
                ?: return@parseArray null
            if (name.isBlank() || j.optString("vodId").isBlank() ||
                (!source.url.startsWith("https://") && !source.url.startsWith("http://"))) null else MediaItem(
                id = j.optString("vodId"),
                title = name,
                poster = MediaUrlPolicy.artworkUrl(j.optString("pic")),
                year = j.optString("year"),
                category = j.optString("typeName"),
                isTv = mediaType(j) ?: false,
                mediaTypeKnown = mediaType(j) != null,
                aliases = strings(j.opt("aliases")).ifEmpty { strings(j.opt("vod_sub")) },
                actors = strings(j.opt("actors")).ifEmpty { strings(j.opt("vod_actor")) },
                // Search transport supplies no verified score provenance.
                rating = "", ratingSource = "",
                seasonNumber = j.optInt("season", 0).takeIf { it > 0 },
                source = source
            )
        }

    private fun searchPayload(keyword: String, active: List<TvSource>) = JSONObject()
        .put("wd", keyword.trim())
        .put("filterAdult", true)
        .put("sources", JSONArray(active.map(::sourceJson)))

    private fun outcomes(items: JSONArray?): List<SourceSearchOutcome> = parseArray(items) { j ->
        SourceSearchOutcome(j.optString("sourceKey"), j.optBoolean("ok", false),
            j.optString("error"), j.optBoolean("timedOut", false),
            if (j.has("ms") && !j.isNull("ms")) j.optLong("ms").coerceAtLeast(0L) else null)
    }

    suspend fun searchSnapshot(keyword: String, connection: LibreTvConnection = connectionContext()): SearchSnapshot = withContext(Dispatchers.IO) {
        connections.check(connection)
        val active = sources().filter { it.enabled }.take(50)
        require(active.isNotEmpty()) { "请先在设置中添加点播源" }
        val response = request("/api/search", "POST", searchPayload(keyword, active), connection).body
        if (response.optJSONArray("list") == null) throw LibreTvProtocolException("LibreTV 搜索响应缺少列表")
        SearchSnapshot(decodeSearchList(response.optJSONArray("list"), active),
            outcomes(response.optJSONArray("failures")), complete = true)
    }

    /**
     * Recovery-only lookup. The request itself is limited to at most two enabled sources and
     * excludes the active/already-attempted origins before network I/O; ordinary search is unchanged.
     */
    suspend fun searchSnapshotForPlayback(
        keyword: String,
        excludedSourceUrls: Set<String>,
        connection: LibreTvConnection = connectionContext()
    ): SearchSnapshot = withContext(Dispatchers.IO) {
        connections.check(connection)
        val active = sources().asSequence()
            .filter { it.enabled && it.url !in excludedSourceUrls }
            .distinctBy { it.url }
            .take(MAX_PLAYBACK_SEARCH_SOURCES)
            .toList()
        if (active.isEmpty()) return@withContext SearchSnapshot(complete = true)
        val query = keyword.trim().take(100)
        if (query.isBlank()) return@withContext SearchSnapshot(complete = true)
        val response = request("/api/search", "POST", searchPayload(query, active), connection).body
        if (response.optJSONArray("list") == null) throw LibreTvProtocolException("LibreTV 搜索响应缺少列表")
        connections.check(connection)
        SearchSnapshot(decodeSearchList(response.optJSONArray("list"), active),
            outcomes(response.optJSONArray("failures")), complete = true)
    }

    private companion object {
        const val MAX_PLAYBACK_SEARCH_SOURCES = 2
        const val INSECURE_CREDENTIAL_ORIGINS = "insecure_http_credential_origins"
        const val LEGACY_INSECURE_CREDENTIAL_ORIGIN = "insecure_http_credentials_origin"
    }

    suspend fun search(keyword: String): List<MediaItem> = searchSnapshot(keyword).items

    /**
     * LibreTV sends one NDJSON 'source' event per completed origin, then one
     * 'done' event with authoritative order. Every intermediate emission is
     * usable, cancellation closes the network stream immediately.
     */
    fun searchProgressively(keyword: String): Flow<List<MediaItem>> = searchSnapshots(keyword).map { it.items }

    private fun readBoundedLine(reader: java.io.BufferedReader, budget: Int): String? {
        val line = StringBuilder()
        while (true) {
            val value = reader.read()
            if (value < 0) return line.toString().takeIf { it.isNotEmpty() }
            if (value == '\n'.code) return line.toString()
            if (line.length >= budget) throw LibreTvProtocolException("LibreTV 搜索响应过大")
            line.append(value.toChar())
        }
    }

    fun searchSnapshots(keyword: String, connection: LibreTvConnection = connectionContext()): Flow<SearchSnapshot> = callbackFlow {
        connections.check(connection)
        val requestSession = connections.snapshot(connection)
        val active = sources().filter { it.enabled }.take(50)
        require(active.isNotEmpty()) { "请先在设置中添加点播源" }
        val call = jsonClient.newBuilder().readTimeout(30, TimeUnit.SECONDS).build().newCall(
            Request.Builder().url(connection.server + "/api/search?stream=1")
                .header("Accept", "application/x-ndjson")
                .apply {
                    if (credentialsAllowed(connection.server)) requestSession.cookie?.let { header("Cookie", it) }
                }
                .post(searchPayload(keyword, active).toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
        )
        val network = launch(Dispatchers.IO) {
          try {
            call.execute().use { response ->
                val status = response.code
                ensureActive()
                val responseSession = connections.receive(requestSession, status,
                    if (credentialsAllowed(connection.server)) response.header("Set-Cookie") else null)
                if (status !in 200..299) {
                    val message = response.body?.byteStream()?.bufferedReader()?.use { reader ->
                        val output = StringBuilder()
                        val buffer = CharArray(1024)
                        while (output.length < 8192) {
                            val count = reader.read(buffer, 0, minOf(buffer.size, 8192 - output.length))
                            if (count < 0) break
                            output.append(buffer, 0, count)
                        }
                        output.toString()
                    }
                        ?.let { runCatching { JSONObject(it).optString("error") }.getOrDefault("") }.orEmpty()
                    connections.check(responseSession)
                    throw LibreTvHttpException(status, message, connection, responseSession.revision)
                }
                var accumulated = emptyList<MediaItem>()
                var completed = false
                var observed = emptyList<SourceSearchOutcome>()
                var receivedChars = 0
                requireNotNull(response.body) { "LibreTV 搜索响应为空" }.byteStream().bufferedReader(Charsets.UTF_8).use { reader ->
                    while (true) {
                        ensureActive()
                        connections.check(responseSession)
                        val line = readBoundedLine(reader, 4_194_304 - receivedChars) ?: break
                        receivedChars += line.length + 1
                        if (receivedChars > 4_194_304) throw IOException("LibreTV 搜索响应过大")
                        if (line.isBlank()) continue
                        val event = JSONObject(line)
                        if (event.optJSONArray("list") == null) throw LibreTvProtocolException("LibreTV 搜索事件缺少列表")
                        val batch = decodeSearchList(event.optJSONArray("list"), active)
                        when (event.optString("type")) {
                            "source" -> {
                                accumulated = (accumulated + batch).distinctBy {
                                    (it.source?.key ?: "") + "/" + it.id
                                }
                                val outcome = outcomes(JSONArray().put(event)).single()
                                observed = observed.filterNot { it.sourceKey == outcome.sourceKey } + outcome
                                connections.check(responseSession)
                                send(SearchSnapshot(accumulated, observed))
                            }
                            "done" -> {
                                completed = true
                                val failures = outcomes(event.optJSONArray("failures"))
                                observed = observed.filterNot { old -> failures.any { it.sourceKey == old.sourceKey } } +
                                    failures.map { failure -> failure.copy(ms = observed.firstOrNull { it.sourceKey == failure.sourceKey }?.ms) }
                                connections.check(responseSession)
                                send(SearchSnapshot(batch, observed, complete = true))
                                break
                            }
                            else -> {
                                // Older proxies returned one ordinary JSON search response.
                                if (event.optString("type").isBlank() && event.has("list")) {
                                    completed = true
                                    connections.check(responseSession)
                                    send(SearchSnapshot(batch, outcomes(event.optJSONArray("failures")), complete = true))
                                    break
                                } else throw IOException("LibreTV 搜索事件类型无效")
                            }
                        }
                    }
                }
                if (!completed) throw IOException("LibreTV 搜索流未完成（缺少 done）")
                close()
            }
          } catch (cancelled: kotlinx.coroutines.CancellationException) {
            close(cancelled)
            throw cancelled
          } catch (error: Exception) { close(error) }
          finally { call.cancel() }
        }
        awaitClose { call.cancel(); network.cancel() }
    }.flowOn(Dispatchers.IO)

    /**
     * Fetch the selected listing's detail without caching it, applying history, or changing any
     * library state. Call only after the user has entered DETAIL and selected an episode/source.
     */
    suspend fun detailReadOnly(requested: MediaItem,
        onProgress: (ResolutionProgress) -> Unit = {}): MediaItem {
        val connection = connectionContext()
        return withContext(Dispatchers.IO) {
            resolveDetailReadOnly(requested, connection, onProgress).also { connections.check(connection) }
        }
    }

    suspend fun detail(requested: MediaItem, onProgress: (ResolutionProgress) -> Unit = {}): MediaItem {
      val connection = connectionContext()
      return withContext(Dispatchers.IO) {
        val detailed = resolveDetailReadOnly(requested, connection, onProgress)
        try {
            currentCoroutineContext().ensureActive()
            connections.check(connection)
            library.cacheItem(detailed)
            connections.withCurrent(connection) { persistenceWarning = "" }
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (error: Exception) { connections.withCurrent(connection) { persistenceWarning = "本地片库暂不可写；播放仍可用，旧记录已保留。" } }
        connections.check(connection)
        library.snapshot.applyProgress(detailed)
      }
    }

    private suspend fun resolveDetailReadOnly(
        requested: MediaItem,
        connection: LibreTvConnection,
        onProgress: (ResolutionProgress) -> Unit
    ): MediaItem {
        connections.check(connection)
        val item = requireNotNull(requested.usableMetadata()) { "目录授权已过期，请刷新后重试；本地记录仍保留。" }
        val detailed = if (item.source == null) {
            CatalogSourceResolver({ query -> searchSnapshot(query, connection) }) { entry ->
                fetchDetail(entry, item, connection)
            }.resolve(item) { progress -> connections.check(connection); onProgress(progress) }
        } else fetchDetail(item, item, connection).also {
            if (!SourceResolutionPolicy.matches(item, it)) throw SourceResolutionException("播放详情与所选作品不匹配")
            if (!it.episodes.all(SourceResolutionPolicy::usableUrl)) throw SourceResolutionException("未找到可用的 HTTP(S) 播放地址")
        }
        currentCoroutineContext().ensureActive()
        connections.check(connection)
        return detailed
    }

    private suspend fun fetchDetail(entry: MediaItem, item: MediaItem, connection: LibreTvConnection): MediaItem {
        val src = requireNotNull(entry.source)
        val path = "/api/detail?id=${encode(entry.id)}&source=${encode(sourceJson(src).toString())}"
        val j = request(path, connection = connection).body
        val info = j.optJSONObject("videoInfo") ?: JSONObject()
        val reportedKey = info.optString("sourceKey").takeUnless { it.isBlank() || it == "null" }
        val reportedUrl = info.optString("sourceUrl").takeUnless { it.isBlank() || it == "null" }
        if (!SourceResponseIdentity.matches(src, reportedKey, reportedUrl)) {
            throw LibreTvProtocolException("LibreTV 详情来源与请求不符")
        }
        val episodes = j.optJSONArray("episodes") ?: throw LibreTvProtocolException("LibreTV 详情响应缺少播放列表")
        if ((0 until episodes.length()).any { episodes.opt(it) !is String }) {
            throw LibreTvProtocolException("LibreTV 播放列表格式无效")
        }
        return entry.copy(
            title = info.optString("title").trim().takeUnless { it.isBlank() || it == "null" } ?: entry.title,
            isTv = mediaType(info) ?: if (entry.mediaTypeKnown) entry.isTv else item.isTv,
            mediaTypeKnown = mediaType(info) != null || item.mediaTypeKnown || entry.mediaTypeKnown,
            backdrop = entry.backdrop.ifBlank { item.backdrop },
            description = plainProviderText(info.optString("desc")),
            poster = MediaUrlPolicy.artworkUrl(info.optString("cover").ifBlank { entry.poster }),
            category = info.optString("typeName").ifBlank { entry.category },
            year = info.optString("year").ifBlank { entry.year },
            aliases = strings(info.opt("aliases")).ifEmpty { entry.aliases.ifEmpty { item.aliases } },
            actors = strings(info.opt("actor")).ifEmpty { strings(info.opt("actors")).ifEmpty {
                strings(info.opt("vod_actor")).ifEmpty { entry.actors.ifEmpty { item.actors } }
            } },
            episodeNames = info.optJSONArray("episodeNames")?.let { names ->
                (0 until names.length()).map { names.optString(it) }
            }.orEmpty(),
            episodeIds = info.optJSONArray("episodeIds")?.let { ids ->
                (0 until ids.length()).map { ids.optString(it) }
            }.orEmpty(),
            // A new authoritative playlist must not inherit a cached/catalog season. Unknown
            // season is meaningful to checkpoint quarantine, even when labels are reused.
            seasonNumber = info.optInt("season", 0).takeIf { it > 0 },
            // Title resolution is not an authoritative cross-provider ID mapping.
            metadataIds = entry.metadataIds,
            rating = item.rating.ifBlank { entry.rating }, ratingSource = item.ratingSource.ifBlank { entry.ratingSource },
            ratingLicenseExpiresAt = if (item.rating.isNotBlank()) item.ratingLicenseExpiresAt else entry.ratingLicenseExpiresAt,
            ratingPublic = if (item.rating.isNotBlank()) item.ratingPublic else entry.ratingPublic,
            doubanTopRank = item.doubanTopRank ?: entry.doubanTopRank,
            catalogProvider = item.catalogProvider, catalogAttribution = item.catalogAttribution,
            catalogLicenseExpiresAt = item.catalogLicenseExpiresAt,
            episodes = (0 until episodes.length()).map { episodes.optString(it) },
            playlistKnown = true
        )
    }

    suspend fun channels(source: LiveSource, connection: LibreTvConnection = connectionContext()): List<TvChannel> = withContext(Dispatchers.IO) {
        val j = request("/api/live/playlist?url=${encode(source.url)}", connection = connection).body
        parseArray(j.optJSONArray("channels")) { c ->
            val url = c.optString("url").trim()
            if (!SourceResolutionPolicy.usableUrl(url)) null else TvChannel(
                c.optString("id", url).ifBlank { url }, c.optString("name", "频道"), url,
                MediaUrlPolicy.artworkUrl(c.optString("logo")), c.optString("group"), c.optString("tvgId")
            )
        }
    }

    suspend fun epg(source: LiveSource, channel: TvChannel, connection: LibreTvConnection = connectionContext()): List<TvProgram> = withContext(Dispatchers.IO) {
        if (source.epg.isBlank()) return@withContext emptyList()
        val j = request("/api/live/epg?url=${encode(source.epg)}&channel=${encode(channel.tvgId.ifBlank { channel.id })}", connection = connection).body
        parseArray(j.optJSONArray("programs")) { p ->
            TvProgram(p.optString("title"), p.optLong("start"), p.optLong("stop"))
        }
    }

    suspend fun saveProgress(item: MediaItem, positionMs: Long, episodeIndex: Int = 0, durationMs: Long = 0L,
        eventAtMs: Long = System.currentTimeMillis()) =
        library.saveProgress(item, positionMs, episodeIndex, durationMs, eventAtMs)

    /** Called only after Media3 renders the first frame, never merely when play is requested. */
    suspend fun markPlaybackStarted(item: MediaItem) {
        library.cacheItem(item)
        library.markWatchingIfUnclassified(item)
    }

    fun searchHistory(): List<String> = runCatching {
        val data = JSONArray(prefs.getString("search_history", "[]") ?: "[]")
        (0 until data.length()).mapNotNull { data.optString(it).takeIf(String::isNotBlank) }
    }.getOrDefault(emptyList())

    fun rememberSearch(keyword: String) {
        val term = keyword.trim().take(100)
        if (term.isBlank()) return
        val next = listOf(term) + searchHistory().filterNot { it.equals(term, ignoreCase = true) }
        prefs.edit().putString("search_history", JSONArray(next.take(25)).toString()).apply()
    }

    fun localItems(): List<MediaItem> = library.snapshot.records.mapNotNull { it.item.usableMetadata() }
    fun history(): List<MediaItem> = library.snapshot.history().mapNotNull { it.usableMetadata() }
    fun favorites(): List<MediaItem> = library.snapshot.favorites().mapNotNull { it.usableMetadata() }
    fun libraryStatus(item: MediaItem): LibraryStatus? = library.snapshot.status(item)
    fun isFavorite(item: MediaItem): Boolean = library.snapshot.isFavorite(item)
    fun libraryByStatus(status: LibraryStatus): List<MediaItem> = library.snapshot.byStatus(status).mapNotNull { it.usableMetadata() }
    suspend fun setLibraryStatus(item: MediaItem, status: LibraryStatus?) = library.setStatus(item, status)
    suspend fun toggleFavorite(item: MediaItem) = library.toggleFavorite(item)
    suspend fun setFavorite(item: MediaItem, favorite: Boolean) = library.setFavorite(item, favorite)
}

internal fun readBoundedBytes(input: java.io.InputStream, limit: Int): ByteArray {
    require(limit > 0)
    val output = ByteArrayOutputStream(minOf(limit, 8192))
    val buffer = ByteArray(8192)
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        if (output.size() + count > limit) throw LibreTvProtocolException("响应过大")
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}

/**
 * An explicit on-device setting always wins. Only a blank setting falls back to the endpoint a
 * personal local build was compiled with; a public build compiles that default as empty.
 */
internal fun resolveServer(stored: String?, configuredDefault: String): String =
    stored?.trim()?.takeIf { it.isNotEmpty() } ?: configuredDefault
