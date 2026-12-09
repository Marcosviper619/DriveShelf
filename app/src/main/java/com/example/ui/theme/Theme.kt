package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.example.domain.model.AppThemeMode

private val CharcoalDarkColorScheme = darkColorScheme(
    primary = AmberGold,
    onPrimary = OnAmber,
    primaryContainer = AmberContainer,
    onPrimaryContainer = OnAmberContainer,
    secondary = TerracottaSecondary,
    onSecondary = OnTerracotta,
    secondaryContainer = TerracottaContainer,
    onSecondaryContainer = OnTerracottaContainer,
    tertiary = SageOffline,
    onTertiary = OnSage,
    tertiaryContainer = SageContainer,
    onTertiaryContainer = OnSageContainer,
    error = CoralError,
    onError = OnCoralError,
    errorContainer = CoralErrorContainer,
    background = CharcoalBackground,
    onBackground = WarmInk,
    surface = CharcoalSurface,
    onSurface = WarmInk,
    surfaceVariant = CharcoalSurfaceVariant,
    onSurfaceVariant = WarmInkSecondary,
    surfaceContainerLowest = CharcoalBackground,
    surfaceContainerLow = CharcoalSurface,
    surfaceContainer = CharcoalSurfaceContainer,
    surfaceContainerHigh = CharcoalSurfaceContainerHigh,
    surfaceContainerHighest = CharcoalSurfaceVariant,
    outline = CharcoalOutline,
    outlineVariant = CharcoalOutlineVariant
)

private val AmoledPureBlackColorScheme = darkColorScheme(
    primary = AmberGoldBright,
    onPrimary = OnAmber,
    primaryContainer = AmberContainer,
    onPrimaryContainer = OnAmberContainer,
    secondary = TerracottaSecondary,
    onSecondary = OnTerracotta,
    secondaryContainer = TerracottaContainer,
    onSecondaryContainer = OnTerracottaContainer,
    tertiary = SageOffline,
    onTertiary = OnSage,
    tertiaryContainer = SageContainer,
    onTertiaryContainer = OnSageContainer,
    error = CoralError,
    onError = OnCoralError,
    errorContainer = CoralErrorContainer,
    background = AmoledBackground,
    onBackground = WarmInk,
    surface = AmoledSurface,
    onSurface = WarmInk,
    surfaceVariant = AmoledSurfaceVariant,
    onSurfaceVariant = WarmInkSecondary,
    surfaceContainerLowest = AmoledBackground,
    surfaceContainerLow = AmoledSurface,
    surfaceContainer = AmoledSurfaceContainer,
    surfaceContainerHigh = AmoledSurfaceContainerHigh,
    surfaceContainerHighest = AmoledSurfaceVariant,
    outline = AmoledOutline,
    outlineVariant = AmoledOutlineVariant
)

val DriveShelfShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun DriveShelfTheme(
    themeMode: AppThemeMode = AppThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val colorScheme = when (themeMode) {
        AppThemeMode.DARK -> CharcoalDarkColorScheme
        AppThemeMode.AMOLED -> AmoledPureBlackColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = DriveShelfTypography,
        shapes = DriveShelfShapes,
        content = content
    )
}
