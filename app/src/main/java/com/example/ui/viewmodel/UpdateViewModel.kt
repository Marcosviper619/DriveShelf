package com.example.ui.viewmodel

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.update.AppUpdater
import com.example.data.update.AppUpdaterState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File

class UpdateViewModel(
    private val appUpdater: AppUpdater
) : ViewModel() {

    val state: StateFlow<AppUpdaterState> = appUpdater.state

    fun onAppLaunched() = appUpdater.onAppLaunched()

    fun checkForUpdatesManually() = appUpdater.checkForUpdates(manual = true)

    fun startDownload() = appUpdater.startDownload()

    fun cancelDownload() = appUpdater.cancelDownload()

    fun dismissUpdateModal() = appUpdater.dismissUpdateModal()

    fun ignoreAvailableVersion() = appUpdater.ignoreAvailableVersion()

    fun openWhatsNewManually() = appUpdater.openWhatsNewManually()

    fun dismissWhatsNewModal() = appUpdater.dismissWhatsNewModal()

    fun canRequestPackageInstalls(): Boolean = appUpdater.canRequestPackageInstalls()

    fun refreshInstallPermissionState() = appUpdater.refreshInstallPermissionState()

    fun buildUnknownSourcesIntent(): Intent = appUpdater.buildUnknownSourcesSettingsIntent()

    fun buildInstallApkIntent(apkFile: File): Intent = appUpdater.buildInstallApkIntent(apkFile)

    fun setAutoCheckOnLaunch(enabled: Boolean) {
        viewModelScope.launch {
            appUpdater.setAutoCheckEnabled(enabled)
        }
    }

    fun clearFeedbackMessage() = appUpdater.clearFeedbackMessage()
}
