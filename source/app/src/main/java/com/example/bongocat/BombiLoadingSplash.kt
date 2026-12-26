package com.example.bongocat

import android.content.Context
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/** Tela completa de carregamento com identidade própria, usada nas transições principais. */
// Mascote com animação contínua durante o carregamento.
class BombiLoadingSplash(context: Context, section: String) : FrameLayout(context) {
    init {
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        setBackground(GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.rgb(28, 24, 48), Color.rgb(65, 42, 91), Color.rgb(34, 39, 68))))
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(24), dp(28), dp(24))
        }
        val mascot = TextView(context).apply {
            text = "🐾"
            textSize = 66f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            ObjectAnimator.ofFloat(this, View.ROTATION, -10f, 10f).apply {
                duration = 900L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                start()
            }
            ObjectAnimator.ofFloat(this, View.SCALE_X, 0.94f, 1.06f).apply {
                duration = 780L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                start()
            }
            ObjectAnimator.ofFloat(this, View.SCALE_Y, 0.94f, 1.06f).apply {
                duration = 780L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                start()
            }
        }
        content.addView(mascot, LinearLayout.LayoutParams(dp(112), dp(100)))
        content.addView(TextView(context).apply {
            text = "BOMBI CAT"
            textSize = 20f
            letterSpacing = 0.16f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
        }, LinearLayout.LayoutParams(-1, -2))
        content.addView(TextView(context).apply {
            text = "Preparando $section..."
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(220, 210, 246))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        content.addView(ProgressBar(context).apply {
            isIndeterminate = true
            indeterminateTintList = android.content.res.ColorStateList.valueOf(Color.rgb(205, 169, 255))
        }, LinearLayout.LayoutParams(dp(52), dp(52)).apply { topMargin = dp(18) })
        addView(content, LayoutParams(-1, -1, Gravity.CENTER))
    }
}
