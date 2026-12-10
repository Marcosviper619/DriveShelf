package com.example.data.storage

import android.content.Context
import android.net.Uri
import android.util.JsonReader
import com.example.data.local.DriveShelfDatabase
import com.example.data.local.SettingsRepository
import com.example.data.local.dao.DriveFileSyncPayload
import com.example.data.local.entity.FolderEntity
import com.example.data.local.entity.RootFolderEntity
import com.example.data.local.entity.SeriesEntity
import com.example.data.sync.DriveSyncEngine
import com.example.domain.model.MediaCategory
import com.example.domain.model.MetadataStatus
import com.example.domain.util.DriveHierarchyParser
import com.example.domain.util.FilenameParser
import com.example.domain.util.GenreClassifier
import com.example.domain.model.SupportedFormats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.InputStreamReader
import java.security.MessageDigest
import java.util.Locale

data class TestSampleEntry(
    val id: String,
    val name: String,
    val path: String
)

data class TestModeLoadResult(
    val importedItems: Int,
    val createdFolders: Int,
    val rootFoldersCount: Int,
    val sourceLabel: String
)

/**
 * Loads realistic offline test datasets into Room using the EXACT same [DriveHierarchyParser],
 * [FilenameParser], [GenreClassifier], and [CatalogReclassificationService] pipeline as real
 * Google Drive sync — allowing full validation in the emulator without Google Drive login.
 */
