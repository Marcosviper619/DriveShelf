package com.example.workers

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.data.local.SettingsRepository
import com.example.data.local.dao.MediaItemDao
import com.example.data.metadata.MetadataEnricher
import com.example.data.metadata.RateLimitExceededException
import com.example.domain.model.MediaCategory
import com.example.domain.model.MetadataStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

/**
 * Dedicated background worker for Comic Series batch enrichment:
 * - Groups pending MediaCategory.QUADRINHOS items by clean series name / parent folder.
 * - Queries Comic Vine AT MOST ONCE per unique series with a safe 1.5s interval and 180 series/hour cap.
 * - Propagates genre, publisher, and synopsis to ALL issues of the same series in Room in one shot.
 * - Stops cleanly and reschedules for the next hour if HTTP 420 / 429 is received or 180 series/hour is reached.
 */
class ComicSeriesBatchEnrichmentWorker(
    appContext: Context,
    workerParams: WorkerParameters,
    private val mediaItemDao: MediaItemDao,
    private val metadataEnricher: MetadataEnricher,
    private val settingsRepository: SettingsRepository
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        if (settingsRepository.getSnapshot().liteModeEnabled) {
            return Result.success(
                workDataOf(
                    OUTPUT_PROCESSED_SERIES to 0,
                    OUTPUT_ENRICHED_SERIES to 0,
                    OUTPUT_RESCHEDULED to false,
                    OUTPUT_NOTE to "Enriquecimento automático de HQs pausado pelo Modo Lite."
                )
            )
        }
        settingsRepository.setComicBatchPaused(false)

        var processedSeries = 0
        var enrichedSeries = 0
        var shouldRescheduleNextHour = false
        var statusNote = ""

        setForeground(
            NotificationHelper.buildDataSyncForegroundInfo(
                context = applicationContext,
                notificationId = NotificationHelper.NOTIF_ID_COMIC_BATCH,
                channelId = NotificationHelper.CHANNEL_METADATA,
                title = "Enriquecimento de Séries de HQs",
                content = "Agrupando séries pendentes…",
                workId = id,
                progress = 0,
                max = MAX_SERIES_PER_HOUR,
                indeterminate = true
            )
        )

        return try {
            val seriesSamples = mediaItemDao.getDistinctPendingComicSeriesSamples(limit = MAX_SERIES_PER_HOUR)
            if (seriesSamples.isEmpty()) {
                return Result.success(
                    workDataOf(
                        OUTPUT_PROCESSED_SERIES to 0,
                        OUTPUT_ENRICHED_SERIES to 0,
                        OUTPUT_RESCHEDULED to false,
                        OUTPUT_NOTE to "Todas as séries de quadrinhos já foram processadas."
                    )
                )
            }

            val totalInCycle = seriesSamples.size
            for (sample in seriesSamples) {
                if (isStopped) break
                if (settingsRepository.getSnapshot().liteModeEnabled) {
                    statusNote = "Enriquecimento automático de HQs pausado pelo Modo Lite."
                    break
                }
                if (processedSeries >= MAX_SERIES_PER_HOUR) {
                    shouldRescheduleNextHour = true
                    statusNote = "Limite seguro de $MAX_SERIES_PER_HOUR séries/hora atingido. Continuará na próxima hora."
                    break
                }

                while (settingsRepository.getSnapshot().comicBatchPaused && !isStopped) {
                    setForeground(
                        NotificationHelper.buildDataSyncForegroundInfo(
                            context = applicationContext,
                            notificationId = NotificationHelper.NOTIF_ID_COMIC_BATCH,
                            channelId = NotificationHelper.CHANNEL_METADATA,
                            title = "Séries de HQs (Pausado)",
                            content = "$processedSeries / $totalInCycle séries neste ciclo ($enrichedSeries enriquecidas)",
                            workId = id,
                            progress = processedSeries,
                            max = totalInCycle.coerceAtLeast(1),
                            indeterminate = false
                        )
                    )
                    setProgress(
                        workDataOf(
                            PROGRESS_PROCESSED_SERIES to processedSeries,
                            PROGRESS_TOTAL_CYCLE to totalInCycle,
                            PROGRESS_ENRICHED_SERIES to enrichedSeries,
                            PROGRESS_PAUSED to true
                        )
                    )
                    delay(700L)
                }
                if (isStopped) break

                // Re-fetch latest item status in case a sibling series already populated it
                val fresh = mediaItemDao.getByDriveFileId(sample.driveFileId) ?: continue
                if (fresh.category != MediaCategory.QUADRINHOS || fresh.metadataStatus != MetadataStatus.PENDING) {
                    continue
                }

                val didEnrich = try {
                    metadataEnricher.enrichSingleItem(
                        item = fresh,
                        force = false,
                        respectRateLimit = true,
                        abortOnRateLimit = true,
                        minIntervalOverrideMs = SAFE_COMIC_VINE_INTERVAL_MS
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: RateLimitExceededException) {
                    shouldRescheduleNextHour = true
                    statusNote = e.message ?: "Limite da Comic Vine atingido (HTTP 420/429). Reagendado para a próxima hora."
                    break
                } catch (_: Exception) {
                    false
                }

                if (didEnrich) enrichedSeries++
                processedSeries++

                setForeground(
                    NotificationHelper.buildDataSyncForegroundInfo(
                        context = applicationContext,
                        notificationId = NotificationHelper.NOTIF_ID_COMIC_BATCH,
                        channelId = NotificationHelper.CHANNEL_METADATA,
                        title = "Enriquecimento de Séries de HQs",
                        content = "$processedSeries / $totalInCycle séries • $enrichedSeries enriquecidas",
                        workId = id,
                        progress = processedSeries,
                        max = totalInCycle.coerceAtLeast(1),
                        indeterminate = false
                    )
                )
                setProgress(
                    workDataOf(
                        PROGRESS_PROCESSED_SERIES to processedSeries,
                        PROGRESS_TOTAL_CYCLE to totalInCycle,
                        PROGRESS_ENRICHED_SERIES to enrichedSeries,
                        PROGRESS_PAUSED to false
                    )
                )
            }

            if (!shouldRescheduleNextHour && !isStopped && processedSeries >= MAX_SERIES_PER_HOUR) {
                val remaining = mediaItemDao.getDistinctPendingComicSeriesSamples(limit = 1)
                if (remaining.isNotEmpty()) {
                    shouldRescheduleNextHour = true
                    statusNote = "Limite seguro de $MAX_SERIES_PER_HOUR séries/hora atingido. Continuará na próxima hora."
                }
            }

            settingsRepository.setComicBatchPaused(false)
            val finalSnap = settingsRepository.getSnapshot()
            if (shouldRescheduleNextHour && !isStopped && !finalSnap.liteModeEnabled) {
                scheduleNextHourContinuation(
                    context = applicationContext,
                    wifiOnly = finalSnap.wifiOnlySyncAndDownloads
                )
            }

            Result.success(
                workDataOf(
                    OUTPUT_PROCESSED_SERIES to processedSeries,
                    OUTPUT_ENRICHED_SERIES to enrichedSeries,
                    OUTPUT_RESCHEDULED to shouldRescheduleNextHour,
                    OUTPUT_NOTE to statusNote
                )
            )
        } catch (e: CancellationException) {
            settingsRepository.setComicBatchPaused(false)
            throw e
        } catch (e: Exception) {
            settingsRepository.setComicBatchPaused(false)
            Result.failure(workDataOf(OUTPUT_NOTE to (e.localizedMessage ?: "Erro no enriquecimento de HQs.")))
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "driveshelf_comic_series_batch_enrichment"
        const val NEXT_HOUR_WORK_NAME = "driveshelf_comic_series_batch_next_hour"
        const val TAG_COMIC_BATCH = "driveshelf_tag_comic_batch"
        const val TAG_COMIC_BATCH_QUOTA_RETRY = "driveshelf_tag_comic_batch_quota_retry"

        const val SAFE_COMIC_VINE_INTERVAL_MS = 1500L
        const val MAX_SERIES_PER_HOUR = 180

        const val PROGRESS_PROCESSED_SERIES = "processed_series"
        const val PROGRESS_TOTAL_CYCLE = "total_cycle"
        const val PROGRESS_ENRICHED_SERIES = "enriched_series"
        const val PROGRESS_PAUSED = "paused"
        const val OUTPUT_PROCESSED_SERIES = "processed_series"
        const val OUTPUT_ENRICHED_SERIES = "enriched_series"
        const val OUTPUT_RESCHEDULED = "rescheduled"
        const val OUTPUT_NOTE = "note"

        fun scheduleNextHourContinuation(context: Context, wifiOnly: Boolean) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<ComicSeriesBatchEnrichmentWorker>()
                .setInitialDelay(61L, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .addTag(TAG_COMIC_BATCH)
                .addTag(TAG_COMIC_BATCH_QUOTA_RETRY)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                NEXT_HOUR_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}
