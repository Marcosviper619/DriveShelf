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
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * Dedicated background worker for Books-only batch enrichment:
 * - Processes strictly MediaCategory.LIVROS with metadataStatus == PENDING (or missing normalizedGenre).
 * - Uses MetadataEnricher (langRestrict=pt, Top-3 fusion, genre normalization) with safe 1.2s interval.
 * - Tracks daily counter + date (YYYY-MM-DD) in DataStore (default 800 books/day, configurable 200..900).
 * - On daily limit OR HTTP 429 / 403, ends cycle with Result.success and schedules continuation for tomorrow.
 */
class BookBatchEnrichmentWorker(
    appContext: Context,
    workerParams: WorkerParameters,
    private val mediaItemDao: MediaItemDao,
    private val metadataEnricher: MetadataEnricher,
    private val settingsRepository: SettingsRepository
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        settingsRepository.setBookBatchPaused(false)

        var processedInRun = 0
        var enrichedInRun = 0
        var shouldRescheduleTomorrow = false
        var statusNote = ""

        val initialSnap = settingsRepository.getSnapshot()
        setForeground(
            NotificationHelper.buildDataSyncForegroundInfo(
                context = applicationContext,
                notificationId = NotificationHelper.NOTIF_ID_BOOK_BATCH,
                channelId = NotificationHelper.CHANNEL_METADATA,
                title = "Enriquecimento de Livros",
                content = "Livros hoje: ${initialSnap.bookBatchProcessedToday} / ${initialSnap.bookBatchDailyLimit}",
                workId = id,
                progress = initialSnap.bookBatchProcessedToday,
                max = initialSnap.bookBatchDailyLimit.coerceAtLeast(1),
                indeterminate = false
            )
        )

        return try {
            while (!isStopped) {
                val snapBeforeBatch = settingsRepository.getSnapshot()
                val remainingToday = snapBeforeBatch.bookBatchDailyLimit - snapBeforeBatch.bookBatchProcessedToday
                if (remainingToday <= 0) {
                    shouldRescheduleTomorrow = true
                    statusNote = "Limite diário de ${snapBeforeBatch.bookBatchDailyLimit} livros atingido. Reagendado para amanhã."
                    break
                }

                val batch = mediaItemDao.getPendingOrUncategorizedBooks(
                    limit = remainingToday.coerceAtMost(100)
                )
                if (batch.isEmpty()) {
                    statusNote = "Todos os livros pendentes foram processados."
                    break
                }

                for (item in batch) {
                    if (isStopped) break

                    while (settingsRepository.getSnapshot().bookBatchPaused && !isStopped) {
                        val pausedSnap = settingsRepository.getSnapshot()
                        setForeground(
                            NotificationHelper.buildDataSyncForegroundInfo(
                                context = applicationContext,
                                notificationId = NotificationHelper.NOTIF_ID_BOOK_BATCH,
                                channelId = NotificationHelper.CHANNEL_METADATA,
                                title = "Enriquecimento de Livros (Pausado)",
                                content = "Livros hoje: ${pausedSnap.bookBatchProcessedToday} / ${pausedSnap.bookBatchDailyLimit}",
                                workId = id,
                                progress = pausedSnap.bookBatchProcessedToday,
                                max = pausedSnap.bookBatchDailyLimit.coerceAtLeast(1),
                                indeterminate = false
                            )
                        )
                        setProgress(
                            workDataOf(
                                PROGRESS_PROCESSED_TODAY to pausedSnap.bookBatchProcessedToday,
                                PROGRESS_DAILY_LIMIT to pausedSnap.bookBatchDailyLimit,
                                PROGRESS_ENRICHED to enrichedInRun,
                                PROGRESS_PAUSED to true
                            )
                        )
                        delay(700L)
                    }
                    if (isStopped) break

                    val currentSnap = settingsRepository.getSnapshot()
                    if (currentSnap.bookBatchProcessedToday >= currentSnap.bookBatchDailyLimit) {
                        shouldRescheduleTomorrow = true
                        statusNote = "Limite diário de ${currentSnap.bookBatchDailyLimit} livros atingido. Reagendado para amanhã."
                        break
                    }

                    val fresh = mediaItemDao.getByDriveFileId(item.driveFileId) ?: continue
                    if (fresh.category != MediaCategory.LIVROS) continue
                    val needsWork = fresh.metadataStatus == MetadataStatus.PENDING ||
                        (fresh.normalizedGenre.isBlank() &&
                            fresh.metadataStatus != MetadataStatus.MANUAL &&
                            fresh.metadataStatus != MetadataStatus.NOT_FOUND)
                    if (!needsWork) continue

                    val didEnrich = try {
                        metadataEnricher.enrichSingleItem(
                            item = fresh,
                            force = fresh.metadataStatus != MetadataStatus.PENDING,
                            respectRateLimit = true,
                            abortOnRateLimit = true,
                            minIntervalOverrideMs = SAFE_BOOK_INTERVAL_MS
                        )
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: RateLimitExceededException) {
                        shouldRescheduleTomorrow = true
                        statusNote = e.message ?: "Cota da Google Books API atingida (HTTP 429/403). Reagendado para amanhã."
                        break
                    } catch (_: Exception) {
                        false
                    }

                    if (didEnrich) enrichedInRun++
                    processedInRun++

                    val todayCount = settingsRepository.incrementBookBatchProcessedToday()
                    val dailyLimit = settingsRepository.getSnapshot().bookBatchDailyLimit

                    setForeground(
                        NotificationHelper.buildDataSyncForegroundInfo(
                            context = applicationContext,
                            notificationId = NotificationHelper.NOTIF_ID_BOOK_BATCH,
                            channelId = NotificationHelper.CHANNEL_METADATA,
                            title = "Enriquecimento de Livros",
                            content = "Livros hoje: $todayCount / $dailyLimit • $enrichedInRun enriquecidos",
                            workId = id,
                            progress = todayCount,
                            max = dailyLimit.coerceAtLeast(1),
                            indeterminate = false
                        )
                    )
                    setProgress(
                        workDataOf(
                            PROGRESS_PROCESSED_TODAY to todayCount,
                            PROGRESS_DAILY_LIMIT to dailyLimit,
                            PROGRESS_ENRICHED to enrichedInRun,
                            PROGRESS_PAUSED to false
                        )
                    )

                    if (todayCount >= dailyLimit) {
                        shouldRescheduleTomorrow = true
                        statusNote = "Limite diário de $dailyLimit livros atingido. Reagendado para amanhã."
                        break
                    }
                }

                if (shouldRescheduleTomorrow) break
            }

            settingsRepository.setBookBatchPaused(false)
            if (shouldRescheduleTomorrow && !isStopped) {
                scheduleNextDayContinuation(applicationContext, settingsRepository.getSnapshot().wifiOnlySyncAndDownloads)
            }

            Result.success(
                workDataOf(
                    PROGRESS_ENRICHED to enrichedInRun,
                    OUTPUT_PROCESSED_RUN to processedInRun,
                    OUTPUT_RESCHEDULED to shouldRescheduleTomorrow,
                    OUTPUT_NOTE to statusNote
                )
            )
        } catch (e: CancellationException) {
            settingsRepository.setBookBatchPaused(false)
            throw e
        } catch (e: Exception) {
            settingsRepository.setBookBatchPaused(false)
            Result.failure(workDataOf(OUTPUT_NOTE to (e.localizedMessage ?: "Erro no enriquecimento de livros.")))
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "driveshelf_book_batch_enrichment"
        const val PERIODIC_WORK_NAME = "driveshelf_book_batch_daily_periodic"
        const val NEXT_DAY_WORK_NAME = "driveshelf_book_batch_next_day"
        const val TAG_BOOK_BATCH = "driveshelf_tag_book_batch"

        const val SAFE_BOOK_INTERVAL_MS = 1200L

        const val PROGRESS_PROCESSED_TODAY = "processed_today"
        const val PROGRESS_DAILY_LIMIT = "daily_limit"
        const val PROGRESS_ENRICHED = "enriched"
        const val PROGRESS_PAUSED = "paused"
        const val OUTPUT_PROCESSED_RUN = "processed_run"
        const val OUTPUT_RESCHEDULED = "rescheduled"
        const val OUTPUT_NOTE = "note"

        fun scheduleNextDayContinuation(context: Context, wifiOnly: Boolean) {
            val now = ZonedDateTime.now()
            val tomorrowTarget = now.plusDays(1)
                .withHour(2)
                .withMinute(0)
                .withSecond(0)
                .withNano(0)
            val delayMinutes = Duration.between(now, tomorrowTarget)
                .toMinutes()
                .coerceAtLeast(60L)

            val constraints = Constraints.Builder()
                .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<BookBatchEnrichmentWorker>()
                .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
                .setConstraints(constraints)
                .addTag(TAG_BOOK_BATCH)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                NEXT_DAY_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}
