package com.example.di

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import coil.Coil
import coil.ImageLoader
import com.example.data.auth.DriveAuthManager
import com.example.data.local.DriveShelfDatabase
import com.example.data.local.SettingsRepository
import com.example.data.media.CoilImageLoaderFactory
import com.example.data.metadata.MetadataEnricher
import com.example.data.remote.drive.DriveApiService
import com.example.data.remote.drive.DriveAuthInterceptor
import com.example.data.remote.metadata.ComicVineApiService
import com.example.data.remote.metadata.GoogleBooksApiService
import com.example.data.remote.metadata.OpenLibraryApiService
import com.example.data.repository.LibraryRepository
import com.example.data.storage.CatalogReclassificationService
import com.example.data.storage.MetadataCatalogManager
import com.example.data.storage.OfflineTestModeManager
import com.example.data.storage.SafStorageManager
import com.example.data.storage.SqliteBackupManager
import com.example.data.sync.DriveSyncEngine
import com.example.workers.BookBatchEnrichmentWorker
import com.example.workers.ComicSeriesBatchEnrichmentWorker
import com.example.workers.DownloadWorker
import com.example.workers.DriveSyncWorker
import com.example.workers.MetadataBatchWorker
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit

/**
 * Manual Dependency Injection container (zero Hilt/Dagger) to keep KSP clean and fast
 * across Room, Moshi, WorkManager, and Jetpack Compose.
 */
class AppContainer(private val appContext: Context) {

    @Volatile
    private var _database: DriveShelfDatabase = DriveShelfDatabase.build(appContext)
    val database: DriveShelfDatabase get() = _database

    private val _databaseGeneration = MutableStateFlow(0)
    val databaseGeneration: StateFlow<Int> = _databaseGeneration.asStateFlow()

    val settingsRepository: SettingsRepository = SettingsRepository(appContext)
    val safStorageManager: SafStorageManager = SafStorageManager(appContext)

    val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val plainOkHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    val driveAuthManager: DriveAuthManager = DriveAuthManager(
        context = appContext,
        settingsRepository = settingsRepository,
        plainHttpClient = plainOkHttpClient,
        moshi = moshi
    )

    private val driveOkHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .addInterceptor(DriveAuthInterceptor(driveAuthManager))
        .build()

