package com.mfawad.swipeclean

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

object Ui {
    val BG = Color.parseColor("#101418")
    val SURFACE = Color.parseColor("#1C232B")
    val RED = Color.parseColor("#E5484D")
    val GREEN = Color.parseColor("#30A46C")
    val GOLD = Color.parseColor("#F5A524")
    val BLUE = Color.parseColor("#3B82F6")
    val MUTED = Color.parseColor("#9AA5B1")

    fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    fun Context.rounded(color: Int, radius: Int = 14): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }

    fun Context.text(value: String, size: Float = 14f, color: Int = Color.WHITE): TextView =
        TextView(this).apply { text = value; textSize = size; setTextColor(color) }

    fun Context.button(label: String, color: Int = SURFACE, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = rounded(color)
            stateListAnimator = null
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(10), 0, dp(10), 0)
            setOnClickListener { onClick() }
        }

    fun Context.row(vararg views: View): LinearLayout = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        views.forEach {
            addView(it, LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
        }
    }

    /** Vertical screen that stays clear of the status and navigation bars. */
    fun Activity.screen(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(BG)
        setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            v.setPadding(bars.left + dp(10), bars.top + dp(8), bars.right + dp(10), bars.bottom + dp(8))
            insets
        }
    }
}
