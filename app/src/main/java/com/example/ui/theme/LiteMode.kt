package com.example.ui.theme

import androidx.compose.runtime.compositionLocalOf

/**
 * Provides the active Lite Mode state across Compose UI components so cards, covers,
 * animations, and responsive grid calculations stay ultra-light on low-RAM devices
 * without affecting normal devices.
 */
val LocalLiteMode = compositionLocalOf { false }
