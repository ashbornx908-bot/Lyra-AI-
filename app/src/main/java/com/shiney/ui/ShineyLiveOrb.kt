package com.shiney.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.shiney.ShineyOverlayBus
import com.shiney.ShineyState
import kotlin.math.abs
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun ShineyLiveOrb(
    state: ShineyState,
    sizeDp: Dp = 240.dp,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "shiney_orb")
    val rms by ShineyOverlayBus.rms.collectAsState()
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (state) {
                    ShineyState.IDLE -> 2400
                    ShineyState.LISTENING -> 1100
                    ShineyState.THINKING -> 1700
                    ShineyState.SPEAKING -> 900
                    ShineyState.ERROR -> 500
                },
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_phase"
    )

    Box(modifier = modifier.size(sizeDp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(sizeDp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension / 2f
            val colors = stateColors(state)
            val breath = 0.9f + 0.1f * sin(phase * PI * 2).toFloat()
            val listeningBoost = if (state == ShineyState.LISTENING) {
                0.6f + 0.4f * rms
            } else {
                1f
            }

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        colors[0].copy(alpha = 0.55f),
                        colors[1].copy(alpha = 0.22f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = radius * 1.9f * breath * listeningBoost
                ),
                radius = radius * 1.8f * breath * listeningBoost,
                center = center
            )

            for (index in 0 until 3) {
                rotate(degrees = phase * 360f * (1f + index * 0.35f) + index * 60f, pivot = center) {
                    drawOval(
                        color = colors[index % colors.size].copy(alpha = 0.65f),
                        topLeft = Offset(
                            center.x - radius * 0.98f,
                            center.y - radius * (0.34f + index * 0.04f)
                        ),
                        size = Size(radius * 1.95f, radius * (0.62f + index * 0.06f)),
                        style = Stroke(width = 1.6f)
                    )
                }
            }

            rotate(degrees = phase * 120f, pivot = center) {
                drawCircle(
                    brush = Brush.sweepGradient(colors, center = center),
                    radius = radius * 0.64f,
                    center = center
                )
            }

            val coreColors = when (state) {
                ShineyState.LISTENING -> listOf(Color(0xFFB2EBF2), Color(0xFF00838F), Color(0xFF00E5FF))
                ShineyState.SPEAKING -> listOf(Color(0xFFF8BBD0), Color(0xFF880E4F), Color(0xFFFF4FD8))
                ShineyState.THINKING -> listOf(Color(0xFFFFE0B2), Color(0xFFE65100), Color(0xFF9B5CFF))
                ShineyState.ERROR -> listOf(Color(0xFFFFE0B2), Color(0xFFB71C1C), Color(0xFFFF5C6C))
                ShineyState.IDLE -> listOf(Color(0xFFE0F7FA), Color(0xFF4A148C), Color(0xFF7C4DFF))
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = coreColors,
                    center = center,
                    radius = radius * 0.6f
                ),
                radius = radius * 0.56f * (0.95f + 0.05f * breath),
                center = center
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.12f + 0.1f * breath),
                radius = radius * 0.62f,
                center = center,
                style = Stroke(width = 2f)
            )

            if (state == ShineyState.LISTENING || state == ShineyState.SPEAKING) {
                for (index in 0 until 3) {
                    val pulse = ((phase * 0.8f) + index / 3f) % 1f
                    drawCircle(
                        color = colors[0].copy(alpha = (1f - pulse) * 0.55f),
                        radius = radius * (0.55f + pulse * 0.5f),
                        center = center,
                        style = Stroke(width = 2f)
                    )
                }
            }
        }
    }
}

