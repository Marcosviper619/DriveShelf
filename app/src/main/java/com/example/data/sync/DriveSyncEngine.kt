package com.example.data.sync

import com.example.data.local.SettingsRepository
import com.example.data.local.dao.DriveFileSyncPayload
import com.example.data.local.dao.FolderDao
import com.example.data.local.dao.MediaItemDao
import com.example.data.local.dao.RootFolderDao
import com.example.data.local.dao.SeriesDao
import com.example.data.local.dao.SyncCheckpointDao
import com.example.data.local.entity.FolderEntity
import com.example.data.local.entity.RootFolderEntity
import com.example.data.local.entity.SeriesEntity
import com.example.data.local.entity.SyncCheckpointEntity
import com.example.data.remote.drive.DriveApiService
import com.example.data.remote.drive.DriveFileDto
import com.example.data.storage.CatalogReclassificationService
import com.example.data.storage.MetadataCatalogManager
import com.example.domain.model.MediaCategory
import com.example.domain.model.MetadataStatus
import com.example.domain.model.SupportedFormats
import com.example.domain.util.DriveHierarchyParser
import com.example.domain.util.FilenameParser
import com.example.domain.util.GenreClassifier
import com.example.domain.util.PublisherNormalizer
import com.example.domain.util.SeriesFranchiseResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import retrofit2.HttpException
import java.text.Normalizer
import java.time.Instant
import java.util.Locale

data class SyncProgress(
    val phaseLabel: String,
    val foldersScanned: Int,
    val filesIndexed: Int
)

data class SyncSummary(
    val foldersScanned: Int,
    val filesIndexed: Int,
    val wasDeltaSync: Boolean
)

/**
 * High-performance Google Drive v3 sync engine built for 50,000+ file libraries:
 * - Groups at most MAX_PARENTS_PER_BATCH = 15 parent IDs per Drive API query (avoids HTTP 400/414).
 * - Uses pageSize=1000 and minimal fields mask.
 * - Persists SyncCheckpointEntity after every batch/page so drops resume seamlessly.
 * - Writes into Room in chunked(500) transactions without overwriting enriched metadata or downloads.
 * - Stores global startPageToken in DataStore for fast changes.list Delta Sync, running initial scan
 *   only for newly added root folders (needsInitialScan = true) or explicit full reindex.
 */
