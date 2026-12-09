package com.example.workers

import android.content.Context
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.data.local.SettingsRepository
import com.example.data.local.dao.MediaItemDao
import com.example.data.media.LocalCoverExtractor
import com.example.data.remote.drive.DriveApiService
import com.example.data.storage.SafStorageManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Streams a Google Drive file directly to a SAF DocumentFile in 64KB chunks (zero full-file RAM buffering),
 * then extracts local cover art for EPUB/CBZ/PDF if the item lacks a definitive cover.
 */
class DownloadWorker(
    appContext: Context,
    workerParams: WorkerParameters,
    private val driveApi: DriveApiService,
    private val mediaItemDao: MediaItemDao,
    private val settingsRepository: SettingsRepository,
    private val safStorageManager: SafStorageManager
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val driveFileId = inputData.getString(KEY_DRIVE_FILE_ID) ?: return Result.failure()
        val item = mediaItemDao.getByDriveFileId(driveFileId) ?: return Result.failure(
            workDataOf(OUTPUT_ERROR to "Item não encontrado no catálogo.")
        )

        val settings = settingsRepository.getSnapshot()
        val safUri = settings.safTreeUri
        if (safUri.isNullOrBlank()) {
            return Result.failure(
                workDataOf(OUTPUT_ERROR to "Configure a pasta local (SAF) nas Configurações antes de baixar.")
            )
        }

        val notificationId = NotificationHelper.NOTIF_ID_DOWNLOAD_BASE + (driveFileId.hashCode() and 0x3FF)

        setForeground(
            NotificationHelper.buildDataSyncForegroundInfo(
                context = applicationContext,
                notificationId = notificationId,
                channelId = NotificationHelper.CHANNEL_DOWNLOADS,
                title = "Baixando ${item.displayTitle}",
                content = "Iniciando transferência…",
                workId = id,
                indeterminate = true
            )
        )

        var targetDoc: DocumentFile? = null
        return try {
            withContext(Dispatchers.IO) {
                val response = driveApi.downloadFile(fileId = driveFileId)
                if (!response.isSuccessful) {
                    throw IOException("Erro HTTP ${response.code()} ao baixar do Google Drive.")
                }
                val body = response.body() ?: throw IOException("Resposta vazia do Google Drive.")
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: item.fileSizeBytes

                targetDoc = safStorageManager.resolveOrCreateTargetFile(
                    safTreeUriString = safUri,
                    item = item,
                    folderMode = settings.downloadFolderMode
                )

                val outStream = applicationContext.contentResolver.openOutputStream(targetDoc!!.uri, "w")
                    ?: throw IOException("Não foi possível abrir fluxo de escrita SAF.")

                body.byteStream().use { input ->
                    outStream.use { output ->
                        val buffer = ByteArray(64 * 1024) // 64 KB streaming buffer
                        var downloaded = 0L
                        var lastProgressEmit = 0L

                        while (true) {
                            if (isStopped) throw CancellationException("Download cancelado.")
                            val bytesRead = input.read(buffer)
                            if (bytesRead == -1) break
                            output.write(buffer, 0, bytesRead)
                            downloaded += bytesRead

                            val now = System.currentTimeMillis()
                            if (now - lastProgressEmit >= 400L) {
                                lastProgressEmit = now
                                val percent = if (totalBytes > 0L) {
                                    ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                } else {
                                    0
                                }
                                setForeground(
                                    NotificationHelper.buildDataSyncForegroundInfo(
                                        context = applicationContext,
                                        notificationId = notificationId,
                                        channelId = NotificationHelper.CHANNEL_DOWNLOADS,
                                        title = "Baixando ${item.displayTitle}",
                                        content = if (totalBytes > 0L) "$percent% concluído" else "Transferindo…",
                                        workId = id,
                                        progress = percent,
                                        max = 100,
                                        indeterminate = totalBytes <= 0L
                                    )
                                )
                                setProgress(
                                    workDataOf(
                                        KEY_DRIVE_FILE_ID to driveFileId,
                                        PROGRESS_PERCENT to percent
                                    )
                                )
                            }
                        }
                        output.flush()
                    }
                }
            }

            val savedUri = targetDoc!!.uri

            // Post-download local cover extraction for EPUB, CBZ, PDF when item lacks definitive cover
            if (item.remoteCoverUrl.isNullOrBlank() && item.localCoverPath.isNullOrBlank()) {
                val extractedPath = LocalCoverExtractor.extractCoverIfSupported(
                    context = applicationContext,
                    driveFileId = driveFileId,
                    extension = item.extension,
                    documentUri = savedUri
                )
                if (!extractedPath.isNullOrBlank()) {
                    mediaItemDao.updateLocalCoverPath(driveFileId, extractedPath)
                }
            }

            // Local page-count fallback for downloaded PDF and CBZ when pageCount is missing
            if (item.pageCount == null || item.pageCount <= 0) {
                val countedPages = LocalCoverExtractor.countLocalPagesIfSupported(
                    context = applicationContext,
                    extension = item.extension,
                    documentUri = savedUri
                )
                if (countedPages != null && countedPages > 0) {
                    mediaItemDao.updatePageCount(driveFileId, countedPages)
                }
            }

            mediaItemDao.updateDownloadState(
                driveFileId = driveFileId,
                isDownloaded = true,
                localDocumentUri = savedUri.toString(),
                downloadedAt = System.currentTimeMillis()
            )

            Result.success(
                workDataOf(
                    KEY_DRIVE_FILE_ID to driveFileId,
                    OUTPUT_URI to savedUri.toString()
                )
            )
        } catch (e: CancellationException) {
            targetDoc?.delete()
            throw e
        } catch (e: Exception) {
            targetDoc?.delete()
            Result.failure(
                workDataOf(
                    KEY_DRIVE_FILE_ID to driveFileId,
                    OUTPUT_ERROR to (e.localizedMessage ?: "Falha ao baixar arquivo.")
                )
            )
        }
    }

    companion object {
        const val KEY_DRIVE_FILE_ID = "drive_file_id"
        const val PROGRESS_PERCENT = "percent"
        const val OUTPUT_URI = "local_uri"
        const val OUTPUT_ERROR = "error"
        const val TAG_DOWNLOAD = "driveshelf_download"

        fun uniqueNameFor(driveFileId: String): String = "driveshelf_dl_$driveFileId"
    }
}
