package com.example.bongocat

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.Typeface

/** Ícones vetoriais próprios do Bombi; não depende de emoji ou fonte externa. */
class BombiIconDrawable(
    private val density: Float,
    private val kind: String,
    color: Int
) : Drawable() {
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = 6.2f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.width() <= 0 || b.height() <= 0) return
        val save = canvas.save()
        canvas.translate(b.left.toFloat(), b.top.toFloat())
        canvas.scale(b.width() / 100f, b.height() / 100f)
        when (kind) {
            "logo" -> drawLogo(canvas)
            "discord" -> drawDiscord(canvas)
            "paw" -> drawPaw(canvas)
            "store" -> {
                canvas.drawRoundRect(RectF(22f, 36f, 78f, 84f), 9f, 9f, line)
                canvas.drawPath(Path().apply { moveTo(34f,36f); cubicTo(34f,14f,66f,14f,66f,36f) }, line)
                canvas.drawLine(22f,51f,78f,51f,line)
            }
            "trophy" -> {
                canvas.drawPath(Path().apply { moveTo(30f,18f); lineTo(70f,18f); lineTo(66f,56f); quadTo(50f,72f,34f,56f); close() }, line)
                canvas.drawPath(Path().apply { moveTo(30f,27f); lineTo(14f,27f); lineTo(14f,42f); quadTo(18f,56f,35f,56f); moveTo(70f,27f); lineTo(86f,27f); lineTo(86f,42f); quadTo(82f,56f,65f,56f) }, line)
                canvas.drawLine(50f,68f,50f,82f,line)
                canvas.drawLine(34f,84f,66f,84f,line)
            }
            "compass" -> {
                canvas.drawCircle(50f,50f,38f,line)
                canvas.drawCircle(50f,50f,4f,fill)
                canvas.drawPath(Path().apply { moveTo(64f,24f); lineTo(55f,55f); lineTo(24f,68f); lineTo(39f,39f); close() },line)
            }
            "heart" -> {
                canvas.drawPath(Path().apply {
                    moveTo(50f,82f)
                    cubicTo(40f,72f,13f,54f,13f,34f)
                    cubicTo(13f,10f,42f,8f,50f,29f)
                    cubicTo(58f,8f,87f,10f,87f,34f)
                    cubicTo(87f,54f,60f,72f,50f,82f)
                    close()
                },line)
            }
            "clock" -> {
                canvas.drawCircle(50f,50f,37f,line)
                canvas.drawPath(Path().apply { moveTo(50f,25f); lineTo(50f,51f); lineTo(69f,62f) },line)
                canvas.drawCircle(50f,50f,3.5f,fill)
            }
            "shield" -> {
                canvas.drawPath(Path().apply {
                    moveTo(50f,10f); lineTo(83f,23f); lineTo(80f,57f)
                    quadTo(74f,78f,50f,91f); quadTo(26f,78f,20f,57f)
                    lineTo(17f,23f); close()
                },line)
                canvas.drawPath(Path().apply { moveTo(34f,51f); lineTo(45f,62f); lineTo(67f,38f) },line)
            }
            "calendar" -> {
                canvas.drawRoundRect(RectF(15f,20f,85f,86f),9f,9f,line)
                canvas.drawLine(15f,39f,85f,39f,line)
                canvas.drawLine(33f,11f,33f,29f,line)
                canvas.drawLine(67f,11f,67f,29f,line)
                for (r in 0..1) for (c in 0..2) canvas.drawCircle(31f+c*19f,53f+r*17f,3.2f,fill)
            }
            "sun" -> {
                canvas.drawCircle(50f,50f,18f,line)
                for (a in 0..7) {
                    val angle = Math.toRadians(a*45.0)
                    val x1 = 50f + (27f*kotlin.math.cos(angle)).toFloat()
                    val y1 = 50f + (27f*kotlin.math.sin(angle)).toFloat()
                    val x2 = 50f + (39f*kotlin.math.cos(angle)).toFloat()
                    val y2 = 50f + (39f*kotlin.math.sin(angle)).toFloat()
                    canvas.drawLine(x1,y1,x2,y2,line)
                }
            }
            "moon" -> {
                canvas.drawPath(Path().apply {
                    moveTo(69f,15f)
                    cubicTo(45f,19f,31f,39f,35f,60f)
                    cubicTo(39f,81f,59f,91f,78f,80f)
                    cubicTo(67f,81f,55f,73f,51f,61f)
                    cubicTo(45f,43f,53f,25f,69f,15f)
                    close()
                }, line)
                canvas.drawCircle(77f,25f,3f,fill)
            }
            "document" -> {
                canvas.drawPath(Path().apply {
                    moveTo(28f,10f); lineTo(62f,10f); lineTo(78f,26f)
                    lineTo(78f,90f); lineTo(28f,90f); close()
                    moveTo(62f,10f); lineTo(62f,27f); lineTo(78f,27f)
                },line)
                canvas.drawLine(39f,48f,67f,48f,line)
                canvas.drawLine(39f,61f,67f,61f,line)
                canvas.drawLine(39f,74f,61f,74f,line)
            }
            "scales" -> {
                canvas.drawLine(50f,17f,50f,85f,line)
                canvas.drawLine(26f,31f,74f,31f,line)
                canvas.drawPath(Path().apply { moveTo(26f,31f); lineTo(13f,58f); quadTo(26f,70f,39f,58f); close() },line)
                canvas.drawPath(Path().apply { moveTo(74f,31f); lineTo(61f,58f); quadTo(74f,70f,87f,58f); close() },line)
                canvas.drawLine(35f,86f,65f,86f,line)
            }
            "move" -> {
                canvas.drawLine(50f,18f,50f,82f,line)
                canvas.drawLine(18f,50f,82f,50f,line)
                canvas.drawPath(Path().apply {
                    moveTo(50f,8f); lineTo(40f,21f); moveTo(50f,8f); lineTo(60f,21f)
                    moveTo(50f,92f); lineTo(40f,79f); moveTo(50f,92f); lineTo(60f,79f)
                    moveTo(8f,50f); lineTo(21f,40f); moveTo(8f,50f); lineTo(21f,60f)
                    moveTo(92f,50f); lineTo(79f,40f); moveTo(92f,50f); lineTo(79f,60f)
                },line)
            }
            "close" -> {
                canvas.drawLine(23f,23f,77f,77f,line)
                canvas.drawLine(77f,23f,23f,77f,line)
            }
            "robot", "ai" -> {
                canvas.drawRoundRect(RectF(18f,27f,82f,78f),14f,14f,line)
                canvas.drawLine(50f,12f,50f,27f,line)
                canvas.drawCircle(50f,10f,4f,fill)
                canvas.drawCircle(36f,49f,5f,fill)
                canvas.drawCircle(64f,49f,5f,fill)
                canvas.drawPath(Path().apply { moveTo(37f,65f); quadTo(50f,74f,63f,65f) },line)
            }
            "profile", "user" -> {
                canvas.drawCircle(50f,32f,16f,line)
                canvas.drawPath(Path().apply { moveTo(18f,86f); quadTo(20f,57f,50f,57f); quadTo(80f,57f,82f,86f) },line)
            }
            "sparkle" -> {
                canvas.drawPath(Path().apply { moveTo(50f,8f); lineTo(59f,40f); lineTo(91f,50f); lineTo(59f,60f); lineTo(50f,92f); lineTo(41f,60f); lineTo(9f,50f); lineTo(41f,40f); close() },line)
                canvas.drawCircle(80f,18f,4f,fill)
            }
            "waves" -> {
                canvas.drawPath(Path().apply { moveTo(10f,38f); cubicTo(24f,22f,36f,22f,50f,38f); cubicTo(64f,54f,76f,54f,90f,38f) },line)
                canvas.drawPath(Path().apply { moveTo(10f,62f); cubicTo(24f,46f,36f,46f,50f,62f); cubicTo(64f,78f,76f,78f,90f,62f) },line)
            }
            "lock" -> {
                canvas.drawRoundRect(RectF(22f,43f,78f,86f),9f,9f,line)
                canvas.drawPath(Path().apply { moveTo(33f,43f); lineTo(33f,30f); quadTo(33f,10f,50f,10f); quadTo(67f,10f,67f,30f); lineTo(67f,43f) },line)
                canvas.drawCircle(50f,62f,4f,fill)
                canvas.drawLine(50f,66f,50f,75f,line)
            }
            "medal" -> {
                canvas.drawPath(Path().apply { moveTo(31f,10f); lineTo(44f,10f); lineTo(50f,40f); lineTo(36f,31f); close(); moveTo(69f,10f); lineTo(56f,10f); lineTo(50f,40f); lineTo(64f,31f); close() },line)
                canvas.drawCircle(50f,63f,22f,line)
                canvas.drawPath(Path().apply { moveTo(50f,47f); lineTo(55f,58f); lineTo(67f,59f); lineTo(58f,67f); lineTo(61f,79f); lineTo(50f,73f); lineTo(39f,79f); lineTo(42f,67f); lineTo(33f,59f); lineTo(45f,58f); close() },line)
            }
            "image" -> {
                canvas.drawRoundRect(RectF(12f,17f,88f,83f),9f,9f,line)
                canvas.drawCircle(68f,36f,7f,line)
                canvas.drawPath(Path().apply { moveTo(18f,73f); lineTo(39f,49f); lineTo(53f,64f); lineTo(66f,51f); lineTo(84f,74f) },line)
            }
            "text" -> {
                canvas.drawPath(Path().apply { moveTo(22f,80f); lineTo(50f,18f); lineTo(78f,80f); moveTo(34f,58f); lineTo(66f,58f) },line)
            }
            "ribbon" -> {
                canvas.drawPath(Path().apply { moveTo(50f,43f); cubicTo(13f,4f,10f,57f,44f,54f); moveTo(50f,43f); cubicTo(87f,4f,90f,57f,56f,54f); moveTo(44f,53f); lineTo(31f,88f); lineTo(50f,74f); lineTo(69f,88f); lineTo(56f,53f) },line)
                canvas.drawCircle(50f,47f,7f,fill)
            }
            "crown" -> {
                canvas.drawPath(Path().apply { moveTo(15f,33f); lineTo(31f,49f); lineTo(42f,20f); lineTo(58f,49f); lineTo(73f,22f); lineTo(85f,49f); lineTo(91f,33f); lineTo(82f,78f); lineTo(20f,78f); close() },line)
                canvas.drawLine(22f,87f,80f,87f,line)
            }
            "keyboard" -> {
                canvas.drawRoundRect(RectF(10f,23f,90f,77f),9f,9f,line)
                for (row in 0..2) for (col in 0..5) {
                    val x = 22f + col * 11.5f
                    val y = 35f + row * 13f
                    canvas.drawRoundRect(RectF(x,y,x+7f,y+6f),1.5f,1.5f,fill)
                }
                canvas.drawRoundRect(RectF(33f,68f,67f,72f),2f,2f,fill)
            }
            "settings" -> {
                canvas.drawCircle(50f,50f,17f,line)
                canvas.drawCircle(50f,50f,5f,line)
                for (a in 0..7) {
                    val angle = Math.toRadians(a * 45.0)
                    val x1 = 50f + (22f * kotlin.math.cos(angle)).toFloat()
                    val y1 = 50f + (22f * kotlin.math.sin(angle)).toFloat()
                    val x2 = 50f + (34f * kotlin.math.cos(angle)).toFloat()
                    val y2 = 50f + (34f * kotlin.math.sin(angle)).toFloat()
                    canvas.drawLine(x1,y1,x2,y2,line)
                }
            }
            "music" -> {
                canvas.drawPath(Path().apply { moveTo(62f,18f); lineTo(62f,69f); cubicTo(62f,83f,43f,87f,37f,77f); cubicTo(31f,66f,45f,59f,58f,64f) },line)
            }
            "chat" -> {
                canvas.drawRoundRect(RectF(12f,17f,88f,73f),15f,15f,line)
                canvas.drawPath(Path().apply { moveTo(31f,73f); lineTo(25f,88f); lineTo(50f,73f) },line)
                canvas.drawCircle(35f,45f,3f,fill); canvas.drawCircle(50f,45f,3f,fill); canvas.drawCircle(65f,45f,3f,fill)
            }
            "palette" -> {
                canvas.drawOval(RectF(12f,15f,88f,85f),line)
                canvas.drawCircle(35f,37f,5f,fill); canvas.drawCircle(54f,29f,5f,fill); canvas.drawCircle(71f,43f,5f,fill); canvas.drawCircle(39f,62f,5f,fill)
            }
            "phone" -> {
                canvas.drawRoundRect(RectF(30f,8f,70f,92f),10f,10f,line)
                canvas.drawLine(42f,18f,58f,18f,line)
                canvas.drawLine(43f,82f,57f,82f,line)
            }
            "camera" -> {
                canvas.drawRoundRect(RectF(12f,28f,88f,80f),10f,10f,line)
                canvas.drawRoundRect(RectF(31f,17f,52f,30f),4f,4f,line)
                canvas.drawCircle(52f,54f,16f,line)
            }
            "bell" -> {
                canvas.drawPath(Path().apply { moveTo(23f,69f); quadTo(32f,57f,32f,39f); quadTo(32f,18f,50f,18f); quadTo(68f,18f,68f,39f); quadTo(68f,57f,77f,69f); close() },line)
                canvas.drawLine(18f,70f,82f,70f,line)
                canvas.drawArc(RectF(42f,73f,58f,89f),0f,180f,false,line)
            }
            "mouse" -> {
                canvas.drawRoundRect(RectF(28f,10f,72f,90f),22f,22f,line)
                canvas.drawLine(50f,12f,50f,38f,line)
                canvas.drawLine(50f,18f,50f,34f,fill)
            }
            "home" -> {
                canvas.drawPath(Path().apply { moveTo(12f,48f); lineTo(50f,15f); lineTo(88f,48f); moveTo(23f,43f); lineTo(23f,84f); lineTo(77f,84f); lineTo(77f,43f); moveTo(43f,84f); lineTo(43f,59f); lineTo(57f,59f); lineTo(57f,84f) },line)
            }
            else -> drawPaw(canvas)
        }
        canvas.restoreToCount(save)
    }

    private fun drawDiscord(canvas: Canvas) {
        val shell = Path().apply {
            moveTo(23f, 27f)
            quadTo(50f, 10f, 77f, 27f)
            quadTo(91f, 45f, 84f, 75f)
            quadTo(72f, 88f, 61f, 87f)
            lineTo(56f, 78f)
            quadTo(50f, 81f, 44f, 78f)
            lineTo(39f, 87f)
            quadTo(27f, 88f, 16f, 75f)
            quadTo(9f, 45f, 23f, 27f)
            close()
        }
        canvas.drawPath(shell, line)
        canvas.drawPath(Path().apply { moveTo(31f,40f); quadTo(50f,30f,69f,40f) }, line)
        canvas.drawCircle(38f,55f,5f,fill)
        canvas.drawCircle(62f,55f,5f,fill)
        canvas.drawPath(Path().apply { moveTo(39f,69f); quadTo(50f,76f,61f,69f) },line)
    }

    private fun drawLogo(canvas: Canvas) {
        canvas.drawPath(Path().apply {
            moveTo(17f,43f); lineTo(19f,12f); lineTo(41f,29f)
            quadTo(50f,25f,59f,29f); lineTo(81f,12f); lineTo(83f,43f)
            quadTo(91f,74f,50f,89f); quadTo(9f,74f,17f,43f); close()
        }, line)
        canvas.drawCircle(36f,54f,3.5f,fill)
        canvas.drawCircle(64f,54f,3.5f,fill)
        canvas.drawPath(Path().apply { moveTo(45f,65f); lineTo(50f,69f); lineTo(55f,65f) },line)
        val letter = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = line.color
            style = Paint.Style.FILL
            textAlign = Paint.Align.CENTER
            textSize = 34f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        canvas.drawText("B", 50f, 48f, letter)
    }

    private fun drawPaw(canvas: Canvas) {
        canvas.drawOval(RectF(34f,49f,66f,77f),fill)
        canvas.drawCircle(25f,39f,8f,fill)
        canvas.drawCircle(43f,25f,8f,fill)
        canvas.drawCircle(62f,27f,8f,fill)
        canvas.drawCircle(77f,42f,8f,fill)
    }

    override fun setAlpha(alpha: Int) { line.alpha = alpha; fill.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) { line.colorFilter = colorFilter; fill.colorFilter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    override fun getIntrinsicWidth(): Int = (22f * density).toInt()
    override fun getIntrinsicHeight(): Int = (22f * density).toInt()

    companion object {
        fun kindForSymbol(symbol: String): String = when {
            symbol.contains("Discord", ignoreCase = true) -> "discord"
            symbol.contains("📄") -> "document"
            symbol.contains("⚖") -> "scales"
            symbol.contains("↕") || symbol.contains("↔") -> "move"
            symbol.contains("✕") || symbol.contains("×") -> "close"
            symbol.contains("🛍") -> "store"
            symbol.contains("🏆") -> "trophy"
            symbol.contains("🤖") -> "robot"
            symbol.contains("👤") -> "profile"
            symbol.contains("🌊") -> "waves"
            symbol.contains("🌌") || symbol.contains("✨") -> "sparkle"
            symbol.contains("🔒") -> "lock"
            symbol.contains("🏅") -> "medal"
            symbol.contains("🖼") -> "image"
            symbol.contains("🔤") -> "text"
            symbol.contains("🎀") -> "ribbon"
            symbol.contains("👑") -> "crown"
            symbol.contains("⌨") -> "keyboard"
            symbol.contains("⚙") -> "settings"
            symbol.contains("🔔") -> "bell"
            symbol.contains("🎵") || symbol.contains("♫") -> "music"
            symbol.contains("💬") -> "chat"
            symbol.contains("🎨") -> "palette"
            symbol.contains("📷") -> "camera"
            symbol.contains("📱") -> "phone"
            symbol.contains("🖱") -> "mouse"
            symbol.contains("⌂") -> "home"
            symbol.contains("🐾") -> "paw"
            symbol.contains("♛") || symbol.contains("👑") -> "crown"
            symbol.contains("◉") || symbol.contains("👤") -> "profile"
            symbol.contains("✧") || symbol.contains("✦") -> "sparkle"
            symbol.contains("📖") || symbol.contains("🎀") -> "ribbon"
            else -> "sparkle"
        }

        fun cleanLabel(label: String): String {
            val prefixes = listOf("🛍", "🏆", "🤖", "👤", "🌊", "🌌", "✨", "🔒", "🏅", "🖼️", "🖼", "🔤", "🎀", "👑", "⌨️", "⌨", "⚙", "🔔", "🖱️", "🖱", "📱", "🐾", "🌅", "🍃", "💜", "🌙", "🪨", "🎵", "♫", "💬", "🎨", "📷", "📄", "⚖️", "⚖", "↕️", "↕", "↔", "✕", "×")
            var result = label.trim()
            for (prefix in prefixes) if (result.startsWith(prefix)) {
                result = result.removePrefix(prefix).trimStart()
                break
            }
            val suffixes = listOf("🐾", "🤖", "🏆", "🛍", "🔔", "🎀", "👑", "✨", "🌊")
            for (suffix in suffixes) if (result.endsWith(suffix)) {
                result = result.removeSuffix(suffix).trimEnd()
                break
            }
            return result
        }
    }
}
