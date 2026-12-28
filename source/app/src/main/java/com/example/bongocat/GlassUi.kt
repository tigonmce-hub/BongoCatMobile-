package com.example.bongocat

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.ColorFilter
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Button
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Sistema visual "Liquid Glass" do Bombi.
 *
 * Tudo aqui é apenas aparência: cores, superfícies de vidro, fundo decorativo,
 * animações de entrada e feedback de toque. Nenhuma regra do app, do gato ou
 * dos serviços depende deste arquivo.
 */
object GlassUi {
    // ───────────── Paleta ─────────────
    var ink: Int = Color.rgb(24, 58, 43)
        private set
    var inkSoft: Int = Color.rgb(54, 83, 68)
        private set
    var muted: Int = Color.rgb(104, 125, 111)
        private set
    var accent: Int = Color.rgb(190, 38, 54)
        private set
    var accentLight: Int = Color.rgb(232, 190, 94)
        private set
    var accentDeep: Int = Color.rgb(145, 25, 40)
        private set
    var success: Int = Color.rgb(35, 125, 77)
        private set
    var warning: Int = Color.rgb(181, 125, 30)
        private set
    var lavender: Int = Color.rgb(184, 145, 65)
        private set
    var pageBase: Int = Color.rgb(246, 249, 241)
        private set
    private var surfaceTop: Int = Color.WHITE
    private var surfaceBottom: Int = Color.rgb(250, 247, 251)
    private var darkMode: Boolean = false

    fun setPalette(
        inkColor: Int, inkSoftColor: Int, mutedColor: Int,
        accentColor: Int, accentLightColor: Int, accentDeepColor: Int,
        successColor: Int, warningColor: Int, lavenderColor: Int,
        pageColor: Int, surfaceColor: Int, dark: Boolean
    ) {
        ink = inkColor
        inkSoft = inkSoftColor
        muted = mutedColor
        accent = accentColor
        accentLight = accentLightColor
        accentDeep = accentDeepColor
        success = successColor
        warning = warningColor
        lavender = lavenderColor
        pageBase = pageColor
        surfaceTop = surfaceColor
        surfaceBottom = if (dark) Color.rgb(36, 38, 48) else Color.rgb(255, 252, 255)
        darkMode = dark
    }

    fun dpf(ctx: Context, v: Float): Float = v * ctx.resources.displayMetrics.density

    /** Fonte com peso variável (semibold, heavy…) quando o Android permite. */
    fun font(weight: Int): Typeface =
        if (Build.VERSION.SDK_INT >= 28) {
            Typeface.create(Typeface.DEFAULT, weight, false)
        } else when {
            weight >= 700 -> Typeface.create("sans-serif", Typeface.BOLD)
            weight >= 500 -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
            else -> Typeface.create("sans-serif", Typeface.NORMAL)
        }

    // ───────────── Superfícies ─────────────

    /** Vidro claro e translúcido. [strong] deixa o vidro mais opaco (painéis sobre outros apps). */
    fun glass(ctx: Context, radiusDp: Float, strong: Boolean = false): GlassDrawable = GlassDrawable(
        radiusPx = if (radiusDp < 0f) -1f else dpf(ctx, radiusDp),
        fillTop = Color.argb(if (strong) 238 else 188, Color.red(surfaceTop), Color.green(surfaceTop), Color.blue(surfaceTop)),
        fillBottom = Color.argb(if (strong) 224 else 142, Color.red(surfaceBottom), Color.green(surfaceBottom), Color.blue(surfaceBottom)),
        glossAlpha = if (strong) 54 else 92,
        edgeAlpha = if (darkMode) 175 else 220,
        hairColor = if (darkMode) Color.argb(74, 255, 255, 255) else Color.argb(48, 140, 92, 140),
        hairPx = dpf(ctx, 0.8f),
        edgePx = dpf(ctx, 1.3f),
        outlineAlpha = if (strong) 0.92f else 0.58f
    )

