package com.example.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.data.local.SettingsRepository
import com.squareup.moshi.Moshi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed class UpdateDownloadState {
    data object Idle : UpdateDownloadState()
    data class Downloading(
        val percent: Int,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : UpdateDownloadState()
    data class ReadyToInstall(val apkFile: File) : UpdateDownloadState()
    data class Failed(val message: String) : UpdateDownloadState()
}

data class AppUpdaterState(
    val isChecking: Boolean = false,
    val availableUpdate: ReleaseMetadata? = null,
    val downloadState: UpdateDownloadState = UpdateDownloadState.Idle,
    val needsInstallPermissionDialog: Boolean = false,
    val whatsNewModal: ReleaseMetadata? = null,
    val feedbackMessage: String? = null
)

/**
 * Self-hosted GitHub Releases in-app updater (Marcosviper619/DriveShelf):
 * - 6h throttled silent background check on app launch (and on-demand check in Settings).
 * - 64KB streaming APK download to cacheDir/updates/ with live progress and cancel support.
 * - Android 8.0+ canRequestPackageInstalls() flow + FileProvider ACTION_VIEW installation.
 * - Offline post-update "What's New" detection backed by bundled assets/whats_new.json.
 */
class AppUpdater(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val moshi: Moshi
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _state = MutableStateFlow(AppUpdaterState())
    val state: StateFlow<AppUpdaterState> = _state.asStateFlow()

    private var activeDownloadJob: Job? = null
    private var launchEvaluated = false

    fun getUpdatesDir(): File =
        File(context.cacheDir, UpdateConfig.UPDATES_CACHE_SUBDIR).apply { if (!exists()) mkdirs() }

    /**
     * Cleans stale APK update files from cache on app startup.
     */
    fun cleanupOldApks() {
        scope.launch {
            runCatching {
                val dir = File(context.cacheDir, UpdateConfig.UPDATES_CACHE_SUBDIR)
                if (dir.exists()) {
                    dir.listFiles()?.forEach { file ->
                        if (file.isFile && file.name.endsWith(".apk", ignoreCase = true)) {
                            file.delete()
                        }
                    }
                }
            }
        }
    }

    /**
     * Runs once per process launch:
     * 1. Evaluates post-update "What's New" modal (reads bundled assets/whats_new.json offline).
     * 2. Performs 6-hour throttled silent remote check against GitHub Releases version.json.
     */
    fun onAppLaunched() {
        if (launchEvaluated) return
        launchEvaluated = true
        scope.launch {
            evaluatePostUpdateWhatsNew()
            checkForUpdates(manual = false)
        }
    }

    private suspend fun evaluatePostUpdateWhatsNew() {
        val settings = settingsRepository.getSnapshot()
        val currentCode = BuildConfig.VERSION_CODE
        when {
            settings.lastSeenVersionCode == 0 -> {
                // Clean first installation: store current version without interrupting onboarding
                settingsRepository.setLastSeenVersionCode(currentCode)
            }
            currentCode > settings.lastSeenVersionCode -> {
                // User just updated the app! Show bundled offline "What's New" modal
                val bundled = readBundledWhatsNew() ?: ReleaseMetadata(
                    versionCode = currentCode,
                    versionName = BuildConfig.VERSION_NAME,
                    publishedAt = "",
                    highlights = listOf("Melhorias gerais de estabilidade e desempenho.")
                )
                _state.update { it.copy(whatsNewModal = bundled) }
            }
        }
    }

    fun readBundledWhatsNew(): ReleaseMetadata? {
        return runCatching {
            context.assets.open(UpdateConfig.BUNDLED_WHATS_NEW_ASSET).bufferedReader().use { reader ->
                val json = reader.readText()
                moshi.adapter(ReleaseMetadata::class.java).fromJson(json)
            }
        }.getOrNull()
    }

    fun openWhatsNewManually() {
        scope.launch {
            val bundled = readBundledWhatsNew() ?: ReleaseMetadata(
                versionCode = BuildConfig.VERSION_CODE,
                versionName = BuildConfig.VERSION_NAME,
                publishedAt = "",
                highlights = listOf("Melhorias gerais de estabilidade e desempenho.")
            )
            _state.update { it.copy(whatsNewModal = bundled) }
        }
    }

    fun dismissWhatsNewModal() {
        scope.launch {
            settingsRepository.setLastSeenVersionCode(BuildConfig.VERSION_CODE)
            _state.update { it.copy(whatsNewModal = null) }
        }
    }

    fun checkForUpdates(manual: Boolean) {
        scope.launch {
            val settings = settingsRepository.getSnapshot()
            val now = System.currentTimeMillis()

            if (!manual) {
                if (!settings.autoCheckUpdatesOnLaunch) return@launch
                if (now - settings.lastUpdateCheckTimestamp < UpdateConfig.AUTO_CHECK_INTERVAL_MS) {
                    return@launch
                }
            }

            _state.update { it.copy(isChecking = true, feedbackMessage = null) }
            try {
                val request = Request.Builder()
                    .url(UpdateConfig.VERSION_JSON_URL)
                    .header("Accept", "application/json")
                    .header("Cache-Control", "no-cache")
                    .build()

                val remote: ReleaseMetadata? = httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        if (manual) {
                            val msg = if (response.code == 404) {
                                "Nenhuma release publicada ainda em ${UpdateConfig.GITHUB_OWNER}/${UpdateConfig.GITHUB_REPO}."
                            } else {
                                "Erro HTTP ${response.code} ao verificar atualizações."
                            }
                            _state.update { it.copy(isChecking = false, feedbackMessage = msg) }
                        } else {
                            _state.update { it.copy(isChecking = false) }
                        }
                        return@launch
                    }
                    val body = response.body?.string().orEmpty()
                    moshi.adapter(ReleaseMetadata::class.java).fromJson(body)
                }

                settingsRepository.setLastUpdateCheckTimestamp(now)

                if (remote == null) {
                    _state.update {
                        it.copy(
                            isChecking = false,
                            feedbackMessage = if (manual) "Metadados de atualização inválidos." else null
                        )
                    }
                    return@launch
                }

                val isNewer = remote.versionCode > BuildConfig.VERSION_CODE
                val isIgnored = !manual && remote.versionCode == settings.ignoredUpdateVersionCode

                if (isNewer && !isIgnored) {
                    _state.update {
                        it.copy(
                            isChecking = false,
                            availableUpdate = remote,
                            downloadState = UpdateDownloadState.Idle,
                            needsInstallPermissionDialog = false
                        )
                    }
                } else {
                    _state.update {
                        it.copy(
                            isChecking = false,
                            feedbackMessage = if (manual) {
                                "Você já está na versão mais recente (v${BuildConfig.VERSION_NAME})."
                            } else {
                                null
                            }
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Silent failure on automatic startup check; show clear feedback on manual check
                _state.update {
                    it.copy(
                        isChecking = false,
                        feedbackMessage = if (manual) {
                            "Não foi possível verificar atualizações: ${e.localizedMessage ?: "sem conexão"}"
                        } else {
                            null
                        }
                    )
                }
            }
        }
    }

    fun startDownload() {
        val metadata = _state.value.availableUpdate ?: return
        val apkUrl = metadata.apkUrl.ifBlank {
            "https://github.com/${UpdateConfig.GITHUB_OWNER}/${UpdateConfig.GITHUB_REPO}/releases/latest/download/DriveShelf.apk"
        }

        activeDownloadJob?.cancel()
        activeDownloadJob = scope.launch {
            val targetFile = File(getUpdatesDir(), UpdateConfig.UPDATE_APK_FILENAME)
            if (targetFile.exists()) targetFile.delete()

            _state.update {
                it.copy(
                    downloadState = UpdateDownloadState.Downloading(
                        percent = 0,
                        downloadedBytes = 0L,
                        totalBytes = 0L
                    ),
                    needsInstallPermissionDialog = false
                )
            }

            try {
                val request = Request.Builder().url(apkUrl).build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("Erro HTTP ${response.code} ao baixar o APK.")
                    }
                    val body = response.body ?: throw IOException("Resposta vazia ao baixar atualização.")
                    val totalBytes = body.contentLength().coerceAtLeast(0L)

                    body.byteStream().use { input ->
                        FileOutputStream(targetFile).use { output ->
                            val buffer = ByteArray(64 * 1024) // 64KB streaming buffer
                            var downloaded = 0L
                            var lastEmit = 0L

                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read

                                val now = System.currentTimeMillis()
                                if (now - lastEmit >= 200L) {
                                    lastEmit = now
                                    val percent = if (totalBytes > 0L) {
                                        ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                    } else {
                                        0
                                    }
                                    _state.update {
                                        it.copy(
                                            downloadState = UpdateDownloadState.Downloading(
                                                percent = percent,
                                                downloadedBytes = downloaded,
                                                totalBytes = totalBytes
                                            )
                                        )
                                    }
                                }
                            }
                            output.flush()
                        }
                    }
                }

                _state.update {
                    it.copy(
                        downloadState = UpdateDownloadState.ReadyToInstall(targetFile),
                        needsInstallPermissionDialog = !canRequestPackageInstalls()
                    )
                }
            } catch (e: CancellationException) {
                targetFile.delete()
                _state.update { it.copy(downloadState = UpdateDownloadState.Idle) }
                throw e
            } catch (e: Exception) {
                targetFile.delete()
                _state.update {
                    it.copy(
                        downloadState = UpdateDownloadState.Failed(
                            e.localizedMessage ?: "Falha ao baixar atualização."
                        )
                    )
                }
            }
        }
    }

    fun cancelDownload() {
        activeDownloadJob?.cancel()
        activeDownloadJob = null
        File(getUpdatesDir(), UpdateConfig.UPDATE_APK_FILENAME).delete()
        _state.update { it.copy(downloadState = UpdateDownloadState.Idle) }
    }

    fun dismissUpdateModal() {
        cancelDownload()
        _state.update {
            it.copy(
                availableUpdate = null,
                downloadState = UpdateDownloadState.Idle,
                needsInstallPermissionDialog = false
            )
        }
    }

    fun ignoreAvailableVersion() {
        val versionCode = _state.value.availableUpdate?.versionCode ?: return
        cancelDownload()
        scope.launch {
            settingsRepository.setIgnoredUpdateVersionCode(versionCode)
            _state.update {
                it.copy(
                    availableUpdate = null,
                    downloadState = UpdateDownloadState.Idle,
                    needsInstallPermissionDialog = false,
                    feedbackMessage = "Versão ignorada. Você ainda pode verificar manualmente em Configurações."
                )
            }
        }
    }

    fun canRequestPackageInstalls(): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun buildUnknownSourcesSettingsIntent(): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildInstallApkIntent(apkFile: File): Intent {
        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun refreshInstallPermissionState() {
        val canInstall = canRequestPackageInstalls()
        _state.update { it.copy(needsInstallPermissionDialog = !canInstall) }
    }

    fun clearFeedbackMessage() {
        _state.update { it.copy(feedbackMessage = null) }
    }

    suspend fun setAutoCheckEnabled(enabled: Boolean) = withContext(Dispatchers.IO) {
        settingsRepository.setAutoCheckUpdatesOnLaunch(enabled)
    }
}
