package com.mangoloads.siri

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.PowerManager
import android.view.View
import kotlin.math.sin

/** A compact luminous rim below the real cutout/status insets. The center remains transparent. */
internal class CameraLensingView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val bounds = RectF()
    private var animator: ValueAnimator? = null
    private var phase: CardPhase? = null
    private var orbit = 0f
    private var level = 0f

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = INVISIBLE
    }

    fun present(to: CardPhase) {
        if (phase == to && visibility == VISIBLE) return
        phase = to
        visibility = VISIBLE
        animateRim()
    }

    fun amplitude(value: Float) {
        if (phase == CardPhase.LISTENING) level = 0.75f * level + 0.25f * value.coerceIn(0f, 1f)
    }

    fun clear() {
        animator?.cancel()
        animator = null
        phase = null
        level = 0f
        visibility = INVISIBLE
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (!isVisible) { animator?.cancel(); animator = null }
        else if (phase != null && animator?.isRunning != true) animateRim()
    }

    override fun onDetachedFromWindow() {
        clear()
        super.onDetachedFromWindow()
    }

    private fun animateRim() {
        animator?.cancel()
        animator = null
        orbit = 0f
        val thermal = context.getSystemService(PowerManager::class.java)?.currentThermalStatus ?: 0
        val active = phase ?: return
        if (!isShown || !ValueAnimator.areAnimatorsEnabled() || thermal >= PowerManager.THERMAL_STATUS_SEVERE) {
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = when (active) {
                CardPhase.ACTIVATING -> 190L
                CardPhase.LISTENING, CardPhase.PROCESSING -> 1140L
                else -> 320L
            }
            if (active == CardPhase.LISTENING || active == CardPhase.PROCESSING) repeatCount = ValueAnimator.INFINITE
            addUpdateListener { orbit = it.animatedFraction; invalidate() }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val scene = phase ?: return
        val color = when (scene) {
            CardPhase.SUCCESS -> 0xFF65F3CF
            CardPhase.ERROR -> 0xFFFF9C74
            CardPhase.CANCELLED, CardPhase.DISMISSING -> 0xFFC3D5F8
            CardPhase.CONFIRMATION -> 0xFFF6CE9A
            CardPhase.PROCESSING -> 0xFFABACFF
            else -> 0xFF8CC2FF
        }.toInt()
        val radius = minOf(width, height) * (0.26f + level * 0.045f)
        val scale = when (scene) {
            CardPhase.ACTIVATING -> 0.62f + 0.38f * orbit
            CardPhase.CANCELLED, CardPhase.DISMISSING -> 1f - 0.38f * orbit
            else -> 1f
        }
        val x = width / 2f
        val y = height / 2f
        val size = radius * scale
        val tilt = sin(orbit * Math.PI * 2).toFloat() * size * 0.08f
        bounds.set(x - size, y - size * 0.72f + tilt, x + size, y + size * 0.72f)
        paint.color = color
        paint.strokeWidth = radius * 0.23f
        paint.alpha = 45
        canvas.drawOval(bounds, paint)
        paint.strokeWidth = radius * 0.085f
        paint.alpha = if (scene == CardPhase.DISMISSING) (200 * (1 - orbit)).toInt() else 200
        canvas.drawArc(bounds, orbit * 360 + 35, 242f, false, paint)
        paint.color = 0xFFF0F8FF.toInt()
        paint.alpha = 235
        paint.strokeWidth = radius * 0.06f
        canvas.drawArc(bounds, orbit * 360 + 165, 64f, false, paint)
    }
}
