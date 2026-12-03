package com.mangoloads.siri

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.PowerManager
import android.view.View
import kotlin.math.sin

internal class FridayOrb(context: Context) : View(context) {
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val sphere = Path()
    private val ribbon = Path()
    private val glass = RadialGradient(-0.33f, -0.42f, 1.6f,
        intArrayOf(0xFF617082.toInt(), 0xFF141C2A.toInt(), 0xFF090C12.toInt()),
        floatArrayOf(0f, 0.46f, 1f), Shader.TileMode.CLAMP)
    private val silver = LinearGradient(0f, -0.1f, 0.15f, 1f,
        intArrayOf(0x405F7A97, 0xB5B6C5D4.toInt(), 0xF1E2EBF2.toInt()), null, Shader.TileMode.CLAMP)
    private var phase = CardPhase.RESULT
    private var oscillator = 0f
    private var entry = 1f
    private var level = 0f
    private var animator: ValueAnimator? = null

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    fun present(next: CardPhase) {
        if (phase == next && animator?.isRunning == true) return
        phase = next
        level = 0f
        restartMotion()
    }

    fun level(value: Float) {
        if (phase == CardPhase.LISTENING) level = 0.72f * level + 0.28f * value.coerceIn(0f, 1f)
    }

    override fun onVisibilityAggregated(visible: Boolean) {
        super.onVisibilityAggregated(visible)
        if (visible) restartMotion() else stopMotion()
    }

    override fun onDetachedFromWindow() {
        stopMotion()
        super.onDetachedFromWindow()
    }

    private fun restartMotion() {
        stopMotion()
        entry = 1f
        oscillator = 0f
        val thermalStatus = context.getSystemService(PowerManager::class.java)?.currentThermalStatus
        if (!isShown || !isAttachedToWindow || !ValueAnimator.areAnimatorsEnabled() ||
            (thermalStatus != null && thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE)) {
            invalidate()
            return
        }
        val duration = when (phase) {
            CardPhase.ACTIVATING -> 190L
            CardPhase.LISTENING -> 1400L
            CardPhase.PROCESSING -> 680L
            CardPhase.CONFIRMATION, CardPhase.SUCCESS, CardPhase.ERROR, CardPhase.REQUESTED -> 360L
            CardPhase.RESULT -> 0L
        }
        if (duration == 0L) {
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = duration
            if (phase == CardPhase.LISTENING || phase == CardPhase.PROCESSING) repeatCount = ValueAnimator.INFINITE
            addUpdateListener {
                oscillator = it.animatedFraction
                if (phase == CardPhase.ACTIVATING) entry = 0.65f + 0.35f * oscillator
                invalidate()
            }
            start()
        }
    }

    private fun stopMotion() {
        animator?.cancel()
        animator = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val radius = minOf(width, height) * 0.42f * entry
        if (radius <= 0f) return
        val save = canvas.save()
        canvas.translate(width / 2f, height / 2f - (1f - entry) * height * 0.3f)
        canvas.scale(radius, radius)
        sphere.reset()
        sphere.addCircle(0f, 0f, 1f, Path.Direction.CW)
        val shell = canvas.save()
        canvas.clipPath(sphere)
        brush.style = Paint.Style.FILL
        brush.shader = glass
        canvas.drawPath(sphere, brush)
        val wave = sin(oscillator * 2 * Math.PI).toFloat()
        val heightShift = when (phase) {
            CardPhase.LISTENING -> wave * 0.05f + level * 0.14f
            CardPhase.PROCESSING -> wave * 0.14f
            CardPhase.SUCCESS, CardPhase.ERROR -> wave * 0.15f
            else -> wave * 0.025f
        }
        ribbon.reset()
        ribbon.moveTo(-1f, 0.04f)
        ribbon.cubicTo(-0.57f, 0.52f + heightShift, 0.05f, -0.16f - heightShift, 0.39f, -0.18f)
        ribbon.quadTo(0.75f, -0.33f + heightShift, 1f, 0.1f)
        val lower = canvas.save()
        ribbon.lineTo(1f, 1f)
        ribbon.lineTo(-1f, 1f)
        ribbon.close()
        brush.shader = silver
        canvas.drawPath(ribbon, brush)
        canvas.restoreToCount(lower)
        brush.shader = null
        brush.style = Paint.Style.STROKE
        brush.strokeWidth = 0.078f
        brush.color = when (phase) {
            CardPhase.PROCESSING -> 0xFFA4A3FA.toInt()
            CardPhase.CONFIRMATION -> 0xFFFFD394.toInt()
            CardPhase.SUCCESS -> 0xFF64EBC6.toInt()
            CardPhase.ERROR -> 0xFFFFAD84.toInt()
            else -> 0xFF97BAFF.toInt()
        }
        ribbon.reset()
        ribbon.moveTo(-0.9f, 0.12f)
        ribbon.cubicTo(-0.55f, 0.54f + heightShift, 0.09f, -0.15f - heightShift, 0.48f, -0.2f)
        ribbon.quadTo(0.77f, -0.3f + heightShift, 0.9f, 0.04f)
        canvas.drawPath(ribbon, brush)
        brush.strokeWidth = 0.027f
        brush.color = 0xCFF1F7FF.toInt()
        canvas.drawPath(ribbon, brush)
        canvas.restoreToCount(shell)
        brush.strokeWidth = 0.024f
        brush.color = 0xBDDAE7F2.toInt()
        canvas.drawCircle(0f, 0f, 1f, brush)
        brush.strokeWidth = 0.042f
        brush.color = Color.WHITE
        canvas.drawArc(-0.86f, -0.86f, 0.86f, 0.86f, 215f, 35f, false, brush)
        canvas.restoreToCount(save)
    }
}
