package dev.cinematv.data.library

import android.content.Context
import dev.cinematv.data.LibraryStatus
import dev.cinematv.data.MediaDomainMapper
import dev.cinematv.data.usableMetadata
import dev.cinematv.data.MediaItem
import dev.cinematv.domain.EpisodeProgress
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.Callable

/**
 * Durable library with a synchronous, immutable in-memory view. Constructing this object does not
 * read preferences or open SQLite. Await initialize() once before presenting the loaded library,
 * observe snapshots for updates, and launch suspend mutations from a lifecycle-owned scope.
 * Every disk access and JSON decode occurs on the I/O dispatcher, never during a Compose read.
 */
class LocalMediaLibrary(
    private val databaseProvider: () -> CinemaLibraryDatabase,
    private val legacyProvider: () -> LegacyLibraryImport,
    private val now: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO
) {
    constructor(context: Context) : this(
        { CinemaLibraryDatabase.get(context.applicationContext) },
        { LegacyLibraryImport.read(context.applicationContext.getSharedPreferences("cinema_settings", Context.MODE_PRIVATE)) }
    )

    private val mutex = Mutex()
    private val state = MutableStateFlow(LibrarySnapshot())
    val snapshots: StateFlow<LibrarySnapshot> = state.asStateFlow()
    val snapshot: LibrarySnapshot get() = state.value
    private var initialized = false
    private var historyClearedAt: Long = Long.MIN_VALUE
    private val db by lazy(databaseProvider)
    private val dao get() = db.libraryDao()

    suspend fun initialize(): LibraryImportReport = withContext(io) {
        mutex.withLock { initializeLocked() }
    }

    private fun initializeLocked(): LibraryImportReport {
        if (initialized) return LibraryImportReport(false)
        var report = LibraryImportReport(false)
        if (dao.metadata(LEGACY_IMPORT_KEY) == null) {
            // Read/parse everything first. A malformed JSON array cannot create a partial import.
            val legacy = legacyProvider()
            db.runInTransaction {
                // Check inside the transaction too, making multiple repository instances safe.
                if (dao.metadata(LEGACY_IMPORT_KEY) == null) {
                    importLocked(legacy)
                    dao.upsertMetadata(LibraryMetadataEntity(LEGACY_IMPORT_KEY, "complete"))
                    dao.upsertMetadata(LibraryMetadataEntity("legacy_skipped_records", legacy.skippedRecords.toString()))
                    report = LibraryImportReport(true, dao.entries().size, legacy.skippedRecords)
                }
            }
        }
        db.runInTransaction(Callable { reconcileQuarantinedProgressLocked() })
        refreshLocked()
        initialized = true
        return report
    }

    private fun importLocked(legacy: LegacyLibraryImport) {
        val timestamp = now().coerceAtLeast(legacy.history.size.toLong())
        legacy.rawValues.forEach { (key, value) ->
            dao.upsertMetadata(LibraryMetadataEntity("legacy_backup_$key", value))
        }
        legacy.favorites.asReversed().forEach { item ->
            val saved = storeItemLocked(item)
            val existing = entryLocked(saved)
            dao.upsertEntry(existing.copy(favorite = true, updatedAt = timestamp))
        }
        // Legacy arrays were newest first. Process backwards so the newest duplicate wins.
        legacy.statuses.asReversed().forEach { (status, item) ->
            val saved = storeItemLocked(item)
            val existing = entryLocked(saved)
            dao.upsertEntry(existing.copy(
                status = if (status == LibraryStatus.FAVORITE) existing.status else status.name,
                favorite = existing.favorite || status == LibraryStatus.FAVORITE,
                updatedAt = timestamp
            ))
        }
        legacy.history.withIndex().toList().asReversed().forEach { (index, item) ->
            saveProgressLocked(item, item.positionMs, item.lastEpisode, item.durationMs, timestamp - index)
        }
        // Original SharedPreferences values remain untouched as a recovery/rollback source.
    }

    suspend fun setStatus(item: MediaItem, status: LibraryStatus?) = mutate {
        require(item.id.isNotBlank()) { "A library item needs a provider ID" }
        val saved = currentItemOrBootstrapLocked(item)
        val current = entryLocked(saved)
        dao.upsertEntry(current.copy(
            status = if (status == LibraryStatus.FAVORITE) current.status else status?.name,
            favorite = current.favorite || status == LibraryStatus.FAVORITE,
            updatedAt = now()
        ))
    }

    /** Favorite is independent of watching/watched status, so toggling it does not erase a status. */
    suspend fun toggleFavorite(item: MediaItem) = mutate {
        require(item.id.isNotBlank()) { "A favorite needs a provider ID" }
        val saved = currentItemOrBootstrapLocked(item)
        val current = entryLocked(saved)
        dao.upsertEntry(current.copy(favorite = !current.favorite, updatedAt = now()))
    }

    /** Explicit desired state is safe when an IPC acknowledgement is delayed or lost. */
    suspend fun setFavorite(item: MediaItem, favorite: Boolean) = mutate {
        require(item.id.isNotBlank()) { "A favorite needs a provider ID" }
        val saved = currentItemOrBootstrapLocked(item)
        val current = entryLocked(saved)
        if (current.favorite != favorite) {
            dao.upsertEntry(current.copy(favorite = favorite, updatedAt = now()))
        }
    }

    suspend fun saveProgress(item: MediaItem, positionMs: Long, episodeIndex: Int = 0, durationMs: Long = 0L,
        eventAtMs: Long = now()) =
        mutateProgress {
            if (item.id.isNotBlank()) saveProgressLocked(item, positionMs, episodeIndex, durationMs, eventAtMs) else null
        }

    /** Refresh descriptive metadata/episode URLs without changing library flags or viewing history. */
    suspend fun cacheItem(item: MediaItem) = mutate {
        if (item.id.isNotBlank()) {
            val saved = storeItemLocked(item)
            dao.upsertEntry(entryLocked(saved))
        }
    }

    /** First-frame viewing state is conditional and atomic, so explicit user statuses always win. */
    suspend fun markWatchingIfUnclassified(item: MediaItem) = mutate {
        require(item.id.isNotBlank()) { "A watched item needs a provider ID" }
        val saved = currentItemOrBootstrapLocked(item)
        val entry = entryLocked(saved)
        if (entry.status == null) {
            dao.upsertEntry(entry.copy(status = LibraryStatus.WATCHING.name, updatedAt = now()))
        }
    }

    /** Transaction-level compare-and-swap also guards against another library instance/device import. */
    suspend fun associateWork(source: MediaItem, target: MediaItem, season: Int?, revision: String,
        reviewedMembers: List<MediaItem> = listOf(target)) = mutateAssociation {
        val overlay = currentAssociationsLocked(revision)
        fun current(expected: MediaItem): MediaItem {
            val item = dao.source(MediaDomainMapper.entryId(expected))?.itemJson?.let(MediaItemCodec::decode)
                ?.usableMetadata(now()) ?: error("Source is no longer available")
            check(associationEvidence(item) == associationEvidence(expected)) { "Evidence changed; review again" }
            return item
        }
        val reviewedIds = reviewedMembers.map(MediaDomainMapper::entryId)
        check(reviewedIds.size == reviewedIds.toSet().size && reviewedIds.toSet() ==
            overlay.targetEntryIds(MediaDomainMapper.entryId(source), MediaDomainMapper.entryId(target))) {
            "Group membership changed or was not completely reviewed"
        }
        // Group revision alone cannot detect a catalog refresh on another previewed member.
        reviewedMembers.forEach { current(it) }
        val next = overlay.associate(current(source), current(target), season, now())
        dao.upsertMetadata(LibraryMetadataEntity(LocalWorkAssociationCodec.KEY, LocalWorkAssociationCodec.encode(next)))
    }

    suspend fun unlinkWork(sourceId: String, revision: String) = mutateAssociation {
        val next = currentAssociationsLocked(revision).unlink(sourceId)
        dao.upsertMetadata(LibraryMetadataEntity(LocalWorkAssociationCodec.KEY, LocalWorkAssociationCodec.encode(next)))
    }

    suspend fun undoWorkAssociation(revision: String) = mutateAssociation {
        val next = currentAssociationsLocked(revision).undo()
        dao.upsertMetadata(LibraryMetadataEntity(LocalWorkAssociationCodec.KEY, LocalWorkAssociationCodec.encode(next)))
    }

    private suspend fun mutateAssociation(block: () -> Unit) = withContext(io) {
        mutex.withLock {
            initializeLocked()
            // Even a rejected stale writer must reload the winning revision before another review.
            try { db.runInTransaction(block) } finally { refreshLocked() }
        }
    }

    private fun currentAssociationsLocked(revision: String): LocalWorkAssociations =
        LocalWorkAssociationCodec.decode(dao.metadata(LocalWorkAssociationCodec.KEY)).also {
            check(it.writable && it.revision == revision) { "Association changed or uses an unsupported version" }
        }

    suspend fun clearHistory(clearedAtMs: Long = now()) = mutate {
        dao.deleteProgress()
        dao.deleteCheckpointEvidence()
        dao.clearHistory()
        historyClearedAt = maxOf(historyClearedAt, clearedAtMs)
    }

    private suspend fun mutate(block: () -> Unit) = withContext(io) {
        mutex.withLock {
            initializeLocked()
            db.runInTransaction(block)
            refreshLocked()
        }
    }

    private data class ProgressWrite(val entryId: String, val episodeId: String)

    private suspend fun mutateProgress(block: () -> ProgressWrite?) = withContext(io) {
        mutex.withLock {
            initializeLocked()
            val write = db.runInTransaction(Callable { block() })
            if (write != null) refreshProgressLocked(write)
        }
    }

    private fun saveProgressLocked(item: MediaItem, position: Long, index: Int, duration: Long, timestamp: Long): ProgressWrite? {
        // A late player callback is not a catalog refresh. Keep the newer cached playlist,
        // and never manufacture identity by borrowing its URLs/names for a legacy record.
        val current = currentItemOrBootstrapLocked(item)
        val safeIndex = index.coerceAtLeast(0)
        val entry = entryLocked(current)
        val identity = CheckpointIdentity.resolve(item, index, current)
        val episodeId = identity.episodeId
        val old = dao.progress(episodeId)?.toDomain()
        // A queued write captured before a history clear must not resurrect cleared progress,
        // and an older event must not overwrite a newer position for the same episode.
        if (timestamp < historyClearedAt) return null
        if (old != null && timestamp < old.updatedAt) return null
        val evidenceKey = "checkpoint_evidence:$episodeId"
        if (dao.metadata(evidenceKey) == null)
            dao.upsertMetadata(LibraryMetadataEntity(evidenceKey, MediaItemCodec.encode(item)))
        val progress = EpisodeProgress.record(episodeId, entry.sourceMappingId, safeIndex, position, duration, timestamp, old)
        dao.upsertProgress(EpisodeProgressEntity(progress.episodeId, progress.sourceMappingId,
            progress.episodeIndex, progress.positionMs, progress.durationMs, progress.updatedAt))
        // Keep an archival episode row without replacing a current episode's rotated URL.
        if (identity.currentIndex == null) {
            dao.upsertEpisodes(listOf(EpisodeEntity(episodeId, MediaDomainMapper.seasonId(item),
                entry.sourceMappingId, safeIndex, item.episodeNames.getOrNull(index) ?: "第${safeIndex + 1}集",
                item.episodes.getOrNull(index).orEmpty())))
        }
        val historyWins = entry.historyAt == null || timestamp >= entry.historyAt
        dao.upsertEntry(
            if (historyWins) entry.copy(historyAt = timestamp, lastEpisodeIndex = identity.currentIndex ?: -1,
                updatedAt = maxOf(entry.updatedAt, timestamp))
            else entry.copy(updatedAt = maxOf(entry.updatedAt, timestamp))
        )
        return ProgressWrite(entry.sourceMappingId, episodeId)
    }

    /** Flag/progress writes do not carry catalog authority, including delayed player callbacks. */
    private fun currentItemOrBootstrapLocked(item: MediaItem): MediaItem =
        dao.source(MediaDomainMapper.entryId(item))?.itemJson?.let(MediaItemCodec::decode)
            ?: storeItemLocked(item)

    private fun entryLocked(item: MediaItem): LibraryEntryEntity {
        val key = MediaDomainMapper.entryId(item)
        return dao.entry(key) ?: LibraryEntryEntity(key)
    }

    private fun storeItemLocked(incoming: MediaItem): MediaItem {
        val previous = dao.source(MediaDomainMapper.entryId(incoming))?.itemJson?.let(MediaItemCodec::decode)
        val item = if (previous == null) incoming else MediaSnapshotMerger.merge(previous, incoming, now())
        if (previous != null) {
            // Preserve one original evidence snapshot per checkpoint, not every URL refresh.
            dao.progressForSource(MediaDomainMapper.entryId(previous)).forEach { checkpoint ->
                val key = "checkpoint_evidence:${checkpoint.episodeId}"
                if (dao.metadata(key) == null)
                    dao.upsertMetadata(LibraryMetadataEntity(key, MediaItemCodec.encode(previous)))
            }
            val pairings = if (incoming.playlistKnown || incoming.episodes.isNotEmpty()) {
                EpisodeCheckpointReconciler.pair(previous, item)
            } else emptyMap()
            for ((oldIndex, newIndex) in pairings) {
                val oldId = MediaDomainMapper.episodeId(previous, oldIndex)
                val newId = MediaDomainMapper.episodeId(item, newIndex)
                if (oldId != newId) migrateProgressLocked(oldId, newId, item, newIndex)
            }
            val entry = dao.entry(MediaDomainMapper.entryId(item))
            if (entry?.historyAt != null) {
                val oldIndex = entry.lastEpisodeIndex
                val oldId = if (oldIndex in previous.episodes.indices) {
                    MediaDomainMapper.episodeIdentity(previous, oldIndex)?.let { MediaDomainMapper.episodeId(previous, oldIndex) }
                } else null
                val identityFallback = oldId?.let { id ->
                    item.episodes.indices.firstOrNull { index ->
                        MediaDomainMapper.episodeIdentity(item, index) != null &&
                            MediaDomainMapper.episodeId(item, index) == id
                    }
                }
                // -1 is an explicit unresolved last episode; never substitute episode zero.
                // Metadata-only refreshes keep the merged playlist, so exact identity fallback
                // preserves the current episode; URL rotation uses the reconciled pairing.
                dao.upsertEntry(entry.copy(lastEpisodeIndex = pairings[oldIndex] ?: identityFallback ?: -1))
            }
        }
        val graph = MediaDomainMapper.map(item)
        dao.upsertWork(WorkEntity(graph.work.id, graph.work.title, graph.work.kind.name, graph.work.year))
        dao.upsertSeason(SeasonEntity(graph.season.id, graph.season.workId, graph.season.number, graph.season.title))
        dao.upsertSource(SourceMappingEntity(graph.source.id, graph.source.workId, graph.source.sourceId,
            graph.source.sourceName, graph.source.sourceUrl, graph.source.providerItemId, MediaItemCodec.encode(item)))
        if (graph.episodes.isNotEmpty()) dao.upsertEpisodes(graph.episodes.map {
            EpisodeEntity(it.id, it.seasonId, it.sourceMappingId, it.index, it.title, it.playbackUrl)
        })
        return item
    }

    private fun migrateProgressLocked(oldId: String, newId: String, current: MediaItem, newIndex: Int) {
        val old = dao.progress(oldId)?.toDomain() ?: return
        val existing = dao.progress(newId)?.toDomain()
        val oldWins = existing == null || old.updatedAt > existing.updatedAt
        val winner = if (oldWins) old.copy(episodeId = newId, episodeIndex = newIndex)
            else existing!!.copy(episodeIndex = newIndex)
        val loser = if (oldWins) existing else old
        val duration = if (winner.durationMs == 0L && (loser?.durationMs ?: 0L) > 0L) loser!!.durationMs else winner.durationMs
        dao.upsertProgress(EpisodeProgressEntity(newId, winner.sourceMappingId, newIndex,
            winner.positionMs, duration, winner.updatedAt))
        if (oldId != newId) {
            val oldEvidence = "checkpoint_evidence:$oldId"
            val newEvidence = "checkpoint_evidence:$newId"
            if (dao.metadata(newEvidence) == null) {
                dao.metadata(oldEvidence)?.let { dao.upsertMetadata(LibraryMetadataEntity(newEvidence, it)) }
            }
            dao.deleteMetadata(oldEvidence)
            dao.deleteEpisode(oldId)
        }
        if (oldId != newId) dao.deleteProgress(oldId)
    }

    /**
     * Recover checkpoints left quarantined by URL rotation before this reconciler existed.
     * Uses only the original evidence snapshot attached to each checkpoint; legacy opaque
     * checkpoints without evidence stay untouched for manual review.
     */
    private fun reconcileQuarantinedProgressLocked() {
        val currentBySource = dao.sources().associate { it.id to MediaItemCodec.decode(it.itemJson) }
        val activeIds = currentBySource.values.flatMap { item ->
            item.episodes.indices.mapNotNull { index ->
                MediaDomainMapper.episodeIdentity(item, index)?.let { MediaDomainMapper.episodeId(item, index) }
            }
        }.toSet()
        for (progress in dao.progressRecords()) {
            val episodeId = progress.episodeId
            if (episodeId in activeIds) continue
            val current = currentBySource[progress.sourceMappingId] ?: continue
            val evidenceText = dao.metadata("checkpoint_evidence:$episodeId") ?: continue
            val evidence = runCatching { MediaItemCodec.decode(evidenceText) }.getOrNull() ?: continue
            if (progress.episodeIndex !in evidence.episodes.indices) continue
            if (MediaDomainMapper.episodeId(evidence, progress.episodeIndex) != episodeId) continue
            val pairings = EpisodeCheckpointReconciler.pair(evidence, current)
            val newIndex = pairings[progress.episodeIndex] ?: continue
            val newId = MediaDomainMapper.episodeId(current, newIndex)
            if (newId == episodeId) continue
            migrateProgressLocked(episodeId, newId, current, newIndex)
            val entry = dao.entry(progress.sourceMappingId)
            if (entry?.historyAt != null && entry.lastEpisodeIndex == progress.episodeIndex) {
                val currentIdAtHistory = current.episodes.indices.firstOrNull { it == entry.lastEpisodeIndex }?.let { index ->
                    MediaDomainMapper.episodeIdentity(current, index)?.let { MediaDomainMapper.episodeId(current, index) }
                }
                if (currentIdAtHistory != episodeId) dao.upsertEntry(entry.copy(lastEpisodeIndex = newIndex))
            }
        }
    }

    private fun refreshLocked() {
        state.value = db.runInTransaction(Callable {
            val items = dao.sources().associate { it.id to MediaItemCodec.decode(it.itemJson) }
            val progress = dao.progressRecords().associate { it.episodeId to it.toDomain() }
            val records = dao.entries().mapNotNull { entry ->
                val item = items[entry.sourceMappingId] ?: return@mapNotNull null
                val last = if (entry.historyAt != null)
                    item.episodes.indices.firstOrNull { it == entry.lastEpisodeIndex &&
                        MediaDomainMapper.episodeIdentity(item, it) != null }?.let {
                        progress[MediaDomainMapper.episodeId(item, it)]?.copy(episodeIndex = it)
                    } else null
                val state = entry.status?.let { runCatching { LibraryStatus.valueOf(it) }.getOrNull() }
                LibraryRecord(item.copy(positionMs = last?.positionMs ?: 0,
                    durationMs = last?.durationMs ?: 0, lastEpisode = last?.episodeIndex ?: -1),
                    state, entry.favorite, entry.updatedAt, entry.historyAt)
            }
            LibrarySnapshot(ready = true, records = records, episodeProgress = progress,
                associations = LocalWorkAssociationCodec.decode(dao.metadata(LocalWorkAssociationCodec.KEY)))
        })
    }

    private fun progressSnapshotLocked(previous: LibrarySnapshot, write: ProgressWrite): LibrarySnapshot? {
        val entry = dao.entry(write.entryId) ?: return null
        val source = dao.source(write.entryId)?.itemJson?.let(MediaItemCodec::decode) ?: return null
        val progress = dao.progress(write.episodeId)?.toDomain() ?: return null
        val index = entry.lastEpisodeIndex
        val last = if (entry.historyAt != null && index in source.episodes.indices &&
            MediaDomainMapper.episodeIdentity(source, index) != null) {
            val lastId = MediaDomainMapper.episodeId(source, index)
            val lastProgress = if (lastId == write.episodeId) progress else dao.progress(lastId)?.toDomain()
            lastProgress?.copy(episodeIndex = index)
        } else {
            null
        }
        val item = source.copy(
            positionMs = last?.positionMs ?: 0L,
            durationMs = last?.durationMs ?: 0L,
            lastEpisode = last?.episodeIndex ?: -1,
        )
        val status = entry.status?.let { runCatching { LibraryStatus.valueOf(it) }.getOrNull() }
        val record = LibraryRecord(item, status, entry.favorite, entry.updatedAt, entry.historyAt)
        return previous.withProgress(write.entryId, record, progress)
    }

    private fun refreshProgressLocked(write: ProgressWrite) {
        val previous = state.value
        if (!previous.ready) {
            refreshLocked()
            return
        }
        val next = db.runInTransaction(Callable { progressSnapshotLocked(previous, write) })
        if (next == null) {
            refreshLocked()
            return
        }
        state.value = next
    }

    companion object {
        const val LEGACY_IMPORT_KEY = "shared_preferences_import_v1"


    }
}

private fun EpisodeProgressEntity.toDomain() = EpisodeProgress(episodeId, sourceMappingId,
    episodeIndex, positionMs, durationMs, updatedAt)
