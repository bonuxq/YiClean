package com.bonux.yihome.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object YiColors {
    val Background = Color(0xFF0B0E14)
    val Surface = Color(0xFF141923)
    val SurfaceElevated = Color(0xFF1C2331)
    val Border = Color(0xFF283244)
    val Accent = Color(0xFF38BDF8)
    val AccentDim = Color(0xFF0C4A6E)
    val TextPrimary = Color(0xFFF1F5F9)
    val TextSecondary = Color(0xFF94A3B8)
    val Online = Color(0xFF22C55E)
    val Offline = Color(0xFF64748B)
    val Danger = Color(0xFFEF4444)
    val Warning = Color(0xFFF59E0B)
}

private val YiDarkColors = darkColorScheme(
    primary = YiColors.Accent,
    onPrimary = Color(0xFF042030),
    secondary = Color(0xFF0EA5E9),
    onSecondary = Color(0xFF042030),
    background = YiColors.Background,
    onBackground = YiColors.TextPrimary,
    surface = YiColors.Surface,
    onSurface = YiColors.TextPrimary,
    surfaceVariant = YiColors.SurfaceElevated,
    onSurfaceVariant = YiColors.TextSecondary,
    outline = YiColors.Border,
    error = YiColors.Danger,
    onError = Color.White
)

@Composable
fun YiCleanTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = YiDarkColors,
        content = content
    )
}