    /** Botão principal: rosa vibrante com brilho de vidro por cima. */
    fun accent(ctx: Context, radiusDp: Float): GlassDrawable = GlassDrawable(
        radiusPx = if (radiusDp < 0f) -1f else dpf(ctx, radiusDp),
        fillTop = accent,
        fillBottom = accentDeep,
        glossAlpha = 106,
        edgeAlpha = 210,
        hairColor = Color.argb(110, Color.red(accentDeep), Color.green(accentDeep), Color.blue(accentDeep)),
        hairPx = dpf(ctx, 0.8f),
        edgePx = dpf(ctx, 1.2f),
        outlineAlpha = 1f
    )

    /** Vidro tingido com [color] (chips de status, botão de sucesso). */
    fun tinted(ctx: Context, color: Int, strong: Boolean = false): GlassDrawable {
        val r = Color.red(color); val g = Color.green(color); val b = Color.blue(color)
        return GlassDrawable(
            radiusPx = -1f,
            fillTop = Color.argb(if (strong) 70 else 46, r, g, b),
            fillBottom = Color.argb(if (strong) 46 else 28, r, g, b),
            glossAlpha = 70,
            edgeAlpha = 150,
            hairColor = Color.argb(if (strong) 110 else 74, r, g, b),
            hairPx = dpf(ctx, 0.8f),
            edgePx = dpf(ctx, 1.1f),
            outlineAlpha = 0.2f
        )
    }

    /** Pastilha suave usada nos botões do painel flutuante (legível sobre qualquer app). */
    fun soft(ctx: Context, radiusDp: Float): GlassDrawable = GlassDrawable(
        radiusPx = if (radiusDp < 0f) -1f else dpf(ctx, radiusDp),
        fillTop = Color.argb(242, Color.red(surfaceTop), Color.green(surfaceTop), Color.blue(surfaceTop)),
        fillBottom = Color.argb(220, Color.red(surfaceBottom), Color.green(surfaceBottom), Color.blue(surfaceBottom)),
        glossAlpha = 90,
        edgeAlpha = if (darkMode) 185 else 235,
        hairColor = Color.argb(58, Color.red(accent), Color.green(accent), Color.blue(accent)),
        hairPx = dpf(ctx, 0.8f),
        edgePx = dpf(ctx, 1.2f),
        outlineAlpha = 0.2f
    )

    /** Cartão selecionável (ex.: escolha de skin). Ativo ganha tom rosa e borda de destaque. */
    fun selectable(ctx: Context, radiusDp: Float, active: Boolean): GlassDrawable = GlassDrawable(
        radiusPx = dpf(ctx, radiusDp),
        fillTop = if (active) Color.argb(235, Color.red(accentLight), Color.green(accentLight), Color.blue(accentLight)) else Color.argb(238, Color.red(surfaceTop), Color.green(surfaceTop), Color.blue(surfaceTop)),
        fillBottom = if (active) Color.argb(220, Color.red(accent), Color.green(accent), Color.blue(accent)) else Color.argb(210, Color.red(surfaceBottom), Color.green(surfaceBottom), Color.blue(surfaceBottom)),
        glossAlpha = 90,
        edgeAlpha = if (active) 255 else if (darkMode) 175 else 220,
        hairColor = if (active) Color.argb(210, Color.red(accent), Color.green(accent), Color.blue(accent)) else Color.argb(54, Color.red(accent), Color.green(accent), Color.blue(accent)),
        hairPx = if (active) dpf(ctx, 1.6f) else dpf(ctx, 0.8f),
        edgePx = dpf(ctx, 1.2f),
        outlineAlpha = 0.2f
    )

    /** Dá sombra suave e colorida a uma superfície (sem sombra preta pesada). */
    fun elevate(v: View, dpv: Float, shadow: Int = Color.rgb(160, 64, 120)) {
        v.elevation = dpf(v.context, dpv)
        v.outlineProvider = ViewOutlineProvider.BACKGROUND
        if (Build.VERSION.SDK_INT >= 28) {
            v.outlineSpotShadowColor = shadow
            v.outlineAmbientShadowColor = shadow
        }
    }

