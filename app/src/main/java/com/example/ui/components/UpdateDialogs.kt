package com.example.ui.components

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.update.AppUpdaterState
import com.example.data.update.ReleaseMetadata
import com.example.data.update.UpdateDownloadState
import com.example.domain.util.FilenameParser
import java.io.File

/**
 * Modal 1 — BEFORE updating ("Nova atualização disponível"):
 * Shows current -> remote version, publication date, formatted highlights,
 * live 64KB streaming progress with cancel, unknown-sources permission flow, and APK installation.
 */
@Composable
fun UpdateAvailableDialog(
    state: AppUpdaterState,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onDismissLater: () -> Unit,
    onIgnoreVersion: () -> Unit,
    canInstallPackages: () -> Boolean,
    onRefreshPermission: () -> Unit,
    buildUnknownSourcesIntent: () -> android.content.Intent,
    buildInstallApkIntent: (File) -> android.content.Intent
) {
    val remote = state.availableUpdate ?: return
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme

    var autoLaunchAttemptedForFile by remember(remote.versionCode) { mutableStateOf<String?>(null) }

    val unknownSourcesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        onRefreshPermission()
        val ready = state.downloadState as? UpdateDownloadState.ReadyToInstall
        if (ready != null && canInstallPackages()) {
            runCatching { context.startActivity(buildInstallApkIntent(ready.apkFile)) }
                .onFailure {
                    Toast.makeText(context, "Não foi possível abrir o instalador do Android.", Toast.LENGTH_SHORT).show()
                }
        }
    }

    // Auto-launch Android package installer once download completes if permission is already granted
    LaunchedEffect(state.downloadState) {
        val ready = state.downloadState as? UpdateDownloadState.ReadyToInstall
        if (ready != null && autoLaunchAttemptedForFile != ready.apkFile.absolutePath) {
            autoLaunchAttemptedForFile = ready.apkFile.absolutePath
            if (canInstallPackages()) {
                runCatching { context.startActivity(buildInstallApkIntent(ready.apkFile)) }
            }
        }
    }

    val isDownloading = state.downloadState is UpdateDownloadState.Downloading

    AlertDialog(
        onDismissRequest = { if (!isDownloading) onDismissLater() },
        containerColor = cs.surface,
        icon = {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(cs.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.SystemUpdate,
                    contentDescription = "Nova atualização disponível",
                    tint = cs.primary,
                    modifier = Modifier.size(26.dp)
                )
            }
        },
        title = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Nova atualização disponível",
                    style = MaterialTheme.typography.headlineSmall
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = cs.surfaceContainerHigh
                    ) {
                        Text(
                            text = "v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = cs.primaryContainer
                    ) {
                        Text(
                            text = "v${remote.versionName}",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
                if (remote.publishedAt.isNotBlank()) {
                    Text(
                        text = "Publicada em ${remote.publishedAt}",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "O que muda nesta atualização:",
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.primary
                )

                HighlightsList(
                    highlights = remote.highlights.ifEmpty {
                        listOf("Melhorias gerais de estabilidade e desempenho.")
                    }
                )

                when (val dl = state.downloadState) {
                    is UpdateDownloadState.Idle -> Unit

                    is UpdateDownloadState.Downloading -> {
                        HorizontalDivider()
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = cs.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Baixando atualização…",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = "${dl.percent}%",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = cs.primary
                                    )
                                }
                                if (dl.totalBytes > 0L) {
                                    LinearProgressIndicator(
                                        progress = { dl.percent / 100f },
                                        modifier = Modifier.fillMaxWidth(),
                                        color = cs.primary,
                                        trackColor = cs.surfaceVariant
                                    )
                                    Text(
                                        text = "${FilenameParser.formatFileSize(dl.downloadedBytes)} / ${FilenameParser.formatFileSize(dl.totalBytes)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSurfaceVariant
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        modifier = Modifier.fillMaxWidth(),
                                        color = cs.primary,
                                        trackColor = cs.surfaceVariant
                                    )
                                    Text(
                                        text = "${FilenameParser.formatFileSize(dl.downloadedBytes)} baixados",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    is UpdateDownloadState.ReadyToInstall -> {
                        HorizontalDivider()
                        if (state.needsInstallPermissionDialog || !canInstallPackages()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = cs.primaryContainer.copy(alpha = 0.35f),
                                border = BorderStroke(1.dp, cs.primary.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Filled.Security,
                                            contentDescription = null,
                                            tint = cs.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Permissão necessária no Android",
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                    }
                                    Text(
                                        text = "Habilite \"Instalar apps desconhecidos\" para o DriveShelf nas Configurações do sistema para concluir a atualização.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant
                                    )
                                    FilledTonalButton(
                                        onClick = {
                                            unknownSourcesLauncher.launch(buildUnknownSourcesIntent())
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("open_unknown_sources_settings_button")
                                    ) {
                                        Text("Abrir permissão de instalação")
                                    }
                                }
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = cs.tertiaryContainer.copy(alpha = 0.55f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.CheckCircle,
                                        contentDescription = null,
                                        tint = cs.tertiary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = "Download concluído! Pronto para instalar.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onTertiaryContainer
                                    )
                                }
                            }
                        }
                    }

                    is UpdateDownloadState.Failed -> {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = cs.errorContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = dl.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.error,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            when (val dl = state.downloadState) {
                is UpdateDownloadState.Downloading -> {
                    OutlinedButton(
                        onClick = onCancelDownload,
                        modifier = Modifier.testTag("update_cancel_download_button")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Cancelar download")
                    }
                }

                is UpdateDownloadState.ReadyToInstall -> {
                    Button(
                        onClick = {
                            if (canInstallPackages()) {
                                runCatching { context.startActivity(buildInstallApkIntent(dl.apkFile)) }
                                    .onFailure {
                                        Toast.makeText(
                                            context,
                                            "Erro ao iniciar instalador: ${it.localizedMessage}",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                            } else {
                                unknownSourcesLauncher.launch(buildUnknownSourcesIntent())
                            }
                        },
                        modifier = Modifier.testTag("update_install_now_button")
                    ) {
                        Icon(Icons.Filled.InstallMobile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Instalar agora")
                    }
                }

                is UpdateDownloadState.Idle, is UpdateDownloadState.Failed -> {
                    Button(
                        onClick = onStartDownload,
                        modifier = Modifier.testTag("update_now_button")
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Atualizar agora")
                    }
                }
            }
        },
        dismissButton = {
            if (!isDownloading) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = onIgnoreVersion,
                        modifier = Modifier.testTag("update_ignore_version_button")
                    ) {
                        Text("Ignorar", color = cs.onSurfaceVariant)
                    }
                    TextButton(
                        onClick = onDismissLater,
                        modifier = Modifier.testTag("update_later_button")
                    ) {
                        Text("Depois")
                    }
                }
            }
        }
    )
}

/**
 * Modal 2 — AFTER updating ("DriveShelf atualizado!"):
 * Reads bundled assets/whats_new.json (100% offline) and highlights every change in the newly installed version.
 */
@Composable
fun WhatsNewDialog(
    metadata: ReleaseMetadata?,
    onContinue: () -> Unit
) {
    if (metadata == null) return
    val cs = MaterialTheme.colorScheme

    AlertDialog(
        onDismissRequest = onContinue,
        containerColor = cs.surface,
        icon = {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(cs.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.NewReleases,
                    contentDescription = "DriveShelf atualizado",
                    tint = cs.primary,
                    modifier = Modifier.size(28.dp)
                )
            }
        },
        title = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "DriveShelf atualizado!",
                    style = MaterialTheme.typography.headlineSmall
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = cs.primaryContainer
                    ) {
                        Text(
                            text = "v${metadata.versionName}",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    if (metadata.publishedAt.isNotBlank()) {
                        Text(
                            text = metadata.publishedAt,
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "O que mudou nesta versão:",
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.primary
                )
                HighlightsList(
                    highlights = metadata.highlights.ifEmpty {
                        listOf("Melhorias gerais de estabilidade e desempenho.")
                    }
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onContinue,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("whats_new_continue_button")
            ) {
                Text("Continuar")
            }
        }
    )
}

@Composable
private fun HighlightsList(highlights: List<String>) {
    val cs = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        highlights.forEach { entry ->
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = cs.surfaceContainer,
                border = BorderStroke(0.5.dp, cs.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = entry,
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurface
                    )
                }
            }
        }
    }
}
