package com.shiney.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.animation.ValueAnimator
import android.view.View
import android.view.animation.LinearInterpolator
import com.shiney.ShineyOverlayBus
import com.shiney.ShineyState
import kotlin.math.abs
import kotlin.math.sin

/** Compact animated character avatar shown instead of the orb. */
class CharacterAvatarView(context: Context) : View(context) {

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1A1033") }
    private val mouthPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4A148C")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val sparkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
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
            ShineyState.THINKING -> 1600L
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
        val rms = ShineyOverlayBus.rms.value
        val listening = if (state == ShineyState.LISTENING) 0.55f + 0.45f * rms else 1f
        val bounce = if (state == ShineyState.SPEAKING) {
            1f + 0.04f * abs(sin(phase * Math.PI * 2)).toFloat()
        } else {
            1f
        }
        val blink = if (state == ShineyState.IDLE && sin(phase * Math.PI * 4) > 0.985f) 0.15f else 1f

        glowPaint.shader = android.graphics.RadialGradient(
            cx,
            cy,
            radius * 2.1f * listening * bounce,
            intArrayOf(
                Color.argb(170, Color.red(colors[0]), Color.green(colors[0]), Color.blue(colors[0])),
                Color.argb(70, Color.red(colors[1]), Color.green(colors[1]), Color.blue(colors[1])),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.4f, 1f),
            android.graphics.Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius * 1.9f * listening * bounce, glowPaint)

        facePaint.shader = android.graphics.RadialGradient(
            cx - radius * 0.2f,
            cy - radius * 0.25f,
            radius * 1.1f,
            intArrayOf(
                Color.parseColor("#FFD7E8"),
                Color.parseColor("#C9A6FF"),
                Color.parseColor("#6B3FA0")
            ),
            floatArrayOf(0f, 0.55f, 1f),
            android.graphics.Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius * 0.78f * bounce, facePaint)

        val sweep = android.graphics.SweepGradient(cx, cy, colors, null)
        matrix.reset()
        matrix.postRotate(phase * 360f, cx, cy)
        sweep.setLocalMatrix(matrix)
        ringPaint.shader = sweep
        ringPaint.strokeWidth = radius * 0.07f
        canvas.drawCircle(cx, cy, radius * 0.84f * bounce, ringPaint)

        val eyeY = cy - radius * 0.12f
        val eyeGap = radius * 0.22f
        val eyeW = radius * 0.085f
        val eyeH = radius * 0.115f * blink
        canvas.drawOval(RectF(cx - eyeGap - eyeW, eyeY - eyeH, cx - eyeGap + eyeW, eyeY + eyeH), eyePaint)
        canvas.drawOval(RectF(cx + eyeGap - eyeW, eyeY - eyeH, cx + eyeGap + eyeW, eyeY + eyeH), eyePaint)

        val mouthW = radius * (0.16f + if (state == ShineyState.SPEAKING) 0.10f * abs(sin(phase * Math.PI * 2)).toFloat() else 0f)
        val mouthH = radius * (0.055f + if (state == ShineyState.SPEAKING) 0.075f * abs(sin(phase * Math.PI * 2)).toFloat() else 0f)
        canvas.drawOval(RectF(cx - mouthW, cy + radius * 0.22f - mouthH, cx + mouthW, cy + radius * 0.22f + mouthH), mouthPaint)

        sparkPaint.alpha = 140 + (if (state == ShineyState.THINKING) 115 else 40).toInt()
        canvas.drawCircle(cx + radius * 0.95f, cy - radius * 0.75f, radius * 0.055f, sparkPaint)
        canvas.drawCircle(cx - radius * 1.0f, cy + radius * 0.55f, radius * 0.04f, sparkPaint)
        canvas.drawCircle(cx + radius * 0.55f, cy + radius * 1.0f, radius * 0.035f, sparkPaint)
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
}