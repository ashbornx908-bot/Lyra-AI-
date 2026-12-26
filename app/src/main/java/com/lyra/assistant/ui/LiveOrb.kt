package com.lyra.assistant.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lyra.assistant.ai.LyraEmotion
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun LiveOrb(
    state: LyraState,
    size: Dp,
    modifier: Modifier = Modifier,
    emotion: LyraEmotion = LyraEmotion.NEUTRAL
) {
    var phase by remember { mutableFloatStateOf(0f) }

    val primary by animateColorAsState(
        targetValue = emotion.primaryColor,
        animationSpec = tween(durationMillis = 600),
        label = "orbPrimary"
    )
    val secondary by animateColorAsState(
        targetValue = emotion.secondaryColor,
        animationSpec = tween(durationMillis = 600),
        label = "orbSecondary"
    )
    val accent by animateColorAsState(
        targetValue = emotion.accentColor,
        animationSpec = tween(durationMillis = 600),
        label = "orbAccent"
    )

    val baseSpeed = when (state) {
        LyraState.IDLE -> 1f
        LyraState.THINKING -> 2f
        LyraState.AUTOMATING -> 3.5f
        LyraState.LISTENING -> 1.6f
        LyraState.SPEAKING -> 2.4f
    }
    val speed by animateFloatAsState(
        targetValue = baseSpeed * emotion.speedMultiplier,
        animationSpec = tween(durationMillis = 700),
        label = "orbSpeed"
    )

    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) phase += ((now - last) / 1_000_000_000f) * speed
                last = now
            }
        }
    }

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(size)) {
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            val r = this.size.minDimension / 2f

            // Outer glow tinted by emotion
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(secondary.copy(alpha = emotion.glowAlpha), Color.Transparent),
                    center = c,
                    radius = r
                ),
                radius = r,
                center = c
            )

            // Sound ripples while listening or speaking
            if (state == LyraState.LISTENING || state == LyraState.SPEAKING) {
                for (i in 0 until 3) {
                    val p = ((phase * 0.8f) + i / 3f) % 1f
                    drawCircle(
                        color = primary.copy(alpha = (1f - p) * 0.65f),
                        radius = r * (0.5f + p * 0.5f),
                        center = c,
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }

            // Orbit rings tinted by emotion
            for (i in 0 until 3) {
                val ringColor = when (i) {
                    0 -> secondary
                    1 -> primary
                    else -> accent
                }
                rotate(degrees = phase * 360f * (1f + i * 0.35f) + i * 60f, pivot = c) {
                    drawOval(
                        color = ringColor.copy(alpha = 0.75f),
                        topLeft = Offset(c.x - r * 0.95f, c.y - r * 0.32f),
                        size = Size(r * 1.9f, r * 0.64f),
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }
            }

            // Swirling sphere
            rotate(degrees = phase * 120f, pivot = c) {
                drawCircle(
                    brush = Brush.sweepGradient(
                        listOf(primary, secondary, accent, primary),
                        center = c
                    ),
                    radius = r * 0.62f,
                    center = c
                )
            }

            // Dark core and pulsing rim
            val pulse = 0.5f + 0.5f * sin(phase * 2f * PI.toFloat())
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(secondary.copy(alpha = 0.45f), Color(0xFF080A12)),
                    center = c,
                    radius = r * 0.6f
                ),
                radius = r * 0.6f,
                center = c
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.12f + 0.14f * pulse),
                radius = r * 0.62f,
                center = c,
                style = Stroke(width = 2.dp.toPx())
            )
        }

        Text(
            text = "LYRA",
            style = MaterialTheme.typography.titleMedium.copy(
                brush = Brush.horizontalGradient(listOf(primary, secondary))
            ),
            fontWeight = FontWeight.Bold
        )
    }
}
