package com.example.bongocat

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/** Loading de tela cheia com o mascote e a paleta Glass ativa do aplicativo. */
class BombiLoadingSplash(context: Context, section: String) : FrameLayout(context) {
    init {
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val selectedTheme = context.getSharedPreferences("bongo_custom", Context.MODE_PRIVATE)
            .getString("bombi_ui_theme", "aurora") ?: "aurora"
        val themeName = when (selectedTheme) {
            "lavender" -> "Lavanda"
            "ocean" -> "Oceano"
            "rose" -> "Rosa"
            "midnight" -> "Meia-noite"
            "mint" -> "Menta"
            "sunset" -> "Pôr do sol"
            "graphite" -> "Grafite"
            else -> "Aurora"
        }
        val bgEnd = blend(GlassUi.pageBase, GlassUi.accent, 0.10f)
        background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(GlassUi.pageBase, bgEnd, blend(GlassUi.pageBase, GlassUi.accentLight, 0.14f))
        )

        addView(
            GlassUi.glow(context, Color.argb(72, Color.red(GlassUi.accent), Color.green(GlassUi.accent), Color.blue(GlassUi.accent)), dp(260).toFloat()),
            LayoutParams(dp(260), dp(260), Gravity.CENTER)
        )

        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(30), dp(28), dp(28))
            background = GlassUi.glass(context, 30f, strong = true)
            GlassUi.elevate(this, 18f)
        }

        val mascot = ImageView(context).apply {
            setImageResource(R.drawable.bombi_character)
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            contentDescription = "Bombi"
            ObjectAnimator.ofFloat(this, View.ROTATION, -3f, 3f).apply {
                duration = 1700L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                start()
            }
            ObjectAnimator.ofFloat(this, View.SCALE_X, 0.97f, 1.03f).apply {
                duration = 1450L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                start()
            }
            ObjectAnimator.ofFloat(this, View.SCALE_Y, 0.97f, 1.03f).apply {
                duration = 1450L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                start()
            }
        }
        panel.addView(mascot, LinearLayout.LayoutParams(dp(148), dp(126)))

        panel.addView(TextView(context).apply {
            text = "BOMBI CAT MOBILE"
            textSize = 18f
            letterSpacing = 0.12f
            gravity = Gravity.CENTER
            setTextColor(GlassUi.ink)
            typeface = GlassUi.font(800)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        panel.addView(TextView(context).apply {
            text = "Preparando $section"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(GlassUi.muted)
            typeface = GlassUi.font(500)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(7) })

        panel.addView(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            progressTintList = android.content.res.ColorStateList.valueOf(GlassUi.accent)
            indeterminateTintList = android.content.res.ColorStateList.valueOf(GlassUi.accent)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(
                Color.argb(42, Color.red(GlassUi.accent), Color.green(GlassUi.accent), Color.blue(GlassUi.accent))
            )
        }, LinearLayout.LayoutParams(dp(178), dp(5)).apply { topMargin = dp(20) })

        panel.addView(TextView(context).apply {
            text = "Tema ativo: $themeName"
            textSize = 10.5f
            gravity = Gravity.CENTER
            setTextColor(GlassUi.muted)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })

        addView(panel, LayoutParams(dp(310), -2, Gravity.CENTER))
    }

    private fun blend(from: Int, to: Int, amount: Float): Int {
        val t = amount.coerceIn(0f, 1f)
        return Color.rgb(
            (Color.red(from) + (Color.red(to) - Color.red(from)) * t).toInt(),
            (Color.green(from) + (Color.green(to) - Color.green(from)) * t).toInt(),
            (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t).toInt()
        )
    }
}
