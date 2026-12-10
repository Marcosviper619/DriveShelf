package com.example.data.storage

import android.content.Context
import android.net.Uri
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import com.example.data.local.DriveShelfDatabase
import com.example.data.local.dao.MetadataCatalogRecord
import com.example.domain.model.MetadataStatus
import com.example.domain.util.PublisherNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.io.PushbackInputStream
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

data class MetadataExportResult(
    val exportedCount: Int,
    val byteSize: Long,
    val shareFile: File? = null
)

data class MetadataImportResult(
    val totalRead: Int,
    val updatedItems: Int
)

/**
 * Zero-OOM streaming exporter and importer for `driveshelf_metadata.json.gz`.
 * Exports only enriched metadata fields so accounts sharing the same Google Drive folders
 * can sync cataloged synopses, genres, publishers, series names, ratings, and cover URLs
 * without overwriting local downloads or reading progress.
 */
class MetadataCatalogManager(
    private val context: Context,
    private val databaseProvider: () -> DriveShelfDatabase
) {
    companion object {
        const val CATALOG_FILE_NAME_GZ = "driveshelf_metadata.json.gz"
        const val CATALOG_FILE_NAME_JSON = "driveshelf_metadata.json"
        private const val EXPORT_PAGE_SIZE = 500
        private const val IMPORT_BATCH_SIZE = 500
    }

    suspend fun exportToUri(destinationUri: Uri): MetadataExportResult = withContext(Dispatchers.IO) {
        val tempFile = writeExportToTempGzip()
        val exportedCount = tempFile.second
        val file = tempFile.first
        val output = context.contentResolver.openOutputStream(destinationUri)
            ?: throw IllegalStateException("Não foi possível abrir o destino selecionado.")
        output.use { out ->
            file.inputStream().use { input ->
                input.copyTo(out, bufferSize = 32 * 1024)
            }
        }
        MetadataExportResult(
            exportedCount = exportedCount,
            byteSize = file.length(),
            shareFile = file
        )
    }

    suspend fun exportToShareableCacheFile(): MetadataExportResult = withContext(Dispatchers.IO) {
        val (file, count) = writeExportToTempGzip()
        MetadataExportResult(
            exportedCount = count,
            byteSize = file.length(),
            shareFile = file
        )
    }

    suspend fun importFromUri(sourceUri: Uri): MetadataImportResult = withContext(Dispatchers.IO) {
        val input = context.contentResolver.openInputStream(sourceUri)
            ?: throw IllegalStateException("Não foi possível ler o arquivo de catálogo selecionado.")
        input.use { stream ->
            importFromStream(stream)
        }
    }

    /**
     * Streams a `.json.gz` or plain `.json` catalog from Drive or SAF and merges metadata
     * into Room in batches of 500 without loading the full file into memory and without
     * altering local downloads or MANUAL edits.
     */
    suspend fun importFromStream(rawStream: InputStream): MetadataImportResult = withContext(Dispatchers.IO) {
        val buffered = BufferedInputStream(rawStream, 32 * 1024)
        val pushback = PushbackInputStream(buffered, 2)
        val header = ByteArray(2)
        val bytesRead = pushback.read(header)
        if (bytesRead <= 0) {
            return@withContext MetadataImportResult(totalRead = 0, updatedItems = 0)
        }
        pushback.unread(header, 0, bytesRead)

        val isGzip = bytesRead == 2 &&
            header[0] == 0x1f.toByte() &&
            header[1] == 0x8b.toByte()

        val decodedStream: InputStream = if (isGzip) GZIPInputStream(pushback, 32 * 1024) else pushback
        val dao = databaseProvider().mediaItemDao()

        var totalRead = 0
        var totalUpdated = 0
        val batch = ArrayList<MetadataCatalogRecord>(IMPORT_BATCH_SIZE)

        JsonReader(InputStreamReader(decodedStream, StandardCharsets.UTF_8)).use { reader ->
            reader.isLenient = true
            when (reader.peek()) {
                JsonToken.BEGIN_ARRAY -> {
                    readItemsArray(reader, batch) { countRead ->
                        totalRead += countRead
                        totalUpdated += dao.mergeImportedMetadataChunked(batch)
                        batch.clear()
                    }
                }
                JsonToken.BEGIN_OBJECT -> {
                    reader.beginObject()
                    while (reader.hasNext()) {
                        val field = reader.nextName()
                        if (field == "items" && reader.peek() == JsonToken.BEGIN_ARRAY) {
                            readItemsArray(reader, batch) { countRead ->
                                totalRead += countRead
                                totalUpdated += dao.mergeImportedMetadataChunked(batch)
                                batch.clear()
                            }
                        } else {
                            reader.skipValue()
                        }
                    }
                    reader.endObject()
                }
                else -> reader.skipValue()
            }
        }

        if (batch.isNotEmpty()) {
            totalUpdated += dao.mergeImportedMetadataChunked(batch)
            batch.clear()
        }

        MetadataImportResult(totalRead = totalRead, updatedItems = totalUpdated)
    }

    private suspend fun readItemsArray(
        reader: JsonReader,
        batch: MutableList<MetadataCatalogRecord>,
        onFlushBatch: suspend (Int) -> Unit
    ) {
        var pendingInBatch = 0
        reader.beginArray()
        while (reader.hasNext()) {
            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                reader.skipValue()
                continue
            }
            val record = readSingleRecord(reader)
            if (record != null) {
                batch.add(record)
                pendingInBatch++
                if (batch.size >= IMPORT_BATCH_SIZE) {
                    onFlushBatch(pendingInBatch)
                    pendingInBatch = 0
                }
            }
        }
        reader.endArray()
        if (pendingInBatch > 0) {
            onFlushBatch(pendingInBatch)
        }
    }

    private fun readSingleRecord(reader: JsonReader): MetadataCatalogRecord? {
        var driveFileId = ""
        var displayTitle = ""
        var author = ""
        var publisher = ""
        var seriesName = ""
        var franchiseName: String? = null
        var genre = ""
        var synopsis = ""
        var pageCount: Int? = null
        var rating: Float? = null
        var ratingsCount = 0
        var remoteCoverUrl: String? = null
        var status = MetadataStatus.FOUND

        reader.beginObject()
        while (reader.hasNext()) {
            val name = reader.nextName()
            if (reader.peek() == JsonToken.NULL) {
                reader.nextNull()
                continue
            }
            when (name) {
                "driveFileId" -> driveFileId = reader.nextString().trim()
                "displayTitle" -> displayTitle = reader.nextString().trim()
                "author", "authors" -> author = reader.nextString().trim()
                "publisher" -> publisher = PublisherNormalizer.normalize(reader.nextString())
                "seriesName", "seriesGroupName" -> seriesName = reader.nextString().trim()
                "franchiseName" -> franchiseName = reader.nextString().trim().takeIf { it.isNotBlank() }
                "genre", "normalizedGenre" -> genre = reader.nextString().trim()
                "synopsis" -> synopsis = reader.nextString().trim()
                "pageCount" -> pageCount = runCatching { reader.nextInt() }.getOrNull()?.takeIf { it > 0 }
                "rating", "averageRating" -> rating = runCatching { reader.nextDouble().toFloat() }.getOrNull()
                "ratingsCount" -> ratingsCount = runCatching { reader.nextInt() }.getOrDefault(0)
                "remoteCoverUrl" -> remoteCoverUrl = reader.nextString().trim().takeIf { it.isNotBlank() }
                "metadataStatus" -> {
                    val parsed = MetadataStatus.fromString(reader.nextString())
                    status = if (parsed == MetadataStatus.MANUAL || parsed == MetadataStatus.FOUND) {
                        MetadataStatus.FOUND
                    } else {
                        parsed
                    }
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        if (driveFileId.isBlank()) return null
        return MetadataCatalogRecord(
            driveFileId = driveFileId,
            displayTitle = displayTitle,
            author = author,
            publisher = publisher,
            seriesName = seriesName,
            franchiseName = franchiseName,
            genre = genre,
            synopsis = synopsis,
            pageCount = pageCount,
            rating = rating,
            ratingsCount = ratingsCount,
            remoteCoverUrl = remoteCoverUrl,
            metadataStatus = status
        )
    }

    private suspend fun writeExportToTempGzip(): Pair<File, Int> {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val targetFile = File(exportDir, CATALOG_FILE_NAME_GZ)
        val count = FileOutputStream(targetFile).use { fos ->
            writeCatalogGzipToStream(fos)
        }
        return targetFile to count
    }

    private suspend fun writeCatalogGzipToStream(outputStream: OutputStream): Int {
        val dao = databaseProvider().mediaItemDao()
        var exportedCount = 0

        GZIPOutputStream(BufferedOutputStream(outputStream, 32 * 1024)).use { gzipOut ->
            JsonWriter(OutputStreamWriter(gzipOut, StandardCharsets.UTF_8)).use { writer ->
                writer.beginObject()
                writer.name("schemaVersion").value(1)
                writer.name("exportedAt").value(System.currentTimeMillis())
                writer.name("items")
                writer.beginArray()

                var offset = 0
                while (true) {
                    val page = dao.getEnrichedItemsPage(limit = EXPORT_PAGE_SIZE, offset = offset)
                    if (page.isEmpty()) break
                    for (item in page) {
                        writer.beginObject()
                        writer.name("driveFileId").value(item.driveFileId)
                        writer.name("displayTitle").value(item.displayTitle)
                        writer.name("author").value(item.authors)
                        writer.name("publisher").value(PublisherNormalizer.normalize(item.publisher))
                        writer.name("seriesName").value(item.seriesGroupName)
                        if (!item.franchiseName.isNullOrBlank()) {
                            writer.name("franchiseName").value(item.franchiseName)
                        } else {
                            writer.name("franchiseName").nullValue()
                        }
                        writer.name("genre").value(item.normalizedGenre.ifBlank { item.genres })
                        writer.name("synopsis").value(item.synopsis)
                        val validPages = item.pageCount?.takeIf { it > 0 }
                        if (validPages != null) {
                            writer.name("pageCount").value(validPages.toLong())
                        } else {
                            writer.name("pageCount").nullValue()
                        }
                        if (item.averageRating != null) {
                            writer.name("rating").value(item.averageRating.toDouble())
                        } else {
                            writer.name("rating").nullValue()
                        }
                        writer.name("ratingsCount").value(item.ratingsCount)
                        if (!item.remoteCoverUrl.isNullOrBlank()) {
                            writer.name("remoteCoverUrl").value(item.remoteCoverUrl)
                        } else {
                            writer.name("remoteCoverUrl").nullValue()
                        }
                        writer.name("metadataStatus").value(item.metadataStatus.name)
                        writer.endObject()
                        exportedCount++
                    }
                    offset += page.size
                }

                writer.endArray()
                writer.endObject()
                writer.flush()
            }
        }
        return exportedCount
    }
}
