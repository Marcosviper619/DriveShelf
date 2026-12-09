package com.example.ui.components

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderShared
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.remote.drive.DriveFileDto
import com.example.data.sync.DriveSyncEngine
import com.example.domain.model.MediaCategory
import com.example.ui.viewmodel.DriveFolderPickerState
import com.example.ui.viewmodel.DrivePickerSource

@Composable
fun DriveFolderPickerDialog(
    state: DriveFolderPickerState,
    onDismiss: () -> Unit,
    onSelectSource: (DrivePickerSource) -> Unit,
    onNavigateUp: () -> Unit,
    onOpenSubfolder: (DriveFileDto) -> Unit,
    onSelectRoot: (driveFolderId: String, name: String, category: MediaCategory) -> Unit
) {
    if (!state.isVisible) return

    var selectedCategory by remember { mutableStateOf(MediaCategory.LIVROS) }
    val currentNode = state.stack.lastOrNull()
    val isVirtualRoot = currentNode == null ||
        currentNode.id == DrivePickerSource.MY_DRIVE.rootId ||
        currentNode.id == DrivePickerSource.SHARED_WITH_ME.rootId

    LaunchedEffect(currentNode?.id) {
        if (currentNode != null && !isVirtualRoot) {
            selectedCategory = DriveSyncEngine.classifyCategoryByNameOrPath(
                nameOrPath = currentNode.name,
                fallback = selectedCategory
            )
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (state.stack.size > 1) {
                    IconButton(
                        onClick = onNavigateUp,
                        modifier = Modifier.testTag("drive_picker_up_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Voltar pasta"
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Selecionar pasta do Drive",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = state.stack.joinToString(" / ") { it.name },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    DrivePickerSource.entries.forEach { src ->
                        FilterChip(
                            selected = state.source == src,
                            onClick = { onSelectSource(src) },
                            label = {
                                Text(
                                    text = src.displayName,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (src == DrivePickerSource.SHARED_WITH_ME) {
                                        Icons.Filled.FolderShared
                                    } else {
                                        Icons.Filled.Folder
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            modifier = Modifier.testTag("picker_source_${src.name.lowercase()}")
                        )
                    }
                }

                Text(
                    text = "Classificar pasta selecionada como:",
                    style = MaterialTheme.typography.labelLarge
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    MediaCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(cat.displayName) },
                            modifier = Modifier.testTag("picker_category_${cat.name.lowercase()}")
                        )
                    }
                }

                HorizontalDivider()

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 300.dp)
                ) {
                    when {
                        state.isLoading -> {
                            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                        }
                        state.errorMessage != null -> {
                            Text(
                                text = state.errorMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(12.dp)
                            )
                        }
                        state.folders.isEmpty() -> {
                            Text(
                                text = if (state.source == DrivePickerSource.SHARED_WITH_ME && isVirtualRoot) {
                                    "Nenhuma pasta compartilhada encontrada nesta conta."
                                } else {
                                    "Nenhuma subpasta aqui. Você pode adicionar a pasta atual abaixo."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .padding(12.dp)
                            )
                        }
                        else -> {
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(state.folders, key = { it.id }) { folder ->
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onOpenSubfolder(folder) }
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = if (state.source == DrivePickerSource.SHARED_WITH_ME && isVirtualRoot) {
                                                    Icons.Filled.FolderShared
                                                } else {
                                                    Icons.Filled.Folder
                                                },
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Text(
                                                text = folder.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                modifier = Modifier.weight(1f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            IconButton(
                                                onClick = { onSelectRoot(folder.id, folder.name, selectedCategory) },
                                                modifier = Modifier.testTag("add_drive_folder_${folder.id}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Add,
                                                    contentDescription = "Adicionar ${folder.name}",
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (currentNode != null && !isVirtualRoot) {
                Button(
                    onClick = { onSelectRoot(currentNode.id, currentNode.name, selectedCategory) },
                    modifier = Modifier.testTag("confirm_current_drive_folder_button")
                ) {
                    Text("Usar \"${currentNode.name}\"")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("dismiss_drive_picker_button")
            ) {
                Text("Fechar")
            }
        }
    )
}