    val driveApiService: DriveApiService = Retrofit.Builder()
        .baseUrl(DriveApiService.BASE_URL)
        .client(driveOkHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(DriveApiService::class.java)

    private val metadataOkHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    val googleBooksApiService: GoogleBooksApiService = Retrofit.Builder()
        .baseUrl(GoogleBooksApiService.BASE_URL)
        .client(metadataOkHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(GoogleBooksApiService::class.java)

    val openLibraryApiService: OpenLibraryApiService = Retrofit.Builder()
        .baseUrl(OpenLibraryApiService.BASE_URL)
        .client(metadataOkHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(OpenLibraryApiService::class.java)

    val comicVineApiService: ComicVineApiService = Retrofit.Builder()
        .baseUrl(ComicVineApiService.BASE_URL)
        .client(metadataOkHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(ComicVineApiService::class.java)

    @Volatile
    private var currentImageLoaderLiteMode: Boolean = settingsRepository.isLowRamDeviceDetected()

    @Volatile
    private var _imageLoader: ImageLoader = CoilImageLoaderFactory.create(
        context = appContext,
        authManager = driveAuthManager,
        driveApiProvider = { driveApiService },
        mediaItemDaoProvider = { database.mediaItemDao() },
        liteMode = currentImageLoaderLiteMode
    )
    val imageLoader: ImageLoader get() = _imageLoader

    @Synchronized
    fun applyLiteModeImageLoader(liteMode: Boolean) {
        viewportPrefetchManager.setLiteModeActive(liteMode)
        if (liteMode == currentImageLoaderLiteMode) return
        currentImageLoaderLiteMode = liteMode
        val updated = CoilImageLoaderFactory.create(
            context = appContext,
            authManager = driveAuthManager,
            driveApiProvider = { driveApiService },
            mediaItemDaoProvider = { database.mediaItemDao() },
            liteMode = liteMode
        )
        _imageLoader = updated
        Coil.setImageLoader(updated)
    }

    val sharedMetadataEnricher: MetadataEnricher = MetadataEnricher(
        context = appContext,
        driveApi = driveApiService,
        googleBooksApi = googleBooksApiService,
        openLibraryApi = openLibraryApiService,
        comicVineApi = comicVineApiService,
        databaseProvider = { database },
        settingsRepository = settingsRepository
    )

    val viewportPrefetchManager: com.example.data.metadata.ViewportPrefetchManager =
        com.example.data.metadata.ViewportPrefetchManager(
            databaseProvider = { database },
            metadataEnricher = sharedMetadataEnricher,
            settingsRepository = settingsRepository
        )

    val metadataCatalogManager: MetadataCatalogManager = MetadataCatalogManager(
        context = appContext,
        databaseProvider = { database }
    )

    val catalogReclassificationService: CatalogReclassificationService = CatalogReclassificationService(
        databaseProvider = { database },
        settingsRepository = settingsRepository
    )

    val offlineTestModeManager: OfflineTestModeManager = OfflineTestModeManager(
        context = appContext,
        databaseProvider = { database },
        settingsRepository = settingsRepository,
        catalogReclassificationService = catalogReclassificationService
    )

    fun createMetadataEnricher(): MetadataEnricher = sharedMetadataEnricher

    fun createDriveSyncEngine(): DriveSyncEngine = DriveSyncEngine(
        driveApi = driveApiService,
        rootFolderDao = database.rootFolderDao(),
        folderDao = database.folderDao(),
        seriesDao = database.seriesDao(),
        mediaItemDao = database.mediaItemDao(),
        checkpointDao = database.syncCheckpointDao(),
        settingsRepository = settingsRepository,
        metadataCatalogManager = metadataCatalogManager,
        catalogReclassificationService = catalogReclassificationService
    )

    val libraryRepository: LibraryRepository = LibraryRepository(
        context = appContext,
        databaseProvider = { database },
        driveApi = driveApiService,
        metadataEnricher = sharedMetadataEnricher,
        settingsRepository = settingsRepository,
        safStorageManager = safStorageManager
    )

    val sqliteBackupManager: SqliteBackupManager = SqliteBackupManager(
        context = appContext,
        databaseProvider = { database },
        onDatabaseReplaced = { reopenDatabase() }
    )

    val appUpdater: com.example.data.update.AppUpdater = com.example.data.update.AppUpdater(
        context = appContext,
        settingsRepository = settingsRepository,
        moshi = moshi
    )

    val workerFactory: WorkerFactory = DriveShelfWorkerFactory(this)

    @Synchronized
    fun reopenDatabase() {
        _database = DriveShelfDatabase.build(appContext)
        _databaseGeneration.value = _databaseGeneration.value + 1
    }
}

class DriveShelfWorkerFactory(
    private val container: AppContainer
) : WorkerFactory() {

    override fun createWorker(
        appContext: Context,
        workerClassName: String,
        workerParameters: WorkerParameters
    ): ListenableWorker? {
        return when (workerClassName) {
            DriveSyncWorker::class.java.name -> DriveSyncWorker(
                appContext = appContext,
                workerParams = workerParameters,
                syncEngine = container.createDriveSyncEngine()
            )
            MetadataBatchWorker::class.java.name -> MetadataBatchWorker(
                appContext = appContext,
                workerParams = workerParameters,
                mediaItemDao = container.database.mediaItemDao(),
                folderDao = container.database.folderDao(),
                metadataEnricher = container.createMetadataEnricher(),
                settingsRepository = container.settingsRepository
            )
            BookBatchEnrichmentWorker::class.java.name -> BookBatchEnrichmentWorker(
                appContext = appContext,
                workerParams = workerParameters,
                mediaItemDao = container.database.mediaItemDao(),
                metadataEnricher = container.createMetadataEnricher(),
                settingsRepository = container.settingsRepository
            )
            ComicSeriesBatchEnrichmentWorker::class.java.name -> ComicSeriesBatchEnrichmentWorker(
                appContext = appContext,
                workerParams = workerParameters,
                mediaItemDao = container.database.mediaItemDao(),
                metadataEnricher = container.createMetadataEnricher(),
                settingsRepository = container.settingsRepository
            )
            DownloadWorker::class.java.name -> DownloadWorker(
                appContext = appContext,
                workerParams = workerParameters,
                driveApi = container.driveApiService,
                mediaItemDao = container.database.mediaItemDao(),
                settingsRepository = container.settingsRepository,
                safStorageManager = container.safStorageManager
            )
            else -> null
        }
    }
}
