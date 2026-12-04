package com.mangoloads.siri

import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.Button
import android.widget.FrameLayout
import kotlin.math.abs

internal object ActivationGeometry {
    fun center(width: Int, screenHeight: Int, left: Int, right: Int, topCutoutCenter: Int?, target: Int): Int {
        val safeLeft = left + target / 2
        val safeRight = width - right - target / 2
        if (safeLeft > safeRight) return width / 2
        val center = width / 2
        val cutoutCenter = topCutoutCenter?.takeIf {
            width < screenHeight && abs(it - center) <= width / 5
        }
        return (cutoutCenter ?: center).coerceIn(safeLeft, safeRight)
    }

    fun isTap(dx: Float, dy: Float, slop: Int) = dx * dx + dy * dy <= slop.toFloat() * slop
}

internal class ManualActivationView(context: Context) : FrameLayout(context) {
    private val target = (48 * resources.displayMetrics.density).toInt()
    private val location = IntArray(2)
    private val lens = CameraLensingView(context)
    private val control = object : Button(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var startX = 0f
        private var startY = 0f
        private var moved = false

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.x
                    startY = event.y
                    moved = false
                }
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_DOWN -> {
                    if (!moved && (event.pointerCount > 1 ||
                            !ActivationGeometry.isTap(event.x - startX, event.y - startY, slop))) {
                        moved = true
                        val cancel = MotionEvent.obtain(event)
                        try {
                            cancel.action = MotionEvent.ACTION_CANCEL
                            super.onTouchEvent(cancel)
                        } finally {
                            cancel.recycle()
                        }
                    }
                    if (moved) return true
                }
            }
            return super.onTouchEvent(event)
        }
    }

    init {
        minimumHeight = target
        control.text = "●"
        control.contentDescription = "Start Friday listening"
        addView(control, LayoutParams(target, target, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        addView(lens, LayoutParams(target, target, Gravity.TOP or Gravity.CENTER_HORIZONTAL))
    }

    fun present(phase: CardPhase) {
        control.visibility = INVISIBLE
        lens.present(phase)
    }

    fun amplitude(value: Float) { lens.amplitude(value) }

    fun clearEffect() {
        lens.clear()
        control.visibility = VISIBLE
    }

    fun onActivate(action: () -> Unit) { control.setOnClickListener { action() } }
    fun setAvailable(available: Boolean) { control.isEnabled = available }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val root = rootView
        getLocationInWindow(location)
        val cutout = rootWindowInsets?.displayCutout
        val topRect = cutout?.boundingRects?.firstOrNull { it.top == 0 && !it.isEmpty }
        val center = ActivationGeometry.center(root.width, root.height,
            cutout?.safeInsetLeft ?: 0, cutout?.safeInsetRight ?: 0, topRect?.centerX(), target)
        val start = (center - location[0] - target / 2).coerceIn(0, (width - target).coerceAtLeast(0))
        control.layout(start, 0, start + target, target)
        lens.layout(start, 0, start + target, target)
    }
}
