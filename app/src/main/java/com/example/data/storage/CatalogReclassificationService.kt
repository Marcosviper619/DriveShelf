package com.example.data.storage

import com.example.data.local.DriveShelfDatabase
import com.example.data.local.SettingsRepository
import com.example.data.local.dao.ClassificationUpdateRow
import com.example.data.local.entity.FolderEntity
import com.example.data.sync.DriveSyncEngine
import com.example.domain.model.MediaCategory
import com.example.domain.model.MetadataStatus
import com.example.domain.util.BookGenreNormalizer
import com.example.domain.util.GenreClassifier
import com.example.domain.util.PublisherNormalizer
import com.example.domain.util.SeriesFranchiseResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.Locale

/**
 * Safely reclassifies existing Room items and repairs missing folder-tree links in batches of 500
 * without ever erasing API synopses, covers, page counts, ratings, local downloads, or `isFavorite`.
 *
 * Runs:
 * - Automatically once after an app update (controlled by [CURRENT_RULES_VERSION] in DataStore).
 * - Automatically at the end of every Drive Sync / Delta Sync so new files and folder structures
 *   immediately receive accurate multi-series franchises, clean genres, publishers, and folder links.
 */
class CatalogReclassificationService(
    private val databaseProvider: () -> DriveShelfDatabase,
    private val settingsRepository: SettingsRepository
) {
    companion object {
        const val CURRENT_RULES_VERSION = 2
        private const val PAGE_SIZE = 500
    }

    private val mutex = Mutex()

    suspend fun reclassifyIfNeeded(): Boolean = withContext(Dispatchers.IO) {
        val currentVersion = settingsRepository.getSnapshot().catalogRulesVersion
        if (currentVersion >= CURRENT_RULES_VERSION) return@withContext false
        val ran = reclassifyAndRepairAll()
        if (ran) {
            settingsRepository.setCatalogRulesVersion(CURRENT_RULES_VERSION)
        }
        ran
    }

    suspend fun reclassifyAndRepairAll(): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val db = databaseProvider()
                val rootFolderDao = db.rootFolderDao()
                val folderDao = db.folderDao()
                val seriesDao = db.seriesDao()
                val mediaItemDao = db.mediaItemDao()

                val rootsById = rootFolderDao.getAll().associateBy { it.driveFolderId }
                val existingFoldersById = folderDao.getAllFolders().associateBy { it.folderId }.toMutableMap()
                val existingFoldersByPath = mutableMapOf<String, FolderEntity>()
                existingFoldersById.values.forEach { folder ->
                    existingFoldersByPath[folderPathKey(folder.rootFolderId, folder.fullPath)] = folder
                }

                // Ensure every configured root folder has a row in `folders`
                val foldersToUpsert = linkedMapOf<String, FolderEntity>()
                rootsById.values.forEach { root ->
                    if (!existingFoldersById.containsKey(root.driveFolderId)) {
                        val rootEntity = FolderEntity(
                            folderId = root.driveFolderId,
                            parentFolderId = null,
                            rootFolderId = root.driveFolderId,
                            name = root.name,
                            fullPath = root.name,
                            category = root.category,
                            seriesId = null
                        )
                        existingFoldersById[root.driveFolderId] = rootEntity
                        existingFoldersByPath[folderPathKey(root.driveFolderId, root.name)] = rootEntity
                        foldersToUpsert[root.driveFolderId] = rootEntity
                    }
                }

                // Reconcile FolderEntity categories using exact DriveHierarchyParser rules
                existingFoldersById.values.toList().forEach { folder ->
                    val root = rootsById[folder.rootFolderId] ?: return@forEach
                    val effectiveFolderCategory = com.example.domain.util.DriveHierarchyParser.resolveEffectiveCategory(
                        rootCategory = root.category,
                        folderPath = folder.fullPath
                    )
                    if (folder.category != effectiveFolderCategory) {
                        val updatedFolder = folder.copy(category = effectiveFolderCategory)
                        existingFoldersById[folder.folderId] = updatedFolder
                        existingFoldersByPath[folderPathKey(folder.rootFolderId, folder.fullPath)] = updatedFolder
                        foldersToUpsert[folder.folderId] = updatedFolder
                    }
                }

                // 1. Pre-compute multi-series parent folder paths across the entire library
                val rawPaths = mediaItemDao.getAllDistinctPaths()
                val normalizedFolderPaths = rawPaths.mapNotNull { raw ->
                    val cleaned = if (raw.contains('.')) {
                        val lastSeg = raw.substringAfterLast('/')
                        if (lastSeg.contains('.') && lastSeg.substringAfterLast('.').length in 2..5) {
                            com.example.domain.util.DriveHierarchyParser.extractFolderPathFromDrivePath(raw)
                        } else {
                            raw.trim().trim('/')
                        }
                    } else {
                        raw.trim().trim('/')
                    }
                    cleaned.takeIf { it.isNotBlank() }
                }
                val multiSeriesParentPaths =
                    com.example.domain.util.DriveHierarchyParser.computeMultiSeriesParentPaths(normalizedFolderPaths)

                // 2. Load validated Comic Vine / Manual series titles
                val enrichedSeries = seriesDao.getAllEnrichedSeries()
                val enrichedSeriesById = enrichedSeries.associateBy { it.seriesId }
                val enrichedSeriesByFolderId = enrichedSeries.associateBy { it.folderId }

                // 3. Page through all media_items (500/page) to repair folder chains and reclassify metadata
                val updates = mutableListOf<ClassificationUpdateRow>()
                var offset = 0
                while (true) {
                    val page = mediaItemDao.getAllItemsPage(limit = PAGE_SIZE, offset = offset)
                    if (page.isEmpty()) break

                    for (item in page) {
                        val root = rootsById[item.rootFolderId]
                        val resolvedFolderPath = item.folderPath
                            ?.trim()
                            ?.trim('/')
                            ?.takeIf { it.isNotBlank() }
                            ?: com.example.domain.util.DriveHierarchyParser.extractFolderPathFromDrivePath(item.drivePath)
                                .ifBlank { root?.name.orEmpty() }

                        val rootCategory = root?.category ?: item.category
                        val effectiveCategory = com.example.domain.util.DriveHierarchyParser.resolveEffectiveCategory(
                            rootCategory = rootCategory,
                            folderPath = resolvedFolderPath
                        )

                        // Repair missing intermediate FolderEntity rows so "Pastas do Drive" can always navigate
                        // through every depth level immediately, even before a full rescan runs.
                        if (root != null && resolvedFolderPath.isNotBlank()) {
                            repairFolderChainForItem(
                                rootId = root.driveFolderId,
                                rootName = root.name,
                                category = effectiveCategory,
                                leafFolderId = item.parentFolderId,
                                folderPath = resolvedFolderPath,
                                foldersById = existingFoldersById,
                                foldersByPath = existingFoldersByPath,
                                outUpserts = foldersToUpsert
                            )
                        }

                        // Skip polluting series/franchise for any legacy file inside an ignored folder
                        val pathSegments = resolvedFolderPath.split('/').filter { it.isNotBlank() }
                        val inIgnoredFolder = pathSegments.any { DriveSyncEngine.isIgnoredFolderName(it) }

                        val validatedApiSeries = (item.seriesId?.let { enrichedSeriesById[it] }
                            ?: enrichedSeriesByFolderId[item.parentFolderId])
                            ?.title
                            ?.takeIf { it.isNotBlank() }

                        val parsedHierarchy = if (inIgnoredFolder) {
                            com.example.domain.util.ParsedHierarchy(
                                effectiveCategory = effectiveCategory,
                                folderPath = resolvedFolderPath,
                                seriesName = "",
                                franchiseName = null,
                                inferredPublisher = ""
                            )
                        } else {
                            com.example.domain.util.DriveHierarchyParser.resolve(
                                folderPath = resolvedFolderPath,
                                fileName = item.fileName,
                                rootCategory = rootCategory,
                                apiValidatedSeriesName = validatedApiSeries,
                                multiSeriesParentPaths = multiSeriesParentPaths
                            )
                        }

                        // Authoritative publisher resolution: explicit folder publisher beats wrong title/API guesses
                        val resolvedPublisher = when (effectiveCategory) {
                            MediaCategory.QUADRINHOS -> {
                                PublisherNormalizer.resolveAuthoritativeComicPublisher(
                                    existingPublisher = item.publisher,
                                    ancestorFolderPath = resolvedFolderPath,
                                    isManual = item.metadataStatus == MetadataStatus.MANUAL
                                )
                            }
                            MediaCategory.LIVROS -> PublisherNormalizer.normalize(item.publisher)
                            MediaCategory.REVISTAS -> {
                                val normalized = PublisherNormalizer.normalize(item.publisher)
                                if (normalized.equals("MAD", ignoreCase = true)) "MAD" else normalized
                            }
                        }

                        // Closed-list Genre Normalization (never guesses genres for PENDING books)
                        val resolvedGenre = when (effectiveCategory) {
                            MediaCategory.LIVROS -> {
                                if (item.metadataStatus == MetadataStatus.PENDING) {
                                    ""
                                } else {
                                    BookGenreNormalizer.normalize(
                                        item.genres.ifBlank { item.normalizedGenre }
                                    )
                                }
                            }
                            MediaCategory.QUADRINHOS -> {
                                if (item.metadataStatus == MetadataStatus.FOUND ||
                                    item.metadataStatus == MetadataStatus.MANUAL
                                ) {
                                    GenreClassifier.classifyComicFromApi(
                                        publisher = resolvedPublisher,
                                        apiGenres = item.genres,
                                        seriesDescription = item.synopsis,
                                        ancestorFolderPath = resolvedFolderPath
                                    )
                                } else {
                                    GenreClassifier.classifyOfflineFromFolderPath(
                                        ancestorFolderPath = resolvedFolderPath,
                                        category = MediaCategory.QUADRINHOS
                                    )
                                }
                            }
                            MediaCategory.REVISTAS -> {
                                if (item.metadataStatus == MetadataStatus.MANUAL && item.genres.isNotBlank()) {
                                    GenreClassifier.classifyManual(
                                        genres = item.genres,
                                        publisher = resolvedPublisher,
                                        ancestorFolderPath = resolvedFolderPath,
                                        category = MediaCategory.REVISTAS
                                    )
                                } else {
                                    GenreClassifier.classifyOfflineFromFolderPath(
                                        ancestorFolderPath = resolvedFolderPath,
                                        category = MediaCategory.REVISTAS
                                    )
                                }
                            }
                        }

                        val newFolderPath = resolvedFolderPath.takeIf { it.isNotBlank() }
                        val changed = item.category != effectiveCategory ||
                            item.folderPath != newFolderPath ||
                            item.seriesGroupName != parsedHierarchy.seriesName ||
                            item.franchiseName != parsedHierarchy.franchiseName ||
                            item.publisher != resolvedPublisher ||
                            item.normalizedGenre != resolvedGenre

                        if (changed) {
                            updates.add(
                                ClassificationUpdateRow(
                                    driveFileId = item.driveFileId,
                                    category = effectiveCategory,
                                    folderPath = newFolderPath,
                                    seriesGroupName = parsedHierarchy.seriesName,
                                    franchiseName = parsedHierarchy.franchiseName,
                                    publisher = resolvedPublisher,
                                    normalizedGenre = resolvedGenre
                                )
                            )
                        }
                    }

                    if (updates.size >= PAGE_SIZE) {
                        mediaItemDao.updateClassificationBatch(updates)
                        updates.clear()
                    }
                    offset += page.size
                }

                if (updates.isNotEmpty()) {
                    mediaItemDao.updateClassificationBatch(updates)
                    updates.clear()
                }
                if (foldersToUpsert.isNotEmpty()) {
                    folderDao.upsertFoldersChunked(foldersToUpsert.values.toList())
                }

                mediaItemDao.recalculateFolderItemCounts()
                true
            }.getOrDefault(false)
        }
    }

    private fun repairFolderChainForItem(
        rootId: String,
        rootName: String,
        category: MediaCategory,
        leafFolderId: String,
        folderPath: String,
        foldersById: MutableMap<String, FolderEntity>,
        foldersByPath: MutableMap<String, FolderEntity>,
        outUpserts: LinkedHashMap<String, FolderEntity>
    ) {
        if (leafFolderId.isBlank() || leafFolderId == rootId) return

        val rawSegments = folderPath.split('/').map { it.trim() }.filter { it.isNotBlank() }
        if (rawSegments.isEmpty()) return

        // Strip root name prefix if present
        val relativeSegments = if (rawSegments.first().equals(rootName.trim(), ignoreCase = true)) {
            rawSegments.drop(1)
        } else {
            rawSegments
        }
        if (relativeSegments.isEmpty()) return

        // Fast check: if leaf folder already exists and its ancestor chain reaches rootId, no repair needed
        val existingLeaf = foldersById[leafFolderId]
        if (existingLeaf != null && chainReachesRoot(existingLeaf, rootId, foldersById)) {
            return
        }

        var currentParentId = rootId
        var currentFullPath = rootName
        val lastIdx = relativeSegments.lastIndex

        relativeSegments.forEachIndexed { idx, segName ->
            if (DriveSyncEngine.isIgnoredFolderName(segName)) return
            currentFullPath = "$currentFullPath/$segName"
            val isLeaf = idx == lastIdx
            val pathKey = folderPathKey(rootId, currentFullPath)

            val existing = if (isLeaf) {
                foldersById[leafFolderId] ?: foldersByPath[pathKey]
            } else {
                foldersByPath[pathKey]
            }

            if (existing != null) {
                // If existing folder has an orphaned parentFolderId, relink it to currentParentId
                val parentMissing = existing.parentFolderId != null &&
                    !foldersById.containsKey(existing.parentFolderId)
                if (parentMissing) {
                    val repaired = existing.copy(parentFolderId = currentParentId)
                    foldersById[repaired.folderId] = repaired
                    foldersByPath[pathKey] = repaired
                    outUpserts[repaired.folderId] = repaired
                }
                currentParentId = existing.folderId
            } else {
                val newId = if (isLeaf) leafFolderId else syntheticFolderId(rootId, currentFullPath)
                val seriesId = if (category == MediaCategory.QUADRINHOS || category == MediaCategory.REVISTAS) {
                    "series_$newId"
                } else {
                    null
                }
                val created = FolderEntity(
                    folderId = newId,
                    parentFolderId = currentParentId,
                    rootFolderId = rootId,
                    name = segName,
                    fullPath = currentFullPath,
                    category = category,
                    seriesId = seriesId
                )
                foldersById[newId] = created
                foldersByPath[pathKey] = created
                outUpserts[newId] = created
                currentParentId = newId
            }
        }
    }

    private fun chainReachesRoot(
        start: FolderEntity,
        rootId: String,
        foldersById: Map<String, FolderEntity>
    ): Boolean {
        var cursor: FolderEntity? = start
        var hops = 0
        while (cursor != null && hops < 32) {
            if (cursor.folderId == rootId) return true
            val parentId = cursor.parentFolderId ?: return false
            if (parentId == rootId) return true
            cursor = foldersById[parentId]
            hops++
        }
        return false
    }

    private fun folderPathKey(rootId: String, fullPath: String): String {
        return "$rootId|${fullPath.trim().lowercase(Locale.ROOT)}"
    }

    private fun syntheticFolderId(rootId: String, fullPath: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$rootId|$fullPath".toByteArray(Charsets.UTF_8))
        val hex = digest.take(10).joinToString("") { "%02x".format(it) }
        return "synth_$hex"
    }
}
