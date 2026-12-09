package com.example.workers

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.data.sync.DriveSyncEngine
import kotlinx.coroutines.CancellationException

class DriveSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters,
    private val syncEngine: DriveSyncEngine
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val fullReindex = inputData.getBoolean(KEY_FULL_REINDEX, false)

        setForeground(
            NotificationHelper.buildDataSyncForegroundInfo(
                context = applicationContext,
                notificationId = NotificationHelper.NOTIF_ID_SYNC,
                channelId = NotificationHelper.CHANNEL_SYNC,
                title = "DriveShelf — Sincronizando",
                content = "Conectando ao Google Drive…",
                workId = id
            )
        )

        return try {
            val summary = syncEngine.sync(fullReindex = fullReindex) { progress ->
                val text = "${progress.phaseLabel} (${progress.foldersScanned} pastas • ${progress.filesIndexed} arquivos)"
                setForeground(
                    NotificationHelper.buildDataSyncForegroundInfo(
                        context = applicationContext,
                        notificationId = NotificationHelper.NOTIF_ID_SYNC,
                        channelId = NotificationHelper.CHANNEL_SYNC,
                        title = "DriveShelf — Sincronizando",
                        content = text,
                        workId = id
                    )
                )
                setProgress(
                    workDataOf(
                        PROGRESS_PHASE to progress.phaseLabel,
                        PROGRESS_FOLDERS to progress.foldersScanned,
                        PROGRESS_FILES to progress.filesIndexed
                    )
                )
            }

            Result.success(
                workDataOf(
                    PROGRESS_FOLDERS to summary.foldersScanned,
                    PROGRESS_FILES to summary.filesIndexed,
                    OUTPUT_DELTA to summary.wasDeltaSync
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(
                workDataOf(OUTPUT_ERROR to (e.localizedMessage ?: "Erro durante a sincronização com o Google Drive."))
            )
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "driveshelf_google_drive_sync"
        const val KEY_FULL_REINDEX = "full_reindex"
        const val PROGRESS_PHASE = "phase"
        const val PROGRESS_FOLDERS = "folders_scanned"
        const val PROGRESS_FILES = "files_indexed"
        const val OUTPUT_DELTA = "was_delta_sync"
        const val OUTPUT_ERROR = "error_message"
    }
}
