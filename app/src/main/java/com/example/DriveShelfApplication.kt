package com.example

import android.app.Application
import androidx.work.Configuration
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.example.di.AppContainer
import com.example.workers.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DriveShelfApplication : Application(), Configuration.Provider, ImageLoaderFactory {

    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        NotificationHelper.ensureChannels(this)
        container.appUpdater.cleanupOldApks()
        appScope.launch {
            val effectiveLiteMode = container.settingsRepository.initializeLiteModeDefaultIfUnset()
            container.applyLiteModeImageLoader(effectiveLiteMode)
            if (effectiveLiteMode) {
                container.libraryRepository.cancelAllAutoBatchEnrichmentForLiteMode()
            }
            container.catalogReclassificationService.reclassifyIfNeeded()
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(container.workerFactory)
            .build()

    override fun newImageLoader(): ImageLoader = container.imageLoader
}
