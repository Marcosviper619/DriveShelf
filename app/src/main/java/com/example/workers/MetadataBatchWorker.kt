package com.example.workers

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.data.local.SettingsRepository
import com.example.data.local.dao.FolderDao
import com.example.data.local.dao.MediaItemDao
import com.example.data.metadata.MetadataEnricher
import com.example.domain.model.MediaCategory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * Controlled user-triggered batch metadata worker with real-time progress, pause/resume, and cancel.
 * NEVER auto-triggered after Drive sync.
 */
class MetadataBatchWorker(
    appContext: Context,
    workerParams: WorkerParameters,
    private val mediaItemDao: MediaItemDao,
    private val folderDao: FolderDao,
    private val metadataEnricher: MetadataEnricher,
    private val settingsRepository: SettingsRepository
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val folderId = inputData.getString(KEY_FOLDER_ID)
        val seriesGroupName = inputData.getString(KEY_SERIES_GROUP_NAME)
        val category = inputData.getString(KEY_CATEGORY)?.let { MediaCategory.fromString(it) }
        val format = inputData.getString(KEY_FORMAT)
        val downloadedOnly = inputData.getBoolean(KEY_DOWNLOADED_ONLY, false)
        val label = inputData.getString(KEY_SCOPE_LABEL) ?: "Seleção atual"

        settingsRepository.setMetadataBatchPaused(false)

        val folderPathPrefix = folderId?.let { id ->
            folderDao.getById(id)?.fullPath?.let { "$it/%" }
        }

        var processed = 0
        var enriched = 0
        var totalEstimate = 0

        setForeground(
            NotificationHelper.buildDataSyncForegroundInfo(
                context = applicationContext,
                notificationId = NotificationHelper.NOTIF_ID_METADATA,
                channelId = NotificationHelper.CHANNEL_METADATA,
                title = "Metadados — $label",
                content = "Preparando itens pendentes…",
                workId = id
            )
        )

        return try {
            while (!isStopped) {
                val batch = mediaItemDao.getPendingItemsForBatch(
                    category = category,
                    format = format,
                    downloadedOnly = downloadedOnly,
                    folderId = folderId,
                    folderPathPrefix = folderPathPrefix,
                    seriesGroupName = seriesGroupName,
                    limit = 200
                )
                if (batch.isEmpty()) break
                if (totalEstimate == 0) totalEstimate = batch.size
                else if (processed + batch.size > totalEstimate) totalEstimate = processed + batch.size

                for (item in batch) {
                    if (isStopped) break

                    // Support pause & resume cleanly
                    while (settingsRepository.getSnapshot().metadataBatchPaused && !isStopped) {
                        setForeground(
                            NotificationHelper.buildDataSyncForegroundInfo(
                                context = applicationContext,
                                notificationId = NotificationHelper.NOTIF_ID_METADATA,
                                channelId = NotificationHelper.CHANNEL_METADATA,
                                title = "Metadados (Pausado) — $label",
                                content = "$processed de $totalEstimate processados ($enriched encontrados)",
                                workId = id,
                                progress = processed,
                                max = totalEstimate.coerceAtLeast(1),
                                indeterminate = false
                            )
                        )
                        setProgress(
                            workDataOf(
                                PROGRESS_PROCESSED to processed,
                                PROGRESS_TOTAL to totalEstimate,
                                PROGRESS_ENRICHED to enriched,
                                PROGRESS_PAUSED to true,
                                PROGRESS_LABEL to label
                            )
                        )
                        delay(700L)
                    }
                    if (isStopped) break

                    // Re-fetch latest item status in case Series inheritance already updated siblings!
                    val fresh = mediaItemDao.getByDriveFileId(item.driveFileId) ?: continue
                    val didEnrich = runCatching {
                        metadataEnricher.enrichSingleItem(fresh, force = false)
                    }.getOrDefault(false)
                    if (didEnrich) enriched++
                    processed++

                    setForeground(
                        NotificationHelper.buildDataSyncForegroundInfo(
                            context = applicationContext,
                            notificationId = NotificationHelper.NOTIF_ID_METADATA,
                            channelId = NotificationHelper.CHANNEL_METADATA,
                            title = "Metadados — $label",
                            content = "$processed de $totalEstimate • $enriched atualizados",
                            workId = id,
                            progress = processed,
                            max = totalEstimate.coerceAtLeast(1),
                            indeterminate = false
                        )
                    )
                    setProgress(
                        workDataOf(
                            PROGRESS_PROCESSED to processed,
                            PROGRESS_TOTAL to totalEstimate,
                            PROGRESS_ENRICHED to enriched,
                            PROGRESS_PAUSED to false,
                            PROGRESS_LABEL to label
                        )
                    )
                }
            }

            settingsRepository.setMetadataBatchPaused(false)
            Result.success(
                workDataOf(
                    PROGRESS_PROCESSED to processed,
                    PROGRESS_TOTAL to totalEstimate,
                    PROGRESS_ENRICHED to enriched
                )
            )
        } catch (e: CancellationException) {
            settingsRepository.setMetadataBatchPaused(false)
            throw e
        } catch (e: Exception) {
            settingsRepository.setMetadataBatchPaused(false)
            Result.failure(workDataOf(OUTPUT_ERROR to (e.localizedMessage ?: "Erro no lote de metadados.")))
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "driveshelf_metadata_batch"
        const val KEY_FOLDER_ID = "folder_id"
        const val KEY_SERIES_GROUP_NAME = "series_group_name"
        const val KEY_CATEGORY = "category"
        const val KEY_FORMAT = "format"
        const val KEY_DOWNLOADED_ONLY = "downloaded_only"
        const val KEY_SCOPE_LABEL = "scope_label"

        const val PROGRESS_PROCESSED = "processed"
        const val PROGRESS_TOTAL = "total"
        const val PROGRESS_ENRICHED = "enriched"
        const val PROGRESS_PAUSED = "paused"
        const val PROGRESS_LABEL = "label"
        const val OUTPUT_ERROR = "error"
    }
}
