package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Newspaper
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import coil.size.Scale
import coil.size.Size
import com.example.data.local.entity.MediaItemEntity
import com.example.data.media.DriveThumbnailRefreshInterceptor
import com.example.domain.model.MediaCategory
import com.example.domain.util.CoverUrlOptimizer
import com.example.domain.util.FilenameParser
import java.util.Locale

/**
 * Memory-safe cover loader with category-specific display priority:
 * - Books (`LIVROS`): high-res API cover (`remoteCoverUrl`) first, `_DriveShelf_Capas` / local cover as fallback.
 * - Comics & Magazines (`QUADRINHOS` / `REVISTAS`): `_DriveShelf_Capas` / native Drive thumbnail first, local edition cover second, `remoteCoverUrl` only as fallback.
 * - Grid/List mode (`highResolution = false`): CoverUrlOptimizer(=s600/zoom=2/medium), 300x450 + RGB_565 to save RAM.
 * - Details mode (`highResolution = true`): CoverUrlOptimizer(=s800/zoom=0/super), ARGB_8888 + Size.ORIGINAL without aggressive downscale.
 * - Sends X-DriveShelf-FileId & X-DriveShelf-HighRes headers for automatic 403 refresh and zoom=1 fallback.
 */
@Composable
fun MediaCoverImage(
    item: MediaItemEntity,
    highResolution: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coverCandidates = remember(
        item.category,
        item.remoteCoverUrl,
        item.thumbnailLink,
        item.localCoverPath,
        highResolution
    ) {
        CoverUrlOptimizer.resolveCoverCandidates(
            category = item.category,
            remoteCoverUrl = item.remoteCoverUrl,
            thumbnailLink = item.thumbnailLink,
            localCoverPath = item.localCoverPath,
            highRes = highResolution
        )
    }

    var candidateIndex by remember(coverCandidates) { mutableIntStateOf(0) }
    val coverModel = coverCandidates.getOrNull(candidateIndex)

    if (coverModel == null) {
        EditorialCoverFallback(item = item, modifier = modifier)
        return
    }

    val request = remember(coverModel, item.driveFileId, highResolution) {
        val builder = ImageRequest.Builder(context)
            .data(coverModel)
            .crossfade(180)
            .scale(Scale.FILL)

        if (highResolution) {
            builder
                .size(Size.ORIGINAL)
                .bitmapConfig(Bitmap.Config.ARGB_8888)
        } else {
            builder
                .size(Size(300, 450))
                .bitmapConfig(Bitmap.Config.RGB_565)
        }

        if (coverModel is String) {
            builder.addHeader(DriveThumbnailRefreshInterceptor.HEADER_DRIVE_FILE_ID, item.driveFileId)
            builder.addHeader(DriveThumbnailRefreshInterceptor.HEADER_HIGH_RES, if (highResolution) "1" else "0")
        }
        builder.build()
    }

    SubcomposeAsyncImage(
        model = request,
        contentDescription = "Capa de ${item.displayTitle}",
        contentScale = ContentScale.Crop,
        modifier = modifier,
        onError = {
            if (candidateIndex + 1 < coverCandidates.size) {
                candidateIndex += 1
            }
        },
        loading = { EditorialCoverFallback(item = item, modifier = Modifier.fillMaxSize()) },
        error = { EditorialCoverFallback(item = item, modifier = Modifier.fillMaxSize()) }
    )
}

