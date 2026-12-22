package com.shiney.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val ShineyBackground = Color(0xFF070B18)
val ShineySurface = Color(0xFF101828)
val ShineySurfaceHigh = Color(0xFF182238)
val ShineyCyan = Color(0xFF38E1F5)
val ShineyBlue = Color(0xFF5B8CFF)
val ShineyPurple = Color(0xFF9B5CFF)
val ShineyPink = Color(0xFFFF4FD8)
val ShineyEmerald = Color(0xFF3DFFA4)
val ShineyGold = Color(0xFFFFC857)
val ShineyAmber = Color(0xFFFFB020)
val ShineyRed = Color(0xFFFF5C6C)
val ShineyText = Color(0xFFF2F5FF)
val ShineyMuted = Color(0xFF939CBA)

private val ShineyColorScheme = darkColorScheme(
    primary = ShineyPurple,
    onPrimary = Color.White,
    secondary = ShineyCyan,
    tertiary = ShineyPink,
    background = ShineyBackground,
    onBackground = ShineyText,
    surface = ShineySurface,
    onSurface = ShineyText,
    surfaceVariant = ShineySurfaceHigh,
    onSurfaceVariant = ShineyMuted,
    outline = Color(0x33FFFFFF)
)

@Composable
fun ShineyTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ShineyColorScheme, content = content)
}