private fun stateColors(state: ShineyState): List<Color> = when (state) {
    ShineyState.IDLE -> listOf(Color(0xFF38E1F5), Color(0xFFFFC857), Color(0xFF9B5CFF))
    ShineyState.LISTENING -> listOf(Color(0xFF4F7CFF), Color(0xFF38E1F5), Color(0xFF7C4DFF))
    ShineyState.THINKING -> listOf(Color(0xFF9B5CFF), Color(0xFFFF4FD8), Color(0xFF7C4DFF))
    ShineyState.SPEAKING -> listOf(Color(0xFFFF4FD8), Color(0xFF3DFFA4), Color(0xFF9B5CFF))
    ShineyState.ERROR -> listOf(Color(0xFFFFB020), Color(0xFFFF5C6C), Color(0xFF9B5CFF))
}

/** Small Compose avatar used in Dashboard preview when Character mode is active. */
@Composable
fun ShineyCharacterAvatar(
    state: ShineyState,
    sizeDp: Dp = 220.dp,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "shiney_avatar")
    val rms by ShineyOverlayBus.rms.collectAsState()
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when (state) {
                    ShineyState.IDLE -> 2400
                    ShineyState.LISTENING -> 1100
                    ShineyState.THINKING -> 1600
                    ShineyState.SPEAKING -> 900
                    ShineyState.ERROR -> 500
                },
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "avatar_phase"
    )

    Box(modifier = modifier.size(sizeDp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(sizeDp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension / 2f
            val colors = stateColors(state)
            val bounce = if (state == ShineyState.SPEAKING) 1f + 0.03f * sin(phase * PI * 2).toFloat() else 1f
            val listeningBoost = if (state == ShineyState.LISTENING) 0.8f + 0.2f * rms else 1f
            val blink = if (state == ShineyState.IDLE && sin(phase * PI * 4) > 0.985f) 0.12f else 1f

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        colors[0].copy(alpha = 0.45f),
                        colors[1].copy(alpha = 0.12f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = radius * 2f * bounce * listeningBoost
                ),
                radius = radius * 1.9f * bounce * listeningBoost,
                center = center
            )

            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFFFFD7E8),
                        Color(0xFFC9A6FF),
                        Color(0xFF6B3FA0)
                    ),
                    center = Offset(center.x - radius * 0.2f, center.y - radius * 0.25f),
                    radius = radius * 1.15f
                ),
                radius = radius * 0.78f * bounce,
                center = center
            )

            rotate(degrees = phase * 360f, pivot = center) {
                drawCircle(
                    color = colors[0].copy(alpha = 0.8f),
                    radius = radius * 0.86f,
                    center = center,
                    style = Stroke(width = 3f)
                )
            }

            val eyeY = center.y - radius * 0.1f
            val eyeGap = radius * 0.22f
            val eyeW = radius * 0.085f
            val eyeH = radius * 0.11f * blink
            drawOval(
                color = Color(0xFF1A1033),
                topLeft = Offset(center.x - eyeGap - eyeW, eyeY - eyeH),
                size = Size(eyeW * 2f, eyeH * 2f)
            )
            drawOval(
                color = Color(0xFF1A1033),
                topLeft = Offset(center.x + eyeGap - eyeW, eyeY - eyeH),
                size = Size(eyeW * 2f, eyeH * 2f)
            )

            val speakingPulse = if (state == ShineyState.SPEAKING) {
                abs(sin(phase * PI * 2)).toFloat()
            } else {
                0f
            }
            val mouthW = radius * (0.16f + speakingPulse * 0.1f)
            val mouthH = radius * (0.055f + speakingPulse * 0.08f)
            drawOval(
                color = Color(0xFF4A148C),
                topLeft = Offset(center.x - mouthW, center.y + radius * 0.22f - mouthH),
                size = Size(mouthW * 2f, mouthH * 2f)
            )

            drawCircle(
                color = Color.White.copy(alpha = 0.6f),
                radius = radius * 0.045f,
                center = Offset(center.x + radius * 0.9f, center.y - radius * 0.8f)
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.35f),
                radius = radius * 0.03f,
                center = Offset(center.x - radius * 1f, center.y + radius * 0.6f)
            )
        }
    }
}