@Composable
fun EditorialCoverFallback(
    item: MediaItemEntity,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val accentBrush = remember(item.category, cs) {
        when (item.category) {
            MediaCategory.LIVROS -> Brush.linearGradient(
                listOf(cs.surfaceContainerHigh, cs.primaryContainer.copy(alpha = 0.55f))
            )
            MediaCategory.QUADRINHOS -> Brush.linearGradient(
                listOf(cs.surfaceContainerHigh, cs.secondaryContainer.copy(alpha = 0.65f))
            )
            MediaCategory.REVISTAS -> Brush.linearGradient(
                listOf(cs.surfaceContainerHigh, cs.tertiaryContainer.copy(alpha = 0.55f))
            )
        }
    }

    val categoryIcon = when (item.category) {
        MediaCategory.LIVROS -> Icons.Outlined.AutoStories
        MediaCategory.QUADRINHOS -> Icons.Outlined.CollectionsBookmark
        MediaCategory.REVISTAS -> Icons.Outlined.Newspaper
    }

    Box(
        modifier = modifier
            .background(accentBrush)
            .padding(10.dp)
    ) {
        Icon(
            imageVector = categoryIcon,
            contentDescription = null,
            tint = cs.primary.copy(alpha = 0.22f),
            modifier = Modifier
                .size(44.dp)
                .align(Alignment.Center)
        )
        Column(
            modifier = Modifier.align(Alignment.BottomStart),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = item.displayTitle,
                style = MaterialTheme.typography.titleSmall,
                color = cs.onSurface.copy(alpha = 0.9f),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            if (item.authors.isNotBlank()) {
                Text(
                    text = item.authors,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun MediaGridCard(
    item: MediaItemEntity,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("media_grid_card_${item.driveFileId}")
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer),
        border = BorderStroke(0.5.dp, cs.outlineVariant)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
            ) {
                MediaCoverImage(
                    item = item,
                    highResolution = false,
                    modifier = Modifier.fillMaxSize()
                )

                // Top-left format badge
                if (item.extension.isNotBlank()) {
                    Surface(
                        color = cs.background.copy(alpha = 0.84f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                    ) {
                        Text(
                            text = item.extension.uppercase(Locale.ROOT),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.primary,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }

                // Top-right status badges (Favorite star + Offline downloaded)
                if (item.isFavorite || item.isDownloaded) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                    ) {
                        if (item.isFavorite) {
                            Surface(
                                color = cs.background.copy(alpha = 0.88f),
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(22.dp)
                                    .testTag("card_favorite_badge_${item.driveFileId}")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.Star,
                                        contentDescription = "Favorito",
                                        tint = cs.primary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }
                        if (item.isDownloaded) {
                            Surface(
                                color = cs.tertiaryContainer.copy(alpha = 0.94f),
                                shape = CircleShape,
                                modifier = Modifier.size(22.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.CloudDone,
                                        contentDescription = "Disponível offline",
                                        tint = cs.tertiary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Bottom-left star rating pill
                item.averageRating?.takeIf { it > 0f }?.let { rating ->
                    Surface(
                        color = cs.background.copy(alpha = 0.84f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Star,
                                contentDescription = "Avaliação",
                                tint = cs.primary,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = String.format(Locale.getDefault(), "%.1f", rating),
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurface
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.padding(
                    horizontal = if (compact) 8.dp else 10.dp,
                    vertical = if (compact) 7.dp else 9.dp
                ),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.displayTitle,
                    style = if (compact) MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold)
                    else MaterialTheme.typography.titleSmall,
                    color = cs.onSurface,
                    maxLines = if (compact) 2 else 2,
                    overflow = TextOverflow.Ellipsis
                )

                val subtitle = when {
                    item.authors.isNotBlank() -> item.authors
                    item.issueNumber.isNotBlank() -> item.issueNumber
                    else -> item.category.displayName
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun MediaCompactListRow(
    item: MediaItemEntity,
    onClick: () -> Unit,
    trailingAction: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("media_list_row_${item.driveFileId}")
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = cs.surfaceContainer,
        border = BorderStroke(0.5.dp, cs.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MediaCoverImage(
                item = item,
                highResolution = false,
                modifier = Modifier
                    .width(48.dp)
                    .height(70.dp)
                    .clip(RoundedCornerShape(8.dp))
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = item.displayTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                val secondary = listOfNotNull(
                    item.authors.takeIf { it.isNotBlank() },
                    item.issueNumber.takeIf { it.isNotBlank() },
                    item.drivePath.substringBeforeLast('/', "").takeIf { it.isNotBlank() }
                ).take(2).joinToString(" • ")

                if (secondary.isNotBlank()) {
                    Text(
                        text = secondary,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (item.extension.isNotBlank()) {
                        Text(
                            text = item.extension.uppercase(Locale.ROOT),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.primary
                        )
                    }
                    if (item.fileSizeBytes > 0L) {
                        Text(
                            text = FilenameParser.formatFileSize(item.fileSizeBytes),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant
                        )
                    }
                    item.averageRating?.takeIf { it > 0f }?.let { rating ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Star,
                                contentDescription = "Avaliação",
                                tint = cs.primary,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = String.format(Locale.getDefault(), "%.1f", rating),
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurface
                            )
                        }
                    }
                    if (item.isFavorite) {
                        Icon(
                            imageVector = Icons.Filled.Star,
                            contentDescription = "Favorito",
                            tint = cs.primary,
                            modifier = Modifier
                                .size(14.dp)
                                .testTag("list_favorite_badge_${item.driveFileId}")
                        )
                    }
                    if (item.isDownloaded) {
                        Icon(
                            imageVector = Icons.Filled.CloudDone,
                            contentDescription = "Baixado offline",
                            tint = cs.tertiary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            if (trailingAction != null) {
                Spacer(modifier = Modifier.width(8.dp))
                trailingAction()
            } else if (item.isDownloaded) {
                Icon(
                    imageVector = Icons.Filled.MenuBook,
                    contentDescription = "Disponível para leitura offline",
                    tint = cs.tertiary.copy(alpha = 0.8f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
