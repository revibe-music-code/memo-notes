package com.hyo.memo.ui

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Lime = Color(0xFFB6F500)
val Acid = Color(0xFFE9F72A)

private val Light = lightColorScheme(
    primary = Lime, onPrimary = Color(0xFF10140A),
    primaryContainer = Color(0xFFEAFBB4), onPrimaryContainer = Color(0xFF1B2300),
    secondary = Acid, onSecondary = Color(0xFF1C1F00),
    secondaryContainer = Color(0xFFFAFFB8), onSecondaryContainer = Color(0xFF1F2200),
    tertiary = Color(0xFF4F6B00), onTertiary = Color.White,
    background = Color.White, onBackground = Color(0xFF12150C),
    surface = Color.White, onSurface = Color(0xFF12150C),
    surfaceVariant = Color(0xFFF1F5E4), onSurfaceVariant = Color(0xFF4A5038),
    surfaceContainer = Color(0xFFF7FAEC), surfaceContainerHigh = Color(0xFFF1F5E4),
    surfaceContainerHighest = Color(0xFFEBF0DB), surfaceContainerLow = Color(0xFFFAFCF3),
    outline = Color(0xFF8A9174), outlineVariant = Color(0xFFD5DBC1),
    error = Color(0xFFBA1A1A)
)

private val Dark = darkColorScheme(
    primary = Lime, onPrimary = Color(0xFF10140A),
    primaryContainer = Color(0xFF2E3A06), onPrimaryContainer = Color(0xFFDDFA7C),
    secondary = Acid, onSecondary = Color(0xFF1C1F00),
    secondaryContainer = Color(0xFF3A3F05), onSecondaryContainer = Color(0xFFF3FB8E),
    tertiary = Lime, onTertiary = Color(0xFF10140A),
    background = Color(0xFF0F120A), onBackground = Color(0xFFE8EBDD),
    surface = Color(0xFF0F120A), onSurface = Color(0xFFE8EBDD),
    surfaceVariant = Color(0xFF242A17), onSurfaceVariant = Color(0xFFC3C9AF),
    surfaceContainer = Color(0xFF171B10), surfaceContainerHigh = Color(0xFF1E2315),
    surfaceContainerHighest = Color(0xFF252B1A), surfaceContainerLow = Color(0xFF13170D),
    outline = Color(0xFF8A9174), outlineVariant = Color(0xFF3B422B),
    error = Color(0xFFFFB4AB)
)

@Composable
fun MemoTheme(dark: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}