    /** Recorta a view em cantos arredondados (usado nas imagens). */
    fun roundClip(v: View, radiusDp: Float) {
        val r = dpf(v.context, radiusDp)
        v.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, r)
            }
        }
        v.clipToOutline = true
    }

    /** Fundo com pequena folga, para botões vizinhos não se encostarem. */
    fun inset(d: Drawable, h: Int, v: Int): Drawable = InsetDrawable(d, h, v, h, v)

    /** Halo de luz suave (decoração atrás das ilustrações). */
    fun glow(ctx: Context, color: Int, sizeDp: Float): View = View(ctx).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        background = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = dpf(ctx, sizeDp / 2f)
            colors = intArrayOf(color, color and 0x00FFFFFF)
        }
    }

    // ───────────── Interação ─────────────

    /** Toque com "mola": encolhe ao pressionar e volta com leve rebote, com vibração curta. */
    @SuppressLint("ClickableViewAccessibility")
    fun pressable(v: View, haptic: Boolean = true, scale: Float = 0.96f, onClick: () -> Unit) {
        v.isClickable = true
        v.isFocusable = true
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.animate().scaleX(scale).scaleY(scale).setStartDelay(0L).setDuration(110L)
                        .setInterpolator(DecelerateInterpolator()).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.animate().scaleX(1f).scaleY(1f).setStartDelay(0L).setDuration(300L)
                        .setInterpolator(OvershootInterpolator(2.4f)).start()
                }
            }
            false
        }
        v.setOnClickListener { view ->
            if (haptic) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            onClick()
        }
    }

    /** Faz o TalkBack anunciar a view como botão. */
    fun asButton(v: View) {
        v.setAccessibilityDelegate(object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Button::class.java.name
            }
        })
    }

    /** Entrada escalonada: cada elemento surge deslizando e clareando. */
    fun reveal(
        ctx: Context, views: List<View>, fromXdp: Float, fromYdp: Float,
        stepMs: Long = 55L, durationMs: Long = 480L, delayMs: Long = 0L
    ) {
        val dx = dpf(ctx, fromXdp)
        val dy = dpf(ctx, fromYdp)
        views.forEachIndexed { i, v ->
            v.alpha = 0f
            v.translationX = dx
            v.translationY = dy
            v.animate().alpha(1f).translationX(0f).translationY(0f)
                .setStartDelay(delayMs + i * stepMs).setDuration(durationMs)
                .setInterpolator(DecelerateInterpolator(2.2f)).start()
        }
    }

    /** Flutuação suave e infinita (o gato "respira" na vitrine). */
    fun floatLoop(v: View, ampDp: Float, durationMs: Long, delayMs: Long = 0L) {
        val a = ObjectAnimator.ofFloat(v, View.TRANSLATION_Y, 0f, -dpf(v.context, ampDp)).apply {
            duration = durationMs
            startDelay = delayMs
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }
        v.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) { if (!a.isStarted) a.start() }
            override fun onViewDetachedFromWindow(view: View) { a.cancel() }
        })
        if (v.isAttachedToWindow && !a.isStarted) a.start()
    }
}

/**
 * Superfície de vidro desenhada à mão: preenchimento translúcido em degradê,
 * brilho especular no topo, borda de luz (clara em dois cantos, como no vidro
 * líquido) e um fio de contorno discreto para dar definição sobre fundo claro.
 */
