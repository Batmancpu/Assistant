package com.mangoloads.siri

import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

internal enum class CardPhase(val title: String) {
    ACTIVATING("Getting ready"), LISTENING("Listening"), PROCESSING("Checking command"),
    CONFIRMATION("Review command"), SUCCESS("Practice matched"), RESULT("Result"), REQUESTED("Handoff requested"), ERROR("Friday")
}

/** Native surface inside Friday's window, positioned by the caller's safe insets. */
internal class FridayCard(context: Context) : LinearLayout(context) {
    private val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    private val orb = FridayOrb(context)
    private val ink = if (night) 0xFFF1F4FF.toInt() else 0xFF152137.toInt()
    private val heading = TextView(context).apply {
        textSize = 20f
        setTextColor(ink)
        setAccessibilityHeading(true)
    }
    private val detail = TextView(context).apply {
        textSize = 16f
        setTextColor(ink)
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        isSaveEnabled = false
    }
    private val border = dp(1)
    private val radius = dp(24).toFloat()
    private val backdrop = if (night) 0xF2212636.toInt() else 0xFAF1F5FF.toInt()

    init {
        orientation = VERTICAL
        val spacing = dp(16)
        setPadding(spacing, spacing, spacing, spacing)
        background = GradientDrawable().apply {
            setColor(backdrop)
            cornerRadius = radius
            setStroke(border, if (night) 0xFF8497C8.toInt() else 0xFF8196B7.toInt())
        }
        elevation = dp(3).toFloat()
        addView(LinearLayout(context).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(orb, LayoutParams(dp(48), dp(48)))
            addView(heading, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
        })
        addView(detail)
    }

    fun render(phase: CardPhase, body: String = "", title: String = phase.title) {
        heading.text = title
        detail.text = body
        detail.visibility = if (body.isEmpty()) View.GONE else View.VISIBLE
        visibility = View.VISIBLE
        orb.present(phase)
    }

    fun listeningLevel(value: Float) { orb.level(value) }

    fun addControl(control: View) { addView(control) }

    fun clear() {
        heading.text = ""
        detail.text = ""
        visibility = View.GONE
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
