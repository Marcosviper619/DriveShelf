package com.example.workers

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.data.local.SettingsRepository
import com.example.data.local.dao.FolderDao
import com.example.data.local.dao.MediaItemDao
import com.example.data.metadata.MetadataEnricher
import com.example.data.metadata.RateLimitExceededException
import com.example.domain.model.MediaCategory
import com.example.domain.model.MetadataStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * Controlled user-triggered batch metadata worker with real-time progress, pause/resume, and cancel.
 * NEVER auto-triggered after Drive sync.
 * Supports safe daily quota enforcement and automatic stop on HTTP 429 for Books-only batches.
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
        val enforceDailyBookLimit = inputData.getBoolean(KEY_ENFORCE_DAILY_BOOK_LIMIT, false)
        val category = if (enforceDailyBookLimit) {
            MediaCategory.LIVROS
        } else {
            inputData.getString(KEY_CATEGORY)?.let { MediaCategory.fromString(it) }
        }
        val format = inputData.getString(KEY_FORMAT)
        val downloadedOnly = inputData.getBoolean(KEY_DOWNLOADED_ONLY, false)
        val label = inputData.getString(KEY_SCOPE_LABEL) ?: if (enforceDailyBookLimit) {
            "Livros sem sinopse"
        } else {
            "Seleção atual"
        }

        settingsRepository.setMetadataBatchPaused(false)

        val folderPathPrefix = folderId?.let { id ->
            folderDao.getById(id)?.fullPath?.let { "$it/%" }
        }

        var processed = 0
        var enriched = 0
        var totalEstimate = 0
        var dailyLimitReached = false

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
                val snapshotBeforeBatch = settingsRepository.getSnapshot()
                val batchFetchLimit = if (enforceDailyBookLimit) {
                    val remaining = snapshotBeforeBatch.bookBatchDailyLimit - snapshotBeforeBatch.bookBatchProcessedToday
                    if (remaining <= 0) {
                        dailyLimitReached = true
                        break
                    }
                    remaining.coerceAtMost(200)
                } else {
                    200
                }

                val batch = mediaItemDao.getPendingItemsForBatch(
                    category = category,
                    format = format,
                    downloadedOnly = downloadedOnly,
                    folderId = folderId,
                    folderPathPrefix = folderPathPrefix,
                    seriesGroupName = seriesGroupName,
                    limit = batchFetchLimit
                )
                if (batch.isEmpty()) break
                if (totalEstimate == 0) totalEstimate = batch.size
                else if (processed + batch.size > totalEstimate) totalEstimate = processed + batch.size

                for (item in batch) {
                    if (isStopped) break

                    // Support pause & resume cleanly
                    while (settingsRepository.getSnapshot().metadataBatchPaused && !isStopped) {
                        val pausedSnap = settingsRepository.getSnapshot()
                        val pausedContent = if (enforceDailyBookLimit) {
                            "${pausedSnap.bookBatchProcessedToday} / ${pausedSnap.bookBatchDailyLimit} livros hoje ($enriched atualizados)"
                        } else {
                            "$processed de $totalEstimate processados ($enriched encontrados)"
                        }
                        val pausedProgress = if (enforceDailyBookLimit) pausedSnap.bookBatchProcessedToday else processed
                        val pausedMax = if (enforceDailyBookLimit) {
                            pausedSnap.bookBatchDailyLimit.coerceAtLeast(1)
                        } else {
                            totalEstimate.coerceAtLeast(1)
                        }
                        setForeground(
                            NotificationHelper.buildDataSyncForegroundInfo(
                                context = applicationContext,
                                notificationId = NotificationHelper.NOTIF_ID_METADATA,
                                channelId = NotificationHelper.CHANNEL_METADATA,
                                title = "Metadados (Pausado) — $label",
                                content = pausedContent,
                                workId = id,
                                progress = pausedProgress,
                                max = pausedMax,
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

                    if (enforceDailyBookLimit) {
                        val currentSnap = settingsRepository.getSnapshot()
                        if (currentSnap.bookBatchProcessedToday >= currentSnap.bookBatchDailyLimit) {
                            dailyLimitReached = true
                            break
                        }
                    }

                    // Re-fetch latest item status in case Series inheritance or user edit already updated it
                    val fresh = mediaItemDao.getByDriveFileId(item.driveFileId) ?: continue
                    if (enforceDailyBookLimit &&
                        (fresh.category != MediaCategory.LIVROS || fresh.metadataStatus != MetadataStatus.PENDING)
                    ) {
                        continue
                    }

                    val didEnrich = try {
                        metadataEnricher.enrichSingleItem(
                            item = fresh,
                            force = false,
                            respectRateLimit = true,
                            abortOnRateLimit = enforceDailyBookLimit
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: RateLimitExceededException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }

                    if (didEnrich) enriched++
                    processed++

                    val todayCount = if (enforceDailyBookLimit) {
                        settingsRepository.incrementBookBatchProcessedToday()
                    } else {
                        0
                    }
                    val dailyLimit = if (enforceDailyBookLimit) {
                        settingsRepository.getSnapshot().bookBatchDailyLimit
                    } else {
                        0
                    }

                    val notifContent = if (enforceDailyBookLimit) {
                        "$todayCount / $dailyLimit livros hoje • $enriched atualizados"
                    } else {
                        "$processed de $totalEstimate • $enriched atualizados"
                    }
                    val notifProgress = if (enforceDailyBookLimit) todayCount else processed
                    val notifMax = if (enforceDailyBookLimit) {
                        dailyLimit.coerceAtLeast(1)
                    } else {
                        totalEstimate.coerceAtLeast(1)
                    }

                    setForeground(
                        NotificationHelper.buildDataSyncForegroundInfo(
                            context = applicationContext,
                            notificationId = NotificationHelper.NOTIF_ID_METADATA,
                            channelId = NotificationHelper.CHANNEL_METADATA,
                            title = "Metadados — $label",
                            content = notifContent,
                            workId = id,
                            progress = notifProgress,
                            max = notifMax,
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

                    if (enforceDailyBookLimit && todayCount >= dailyLimit) {
                        dailyLimitReached = true
                        break
                    }
                }

                if (dailyLimitReached) break
            }

            settingsRepository.setMetadataBatchPaused(false)
            Result.success(
                workDataOf(
                    PROGRESS_PROCESSED to processed,
                    PROGRESS_TOTAL to totalEstimate,
                    PROGRESS_ENRICHED to enriched,
                    OUTPUT_DAILY_LIMIT_REACHED to dailyLimitReached
                )
            )
        } catch (e: CancellationException) {
            settingsRepository.setMetadataBatchPaused(false)
            throw e
        } catch (e: RateLimitExceededException) {
            settingsRepository.setMetadataBatchPaused(false)
            Result.failure(
                workDataOf(
                    OUTPUT_ERROR to (e.message ?: "Cota da Google Books API atingida (HTTP 429). Lote interrompido."),
                    OUTPUT_RATE_LIMITED to true
                )
            )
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
        const val KEY_ENFORCE_DAILY_BOOK_LIMIT = "enforce_daily_book_limit"

        const val PROGRESS_PROCESSED = "processed"
        const val PROGRESS_TOTAL = "total"
        const val PROGRESS_ENRICHED = "enriched"
        const val PROGRESS_PAUSED = "paused"
        const val PROGRESS_LABEL = "label"
        const val OUTPUT_ERROR = "error"
        const val OUTPUT_RATE_LIMITED = "rate_limited"
        const val OUTPUT_DAILY_LIMIT_REACHED = "daily_limit_reached"
    }
}