class GlassDrawable(
    private val radiusPx: Float,
    private val fillTop: Int,
    private val fillBottom: Int,
    private val glossAlpha: Int,
    private val edgeAlpha: Int,
    private val hairColor: Int,
    private val hairPx: Float,
    private val edgePx: Float,
    private val outlineAlpha: Float
) : Drawable() {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glossPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val hairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = RectF()
    private val edgeRect = RectF()
    private val hairRect = RectF()
    private val glossRect = RectF()
    private val clipPath = Path()
    private var radius = 0f
    private var master = 255

    private fun resolveRadius(w: Float, h: Float): Float {
        val half = min(w, h) / 2f
        return if (radiusPx < 0f) half else min(radiusPx, half)
    }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        if (w <= 0f || h <= 0f) return
        val l = bounds.left.toFloat()
        val t = bounds.top.toFloat()
        rect.set(l, t, l + w, t + h)
        radius = resolveRadius(w, h)
        clipPath.reset()
        clipPath.addRoundRect(rect, radius, radius, Path.Direction.CW)

        fillPaint.shader = LinearGradient(l, t, l, t + h, fillTop, fillBottom, Shader.TileMode.CLAMP)

        val glossH = h * 0.56f
        glossRect.set(l, t, l + w, t + glossH)
        glossPaint.shader = LinearGradient(
            l, t, l, t + glossH,
            Color.argb(glossAlpha, 255, 255, 255), Color.argb(0, 255, 255, 255), Shader.TileMode.CLAMP
        )

        val half = edgePx / 2f
        edgeRect.set(l + half + hairPx * 0.6f, t + half + hairPx * 0.6f, l + w - half - hairPx * 0.6f, t + h - half - hairPx * 0.6f)
        edgePaint.strokeWidth = edgePx
        edgePaint.shader = LinearGradient(
            l, t, l + w, t + h,
            intArrayOf(
                Color.argb(edgeAlpha, 255, 255, 255),
                Color.argb(edgeAlpha / 5, 255, 255, 255),
                Color.argb(edgeAlpha / 8, 255, 255, 255),
                Color.argb(edgeAlpha * 4 / 5, 255, 255, 255)
            ),
            floatArrayOf(0f, 0.38f, 0.64f, 1f), Shader.TileMode.CLAMP
        )

        hairPaint.strokeWidth = hairPx
        hairPaint.color = hairColor
        hairRect.set(l + hairPx / 2f, t + hairPx / 2f, l + w - hairPx / 2f, t + h - hairPx / 2f)
    }

    override fun draw(canvas: Canvas) {
        if (rect.isEmpty) return
        fillPaint.alpha = master
        canvas.drawRoundRect(rect, radius, radius, fillPaint)

        if (glossAlpha > 0) {
            glossPaint.alpha = master
            val save = canvas.save()
            canvas.clipPath(clipPath)
            canvas.drawRect(glossRect, glossPaint)
            canvas.restoreToCount(save)
        }

        edgePaint.alpha = master
        canvas.drawRoundRect(edgeRect, max(0f, radius - edgePx), max(0f, radius - edgePx), edgePaint)

        hairPaint.color = hairColor
        hairPaint.alpha = Color.alpha(hairColor) * master / 255
        canvas.drawRoundRect(hairRect, max(0f, radius - hairPx / 2f), max(0f, radius - hairPx / 2f), hairPaint)
    }

    override fun getOutline(outline: Outline) {
        val b = bounds
        if (b.isEmpty) { outline.setEmpty(); return }
        outline.setRoundRect(b, resolveRadius(b.width().toFloat(), b.height().toFloat()))
        outline.alpha = outlineAlpha
    }

    override fun setAlpha(alpha: Int) { master = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/** Seta/chevron desenhada (voltar e linhas de lista), sem depender de fonte. */
class ChevronView(
    context: Context,
    private val pointLeft: Boolean,
    strokeColor: Int,
    strokeDp: Float = 2.4f
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = strokeColor
        strokeWidth = strokeDp * context.resources.displayMetrics.density
    }
    private val path = Path()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onDraw(canvas: Canvas) {
        val pad = paint.strokeWidth / 2f
        val w = width.toFloat() - pad * 2
        val h = height.toFloat() - pad * 2
        path.reset()
        if (pointLeft) {
            path.moveTo(pad + w, pad)
            path.lineTo(pad, pad + h / 2f)
            path.lineTo(pad + w, pad + h)
        } else {
            path.moveTo(pad, pad)
            path.lineTo(pad + w, pad + h / 2f)
            path.lineTo(pad, pad + h)
        }
        canvas.drawPath(path, paint)
    }
}

/**
 * Fundo "aurora": degradê pastel com manchas de luz que derivam devagar,
 * patinhas e brilhos discretos. Fica parado atrás do conteúdo, que rola por cima.
 * Respeita a opção de "remover animações" do Android (fica estático).
 */
class AuroraBackground(context: Context) : View(context) {
    private class Orb(val fx: Float, val fy: Float, val fr: Float, val color: Int, val ax: Float, val ay: Float, val phase: Float)
    private class Paw(val fx: Float, val fy: Float, val sizeDp: Float, val rot: Float, val phase: Float)
    private class Spark(val fx: Float, val fy: Float, val sizeDp: Float, val color: Int, val phase: Float)

