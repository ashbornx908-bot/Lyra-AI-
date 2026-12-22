package com.shiney.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Shader
import android.animation.ValueAnimator
import android.view.View
import android.view.animation.LinearInterpolator
import com.shiney.ShineyOverlayBus
import com.shiney.ShineyState
import kotlin.math.abs
import kotlin.math.sin

/** Draggable glowing orb used in Live Orb mode. */
class FloatingLiveOrbView(context: Context) : View(context) {

    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val matrix = android.graphics.Matrix()
    private var state: ShineyState = ShineyState.IDLE
    private var phase = 0f

    private val animator: ValueAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 2400L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
        start()
    }

    init {
        setWillNotDraw(false)
    }

    fun setState(newState: ShineyState) {
        if (state == newState) return
        state = newState
        animator.duration = when (newState) {
            ShineyState.IDLE -> 2400L
            ShineyState.LISTENING -> 1100L
            ShineyState.THINKING -> 1700L
            ShineyState.SPEAKING -> 900L
            ShineyState.ERROR -> 500L
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val radius = minOf(cx, cy)
        val colors = colorsFor(state)
        val listeningLevel = if (state == ShineyState.LISTENING) {
            0.45f + 0.55f * ShineyOverlayBus.rms.value
        } else {
            1f
        }
        val breath = 0.9f + 0.1f * sin(phase * Math.PI * 2).toFloat()
        val amplitude = when (state) {
            ShineyState.LISTENING -> 0.25f + 0.75f * ShineyOverlayBus.rms.value
            ShineyState.SPEAKING -> 0.45f + 0.35f * abs(sin(phase * Math.PI * 2)).toFloat()
            ShineyState.ERROR -> 1f
            else -> 0.25f
        }

        haloPaint.shader = android.graphics.RadialGradient(
            cx,
            cy,
            radius * 1.9f * breath * listeningLevel,
            intArrayOf(
                withAlpha(colors[0], 175),
                withAlpha(colors[1], 95),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius * 1.75f * breath * listeningLevel, haloPaint)

        val sweep = android.graphics.SweepGradient(cx, cy, colors, null)
        matrix.reset()
        matrix.postRotate(phase * 360f, cx, cy)
        sweep.setLocalMatrix(matrix)
        ringPaint.shader = sweep
        ringPaint.strokeWidth = radius * 0.1f
        canvas.drawCircle(cx, cy, radius * 0.72f, ringPaint)

        corePaint.shader = android.graphics.RadialGradient(
            cx,
            cy,
            radius * 0.62f,
            intArrayOf(
                withAlpha(colors[0], 255),
                colors[1],
                colors[2]
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(
            cx,
            cy,
            radius * 0.54f * (0.94f + 0.06f * breath),
            corePaint
        )

        wavePaint.strokeWidth = radius * 0.065f
        wavePaint.color = Color.WHITE
        for (index in -2..2) {
            val x = cx + index * radius * 0.16f
            val h = radius * (0.07f + amplitude * abs(sin(phase * Math.PI * 2 + index * 0.9)).toFloat())
            canvas.drawLine(x, cy - h, x, cy + h, wavePaint)
        }
    }

    fun stopAnim() {
        animator.cancel()
    }

    private fun colorsFor(state: ShineyState): IntArray = when (state) {
        ShineyState.IDLE -> intArrayOf(
            Color.parseColor("#38E1F5"),
            Color.parseColor("#FFC857"),
            Color.parseColor("#9B5CFF")
        )
        ShineyState.LISTENING -> intArrayOf(
            Color.parseColor("#4F7CFF"),
            Color.parseColor("#38E1F5"),
            Color.parseColor("#7C4DFF")
        )
        ShineyState.THINKING -> intArrayOf(
            Color.parseColor("#9B5CFF"),
            Color.parseColor("#FF4FD8"),
            Color.parseColor("#7C4DFF")
        )
        ShineyState.SPEAKING -> intArrayOf(
            Color.parseColor("#FF4FD8"),
            Color.parseColor("#3DFFA4"),
            Color.parseColor("#9B5CFF")
        )
        ShineyState.ERROR -> intArrayOf(
            Color.parseColor("#FFB020"),
            Color.parseColor("#FF5C6C"),
            Color.parseColor("#9B5CFF")
        )
    }

    private fun withAlpha(color: Int, alpha: Int): Int = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
}