class DriveSyncEngine(
    private val driveApi: DriveApiService,
    private val rootFolderDao: RootFolderDao,
    private val folderDao: FolderDao,
    private val seriesDao: SeriesDao,
    private val mediaItemDao: MediaItemDao,
    private val checkpointDao: SyncCheckpointDao,
    private val settingsRepository: SettingsRepository,
    private val metadataCatalogManager: MetadataCatalogManager,
    private val catalogReclassificationService: CatalogReclassificationService
) {
    companion object {
        const val MAX_PARENTS_PER_BATCH = 15
        const val COVERS_FOLDER_NAME = "_DriveShelf_Capas"
        private const val PAGE_SIZE = 1000
        private const val MAX_RETRIES = 4

        val IGNORED_FOLDER_NAMES = setOf(
            "00_lixo_quadrinhos",
            "todos livros",
            "wallpapers kindle",
            "teste calibre",
            "_driveshelf_capas"
        )

        private val COMIC_NAME_KEYWORDS = setOf(
            "QUADRINHO",
            "QUADRINHOS",
            "HQ",
            "HQS",
            "COMIC",
            "COMICS",
            "GIBI",
            "GIBIS",
            "MANGA",
            "MANGAS"
        )

        private val MAGAZINE_NAME_KEYWORDS = setOf(
            "REVISTA",
            "REVISTAS",
            "MAGAZINE",
            "MAGAZINES"
        )

        private val BOOK_NAME_KEYWORDS = setOf(
            "LIVRO",
            "LIVROS",
            "EBOOK",
            "EBOOKS",
            "BOOK",
            "BOOKS"
        )

        fun isIgnoredFolderName(name: String): Boolean {
            val normalized = name.trim().lowercase(Locale.ROOT)
            return normalized in IGNORED_FOLDER_NAMES
        }

        /**
         * Classifies a folder name or path automatically when no explicit RootFolderEntity category
         * is configured. Always checks comic keywords ("quadrinho", "hq", "comic", etc.) BEFORE
         * "revista", so folders like "Quadrinhos e Revistas" or "Revistas e Quadrinhos" always
         * resolve to [MediaCategory.QUADRINHOS].
         */
        fun classifyCategoryByNameOrPath(
            nameOrPath: String,
            fallback: MediaCategory = MediaCategory.LIVROS
        ): MediaCategory {
            val noAccentsUpper = Normalizer.normalize(nameOrPath, Normalizer.Form.NFD)
                .replace(Regex("\\p{Mn}+"), "")
                .uppercase(Locale.ROOT)
            val tokens = noAccentsUpper.split(Regex("[^A-Z0-9]+")).filter { it.isNotBlank() }

            if (tokens.any { it in COMIC_NAME_KEYWORDS } ||
                noAccentsUpper.contains("QUADRINHO") ||
                noAccentsUpper.contains("COMIC")
            ) {
                return MediaCategory.QUADRINHOS
            }
            if (tokens.any { it in MAGAZINE_NAME_KEYWORDS } ||
                noAccentsUpper.contains("REVISTA") ||
                noAccentsUpper.contains("MAGAZINE")
            ) {
                return MediaCategory.REVISTAS
            }
            if (tokens.any { it in BOOK_NAME_KEYWORDS }) {
                return MediaCategory.LIVROS
            }
            return fallback
        }

        /**
         * Delegates to [DriveHierarchyParser.resolveEffectiveCategory] for exact COMIC vs MAGAZINE vs BOOK
         * separation while respecting the configured [RootFolderEntity] category.
         */
        fun resolveEffectiveCategory(rootCategory: MediaCategory, ancestorPath: String): MediaCategory {
            return DriveHierarchyParser.resolveEffectiveCategory(rootCategory, ancestorPath)
        }
    }

    suspend fun sync(
        fullReindex: Boolean = false,
        onProgress: suspend (SyncProgress) -> Unit
    ): SyncSummary {
        val roots = rootFolderDao.getAll()
        if (roots.isEmpty()) {
            return SyncSummary(0, 0, wasDeltaSync = false)
        }

        if (fullReindex) {
            checkpointDao.clearCheckpoint()
            settingsRepository.setDriveStartPageToken(null)
            rootFolderDao.markAllForFullRescan()
        }

        var checkpoint = checkpointDao.getCheckpoint()?.takeIf { it.isActive }
        var totalFoldersScanned = checkpoint?.foldersScanned ?: 0
        var totalFilesIndexed = checkpoint?.filesIndexed ?: 0

        val currentGlobalToken = settingsRepository.getSnapshot().driveStartPageToken

        // Capture a fresh startPageToken BEFORE any initial scan so changes occurring during
        // a massive 50k scan are picked up cleanly on the next incremental sync.
        val tokenToSaveAfterInitial: String? = if (currentGlobalToken.isNullOrBlank()) {
            onProgress(SyncProgress("Preparando token incremental…", totalFoldersScanned, totalFilesIndexed))
            executeWithBackoff { driveApi.getStartPageToken() }.startPageToken
        } else {
            null
        }

        // 1. Run initial scan ONLY for roots that need it (all roots on first sync, or newly added roots)
        val rootsNeedingScan = rootFolderDao.getPendingInitialScan()
        val orderedRootsToScan = if (checkpoint?.activeRootFolderId != null) {
            val activeId = checkpoint.activeRootFolderId
            val active = rootsNeedingScan.firstOrNull { it.driveFolderId == activeId }
            val others = rootsNeedingScan.filterNot { it.driveFolderId == activeId }
            listOfNotNull(active) + others
        } else {
            rootsNeedingScan
        }

        for (root in orderedRootsToScan) {
            currentCoroutineContext().ensureActive()
            val resumeForThisRoot = checkpoint?.takeIf { it.activeRootFolderId == root.driveFolderId }
            val rootResult = scanRootFolder(
                root = root,
                resumeCheckpoint = resumeForThisRoot,
                initialFoldersScanned = totalFoldersScanned,
                initialFilesIndexed = totalFilesIndexed,
                onProgress = onProgress
            )
            totalFoldersScanned = rootResult.first
            totalFilesIndexed = rootResult.second
            checkpoint = null
            rootFolderDao.updateScanState(
                driveFolderId = root.driveFolderId,
                needsScan = false,
                syncedAt = System.currentTimeMillis()
            )
            checkpointDao.clearCheckpoint()
        }

        if (tokenToSaveAfterInitial != null) {
            settingsRepository.setDriveStartPageToken(tokenToSaveAfterInitial)
        }

        // 2. If we already had a global startPageToken before this run, apply incremental Delta Sync
        val ranDeltaSync = if (!currentGlobalToken.isNullOrBlank()) {
            val deltaResult = runDeltaSync(
                startPageToken = currentGlobalToken,
                initialFoldersScanned = totalFoldersScanned,
                initialFilesIndexed = totalFilesIndexed,
                onProgress = onProgress
            )
            totalFoldersScanned = deltaResult.first
            totalFilesIndexed = deltaResult.second
            true
        } else {
            false
        }

        // 3. Index custom thumbnails from `_DriveShelf_Capas` folder if present in user's Drive
        syncDriveShelfCoversFolder(
            foldersScanned = totalFoldersScanned,
            filesIndexed = totalFilesIndexed,
            onProgress = onProgress
        )

        onProgress(SyncProgress("Organizando gêneros, franquias e pastas…", totalFoldersScanned, totalFilesIndexed))
        catalogReclassificationService.reclassifyAndRepairAll()
        settingsRepository.setCatalogRulesVersion(CatalogReclassificationService.CURRENT_RULES_VERSION)
        settingsRepository.setLastSyncTimestamp(System.currentTimeMillis())

        return SyncSummary(
            foldersScanned = totalFoldersScanned,
            filesIndexed = totalFilesIndexed,
            wasDeltaSync = ranDeltaSync
        )
    }

    /**
     * Scans any accessible `_DriveShelf_Capas` folder (own Drive OR shared with guest accounts,
     * intentionally omitting `'root' in parents`) and links each `<driveFileId>.jpg`
     * (or .jpeg/.png/.webp) directly to the matching MediaItemEntity.
     * Uses Drive API media download URLs with `supportsAllDrives=true` authenticated by
     * DriveAuthInterceptor so shared and private covers load reliably for .mobi, .cbz, .cbr, and .pdf.
     */
    private suspend fun syncDriveShelfCoversFolder(
        foldersScanned: Int,
        filesIndexed: Int,
        onProgress: suspend (SyncProgress) -> Unit
    ) {
        val coversFolderQuery =
            "name = '$COVERS_FOLDER_NAME' and mimeType = '${DriveApiService.FOLDER_MIME_TYPE}' and trashed = false"
        val coversFolders = runCatching {
            executeWithBackoff {
                driveApi.listFiles(
                    query = coversFolderQuery,
                    pageSize = 10,
                    fields = "files(id, name)",
                    includeItemsFromAllDrives = true,
                    supportsAllDrives = true
                )
            }.files
        }.getOrElse { emptyList() }

        if (coversFolders.isEmpty()) return

        onProgress(SyncProgress("Vinculando capas de $COVERS_FOLDER_NAME…", foldersScanned, filesIndexed))

        val folderIds = coversFolders.map { it.id }.take(MAX_PARENTS_PER_BATCH)
        val query = buildParentsOrClause(folderIds) +
            " and mimeType != '${DriveApiService.FOLDER_MIME_TYPE}' and trashed = false"

        var pageToken: String? = null
        var linkedCount = 0
        var catalogGzCandidate: DriveFileDto? = null
        var catalogJsonCandidate: DriveFileDto? = null

        do {
            currentCoroutineContext().ensureActive()
            val response = runCatching {
                executeWithBackoff {
                    driveApi.listFiles(
                        query = query,
                        pageSize = PAGE_SIZE,
                        pageToken = pageToken,
                        fields = "nextPageToken, files(id, name, modifiedTime, thumbnailLink)",
                        includeItemsFromAllDrives = true,
                        supportsAllDrives = true
                    )
                }
            }.getOrNull() ?: break

            val mappings = response.files.mapNotNull { coverFile ->
                val lowerName = coverFile.name.trim().lowercase(Locale.ROOT)
                if (lowerName == MetadataCatalogManager.CATALOG_FILE_NAME_GZ) {
                    catalogGzCandidate = pickNewerDriveFile(catalogGzCandidate, coverFile)
                    return@mapNotNull null
                }
                if (lowerName == MetadataCatalogManager.CATALOG_FILE_NAME_JSON) {
                    catalogJsonCandidate = pickNewerDriveFile(catalogJsonCandidate, coverFile)
                    return@mapNotNull null
                }

                val isImage = lowerName.endsWith(".jpg") ||
                    lowerName.endsWith(".jpeg") ||
                    lowerName.endsWith(".png") ||
                    lowerName.endsWith(".webp")
                if (!isImage) return@mapNotNull null

                val targetDriveFileId = coverFile.name.substringBeforeLast('.').trim()
                if (targetDriveFileId.length < 10) return@mapNotNull null

                val coverUrl = "https://www.googleapis.com/drive/v3/files/${coverFile.id}?alt=media&supportsAllDrives=true"
                targetDriveFileId to coverUrl
            }

            if (mappings.isNotEmpty()) {
                mediaItemDao.updateThumbnailLinksChunked(mappings)
                linkedCount += mappings.size
                onProgress(
                    SyncProgress(
                        phaseLabel = "Capas vinculadas ($linkedCount)…",
                        foldersScanned = foldersScanned,
                        filesIndexed = filesIndexed
                    )
                )
            }

            pageToken = response.nextPageToken
        } while (!pageToken.isNullOrBlank())

        // Auto-merge shared metadata catalog if present in `_DriveShelf_Capas` and newer than last import
        val catalogFile = catalogGzCandidate ?: catalogJsonCandidate
        if (catalogFile != null) {
            val remoteModifiedMs = catalogFile.modifiedTime?.let {
                runCatching { Instant.parse(it).toEpochMilli() }.getOrNull()
            } ?: 0L
            val lastImportedMs = settingsRepository.getSnapshot().lastMetadataCatalogImportMs
            val shouldImport = if (remoteModifiedMs > 0L) {
                remoteModifiedMs > lastImportedMs
            } else {
                lastImportedMs == 0L
            }
            if (shouldImport) {
                onProgress(
                    SyncProgress(
                        phaseLabel = "Importando catálogo de metadados compartilhado…",
                        foldersScanned = foldersScanned,
                        filesIndexed = filesIndexed
                    )
                )
                runCatching {
                    val downloadResponse = executeWithBackoff {
                        driveApi.downloadFile(catalogFile.id)
                    }
                    if (downloadResponse.isSuccessful) {
                        val body = downloadResponse.body()
                        if (body != null) {
                            body.use { responseBody ->
                                val result = metadataCatalogManager.importFromStream(responseBody.byteStream())
                                val marker = if (remoteModifiedMs > 0L) remoteModifiedMs else System.currentTimeMillis()
                                settingsRepository.setLastMetadataCatalogImportMs(marker)
                                onProgress(
                                    SyncProgress(
                                        phaseLabel = "Metadados mesclados (${result.updatedItems} itens)…",
                                        foldersScanned = foldersScanned,
                                        filesIndexed = filesIndexed
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun pickNewerDriveFile(current: DriveFileDto?, candidate: DriveFileDto): DriveFileDto {
        if (current == null) return candidate
        val currentTs = current.modifiedTime?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L
        val candidateTs = candidate.modifiedTime?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L
        return if (candidateTs >= currentTs) candidate else current
    }

    private suspend fun scanRootFolder(
        root: RootFolderEntity,
        resumeCheckpoint: SyncCheckpointEntity?,
        initialFoldersScanned: Int,
        initialFilesIndexed: Int,
        onProgress: suspend (SyncProgress) -> Unit
    ): Pair<Int, Int> {
        var foldersScanned = initialFoldersScanned
        var filesIndexed = initialFilesIndexed

        if (resumeCheckpoint == null) {
            folderDao.deleteSyntheticFoldersByRoot(root.driveFolderId)
        }

        // Ensure root itself exists in folders table
        val rootFolderEntity = FolderEntity(
            folderId = root.driveFolderId,
            parentFolderId = null,
            rootFolderId = root.driveFolderId,
            name = root.name,
            fullPath = root.name,
            category = root.category,
            seriesId = null
        )
        folderDao.upsertFoldersChunked(listOf(rootFolderEntity))

        val folderMap = mutableMapOf<String, FolderEntity>()
        folderDao.getFoldersByRoot(root.driveFolderId).forEach { folderMap[it.folderId] = it }
        folderMap[root.driveFolderId] = rootFolderEntity

        // ---- PHASE 1: SUBFOLDER TREE DISCOVERY (max 15 parents per query) ----
        val skipFolderPhase = resumeCheckpoint?.phase == "FILES"
        if (!skipFolderPhase) {
            val queue = ArrayDeque<String>()
            val visitedInCurrentScan = mutableSetOf<String>()
            val restoredQueue = resumeCheckpoint?.pendingFolderQueueCsv
                ?.split(',')
                ?.filter { it.isNotBlank() }
                .orEmpty()
            if (restoredQueue.isNotEmpty()) {
                queue.addAll(restoredQueue)
                visitedInCurrentScan.addAll(restoredQueue)
            } else {
                queue.add(root.driveFolderId)
                visitedInCurrentScan.add(root.driveFolderId)
            }

            while (queue.isNotEmpty()) {
                currentCoroutineContext().ensureActive()
                val parentBatch = mutableListOf<String>()
                while (parentBatch.size < MAX_PARENTS_PER_BATCH && queue.isNotEmpty()) {
                    parentBatch.add(queue.removeFirst())
                }

                val query = buildParentsOrClause(parentBatch) +
                    " and mimeType = '${DriveApiService.FOLDER_MIME_TYPE}' and trashed = false"

                var pageToken: String? = null
                do {
                    currentCoroutineContext().ensureActive()
                    val response = executeWithBackoff {
                        driveApi.listFiles(
                            query = query,
                            pageSize = PAGE_SIZE,
                            pageToken = pageToken,
                            fields = DriveApiService.DEFAULT_FOLDER_FIELDS
                        )
                    }

                    val discoveredFolders = mutableListOf<FolderEntity>()
                    val discoveredSeries = mutableListOf<SeriesEntity>()

                    for (dto in response.files) {
                        if (isIgnoredFolderName(dto.name)) continue
                        val parentId = dto.parents?.firstOrNull { folderMap.containsKey(it) }
                            ?: dto.parents?.firstOrNull()
                            ?: root.driveFolderId
                        val parentFolder = folderMap[parentId]
                        val fullPath = if (parentFolder != null) {
                            "${parentFolder.fullPath}/${dto.name}"
                        } else {
                            "${root.name}/${dto.name}"
                        }

                        val effectiveCategory = com.example.domain.util.DriveHierarchyParser.resolveEffectiveCategory(
                            rootCategory = root.category,
                            folderPath = fullPath
                        )
                        val seriesId = if (effectiveCategory == MediaCategory.QUADRINHOS || effectiveCategory == MediaCategory.REVISTAS) {
                            "series_${dto.id}"
                        } else {
                            null
                        }

                        val entity = FolderEntity(
                            folderId = dto.id,
                            parentFolderId = parentId,
                            rootFolderId = root.driveFolderId,
                            name = dto.name,
                            fullPath = fullPath,
                            category = effectiveCategory,
                            seriesId = seriesId
                        )
                        if (visitedInCurrentScan.add(dto.id)) {
                            queue.addLast(dto.id)
                        }
                        folderMap[dto.id] = entity
                        discoveredFolders.add(entity)

                        if (seriesId != null) {
                            discoveredSeries.add(
                                SeriesEntity(
                                    seriesId = seriesId,
                                    folderId = dto.id,
                                    title = FilenameParser.cleanSeriesName(dto.name),
                                    category = effectiveCategory,
                                    metadataStatus = if (effectiveCategory == MediaCategory.REVISTAS) {
                                        MetadataStatus.FOUND
                                    } else {
                                        MetadataStatus.PENDING
                                    }
                                )
                            )
                        }
                    }

                    if (discoveredFolders.isNotEmpty()) {
                        folderDao.upsertFoldersChunked(discoveredFolders)
                        foldersScanned += discoveredFolders.size
                    }
                    if (discoveredSeries.isNotEmpty()) {
                        seriesDao.insertSeriesChunked(discoveredSeries)
                    }

                    pageToken = response.nextPageToken
                    onProgress(
                        SyncProgress(
                            phaseLabel = "Mapeando pastas (${root.name})…",
                            foldersScanned = foldersScanned,
                            filesIndexed = filesIndexed
                        )
                    )
                } while (!pageToken.isNullOrBlank())

                // Save checkpoint after each folder batch
                checkpointDao.saveCheckpoint(
                    SyncCheckpointEntity(
                        isActive = true,
                        phase = "FOLDERS",
                        activeRootFolderId = root.driveFolderId,
                        pendingFolderQueueCsv = queue.joinToString(","),
                        pendingFileBatchIdsCsv = "",
                        nextPageToken = null,
                        foldersScanned = foldersScanned,
                        filesIndexed = filesIndexed,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }

        // ---- PHASE 2: SUPPORTED FILES INDEXING (max 15 parents per query) ----
        val remainingFolderIds = if (resumeCheckpoint?.phase == "FILES" &&
            resumeCheckpoint.pendingFileBatchIdsCsv.isNotBlank()
        ) {
            resumeCheckpoint.pendingFileBatchIdsCsv.split(',').filter { it.isNotBlank() }.toMutableList()
        } else {
            folderMap.keys.toMutableList()
        }

        var resumePageToken: String? = if (resumeCheckpoint?.phase == "FILES") {
            resumeCheckpoint.nextPageToken
        } else {
            null
        }

        while (remainingFolderIds.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val batchIds = remainingFolderIds.take(MAX_PARENTS_PER_BATCH)
            val query = buildParentsOrClause(batchIds) +
                " and mimeType != '${DriveApiService.FOLDER_MIME_TYPE}' and trashed = false"

            var pageToken: String? = resumePageToken
            resumePageToken = null

            do {
                currentCoroutineContext().ensureActive()
                val response = executeWithBackoff {
                    driveApi.listFiles(
                        query = query,
                        pageSize = PAGE_SIZE,
                        pageToken = pageToken,
                        fields = DriveApiService.DEFAULT_FILE_FIELDS
                    )
                }

                val payloads = response.files.mapNotNull { dto ->
                    toSyncPayload(dto = dto, folderMap = folderMap, fallbackRoot = root)
                }

                if (payloads.isNotEmpty()) {
                    mediaItemDao.upsertDriveFilesChunked(payloads)
                    filesIndexed += payloads.size
                }

                pageToken = response.nextPageToken

                checkpointDao.saveCheckpoint(
                    SyncCheckpointEntity(
                        isActive = true,
                        phase = "FILES",
                        activeRootFolderId = root.driveFolderId,
                        pendingFolderQueueCsv = "",
                        pendingFileBatchIdsCsv = remainingFolderIds.joinToString(","),
                        nextPageToken = pageToken,
                        foldersScanned = foldersScanned,
                        filesIndexed = filesIndexed,
                        updatedAt = System.currentTimeMillis()
                    )
                )

                onProgress(
                    SyncProgress(
                        phaseLabel = "Indexando ${root.name}…",
                        foldersScanned = foldersScanned,
                        filesIndexed = filesIndexed
                    )
                )
            } while (!pageToken.isNullOrBlank())

            // Remove completed batch of <=15 folder IDs and persist checkpoint
            repeat(batchIds.size) { remainingFolderIds.removeAt(0) }
            checkpointDao.saveCheckpoint(
                SyncCheckpointEntity(
                    isActive = true,
                    phase = "FILES",
                    activeRootFolderId = root.driveFolderId,
                    pendingFolderQueueCsv = "",
                    pendingFileBatchIdsCsv = remainingFolderIds.joinToString(","),
                    nextPageToken = null,
                    foldersScanned = foldersScanned,
                    filesIndexed = filesIndexed,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }

        return foldersScanned to filesIndexed
    }

    private suspend fun runDeltaSync(
        startPageToken: String,
        initialFoldersScanned: Int,
        initialFilesIndexed: Int,
        onProgress: suspend (SyncProgress) -> Unit
    ): Pair<Int, Int> {
        var foldersScanned = initialFoldersScanned
        var filesIndexed = initialFilesIndexed

        // Exact COMIC vs MAGAZINE vs BOOK reconciliation runs via CatalogReclassificationService
        // at the end of sync, preserving metadata, covers, downloads, and local favorites.

        val folderMap = folderDao.getAllFolders().associateBy { it.folderId }.toMutableMap()
        val rootsById = rootFolderDao.getAll().associateBy { it.driveFolderId }
        if (folderMap.isEmpty()) return foldersScanned to filesIndexed

        var pageToken: String? = startPageToken
        var latestStartToken: String = startPageToken

        while (!pageToken.isNullOrBlank()) {
            currentCoroutineContext().ensureActive()
            onProgress(SyncProgress("Sincronização incremental (Delta)…", foldersScanned, filesIndexed))

            val response = executeWithBackoff {
                driveApi.listChanges(pageToken = pageToken!!)
            }

            val toDeleteFileIds = mutableListOf<String>()
            val toUpsertFolders = mutableListOf<FolderEntity>()
            val toInsertSeries = mutableListOf<SeriesEntity>()
            val toUpsertPayloads = mutableListOf<DriveFileSyncPayload>()

            val pendingFolderChanges = mutableListOf<DriveFileDto>()
            val pendingFileChanges = mutableListOf<DriveFileDto>()

            for (change in response.changes) {
                val fileId = change.fileId ?: change.file?.id ?: continue
                val file = change.file
                if (change.removed == true || file == null || file.trashed == true) {
                    toDeleteFileIds.add(fileId)
                    if (folderMap.remove(fileId) != null) {
                        folderDao.deleteById(fileId)
                    }
                    continue
                }
                if (file.mimeType == DriveApiService.FOLDER_MIME_TYPE) {
                    if (!isIgnoredFolderName(file.name)) {
                        pendingFolderChanges.add(file)
                    }
                } else {
                    pendingFileChanges.add(file)
                }
            }

            // Resolve nested folder changes iteratively (fixed-point) so child folders appearing
            // before their parent in the changes feed are never dropped.
            var resolvedAnyFolder = true
            while (resolvedAnyFolder && pendingFolderChanges.isNotEmpty()) {
                resolvedAnyFolder = false
                val iterator = pendingFolderChanges.iterator()
                while (iterator.hasNext()) {
                    val file = iterator.next()
                    val matchedParent = file.parents?.firstOrNull { folderMap.containsKey(it) }
                        ?.let { folderMap[it] } ?: continue
                    val root = rootsById[matchedParent.rootFolderId] ?: continue
                    val fullPath = "${matchedParent.fullPath}/${file.name}"
                    val effectiveCategory = com.example.domain.util.DriveHierarchyParser.resolveEffectiveCategory(
                        rootCategory = root.category,
                        folderPath = fullPath
                    )
                    val seriesId = if (effectiveCategory == MediaCategory.QUADRINHOS || effectiveCategory == MediaCategory.REVISTAS) {
                        "series_${file.id}"
                    } else {
                        null
                    }
                    val folder = FolderEntity(
                        folderId = file.id,
                        parentFolderId = matchedParent.folderId,
                        rootFolderId = root.driveFolderId,
                        name = file.name,
                        fullPath = fullPath,
                        category = effectiveCategory,
                        seriesId = seriesId
                    )
                    folderMap[file.id] = folder
                    toUpsertFolders.add(folder)
                    foldersScanned++

                    if (seriesId != null) {
                        toInsertSeries.add(
                            SeriesEntity(
                                seriesId = seriesId,
                                folderId = file.id,
                                title = FilenameParser.cleanSeriesName(file.name),
                                category = effectiveCategory,
                                metadataStatus = if (effectiveCategory == MediaCategory.REVISTAS) {
                                    MetadataStatus.FOUND
                                } else {
                                    MetadataStatus.PENDING
                                }
                            )
                        )
                    }
                    iterator.remove()
                    resolvedAnyFolder = true
                }
            }

            for (file in pendingFileChanges) {
                val matchedParent = file.parents?.firstOrNull { folderMap.containsKey(it) }
                    ?.let { folderMap[it] } ?: continue
                val root = rootsById[matchedParent.rootFolderId] ?: continue
                toSyncPayload(file, folderMap, root)?.let { payload ->
                    toUpsertPayloads.add(payload)
                }
            }

            if (toDeleteFileIds.isNotEmpty()) {
                toDeleteFileIds.chunked(500).forEach { chunk ->
                    mediaItemDao.deleteByDriveFileIds(chunk)
                }
            }
            if (toUpsertFolders.isNotEmpty()) {
                folderDao.upsertFoldersChunked(toUpsertFolders)
            }
            if (toInsertSeries.isNotEmpty()) {
                seriesDao.insertSeriesChunked(toInsertSeries)
            }
            if (toUpsertPayloads.isNotEmpty()) {
                mediaItemDao.upsertDriveFilesChunked(toUpsertPayloads)
                filesIndexed += toUpsertPayloads.size
            }

            if (!response.newStartPageToken.isNullOrBlank()) {
                latestStartToken = response.newStartPageToken
            }
            pageToken = response.nextPageToken
        }

        settingsRepository.setDriveStartPageToken(latestStartToken)
        return foldersScanned to filesIndexed
    }

    private fun toSyncPayload(
        dto: DriveFileDto,
        folderMap: Map<String, FolderEntity>,
        fallbackRoot: RootFolderEntity
    ): DriveFileSyncPayload? {
        if (!SupportedFormats.isSupportedFileName(dto.name)) return null
        val ext = SupportedFormats.extractExtension(dto.name)
        val parentId = dto.parents?.firstOrNull { folderMap.containsKey(it) }
            ?: dto.parents?.firstOrNull()
            ?: fallbackRoot.driveFolderId
        val parentFolder = folderMap[parentId]
        val isSubfolder = parentFolder != null && parentFolder.folderId != fallbackRoot.driveFolderId
        val parentFolderName = if (isSubfolder) parentFolder?.name else null
        val grandParentFolder = parentFolder?.parentFolderId?.let { folderMap[it] }
        val grandParentFolderName = if (grandParentFolder != null && grandParentFolder.folderId != fallbackRoot.driveFolderId) {
            grandParentFolder.name
        } else {
            null
        }
        val ancestorPath = parentFolder?.fullPath ?: fallbackRoot.name
        val drivePath = "$ancestorPath/${dto.name}"

        val parsed = FilenameParser.parse(
            rawFileName = dto.name,
            parentFolderName = parentFolderName,
            grandParentFolderName = grandParentFolderName
        )
        val parsedHierarchy = com.example.domain.util.DriveHierarchyParser.resolve(
            folderPath = ancestorPath,
            fileName = dto.name,
            rootCategory = fallbackRoot.category
        )
        val effectiveCategory = parsedHierarchy.effectiveCategory
        val normalizedGenre = GenreClassifier.classifyOfflineFromFolderPath(
            ancestorFolderPath = ancestorPath,
            category = effectiveCategory
        )
        val offlinePublisher = parsedHierarchy.inferredPublisher
        val modifiedEpochMs = dto.modifiedTime?.let {
            runCatching { Instant.parse(it).toEpochMilli() }.getOrNull()
        } ?: 0L

        return DriveFileSyncPayload(
            driveFileId = dto.id,
            fileName = dto.name,
            displayTitle = parsed.cleanTitle,
            authors = parsed.author,
            issueNumber = parsed.issueNumber,
            publishedYear = parsed.year,
            category = effectiveCategory,
            rootFolderId = parentFolder?.rootFolderId ?: fallbackRoot.driveFolderId,
            parentFolderId = parentId,
            seriesId = parentFolder?.seriesId,
            seriesGroupName = parsedHierarchy.seriesName,
            franchiseName = parsedHierarchy.franchiseName,
            normalizedGenre = normalizedGenre,
            publisher = offlinePublisher,
            folderPath = parsedHierarchy.folderPath.takeIf { it.isNotBlank() },
            drivePath = drivePath,
            mimeType = dto.mimeType.ifBlank { SupportedFormats.mimeTypeForExtension(ext) },
            extension = ext,
            fileSizeBytes = dto.size?.toLongOrNull() ?: 0L,
            modifiedTime = modifiedEpochMs,
            thumbnailLink = dto.thumbnailLink
        )
    }

    private fun buildParentsOrClause(parentIds: List<String>): String {
        val parts = parentIds.joinToString(" or ") { id ->
            val sanitized = id.replace("'", "\\'")
            "'$sanitized' in parents"
        }
        return "($parts)"
    }

    private suspend fun <T> executeWithBackoff(block: suspend () -> T): T {
        var attempt = 0
        var delayMs = 1000L
        while (true) {
            try {
                return block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                val code = e.code()
                if ((code == 429 || code == 403 || code in 500..599) && attempt < MAX_RETRIES) {
                    attempt++
                    delay(delayMs)
                    delayMs = (delayMs * 2).coerceAtMost(16_000L)
                } else {
                    throw e
                }
            } catch (e: Exception) {
                if (attempt < 2) {
                    attempt++
                    delay(delayMs)
                    delayMs *= 2
                } else {
                    throw e
                }
            }
        }
    }
}
