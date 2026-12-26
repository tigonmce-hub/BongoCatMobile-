package com.example.bongocat

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.KeyEvent
import android.view.View
import java.util.concurrent.ConcurrentHashMap

/** Teclado HUD independente da janela do personagem. Não recebe foco nem consome toques. */
class BombiKeyboardHudView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private fun dp(value: Float) = value * density
    private val pressed = ConcurrentHashMap.newKeySet<Int>()
    private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(232, 23, 24, 36) }
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(53, 55, 72) }
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(153, 93, 245) }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(100, 255, 255, 255); style = Paint.Style.STROKE; strokeWidth = dp(1f)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = android.graphics.Typeface.create("sans-serif-medium", 600)
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = GlassUi.accentLight; textAlign = Paint.Align.LEFT
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
    }

    init {
        activePaint.color = GlassUi.accent
        borderPaint.color = Color.argb(120, Color.red(GlassUi.accentLight), Color.green(GlassUi.accentLight), Color.blue(GlassUi.accentLight))
    }

    private val rows = listOf(
        listOf("Q","W","E","R","T","Y","U","I","O","P"),
        listOf("A","S","D","F","G","H","J","K","L"),
        listOf("Z","X","C","V","B","N","M"),
        listOf("CTRL","ALT","SPACE","SHIFT","ENTER")
    )
    private val codes = mapOf(
        "Q" to KeyEvent.KEYCODE_Q, "W" to KeyEvent.KEYCODE_W, "E" to KeyEvent.KEYCODE_E,
        "R" to KeyEvent.KEYCODE_R, "T" to KeyEvent.KEYCODE_T, "Y" to KeyEvent.KEYCODE_Y,
        "U" to KeyEvent.KEYCODE_U, "I" to KeyEvent.KEYCODE_I, "O" to KeyEvent.KEYCODE_O,
        "P" to KeyEvent.KEYCODE_P, "A" to KeyEvent.KEYCODE_A, "S" to KeyEvent.KEYCODE_S,
        "D" to KeyEvent.KEYCODE_D, "F" to KeyEvent.KEYCODE_F, "G" to KeyEvent.KEYCODE_G,
        "H" to KeyEvent.KEYCODE_H, "J" to KeyEvent.KEYCODE_J, "K" to KeyEvent.KEYCODE_K,
        "L" to KeyEvent.KEYCODE_L, "Z" to KeyEvent.KEYCODE_Z, "X" to KeyEvent.KEYCODE_X,
        "C" to KeyEvent.KEYCODE_C, "V" to KeyEvent.KEYCODE_V, "B" to KeyEvent.KEYCODE_B,
        "N" to KeyEvent.KEYCODE_N, "M" to KeyEvent.KEYCODE_M, "CTRL" to KeyEvent.KEYCODE_CTRL_LEFT,
        "ALT" to KeyEvent.KEYCODE_ALT_LEFT, "SPACE" to KeyEvent.KEYCODE_SPACE,
        "SHIFT" to KeyEvent.KEYCODE_SHIFT_LEFT, "ENTER" to KeyEvent.KEYCODE_ENTER
    )

    fun setKeyState(code: Int, down: Boolean) {
        post {
            if (down) pressed.add(code) else pressed.remove(code)
            invalidate()
        }
    }

    fun tapKey(code: Int) {
        setKeyState(code, true)
        postDelayed({ setKeyState(code, false) }, 130L)
    }

    fun clearPressed() { pressed.clear(); postInvalidate() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val outer = dp(8f)
        canvas.drawRoundRect(RectF(0f, 0f, w, h), dp(17f), dp(17f), backgroundPaint)
        titlePaint.textSize = dp(9f)
        canvas.drawText("BOMBI  •  TECLAS EM TEMPO REAL", outer + dp(3f), outer + dp(9f), titlePaint)
        val top = outer + dp(17f)
        val bottom = h - outer
        val rowGap = dp(4f)
        val rowHeight = ((bottom - top) - rowGap * 3f) / 4f
        rows.forEachIndexed { rowIndex, labels ->
            val weights = labels.map { if (rowIndex == 3) when (it) { "SPACE" -> 2.5f; "CTRL","ALT" -> 1.15f; "SHIFT","ENTER" -> 1.45f; else -> 1f } else 1f }
            val gap = dp(3f)
            val available = w - outer * 2f - gap * (labels.size - 1)
            val unit = available / weights.sum()
            var x = outer
            val y = top + rowIndex * (rowHeight + rowGap)
            labels.forEachIndexed { index, label ->
                val keyWidth = unit * weights[index]
                val code = codes[label] ?: -1
                val rect = RectF(x, y, x + keyWidth, y + rowHeight)
                canvas.drawRoundRect(rect, dp(5f), dp(5f), if (pressed.contains(code)) activePaint else keyPaint)
                canvas.drawRoundRect(rect, dp(5f), dp(5f), borderPaint)
                textPaint.textSize = dp(if (label.length > 4) 7f else if (label.length > 2) 8f else 10f)
                val caption = if (label == "SPACE") "␣" else label
                val baseline = rect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2f
                canvas.drawText(caption, rect.centerX(), baseline, textPaint)
                x += keyWidth + gap
            }
        }
    }
}
