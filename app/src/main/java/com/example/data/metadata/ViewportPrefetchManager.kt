package com.example.data.metadata

import com.example.data.local.DriveShelfDatabase
import com.example.data.local.entity.MediaItemEntity
import com.example.domain.model.MetadataStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Controlled viewport prefetching queue for Library & Folders screens:
 * - Accepts currently visible items (after a 400ms UI scroll debounce).
 * - Only queues items that currently have no cover (`localCoverPath`, `remoteCoverUrl`, `thumbnailLink` all null/blank)
 *   and are either `PENDING` metadata or `.cbz` eligible for partial 1st/2nd-page cover extraction.
 * - Prioritizes the latest visible viewport, caps queue size in RAM, and processes strictly one-by-one
 *   through [MetadataEnricher] so API rate-limits and backoff are always respected.
 */
class ViewportPrefetchManager(
    private val databaseProvider: () -> DriveShelfDatabase,
    private val metadataEnricher: MetadataEnricher
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queueMutex = Mutex()
    private val pendingQueue = LinkedHashSet<String>()
    private val attemptedInSession = LinkedHashSet<String>()
    private var consumerJob: Job? = null

    companion object {
        private const val MAX_QUEUE_SIZE = 30
        private const val MAX_ATTEMPTED_CACHE = 4000
    }

    fun enqueueVisibleItems(visibleItems: List<MediaItemEntity>) {
        if (visibleItems.isEmpty()) return

        val candidateIds = visibleItems.mapNotNull { item ->
            val hasCover = !item.localCoverPath.isNullOrBlank() ||
                !item.remoteCoverUrl.isNullOrBlank() ||
                !item.thumbnailLink.isNullOrBlank()
            if (hasCover) return@mapNotNull null

            val eligible = item.metadataStatus == MetadataStatus.PENDING ||
                item.extension.equals("cbz", ignoreCase = true)
            if (!eligible) return@mapNotNull null

            item.driveFileId
        }
        if (candidateIds.isEmpty()) return

        scope.launch {
            var shouldStartConsumer = false
            queueMutex.withLock {
                // Prioritize the latest visible viewport by rebuilding queue with current viewport first
                val freshVisible = candidateIds.filter { it !in attemptedInSession }
                if (freshVisible.isEmpty()) return@withLock

                val reordered = LinkedHashSet<String>(MAX_QUEUE_SIZE)
                for (id in freshVisible) {
                    if (reordered.size >= MAX_QUEUE_SIZE) break
                    reordered.add(id)
                }
                for (oldId in pendingQueue) {
                    if (reordered.size >= MAX_QUEUE_SIZE) break
                    if (oldId !in attemptedInSession) {
                        reordered.add(oldId)
                    }
                }
                pendingQueue.clear()
                pendingQueue.addAll(reordered)

                if (consumerJob == null || consumerJob?.isActive != true) {
                    shouldStartConsumer = true
                }
            }

            if (shouldStartConsumer) {
                startConsumer()
            }
        }
    }

    private fun startConsumer() {
        consumerJob = scope.launch {
            while (isActive) {
                val nextId: String? = queueMutex.withLock {
                    val first = pendingQueue.firstOrNull()
                    if (first != null) {
                        pendingQueue.remove(first)
                        if (attemptedInSession.size >= MAX_ATTEMPTED_CACHE) {
                            attemptedInSession.iterator().let { it.next(); it.remove() }
                        }
                        attemptedInSession.add(first)
                    }
                    first
                }

                if (nextId == null) break

                val freshItem = runCatching {
                    databaseProvider().mediaItemDao().getByDriveFileId(nextId)
                }.getOrNull() ?: continue

                val stillMissingCover = freshItem.localCoverPath.isNullOrBlank() &&
                    freshItem.remoteCoverUrl.isNullOrBlank() &&
                    freshItem.thumbnailLink.isNullOrBlank()
                if (!stillMissingCover) continue

                runCatching {
                    metadataEnricher.enrichSingleItem(freshItem, force = false)
                }
            }
        }
    }
}
