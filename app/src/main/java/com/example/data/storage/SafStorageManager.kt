package com.example.data.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.data.local.entity.MediaItemEntity
import com.example.domain.model.DownloadFolderMode
import com.example.domain.model.SupportedFormats
import java.io.IOException

/**
 * Zero-permission Storage Access Framework (SAF) manager for downloads and external reader integration.
 */
class SafStorageManager(private val context: Context) {

    fun persistTreePermission(uri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, flags)
        }
    }

    fun getTreeDisplayLabel(uri: Uri): String {
        val doc = DocumentFile.fromTreeUri(context, uri)
        return doc?.name?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast(':')
            ?: uri.toString()
    }

    fun resolveOrCreateTargetFile(
        safTreeUriString: String,
        item: MediaItemEntity,
        folderMode: DownloadFolderMode
    ): DocumentFile {
        val treeUri = Uri.parse(safTreeUriString)
        val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IOException("Pasta local SAF inacessível. Selecione novamente nas Configurações.")

        if (!rootDoc.canWrite()) {
            throw IOException("Sem permissão de escrita na pasta SAF selecionada.")
        }

        val targetDir: DocumentFile = when (folderMode) {
            DownloadFolderMode.FLAT_ROOT -> rootDoc
            DownloadFolderMode.BY_CATEGORY -> {
                findOrCreateDir(rootDoc, item.category.folderName)
            }
            DownloadFolderMode.MIRROR_SUBFOLDERS -> {
                val relativeSegments = item.drivePath
                    .split('/')
                    .dropLast(1) // Drop fileName, keep folder hierarchy
                    .map { sanitizeSegment(it) }
                    .filter { it.isNotBlank() }

                var current = rootDoc
                for (segment in relativeSegments) {
                    current = findOrCreateDir(current, segment)
                }
                current
            }
        }

        val safeFileName = sanitizeFileName(item.fileName)
        // Remove existing file with same name before writing cleanly
        targetDir.findFile(safeFileName)?.delete()

        val exactMime = SupportedFormats.mimeTypeForExtension(item.extension)
        return targetDir.createFile(exactMime, safeFileName)
            ?: throw IOException("Não foi possível criar o arquivo \"$safeFileName\" na pasta SAF.")
    }

    fun deleteLocalFile(localDocumentUri: String?): Boolean {
        if (localDocumentUri.isNullOrBlank()) return false
        return runCatching {
            val uri = Uri.parse(localDocumentUri)
            val doc = DocumentFile.fromSingleUri(context, uri)
            doc?.delete() ?: false
        }.getOrDefault(false)
    }

    fun existsLocally(localDocumentUri: String?): Boolean {
        if (localDocumentUri.isNullOrBlank()) return false
        return runCatching {
            val uri = Uri.parse(localDocumentUri)
            DocumentFile.fromSingleUri(context, uri)?.exists() == true
        }.getOrDefault(false)
    }

    /**
     * Builds an ACTION_VIEW intent with exact MIME type and SAF read permission grant,
     * compatible with KOReader, Mihon, ReadEra, Moon+ Reader, and standard Android readers.
     */
    fun buildOpenInReaderIntent(localDocumentUri: String, extension: String): Intent {
        val uri = Uri.parse(localDocumentUri)
        val exactMime = SupportedFormats.mimeTypeForExtension(extension)
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, exactMime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return Intent.createChooser(viewIntent, "Abrir no Leitor").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun findOrCreateDir(parent: DocumentFile, name: String): DocumentFile {
        val existing = parent.findFile(name)
        if (existing != null && existing.isDirectory) return existing
        return parent.createDirectory(name)
            ?: throw IOException("Não foi possível criar a subpasta \"$name\" via SAF.")
    }

    private fun sanitizeSegment(name: String): String =
        name.replace(Regex("""[\\/:*?"<>|]"""), "_").trim().take(80)

    private fun sanitizeFileName(name: String): String =
        name.replace(Regex("""[\\/:*?"<>|]"""), "_").trim().ifBlank { "arquivo_driveshelf" }
}