class OfflineTestModeManager(
    private val context: Context,
    private val databaseProvider: () -> DriveShelfDatabase,
    private val settingsRepository: SettingsRepository,
    private val catalogReclassificationService: CatalogReclassificationService
) {
    companion object {
        const val BUNDLED_SAMPLE_ASSET = "amostra_teste.json"
    }

    suspend fun loadBundledOrFallbackSample(): TestModeLoadResult = withContext(Dispatchers.IO) {
        val assetEntries = runCatching {
            context.assets.open(BUNDLED_SAMPLE_ASSET).use { parseEntriesStream(it) }
        }.getOrNull()

        val (entries, sourceLabel) = if (!assetEntries.isNullOrEmpty()) {
            assetEntries to "amostra_teste.json embutida"
        } else {
            buildBuiltInFallbackEntries() to "amostra interna de demonstração"
        }

        ingestEntriesAsTestLibrary(entries, sourceLabel)
    }

    suspend fun importSampleFromJsonUri(uri: Uri): TestModeLoadResult = withContext(Dispatchers.IO) {
        val inputStream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Não foi possível abrir o arquivo selecionado.")
        val entries = inputStream.use { parseEntriesStream(it) }
        if (entries.isEmpty()) {
            throw IllegalArgumentException("O arquivo JSON não contém itens válidos (id, name, path).")
        }
        ingestEntriesAsTestLibrary(entries, "arquivo JSON importado")
    }

    suspend fun exitTestModeAndClear() = withContext(Dispatchers.IO) {
        val db = databaseProvider()
        db.mediaItemDao().deleteAll()
        db.folderDao().deleteAll()
        db.seriesDao().deleteAll()
        db.rootFolderDao().deleteAll()
        db.syncCheckpointDao().clearCheckpoint()
        settingsRepository.setDriveStartPageToken(null)
        settingsRepository.setTestMode(false)
    }

    private suspend fun ingestEntriesAsTestLibrary(
        entries: List<TestSampleEntry>,
        sourceLabel: String
    ): TestModeLoadResult {
        val db = databaseProvider()
        val mediaItemDao = db.mediaItemDao()
        val folderDao = db.folderDao()
        val seriesDao = db.seriesDao()
        val rootFolderDao = db.rootFolderDao()

        // Wipe existing rows cleanly before populating the isolated test library
        mediaItemDao.deleteAll()
        folderDao.deleteAll()
        seriesDao.deleteAll()
        rootFolderDao.deleteAll()
        db.syncCheckpointDao().clearCheckpoint()

        val now = System.currentTimeMillis()
        val rootFolders = linkedMapOf<String, RootFolderEntity>()
        val foldersById = linkedMapOf<String, FolderEntity>()
        val seriesById = linkedMapOf<String, SeriesEntity>()
        val payloads = ArrayList<DriveFileSyncPayload>(entries.size)

        for (entry in entries) {
            val fileName = entry.name.trim().ifBlank { entry.path.substringAfterLast('/').trim() }
            if (!SupportedFormats.isSupportedFileName(fileName)) continue

            val rawDirPath = entry.path.trim().trim('/').let { full ->
                val lastSlash = full.lastIndexOf('/')
                if (lastSlash > 0) full.substring(0, lastSlash) else ""
            }
            val rawSegments = rawDirPath.split('/').map { it.trim() }.filter { it.isNotBlank() }
            if (rawSegments.any { DriveSyncEngine.isIgnoredFolderName(it) }) continue

            // Strip generic top wrapper "Ebooks" so Root Folders match user's real Drive roots
            // ("Revistas e Quadrinhos" and "Todos Livros EPUB")
            val rootAnchoredSegments = if (rawSegments.size >= 2 &&
                rawSegments.first().equals("Ebooks", ignoreCase = true)
            ) {
                rawSegments.drop(1)
            } else {
                rawSegments
            }

            val rootName = rootAnchoredSegments.firstOrNull() ?: "Biblioteca Teste"
            val rootCategory = detectRootCategory(rootName)
            val rootId = stableTestId("test_root", rootName.lowercase(Locale.ROOT))

            val rootEntity = rootFolders.getOrPut(rootId) {
                RootFolderEntity(
                    driveFolderId = rootId,
                    name = rootName,
                    category = rootCategory,
                    needsInitialScan = false,
                    lastSyncedAt = now
                )
            }

            // Ensure root folder exists in `folders`
            foldersById.getOrPut(rootId) {
                FolderEntity(
                    folderId = rootId,
                    parentFolderId = null,
                    rootFolderId = rootId,
                    name = rootName,
                    fullPath = rootName,
                    category = rootCategory,
                    seriesId = null
                )
            }

            // Build full nested folder chain
            var currentParentId = rootId
            var currentFullPath = rootName
            val subSegments = rootAnchoredSegments.drop(1)
            for (segName in subSegments) {
                currentFullPath = "$currentFullPath/$segName"
                val folderId = stableTestId("test_fld", "$rootId|$currentFullPath")
                if (!foldersById.containsKey(folderId)) {
                    val effectiveFolderCategory = DriveHierarchyParser.resolveEffectiveCategory(
                        rootCategory = rootCategory,
                        folderPath = currentFullPath
                    )
                    val seriesId = if (effectiveFolderCategory == MediaCategory.QUADRINHOS ||
                        effectiveFolderCategory == MediaCategory.REVISTAS
                    ) {
                        "series_$folderId"
                    } else {
                        null
                    }
                    foldersById[folderId] = FolderEntity(
                        folderId = folderId,
                        parentFolderId = currentParentId,
                        rootFolderId = rootId,
                        name = segName,
                        fullPath = currentFullPath,
                        category = effectiveFolderCategory,
                        seriesId = seriesId
                    )
                    if (seriesId != null) {
                        seriesById.putIfAbsent(
                            seriesId,
                            SeriesEntity(
                                seriesId = seriesId,
                                folderId = folderId,
                                title = FilenameParser.cleanSeriesName(segName),
                                category = effectiveFolderCategory,
                                metadataStatus = if (effectiveFolderCategory == MediaCategory.REVISTAS) {
                                    MetadataStatus.FOUND
                                } else {
                                    MetadataStatus.PENDING
                                }
                            )
                        )
                    }
                }
                currentParentId = folderId
            }

            val leafFolder = foldersById[currentParentId]
            val parentFolderName = if (currentParentId != rootId) leafFolder?.name else null
            val grandParentFolder = leafFolder?.parentFolderId?.let { foldersById[it] }
            val grandParentFolderName = if (grandParentFolder != null && grandParentFolder.folderId != rootId) {
                grandParentFolder.name
            } else {
                null
            }

            val ext = SupportedFormats.extractExtension(fileName)
            val parsed = FilenameParser.parse(
                rawFileName = fileName,
                parentFolderName = parentFolderName,
                grandParentFolderName = grandParentFolderName
            )
            val hierarchy = DriveHierarchyParser.resolve(
                folderPath = currentFullPath,
                fileName = fileName,
                rootCategory = rootEntity.category
            )
            val effectiveCategory = hierarchy.effectiveCategory
            val normalizedGenre = GenreClassifier.classifyOfflineFromFolderPath(
                ancestorFolderPath = currentFullPath,
                category = effectiveCategory
            )
            val fileId = entry.id.trim().ifBlank {
                stableTestId("test_item", entry.path)
            }
            val syntheticSizeBytes = (1_800_000L + (fileId.hashCode().toLong() and 0x7FFFFFL) * 4L)

            payloads.add(
                DriveFileSyncPayload(
                    driveFileId = fileId,
                    fileName = fileName,
                    displayTitle = parsed.cleanTitle,
                    authors = parsed.author,
                    issueNumber = parsed.issueNumber,
                    publishedYear = parsed.year,
                    category = effectiveCategory,
                    rootFolderId = rootId,
                    parentFolderId = currentParentId,
                    seriesId = leafFolder?.seriesId,
                    seriesGroupName = hierarchy.seriesName,
                    franchiseName = hierarchy.franchiseName,
                    normalizedGenre = normalizedGenre,
                    publisher = hierarchy.inferredPublisher,
                    folderPath = hierarchy.folderPath.takeIf { it.isNotBlank() },
                    drivePath = "$currentFullPath/$fileName",
                    mimeType = SupportedFormats.mimeTypeForExtension(ext),
                    extension = ext,
                    fileSizeBytes = syntheticSizeBytes,
                    modifiedTime = now - (payloads.size * 1000L),
                    thumbnailLink = null
                )
            )
        }

        // Persist roots, folders, series, and media items in chunked transactions
        rootFolders.values.forEach { rootFolderDao.upsert(it) }
        folderDao.upsertFoldersChunked(foldersById.values.toList())
        if (seriesById.isNotEmpty()) {
            seriesDao.insertSeriesChunked(seriesById.values.toList())
        }
        if (payloads.isNotEmpty()) {
            mediaItemDao.upsertDriveFilesChunked(payloads)
        }

        // Run the full reclassification pass (multi-series parent franchises, folder counts, category alignment)
        catalogReclassificationService.reclassifyAndRepairAll()
        settingsRepository.setCatalogRulesVersion(CatalogReclassificationService.CURRENT_RULES_VERSION)
        settingsRepository.setTestMode(true)
        settingsRepository.setLastSyncTimestamp(now)

        return TestModeLoadResult(
            importedItems = payloads.size,
            createdFolders = foldersById.size,
            rootFoldersCount = rootFolders.size,
            sourceLabel = sourceLabel
        )
    }

    private fun parseEntriesStream(inputStream: InputStream): List<TestSampleEntry> {
        val result = mutableListOf<TestSampleEntry>()
        JsonReader(InputStreamReader(inputStream, Charsets.UTF_8)).use { reader ->
            reader.isLenient = true
            reader.beginArray()
            while (reader.hasNext()) {
                var id = ""
                var name = ""
                var path = ""
                reader.beginObject()
                while (reader.hasNext()) {
                    when (reader.nextName()) {
                        "id" -> id = reader.nextString()
                        "name" -> name = reader.nextString()
                        "path" -> path = reader.nextString()
                        else -> reader.skipValue()
                    }
                }
                reader.endObject()
                if (path.isNotBlank() || name.isNotBlank()) {
                    result.add(TestSampleEntry(id = id, name = name, path = path))
                }
            }
            reader.endArray()
        }
        return result
    }

    private fun detectRootCategory(rootName: String): MediaCategory {
        val folded = DriveHierarchyParser.foldForComparison(rootName)
        return when {
            folded.contains("quadrinho") || folded.contains("hq") || folded.contains("comic") || folded.contains("gibi") ->
                MediaCategory.QUADRINHOS
            folded.contains("revista") || folded.contains("magazine") ->
                MediaCategory.REVISTAS
            else -> MediaCategory.LIVROS
        }
    }

    private fun stableTestId(prefix: String, key: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8))
        val hex = digest.take(10).joinToString("") { "%02x".format(it) }
        return "${prefix}_$hex"
    }

    private fun buildBuiltInFallbackEntries(): List<TestSampleEntry> = listOf(
        // Homem-Aranha (Clássica + Ben Reilly + Ultimate)
        TestSampleEntry("fb_sp_000", "Amazing Spider-Man 000.cbr", "Ebooks/Revistas e Quadrinhos/Todos quadrinhos SPIDERMAN/000-099.cbr/Amazing Spider-Man 000.cbr"),
        TestSampleEntry("fb_sp_001", "Amazing Spider-Man 001.cbr", "Ebooks/Revistas e Quadrinhos/Todos quadrinhos SPIDERMAN/000-099.cbr/Amazing Spider-Man 001.cbr"),
        TestSampleEntry("fb_sp_002", "Amazing Spider-Man 002.cbr", "Ebooks/Revistas e Quadrinhos/Todos quadrinhos SPIDERMAN/000-099.cbr/Amazing Spider-Man 002.cbr"),
        TestSampleEntry("fb_sp_100", "Amazing Spider-Man 100.cbr", "Ebooks/Revistas e Quadrinhos/Todos quadrinhos SPIDERMAN/100-199.cbr/Amazing Spider-Man 100.cbr"),
        TestSampleEntry("fb_br_001", "Ben Reilly - Aranha Escarlate 01.cbr", "Ebooks/Revistas e Quadrinhos/Todos quadrinhos SPIDERMAN/Ben Reilly - Aranha Escarlate/v1/Ben Reilly - Aranha Escarlate 01.cbr"),
        TestSampleEntry("fb_br_002", "Ben Reilly - Aranha Escarlate 02.cbr", "Ebooks/Revistas e Quadrinhos/Todos quadrinhos SPIDERMAN/Ben Reilly - Aranha Escarlate/v1/Ben Reilly - Aranha Escarlate 02.cbr"),
        TestSampleEntry("fb_usm_001", "Ultimate Spider-Man 001.cbr", "Ebooks/Revistas e Quadrinhos/Todos quadrinhos SPIDERMAN/Ultimate Spider-Man/Ultimate Spider-Man 001.cbr"),
        TestSampleEntry("fb_usm_002", "Ultimate Spider-Man 002.cbr", "Ebooks/Revistas e Quadrinhos/Todos quadrinhos SPIDERMAN/Ultimate Spider-Man/Ultimate Spider-Man 002.cbr"),
        // Marvel: Demolidor + X-Men
        TestSampleEntry("fb_dd_001", "Demolidor Amarelo 01.cbr", "Ebooks/Revistas e Quadrinhos/Marvel/Demolidor/Amarelo (2001)/Demolidor Amarelo 01.cbr"),
        TestSampleEntry("fb_dd_002", "Demolidor Amarelo 02.cbr", "Ebooks/Revistas e Quadrinhos/Marvel/Demolidor/Amarelo (2001)/Demolidor Amarelo 02.cbr"),
        TestSampleEntry("fb_xm_001", "Fabulosos X-Men 001.cbr", "Ebooks/Revistas e Quadrinhos/HQS CATEGORIAS/MARVEL/MARVEL/X - MEN/Fabulosos X-Men/1963/Fabulosos X-Men 001.cbr"),
        TestSampleEntry("fb_xm_002", "Fabulosos X-Men 002.cbr", "Ebooks/Revistas e Quadrinhos/HQS CATEGORIAS/MARVEL/MARVEL/X - MEN/Fabulosos X-Men/1963/Fabulosos X-Men 002.cbr"),
        // DC: Batman
        TestSampleEntry("fb_bt_001", "Batman Europa 01.cbr", "Ebooks/Revistas e Quadrinhos/DC/Batman/Europa/Batman Europa 01.cbr"),
        TestSampleEntry("fb_bt_002", "Batman Europa 02.cbr", "Ebooks/Revistas e Quadrinhos/DC/Batman/Europa/Batman Europa 02.cbr"),
        TestSampleEntry("fb_bt_003", "Batman Veneno 01.cbr", "Ebooks/Revistas e Quadrinhos/DC/Batman/Veneno/Batman Veneno 01.cbr"),
        // Bonelli: Zagor & Tex
        TestSampleEntry("fb_zg_001", "Zagor 001.cbr", "Ebooks/Revistas e Quadrinhos/Zagor/Zagor 001.cbr"),
        TestSampleEntry("fb_zg_002", "Zagor 002.cbr", "Ebooks/Revistas e Quadrinhos/Zagor/Zagor 002.cbr"),
        // Magazines vs Comic exceptions inside REVISTAS ANTIGAS
        TestSampleEntry("fb_rg_001", "Retro Gamer 01.pdf", "Ebooks/Revistas e Quadrinhos/REVISTAS ANTIGAS/Retro Gamer - revistas/2004/Retro Gamer 01.pdf"),
        TestSampleEntry("fb_rg_002", "Retro Gamer 02.pdf", "Ebooks/Revistas e Quadrinhos/REVISTAS ANTIGAS/Retro Gamer - revistas/2005/Retro Gamer 02.pdf"),
        TestSampleEntry("fb_mad_001", "MAD 001.pdf", "Ebooks/Revistas e Quadrinhos/MAD PDF (324)/MAD 001.pdf"),
        TestSampleEntry("fb_con_001", "A Espada Selvagem de Conan 001.cbr", "Ebooks/Revistas e Quadrinhos/REVISTAS ANTIGAS/CONAN - ESPADA SELVAGEM/A Espada Selvagem de Conan 001.cbr"),
        // Books (A..Z buckets must never become series)
        TestSampleEntry("fb_bk_001", "Machado de Assis - Dom Casmurro.epub", "Ebooks/Todos Livros EPUB/M/Machado de Assis - Dom Casmurro.epub"),
        TestSampleEntry("fb_bk_002", "Frank Herbert - Duna.epub", "Ebooks/Todos Livros EPUB/F/Frank Herbert - Duna.epub")
    )
}
