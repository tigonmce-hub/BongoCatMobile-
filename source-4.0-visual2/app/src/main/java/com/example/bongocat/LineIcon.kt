package com.example.bongocat

import android.graphics.*
import android.graphics.drawable.Drawable

/** Ícones de traço único, numa grade 24x24. Somente aparência. */
class LineIcon(private val kind: String, private val color: Int, private val sizePx: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.8f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        color = this@LineIcon.color
    }
    override fun getIntrinsicWidth() = sizePx
    override fun getIntrinsicHeight() = sizePx
    override fun draw(c: Canvas) {
        c.save()
        c.translate(bounds.left.toFloat(), bounds.top.toFloat())
        c.scale(bounds.width() / 24f, bounds.height() / 24f)
        fun l(vararg v: Float) {
            val p = Path().apply { moveTo(v[0], v[1]); for (i in 2 until v.size step 2) lineTo(v[i], v[i + 1]) }
            c.drawPath(p, paint)
        }
        fun o(x: Float, y: Float, r: Float) = c.drawCircle(x, y, r, paint)
        fun box(a: Float, b: Float, d: Float, e: Float, r: Float) = c.drawRoundRect(a, b, d, e, r, r, paint)
        when (kind) {
            "home" -> { l(3f, 11f, 12f, 3f, 21f, 11f); l(5f, 10f, 5f, 21f, 19f, 21f, 19f, 10f) }
            "spark" -> l(12f, 3f, 14f, 10f, 21f, 12f, 14f, 14f, 12f, 21f, 10f, 14f, 3f, 12f, 10f, 10f, 12f, 3f)
            "user" -> { o(12f, 8f, 4f); c.drawArc(4f, 14f, 20f, 28f, 180f, 180f, false, paint) }
            "wheel" -> { o(12f, 12f, 9f); l(12f, 3f, 12f, 21f); l(3f, 12f, 21f, 12f) }
            "keyboard" -> { box(2f, 6f, 22f, 18f, 3f); l(6f, 10f, 7f, 10f); l(11.5f, 10f, 12.5f, 10f); l(17f, 10f, 18f, 10f); l(7f, 14f, 17f, 14f) }
            "mouse" -> { box(6f, 3f, 18f, 21f, 6f); l(12f, 7f, 12f, 10f) }
            else -> { box(3f, 5f, 21f, 19f, 4f); o(15f, 12f, 2.5f) }
        }
        c.restore()
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
    @Deprecated("") override fun getOpacity() = PixelFormat.TRANSLUCENT
}