    private val orbs = listOf(
        Orb(0.10f, 0.06f, 0.78f, Color.argb(145, 190, 38, 54), 0.10f, 0.05f, 0.0f),
        Orb(0.98f, 0.24f, 0.68f, Color.argb(138, 35, 125, 77), -0.09f, 0.06f, 1.7f),
        Orb(0.02f, 0.58f, 0.64f, Color.argb(105, 232, 190, 94), 0.09f, -0.05f, 3.1f),
        Orb(0.94f, 0.78f, 0.78f, Color.argb(105, 35, 125, 77), -0.10f, -0.06f, 4.4f),
        Orb(0.46f, 1.04f, 0.60f, Color.argb(100, 190, 38, 54), 0.07f, -0.04f, 5.5f)
    )
    private val paws = listOf(
        Paw(0.84f, 0.115f, 30f, 24f, 0.0f),
        Paw(0.13f, 0.335f, 24f, -22f, 1.3f),
        Paw(0.89f, 0.505f, 32f, 28f, 2.4f),
        Paw(0.09f, 0.705f, 26f, -26f, 3.6f),
        Paw(0.80f, 0.885f, 30f, 20f, 4.7f),
        Paw(0.30f, 0.955f, 22f, -12f, 5.8f)
    )
    private val sparks = listOf(
        Spark(0.26f, 0.075f, 9f, Color.rgb(232, 190, 94), 0.0f),
        Spark(0.70f, 0.205f, 7f, Color.rgb(35, 125, 77), 1.2f),
        Spark(0.91f, 0.385f, 10f, Color.rgb(190, 38, 54), 2.2f),
        Spark(0.17f, 0.505f, 8f, Color.rgb(120, 170, 255), 3.3f),
        Spark(0.62f, 0.655f, 7f, Color.rgb(255, 150, 110), 4.1f),
        Spark(0.88f, 0.805f, 9f, Color.rgb(150, 118, 240), 5.0f),
        Spark(0.36f, 0.905f, 8f, Color.rgb(255, 112, 164), 5.9f)
    )

