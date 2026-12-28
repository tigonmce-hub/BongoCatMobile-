package com.example.bongocat

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.KeyEvent
import android.view.View
import java.util.concurrent.ConcurrentHashMap

/**
 * HUD de keystrokes: mostra exclusivamente as teclas físicas recebidas pelo
 * AccessibilityService. Não desenha teclado virtual e não consome eventos.
 */
class BombiKeyboardHudView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private fun dp(value: Float) = value * density
    private val pressed = ConcurrentHashMap.newKeySet<Int>()
    private val surfacePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = GlassUi.ink
        textAlign = Paint.Align.CENTER
        typeface = GlassUi.font(700)
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = GlassUi.muted
        textAlign = Paint.Align.CENTER
        typeface = GlassUi.font(500)
    }

    init {
        isFocusable = false
        isFocusableInTouchMode = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setLayerType(View.LAYER_TYPE_SOFTWARE, null)
    }

    private fun labelFor(code: Int): String? = when (code) {
        KeyEvent.KEYCODE_DEL -> "BACKSPACE"
        KeyEvent.KEYCODE_TAB -> "TAB"
        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> "ENTER"
        KeyEvent.KEYCODE_SPACE -> "SPACE"
        KeyEvent.KEYCODE_ESCAPE -> "ESC"
        KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> "SHIFT"
        KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT -> "CTRL"
        KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT -> "ALT"
        KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT -> "META"
        KeyEvent.KEYCODE_CAPS_LOCK -> "CAPS"
        KeyEvent.KEYCODE_DPAD_UP -> "↑"
        KeyEvent.KEYCODE_DPAD_DOWN -> "↓"
        KeyEvent.KEYCODE_DPAD_LEFT -> "←"
        KeyEvent.KEYCODE_DPAD_RIGHT -> "→"
        KeyEvent.KEYCODE_PAGE_UP -> "PGUP"
        KeyEvent.KEYCODE_PAGE_DOWN -> "PGDN"
        KeyEvent.KEYCODE_HOME -> "HOME"
        KeyEvent.KEYCODE_MOVE_END -> "END"
        in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> ('A'.code + (code - KeyEvent.KEYCODE_A)).toChar().toString()
        in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> ('0'.code + (code - KeyEvent.KEYCODE_0)).toChar().toString()
        in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> "F${code - KeyEvent.KEYCODE_F1 + 1}"
        else -> KeyEvent.keyCodeToString(code)
            .removePrefix("KEYCODE_")
            .replace('_', ' ')
            .takeIf { it.isNotBlank() && it != "UNKNOWN" }
    }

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

    fun clearPressed() {
        pressed.clear()
        postInvalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        surfacePaint.color = Color.argb(112, Color.red(GlassUi.pageBase), Color.green(GlassUi.pageBase), Color.blue(GlassUi.pageBase))
        canvas.drawRoundRect(RectF(0f, 0f, w, h), dp(18f), dp(18f), surfacePaint)

        val visible = pressed.toList().sorted().mapNotNull { code -> labelFor(code)?.let { code to it } }
        if (visible.isEmpty()) {
            hintPaint.textSize = dp(12f)
            canvas.drawText("Aguardando teclas físicas", w / 2f, h / 2f, hintPaint)
            hintPaint.textSize = dp(9f)
            canvas.drawText("As teclas pressionadas aparecerão aqui", w / 2f, h / 2f + dp(19f), hintPaint)
            return
        }

        val gap = dp(7f)
        val horizontal = dp(12f)
        val maxPerRow = ((w - horizontal * 2f + gap) / dp(72f)).toInt().coerceAtLeast(1)
        val rows = visible.chunked(maxPerRow)
        val chipHeight = dp(38f)
        val totalHeight = rows.size * chipHeight + (rows.size - 1) * gap
        var y = (h - totalHeight) / 2f

        rows.forEach { row ->
            val widths = row.map { (_, label) -> maxOf(dp(48f), dp((label.length * 8 + 24).toFloat())) }
            val rowWidth = widths.sum() + gap * (row.size - 1)
            var x = (w - rowWidth) / 2f
            row.forEachIndexed { index, (_, label) ->
                val rect = RectF(x, y, x + widths[index], y + chipHeight)
                keyPaint.color = Color.argb(190, Color.red(GlassUi.accent), Color.green(GlassUi.accent), Color.blue(GlassUi.accent))
                canvas.drawRoundRect(rect, dp(11f), dp(11f), keyPaint)
                borderPaint.color = Color.argb(185, 255, 255, 255)
                canvas.drawRoundRect(rect, dp(11f), dp(11f), borderPaint)
                textPaint.color = Color.WHITE
                textPaint.textSize = dp(if (label.length > 5) 9f else 11f)
                val baseline = rect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2f
                canvas.drawText(label, rect.centerX(), baseline, textPaint)
                x += widths[index] + gap
            }
            y += chipHeight + gap
        }
    }
}