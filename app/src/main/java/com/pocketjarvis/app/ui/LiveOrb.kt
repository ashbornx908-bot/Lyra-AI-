package com.pocketjarvis.app.ui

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
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun LiveOrb(state: LyraState, size: Dp, modifier: Modifier = Modifier) {
    var phase by remember { mutableFloatStateOf(0f) }

    val speed by animateFloatAsState(
        targetValue = when (state) {
            LyraState.IDLE -> 1f
            LyraState.THINKING -> 2f
            LyraState.AUTOMATING -> 3.5f
            LyraState.LISTENING -> 1.6f
            LyraState.SPEAKING -> 2.4f
        },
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
            val cyan = LyraCyan
            val purple = LyraPurple
            val magenta = Color(0xFFFF4FD8)
            val gold = Color(0xFFFFC857)

            // Outer glow
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(purple.copy(alpha = 0.55f), Color.Transparent),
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
                        color = cyan.copy(alpha = (1f - p) * 0.6f),
                        radius = r * (0.5f + p * 0.5f),
                        center = c,
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }

            // Orbit rings, each spinning at its own speed
            for (i in 0 until 3) {
                rotate(degrees = phase * 360f * (1f + i * 0.35f) + i * 60f, pivot = c) {
                    drawOval(
                        color = (if (i == 1) cyan else purple).copy(alpha = 0.7f),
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
                        listOf(cyan, purple, magenta, gold, cyan),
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
                    listOf(Color(0xFF2A1A5E).copy(alpha = 0.95f), LyraBackground),
                    center = c,
                    radius = r * 0.6f
                ),
                radius = r * 0.6f,
                center = c
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.10f + 0.12f * pulse),
                radius = r * 0.62f,
                center = c,
                style = Stroke(width = 2.dp.toPx())
            )
        }

        Text(
            text = "LYRA",
            style = MaterialTheme.typography.titleMedium.copy(
                brush = Brush.horizontalGradient(listOf(LyraCyan, LyraPurple))
            ),
            fontWeight = FontWeight.Bold
        )
    }
}
