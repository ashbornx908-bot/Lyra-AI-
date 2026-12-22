package com.shiney.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.animation.ValueAnimator
import android.view.View
import android.view.animation.LinearInterpolator
import com.shiney.ShineyOverlayBus
import com.shiney.ShineyState
import kotlin.math.abs
import kotlin.math.sin

/**
 * Full-screen non-touchable neon perimeter that reacts to every assistant state.
 * The service attaches FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE | FLAG_LAYOUT_IN_SCREEN.
 */
class NeonEdgeGlowView(context: Context) : View(context) {

    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val softPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val matrix = android.graphics.Matrix()
    private var state: ShineyState = ShineyState.IDLE
    private var angle = 0f

    private val animator: ValueAnimator = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 3200L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            angle = it.animatedValue as Float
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
            ShineyState.IDLE -> 3200L
            ShineyState.LISTENING -> 1400L
            ShineyState.THINKING -> 1200L
            ShineyState.SPEAKING -> 1000L
            ShineyState.ERROR -> 500L
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val colors = colorsFor(state)
        val rms = ShineyOverlayBus.rms.value
        val listeningBoost = if (state == ShineyState.LISTENING) 0.55f + 0.45f * rms else 1f
        val pulse = 0.78f + 0.22f * sin(phaseAngle() * Math.PI / 180f).toFloat()
        val errorBoost = if (state == ShineyState.ERROR) 1.45f else 1f
        val corner = 36f * resources.displayMetrics.density

        val softWidth = (7f * resources.displayMetrics.density) * errorBoost
        val coreWidth = (3f * resources.displayMetrics.density) * errorBoost

        val sweep = android.graphics.SweepGradient(
            width / 2f,
            height / 2f,
            colors,
            null
        ).apply { setLocalMatrix(matrix) }

        softPaint.shader = sweep
        softPaint.strokeWidth = softWidth * 3f
        softPaint.alpha = (if (state == ShineyState.IDLE) 70 else 120).coerceIn(30, 190)
        canvas.drawRoundRect(
            softWidth / 2f,
            softWidth / 2f,
            width - softWidth / 2f,
            height - softWidth / 2f,
            corner,
            corner,
            softPaint
        )

        corePaint.shader = sweep
        corePaint.strokeWidth = coreWidth
        corePaint.alpha = (if (state == ShineyState.IDLE) 190 else 245).coerceIn(80, 255)
        canvas.drawRoundRect(
            coreWidth / 2f,
            coreWidth / 2f,
            width - coreWidth / 2f,
            height - coreWidth / 2f,
            corner,
            corner,
            corePaint
        )

        // A thin travelling highlight makes the edge feel luminous.
        val highlight = android.graphics.Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            shader = sweep
            strokeWidth = coreWidth * 1.7f
            alpha = 90
        }
        canvas.drawRoundRect(
            coreWidth,
            coreWidth,
            width - coreWidth,
            height - coreWidth,
            corner + coreWidth,
            corner + coreWidth,
            highlight
        )
    }

    private fun phaseAngle(): Float {
        val boost = if (state == ShineyState.LISTENING) 0.55f + 0.45f * ShineyOverlayBus.rms.value else 1f
        return angle * boost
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