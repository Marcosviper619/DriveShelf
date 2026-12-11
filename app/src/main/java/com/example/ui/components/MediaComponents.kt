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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import coil.size.Size
import com.example.data.local.dao.LibraryCollectionSummary
import com.example.data.local.entity.MediaItemEntity
import com.example.data.media.DriveThumbnailRefreshInterceptor
import com.example.domain.model.MediaCategory
import com.example.domain.util.CoverUrlOptimizer
import com.example.domain.util.FilenameParser
import com.example.ui.theme.LocalLiteMode
import java.util.Locale
import kotlin.math.abs

/**
 * Memory-safe cover loader with category-specific display priority:
 * - Books (`LIVROS`): high-res API cover (`remoteCoverUrl`) first, `_DriveShelf_Capas` / local cover as fallback.
 * - Comics & Magazines (`QUADRINHOS` / `REVISTAS`): `_DriveShelf_Capas` / native Drive thumbnail first, local edition cover second, `remoteCoverUrl` only as fallback.
 * - Normal mode: Grid (=s600/zoom=2/medium, 300x450 + RGB_565), Details (=s800/zoom=0/super, ARGB_8888 + Size.ORIGINAL).
 * - Lite mode: Grid (=s240/zoom=1/small, 180x270 + RGB_565 + Precision.INEXACT, no crossfade), Details (=s480/zoom=1/medium, 360x540 + RGB_565, no crossfade).
 * - Sends X-DriveShelf-FileId, X-DriveShelf-HighRes & X-DriveShelf-LiteMode headers for automatic 403 refresh and zoom=1 fallback.
 */