    private val basePaint = Paint()
    private val orbPaints = orbs.map { Paint(Paint.ANTI_ALIAS_FLAG) }
    private val pawPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(36, 232, 96, 146) }
    private val sparkPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sparkPath = Path()
    private val ovalRect = RectF()
    private var progress = 0f
    private var animator: ValueAnimator? = null
    private val density = resources.displayMetrics.density

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyCurrentPalette()
    }

    /** Recalcula o fundo sempre que o tema muda, sem recriar a janela. */
    fun applyCurrentPalette() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w > 0f && h > 0f) {
            basePaint.shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(
                    GlassUi.pageBase,
                    blend(GlassUi.pageBase, GlassUi.accent, 0.13f),
                    blend(GlassUi.pageBase, GlassUi.accentLight, 0.10f)
                ),
                floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
            )
            val big = max(w, h)
            val colors = intArrayOf(
                alpha(GlassUi.accent, 118),
                alpha(GlassUi.accentLight, 112),
                alpha(GlassUi.lavender, 92),
                alpha(GlassUi.success, 72),
                alpha(GlassUi.accentDeep, 82)
            )
            orbs.forEachIndexed { i, orb ->
                val radius = orb.fr * big * 0.55f
                val color = colors[i % colors.size]
                orbPaints[i].shader = RadialGradient(
                    0f, 0f, radius,
                    intArrayOf(color, color and 0x00FFFFFF),
                    floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
                )
            }
        }
        pawPaint.color = alpha(GlassUi.accent, 28)
        invalidate()
    }

    private fun alpha(color: Int, value: Int): Int =
        Color.argb(value.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun blend(from: Int, to: Int, amount: Float): Int {
        val t = amount.coerceIn(0f, 1f)
        return Color.rgb(
            (Color.red(from) + (Color.red(to) - Color.red(from)) * t).toInt(),
            (Color.green(from) + (Color.green(to) - Color.green(from)) * t).toInt(),
            (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t).toInt()
        )

    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawRect(0f, 0f, w, h, basePaint)
        val ang = (progress * 2.0 * PI).toFloat()
        val big = max(w, h)

        orbs.forEachIndexed { i, o ->
            val x = (o.fx + o.ax * sin(ang + o.phase)) * w
            val y = (o.fy + o.ay * cos(ang + o.phase)) * h
            canvas.save()
            canvas.translate(x, y)
            canvas.drawCircle(0f, 0f, o.fr * big * 0.55f, orbPaints[i])
            canvas.restore()
        }

        paws.forEach { p ->
            val x = p.fx * w
            val y = p.fy * h + sin(ang + p.phase) * 7f * density
            canvas.save()
            canvas.translate(x, y)
            canvas.rotate(p.rot + sin(ang + p.phase) * 4f)
            drawPaw(canvas, p.sizeDp * density)
            canvas.restore()
        }

        // Pontos de luz usam a paleta ativa, em vez das cores fixas da edição de Natal.
        val bulbColors = intArrayOf(GlassUi.accent, GlassUi.accentLight, GlassUi.lavender, GlassUi.success)
        bulbColors.forEachIndexed { i, color ->
            val x = w * (i + 0.5f) / bulbColors.size
            val y = (16f + 24f * (1f - 4f * (x / w - 0.5f) * (x / w - 0.5f))) * density
            val glow = 0.55f + 0.35f * sin(ang * 2.2f + i)
            val bulb = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; alpha = (42 + 52 * glow).toInt().coerceAtMost(110) }
            canvas.drawCircle(x, y, (2.4f + glow) * density, bulb)
        }

        // Partículas suaves e discretas; não interferem na leitura do conteúdo.
        val snowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(58, 255, 255, 255) }
        for (i in 0 until 34) {
            val phase = (progress * (0.42f + (i % 5) * 0.08f) + i * 0.137f) % 1f
            val x = ((i * 73.7f + sin(ang + i) * 12f) % w.coerceAtLeast(1f))
            val y = phase * h
            val radius = (1.0f + (i % 3) * 0.55f) * density
            canvas.drawCircle(x, y, radius, snowPaint)
        }

        sparks.forEachIndexed { index, s ->
            val twinkle = 0.5f + 0.5f * sin(ang * 3f + s.phase)
            val r = s.sizeDp * density * (0.7f + 0.5f * twinkle)
            val color = when (index % 4) {
                0 -> GlassUi.accent
                1 -> GlassUi.accentLight
                2 -> GlassUi.lavender
                else -> GlassUi.success
            }
            sparkPaint.color = (color and 0x00FFFFFF) or ((35 + (65 * twinkle).toInt()) shl 24)
            canvas.save()
            canvas.translate(s.fx * w, s.fy * h)
            sparkPath.reset()
            sparkPath.moveTo(0f, -r)
            sparkPath.quadTo(0f, 0f, r, 0f)
            sparkPath.quadTo(0f, 0f, 0f, r)
            sparkPath.quadTo(0f, 0f, -r, 0f)
            sparkPath.quadTo(0f, 0f, 0f, -r)
            sparkPath.close()
            canvas.drawPath(sparkPath, sparkPaint)
            canvas.restore()
        }
    }

    private fun drawPaw(c: Canvas, u: Float) {
        ovalRect.set(-0.62f * u, 0.02f * u, 0.62f * u, 0.82f * u)
        c.drawOval(ovalRect, pawPaint)
        toe(c, -0.82f * u, -0.22f * u, -24f, u)
        toe(c, -0.30f * u, -0.64f * u, -8f, u)
        toe(c, 0.30f * u, -0.64f * u, 8f, u)
        toe(c, 0.82f * u, -0.22f * u, 24f, u)
    }

    private fun toe(c: Canvas, cx: Float, cy: Float, deg: Float, u: Float) {
        c.save()
        c.rotate(deg, cx, cy)
        ovalRect.set(cx - 0.20f * u, cy - 0.28f * u, cx + 0.20f * u, cy + 0.28f * u)
        c.drawOval(ovalRect, pawPaint)
        c.restore()
    }

    private fun startAnim() {
        if (animator != null || !ValueAnimator.areAnimatorsEnabled()) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 26000L
            interpolator = LinearInterpolator()
            repeatCount = ValueAnimator.INFINITE
            addUpdateListener { progress = it.animatedFraction; invalidate() }
            start()
        }
    }

    private fun stopAnim() {
        animator?.cancel()
        animator = null
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); startAnim() }
    override fun onDetachedFromWindow() { stopAnim(); super.onDetachedFromWindow() }
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) startAnim() else stopAnim()
    }
}
