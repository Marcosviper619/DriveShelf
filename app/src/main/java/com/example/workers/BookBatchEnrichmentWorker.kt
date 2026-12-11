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
 * Dedicated background worker for Books-only batch enrichment with 2-phase smart queue:
 * - Phase 1 (highest priority): strictly MediaCategory.LIVROS with metadataStatus == PENDING.
 * - Phase 2 (automatic page backfill): once zero PENDING books remain, processes already-enriched
 *   books (`metadataStatus == FOUND`) with missing `pageCount` and `pageCountChecked == false`,
 *   filling `pageCount` and any empty fields WITHOUT overwriting existing synopses or covers.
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
        val initialSnap = settingsRepository.getSnapshot()
        if (initialSnap.liteModeEnabled) {
            return Result.success(
                workDataOf(
                    OUTPUT_PROCESSED_RUN to 0,
                    OUTPUT_RESCHEDULED to false,
                    OUTPUT_NOTE to "Enriquecimento automático pausado pelo Modo Lite."
                )
            )
        }
        settingsRepository.setBookBatchPaused(false)

        var processedInRun = 0
        var enrichedInRun = 0
        var activePhase = PHASE_PENDING
        var shouldRescheduleTomorrow = false
        var statusNote = ""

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
                if (snapBeforeBatch.liteModeEnabled) {
                    statusNote = "Enriquecimento automático pausado pelo Modo Lite."
                    break
                }
                val remainingToday = snapBeforeBatch.bookBatchDailyLimit - snapBeforeBatch.bookBatchProcessedToday
                if (remainingToday <= 0) {
                    shouldRescheduleTomorrow = true
                    statusNote = "Limite diário de ${snapBeforeBatch.bookBatchDailyLimit} livros atingido. Reagendado para amanhã."
                    break
                }

                val batchLimit = remainingToday.coerceAtMost(100)
                val phase1Batch = mediaItemDao.getPendingBooksPhase1(limit = batchLimit)
                val batch = if (phase1Batch.isNotEmpty()) {
                    activePhase = PHASE_PENDING
                    phase1Batch
                } else {
                    val phase2Batch = mediaItemDao.getEnrichedBooksMissingPagesPhase2(limit = batchLimit)
                    if (phase2Batch.isNotEmpty()) {
                        activePhase = PHASE_BACKFILL_PAGES
                        phase2Batch
                    } else {
                        statusNote = "Todos os livros pendentes e contagens de páginas foram processados."
                        break
                    }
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
                                PROGRESS_PHASE to activePhase,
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

                    val didEnrich = if (activePhase == PHASE_PENDING) {
                        if (fresh.metadataStatus != MetadataStatus.PENDING) continue
                        try {
                            metadataEnricher.enrichSingleItem(
                                item = fresh,
                                force = false,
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
                    } else {
                        if (fresh.metadataStatus != MetadataStatus.FOUND ||
                            fresh.pageCountChecked ||
                            (fresh.pageCount != null && fresh.pageCount > 0)
                        ) {
                            continue
                        }
                        try {
                            metadataEnricher.backfillBookPageCountPhase2(
                                item = fresh,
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
                    }

                    if (didEnrich) enrichedInRun++
                    processedInRun++

                    val todayCount = settingsRepository.incrementBookBatchProcessedToday()
                    val dailyLimit = settingsRepository.getSnapshot().bookBatchDailyLimit
                    val notifTitle = if (activePhase == PHASE_BACKFILL_PAGES) {
                        "Completando páginas de Livros"
                    } else {
                        "Enriquecimento de Livros"
                    }

                    setForeground(
                        NotificationHelper.buildDataSyncForegroundInfo(
                            context = applicationContext,
                            notificationId = NotificationHelper.NOTIF_ID_BOOK_BATCH,
                            channelId = NotificationHelper.CHANNEL_METADATA,
                            title = notifTitle,
                            content = "Livros hoje: $todayCount / $dailyLimit • $enrichedInRun atualizados",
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
                            PROGRESS_PHASE to activePhase,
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
            val finalSnap = settingsRepository.getSnapshot()
            if (shouldRescheduleTomorrow && !isStopped && !finalSnap.liteModeEnabled) {
                scheduleNextDayContinuation(applicationContext, finalSnap.wifiOnlySyncAndDownloads)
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
        const val TAG_BOOK_BATCH_PERIODIC = "driveshelf_tag_book_batch_periodic"
        const val TAG_BOOK_BATCH_QUOTA_RETRY = "driveshelf_tag_book_batch_quota_retry"

        const val PHASE_PENDING = "PHASE_PENDING"
        const val PHASE_BACKFILL_PAGES = "PHASE_BACKFILL_PAGES"

        const val SAFE_BOOK_INTERVAL_MS = 1200L

        const val PROGRESS_PROCESSED_TODAY = "processed_today"
        const val PROGRESS_DAILY_LIMIT = "daily_limit"
        const val PROGRESS_ENRICHED = "enriched"
        const val PROGRESS_PHASE = "phase"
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
                .addTag(TAG_BOOK_BATCH_QUOTA_RETRY)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                NEXT_DAY_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }
}