@Composable
fun MediaCoverImage(
    item: MediaItemEntity,
    highResolution: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isLiteMode = LocalLiteMode.current
    val coverCandidates = remember(
        item.category,
        item.remoteCoverUrl,
        item.thumbnailLink,
        item.localCoverPath,
        highResolution,
        isLiteMode
    ) {
        CoverUrlOptimizer.resolveCoverCandidates(
            category = item.category,
            remoteCoverUrl = item.remoteCoverUrl,
            thumbnailLink = item.thumbnailLink,
            localCoverPath = item.localCoverPath,
            highRes = highResolution,
            liteMode = isLiteMode
        )
    }

    var candidateIndex by remember(coverCandidates) { mutableIntStateOf(0) }
    val coverModel = coverCandidates.getOrNull(candidateIndex)

    if (coverModel == null) {
        EditorialCoverFallback(item = item, modifier = modifier)
        return
    }

    val request = remember(coverModel, item.driveFileId, highResolution, isLiteMode) {
        val builder = ImageRequest.Builder(context)
            .data(coverModel)
            .scale(Scale.FILL)

        if (isLiteMode) {
            builder
                .crossfade(false)
                .precision(Precision.INEXACT)
                .bitmapConfig(Bitmap.Config.RGB_565)
                .size(if (highResolution) Size(360, 540) else Size(180, 270))
        } else {
            builder.crossfade(180)
            if (highResolution) {
                builder
                    .size(Size.ORIGINAL)
                    .bitmapConfig(Bitmap.Config.ARGB_8888)
            } else {
                builder
                    .size(Size(300, 450))
                    .bitmapConfig(Bitmap.Config.RGB_565)
            }
        }

        if (coverModel is String) {
            builder.addHeader(DriveThumbnailRefreshInterceptor.HEADER_DRIVE_FILE_ID, item.driveFileId)
            builder.addHeader(DriveThumbnailRefreshInterceptor.HEADER_HIGH_RES, if (highResolution) "1" else "0")
            builder.addHeader(DriveThumbnailRefreshInterceptor.HEADER_LITE_MODE, if (isLiteMode) "1" else "0")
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

private val EDITORIAL_COVER_PALETTES: List<Pair<Color, Color>> = listOf(
    Color(0xFF1F2B4D) to Color(0xFF39508A), // Deep Indigo Cobalt
    Color(0xFF3F1D2B) to Color(0xFF7D2E46), // Editorial Crimson Burgundy
    Color(0xFF18362D) to Color(0xFF2D6A56), // Forest Pine Emerald
    Color(0xFF422A1A) to Color(0xFF8C5327), // Warm Ochre Sienna
    Color(0xFF2E1E44) to Color(0xFF60408C), // Royal Ink Plum
    Color(0xFF183542) to Color(0xFF2D687E), // Slate Ocean Teal
    Color(0xFF3C2D18) to Color(0xFF7B602B), // Antique Bronze Gold
    Color(0xFF2B2A38) to Color(0xFF53516E), // Charcoal Graphite
    Color(0xFF3F1E22) to Color(0xFF8B3A3A), // Comic Brick Red
    Color(0xFF1B3338) to Color(0xFF3A7274)  // Deep Petrol
)

@Composable
fun EditorialCoverFallback(
    item: MediaItemEntity,
    modifier: Modifier = Modifier
) {
    val paletteKey = item.seriesGroupName.ifBlank { item.displayTitle }
    val palette = remember(paletteKey, item.category) {
        val hash = abs(paletteKey.lowercase(Locale.ROOT).hashCode())
        EDITORIAL_COVER_PALETTES[hash % EDITORIAL_COVER_PALETTES.size]
    }
    val accentBrush = remember(palette) {
        Brush.linearGradient(listOf(palette.first, palette.second))
    }

    val categoryIcon = when (item.category) {
        MediaCategory.LIVROS -> Icons.Outlined.AutoStories
        MediaCategory.QUADRINHOS -> Icons.Outlined.CollectionsBookmark
        MediaCategory.REVISTAS -> Icons.Outlined.Newspaper
    }

    Box(modifier = modifier.background(accentBrush)) {
        // Subtle editorial book/comic spine edge highlight
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .width(5.dp)
                .fillMaxSize()
                .background(Color.White.copy(alpha = 0.14f))
        )

        // Subtle dark readability scrim at bottom
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.45f to Color.Black.copy(alpha = 0.10f),
                        1.0f to Color.Black.copy(alpha = 0.56f)
                    )
                )
        )

        Icon(
            imageVector = categoryIcon,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.16f),
            modifier = Modifier
                .size(40.dp)
                .align(Alignment.Center)
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 10.dp, end = 8.dp, bottom = 9.dp, top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = item.displayTitle,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    lineHeight = 14.sp
                ),
                color = Color.White.copy(alpha = 0.95f),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            val secondary = item.seriesGroupName
                .takeIf { it.isNotBlank() && !it.equals(item.displayTitle, ignoreCase = true) }
                ?: item.authors.takeIf { it.isNotBlank() }
            if (!secondary.isNullOrBlank()) {
                Text(
                    text = secondary,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.74f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

fun LibraryCollectionSummary.toSampleMediaItemEntity(): MediaItemEntity = MediaItemEntity(
    driveFileId = sampleDriveFileId.ifBlank { singleDriveFileId },
    fileName = sampleDisplayTitle,
    displayTitle = if (itemCount > 1 && seriesGroupName.isNotBlank()) seriesGroupName else sampleDisplayTitle,
    authors = sampleAuthors,
    issueNumber = sampleIssueNumber,
    category = category,
    rootFolderId = "",
    parentFolderId = "",
    seriesGroupName = seriesGroupName,
    franchiseName = franchiseName,
    drivePath = sampleDrivePath,
    mimeType = "",
    extension = sampleExtension,
    fileSizeBytes = sampleFileSizeBytes,
    localCoverPath = sampleLocalCoverPath,
    remoteCoverUrl = sampleRemoteCoverUrl,
    thumbnailLink = sampleThumbnailLink,
    averageRating = averageRating,
    isFavorite = hasFavorite,
    isDownloaded = hasDownloaded
)

@Composable
fun CollectionAlbumCard(
    summary: LibraryCollectionSummary,
    columns: Int = 3,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val isUltraDense = columns >= 7
    val isDense = columns >= 5
    val isCompact = columns >= 3

    val cornerRadius = if (isDense) 10.dp else 12.dp
    val badgeInset = if (isDense) 4.dp else 6.dp
    val badgeFontSize = when {
        isUltraDense -> 8.5.sp
        isDense -> 9.5.sp
        else -> 10.5.sp
    }
    val titleStyle = when {
        isUltraDense -> MaterialTheme.typography.labelSmall.copy(
            fontSize = 10.5.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
        isDense -> MaterialTheme.typography.labelSmall.copy(
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
        isCompact -> MaterialTheme.typography.bodySmall.copy(
            fontWeight = FontWeight.SemiBold
        )
        else -> MaterialTheme.typography.titleSmall
    }
    val subtitleStyle = when {
        isUltraDense -> MaterialTheme.typography.labelSmall.copy(
            fontSize = 9.5.sp,
            lineHeight = 11.5.sp,
            fontWeight = FontWeight.Normal
        )
        isDense -> MaterialTheme.typography.labelSmall.copy(
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Normal
        )
        else -> MaterialTheme.typography.bodySmall
    }

    val sampleItem = remember(summary) { summary.toSampleMediaItemEntity() }
    val displayName = summary.seriesGroupName.ifBlank { summary.sampleDisplayTitle }
    val countLabel = if (summary.itemCount == 1) "1 edição" else "${summary.itemCount} edições"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("collection_album_card_${summary.collectionKey}")
            .clickable(onClick = onClick)
    ) {
        // Subtle stacked-album top deck visual cue
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (isDense) 6.dp else 10.dp)
                .height(if (isDense) 3.dp else 4.dp)
                .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                .background(cs.primary.copy(alpha = 0.35f))
        )

        val isLiteMode = LocalLiteMode.current
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(cornerRadius),
            colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer),
            elevation = if (isLiteMode) CardDefaults.cardElevation(defaultElevation = 0.dp) else CardDefaults.cardElevation(),
            border = BorderStroke(0.8.dp, cs.primary.copy(alpha = 0.28f))
        ) {
            Column {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(topStart = cornerRadius, topEnd = cornerRadius))
                ) {
                    MediaCoverImage(
                        item = sampleItem,
                        highResolution = false,
                        modifier = Modifier.fillMaxSize()
                    )

                    // Top-left collection badge with edition count
                    Surface(
                        color = cs.primaryContainer.copy(alpha = 0.94f),
                        shape = RoundedCornerShape(if (isDense) 5.dp else 7.dp),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(badgeInset)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.padding(
                                horizontal = if (isDense) 4.dp else 6.dp,
                                vertical = if (isDense) 1.5.dp else 2.5.dp
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CollectionsBookmark,
                                contentDescription = "Coleção",
                                tint = cs.onPrimaryContainer,
                                modifier = Modifier.size(if (isDense) 9.dp else 11.dp)
                            )
                            Text(
                                text = countLabel,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = badgeFontSize,
                                    lineHeight = badgeFontSize,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = cs.onPrimaryContainer,
                                maxLines = 1
                            )
                        }
                    }

                    if (summary.hasFavorite || summary.hasDownloaded) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(badgeInset)
                        ) {
                            if (summary.hasFavorite) {
                                Surface(
                                    color = cs.background.copy(alpha = 0.88f),
                                    shape = CircleShape,
                                    modifier = Modifier.size(if (isDense) 17.dp else 21.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Filled.Star,
                                            contentDescription = "Contém favoritos",
                                            tint = cs.primary,
                                            modifier = Modifier.size(if (isDense) 10.dp else 12.dp)
                                        )
                                    }
                                }
                            }
                            if (summary.hasDownloaded) {
                                Surface(
                                    color = cs.tertiaryContainer.copy(alpha = 0.94f),
                                    shape = CircleShape,
                                    modifier = Modifier.size(if (isDense) 17.dp else 21.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Filled.CloudDone,
                                            contentDescription = "Contém itens offline",
                                            tint = cs.tertiary,
                                            modifier = Modifier.size(if (isDense) 10.dp else 12.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier.padding(
                        horizontal = when {
                            isUltraDense -> 5.dp
                            isDense -> 6.dp
                            isCompact -> 8.dp
                            else -> 10.dp
                        },
                        vertical = when {
                            isUltraDense -> 4.dp
                            isDense -> 5.dp
                            isCompact -> 7.dp
                            else -> 9.dp
                        }
                    ),
                    verticalArrangement = Arrangement.spacedBy(if (isDense) 1.5.dp else 2.dp)
                ) {
                    Text(
                        text = displayName,
                        style = titleStyle,
                        color = cs.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = summary.franchiseName?.takeIf {
                            it.isNotBlank() && !it.equals(displayName, ignoreCase = true)
                        } ?: countLabel,
                        style = subtitleStyle,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun CollectionAlbumListRow(
    summary: LibraryCollectionSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val sampleItem = remember(summary) { summary.toSampleMediaItemEntity() }
    val displayName = summary.seriesGroupName.ifBlank { summary.sampleDisplayTitle }
    val countLabel = if (summary.itemCount == 1) "1 edição" else "${summary.itemCount} edições"

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("collection_album_row_${summary.collectionKey}")
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = cs.surfaceContainer,
        border = BorderStroke(0.8.dp, cs.primary.copy(alpha = 0.26f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MediaCoverImage(
                item = sampleItem,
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
                    text = displayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        color = cs.primaryContainer,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = countLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    summary.franchiseName?.takeIf {
                        it.isNotBlank() && !it.equals(displayName, ignoreCase = true)
                    }?.let { franchise ->
                        Text(
                            text = franchise,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Icon(
                imageVector = Icons.Outlined.CollectionsBookmark,
                contentDescription = "Abrir coleção",
                tint = cs.primary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun MediaGridCard(
    item: MediaItemEntity,
    compact: Boolean = false,
    columns: Int = if (compact) 3 else 2,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cs = MaterialTheme.colorScheme
    val isUltraDense = columns >= 7
    val isDense = columns >= 5
    val isCompact = compact || columns >= 3

    val cornerRadius = if (isDense) 10.dp else 12.dp
    val badgeInset = if (isDense) 4.dp else 6.dp
    val statusCircleSize = when {
        isUltraDense -> 16.dp
        isDense -> 18.dp
        else -> 22.dp
    }
    val statusIconSize = when {
        isUltraDense -> 10.dp
        isDense -> 11.dp
        else -> 13.dp
    }
    val badgeFontSize = when {
        isUltraDense -> 8.sp
        isDense -> 9.sp
        else -> 10.sp
    }
    val titleStyle = when {
        isUltraDense -> MaterialTheme.typography.labelSmall.copy(
            fontSize = 10.5.sp,
            lineHeight = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
        isDense -> MaterialTheme.typography.labelSmall.copy(
            fontSize = 11.sp,
            lineHeight = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
        isCompact -> MaterialTheme.typography.bodySmall.copy(
            fontWeight = FontWeight.SemiBold
        )
        else -> MaterialTheme.typography.titleSmall
    }
    val subtitleStyle = when {
        isUltraDense -> MaterialTheme.typography.labelSmall.copy(
            fontSize = 9.5.sp,
            lineHeight = 11.5.sp,
            fontWeight = FontWeight.Normal
        )
        isDense -> MaterialTheme.typography.labelSmall.copy(
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.Normal
        )
        else -> MaterialTheme.typography.bodySmall
    }

    val isLiteMode = LocalLiteMode.current
    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("media_grid_card_${item.driveFileId}")
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(cornerRadius),
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer),
        elevation = if (isLiteMode) CardDefaults.cardElevation(defaultElevation = 0.dp) else CardDefaults.cardElevation(),
        border = BorderStroke(0.5.dp, cs.outlineVariant)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(topStart = cornerRadius, topEnd = cornerRadius))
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
                        shape = RoundedCornerShape(if (isDense) 4.dp else 6.dp),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(badgeInset)
                    ) {
                        Text(
                            text = item.extension.uppercase(Locale.ROOT),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = badgeFontSize,
                                lineHeight = badgeFontSize
                            ),
                            color = cs.primary,
                            maxLines = 1,
                            modifier = Modifier.padding(
                                horizontal = if (isDense) 4.dp else 5.dp,
                                vertical = if (isDense) 1.5.dp else 2.dp
                            )
                        )
                    }
                }

                // Top-right status badges (Favorite star + Offline downloaded)
                if (item.isFavorite || item.isDownloaded) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(if (isDense) 2.5.dp else 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(badgeInset)
                    ) {
                        if (item.isFavorite) {
                            Surface(
                                color = cs.background.copy(alpha = 0.88f),
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(statusCircleSize)
                                    .testTag("card_favorite_badge_${item.driveFileId}")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.Star,
                                        contentDescription = "Favorito",
                                        tint = cs.primary,
                                        modifier = Modifier.size(statusIconSize)
                                    )
                                }
                            }
                        }
                        if (item.isDownloaded) {
                            Surface(
                                color = cs.tertiaryContainer.copy(alpha = 0.94f),
                                shape = CircleShape,
                                modifier = Modifier.size(statusCircleSize)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.CloudDone,
                                        contentDescription = "Disponível offline",
                                        tint = cs.tertiary,
                                        modifier = Modifier.size(statusIconSize)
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
                        shape = RoundedCornerShape(if (isDense) 4.dp else 6.dp),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(badgeInset)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier.padding(
                                horizontal = if (isDense) 4.dp else 5.dp,
                                vertical = if (isDense) 1.5.dp else 2.dp
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Star,
                                contentDescription = "Avaliação",
                                tint = cs.primary,
                                modifier = Modifier.size(if (isDense) 9.dp else 11.dp)
                            )
                            Text(
                                text = String.format(Locale.getDefault(), "%.1f", rating),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = badgeFontSize,
                                    lineHeight = badgeFontSize
                                ),
                                color = cs.onSurface,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.padding(
                    horizontal = when {
                        isUltraDense -> 5.dp
                        isDense -> 6.dp
                        isCompact -> 8.dp
                        else -> 10.dp
                    },
                    vertical = when {
                        isUltraDense -> 4.dp
                        isDense -> 5.dp
                        isCompact -> 7.dp
                        else -> 9.dp
                    }
                ),
                verticalArrangement = Arrangement.spacedBy(if (isDense) 1.5.dp else 2.dp)
            ) {
                Text(
                    text = item.displayTitle,
                    style = titleStyle,
                    color = cs.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                val subtitle = when {
                    item.authors.isNotBlank() -> item.authors
                    item.issueNumber.isNotBlank() -> item.issueNumber
                    else -> item.category.displayName
                }
                Text(
                    text = subtitle,
                    style = subtitleStyle,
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
