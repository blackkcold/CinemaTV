package dev.cinematv

import android.app.Application
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.cinematv.data.*
import dev.cinematv.data.doubanchart.toMediaItem
import dev.cinematv.data.library.LibraryChange
import dev.cinematv.data.recommendation.LocalRecommendationPipeline
import dev.cinematv.data.recommendation.LocalRecommendationSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.coroutineScope
import dev.cinematv.ui.tv.design.GlassQuality
import dev.cinematv.ui.tv.design.TvPerformancePreference
import dev.cinematv.ui.tv.design.VisualTheme
import dev.cinematv.ui.shared.presentationKey
import dev.cinematv.ui.shared.WorkNavigationProjection
import dev.cinematv.ui.shared.formatPlaybackPosition
import dev.cinematv.playback.PlaybackSession
import dev.cinematv.playback.PlaybackFactory
import dev.cinematv.playback.PlaybackRecoveryPolicy
import dev.cinematv.playback.PlaybackSessionGuard
import dev.cinematv.playback.PlaybackPreflightCoordinator
import dev.cinematv.playback.PlaybackAvailabilityUiState
import dev.cinematv.playback.PlaybackAvailabilityStage
import dev.cinematv.playback.PlaybackRecoveryUiState
import dev.cinematv.playback.PlaybackRecoveryStage
import dev.cinematv.playback.PlaybackAlternativeUi
import dev.cinematv.playback.PlaybackAlternativeResolver
import dev.cinematv.playback.ResolvedPlaybackAlternative
import dev.cinematv.playback.ResolvedPlaybackSourceCandidate
import dev.cinematv.playback.PlaybackAlternativeResolution
import dev.cinematv.playback.PlaybackRecoveryCoordinator
import dev.cinematv.playback.PlaybackRecoveryProgress
import dev.cinematv.playback.PlaybackRecoveryResult
import dev.cinematv.playback.PlaybackFailureKind
import dev.cinematv.playback.PlaybackFailureClassifier
import dev.cinematv.playback.PlaybackAvailabilityAlternativeUi
import dev.cinematv.playback.PlaybackMatchConfidence
import dev.cinematv.data.MediaEndpointDisposition
import dev.cinematv.playback.SmartPlaybackPreference
import dev.cinematv.domain.navigation.SettingsDestination
import dev.cinematv.domain.navigation.SettingsSection
import dev.cinematv.domain.navigation.SettingsTarget
import dev.cinematv.domain.navigation.SettingsReturnAnchor
import dev.cinematv.domain.navigation.RestorableRoute
import dev.cinematv.domain.navigation.RouteRestorationPolicy
import dev.cinematv.domain.navigation.RouteRestorationState

enum class Page { HOME, EXPLORE, MOVIES, SERIES, SEARCH, LIVE, LIBRARY, SETTINGS, DETAIL, PLAYER }

class CinemaViewModel(application: Application, val repo: LibreTvRepository) : AndroidViewModel(application) {
    constructor(application: Application) : this(application, LibreTvRepository(application))
    /** Anonymous public lists; no account, cookie or licence declaration involved. */
    private val publicDouban by lazy {
        dev.cinematv.data.doubanchart.DoubanPublicChannel.chart(application)
    }
    val focusCoordinator = FocusCoordinator()
    var reducedMotion by mutableStateOf(repo.reducedMotion)
        private set
    var tvFocusTabSwitch by mutableStateOf(repo.tvFocusTabSwitch)
        private set
    var glassQuality by mutableStateOf(runCatching { GlassQuality.valueOf(repo.glassQuality) }.getOrDefault(GlassQuality.AUTO))
        private set
    var tvPerformancePreference by mutableStateOf(runCatching {
        TvPerformancePreference.valueOf(repo.tvPerformancePreference)
    }.getOrDefault(TvPerformancePreference.SYSTEM))
        private set
    fun updateTvPerformancePreference(value: TvPerformancePreference) {
        repo.setTvPerformancePreference(value.name)
        tvPerformancePreference = value
    }
    var visualTheme by mutableStateOf(runCatching { VisualTheme.valueOf(repo.visualTheme) }.getOrDefault(VisualTheme.AUTO))
        private set
    var primaryRatingSource by mutableStateOf(repo.primaryRatingSource)
        private set
    var smartPlaybackPreference by mutableStateOf(
        runCatching { SmartPlaybackPreference.valueOf(repo.smartPlaybackPreference) }
            .getOrDefault(SmartPlaybackPreference.AUTO)
    )
        private set
    var playbackPreflightEnabled by mutableStateOf(repo.playbackPreflightEnabled)
        private set

    fun updateReducedMotion(enabled: Boolean) { repo.setReducedMotion(enabled); reducedMotion = enabled }
    fun updateTvFocusTabSwitch(enabled: Boolean) { repo.setTvFocusTabSwitch(enabled); tvFocusTabSwitch = enabled }
    fun updateVisualTheme(theme: VisualTheme) { repo.setVisualTheme(theme.name); visualTheme = theme }
    fun updatePrimaryRatingSource(source: String) { repo.setPrimaryRatingSource(source); primaryRatingSource = source }
    fun updateSmartPlaybackPreference(value: SmartPlaybackPreference) {
        repo.setSmartPlaybackPreference(value.name)
        smartPlaybackPreference = value
    }
    fun updatePlaybackPreflightEnabled(enabled: Boolean) {
        repo.setPlaybackPreflightEnabled(enabled)
        playbackPreflightEnabled = enabled
        if (!enabled) resetPlaybackPreflight()
    }
    fun updateGlassQuality(quality: GlassQuality) {
        repo.setGlassQuality(quality.name)
        glassQuality = quality
        setOpticalGlass(quality == GlassQuality.ENHANCED)
    }
    var opticalGlassEnabled by mutableStateOf(repo.opticalGlassEnabled)
        private set

    fun setOpticalGlass(enabled: Boolean) {
        repo.setOpticalGlass(enabled)
        opticalGlassEnabled = enabled
    }
    var page by mutableStateOf(if (repo.isConnected) Page.HOME else Page.SETTINGS)
        private set
    private var settingsDestinationState by mutableStateOf(
        SettingsDestination(SettingsSection.CONNECTION, SettingsTarget.SERVER_CONNECTION)
    )
    val settingsDestination: SettingsDestination get() = settingsDestinationState
    private var activityRouteStateConsumed = false
    private var pendingRouteRestoration: RouteRestorationState? = null
    private var routeMutationGeneration = 0L
    private var pendingRouteMutationGeneration = 0L
    var section by mutableStateOf(Page.HOME)
        private set
    private var detailSessionKey by mutableStateOf("")
    /**
     * Source choices seeded from a search display group. Kept only while the detail screen keeps
     * showing a member of that group, so switching sources does not erase the list.
     */
    private var detailSourceSeed by mutableStateOf<List<MediaItem>>(emptyList())
    /** A deliberate source choice applies only while DETAIL stays on that same source. */
    private var manuallySelectedDetailSourceUrl: String? = null
    val focusRoute: String get() = if (page == Page.DETAIL) "DETAIL:$detailSessionKey" else page.name
    var featured by mutableStateOf<List<MediaItem>>(emptyList())
        private set
    var tvShows by mutableStateOf<List<MediaItem>>(emptyList())
        private set
    /** One bounded LibreTV search; a LibreTV-only install has no other browse source. */
    var discovery by mutableStateOf(DiscoveryState())
        private set
    var results by mutableStateOf<List<MediaItem>>(emptyList())
        private set
    var focused by mutableStateOf<MediaItem?>(null)
        private set
    var selected by mutableStateOf<MediaItem?>(null)
        private set
    var playbackUrl by mutableStateOf("")
        private set
    var playbackTitle by mutableStateOf("")
        private set
    var playbackPosition by mutableStateOf(0L)
        private set
    var playbackAvailability by mutableStateOf(PlaybackAvailabilityUiState())
        private set
    var playbackRecovery by mutableStateOf(PlaybackRecoveryUiState())
        private set
    private val playbackPreflightCoordinator = PlaybackPreflightCoordinator(viewModelScope)
    var playerReturnPage by mutableStateOf(Page.DETAIL)
        private set
    var query by mutableStateOf("")
    var searchHistory by mutableStateOf(repo.searchHistory())
        private set
    var serverAddress by mutableStateOf(repo.server)
    var metadataAddress by mutableStateOf(repo.metadataServer)
    var metadataAccessToken by mutableStateOf("")
    var password by mutableStateOf("")
    var passwordRequired by mutableStateOf(false)
        private set
    /** True when the configured plain-HTTP server needs explicit consent before login. */
    var insecureLoginPrompt by mutableStateOf(false)
        private set
    /** True when the optional plain-HTTP BFF needs explicit consent before sending its token. */
    var insecureMetadataPrompt by mutableStateOf(false)
        private set
    var authorized by mutableStateOf(false)
        private set
    /** Single connection truth for every surface; see [ConnectionState]. */
    var connectionState by mutableStateOf<ConnectionState>(
        if (repo.isConnected) ConnectionState.Connecting else ConnectionState.Unconfigured
    )
        private set
    /** Bounded source capability projection; no URL or provider response crosses the UI boundary. */
    val sourceCapabilities: SourceCapabilities
        get() = SourceCapabilities(
            connected = connectionState.isUsable,
            authorized = authorized,
            enabledVodCount = if (authorized) sources.count { it.enabled } else 0,
            enabledLiveCount = if (authorized) liveSources.size else 0
        )
    var busy by mutableStateOf(false)
        private set
    private var connectionLoading = false
    /** Search and detail have independent loading ownership; `busy` is for connection/global work. */
    var searchLoading by mutableStateOf(false)
        private set
    var detailLoading by mutableStateOf(false)
        private set
    var detailError by mutableStateOf("")
        private set
    var resumeCheckpointNotice by mutableStateOf("")
        private set
    var detailSourcePickerRequested by mutableStateOf(false)
        private set
    var alternativesLoading by mutableStateOf(false)
        private set
    var alternativesError by mutableStateOf("")
        private set
    var message by mutableStateOf("")
        private set
    var sourceName by mutableStateOf("")
    var sourceAddress by mutableStateOf("")
    var liveName by mutableStateOf("")
    var liveAddress by mutableStateOf("")
    var liveEpg by mutableStateOf("")
    var sources by mutableStateOf<List<TvSource>>(emptyList())
        private set
    var sourceProbes by mutableStateOf<Map<String, SourceProbe>>(emptyMap())
        private set
    private val sourceProbeJobs = mutableMapOf<String, Job>()
    private val sourceProbeRequestGate = SourceProbeRequestGate()
    var liveSources by mutableStateOf<List<LiveSource>>(emptyList())
        private set
    var defaultSourceSubscriptions by mutableStateOf<List<SourceSubscription>>(emptyList())
        private set
    var sourceSubscriptions by mutableStateOf(repo.sourceSubscriptions())
        private set
    var sourceSubscriptionAddress by mutableStateOf("")
    var sourceSubscriptionName by mutableStateOf("")
    var sourceSubscriptionPreview by mutableStateOf<SourceSubscriptionPreview?>(null)
        private set
    var sourceSubscriptionBusy by mutableStateOf(false)
        private set
    var sourceSubscriptionNotice by mutableStateOf(repo.subscriptionStorageError)
        private set
    private var sourceSubscriptionJob: Job? = null
    private var sourceSubscriptionGeneration = 0L
    var channels by mutableStateOf<List<TvChannel>>(emptyList())
        private set
    var activeLiveSource by mutableStateOf<LiveSource?>(null)
        private set
    var libraryVersion by mutableStateOf(0)
        private set
    var alternatives by mutableStateOf<List<MediaItem>>(emptyList())
        private set
    var activeChannel by mutableStateOf<TvChannel?>(null)
        private set
    var epgPrograms by mutableStateOf<List<TvProgram>>(emptyList())
        private set
    /** Channel state is page state; the global busy flag must never stand in for it. */
    var channelsLoading by mutableStateOf(false)
        private set
    var channelsError by mutableStateOf("")
        private set
    /** EPG loading and failure stay separate so a failed request is not drawn as "no guide". */
    var epgLoading by mutableStateOf(false)
        private set
    var epgError by mutableStateOf("")
        private set
    private var epgJob: Job? = null
    private var epgRequestedAt = 0L
    private var channelsGeneration = 0
    private var epgGeneration = 0
    private var connectionJob: Job? = null
    private var connectionAttempt = 0L
    private var defaultLoginAttempted = false
    private var alternativesJob: Job? = null
    private var alternativesGeneration = 0L
    private var searchJob: Job? = null
    private var searchRebuildJob: Job? = null
    private var searchRebuildGeneration = 0L
    private var searchIndexLoading = false
    private var searchNetworkLoading = false
    private var backdropJob: Job? = null
    private var backdropFocusKey: Pair<Page, String>? = null
    private var detailJob: Job? = null
    private var detailRequestGeneration = 0L
    private var homeDetailReturnFeatured: List<String>? = null
    private var homeDetailReturnSeries: List<String>? = null
    private var homeOrderPinFeatured: List<String>? = null
    private var homeOrderPinSeries: List<String>? = null
    private var refreshHomeOnNextEntry = false
    private var detailGeneration = 0L
    var resolutionStatus by mutableStateOf("")
        private set
    var selectedRecommendationReason by mutableStateOf("")
        private set
    private var channelsJob: Job? = null
    private var homeJob: Job? = null
    private var discoveryJob: Job? = null
    private var discoveryRotation = 0
    private val discoveryStore by lazy { HomeDiscoveryStore(application) }
    private var catalogMovies by mutableStateOf<List<MediaItem>>(emptyList())
    private var catalogSeries by mutableStateOf<List<MediaItem>>(emptyList())
    private val browseMoviesState = derivedStateOf {
        catalogMovies.ifEmpty { featured }.mapNotNull { it.usableMetadata() }
    }
    private val browseSeriesState = derivedStateOf {
        catalogSeries.ifEmpty { tvShows }.mapNotNull { it.usableMetadata() }
    }
    val browseMovies get() = browseMoviesState.value
    val browseSeries get() = browseSeriesState.value
    var movieBrowse by mutableStateOf(CatalogBrowseState())
        private set
    var seriesBrowse by mutableStateOf(CatalogBrowseState())
        private set
    var movieSearchBrowse by mutableStateOf(CatalogBrowseState())
        private set
    var seriesSearchBrowse by mutableStateOf(CatalogBrowseState())
        private set
    private val browseJobs = mutableMapOf<Boolean, Job>()
    private var searchMoreJob: Job? = null
    private var browseGeneration = 0L
    fun browseState(series: Boolean) = if (series) seriesBrowse else movieBrowse
    val hasSearchCatalog get() = movieSearchBrowse.pages > 0 || seriesSearchBrowse.pages > 0
    val searchCatalogRequested get() = completedSearchQuery.isNotBlank()
    val searchCatalogLoading get() = movieSearchBrowse.loading || seriesSearchBrowse.loading
    val canLoadSearchCatalog get() = !searchFilters.doubanTopOnly && completedSearchQuery.isNotBlank() &&
        listOf(false, true).any { (searchFilters.isTv == null || searchFilters.isTv == it) && searchBrowseState(it).canLoadMore }
    private fun searchBrowseState(series: Boolean) = if (series) seriesSearchBrowse else movieSearchBrowse

    fun refreshCatalog() = loadHome()

    fun loadMoreCatalog(series: Boolean) {
        if (!repo.hasMetadataCatalog || !browseState(series).canLoadMore) return
        val generation = browseGeneration
        browseJobs[series] = viewModelScope.launch {
            fetchBrowsePage(series, false) { generation == browseGeneration }
        }
    }

    fun loadMoreSearchCatalog() {
        if (!canLoadSearchCatalog || searchCatalogLoading) return
        val generation = searchGeneration
        searchMoreJob = viewModelScope.launch {
            for (tv in listOf(false, true)) {
                if (searchFilters.doubanTopOnly || generation != searchGeneration) break
                if (searchFilters.isTv == null || searchFilters.isTv == tv)
                    fetchBrowsePage(tv, true) { generation == searchGeneration }
            }
        }
    }

