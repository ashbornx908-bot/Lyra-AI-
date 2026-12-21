package com.pocketjarvis.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val LyraBackground = Color(0xFF0B1020)
val LyraSurface = Color(0xFF151B2E)
val LyraSurfaceVariant = Color(0xFF1E2640)
val LyraCyan = Color(0xFF38E1F5)
val LyraPurple = Color(0xFF9B5CFF)
val LyraText = Color(0xFFF2F4FF)
val LyraMuted = Color(0xFF8A93B5)

private val LyraColors = darkColorScheme(
    primary = LyraPurple,
    secondary = LyraCyan,
    background = LyraBackground,
    surface = LyraSurface,
    onPrimary = Color.White,
    onBackground = LyraText,
    onSurface = LyraText
)

@Composable
fun LyraTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = LyraColors, content = content)
}