    private suspend fun fetchBrowsePage(series: Boolean, search: Boolean, current: () -> Boolean) {
        fun state() = if (search) searchBrowseState(series) else browseState(series)
        val initial = state()
        if (!initial.canLoadMore || !current()) return
        val offset = initial.nextOffset ?: return
        fun publish(value: CatalogBrowseState) {
            if (!current()) return
            if (search) {
                if (series) seriesSearchBrowse = value else movieSearchBrowse = value
                queryCatalog = movieSearchBrowse.items + seriesSearchBrowse.items
                rebuildSearch()
            } else {
                if (series) { seriesBrowse = value; catalogSeries = value.items }
                else { movieBrowse = value; catalogMovies = value.items }
                rebuildRecommendations()
            }
        }
        publish(initial.copy(loading = true, notice = "", retryableFailure = false))
        try {
            val response = repo.catalog(if (search) completedSearchQuery else "", series, offset)
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (current()) publish(CatalogBrowsePaging.append(initial, response, offset))
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { publish(initial.copy(loading = false, retryableFailure = true,
            notice = "目录加载失败，已保留结果；可重试。")) }
        finally { if (current() && state().loading) publish(state().copy(loading = false)) }
    }

    private var remoteSearch: List<MediaItem> = emptyList()
    private var queryCatalog: List<MediaItem> = emptyList()
    var searchFilters by mutableStateOf(SearchFilters())
        private set
    var searchStage by mutableStateOf("")
    /** A total search failure, distinct from a successful empty result. */
    var searchError by mutableStateOf("")
        private set
    var catalogAttribution by mutableStateOf("")
        private set
    var catalogStatus by mutableStateOf("")
        private set
    private var movieChart = CatalogChartSnapshot()
    private var seriesChart = CatalogChartSnapshot()
    private var chartNotice = ""
    var recommendationSnapshots by mutableStateOf<List<Pair<String, LocalRecommendationSnapshot>>>(emptyList())
        private set
    private var recommendationJob: Job? = null
    /**
     * Bumped once per home load that joined the ranker and decided the hero. Test-observable only:
     * no product surface reads it. [focused] is not this signal — several producers write it, and
     * it stays null when the ranker legitimately returns no rows.
     */
    var homeSettledGeneration by mutableIntStateOf(0)
        private set
    var recommendationReasons by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var searchHits by mutableStateOf<List<SearchHit>>(emptyList())
        private set
    /**
     * Attribution of the current display groups only. Search screens read this; Home keeps
     * [catalogAttribution], so a Douban credit from a search cannot decorate the home rails.
     */
    var searchAttribution by mutableStateOf("")
        private set
    /**
     * Old display-group key → new key for the last rebuild. The search grid reads it once to move
     * a bookmark/focus target when streaming evidence merges or splits groups.
     */
    var searchGroupRemap by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    private var completedSearchQuery = ""
    /**
     * Bumped only when the user asks for a new result set: a submitted query or a filter
     * that actually changed. Streaming increments and chart refreshes keep the generation,
     * so they never pull the viewer back to the top of the results.
     */
    var searchPresentationGeneration by mutableIntStateOf(0)
        private set
    private var searchGeneration = 0L
    private var chartJob: Job? = null
    private var chartGeneration = 0L
    var chartLoading by mutableStateOf(false)
        private set

    private fun updateSearchLoading() {
        searchLoading = searchIndexLoading || searchNetworkLoading
        updateBusy()
    }

    /** Legacy readers observe all outstanding requests instead of one job's `finally`. */
    private fun updateBusy() {
        busy = connectionLoading || searchLoading || detailLoading || alternativesLoading ||
            chartLoading || epgLoading || channelsLoading || sourceSubscriptionBusy
    }

    private fun cancelSearchRequests() {
        searchGeneration++
        searchRebuildGeneration++
        searchJob?.cancel(); searchJob = null
        searchMoreJob?.cancel(); searchMoreJob = null
        searchRebuildJob?.cancel(); searchRebuildJob = null
        searchNetworkLoading = false
        searchIndexLoading = false
        updateSearchLoading()
    }
    var doubanTagLoading by mutableStateOf(false)
        private set
    var doubanTagNotice by mutableStateOf("")
        private set
    private var doubanList by mutableStateOf<List<MediaItem>>(emptyList())
    private var doubanTagJob: Job? = null
    private var doubanTagGeneration = 0L
    private val progressEventClock = java.util.concurrent.atomic.AtomicLong(0L)

    private fun nextProgressEventAt(): Long = progressEventClock.updateAndGet { previous ->
        monotonicProgressEventAt(previous, System.currentTimeMillis())
    }
    val searchYears: List<String> get() = (catalogMovies + catalogSeries + queryCatalog + movieChart.items + seriesChart.items + remoteSearch +
        repo.library.snapshot.records.map { it.item }).map { it.year }.filter { it.matches(Regex("\\d{4}")) }.distinct().sortedDescending()

    fun cycleSearchYear() {
        val choices = listOf<String?>(null) + searchYears
        updateSearchFilters(searchFilters.copy(year = choices[(choices.indexOf(searchFilters.year) + 1) % choices.size]))
    }

    /** Select or clear a curated public tag. No account, cookie or BFF is involved. */
    fun selectDoubanTag(tag: String?) {
        // Clearing the tag returns to a neutral rating state: no hidden "Douban source"
        // filter may survive a "全部" selection.
        updateSearchFilters(
            if (tag == null) searchFilters.withRatingMode(SearchRatingMode.Any)
            else searchFilters.withRatingMode(SearchRatingMode.DoubanTag, tag)
        )
    }

    private fun loadDoubanTag(tag: String) {
        doubanTagJob?.cancel()
        val generation = ++doubanTagGeneration
        doubanTagJob = viewModelScope.launch {
            doubanTagLoading = true
            doubanTagNotice = ""
            try {
                val kind = if (dev.cinematv.data.doubanchart.DoubanPublicCatalog.isTvTag(tag))
                    dev.cinematv.data.doubanchart.DoubanPublicKind.TV
                else dev.cinematv.data.doubanchart.DoubanPublicKind.MOVIE
                val page = dev.cinematv.data.doubanchart.DoubanPublicChannel
                    .repository(getApplication()).browse(tag, kind = kind)
                if (generation != doubanTagGeneration) return@launch
                doubanList = page.items.map { it.toMediaItem() }
                val asOf = page.fetchedAt.takeIf { it > 0 }?.let { at ->
                    " · 截至 " + java.time.format.DateTimeFormatter.ofPattern("HH:mm")
                        .withZone(java.time.ZoneId.systemDefault())
                        .format(java.time.Instant.ofEpochMilli(at))
                }.orEmpty()
                doubanTagNotice = when {
                    page.stale -> "豆瓣「$tag」暂时不可用，显示上次结果$asOf"
                    page.items.isEmpty() -> "豆瓣「$tag」暂无可用条目"
                    else -> "豆瓣「$tag」· ${page.items.size} 部$asOf"
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (stop: dev.cinematv.data.doubanchart.DoubanPublicException) {
                if (generation == doubanTagGeneration) doubanTagNotice = stop.message
            } catch (_: Exception) {
                if (generation == doubanTagGeneration) doubanTagNotice = "豆瓣标签暂时不可用，请稍后再试"
            } finally {
                if (generation == doubanTagGeneration) {
                    doubanTagLoading = false
                    rebuildSearch()
                }
            }
        }
    }

    var failoverBusy by mutableStateOf(false)
        private set
    var failoverMessage by mutableStateOf("")
        private set
    private val playbackSessions = PlaybackSessionGuard()
    private var playbackRecoveryJob: Job? = null
    private var recoveryOwnerSession: PlaybackSession? = null
    private var recoveryAlternatives: List<ResolvedPlaybackAlternative> = emptyList()
    private var recoverySources: List<ResolvedPlaybackSourceCandidate> = emptyList()
    private val playbackAlternativeResolver by lazy { PlaybackAlternativeResolver(repo) }
    private val playbackRecoveryCoordinator by lazy {
        PlaybackRecoveryCoordinator(
            sessions = playbackSessions,
            refreshCurrent = repo::detailReadOnly,
            probe = repo::probeMediaEndpoint,
            resolveAlternatives = { item, index, excluded, progress ->
                playbackAlternativeResolver.resolve(item, index, excluded, progress)
            }
        )
    }
    var playbackSession by mutableStateOf<PlaybackSession?>(null)
        private set
    var playingEpisode by mutableStateOf(0)
        private set

    init {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { PlaybackFactory.prewarm(getApplication()) }
        }
        viewModelScope.launch {
            repo.library.snapshots.collect { snapshot ->
                libraryVersion++
                if (snapshot.change != LibraryChange.PROGRESS) {
                    rebuildRecommendations()
                    if (completedSearchQuery.isNotBlank() || searchFilters.doubanTopOnly) rebuildSearch()
                }
            }
        }
        viewModelScope.launch {
            runCatching { repo.library.initialize() }
                .onFailure { message = "片库迁移未完成，旧记录已保留：${it.message}" }
            pendingRouteRestoration?.let { pending ->
                pendingRouteRestoration = null
                if (pendingRouteMutationGeneration == routeMutationGeneration)
                    applyRestoredRoute(pending, localLibraryReady = repo.library.snapshot.ready)
            }
            if (repo.isConnected) refreshConnection() else rebuildRecommendations()
        }
        viewModelScope.launch {
            while (true) {
                val now = System.currentTimeMillis()
                val expiry = (catalogMovies + catalogSeries + queryCatalog + movieChart.items + seriesChart.items +
                    repo.localItems() + listOfNotNull(selected))
                    .map { it.catalogLicenseExpiresAt }.filter { it > now }.minOrNull()
                delay(((expiry ?: now + 60000) - now + 1).coerceIn(1000, 60000))
                rebuildRecommendations()
                if (completedSearchQuery.isNotBlank() || searchFilters.doubanTopOnly) rebuildSearch()
                focused = focused?.usableMetadata()
                selected?.takeIf { it.catalogLicenseExpiresAt > 0 && it.catalogLicenseExpiresAt <= System.currentTimeMillis() }?.let {
                    selected = it.usableMetadata() ?: it.copy(title = "目录授权已过期", poster = "", backdrop = "", description = "本地片库记录已保留，请刷新元数据目录。", rating = "", aliases = emptyList(), actors = emptyList())
                }
                libraryVersion++
            }
        }
    }

    fun dismissMessage() { message = "" }

    /** Shows a transient root message, such as the HOME exit confirmation. */
    fun showTransientMessage(text: String) { message = text }

    private fun connectionError(error: Throwable, connection: LibreTvConnection = repo.connectionContext()) {
        if (error is CancellationException || !repo.isCurrentConnectionError(error, connection)) return
        insecureLoginPrompt = false
        message = ConnectionErrors.message(error)
        connectionState = connectionStateForFailure(repo.server, error)
        if (ConnectionErrors.classify(error) == ConnectionFailure.AUTHENTICATION) {
            authorized = false
            passwordRequired = true
            discoveryJob?.cancel()
            discovery = DiscoveryState()
            if (page != Page.PLAYER) page = Page.SETTINGS
        }
    }

    fun refreshConnection() {
        connectionJob?.cancel()
        val attempt = ++connectionAttempt
        val connection = repo.connectionContext()
        if (!connectionState.isUsable) connectionState = ConnectionState.Connecting
        connectionJob = viewModelScope.launch {
            connectionLoading = true
            updateBusy()
            try { readConnection(connection, attempt) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (attempt == connectionAttempt && repo.isCurrentConnectionError(error, connection)) {
                    authorized = false
                    connectionError(error, connection)
                }
            } finally { if (attempt == connectionAttempt && repo.isCurrentConnection(connection)) {
                connectionLoading = false
                updateBusy()
            } }
        }
    }

    private suspend fun readConnection(connection: LibreTvConnection, attempt: Long) {
        val status = repo.status(connection)
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        if (attempt != connectionAttempt || !repo.isCurrentStatus(status, connection)) return
        passwordRequired = status.passwordRequired
        authorized = status.verified
        connectionState = connectionStateFor(repo.server, status)
        if (sources != status.sources) invalidateAllSourceProbes()
        sources = status.sources
        liveSources = status.liveSources
        defaultSourceSubscriptions = status.defaultSubscriptions
        sourceSubscriptions = repo.sourceSubscriptions()
        message = if (authorized) "" else if (status.passwordRequired) "此服务器要求密码，请在设置中登录。"
            else "服务器未配置访问密码（PASSWORD），请联系管理员完成配置。"
        if (authorized) { loadHome(); loadDiscovery(); return }
        // A personal local build may carry the endpoint password. Try it once per connection
        // attempt; never loop, and never override an explicit user login or a rejected password.
        val defaultPassword = BuildConfig.LIBRETV_DEFAULT_PASSWORD
        val defaultServerMatches = CredentialTransportPolicy.sameOrigin(
            connection.server, BuildConfig.LIBRETV_DEFAULT_SERVER
        )
        if (status.passwordRequired && !defaultLoginAttempted && defaultPassword.isNotBlank() &&
            defaultServerMatches && repo.credentialsAllowed(connection.server)) {
            defaultLoginAttempted = true
            connectionState = ConnectionState.Authenticating
            val verified = repo.login(defaultPassword, connection)
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (attempt != connectionAttempt || !repo.isCurrentConnection(connection)) return
            if (verified) readConnection(connection, attempt)
            else {
                authorized = false; passwordRequired = true
                connectionState = ConnectionState.AuthRejected
                message = "默认密码未通过，请在设置中登录。"
            }
        }
    }

    /** Replacing a server cannot retain any in-flight response's UI ownership. Local library stays intact. */
    private fun cancelConnectionWork() {
        resetPlaybackPreflight()
        connectionAttempt++
        connectionJob?.cancel()
        doubanTagGeneration++
        doubanTagJob?.cancel(); doubanTagJob = null
        cancelSearchRequests()
        detailGeneration++; detailRequestGeneration++; alternativesGeneration++
        browseGeneration++; chartGeneration++; sourceSubscriptionGeneration++
        listOf(detailJob, alternativesJob, channelsJob, epgJob, backdropJob,
            homeJob, chartJob, recommendationJob, sourceSubscriptionJob, discoveryJob).forEach { it?.cancel() }
        discovery = DiscoveryState()
        browseJobs.values.forEach { it.cancel() }
        browseJobs.clear()
        connectionLoading = false
        chartLoading = false
        authorized = false
        passwordRequired = false
        insecureLoginPrompt = false
        insecureMetadataPrompt = false
        connectionState = if (repo.isConnected) ConnectionState.Connecting else ConnectionState.Unconfigured
        password = ""
        selected = null
        detailLoading = false
        detailError = ""
        alternativesLoading = false
        alternativesError = ""
        focused = null
        alternatives = emptyList()
        activeChannel = null
        activeLiveSource = null
        channelsGeneration++
        epgGeneration++
        channels = emptyList()
        channelsLoading = false
        channelsError = ""
        epgPrograms = emptyList()
        epgLoading = false
        epgError = ""
        epgRequestedAt = 0L
        sourceProbeJobs.values.forEach { it.cancel() }
        sourceProbeJobs.clear()
        sourceProbeRequestGate.clear()
        sourceProbes = emptyMap()
        defaultSourceSubscriptions = emptyList()
        sourceSubscriptionPreview = null
        sourceSubscriptionBusy = false
        sourceSubscriptionNotice = repo.subscriptionStorageError
        resolutionStatus = ""
        remoteSearch = emptyList()
        sources = repo.sources()
        liveSources = repo.liveSources()
        rebuildSearch()
        updateBusy()
    }

    fun connect() {
        defaultLoginAttempted = false
        runCatching {
            repo.configureServer(serverAddress)
            cancelConnectionWork()
            invalidatePlayback()
            page = Page.SETTINGS
            refreshConnection()
        }.onFailure { message = it.message ?: "服务器地址无效" }
    }

    fun configureMetadata() {
        val candidate = metadataAddress.trim().trimEnd('/')
        val needsInsecureConsent = CredentialTransportPolicy.originKey(candidate)?.startsWith("http://") == true &&
            !repo.metadataCredentialsAllowed(candidate)
        if (needsInsecureConsent) {
            insecureMetadataPrompt = true
            message = "该元数据服务使用未加密的 HTTP；确认后才会发送访问令牌。"
            return
        }
        insecureMetadataPrompt = false
        runCatching { repo.configureMetadata(metadataAddress, metadataAccessToken) }
            .onSuccess {
                cancelSearchRequests()
                chartJob?.cancel()
                chartGeneration++
                chartLoading = false
                updateBusy()
                queryCatalog = emptyList()
                movieSearchBrowse = CatalogBrowseState(nextOffset = null)
                seriesSearchBrowse = CatalogBrowseState(nextOffset = null)
                movieChart = CatalogChartSnapshot()
                seriesChart = CatalogChartSnapshot()
                rebuildSearch()
                metadataAccessToken = ""
                message = "元数据服务配置已保存（令牌仅保存在本次应用进程）；请重新搜索以更新结果"
                loadHome()
            }
            .onFailure { message = it.message ?: "元数据地址配置失败" }
    }

    /** Explicit one-time consent for a non-HTTPS, non-loopback BFF origin. */
    fun confirmInsecureMetadata() {
        if (metadataAddress.isBlank()) return
        repo.acknowledgeInsecureCredentials(metadataAddress.trim().trimEnd('/'))
        insecureMetadataPrompt = false
        configureMetadata()
    }

    fun login() {
        if (repo.server.isNotBlank() && !repo.credentialsAllowed()) {
            insecureLoginPrompt = true
            message = "该服务器使用未加密的 HTTP；确认后才会发送登录凭据。"
            return
        }
        insecureLoginPrompt = false
        resetPlaybackPreflight()
        connectionJob?.cancel()
        cancelSearchRequests()
        detailGeneration++; detailRequestGeneration++; alternativesGeneration++
        listOf(detailJob, alternativesJob, channelsJob, epgJob, sourceSubscriptionJob).forEach { it?.cancel() }
        detailLoading = false
        detailError = ""
        alternativesLoading = false
        alternativesError = ""
        sourceSubscriptionGeneration++
        sourceSubscriptionPreview = null
        sourceSubscriptionBusy = false
        updateBusy()
        val attempt = ++connectionAttempt
        val connection = repo.beginAuthentication()
        connectionState = ConnectionState.Authenticating
        authorized = false
        val submittedPassword = password
        password = ""
        connectionJob = viewModelScope.launch {
            connectionLoading = true
            updateBusy()
            try {
                val verified = repo.login(submittedPassword, connection)
                ensureActive()
                if (attempt != connectionAttempt || !repo.isCurrentConnection(connection)) return@launch
                if (verified) readConnection(connection, attempt)
                else {
                    authorized = false; passwordRequired = true
                    connectionState = ConnectionState.AuthRejected
                    message = "密码错误"
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (attempt == connectionAttempt) {
                    authorized = false
                    insecureLoginPrompt = false
                    connectionError(error, connection)
                }
            } finally { if (attempt == connectionAttempt && repo.isCurrentConnection(connection)) {
                connectionLoading = false
                updateBusy()
            } }
        }
    }

    /** Explicit one-time consent for a non-HTTPS, non-loopback LibreTV login origin. */
    fun confirmInsecureLogin() {
        if (repo.server.isBlank()) return
        repo.acknowledgeInsecureCredentials()
        insecureLoginPrompt = false
        login()
    }

    fun addSource(live: Boolean = false) {
        runCatching {
            if (live) {
                repo.addLiveSource(liveName.ifBlank { "自定义直播" }, liveAddress, liveEpg)
                liveName = ""; liveAddress = ""; liveEpg = ""
            } else {
                invalidateSourceProbe(sourceAddress.trim())
                repo.addSource(sourceName.ifBlank { "自定义片源" }, sourceAddress)
                sourceName = ""; sourceAddress = ""
            }
            sources = repo.sources()
            liveSources = repo.liveSources()
            message = "添加成功"
        }.onFailure { message = it.message ?: "添加失败" }
    }

    fun toggleSource(source: TvSource) {
        invalidateSourceProbe(source.url)
        repo.setSourceEnabled(source.url, !source.enabled)
        sources = repo.sources()
    }

    fun probeSource(source: TvSource) {
        val currentSource = repo.sources().firstOrNull { it.url == source.url && it.key == source.key }
        if (currentSource?.enabled != true) {
            invalidateSourceProbe(source.url)
            return
        }
        val connection = repo.connectionContext()
        val generation = sourceProbeRequestGate.begin(source.url)
        sourceProbeJobs.remove(source.url)?.cancel()
        sourceProbes = sourceProbes + (source.url to SourceProbe(false, 0, "检测中…"))
        val job = viewModelScope.launch {
            try {
                val result = repo.probeSource(currentSource)
                ensureActive()
                if (isCurrentSourceProbe(source, generation, connection))
                    sourceProbes = sourceProbes + (source.url to result)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (isCurrentSourceProbe(source, generation, connection))
                    sourceProbes = sourceProbes + (source.url to SourceProbe(false, 0, "检测失败，请稍后重试"))
            } finally {
                if (sourceProbeRequestGate.isCurrent(source.url, generation)) {
                    sourceProbeJobs.remove(source.url)
                    sourceProbeRequestGate.finish(source.url, generation)
                }
            }
        }
        sourceProbeJobs[source.url] = job
    }

    private fun isCurrentSourceProbe(
        source: TvSource,
        generation: Long,
        connection: LibreTvConnection
    ): Boolean = sourceProbeRequestGate.isCurrent(source.url, generation) &&
        repo.isCurrentConnection(connection) &&
        repo.sources().any { it.url == source.url && it.key == source.key && it.enabled }

    private fun invalidateSourceProbe(url: String) {
        sourceProbeJobs.remove(url)?.cancel()
        sourceProbeRequestGate.invalidate(url)
        if (url in sourceProbes) sourceProbes = sourceProbes - url
    }

    private fun invalidateAllSourceProbes() {
        sourceProbeJobs.values.forEach { it.cancel() }
        sourceProbeJobs.clear()
        sourceProbeRequestGate.clear()
        sourceProbes = emptyMap()
    }

    fun removeSource(url: String, live: Boolean = false) {
        if (!repo.isManualSource(url, live)) { message = "此来源由订阅或服务器提供，请在相应设置中管理。"; return }
        val fallbackRemains = repo.hasSourceFallback(url, live)
        repo.removeSource(url, live)
        if (!live) invalidateSourceProbe(url)
        sources = repo.sources()
        liveSources = repo.liveSources()
        message = if (fallbackRemains) "已移除手动来源；同地址仍由订阅或服务器提供。" else "已移除手动来源；收藏与观看进度已保留。"
    }

    fun canRemoveManualSource(url: String, live: Boolean = false): Boolean = repo.isManualSource(url, live)
    fun sourceRemovalLabel(url: String, live: Boolean = false): String =
        if (repo.hasSourceFallback(url, live)) "移除手动源" else "移除"

    fun previewSourceSubscription(subscription: SourceSubscription? = null) {
        if (!authorized) { sourceSubscriptionNotice = "请先连接 LibreTV 并登录，再读取片源列表订阅。"; return }
        val choice = subscription ?: SourceSubscription(sourceSubscriptionAddress, sourceSubscriptionName)
        sourceSubscriptionJob?.cancel()
        val generation = ++sourceSubscriptionGeneration
        val connection = repo.connectionContext()
        sourceSubscriptionPreview = null
        sourceSubscriptionNotice = ""
        sourceSubscriptionBusy = true
        updateBusy()
        sourceSubscriptionJob = viewModelScope.launch {
            try {
                val preview = repo.previewSourceSubscription(choice, connection)
                ensureActive()
                if (generation == sourceSubscriptionGeneration && repo.isCurrentConnection(connection)) {
                    sourceSubscriptionPreview = preview
                    sourceSubscriptionNotice = "请查看片源变化与跳过原因，确认后保存。"
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (generation == sourceSubscriptionGeneration && repo.isCurrentConnectionError(error, connection)) {
                    sourceSubscriptionNotice = ConnectionErrors.message(error) + "；已保留现有订阅与片源。"
                    if (ConnectionErrors.classify(error) == ConnectionFailure.AUTHENTICATION) connectionError(error, connection)
                }
            } finally {
                if (generation == sourceSubscriptionGeneration && repo.isCurrentConnection(connection)) {
                    sourceSubscriptionBusy = false
                    updateBusy()
                }
            }
        }
    }

    fun dismissSourceSubscriptionPreview() {
        sourceSubscriptionGeneration++
        sourceSubscriptionJob?.cancel()
        sourceSubscriptionPreview = null
        sourceSubscriptionBusy = false
        updateBusy()
        sourceSubscriptionNotice = ""
    }

    fun importSourceSubscriptionPreview() {
        val preview = sourceSubscriptionPreview ?: return
        if (sourceSubscriptionBusy) return
        val generation = ++sourceSubscriptionGeneration
        sourceSubscriptionBusy = true
        updateBusy()
        sourceSubscriptionJob = viewModelScope.launch {
            try {
                repo.importSourceSubscription(preview)
                ensureActive()
                if (generation == sourceSubscriptionGeneration && repo.isCurrentConnection(preview.connection)) {
                    sourceSubscriptions = repo.sourceSubscriptions()
                    sources = repo.sources()
                    liveSources = repo.liveSources()
                    invalidateAllSourceProbes()
                    sourceSubscriptionPreview = null
                    sourceSubscriptionAddress = ""
                    sourceSubscriptionName = ""
                    sourceSubscriptionNotice = "已保存：点播 ${preview.snapshot.sources.size} 个、直播 ${preview.snapshot.liveSources.size} 个；已有停用选择保持不变。"
                }
            } catch (cancelled: CancellationException) {
                if (generation == sourceSubscriptionGeneration) {
                    sourceSubscriptionPreview = null
                    sourceSubscriptionNotice = "连接已变化，请重新预览订阅。"
                }
                throw cancelled
            } catch (error: Exception) {
                if (generation == sourceSubscriptionGeneration) sourceSubscriptionNotice = error.message ?: "订阅保存失败，请重试。"
            } finally { if (generation == sourceSubscriptionGeneration) {
                sourceSubscriptionBusy = false
                updateBusy()
            } }
        }
    }

    fun stopSourceSubscription(url: String) {
        if (sourceSubscriptionBusy) return
        val generation = ++sourceSubscriptionGeneration
        sourceSubscriptionBusy = true
        updateBusy()
        sourceSubscriptionJob = viewModelScope.launch {
            try {
                repo.stopSourceSubscription(url)
                ensureActive()
                if (generation == sourceSubscriptionGeneration) {
                    sourceSubscriptions = repo.sourceSubscriptions()
                    sources = repo.sources()
                    liveSources = repo.liveSources()
                    invalidateAllSourceProbes()
                    sourceSubscriptionPreview = null
                    sourceSubscriptionNotice = "已停止订阅；当前片源已保留为手动源，收藏和进度保持不变。"
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (generation == sourceSubscriptionGeneration) sourceSubscriptionNotice = error.message ?: "停止订阅失败，请重试。"
            } finally { if (generation == sourceSubscriptionGeneration) {
                sourceSubscriptionBusy = false
                updateBusy()
            } }
        }
    }

    private fun rebuildRecommendations() {
        recommendationJob?.cancel()
        val records = repo.library.snapshot.records.toList()
        val signals = records.filter { it.status != null || it.favorite || it.historyAt != null }.map {
            RecommendationSignal(it.item, it.status,
                favorite = it.favorite, notInterested = it.status == LibraryStatus.DROPPED)
        }
        // Douban is a separate chain; its public score and rank never decorate a home card.
        val offline = repo.localItems().map { it.withoutDoubanHomeBadges() }
        // Cold start is movie-first, series-second, but only for entries whose media type
        // is actually known. An untyped catalog/library entry is never promoted to a movie;
        // it stays searchable and out of both HOME shelves.
        val movieInput = catalogMovies.filter { it.mediaTypeKnown && !it.isTv }
            .ifEmpty { offline.filter { it.mediaTypeKnown && !it.isTv } }.toList()
        val seriesInput = catalogSeries.filter { it.mediaTypeKnown && it.isTv }
            .ifEmpty { offline.filter { it.mediaTypeKnown && it.isTv } }.toList()
        recommendationJob = viewModelScope.launch {
            // Coalesce Room/catalog updates; ranking must never block D-pad or playback input.
            delay(50)
            val now = System.currentTimeMillis()
            val snapshots = withContext(Dispatchers.Default) {
                val checkCancelled: () -> Unit = { ensureActive() }
                val movies = LocalRecommendationPipeline.rank(movieInput, signals, 50, now, checkCancelled = checkCancelled, backend = dev.cinematv.data.recommendation.ranksys.RankSysContentBackend)
                ensureActive()
                val series = LocalRecommendationPipeline.rank(seriesInput, signals, 50, now, checkCancelled = checkCancelled, backend = dev.cinematv.data.recommendation.ranksys.RankSysContentBackend)
                listOf("电影" to movies, "剧集" to series)
            }
            ensureActive()
            val movies = snapshots[0].second.rows
            val series = snapshots[1].second.rows
            featured = orderHomeRows(movies.map { it.item }, homeOrderPinFeatured)
            tvShows = orderHomeRows(series.map { it.item }, homeOrderPinSeries)
            recommendationReasons = (movies + series).associate { it.item.presentationKey to it.reason }
            // Publish the same immutable snapshots used for the shelves, not a diagnostics re-run.
            recommendationSnapshots = snapshots
            catalogAttribution = (featured + tvShows + queryCatalog).mapNotNull { it.usableMetadata() }
                .map { it.catalogAttribution }.filter(String::isNotBlank).distinct().joinToString("\n")
        }
    }

    /** Reconcile the current recommendation frame with live source/licence state before pinning order. */
    private fun orderHomeRows(rows: List<MediaItem>, pinnedKeys: List<String>?): List<MediaItem> {
        val availableKeys = (catalogMovies + catalogSeries + repo.localItems())
            .mapNotNull { it.usableMetadata()?.takeIf(CatalogLicensePolicy::isAvailable) }
            .mapTo(hashSetOf()) { it.presentationKey }
        val valid = rows.mapNotNull { candidate ->
            candidate.usableMetadata()?.takeIf { item ->
                CatalogLicensePolicy.isAvailable(item) && item.presentationKey in availableKeys &&
                    repo.libraryStatus(item) != LibraryStatus.DROPPED
            }
        }
        if (pinnedKeys.isNullOrEmpty()) return valid
        val byKey = valid.associateBy { it.presentationKey }
        val pinned = pinnedKeys.mapNotNull(byKey::get)
        val pinnedSet = pinned.mapTo(hashSetOf()) { it.presentationKey }
        return pinned + valid.filterNot { it.presentationKey in pinnedSet }
    }

    /**
     * Discovery is one explicit search, never a background crawl: the previous job is
     * cancelled, a fresh cache short-circuits the network, and a failure only affects this rail.
     */
    fun loadDiscovery(rotating: Boolean = false) {
        discoveryJob?.cancel()
        if (!authorized) return
        if (rotating) discoveryRotation++
        val connection = repo.connectionContext()
        val enabled = repo.sources().filter { it.enabled }
        if (enabled.isEmpty()) {
            discovery = DiscoveryState(message = "没有启用的片源")
            return
        }
        val query = HomeDiscoveryStore.queryAt(connection.server.hashCode(), discoveryRotation)
        val key = HomeDiscoveryStore.keyFor(connection.server, connection.generation, query, enabled)
        discoveryJob = viewModelScope.launch {
            discoveryStore.read(key)?.let { cached ->
                discovery = DiscoveryState(cached.query, cached.items, fromCache = true)
                return@launch
            }
            discovery = discovery.copy(loading = true, message = "")
            try {
                repo.searchSnapshots(query, connection).collect { snapshot ->
                    discovery = discovery.copy(query = query, items = snapshot.items, loading = !snapshot.complete, fromCache = false)
                    if (snapshot.complete) {
                        discoveryStore.write(query, System.currentTimeMillis(), snapshot.items, key)
                        discovery = discovery.copy(loading = false)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // Discovery never blanks the page and never rewrites the connection state.
                discovery = discovery.copy(loading = false,
                    message = if (discovery.items.isEmpty()) ConnectionErrors.message(error) else "")
            }
        }
    }

    fun rotateDiscovery() = loadDiscovery(rotating = true)

    private fun loadHome() {
        homeJob?.cancel()
        browseJobs.values.forEach { it.cancel() }
        val generation = ++browseGeneration
        movieBrowse = CatalogBrowseState()
        seriesBrowse = CatalogBrowseState()
        catalogMovies = emptyList()
        catalogSeries = emptyList()
        homeJob = viewModelScope.launch {
            for (tv in listOf(false, true)) {
                if (repo.hasMetadataCatalog) fetchBrowsePage(tv, false) { generation == browseGeneration }
                ensureActive()
                if (generation != browseGeneration) return@launch
                if (!repo.hasMetadataCatalog) {
                    val state = browseState(tv).copy(nextOffset = null,
                        notice = "元数据目录未配置，当前使用本地记录；可搜索 LibreTV 获取更多内容。")
                    if (tv) seriesBrowse = state else movieBrowse = state
                } else if (browseState(tv).catalog == null) {
                    // Keep the catalog's error/license notice and retry policy. The
                    // local ranker supplies saved records without another network source.
                    val state = browseState(tv).copy(notice = browseState(tv).notice +
                        " 当前使用本地记录；可搜索 LibreTV 获取更多内容。")
                    if (tv) seriesBrowse = state else movieBrowse = state
                }
                rebuildRecommendations()
            }
            // A recommendation build is asynchronous. Wait for the latest coalesced build,
            // including any replacement caused by a concurrent Room/catalog update.
            while (true) {
                val latest = recommendationJob ?: break
                latest.join()
                ensureActive()
                if (latest === recommendationJob) break
            }
            if (generation != browseGeneration) return@launch
            if (focused == null) focused = featured.firstOrNull()
            // This load has joined the ranker and decided the hero. The counter is bumped after
            // the assignment above, in the same main-thread frame, so a reader that observes the
            // new count has also observed the hero decision.
            homeSettledGeneration++
            featured.firstOrNull()?.let { first ->
                try {
                    val enhanced = repo.enrichMetadata(first)
                    ensureActive()
                    if (generation != browseGeneration) return@launch
                    catalogMovies = catalogMovies.map { if (it.presentationKey == first.presentationKey) enhanced else it }
                    movieBrowse = movieBrowse.copy(items = movieBrowse.items.map { if (it.presentationKey == first.presentationKey) enhanced else it })
                    rebuildRecommendations()
                    if (focused?.presentationKey == first.presentationKey) focused = enhanced
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { /* Keep source artwork. */ }
            }
        }
    }

    private fun Page.toRestorableRoute(): RestorableRoute = when (this) {
        Page.EXPLORE -> RestorableRoute.EXPLORE
        Page.MOVIES -> RestorableRoute.MOVIES
        Page.SERIES -> RestorableRoute.SERIES
        Page.SEARCH -> RestorableRoute.SEARCH
        Page.LIVE -> RestorableRoute.LIVE
        Page.LIBRARY -> RestorableRoute.LIBRARY
        Page.SETTINGS -> RestorableRoute.SETTINGS
        Page.DETAIL -> RestorableRoute.DETAIL
        Page.HOME, Page.PLAYER -> RestorableRoute.HOME
    }

    private fun RestorableRoute.toPage(): Page = when (this) {
        RestorableRoute.HOME -> Page.HOME
        RestorableRoute.EXPLORE -> Page.EXPLORE
        RestorableRoute.MOVIES -> Page.MOVIES
        RestorableRoute.SERIES -> Page.SERIES
        RestorableRoute.SEARCH -> Page.SEARCH
        RestorableRoute.LIVE -> Page.LIVE
        RestorableRoute.LIBRARY -> Page.LIBRARY
        RestorableRoute.SETTINGS -> Page.SETTINGS
        RestorableRoute.DETAIL -> Page.DETAIL
    }

    /** Captures only a whitelisted route and, when needed, a local library key. */
    fun routeRestorationState(): RouteRestorationState {
        val destination = settingsDestination
        val detailReturn = section.toRestorableRoute()
        val detailEntry = when (page) {
            Page.DETAIL -> selected
            Page.PLAYER -> playbackSession?.item
            Page.SETTINGS -> selected.takeIf {
                destination.returnAnchor == SettingsReturnAnchor.DETAIL ||
                    destination.returnAnchor == SettingsReturnAnchor.PLAYER
            }
            else -> null
        }
        val candidateEntryId = detailEntry?.let(MediaDomainMapper::entryId)
        val hasLocalEntry = candidateEntryId != null && repo.library.snapshot.records.any {
            MediaDomainMapper.entryId(it.item) == candidateEntryId && it.item.usableMetadata() != null
        }
        val safeEntryId = candidateEntryId.takeIf { hasLocalEntry }
        val request = when (page) {
            Page.DETAIL -> if (safeEntryId != null) RouteRestorationState(
                route = RestorableRoute.DETAIL, entryId = safeEntryId, detailReturnRoute = detailReturn
            ) else RouteRestorationState(RestorableRoute.HOME)
            Page.PLAYER -> if (safeEntryId != null) RouteRestorationState(
                route = RestorableRoute.DETAIL, entryId = safeEntryId, detailReturnRoute = detailReturn
            ) else RouteRestorationState(RestorableRoute.HOME)
            Page.SETTINGS -> RouteRestorationState(
                route = RestorableRoute.SETTINGS,
                entryId = safeEntryId,
                detailReturnRoute = detailReturn,
                settingsSection = destination.section,
                settingsTarget = destination.target,
                settingsReturnAnchor = destination.returnAnchor
            )
            else -> RouteRestorationState(page.toRestorableRoute())
        }
        return RouteRestorationPolicy.normalize(request, hasLocalEntry)
            ?: RouteRestorationState(RestorableRoute.HOME)
    }

    /**
     * Applies a saved route once per ViewModel lifetime. A retained ViewModel therefore wins over
     * stale Activity state on rotation. Detail restoration waits for the local library and never
     * calls `openDetail`, resolves a source, or starts the player.
     */
    fun restoreRouteState(state: RouteRestorationState?) {
        if (activityRouteStateConsumed) return
        activityRouteStateConsumed = true
        state ?: return
        val needsLocalEntry = state.route == RestorableRoute.DETAIL ||
            (state.route == RestorableRoute.SETTINGS && state.settingsReturnAnchor in setOf(
                SettingsReturnAnchor.DETAIL, SettingsReturnAnchor.PLAYER
            ))
        if (needsLocalEntry && !repo.library.snapshot.ready) {
            pendingRouteRestoration = state
            pendingRouteMutationGeneration = routeMutationGeneration
            return
        }
        applyRestoredRoute(state, localLibraryReady = repo.library.snapshot.ready)
    }

    private fun applyRestoredRoute(state: RouteRestorationState, localLibraryReady: Boolean) {
        val localEntry = state.entryId?.takeIf(RouteRestorationPolicy::isSafeEntryId)
            ?.takeIf { localLibraryReady }
            ?.let { id -> repo.library.snapshot.records.firstOrNull { MediaDomainMapper.entryId(it.item) == id }?.item }
            ?.usableMetadata()
        val normalized = RouteRestorationPolicy.normalize(state, hasLocalEntry = localEntry != null)
            ?: RouteRestorationState(RestorableRoute.HOME)
        val restoreDetail = normalized.route == RestorableRoute.DETAIL ||
            (normalized.route == RestorableRoute.SETTINGS &&
                normalized.settingsReturnAnchor == SettingsReturnAnchor.DETAIL)
        val selectedLocal = localEntry?.takeIf { restoreDetail && normalized.entryId == MediaDomainMapper.entryId(it) }
            ?.let(repo.library.snapshot::applyProgress)
        val restoredRoute = if (normalized.route == RestorableRoute.DETAIL && selectedLocal == null)
            RestorableRoute.HOME else normalized.route
        val detailOrigin = normalized.detailReturnRoute?.toPage() ?: Page.HOME
        val destination = if (restoredRoute == RestorableRoute.SETTINGS) SettingsDestination(
            section = normalized.settingsSection ?: SettingsSection.CONNECTION,
            target = normalized.settingsTarget ?: SettingsTarget.SERVER_CONNECTION,
            returnAnchor = normalized.settingsReturnAnchor ?: SettingsReturnAnchor.HOME
        ) else SettingsDestination(SettingsSection.CONNECTION, SettingsTarget.SERVER_CONNECTION)

        resetPlaybackPreflight()
        invalidateDetailRequests()
        invalidatePlayback()
        page = restoredRoute.toPage()
        section = when {
            restoredRoute == RestorableRoute.DETAIL -> detailOrigin
            restoredRoute == RestorableRoute.SETTINGS && destination.returnAnchor == SettingsReturnAnchor.DETAIL -> detailOrigin
            else -> restoredRoute.toPage()
        }
        settingsDestinationState = destination
        selected = selectedLocal
        detailSessionKey = selectedLocal?.presentationKey.orEmpty()
        detailSourceSeed = emptyList()
        manuallySelectedDetailSourceUrl = null
        alternatives = emptyList()
        alternativesLoading = false
        alternativesError = ""
        detailLoading = false
        detailError = ""
        resolutionStatus = ""
        resumeCheckpointNotice = ""
        playbackSession = null
        playbackUrl = ""
        playbackTitle = ""
        playbackPosition = 0L
        playingEpisode = 0
        playerReturnPage = Page.DETAIL
        focused = null
        query = ""
        updateBusy()
    }

    /** User input always outranks a saved detail route waiting for library initialization. */
    private fun cancelPendingRouteRestoration() {
        if (pendingRouteRestoration != null) {
            routeMutationGeneration++
            pendingRouteRestoration = null
        }
    }

    private fun settingsAnchorFor(route: Page): SettingsReturnAnchor = when (route) {
        Page.EXPLORE -> SettingsReturnAnchor.EXPLORE
        Page.MOVIES -> SettingsReturnAnchor.MOVIES
        Page.SERIES -> SettingsReturnAnchor.SERIES
        Page.SEARCH -> SettingsReturnAnchor.SEARCH
        Page.LIVE -> SettingsReturnAnchor.LIVE
        Page.LIBRARY -> SettingsReturnAnchor.LIBRARY
        Page.DETAIL -> SettingsReturnAnchor.DETAIL
        Page.PLAYER -> settingsAnchorFor(playerReturnPage)
        else -> SettingsReturnAnchor.HOME
    }

    private fun pageForSettingsAnchor(anchor: SettingsReturnAnchor): Page = when (anchor) {
        SettingsReturnAnchor.EXPLORE -> Page.EXPLORE
        SettingsReturnAnchor.MOVIES -> Page.MOVIES
        SettingsReturnAnchor.SERIES -> Page.SERIES
        SettingsReturnAnchor.SEARCH -> Page.SEARCH
        SettingsReturnAnchor.LIVE -> Page.LIVE
        SettingsReturnAnchor.LIBRARY -> Page.LIBRARY
        SettingsReturnAnchor.DETAIL -> Page.DETAIL
        SettingsReturnAnchor.PLAYER -> playerReturnPage
        SettingsReturnAnchor.HOME -> Page.HOME
    }

    /** Enter a concrete settings task while retaining the route that owns the Back return. */
    fun openSettings(destination: SettingsDestination) {
        cancelPendingRouteRestoration()
        val returnAnchor = if (page == Page.SETTINGS) settingsDestination.returnAnchor else settingsAnchorFor(page)
        settingsDestinationState = destination.copy(returnAnchor = returnAnchor)
        if (page == Page.SETTINGS) return
        // A settings bookmark belongs to the previous settings visit. The selected
        // destination supplies this visit's landing point; retaining the old section
        // bookmark can focus HELP while the destination has reset to CONNECTION. Keep
        // settings scroll offsets and every other route's focus memory intact.
        focusCoordinator.forgetBookmark(Page.SETTINGS.name)
        resetPlaybackPreflight()
        if (page == Page.DETAIL) invalidateDetailRequests()
        invalidatePlayback()
        page = Page.SETTINGS
    }

    /** Change only the settings leaf; the original return route and focus ownership remain intact. */
    fun setSettingsDestination(destination: SettingsDestination) {
        cancelPendingRouteRestoration()
        val anchor = settingsDestination.returnAnchor
        settingsDestinationState = destination.copy(returnAnchor = anchor)
    }

    fun closeSettings() {
        if (page != Page.SETTINGS) return
        cancelPendingRouteRestoration()
        val destination = pageForSettingsAnchor(settingsDestination.returnAnchor)
        if (destination == Page.DETAIL && selected != null) {
            page = Page.DETAIL
            updateBusy()
        } else {
            navigate(destination.takeUnless { it == Page.DETAIL } ?: Page.HOME)
        }
    }

    fun navigate(destination: Page) {
        cancelPendingRouteRestoration()
        if (destination == Page.SETTINGS) {
            openSettings(SettingsDestination(SettingsSection.CONNECTION, SettingsTarget.SERVER_CONNECTION))
            return
        }
        if (destination == Page.PLAYER || destination == Page.DETAIL) return
        resetPlaybackPreflight()
        if (page == Page.DETAIL || page == Page.PLAYER) manuallySelectedDetailSourceUrl = null
        val refreshHome = destination == Page.HOME && page != Page.HOME && refreshHomeOnNextEntry
        if (destination != Page.HOME && (page == Page.DETAIL || page == Page.PLAYER)) {
            homeDetailReturnFeatured = null
            homeDetailReturnSeries = null
        }
        invalidatePlayback()
        dev.cinematv.diagnostics.DiagnosticLog.verbose("ui.route", fields = mapOf(
            "from" to page.name.lowercase(), "to" to destination.name.lowercase()
        ))
        page = destination
        section = destination
        when (destination) {
            Page.HOME, Page.EXPLORE, Page.MOVIES, Page.SERIES -> {
                if (refreshHome) {
                    homeOrderPinFeatured = null
                    homeOrderPinSeries = null
                }
                if (authorized && (refreshHome || featured.isEmpty())) loadHome()
                if (refreshHome) refreshHomeOnNextEntry = false
            }
            Page.LIVE -> if (channels.isEmpty() && liveSources.isNotEmpty()) loadChannels(liveSources.first())
            Page.LIBRARY -> libraryVersion++
            else -> Unit
        }
    }

    /**
     * [focusKey] lets a page publish its own stable display key (the search grid uses the group
     * key). It defaults to the member identity so every other caller is unchanged.
     */
    fun onMediaFocus(item: MediaItem, region: String = "general", position: Int = 0,
        focusKey: String = item.presentationKey) {
        val route = page
        focusCoordinator.remember(route.name, region, focusKey, position)
        val requestKey = route to item.presentationKey
        if (backdropFocusKey == requestKey && backdropJob?.isActive == true) return
        backdropJob?.cancel()
        backdropFocusKey = requestKey
        backdropJob = viewModelScope.launch {
            delay(if (reducedMotion) 0 else 210)
            if (page != route) return@launch
            focused = item
            if (item.backdrop.isBlank()) {
                try {
                    val enriched = repo.enrichMetadata(item)
                    if (page == route && focused?.presentationKey == item.presentationKey) {
                        focused = enriched
                        featured = featured.map { if (it.presentationKey == enriched.presentationKey) enriched else it }
                        tvShows = tvShows.map { if (it.presentationKey == enriched.presentationKey) enriched else it }
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { /* Keep source artwork when metadata is unavailable. */ }
            }
        }
    }

    val workAssociations get() = repo.library.snapshot.associations
    val associationCandidates get() = repo.library.snapshot.records.mapNotNull { it.item.usableMetadata() }

    fun associateWork(source: MediaItem, target: MediaItem, season: Int?, revision: String,
        reviewedMembers: List<MediaItem>) {
        if (page != Page.DETAIL || selected?.let(MediaDomainMapper::entryId) != MediaDomainMapper.entryId(source)) return
        viewModelScope.launch {
            try {
                repo.library.associateWork(source, target, season, revision, reviewedMembers)
                message = "已手动关联；原始片源与观看进度保持不变"
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { message = "关联未保存，资料或关联已变化，请重新查看后确认" }
        }
    }

    fun unlinkWork(sourceId: String, revision: String) {
        if (page != Page.DETAIL || selected?.let(MediaDomainMapper::entryId) != sourceId) return
        viewModelScope.launch {
            try { repo.library.unlinkWork(sourceId, revision); message = "已解除手动关联，可撤销" }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { message = "关联已变化，请重新查看后再操作" }
        }
    }

    fun undoWorkAssociation(revision: String) {
        viewModelScope.launch {
            try { repo.library.undoWorkAssociation(revision); message = "已撤销上次关联修改" }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { message = "无法撤销：关联已变化或没有可撤销的修改" }
        }
    }

    val workNavigation get() = selected?.let { WorkNavigationProjection.build(repo.library.snapshot, it) }

    /** Validate IDs against the latest snapshot; stale/removed choices are harmless. */
    fun selectWorkSource(workId: String, seasonId: String, sourceId: String? = null) {
        if (page != Page.DETAIL) return
        val navigation = workNavigation?.takeIf { it.workId == workId } ?: return
        val item = navigation.source(seasonId, sourceId) ?: return
        if (MediaDomainMapper.entryId(item) == selected?.let(MediaDomainMapper::entryId)) return
        openDetail(item, preserveWorkRoute = true,
            manuallySelectedSource = sourceId != null)
    }

    fun open(item: MediaItem) = openDetail(item, preserveWorkRoute = false)

    /**
     * Select another source/version of the work already open in DETAIL.
     *
     * Bounded entry point: only a candidate the current detail screen actually offers may be
     * chosen, and only by its version identity — no arbitrary item, no provider JSON. Switching
     * keeps the confirmed candidate set (including the source being left) so every member stays
     * reachable and the previous choice can be selected again; each member keeps its own episode
     * and progress identity because the record itself is unchanged.
     */
    fun selectDetailSource(versionId: String) {
        if (page != Page.DETAIL) return
        val current = selected ?: return
        val currentKey = MediaDomainMapper.versionId(current)
        // Only a currently confirmed candidate is selectable; a stale id is a harmless no-op.
        val candidate = alternatives.firstOrNull { MediaDomainMapper.versionId(it) == versionId }
            ?: return
        if (versionId == currentKey) return
        // Rebuild the candidate pool from what is already confirmed here (group seed, offered
        // list and the source being left). Unknown or unlicensed records are never admitted.
        val seed = mergeSourceVersions(
            (detailSourceSeed + alternatives + current)
                .filter { CatalogLicensePolicy.isAvailable(it) })
        openDetail(candidate, preserveWorkRoute = true, seedAlternatives = seed, manuallySelectedSource = true)
    }

    /** Return from playback with the active episode focused in the owning detail route. */
    fun returnPlayerToEpisodes() {
        if (playerReturnPage != Page.DETAIL) return
        focusCoordinator.remember("DETAIL:$detailSessionKey", "episodes", playingEpisode.toString(), playingEpisode)
        back()
    }

    /** Return directly to the source choices for the same detail session. */
    fun returnPlayerToSources() {
        if (playerReturnPage != Page.DETAIL) return
        focusCoordinator.remember("DETAIL:$detailSessionKey", "actions", "source")
        detailSourcePickerRequested = true
        back()
    }

    fun consumeDetailSourcePickerRequest(): Boolean {
        if (!detailSourcePickerRequested) return false
        detailSourcePickerRequested = false
        return true
    }

    /**
     * Open a displayed search group at the member the user actually saw.
     *
     * The group's other members are offered as source choices, but the clicked member stays the
     * selected one: its episodes, progress and source identity must not change because another
     * source happened to be grouped with it.
     */
    private fun openSearchHit(hit: SearchHit) =
        openDetail(hit.item, preserveWorkRoute = false, seedAlternatives = hit.alternatives)

    /**
     * Open a group by its display key.
     *
     * The grid passes only the key: resolving the clicked member and its source seed stays inside
     * the data layer, so no member list, provider record or playback URL crosses the click path.
     */
    fun openSearchGroup(groupKey: String) {
        val hit = searchHits.firstOrNull { it.displayKey == groupKey } ?: return
        openSearchHit(hit)
    }

    private fun captureHomeOrderForDetail() {
        if (page == Page.HOME && homeDetailReturnFeatured == null) {
            homeDetailReturnFeatured = featured.map { it.presentationKey }
            homeDetailReturnSeries = tvShows.map { it.presentationKey }
        }
    }

    /** Retry the current detail request while retaining only already confirmed source choices. */
    fun retryDetail() {
        if (page != Page.DETAIL) return
        val item = selected ?: return
        openDetail(item, preserveWorkRoute = true,
            seedAlternatives = detailSourceSeed + alternatives + item)
    }

    /** Stop an in-flight detail lookup while keeping the selected work available to review. */
    fun cancelDetailLoad() {
        if (page != Page.DETAIL || !detailLoading) return
        resetPlaybackPreflight()
        detailGeneration++
        detailRequestGeneration++
        detailJob?.cancel()
        detailJob = null
        detailLoading = false
        detailError = "已停止读取详情，可重试或查找其他片源"
        updateBusy()
    }

    /**
     * Read-only address check for an explicitly selected episode in DETAIL. It never runs from
     * poster focus, never holds up playEpisode(), and never forwards LibreTV credentials to the
     * media host. Automatic preflight is controlled independently from recovery preference.
     */
    fun preflightEpisode(index: Int, userInitiated: Boolean = false) {
        val item = selected ?: return
        if (page != Page.DETAIL) return
        if (!userInitiated && !playbackPreflightEnabled) {
            playbackAvailability = PlaybackAvailabilityUiState(index, PlaybackAvailabilityStage.IDLE,
                "自动检测已关闭 · 可直接播放或手动检测",
                isChecking = false, sourceName = item.source?.name.orEmpty())
            return
        }
        if (detailLoading || item.source == null || index !in item.episodes.indices) {
            playbackAvailability = PlaybackAvailabilityUiState(index, PlaybackAvailabilityStage.UNKNOWN,
                "选集详情尚未就绪，可直接播放或稍后检查", isChecking = false, sourceName = item.source?.name.orEmpty())
            return
        }
        val detailRequest = detailRequestGeneration
        val detailOwner = detailGeneration
        val connection = repo.connectionContext()
        val versionId = MediaDomainMapper.versionId(item)
        val presentationKey = item.presentationKey
        val sourceName = item.source.name
        val url = item.episodes[index]
        if (userInitiated) repo.clearMediaProbeCache()
        val episodeKey = MediaDomainMapper.episodeIdentity(item, index)
        fun isOwner() = page == Page.DETAIL && detailGeneration == detailOwner && detailRequestGeneration == detailRequest &&
            selected?.presentationKey == presentationKey && selected?.let(MediaDomainMapper::versionId) == versionId &&
            selected?.let { MediaDomainMapper.episodeIdentity(it, index) } == episodeKey &&
            repo.isCurrentConnection(connection)
        playbackPreflightCoordinator.start(
            episodeIndex = index,
            sourceName = sourceName,
            isStillOwner = ::isOwner,
            inspect = { publishPartial ->
                    val currentProbe = repo.probeMediaEndpoint(url)
                    if (!isOwner()) throw CancellationException("episode preflight owner changed")
                    val currentLabel = when (currentProbe.disposition) {
                        MediaEndpointDisposition.MEDIA_BYTES_AVAILABLE -> "当前集有媒体响应"
                        MediaEndpointDisposition.HLS_PLAYLIST_AVAILABLE -> "当前集播放清单与条目有响应"
                        MediaEndpointDisposition.AUTH_RESTRICTED -> "当前来源访问受限"
                        MediaEndpointDisposition.TEMPORARY_FAILURE -> "当前集暂时无响应"
                        MediaEndpointDisposition.UNKNOWN -> "当前集状态暂时无法确认"
                    }
                    val partialStage = when (currentProbe.disposition) {
                        MediaEndpointDisposition.MEDIA_BYTES_AVAILABLE,
                        MediaEndpointDisposition.HLS_PLAYLIST_AVAILABLE -> PlaybackAvailabilityStage.READY
                        MediaEndpointDisposition.TEMPORARY_FAILURE -> PlaybackAvailabilityStage.UNAVAILABLE
                        else -> PlaybackAvailabilityStage.UNKNOWN
                    }
                    publishPartial(PlaybackAvailabilityUiState(index, partialStage,
                        "$currentLabel · 正在核对最多两个备用来源", sourceName = sourceName))
                    val resolution = if (currentProbe.disposition == MediaEndpointDisposition.AUTH_RESTRICTED) {
                        PlaybackAlternativeResolution(emptyList(), emptyList())
                    } else try {
                        playbackAlternativeResolver.resolve(item, index,
                            excludedSourceUrls = setOfNotNull(item.source?.url)) { attempt, name ->
                            publishPartial(PlaybackAvailabilityUiState(index, partialStage,
                                "$currentLabel · 正在核对来源 $attempt · $name", sourceName = sourceName))
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        PlaybackAlternativeResolution(emptyList(), emptyList())
                    }
                    if (!isOwner()) throw CancellationException("episode preflight owner changed")
                    val choicesBySource = resolution.episodeChoices
                        .distinctBy { it.versionId to it.episodeKey }
                    val versionsWithEpisodeChoice = choicesBySource.mapTo(hashSetOf()) { it.versionId }
                    val sourceOnly = resolution.sourceCandidates
                        .filterNot { it.versionId in versionsWithEpisodeChoice }
                        .distinctBy { it.versionId }
                    val alternativesUi = choicesBySource.take(PlaybackSessionGuard.MAX_ALTERNATIVES *
                        PlaybackAlternativeResolver.MAX_EPISODE_CHOICES_PER_SOURCE).map { it.toAvailabilityUi() } +
                        sourceOnly.take(PlaybackSessionGuard.MAX_ALTERNATIVES).map { it.toAvailabilityUi() }
                    val alternateSummary = alternativesUi.takeIf { it.isNotEmpty() }?.let { choices ->
                        val sourceCount = choices.map { it.versionId }.distinct().size
                        val ready = choices.count { it.endpointAvailable }
                        " · 另有 $sourceCount 个可核对来源，其中 $ready 个媒体地址有响应"
                    }.orEmpty()
                    PlaybackAvailabilityUiState(
                        episodeIndex = index,
                        stage = when (currentProbe.disposition) {
                            MediaEndpointDisposition.MEDIA_BYTES_AVAILABLE,
                            MediaEndpointDisposition.HLS_PLAYLIST_AVAILABLE -> PlaybackAvailabilityStage.READY
                            MediaEndpointDisposition.TEMPORARY_FAILURE -> PlaybackAvailabilityStage.UNAVAILABLE
                            else -> PlaybackAvailabilityStage.UNKNOWN
                        },
                        label = currentLabel + alternateSummary + " · 响应不代表已能解码播放",
                        sourceName = sourceName,
                        alternatives = alternativesUi
                    )
            },
            publish = { playbackAvailability = it }
        )
    }

    fun cancelPlaybackPreflight() {
        val current = playbackAvailability
        if (!current.isChecking) return
        playbackPreflightCoordinator.cancel()
        playbackAvailability = current.copy(stage = PlaybackAvailabilityStage.UNKNOWN,
            label = "检查已取消 · 可直接播放", isChecking = false)
    }

    private fun resetPlaybackPreflight() {
        playbackPreflightCoordinator.cancel()
        playbackAvailability = PlaybackAvailabilityUiState()
    }

    /** Stop work owned by the detail route and invalidate every callback before it leaves. */
    private fun invalidateDetailRequests() {
        resetPlaybackPreflight()
        detailGeneration++
        detailRequestGeneration++
        alternativesGeneration++
        detailJob?.cancel()
        detailJob = null
        alternativesJob?.cancel()
        alternativesJob = null
        detailLoading = false
        alternativesLoading = false
        detailSourcePickerRequested = false
        updateBusy()
    }

    private fun openDetail(
        item: MediaItem,
        preserveWorkRoute: Boolean,
        seedAlternatives: List<MediaItem> = emptyList(),
        manuallySelectedSource: Boolean = false,
    ) {
        cancelPendingRouteRestoration()
        resetPlaybackPreflight()
        captureHomeOrderForDetail()
        invalidatePlayback()
        backdropJob?.cancel()
        detailJob?.cancel()
        alternativesJob?.cancel()
        detailSourcePickerRequested = false
        val generation = ++detailGeneration
        val request = ++detailRequestGeneration
        val connection = repo.connectionContext()
        selectedRecommendationReason = recommendationReasons[item.presentationKey].orEmpty()
        if (!preserveWorkRoute) {
            focusCoordinator.forget("DETAIL:${item.presentationKey}")
            detailSessionKey = item.presentationKey
            manuallySelectedDetailSourceUrl = null
        }
        if (manuallySelectedSource) manuallySelectedDetailSourceUrl = item.source?.url
        else if (manuallySelectedDetailSourceUrl != item.source?.url) manuallySelectedDetailSourceUrl = null
        // Switching to another member of the same displayed group must not hide its other
        // sources. A fresh entry from any other surface starts empty unless the caller seeded it.
        val pool = when {
            seedAlternatives.isNotEmpty() -> seedAlternatives
            preserveWorkRoute -> detailSourceSeed
            else -> emptyList()
        }
        val continuing = preserveWorkRoute && pool.isNotEmpty() &&
            pool.any { MediaDomainMapper.versionId(it) == MediaDomainMapper.versionId(item) }
        // A source switch inside DETAIL keeps the confirmed pool; a plain entry from any list,
        // search result or recommendation clears whatever seed the previous detail screen had.
        detailSourceSeed = when {
            seedAlternatives.isNotEmpty() -> seedAlternatives
            continuing -> pool
            else -> emptyList()
        }
        page = Page.DETAIL
        selected = repo.library.snapshot.applyProgress(item)
        detailError = ""
        resumeCheckpointNotice = ""
        detailLoading = true
        alternativesLoading = false
        alternativesError = ""
        resolutionStatus = ""
        alternatives = usableSeedAlternatives(item, detailSourceSeed + item)
        updateBusy()
        detailJob = viewModelScope.launch {
            try {
                val detailed = repo.detail(item) { progress ->
                    if (page == Page.DETAIL && detailGeneration == generation && detailRequestGeneration == request) resolutionStatus = when (progress.phase) {
                        ResolutionPhase.SEARCHING -> "正在匹配片源 · 关键词 ${progress.queryIndex}/${progress.queryCount}"
                        ResolutionPhase.TRYING_SOURCE -> "正在验证片源 · ${progress.attempt}/${progress.maxAttempts} · ${progress.sourceName}"
                        ResolutionPhase.RESOLVED -> "片源已就绪"
                    }
                }
                ensureActive()
                if (page != Page.DETAIL || detailGeneration != generation || detailRequestGeneration != request ||
                    !repo.isCurrentConnection(connection)) return@launch
                selected = detailed
                val historyRecord = repo.library.snapshot.records.firstOrNull {
                    MediaDomainMapper.entryId(it.item) == MediaDomainMapper.entryId(detailed) && it.historyAt != null
                }
                resumeCheckpointNotice = if (historyRecord != null &&
                    repo.library.snapshot.historyProgress(detailed) == null) {
                    "上次进度对应的剧集无法确认，记录仍保留。请核对片源与剧集后再播放。"
                } else ""
                if (repo.persistenceWarning.isNotBlank()) message = repo.persistenceWarning
                detailLoading = false
                updateBusy()
                runCatching { repo.enrichMetadata(detailed) }.onSuccess { enhanced ->
                    if (detailGeneration == generation && detailRequestGeneration == request &&
                        selected?.presentationKey == detailed.presentationKey && page == Page.DETAIL) selected = enhanced
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (detailGeneration == generation && detailRequestGeneration == request &&
                    page == Page.DETAIL && repo.isCurrentConnectionError(error, connection)) {
                    if (ConnectionErrors.classify(error) == ConnectionFailure.AUTHENTICATION) connectionError(error, connection)
                    else detailError = detailFailureMessage(error)
                }
            } finally {
                if (detailGeneration == generation && detailRequestGeneration == request &&
                    repo.isCurrentConnection(connection)) {
                    detailLoading = false
                    updateBusy()
                }
            }
        }
    }

    fun findAlternatives() {
        val item = selected ?: return
        val connection = repo.connectionContext()
        val generation = detailGeneration
        alternativesJob?.cancel()
        val request = ++alternativesGeneration
        alternativesLoading = true
        alternativesError = ""
        updateBusy()
        alternativesJob = viewModelScope.launch {
            try {
                val items = repo.searchSnapshot(item.title, connection).items
                ensureActive()
                if (generation == detailGeneration && request == alternativesGeneration && page == Page.DETAIL &&
                    repo.isCurrentConnection(connection) &&
                    selected?.presentationKey == item.presentationKey) {
                    // One row per provider listing. A confirmed group candidate stays reachable
                    // even when this query cannot find it again; the current source is never
                    // listed as an option against itself.
                    val discovered = items.filter { sameSourceCandidate(item, it) }
                    val selectedKey = MediaDomainMapper.versionId(item)
                    alternatives = mergeSourceVersions(
                        (detailSourceSeed + alternatives + discovered)
                            .filter { CatalogLicensePolicy.isAvailable(it) })
                        .filter { MediaDomainMapper.versionId(it) != selectedKey }
                    if (discovered.isEmpty()) alternativesError = "没有找到其他可确认片源，当前选择仍保留。"
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                // A failed query keeps the sources already confirmed on this screen.
                if (generation == detailGeneration && request == alternativesGeneration && page == Page.DETAIL &&
                    repo.isCurrentConnectionError(error, connection)) {
                    if (ConnectionErrors.classify(error) == ConnectionFailure.AUTHENTICATION) connectionError(error, connection)
                    else alternativesError = detailFailureMessage(error)
                }
            } finally {
                if (generation == detailGeneration && request == alternativesGeneration && repo.isCurrentConnection(connection)) {
                    alternativesLoading = false
                    updateBusy()
                }
            }
        }
    }

    /** Cancel only the source lookup; candidates already confirmed remain available. */
    fun cancelAlternativeSearch() {
        if (!alternativesLoading) return
        alternativesGeneration++
        alternativesJob?.cancel()
        alternativesJob = null
        alternativesLoading = false
        alternativesError = "已停止查找，已确认的来源仍保留。"
        updateBusy()
    }

    private fun detailFailureMessage(error: Throwable): String = when (ConnectionErrors.classify(error)) {
        ConnectionFailure.FORBIDDEN -> "当前片源拒绝访问，可重试或选择其他片源。"
        ConnectionFailure.NOT_FOUND -> "当前片源暂不可用，可重试或选择其他片源。"
        ConnectionFailure.RATE_LIMITED -> "请求过于频繁，请稍后重试或选择其他片源。"
        ConnectionFailure.TIMEOUT, ConnectionFailure.NETWORK, ConnectionFailure.SERVER ->
            "详情请求暂未完成，可重试或选择其他片源。"
        ConnectionFailure.PROTOCOL -> "片源返回了无法识别的详情，可选择其他片源。"
        ConnectionFailure.AUTHENTICATION -> "服务会话已失效，请重新登录。"
        ConnectionFailure.UNKNOWN -> "无法读取当前片源详情，可重试或选择其他片源。"
    }

    /**
     * Group members the detail screen may offer as source choices.
     *
     * Only records that carry a real source and are still licensed are offered; the clicked item
     * itself is not duplicated. De-duplication uses the provider listing identity, so a search
     * snapshot and its resolved detail record collapse to one row while two listings of one
     * source stay separately selectable.
     */
    private fun usableSeedAlternatives(
        selectedItem: MediaItem,
        seed: List<MediaItem>,
        nowMs: Long = System.currentTimeMillis(),
    ): List<MediaItem> {
        if (seed.isEmpty()) return emptyList()
        val selectedKey = MediaDomainMapper.versionId(selectedItem)
        return mergeSourceVersions(seed.filter { CatalogLicensePolicy.isAvailable(it, nowMs) })
            .filter { MediaDomainMapper.versionId(it) != selectedKey }
    }

    /**
     * Collapse records of one provider listing into a single selectable source.
     *
     * A search snapshot and a resolved detail record for the same listing hash to the same
     * [MediaDomainMapper.versionId]. A resolved record wins over an unresolved listing snapshot
     * (a snapshot carries no playlist at all, which is missing data, not a reduction). Between two
     * resolved records the **later** input wins, never the one with more episodes: an upstream
     * revision may legitimately drop episodes, and episode count is not freshness.
     *
     * Order contract, verified at every call site: each caller concatenates old → new
     * (`detailSourceSeed + alternatives + current`, `detailSourceSeed + item`,
     * `detailSourceSeed + alternatives + discovered`). `current` is the listing most recently
     * resolved by `repo.detail`; `discovered` is the newest search snapshot. First-appearance
     * order of the output is kept so a streaming rebuild does not reorder the source row.
     * Nothing is invented: this only picks between records already present.
     */
    private fun mergeSourceVersions(items: List<MediaItem>): List<MediaItem> {
        val byKey = linkedMapOf<String, MediaItem>()
        items.filter { it.source != null }
            .forEach { item ->
                val key = MediaDomainMapper.versionId(item)
                val existing = byKey[key]
                // `items` is old → new, so a later resolved record replaces an earlier one.
                byKey[key] = if (existing == null || shouldPrefer(item, existing)) item else existing
            }
        return byKey.values.toList()
    }

    /**
     * `candidate` arrives after `current`; decide which record represents the listing.
     *
     * A record without an authored playlist is missing data, never a deliberate reduction, so a
     * resolved record always beats an unresolved one. When both are resolved, or both are not,
     * the later record wins: an upstream revision may legitimately drop episodes, and episode
     * count is not freshness.
     */
    private fun shouldPrefer(candidate: MediaItem, current: MediaItem): Boolean =
        if (candidate.playlistKnown != current.playlistKnown) candidate.playlistKnown else true

    private fun sameSourceCandidate(item: MediaItem, candidate: MediaItem): Boolean {
        if (item.source?.url == candidate.source?.url && item.id == candidate.id) return true
        if (item.year.isBlank() || candidate.year.isBlank() || item.year != candidate.year) return false
        return MediaIdentity.normalizedTitle(item.title) == MediaIdentity.normalizedTitle(candidate.title) &&
            (!item.mediaTypeKnown || !candidate.mediaTypeKnown || item.isTv == candidate.isTv) &&
            (item.seasonNumber == null || candidate.seasonNumber == null || item.seasonNumber == candidate.seasonNumber)
    }

    fun focusChannel(channel: TvChannel) {
        if (activeChannel?.let { ChannelIdentity.key(activeLiveSource, it) } == ChannelIdentity.key(activeLiveSource, channel)) {
            refreshEpgIfStale()
            return
        }
        activeChannel = channel
        epgPrograms = emptyList()
        epgRequestedAt = 0L
        requestEpg(channel, debounce = true)
    }

    /** The visible guide invokes this on its lifecycle clock; no background polling or parallel requests. */
    fun refreshEpgIfStale(nowMs: Long = System.currentTimeMillis()) {
        val channel = activeChannel ?: return
        if (epgJob?.isActive == true || activeLiveSource?.epg.isNullOrBlank()) return
        if (epgRequestedAt > 0 && nowMs >= epgRequestedAt && nowMs - epgRequestedAt < 15 * 60_000L) return
        requestEpg(channel, debounce = false, nowMs = nowMs)
    }

    private fun requestEpg(channel: TvChannel, debounce: Boolean, nowMs: Long = System.currentTimeMillis()) {
        epgJob?.cancel()
        val source = activeLiveSource ?: return
        if (source.epg.isBlank()) { epgLoading = false; epgError = ""; updateBusy(); return }
        epgRequestedAt = nowMs
        val generation = ++epgGeneration
        val connection = repo.connectionContext()
        val key = ChannelIdentity.key(source, channel)
        epgLoading = true
        updateBusy()
        epgError = ""
        epgJob = viewModelScope.launch {
            if (debounce) delay(350)
            try {
                val programs = repo.epg(source, channel, connection)
                ensureActive()
                if (generation == epgGeneration && repo.isCurrentConnection(connection) &&
                    activeChannel?.let { ChannelIdentity.key(activeLiveSource, it) } == key)
                    epgPrograms = programs
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (generation == epgGeneration) epgError = ConnectionErrors.message(error)
                if (ConnectionErrors.classify(error) == ConnectionFailure.AUTHENTICATION) connectionError(error, connection)
            } finally {
                if (generation == epgGeneration) {
                    epgLoading = false
                    updateBusy()
                }
            }
        }
    }

    /** In-place retry: the guide's 15-minute throttle must not swallow a failure. */
    fun retryEpg() {
        val channel = activeChannel ?: return
        epgRequestedAt = 0L
        requestEpg(channel, debounce = false)
    }

    fun updateSearchFilters(filters: SearchFilters) {
        // An unchanged filter is not a new result set: no generation bump, no rebuild churn.
        if (filters == searchFilters) return
        val wasTop = searchFilters.doubanTopOnly
        val wasDouban = RatingPolicy.normalizeProvider(searchFilters.ratingSource.orEmpty()) == "douban"
        val previousTag = searchFilters.doubanTag
        searchFilters = filters
        searchPresentationGeneration++
        val isDouban = RatingPolicy.normalizeProvider(filters.ratingSource.orEmpty()) == "douban"
        if (filters.doubanTag != previousTag) {
            if (filters.doubanTag == null) {
                doubanTagGeneration++
                doubanTagJob?.cancel(); doubanTagJob = null
                doubanList = emptyList(); doubanTagLoading = false; doubanTagNotice = ""
            } else loadDoubanTag(filters.doubanTag)
        }
        rebuildSearch()
        if (filters.doubanTopOnly && !wasTop) loadLicensedChart()
        else if (!isDouban) {
            // Dropping the chart is not a second result set. `rebuildSearch` reads neither
            // `chartGeneration`, `chartJob` nor `chartLoading`, so a second call would take the
            // same inputs and publish the same hits while overwriting `searchGroupRemap` with
            // `remap(x, x)`, which is always empty: that erases the real old-key -> new-key
            // mapping the search grid needs to move a focused group across an asynchronous
            // merge. Drop the chart state without a rebuild; the rebuild above already ran.
            chartGeneration++; chartJob?.cancel(); chartLoading = false
            updateBusy()
        } else if (!wasDouban && filters.doubanTag == null && movieChart.items.isEmpty() && !chartLoading) loadLicensedChart()
    }

    private fun loadLicensedChart() {
        chartJob?.cancel()
        val request = ++chartGeneration
        chartNotice = ""
        // No metadata server is a normal configuration, not a failure: the anonymous
        // public channel reads the same chart without BFF, cookie or licence declaration.
        val public = !repo.hasMetadataCatalog
        val generation = searchGeneration
        val keyword = completedSearchQuery
        chartJob = viewModelScope.launch {
            chartLoading = true
            updateBusy()
            val deadline = System.currentTimeMillis() + CatalogRefreshPolicy.WINDOW_MS
            try {
                var firstPass = true
                val nextChecks = mutableMapOf<Boolean, Long>()
                while (true) {
                    if (!firstPass && System.currentTimeMillis() >= deadline) break
                    for (tv in listOf(false, true)) {
                        // The anonymous Top 250 is a movie chart; TV keeps its own path.
                        if (public && tv) continue
                        // Movie acquisition owns its own refresh state. An empty TV
                        // response cannot replace it or trigger movie polling.
                        if (!firstPass && (nextChecks[tv] ?: Long.MAX_VALUE) > System.currentTimeMillis()) continue
                        nextChecks.remove(tv)
                        if (!firstPass && CatalogRefreshPolicy.nextDelay((if (tv) seriesChart else movieChart).catalog,
                                System.currentTimeMillis(), Long.MAX_VALUE) == null) continue
                        try {
                            CatalogChartPaging.load(fetch = { offset ->
                                val page = if (public) publicDouban.top250(offset)
                                    else repo.catalog(keyword, tv, offset, topOnly = true)
                                ensureActive()
                                if (generation != searchGeneration || request != chartGeneration)
                                    throw CancellationException("Chart request replaced")
                                page
                            }, onSnapshot = { snapshot ->
                                if (tv) seriesChart = snapshot else movieChart = snapshot
                                rebuildSearch()
                            })
                            val now = System.currentTimeMillis()
                            CatalogRefreshPolicy.nextDelay((if (tv) seriesChart else movieChart).catalog, now, deadline)
                                ?.let { nextChecks[tv] = now + it }
                        } catch (publicStop: dev.cinematv.data.doubanchart.DoubanPublicException) {
                            chartNotice = publicStop.message + publicStop.retryAt
                                .takeIf { it > System.currentTimeMillis() }
                                ?.let { until -> " · " + java.time.format.DateTimeFormatter
                                    .ofPattern("HH:mm").withZone(java.time.ZoneId.systemDefault())
                                    .format(java.time.Instant.ofEpochMilli(until)) + " 后可重试" }
                                .orEmpty()
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) {
                            chartNotice = "${if (tv) "剧集" else "电影"}榜单暂未更新完成，已保留成功读取的结果。"
                        }
                    }
                    firstPass = false
                    val now = System.currentTimeMillis()
                    val nextCheck = nextChecks.values.minOrNull() ?: break
                    if (now >= deadline || nextCheck > deadline) break
                    val wait = (nextCheck - now).coerceAtLeast(0)
                    delay(wait)
                    ensureActive()
                    if (generation != searchGeneration || request != chartGeneration) return@launch
                }
                if (listOf(movieChart, seriesChart).any {
                        CatalogRefreshPolicy.nextDelay(it.catalog, System.currentTimeMillis(), Long.MAX_VALUE) != null
                    }) chartNotice = "后台仍在更新，可稍后重新选择榜单查看进度。"
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { chartNotice = "榜单更新暂未完成，已保留本次成功读取的结果。" }
            finally {
                if (request == chartGeneration) {
                    chartLoading = false
                    updateBusy()
                    rebuildSearch()
                }
            }
        }
    }

    private fun rebuildSearch(): Job {
        val request = ++searchRebuildGeneration
        val requestSearchGeneration = searchGeneration
        val query = completedSearchQuery
        val filters = searchFilters
        val previousHits = searchHits
        val chartOnly = filters.doubanTopOnly
        val doubanSource = RatingPolicy.normalizeProvider(filters.ratingSource.orEmpty()) == "douban"
        val nowMs = System.currentTimeMillis()
        // Capture immutable inputs on the owner thread, then do tokenization, grouping, ranking
        // and sorting off the UI thread. Older builds are cancelled and cooperatively stop.
        val library = repo.localItems().let { items ->
            if (chartOnly) items.map { it.copy(doubanTopRank = null) } else items
        }
        val catalog = if (chartOnly) (movieChart.items + seriesChart.items).distinctBy { it.presentationKey }
            else (catalogMovies + catalogSeries + queryCatalog +
                (if (doubanSource) movieChart.items else emptyList()) +
                (if (filters.doubanTag != null) doubanList else emptyList()))
                .distinctBy { it.presentationKey }
        val remote = remoteSearch
        val catalogItemsAtCapture = if (chartOnly) emptyList() else featured + tvShows
        val initialCatalogStatus = if (!chartOnly) listOf(false, true)
            .filter { filters.isTv == null || filters.isTv == it }
            .mapNotNull { tv -> searchBrowseState(tv).description().takeIf(String::isNotBlank)
                ?.let { "${if (tv) "剧集" else "电影"}：$it" } }
            .joinToString("\n")
        else buildList {
            if (repo.hasMetadataCatalog || movieChart.catalog.acquisition != null || seriesChart.catalog.acquisition != null) {
                add("电影：${CatalogStatus.message(movieChart)}")
                if (seriesChart.items.isNotEmpty()) add("剧集：${CatalogStatus.message(seriesChart)}")
            }
            if (chartNotice.isNotBlank()) add(chartNotice)
        }.joinToString("\n")
        val tagNotice = doubanTagNotice
        val capturedMovieChart = movieChart
        var nextCatalogStatus = initialCatalogStatus
        if (!chartOnly && doubanSource && nextCatalogStatus.isBlank() && capturedMovieChart.catalog.acquisition != null)
            nextCatalogStatus = CatalogStatus.message(capturedMovieChart)
        if (!chartOnly && filters.doubanTag != null && tagNotice.isNotBlank())
            nextCatalogStatus = listOf(nextCatalogStatus, tagNotice).filter(String::isNotBlank).joinToString("\n")

        searchRebuildJob?.cancel()
        searchIndexLoading = true
        updateSearchLoading()
        val job = viewModelScope.launch {
            try {
                val computed = withContext(Dispatchers.Default) {
                    val workerContext = kotlinx.coroutines.currentCoroutineContext()
                    val nextHits = SearchIndex.search(query, library = library, catalog = catalog, remote = remote,
                        filters = filters, limit = 1000, nowMs = nowMs,
                        cancellationCheck = { workerContext.ensureActive() })
                    workerContext.ensureActive()
                    val nextResults = nextHits.map { it.item }
                    val nextCatalogAttribution = (if (chartOnly) nextResults else catalogItemsAtCapture + nextResults)
                        .map { it.catalogAttribution }.filter(String::isNotBlank).distinct().joinToString("\n")
                    var finalCatalogStatus = nextCatalogStatus
                    if (nextHits.size >= 1000)
                        finalCatalogStatus += "\n搜索展示上限为 1000 条，请缩小关键词或筛选范围。"
                    SearchRebuildResult(
                        hits = nextHits,
                        remap = SearchAggregator.remap(previousHits, nextHits),
                        attribution = nextHits.flatMap { it.alternatives }.map { it.catalogAttribution }
                            .filter(String::isNotBlank).distinct().joinToString("\n"),
                        results = nextResults,
                        catalogAttribution = nextCatalogAttribution,
                        catalogStatus = finalCatalogStatus,
                    )
                }
                ensureActive()
                if (request != searchRebuildGeneration || requestSearchGeneration != searchGeneration) return@launch
                searchHits = computed.hits
                searchGroupRemap = computed.remap
                searchAttribution = computed.attribution
                results = computed.results
                catalogAttribution = computed.catalogAttribution
                catalogStatus = computed.catalogStatus
            } catch (cancelled: CancellationException) {
                throw cancelled
            } finally {
                if (request == searchRebuildGeneration) {
                    searchIndexLoading = false
                    updateSearchLoading()
                }
            }
        }
        searchRebuildJob = job
        return job
    }

    fun search() {
        val wd = query.trim()
        if (wd.isBlank()) return
        navigate(Page.SEARCH)
        searchJob?.cancel()
        searchMoreJob?.cancel()
        searchRebuildJob?.cancel()
        chartJob?.cancel()
        chartGeneration++
        chartLoading = false
        movieChart = CatalogChartSnapshot()
        seriesChart = CatalogChartSnapshot()
        chartNotice = ""
        val generation = ++searchGeneration
        // A submitted query is a new result set even when its text repeats the last one.
        searchPresentationGeneration++
        val connection = repo.connectionContext()
        completedSearchQuery = wd
        searchHits = emptyList()
        searchGroupRemap = emptyMap()
        searchAttribution = ""
        results = emptyList()
        remoteSearch = emptyList()
        queryCatalog = emptyList()
        movieSearchBrowse = CatalogBrowseState(nextOffset = if (repo.hasMetadataCatalog) 0 else null)
        seriesSearchBrowse = CatalogBrowseState(nextOffset = if (repo.hasMetadataCatalog) 0 else null)
        message = ""
        searchError = ""
        repo.rememberSearch(wd)
        searchHistory = repo.searchHistory()
        searchNetworkLoading = true
        updateSearchLoading()
        val localIndexJob = rebuildSearch()
        searchStage = "本地片库与目录"
        searchJob = viewModelScope.launch {
            try {
                localIndexJob.join()
                ensureActive()
                if (generation != searchGeneration) return@launch
                coroutineScope {
                    launch {
                        if (repo.hasMetadataCatalog) {
                            for (tv in listOf(false, true)) {
                                fetchBrowsePage(tv, true) { generation == searchGeneration }
                            }
                        }
                    }
                    launch {
                        if (!repo.isConnected || sources.none { it.enabled }) return@launch
                        searchStage = "本地 → 元数据目录 → LibreTV 片源"
                        try {
                            repo.searchSnapshots(wd, connection).collect { partial ->
                                ensureActive()
                                if (generation != searchGeneration || !repo.isCurrentConnection(connection)) return@collect
                                remoteSearch = partial.items
                                val failed = partial.outcomes.count { !it.ok }
                                searchStage = if (failed > 0) "${if (partial.complete) "搜索完成" else "逐源搜索中"} · $failed 个片源失败或超时，已保留成功结果"
                                    else if (partial.complete) "片源搜索完成" else "正在逐源搜索"
                                rebuildSearch()
                            }
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (error: Exception) {
                            if (generation == searchGeneration && repo.isCurrentConnectionError(error, connection)) {
                                searchError = ConnectionErrors.message(error)
                                searchStage = ConnectionErrors.message(error) + " · 已保留本地与成功读取的结果"
                                if (ConnectionErrors.classify(error) == ConnectionFailure.AUTHENTICATION)
                                    connectionError(error, connection)
                            }
                        }
                    }
                }
                // Each streamed result launches an off-main index rebuild. Wait for the newest
                // generation before reporting an empty result set, so stale empty state cannot
                // race the final snapshot or a just-changed filter.
                while (true) {
                    val latestIndex = searchRebuildJob ?: break
                    latestIndex.join()
                    ensureActive()
                    if (latestIndex === searchRebuildJob) break
                }
                ensureActive()
                if (generation == searchGeneration && repo.isCurrentConnection(connection) &&
                    !chartLoading && results.isEmpty() && message.isBlank())
                    message = "没有符合当前关键词和筛选条件的作品"
            } finally {
                // A cancelled older search must not reset the newer search's loading state.
                if (searchGeneration == generation && repo.isCurrentConnection(connection)) {
                    searchNetworkLoading = false
                    updateSearchLoading()
                }
            }
        }
        if (searchFilters.doubanTopOnly ||
            RatingPolicy.normalizeProvider(searchFilters.ratingSource.orEmpty()) == "douban") loadLicensedChart()
    }

    fun episodeProgress(index: Int) = selected?.let { repo.library.snapshot.progress(it, index) }

    fun episodeLabel(index: Int): String {
        val item = selected ?: return "第 ${index + 1} 集"
        val name = item.episodeNames.getOrNull(index)?.takeIf { it.isNotBlank() }
            ?: if (item.episodes.size == 1) "播放" else "第 ${index + 1} 集"
        val progress = episodeProgress(index) ?: return name
        return when {
            progress.completed -> "$name · 重新播放"
            progress.positionMs > 0 -> "$name · ${formatPlaybackPosition(progress.positionMs)}"
            else -> name
        }
    }

    private fun invalidatePlayback(returningToDetail: Boolean = false) {
        playbackRecoveryJob?.cancel()
        playbackRecoveryJob = null
        recoveryOwnerSession = null
        recoveryAlternatives = emptyList()
        recoverySources = emptyList()
        playbackSessions.invalidate(returningToDetail)
        playbackSession = null
        failoverBusy = false
        failoverMessage = ""
        playbackRecovery = PlaybackRecoveryUiState()
    }

    private fun isCurrentPlayback(session: PlaybackSession): Boolean =
        page == Page.PLAYER && playbackSessions.isCurrent(session) &&
            playbackUrl == session.url && playingEpisode == session.episodeIndex &&
            if (session.item != null) {
                playerReturnPage == Page.DETAIL && selected?.presentationKey == session.mediaKey
            } else playerReturnPage == Page.LIVE

    /** Read the active recovery chain's clock for the stall watchdog without arming a new one. */
    fun playbackRecoveryBudgetRemainingMs(session: PlaybackSession): Long? =
        if (isCurrentPlayback(session)) playbackSessions.existingRecoveryBudgetMs(session) else null

    fun playEpisode(index: Int = 0, action: EpisodePlaybackAction = EpisodePlaybackAction.RESUME) {
        cancelPendingRouteRestoration()
        // Playback remains an immediate user action; a probe is never a prerequisite.
        resetPlaybackPreflight()
        val item = selected ?: return
        val url = item.episodes.getOrNull(index)
        if (url == null || (!url.startsWith("https://") && !url.startsWith("http://"))) {
            message = "没有可播放的直链；请检查片源与剧集"
            return
        }
        invalidatePlayback()
        val progress = repo.library.snapshot.progress(item, index)
        val startPosition = EpisodePlaybackPolicy.startPosition(progress, action)
        val session = playbackSessions.start(item, url, index, initialPositionMs = startPosition,
            sourceSelectionLocked = manuallySelectedDetailSourceUrl == item.source?.url)
        playbackSession = session
        playerReturnPage = Page.DETAIL
        playbackUrl = url
        playbackTitle = item.title + if (item.episodes.size > 1) " · 第${index + 1}集" else ""
        playbackPosition = startPosition
        playingEpisode = index
        page = Page.PLAYER
    }

    /** Persist viewing state only after Media3 has rendered a real frame for this session. */
    fun onPlaybackFirstFrame(session: PlaybackSession): Boolean {
        if (!isCurrentPlayback(session) || !playbackSessions.onRenderedFirstFrame(session)) return false
        val item = session.item ?: return true
        viewModelScope.launch {
            try {
                // A rendered frame is the first point at which a playback attempt counts as
                // watching. A fast open-and-exit before this callback leaves the old history intact.
                repo.markPlaybackStarted(item)
                libraryVersion++
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (isCurrentPlayback(session)) message = "片库保存失败：${error.message}"
            }
        }
        return true
    }

    fun playChannel(channel: TvChannel) {
        if (!SourceResolutionPolicy.usableUrl(channel.url)) {
            message = "没有可播放的直播地址"
            return
        }
        cancelPendingRouteRestoration()
        invalidatePlayback()
        playbackSession = playbackSessions.start(null, channel.url)
        playerReturnPage = Page.LIVE
        playbackUrl = channel.url
        playbackTitle = channel.name
        playbackPosition = 0L
        playingEpisode = 0
        page = Page.PLAYER
    }

    /** Refresh a verified same-source episode, then offer at most two bounded alternate origins. */
    fun recoverPlayback(
        cause: String,
        lastPosition: Long,
        session: PlaybackSession? = playbackSession,
        failure: PlaybackFailureKind = PlaybackFailureKind.UNKNOWN,
        durationMs: Long = 0L
    ) {
        session ?: return
        if (!isCurrentPlayback(session) || failoverBusy) return
        val recoveryBudgetMs = playbackSessions.remainingRecoveryBudgetMs(session)
            ?: return
        if (recoveryBudgetMs <= 0L) {
            recoveryOwnerSession = session
            recoveryAlternatives = emptyList()
            recoverySources = emptyList()
            failoverBusy = false
            failoverMessage = "本轮自动恢复时间已用完。原来源与进度已保留，可点重试重新检查。"
            playbackRecovery = PlaybackRecoveryUiState(stage = PlaybackRecoveryStage.FAILED,
                message = failoverMessage)
            return
        }
        // A playback error invalidates any optimistic Range result for this URL before recovery.
        repo.invalidateMediaProbe(session.url)
        recoveryOwnerSession = session
        recoveryAlternatives = emptyList()
        recoverySources = emptyList()
        playbackRecovery = PlaybackRecoveryUiState(
            stage = PlaybackRecoveryStage.CHECKING_CURRENT,
            attempt = 0,
            limit = PlaybackSessionGuard.MAX_ALTERNATIVES,
            message = "正在确认当前集"
        )
        failoverMessage = cause.ifBlank { "播放遇到问题，正在检查当前集..." }
        failoverBusy = true
        playbackRecoveryJob = viewModelScope.launch {
            try {
                val result = playbackRecoveryCoordinator.recover(
                    session = session,
                    failure = failure,
                    preference = smartPlaybackPreference,
                    lastPositionMs = lastPosition,
                    durationMs = durationMs,
                    recoveryBudgetMs = recoveryBudgetMs,
                    isStillOwner = { isCurrentPlayback(session) && recoveryOwnerSession === session },
                    persistCheckpoint = ::persistRecoveryCheckpoint,
                    onProgress = { stage, attempt, sourceName ->
                        if (isCurrentPlayback(session) && recoveryOwnerSession === session) {
                            val recoveryStage = when (stage) {
                                PlaybackRecoveryProgress.CHECKING_CURRENT -> PlaybackRecoveryStage.CHECKING_CURRENT
                                PlaybackRecoveryProgress.CHECKING_ALTERNATIVES -> PlaybackRecoveryStage.CHECKING_ALTERNATIVES
                                PlaybackRecoveryProgress.SWITCHING -> PlaybackRecoveryStage.SWITCHING
                            }
                            val label = when (stage) {
                                PlaybackRecoveryProgress.CHECKING_CURRENT -> "正在确认当前集"
                                PlaybackRecoveryProgress.CHECKING_ALTERNATIVES -> if (sourceName.isBlank())
                                    "正在查找最多两个可选来源" else "正在核对第 $attempt 个来源 · $sourceName"
                                PlaybackRecoveryProgress.SWITCHING -> "正在切换到已确认来源"
                            }
                            playbackRecovery = playbackRecovery.copy(stage = recoveryStage,
                                attempt = attempt.coerceAtMost(PlaybackSessionGuard.MAX_ALTERNATIVES),
                                limit = PlaybackSessionGuard.MAX_ALTERNATIVES, sourceName = sourceName, message = label)
                            failoverMessage = label
                        }
                    }
                )
                when (result) {
                    PlaybackRecoveryResult.Stale -> return@launch
                    is PlaybackRecoveryResult.Switched -> {
                        if (page != Page.PLAYER || playbackSession !== result.previous ||
                            !playbackSessions.isCurrent(result.replacement)) return@launch
                        publishReplacement(result.previous, result.replacement, result.item, result.url,
                            result.episodeIndex, result.positionMs)
                        failoverMessage = "已切到 ${result.sourceName} · ${result.episodeLabel}"
                        playbackRecovery = PlaybackRecoveryUiState(stage = PlaybackRecoveryStage.IDLE,
                            message = failoverMessage)
                    }
                    is PlaybackRecoveryResult.Choices -> {
                        if (!isCurrentPlayback(session) || recoveryOwnerSession !== session) return@launch
                        recoveryAlternatives = result.alternatives
                        recoverySources = result.sources
                        val currentItem = selected ?: return@launch
                        val sourcePool = mergeSourceVersions(detailSourceSeed + alternatives + currentItem +
                            result.sources.map { it.item } + result.alternatives.map { it.item })
                        detailSourceSeed = sourcePool
                        alternatives = sourcePool.filterNot {
                            MediaDomainMapper.versionId(it) == MediaDomainMapper.versionId(currentItem)
                        }
                        val exactSourceVersions = result.alternatives.mapTo(hashSetOf()) { it.versionId }
                        val sourceRows = result.sources.filterNot { it.versionId in exactSourceVersions }
                        val choices = result.alternatives.map { it.toUi() } + sourceRows.map { it.toSourceUi() }
                        failoverMessage = result.message
                        playbackRecovery = PlaybackRecoveryUiState(
                            stage = if (choices.isEmpty()) PlaybackRecoveryStage.FAILED else PlaybackRecoveryStage.AWAITING_CHOICE,
                            attempt = result.sources.size.coerceAtMost(PlaybackSessionGuard.MAX_ALTERNATIVES),
                            limit = PlaybackSessionGuard.MAX_ALTERNATIVES,
                            message = failoverMessage,
                            canCancel = true,
                            needsChoice = choices.isNotEmpty(),
                            candidates = choices
                        )
                    }
                    is PlaybackRecoveryResult.Stopped -> {
                        if (!isCurrentPlayback(session) || recoveryOwnerSession !== session) return@launch
                        failoverMessage = result.message
                        playbackRecovery = PlaybackRecoveryUiState(stage = PlaybackRecoveryStage.FAILED,
                            message = failoverMessage)
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (isCurrentPlayback(session) && recoveryOwnerSession === session) {
                    failoverMessage = "当前集检查未完成。当前来源与进度已保留，可重试或返回详情手动选择。"
                    playbackRecovery = PlaybackRecoveryUiState(stage = PlaybackRecoveryStage.FAILED,
                        message = failoverMessage)
                }
            } finally {
                // A cancelled older job must never clear a newer recovery's loading state.
                if (playbackSession === session && recoveryOwnerSession === session && playbackSessions.isCurrent(session))
                    failoverBusy = false
            }
        }
    }

    /** Begins a fresh bounded recovery only after a deliberate user Retry action. */
    fun beginExplicitPlaybackRetry(session: PlaybackSession): Boolean {
        if (!isCurrentPlayback(session) || failoverBusy ||
            !playbackSessions.beginExplicitRecoveryRetry(session)) return false
        playbackRecoveryJob?.cancel()
        playbackRecoveryJob = null
        recoveryOwnerSession = null
        recoveryAlternatives = emptyList()
        recoverySources = emptyList()
        failoverMessage = ""
        playbackRecovery = PlaybackRecoveryUiState()
        return true
    }

    /** User confirms a specific source episode. Timeline resume is a separate explicit choice. */
    fun choosePlaybackAlternative(
        versionId: String,
        episodeIndex: Int,
        episodeKey: String,
        confirmSameEpisode: Boolean,
        sameTimelineConfirmed: Boolean,
        lastPositionMs: Long = playbackPosition,
        durationMs: Long = 0L
    ) {
        val session = playbackSession ?: return
        if (!isCurrentPlayback(session) || recoveryOwnerSession !== session ||
            playbackRecovery.stage != PlaybackRecoveryStage.AWAITING_CHOICE) return
        val alternative = recoveryAlternatives.firstOrNull {
            it.versionId == versionId && it.episodeIndex == episodeIndex && it.episodeKey == episodeKey
        } ?: return
        val original = session.item ?: return
        val workCanBeConfirmed = alternative.match.work in setOf(
            WorkIdentityEvidence.TRUSTED_METADATA, WorkIdentityEvidence.STRICT_CATALOG_CANDIDATE)
        val episodeCanBeConfirmed = when (alternative.match.episode) {
            EpisodeIdentityEvidence.USER_CONFIRMED, EpisodeIdentityEvidence.TRUSTED_LABEL -> true
            EpisodeIdentityEvidence.CANDIDATE_ONLY -> PlaybackIdentityPolicy.canOfferForUserConfirmation(
                original, session.episodeIndex, alternative.item, alternative.episodeIndex)
            EpisodeIdentityEvidence.CONFLICT, EpisodeIdentityEvidence.UNKNOWN -> false
        }
        if (confirmSameEpisode && (!workCanBeConfirmed || !episodeCanBeConfirmed)) return
        if (sameTimelineConfirmed && (!confirmSameEpisode || !workCanBeConfirmed || !episodeCanBeConfirmed ||
                !alternative.endpointAvailable || !(session.hasRenderedFirstFrame || session.resumePositionLocked))) return
        val item = alternative.item
        val sourceUrl = item.source?.url?.takeIf(SourceResolutionPolicy::usableUrl) ?: return
        val episodeUrl = alternative.episodeUrl.takeIf(SourceResolutionPolicy::usableUrl) ?: return
        if (!playbackSessions.beginExplicitRecoveryRetry(session)) return
        if (!playbackSessions.trySource(session, sourceUrl)) return
        playbackRecovery = playbackRecovery.copy(stage = PlaybackRecoveryStage.SWITCHING,
            message = "正在切换到已选择的来源")
        failoverBusy = true
        playbackRecoveryJob?.cancel()
        playbackRecoveryJob = viewModelScope.launch {
            try {
                // A one-time trial does not persist pairing. Only the explicit confirmation
                // action may teach the store that these two source episodes correspond.
                val mappingSaved = confirmSameEpisode && repo.confirmPlaybackEpisodeMapping(
                    original, session.episodeIndex, item, episodeIndex,
                    sameTimelineConfirmed = sameTimelineConfirmed)
                if (session.hasRenderedFirstFrame) persistRecoveryCheckpoint(session, lastPositionMs, durationMs)
                ensureActive()
                if (!isCurrentPlayback(session) || recoveryOwnerSession !== session) return@launch
                val resumeAt = if (sameTimelineConfirmed) effectiveRecoveryPosition(session, lastPositionMs) else 0L
                val replacement = playbackSessions.switchSource(session, item, episodeUrl, episodeIndex,
                    initialPositionMs = resumeAt, preserveResumePosition = sameTimelineConfirmed && resumeAt > 0L,
                    sourceSelectionLocked = true)
                if (replacement == null) {
                    if (isCurrentPlayback(session) && recoveryOwnerSession === session) {
                        failoverMessage = "所选来源已变化，当前播放与片库进度已保留。"
                        playbackRecovery = PlaybackRecoveryUiState(stage = PlaybackRecoveryStage.FAILED,
                            message = failoverMessage)
                    }
                    return@launch
                }
                publishReplacement(session, replacement, item, episodeUrl, episodeIndex, resumeAt)
                failoverMessage = when {
                    sameTimelineConfirmed && resumeAt > 0L -> "已切到 ${item.source?.name.orEmpty()} · ${episodeLabelFor(alternative)}，按本次确认的时间轴续播"
                    confirmSameEpisode && mappingSaved -> "已切到 ${item.source?.name.orEmpty()} · ${episodeLabelFor(alternative)}，已记住同集对应关系"
                    confirmSameEpisode -> "已切到 ${item.source?.name.orEmpty()} · ${episodeLabelFor(alternative)}，本次确认有效，未保存为后续自动匹配"
                    else -> "已切到 ${item.source?.name.orEmpty()} · ${episodeLabelFor(alternative)}，仅本次试播，未保存对应关系"
                }
                playbackRecovery = PlaybackRecoveryUiState(stage = PlaybackRecoveryStage.IDLE,
                    message = failoverMessage)
                recoveryOwnerSession = null
                recoveryAlternatives = emptyList()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (isCurrentPlayback(session)) {
                    failoverMessage = "切换失败。当前播放与片库记录已保留，可重试或返回详情。"
                    playbackRecovery = PlaybackRecoveryUiState(stage = PlaybackRecoveryStage.FAILED,
                        message = failoverMessage)
                }
            } finally {
                if (playbackSession === session && recoveryOwnerSession === session &&
                    playbackSessions.isCurrent(session)) failoverBusy = false
            }
        }
    }

    fun cancelPlaybackRecovery() {
        val owner = recoveryOwnerSession ?: return
        if (!isCurrentPlayback(owner)) return
        playbackRecoveryJob?.cancel()
        playbackRecoveryJob = null
        failoverBusy = false
        recoveryAlternatives = emptyList()
        recoverySources = emptyList()
        recoveryOwnerSession = null
        playbackRecovery = PlaybackRecoveryUiState(stage = PlaybackRecoveryStage.FAILED,
            message = "已停止查找；当前来源与进度仍保留。")
        failoverMessage = playbackRecovery.message
    }

    /** Open an unresolved same-work candidate in DETAIL so the user can inspect its episode list. */
    fun openRecoveryCandidateDetails(versionId: String, sourceKey: String) {
        val session = playbackSession ?: return
        if (!isCurrentPlayback(session) || recoveryOwnerSession !== session ||
            playbackRecovery.stage != PlaybackRecoveryStage.AWAITING_CHOICE) return
        val candidate = recoverySources.firstOrNull {
            it.versionId == versionId && it.sourceKey == sourceKey
        } ?: return
        val current = session.item ?: return
        val pool = mergeSourceVersions(detailSourceSeed + alternatives + current +
            recoverySources.map { it.item } + recoveryAlternatives.map { it.item })
        back()
        invalidateDetailRequests()
        resetPlaybackPreflight()
        detailGeneration++
        detailRequestGeneration++
        detailSessionKey = candidate.item.presentationKey
        detailSourceSeed = pool
        manuallySelectedDetailSourceUrl = candidate.item.source?.url
        page = Page.DETAIL
        selected = repo.library.snapshot.applyProgress(candidate.item)
        detailLoading = false
        detailError = ""
        resolutionStatus = "已读取候选来源详情，请核对剧集后再播放"
        alternativesError = ""
        alternativesLoading = false
        alternatives = usableSeedAlternatives(candidate.item, pool + candidate.item)
        resumeCheckpointNotice = ""
        updateBusy()
    }

    private suspend fun persistRecoveryCheckpoint(session: PlaybackSession, position: Long, durationMs: Long) {
        val item = session.item ?: return
        if (position <= 0L || !session.hasRenderedFirstFrame ||
            !playbackSessions.canPersistStartedCheckpoint(session)) return
        val eventAt = nextProgressEventAt()
        repo.saveProgress(item, position.coerceAtLeast(0L), session.episodeIndex, durationMs.coerceAtLeast(0L), eventAt)
        currentCoroutineContext().ensureActive()
    }

    private fun effectiveRecoveryPosition(session: PlaybackSession, lastPosition: Long): Long =
        if (session.hasRenderedFirstFrame) lastPosition.coerceAtLeast(0L)
        else session.initialPositionMs.coerceAtLeast(0L)

    private fun publishReplacement(
        oldSession: PlaybackSession,
        replacement: PlaybackSession,
        item: MediaItem,
        url: String,
        episodeIndex: Int,
        position: Long
    ) {
        if (!playbackSessions.isCurrent(replacement) || playbackSession !== oldSession ||
            page != Page.PLAYER || playbackUrl != oldSession.url) return
        val pool = mergeSourceVersions(detailSourceSeed + alternatives + requireNotNull(oldSession.item) + item)
        manuallySelectedDetailSourceUrl = item.source?.url.takeIf { replacement.sourceSelectionLocked }
        detailSourceSeed = pool
        alternatives = pool.filterNot { MediaDomainMapper.versionId(it) == MediaDomainMapper.versionId(item) }
        detailSessionKey = item.presentationKey
        selected = repo.library.snapshot.applyProgress(item)
        playingEpisode = episodeIndex
        playbackUrl = url
        playbackTitle = item.title + if (item.episodes.size > 1) " · ${episodeLabelFor(item, episodeIndex)}" else ""
        playbackPosition = position.coerceAtLeast(0L)
        focusCoordinator.remember("DETAIL:$detailSessionKey", "episodes", episodeIndex.toString(), episodeIndex)
        playbackSession = replacement
        recoveryOwnerSession = replacement
        recoveryAlternatives = emptyList()
        failoverBusy = false
    }

    private fun episodeLabelFor(alternative: ResolvedPlaybackAlternative): String =
        episodeLabelFor(alternative.item, alternative.episodeIndex)

    private fun episodeLabelFor(item: MediaItem, index: Int): String =
        item.episodeNames.getOrNull(index)?.takeIf(String::isNotBlank)
            ?: if (item.episodes.size > 1) "第 ${index + 1} 集" else "播放"

    private fun ResolvedPlaybackAlternative.toUi() = PlaybackAlternativeUi(
        versionId = versionId,
        episodeKey = episodeKey,
        sourceName = item.source?.name.orEmpty(),
        episodeLabel = episodeLabelFor(item, episodeIndex),
        episodeIndex = episodeIndex,
        identityConfirmed = match.episode == EpisodeIdentityEvidence.USER_CONFIRMED ||
            match.episode == EpisodeIdentityEvidence.TRUSTED_LABEL,
        canConfirmEpisode = match.episode in setOf(EpisodeIdentityEvidence.USER_CONFIRMED,
            EpisodeIdentityEvidence.TRUSTED_LABEL, EpisodeIdentityEvidence.CANDIDATE_ONLY),
        sameTimelineConfirmed = confirmedMapping?.sameTimelineConfirmed == true,
        endpointAvailable = this.endpointAvailable
    )

    private fun ResolvedPlaybackSourceCandidate.toSourceUi() = PlaybackAlternativeUi(
        versionId = versionId,
        episodeKey = sourceKey,
        sourceName = item.source?.name.orEmpty(),
        episodeLabel = "剧集对应关系未知 · 查看剧集列表",
        episodeIndex = -1,
        identityConfirmed = false,
        canConfirmEpisode = false,
        sameTimelineConfirmed = false,
        endpointAvailable = false
    )

    private fun ResolvedPlaybackAlternative.toAvailabilityUi() = PlaybackAvailabilityAlternativeUi(
        versionId = versionId,
        episodeKey = episodeKey,
        sourceName = item.source?.name.orEmpty(),
        episodeLabel = episodeLabelFor(item, episodeIndex),
        confidence = when {
            match.episode == EpisodeIdentityEvidence.USER_CONFIRMED -> PlaybackMatchConfidence.CONFIRMED
            match.episode == EpisodeIdentityEvidence.TRUSTED_LABEL -> PlaybackMatchConfidence.CONFIRMED
            match.episode == EpisodeIdentityEvidence.CANDIDATE_ONLY -> PlaybackMatchConfidence.NEEDS_CONFIRMATION
            else -> PlaybackMatchConfidence.UNKNOWN
        },
        endpointAvailable = endpointAvailable,
        endpointUnknown = probe.disposition == MediaEndpointDisposition.UNKNOWN
    )

    private fun ResolvedPlaybackSourceCandidate.toAvailabilityUi() = PlaybackAvailabilityAlternativeUi(
        versionId = versionId,
        episodeKey = "source:$sourceKey",
        sourceName = item.source?.name.orEmpty(),
        episodeLabel = "剧集对应关系未知 · 可打开详情核对",
        confidence = PlaybackMatchConfidence.UNKNOWN,
        endpointAvailable = false,
        endpointUnknown = true
    )

    fun savePlaybackPosition(
        position: Long,
        episodeIndex: Int = playingEpisode,
        durationMs: Long = 0L,
        session: PlaybackSession? = playbackSession
    ) {
        val item = session?.item ?: return
        if (episodeIndex != session.episodeIndex) return
        val eventAt = nextProgressEventAt()
        // Disposal may run after navigation. Persist its captured item, never the new selection.
        viewModelScope.launch {
            if (!playbackSessions.canPersistStartedCheckpoint(session)) return@launch
            try {
                repo.saveProgress(item, position, episodeIndex, durationMs, eventAt)
                ensureActive()
                if (isCurrentPlayback(session) || (page == Page.DETAIL &&
                        selected?.presentationKey == session.mediaKey && playbackSessions.canUpdateReturnedDetail(session))) {
                    selected = repo.library.snapshot.applyProgress(selected ?: item)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (isCurrentPlayback(session)) message = "观看进度未能保存：${error.message}"
            }
        }
    }

    fun playerEnded(
        position: Long = 0,
        duration: Long = 0,
        episodeIndex: Int = playingEpisode,
        session: PlaybackSession? = playbackSession
    ) {
        val entry = session?.item ?: return
        if (!isCurrentPlayback(session) || episodeIndex != session.episodeIndex) return
        val eventAt = nextProgressEventAt()
        viewModelScope.launch {
            if (!isCurrentPlayback(session) || !playbackSessions.canPersistStartedCheckpoint(session)) return@launch
            try {
                repo.saveProgress(entry, if (duration > 0) duration else position, episodeIndex, duration, eventAt)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (isCurrentPlayback(session)) message = "最终观看进度未能保存：${error.message}"
            }
            ensureActive()
            if (!isCurrentPlayback(session)) return@launch
            if (episodeIndex + 1 < entry.episodes.size) playEpisode(episodeIndex + 1, EpisodePlaybackAction.RESTART)
            else try {
                repo.setLibraryStatus(entry, LibraryStatus.WATCHED)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (isCurrentPlayback(session)) message = "片库保存失败：${error.message}"
            }
        }
    }

    fun loadChannels(source: LiveSource) {
        channelsJob?.cancel()
        epgJob?.cancel()
        val generation = ++channelsGeneration
        epgGeneration++
        activeLiveSource = source
        activeChannel = null
        channels = emptyList()
        channelsError = ""
        channelsLoading = true
        epgPrograms = emptyList()
        epgError = ""
        epgLoading = false
        updateBusy()
        epgRequestedAt = 0L
        val connection = repo.connectionContext()
        channelsJob = viewModelScope.launch {
            try {
                val loaded = repo.channels(source, connection)
                ensureActive()
                if (generation == channelsGeneration && repo.isCurrentConnection(connection) && activeLiveSource?.url == source.url) channels = loaded
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (generation == channelsGeneration && activeLiveSource?.url == source.url) {
                    // A failed fetch is a recoverable page state, not an empty subscription.
                    channelsError = ConnectionErrors.message(error)
                    connectionError(error, connection)
                }
            } finally {
                if (generation == channelsGeneration) {
                    channelsLoading = false
                    updateBusy()
                }
            }
        }
    }

    fun toggleFavorite() {
        val item = selected ?: return
        viewModelScope.launch {
            runCatching { repo.toggleFavorite(item) }.onSuccess { message = "收藏已更新" }
                .onFailure { message = "收藏未能保存：${it.message}" }
        }
    }

    fun setLibraryStatus(status: LibraryStatus) {
        val item = selected ?: return
        viewModelScope.launch {
            runCatching { repo.setLibraryStatus(item, status) }
                .onSuccess { message = "已加入：${status.title}" }
                .onFailure { message = "片库保存失败：${it.message}" }
        }
    }

    val quarantinedProgressCount: Int get() = repo.library.snapshot.quarantinedProgress.size
    fun hasLibraryStatus(item: MediaItem): Boolean = repo.library.snapshot.records.any {
        MediaDomainMapper.entryId(it.item) == MediaDomainMapper.entryId(item) && it.status != null
    }

    fun removeLibraryStatus() {
        val item = selected ?: return
        viewModelScope.launch {
            try { repo.setLibraryStatus(item, null); message = "已移除片库状态；收藏和观看进度已保留" }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { message = "片库状态未能移除，请重试" }
        }
    }

    /** Called only after the UI confirms deletion of local history and resume positions. */
    fun clearWatchHistory() {
        val clearedAt = nextProgressEventAt()
        viewModelScope.launch {
            try {
                repo.library.clearHistory(clearedAt)
                selected = selected?.copy(positionMs = 0L, lastEpisode = 0, durationMs = 0L)
                resumeCheckpointNotice = ""
                message = "观看记录和续播进度已清空；收藏和片库状态已保留"
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { message = "观看记录未能清空，请重试" }
        }
    }

    fun libraryByStatus(status: LibraryStatus): List<MediaItem> = WorkNavigationProjection.deduplicate(repo.libraryByStatus(status), associations = workAssociations)

    fun favorites() = WorkNavigationProjection.deduplicate(repo.favorites(), associations = workAssociations)
    private var historyCacheVersion = -1
    private var historyCache: List<MediaItem> = emptyList()
    private var continueCacheVersion = -1
    private var continueCache: List<MediaItem> = emptyList()
    private var continueCheckpointCacheVersion = -1
    private var continueCheckpointSourceUrls: Set<String> = emptySet()
    private var continueCheckpointCache: Map<String, ContinueCheckpoint> = emptyMap()
    fun history(): List<MediaItem> {
        if (historyCacheVersion != libraryVersion) {
            historyCache = repo.history().map { it.withoutDoubanHomeBadges() }
            historyCacheVersion = libraryVersion
        }
        return historyCache
    }

    /** Incomplete and unresolved history remains here; only confirmed-complete items are hidden. */
    fun continueWatching(): List<MediaItem> {
        if (continueCacheVersion != libraryVersion) {
            val snapshot = repo.library.snapshot
            val records = snapshot.records.associateBy { MediaDomainMapper.entryId(it.item) }
            continueCache = history().filterNot { item ->
                val record = records[MediaDomainMapper.entryId(item)] ?: return@filterNot false
                snapshot.historyProgress(record.item)?.completed == true
            }
            continueCacheVersion = libraryVersion
        }
        return continueCache
    }

    /** True only when the stored episode checkpoint still belongs to this exact source and episode. */
    fun canResumeContinueWatching(item: MediaItem): Boolean = verifiedContinueCheckpoint(item) != null

    /**
     * Start from the exact current source/episode checkpoint. Returns false without changing page
     * state when any identity, authorization or direct-play check cannot be confirmed.
     */
    fun resumeContinueWatching(item: MediaItem): Boolean {
        val checkpoint = verifiedContinueCheckpoint(item) ?: return false
        invalidateDetailRequests()
        captureHomeOrderForDetail()
        manuallySelectedDetailSourceUrl = null
        if (page != Page.DETAIL && page != Page.PLAYER) section = page
        focusCoordinator.forget("DETAIL:${checkpoint.item.presentationKey}")
        detailSessionKey = checkpoint.item.presentationKey
        detailSourceSeed = emptyList()
        alternatives = emptyList()
        detailLoading = false
        detailError = ""
        resumeCheckpointNotice = ""
        alternativesLoading = false
        alternativesError = ""
        resolutionStatus = ""
        selectedRecommendationReason = ""
        selected = checkpoint.item
        page = Page.DETAIL
        updateBusy()
        playEpisode(checkpoint.episodeIndex, EpisodePlaybackAction.RESUME)
        return page == Page.PLAYER
    }

    private data class ContinueCheckpoint(val item: MediaItem, val episodeIndex: Int)

    private fun verifiedContinueCheckpoint(item: MediaItem): ContinueCheckpoint? {
        if (!authorized) return null
        val snapshot = repo.library.snapshot
        val entryId = MediaDomainMapper.entryId(item)
        val enabledSourceUrls = repo.sources().asSequence().filter { it.enabled }.map { it.url }.toSet()
        if (continueCheckpointCacheVersion != libraryVersion ||
            continueCheckpointSourceUrls != enabledSourceUrls) {
            continueCheckpointCache = buildMap {
                snapshot.records.asSequence().filter { it.historyAt != null }.forEach { record ->
                    val stored = record.item.usableMetadata() ?: return@forEach
                    val storedId = MediaDomainMapper.entryId(stored)
                    if (!CatalogLicensePolicy.isAvailable(stored)) return@forEach
                    val sourceUrl = stored.source?.url ?: return@forEach
                    if (sourceUrl !in enabledSourceUrls) return@forEach
                    val checkpoint = snapshot.historyProgress(stored) ?: return@forEach
                    if (checkpoint.sourceMappingId != storedId || checkpoint.completed || checkpoint.positionMs <= 0L)
                        return@forEach
                    val episodeUrl = stored.episodes.getOrNull(checkpoint.episodeIndex) ?: return@forEach
                    if (!SourceResolutionPolicy.usableUrl(episodeUrl)) return@forEach
                    put(storedId, ContinueCheckpoint(stored, checkpoint.episodeIndex))
                }
            }
            continueCheckpointCacheVersion = libraryVersion
            continueCheckpointSourceUrls = enabledSourceUrls
        }
        val cached = continueCheckpointCache[entryId] ?: return null
        if (MediaDomainMapper.versionId(cached.item) != MediaDomainMapper.versionId(item) ||
            !CatalogLicensePolicy.isAvailable(item)) return null
        val episodeIndex = cached.episodeIndex
        if (episodeIndex !in item.episodes.indices ||
            MediaDomainMapper.episodeIdentity(cached.item, episodeIndex) == null ||
            MediaDomainMapper.episodeIdentity(cached.item, episodeIndex) != MediaDomainMapper.episodeIdentity(item, episodeIndex) ||
            MediaDomainMapper.episodeId(cached.item, episodeIndex) != MediaDomainMapper.episodeId(item, episodeIndex)) return null
        val progress = snapshot.progress(item, episodeIndex) ?: return null
        if (progress.completed || progress.positionMs <= 0L || progress.sourceMappingId != entryId) return null
        return cached
    }

    fun back() {
        cancelPendingRouteRestoration()
        val target = when (page) {
            Page.PLAYER -> playerReturnPage
            Page.DETAIL -> section
            else -> Page.HOME
        }
        if (page == Page.DETAIL || page == Page.PLAYER) detailSourceSeed = emptyList()
        dev.cinematv.diagnostics.DiagnosticLog.verbose("ui.back", fields = mapOf(
            "from" to page.name.lowercase(), "to" to target.name.lowercase()
        ))
        when (page) {
            Page.PLAYER -> { invalidatePlayback(returningToDetail = playerReturnPage == Page.DETAIL); page = playerReturnPage }
            Page.DETAIL -> {
                invalidateDetailRequests()
                invalidatePlayback()
                manuallySelectedDetailSourceUrl = null
                page = section
                if (section == Page.HOME && homeDetailReturnFeatured != null) {
                    homeOrderPinFeatured = homeDetailReturnFeatured.orEmpty()
                    homeOrderPinSeries = homeDetailReturnSeries.orEmpty()
                    featured = orderHomeRows(featured, homeOrderPinFeatured)
                    tvShows = orderHomeRows(tvShows, homeOrderPinSeries)
                    val homeKeys = (featured + tvShows).mapTo(hashSetOf()) { it.presentationKey }
                    if (focused?.presentationKey !in homeKeys)
                        focused = featured.firstOrNull() ?: tvShows.firstOrNull()
                    homeDetailReturnFeatured = null
                    homeDetailReturnSeries = null
                    refreshHomeOnNextEntry = true
                }
            }
            Page.HOME -> Unit
            Page.SETTINGS -> closeSettings()
            else -> navigate(Page.HOME)
        }
    }
}

private data class SearchRebuildResult(
    val hits: List<SearchHit>,
    val remap: Map<String, String>,
    val attribution: String,
    val results: List<MediaItem>,
    val catalogAttribution: String,
    val catalogStatus: String,
)

/** Home discovery is deliberately small: one query, one list, one message. */
data class DiscoveryState(
    val query: String = "",
    val items: List<MediaItem> = emptyList(),
    val loading: Boolean = false,
    val message: String = "",
    val fromCache: Boolean = false
)

internal fun monotonicProgressEventAt(previous: Long, wallNow: Long): Long =
    if (wallNow > previous) wallNow else previous + 1
