package com.example.bongocat

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.text.InputType
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.min
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import android.util.Base64
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom

class MainActivity : Activity() {
    // Mantém a sessão apenas em memória durante recriações de configuração
    // (por exemplo, rotação); não grava o token em SharedPreferences.
    private data class RetainedState(val screen: Int, val betaToken: String?, val betaRole: String, val desktopMode: Boolean, val aiHistoryJson: String)

    private var pendingTextureKind = "keyboard"
    private val PICK_ACCESSORY = 402
    private var screen = -2
    private var betaSessionToken: String? = null
    private var betaRole: String = "beta"
    // IA, perfil e comunidade são recursos de usuário nas duas variantes.
    // A autorização administrativa continua sendo validada separadamente por betaRole.
    private val hasCommunityFeatures: Boolean get() = true
    private var creatorCatalog = org.json.JSONArray()
    private var loginBusy = false
    private var aiBusy = false
    private val aiHistory = mutableListOf<JSONObject>()
    private var aiProfile = JSONObject()
    @Volatile private var validatingSession = false
    private var loginStatus: TextView? = null
    private var keyboardHudView: BombiKeyboardHudView? = null
    private var animating = false
    private var skipResumeRefresh = false
    private val prefs by lazy { getSharedPreferences("bongo_custom", MODE_PRIVATE) }
    private val heartbeatHandler = Handler(Looper.getMainLooper())
    @Volatile private var heartbeatInFlight = false
    private val heartbeatRunnable = object : Runnable {
        override fun run() {
            if (betaSessionToken.isNullOrBlank()) return
            sendDeviceHeartbeat()
            heartbeatHandler.postDelayed(this, 5 * 60 * 1000L)
        }
    }

    // O mesmo contrato de identificação de instalação é usado na versão Beta.
    /** Identificador aleatório por instalação; não usa IMEI, serial ou localização. */
    private fun deviceInstallationId(): String {
        val existing = prefs.getString("device_installation_id", null)
        if (!existing.isNullOrBlank()) return existing
        val created = java.util.UUID.randomUUID().toString()
        prefs.edit().putString("device_installation_id", created).commit()
        return created
    }

    /** Converte códigos comuns de modelo em nomes comerciais; mantém o código técnico separado no registro. */
    /** Obtém um identificador técnico não vazio usando propriedades públicas do Android. */
    private fun deviceModelForRegistration(): String {
        val candidates = listOf(Build.MODEL, Build.PRODUCT, Build.DEVICE)
            .map { it.orEmpty().trim() }
            .filter { it.isNotBlank() && !it.equals("unknown", true) && !it.equals("desconhecido", true) }
        return candidates.firstOrNull() ?: "Android-API-${Build.VERSION.SDK_INT}"
    }

    /** Converte códigos conhecidos em nomes comerciais e mantém um fallback útil para outros aparelhos. */
    private fun readableDeviceName(): String {
        val model = deviceModelForRegistration()
        val normalized = model.uppercase()
        val brand = (Build.BRAND.orEmpty().ifBlank { Build.MANUFACTURER.orEmpty() }).trim()
        val brandName = brand.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        val knownModels = mapOf(
            "2405CPCFBG" to "POCO Pad",
            "SM-A105M" to "Samsung Galaxy A10",
            "SM-A105F" to "Samsung Galaxy A10",
            "SM-A105G" to "Samsung Galaxy A10",
            "SM-A105FN" to "Samsung Galaxy A10",
            "SM-A125M" to "Samsung Galaxy A12",
            "SM-A127M" to "Samsung Galaxy A12",
            "SM-A145M" to "Samsung Galaxy A14",
            "SM-A155M" to "Samsung Galaxy A15",
            "SM-A165M" to "Samsung Galaxy A16",
            "SM-A205M" to "Samsung Galaxy A20",
            "SM-A305G" to "Samsung Galaxy A30",
            "SM-A505G" to "Samsung Galaxy A50",
            "SM-G973F" to "Samsung Galaxy S10",
            "SM-G991B" to "Samsung Galaxy S21",
            "SM-G996B" to "Samsung Galaxy S21+",
            "SM-G998B" to "Samsung Galaxy S21 Ultra"
        )
        knownModels[normalized]?.let { return it }
        return if (brandName.isNotBlank() && !model.startsWith(brandName, true)) {
            "$brandName $model"
        } else {
            model
        }
    }

    private lateinit var rootFrame: FrameLayout
    private var auroraBackground: AuroraBackground? = null
    private var launchSplash: BombiLoadingSplash? = null
    private var scroll: ScrollView? = null
    private var pageContainer: View? = null
    private var desktopMode = false
    private lateinit var bombiMusic: BombiMusic
    private var musicStatusLabel: TextView? = null
    private var profileTypeface: android.graphics.Typeface? = null
    private var content: LinearLayout? = null
    private var insetTop = 0
    private var insetBottom = 0

    companion object {
        const val ACTION_TEXTURE_CHANGED = "com.example.bongocat.TEXTURE_CHANGED"
        const val EXTRA_TEXTURE_KIND = "texture_kind"
        const val EXTRA_TEXTURE_URI = "texture_uri"
        const val EXTRA_TEXTURE_REMOVE = "texture_remove"
        const val EXTRA_PICK_TEXTURE_KIND = "pick_texture_kind"
        const val ACTION_SKIN_CHANGED = "com.example.bongocat.SKIN_CHANGED"
        const val EXTRA_SKIN_ID = "skin_id"
        private const val PICK_TEXTURE = 401
        private const val PICK_AVATAR = 403
        private const val REQUEST_TUTORIAL_NOTIFICATIONS = 101
        @Volatile private var crashHandlerInstalled = false
        private const val BETA_API_URL = "https://bezpwrwxbfooujnzpnhc.supabase.co/functions/v1/bombi-beta-auth"
        private const val BETA_PUBLISHABLE_KEY = "sb_publishable_zVhTNGtlk6n--7hRXQsSDg_Jha2_5rv"
        private const val STATE_SCREEN = "bombi_screen"
        private const val TERMS_VERSION = "1.1"
        private const val PRIVACY_VERSION = "1.1"
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }

    private enum class Look { PRIMARY, GLASS, SUCCESS }
    private enum class Status { NONE, DONE, PENDING, OPTIONAL }

    // ───────────────────────── Utilidades de layout ─────────────────────────

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun lp(w: Int, h: Int, top: Int = 0, bottom: Int = 0, start: Int = 0, end: Int = 0) =
        LinearLayout.LayoutParams(w, h).apply {
            topMargin = dp(top); bottomMargin = dp(bottom); leftMargin = dp(start); rightMargin = dp(end)
        }

    private fun txt(
        value: String, size: Float, color: Int = GlassUi.ink,
        weight: Int = 400, spacing: Float = 0f, extra: Int = 3
    ): TextView = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        typeface = profileTypeface ?: GlassUi.font(weight)
        letterSpacing = spacing
        setLineSpacing(dp(extra).toFloat(), 1f)
    }

    /** Pastilha pequena em caixa-alta (etiqueta de seção / etapa). */
    private fun chip(value: String, color: Int): TextView = TextView(this).apply {
        text = BombiIconDrawable.cleanLabel(value)
        textSize = 11.5f
        typeface = GlassUi.font(700)
        setTextColor(color)
        letterSpacing = 0.05f
        gravity = Gravity.CENTER
        setPadding(dp(12), dp(6), dp(12), dp(6))
        background = GlassUi.tinted(context, color)
    }

    private fun card(padding: Int = 20, radius: Float = 28f): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(padding), dp(padding), dp(padding), dp(padding))
        background = GlassUi.glass(context, radius)
        GlassUi.elevate(this, 8f)
    }

    private fun divider(startDp: Int = 0): View = View(this).apply {
        setBackgroundColor(Color.argb(30, 140, 96, 140))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }.also { it.layoutParams = lp(MATCH, 1, start = startDp) }

    private fun btn(title: String, look: Look = Look.GLASS, onClick: () -> Unit): TextView {
        val primary = look == Look.PRIMARY
        return TextView(this).apply {
            val cleanTitle = BombiIconDrawable.cleanLabel(title)
            text = cleanTitle
            if (cleanTitle != title.trim() || title.contains("Discord", ignoreCase = true)) {
                val glyph = BombiIconDrawable(
                    resources.displayMetrics.density,
                    BombiIconDrawable.kindForSymbol(title),
                    if (primary) Color.WHITE else GlassUi.accent
                )
                glyph.setBounds(0, 0, dp(18), dp(18))
                setCompoundDrawablesRelative(glyph, null, null, null)
                compoundDrawablePadding = dp(9)
            }
            gravity = Gravity.CENTER
            textSize = if (primary) 17f else 15f
            typeface = GlassUi.font(if (primary) 700 else 600)
            minHeight = dp(if (primary) 56 else 50)
            setPadding(dp(18), dp(12), dp(18), dp(12))
            when (look) {
                Look.PRIMARY -> {
                    setTextColor(Color.WHITE)
                    setShadowLayer(dp(1).toFloat(), 0f, dp(1).toFloat(), Color.argb(80, 120, 0, 50))
                    background = GlassUi.accent(this@MainActivity, -1f)
                    GlassUi.elevate(this, 10f, GlassUi.accent)
                }
                Look.GLASS -> {
                    setTextColor(GlassUi.ink)
                    background = GlassUi.glass(context, -1f, strong = true)
                    GlassUi.elevate(this, 4f)
                }
                Look.SUCCESS -> {
                    setTextColor(GlassUi.success)
                    background = GlassUi.tinted(context, GlassUi.success, strong = true)
                }
            }
            GlassUi.asButton(this)
            GlassUi.pressable(this, onClick = onClick)
        }
    }

    private fun heading(title: String, subtitle: String, titleSize: Float = 32f): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(txt(BombiIconDrawable.cleanLabel(title), titleSize, GlassUi.ink, 800, -0.025f, 2))
            addView(txt(BombiIconDrawable.cleanLabel(subtitle), 15.5f, GlassUi.muted, 400, 0f, 4), lp(MATCH, WRAP, top = 10))
        }

    private fun sectionTitle(root: LinearLayout, text: String) {
        root.addView(txt(BombiIconDrawable.cleanLabel(text).uppercase(), 11.5f, GlassUi.accent, 700, 0.08f),
            lp(MATCH, WRAP, top = 26, bottom = 10, start = 6))
    }

    // ───────────────────────── Vitrine das ilustrações ─────────────────────────

    /** Azulejo arredondado: as ilustrações do gato têm fundo branco ou são opacas, então ficam "emolduradas". */
    private fun tile(resId: Int, description: String): View {
        val square = resId == R.drawable.bombi_character
        val frame = FrameLayout(this).apply {
            background = GlassUi.glass(context, 22f, strong = true)
            GlassUi.roundClip(this, 22f)
            contentDescription = description
        }
        val img = ImageView(this).apply {
            setImageResource(resId)
            scaleType = if (square) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
            if (!square) setPadding(dp(8), dp(6), dp(8), dp(6))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        frame.addView(img, FrameLayout.LayoutParams(MATCH, MATCH))
        return frame
    }

    private fun stage(imageIds: List<Int>, description: String, heightDp: Int, caption: String? = null): FrameLayout {
        val card = FrameLayout(this).apply {
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = GlassUi.glass(context, 32f)
            GlassUi.elevate(this, 10f)
            clipToPadding = false
            clipToOutline = true
        }
        card.addView(GlassUi.glow(this, Color.argb(112, Color.red(GlassUi.accentLight), Color.green(GlassUi.accentLight), Color.blue(GlassUi.accentLight)), 300f),
            FrameLayout.LayoutParams(dp(300), dp(300), Gravity.CENTER))
        card.addView(GlassUi.glow(this, Color.argb(92, Color.red(GlassUi.accent), Color.green(GlassUi.accent), Color.blue(GlassUi.accent)), 210f),
            FrameLayout.LayoutParams(dp(210), dp(210), Gravity.TOP or Gravity.END).apply {
                topMargin = -dp(48); rightMargin = -dp(52)
            })
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        imageIds.forEachIndexed { i, id ->
            val t = tile(id, description)
            val square = id == R.drawable.bombi_character
            row.addView(t, LinearLayout.LayoutParams(if (square) dp(heightDp) else 0, dp(heightDp), if (square) 0f else 1f).apply {
                if (i > 0) leftMargin = dp(10)
            })
            GlassUi.floatLoop(t, 4f, 2600L + i * 420L, i * 500L)
        }
        column.addView(row, lp(MATCH, WRAP))
        if (caption != null) {
            column.addView(txt(BombiIconDrawable.cleanLabel(caption), 19f, GlassUi.ink, 700).apply { gravity = Gravity.CENTER },
                lp(MATCH, WRAP, top = 12))
        }
        card.addView(column, FrameLayout.LayoutParams(MATCH, WRAP))
        return card
    }

    private fun iconTile(symbol: String, sizeDp: Int = 42, color: Int = GlassUi.accent): View =
        FrameLayout(this).apply {
            val selected = color == Color.WHITE
            background = GlassUi.tinted(context, if (selected) GlassUi.accent else color, strong = selected)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            minimumWidth = dp(sizeDp)
            minimumHeight = dp(sizeDp)
            val glyph = ImageView(context).apply {
                setImageDrawable(
                    BombiIconDrawable(
                        resources.displayMetrics.density,
                        BombiIconDrawable.kindForSymbol(symbol),
                        if (selected) Color.WHITE else GlassUi.accentDeep
                    )
                )
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            addView(glyph, FrameLayout.LayoutParams(dp((sizeDp * 0.52f).toInt()), dp((sizeDp * 0.52f).toInt()), Gravity.CENTER))
        }

    // ───────────────────────── Página ─────────────────────────

    private fun buildPage(): ScrollView {
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content = c
        when (screen) {
            -2 -> buildLegalGate(c)
            -1 -> buildBetaLogin(c)
            0 -> buildWelcome(c)
            in 1..5 -> buildTutorial(c)
            6 -> if (desktopMode) buildDesktopHome(c) else buildHome(c)
            12 -> buildPersonalizationTutorial(c, fromOnboarding = false)
            16 -> buildTutorial(c)
            7 -> if (hasCommunityFeatures) buildAiAssistant(c) else buildHome(c)
            8 -> if (hasCommunityFeatures) buildProfile(c) else buildHome(c)
            9 -> if (hasCommunityFeatures) buildDailyAllowance(c) else buildHome(c)
            10 -> buildCreatorPanel(c)
            11 -> buildDesktopSettingsPage(c)
            12 -> buildDesktopCustomizationPage(c)
            13 -> buildStorePage(c)
            14 -> buildAchievementsPage(c)
            15 -> buildOutfitTutorial(c)
            else -> buildHome(c)
        }
        if (screen >= 6 && screen != 16) c.addView(buildAppTopBar(), 0, lp(MATCH, WRAP, bottom = 14))
        val contentWidth = if (desktopMode && screen >= 6 && screen != 16) MATCH else min(resources.displayMetrics.widthPixels, dp(560))
        return ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(c, FrameLayout.LayoutParams(contentWidth, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL })
        }
    }

    private fun buildAppTopBar(): View = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(8), dp(12), dp(8))
        background = GlassUi.glass(context, 20f, strong = true)
        val brand = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(ImageView(this@MainActivity).apply {
                setImageDrawable(BombiIconDrawable(resources.displayMetrics.density, "logo", GlassUi.accent))
                contentDescription = "Bombi Cat"
            }, LinearLayout.LayoutParams(dp(28), dp(28)))
            addView(txt("BOMBI CAT", 15f, GlassUi.ink, 800, 0.08f), lp(WRAP, WRAP, start = 8))
        }
        addView(brand, LinearLayout.LayoutParams(0, WRAP, 1f))
        if (!desktopMode) {
            addView(btn("🛍", Look.GLASS) { go(13) }, lp(WRAP, WRAP, end = 4))
            addView(btn("🏆", Look.GLASS) { go(14) }, lp(WRAP, WRAP, end = 4))
            if (hasCommunityFeatures) {
                addView(btn("🤖 IA", Look.GLASS) { openCommunityPage(7) }, lp(WRAP, WRAP, end = 4))
                addView(btn("👤 Perfil", Look.GLASS) { openCommunityPage(8) }, lp(WRAP, WRAP, end = 4))
            }
        }
        addView(btn(if (desktopMode) "▣ Mobile" else "▣ Desktop", Look.PRIMARY) { toggleInterfaceMode() }, lp(WRAP, WRAP))
    }

    private fun toggleInterfaceMode() {
        desktopMode = !desktopMode
        prefs.edit().putBoolean("desktop_mode", desktopMode).apply()
        requestedOrientation = if (desktopMode) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        Toast.makeText(this, if (desktopMode) "Modo Desktop ativado" else "Modo Mobile ativado", Toast.LENGTH_SHORT).show()
    }

    private fun buildDesktopIconRail(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        setPadding(dp(8), dp(12), dp(8), dp(12))
        background = GlassUi.glass(context, 22f, strong = true)

        addView(ImageView(context).apply {
            setImageDrawable(BombiIconDrawable(resources.displayMetrics.density, "logo", GlassUi.accent))
            contentDescription = "Bombi Cat"
        }, LinearLayout.LayoutParams(dp(42), dp(42)).apply { bottomMargin = dp(22) })

        fun rail(symbol: String, target: Int, description: String, loadProfile: Boolean = false) {
            val tile = iconTile(symbol, 44)
            tile.contentDescription = description
            GlassUi.pressable(tile, scale = 0.94f, onClick = {
                if (loadProfile) openCommunityPage(target) else go(target)
            })
            addView(tile, LinearLayout.LayoutParams(dp(44), dp(44)).apply { bottomMargin = dp(10) })
        }
        rail("⌂", 6, "Início")
        rail("⌨", 0, "Configurar")
        rail("🤖", 7, "Bombi IA", true)
        rail("👤", 8, "Perfil", true)
        rail("🛍", 13, "Loja")
        rail("🏆", 14, "Conquistas")
        rail("🎀", 15, "Tutorial de roupas")
        View(context).also { addView(it, LinearLayout.LayoutParams(1, 0, 1f)) }
        rail("⚙", 11, "Configurações")
    }

    private fun buildDesktopRail(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(10), dp(16), dp(10), dp(16))
        background = GlassUi.glass(context, 22f, strong = true)
        addView(txt("BOMBI CAT", 16f, GlassUi.ink, 800), lp(MATCH, WRAP, bottom = 5))
        addView(txt("DESKTOP WORKSPACE", 10f, GlassUi.accent, 700, 0.12f), lp(MATCH, WRAP, bottom = 18))
        addView(divider(), lp(MATCH, 1, bottom = 14))
        fun item(label: String, symbol: String, target: Int, loadProfile: Boolean = false) {
            val selected = screen == target
            val row = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(9), dp(9), dp(9), dp(9))
                background = if (selected) GlassUi.tinted(context, GlassUi.accent, strong = true) else GlassUi.glass(context, 14f)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (loadProfile) openCommunityPage(target) else go(target)
                }
            }
            row.addView(ImageView(this@MainActivity).apply {
                setImageDrawable(BombiIconDrawable(
                    resources.displayMetrics.density,
                    symbol,
                    if (selected) Color.WHITE else GlassUi.accent
                ))
                background = GlassUi.glass(context, 12f, strong = selected)
                contentDescription = label
                setPadding(dp(8), dp(8), dp(8), dp(8))
            }, LinearLayout.LayoutParams(dp(38), dp(38)).apply { rightMargin = dp(9) })
            row.addView(txt(label, 12.5f, if (selected) GlassUi.accent else GlassUi.ink, if (selected) 800 else 600),
                LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(row, lp(MATCH, WRAP, bottom = 8))
        }
        item("Início", "home", 6)
        item("Loja de temas", "store", 13)
        item("Conquistas", "trophy", 14)
        if (hasCommunityFeatures) {
            item("Bombi IA", "sparkle", 7, true)
            item("Perfil e comunidade", "user", 8, true)
            item("Saldo diário", "bell", 9, true)
        }
        item("Configurações", "settings", 11)
        item("Personalização", "palette", 12)
        item("Tutorial da roupa", "ribbon", 15)
        if (betaRole == "creator_admin") item("Creator Studio", "crown", 10)
        addView(View(this@MainActivity), LinearLayout.LayoutParams(1, 0, 1f))
        addView(btn("↩  Voltar ao Mobile", Look.GLASS) { toggleInterfaceMode() }, lp(MATCH, WRAP, top = 12))
    }

    private fun buildDesktopContextPanel(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(16), dp(12), dp(16))
        background = GlassUi.glass(context, 22f, strong = true)
        addView(txt("WORKSPACE", 10.5f, GlassUi.accent, 800, 0.12f))
        addView(txt("Painel contextual", 17f, GlassUi.ink, 800), lp(MATCH, WRAP, top = 7))
        addView(txt("Atalhos relacionados à tela aberta. O perfil fica somente na navegação principal.", 11.5f, GlassUi.muted, 500, 0f, 3), lp(MATCH, WRAP, top = 5))
        addView(divider(), lp(MATCH, 1, top = 14, bottom = 14))
        addView(txt("AÇÕES RÁPIDAS", 10.5f, GlassUi.accent, 700, 0.1f))
        when (screen) {
            13 -> {
                addView(btn("Aplicar Aurora", Look.GLASS) { prefs.edit().putString("bombi_ui_theme", "aurora").apply(); applyBombiTheme(); refresh() }, lp(MATCH, WRAP, top = 8))
                addView(btn("Aplicar Oceano", Look.GLASS) { prefs.edit().putString("bombi_ui_theme", "ocean").apply(); applyBombiTheme(); refresh() }, lp(MATCH, WRAP, top = 8))
                addView(btn("Abrir todos os temas", Look.PRIMARY) { go(13) }, lp(MATCH, WRAP, top = 8))
            }
            14 -> addView(btn("⌂ Voltar ao início", Look.GLASS) { go(6) }, lp(MATCH, WRAP, top = 8))
            11, 12 -> addView(btn("🏆 Ver conquistas", Look.GLASS) { go(14) }, lp(MATCH, WRAP, top = 8))
            else -> addView(btn("🛍 Abrir loja", Look.GLASS) { go(13) }, lp(MATCH, WRAP, top = 8))
        }
        if (screen != 6) addView(btn("Início do Desktop", Look.GLASS) { go(6) }, lp(MATCH, WRAP, top = 8))
        if (screen != 12) addView(btn("Personalização", Look.GLASS) { go(12) }, lp(MATCH, WRAP, top = 8))
        if (screen != 11) addView(btn("Configurações", Look.GLASS) { go(11) }, lp(MATCH, WRAP, top = 8))
        addView(View(this@MainActivity), LinearLayout.LayoutParams(1, 0, 1f))
        addView(txt("Bombi Cat Mobile • Desktop", 11f, GlassUi.muted, 600))
    }

    private fun applyInsets() {
        content?.setPadding(dp(20), dp(18) + insetTop, dp(20), dp(36) + insetBottom)
    }

    private fun render(animate: Boolean = false, forward: Boolean = true) {
        animating = animate
        KeyCaptureService.additionalKeyStateListener = null
        keyboardHudView = null
        applyBombiTheme()
        pageContainer?.let { rootFrame.removeView(it) }
        val sv = buildPage()
        scroll = sv
        val container: View = if (desktopMode && screen >= 6 && screen != 16) {
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(10), dp(10), dp(10), dp(10))
                addView(buildDesktopRail(), LinearLayout.LayoutParams(dp(184), MATCH).apply { rightMargin = dp(12) })
                addView(sv, LinearLayout.LayoutParams(0, MATCH, 1f).apply { rightMargin = dp(12) })
                addView(buildDesktopContextPanel(), LinearLayout.LayoutParams(dp(204), MATCH))
            }
        } else sv
        pageContainer = container
        rootFrame.addView(container, FrameLayout.LayoutParams(MATCH, MATCH))
        launchSplash?.let { splash ->
            launchSplash = null
            splash.animate().alpha(0f).setDuration(280L).withEndAction {
                (splash.parent as? ViewGroup)?.removeView(splash)
            }.start()
        }

        applyInsets()
        if (screen >= 0) bombiMusic.playForScreen(screen)
        if (animate) {
            val c = content ?: return
            val views = (0 until c.childCount).map { c.getChildAt(it) }
            val inTutorial = screen in 1..5 || screen == 16
            GlassUi.reveal(this, views, if (inTutorial) (if (forward) 34f else -34f) else 0f, if (inTutorial) 8f else 26f)
        }
    }

    /** Atualiza os estados (permissões) sem animar nem perder a posição da rolagem. */
    private fun refresh() {
        val y = scroll?.scrollY ?: 0
        render(false)
        scroll?.let { sv ->
            sv.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    sv.viewTreeObserver.removeOnPreDrawListener(this)
                    sv.scrollTo(0, y)
                    return true
                }
            })
        }
    }

    private fun go(to: Int) {
        if (!hasCommunityFeatures && to in 7..9) {
            Toast.makeText(this, "Este recurso está disponível somente na edição Creator.", Toast.LENGTH_SHORT).show()
            return
        }
        val forward = to >= screen
        screen = to
        // Todas as telas exibem seu conteúdo local imediatamente; chamadas de rede
        // continuam assíncronas e não seguram a navegação com um splash temporizado.
        render(animate = true, forward = forward)
    }

    @Suppress("DEPRECATION")
    private fun setupWindow() {
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) window.setNavigationBarContrastEnforced(false)
        if (Build.VERSION.SDK_INT >= 28) {
            val attrs = window.attributes
            attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = attrs
        }
        var flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        if (Build.VERSION.SDK_INT >= 26) flags = flags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        window.decorView.systemUiVisibility = flags

        val aurora = AuroraBackground(this)
        auroraBackground = aurora
        rootFrame = FrameLayout(this).apply {
            setBackgroundColor(GlassUi.pageBase)
            addView(aurora, FrameLayout.LayoutParams(MATCH, MATCH))
            setOnApplyWindowInsetsListener { _, insets ->
                insetTop = insets.systemWindowInsetTop
                insetBottom = insets.systemWindowInsetBottom
                applyInsets()
                insets
            }
        }
        setContentView(rootFrame)
        // Carrega a paleta persistida antes de construir o splash para evitar
        // que a primeira tela mostre as cores padrão por alguns instantes.
        applyBombiTheme()
        val splash = BombiLoadingSplash(this, "sua experiência")
        launchSplash = splash
        rootFrame.addView(splash, FrameLayout.LayoutParams(MATCH, MATCH))
    }


    // ───────────────────────── Acesso Beta Antecipada ─────────────────────────

    private fun betaRequest(payload: JSONObject): JSONObject {
        val connection = (URL(BETA_API_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 12000
            readTimeout = 12000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("apikey", BETA_PUBLISHABLE_KEY)
        }
        try {
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            return JSONObject(response.ifBlank { "{}" }).put("_http_status", connection.responseCode)
        } finally {
            connection.disconnect()
        }
    }


    private fun startGoogleOAuth() {
        try {
            val random = ByteArray(32).also { SecureRandom().nextBytes(it) }
            val verifier = Base64.encodeToString(random, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            val challenge = Base64.encodeToString(
                MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)),
                Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
            )
            // Supabase Auth owns OAuth state validation; the app binds this transaction with PKCE.
            prefs.edit().putString("bombi_google_pkce_verifier", verifier).apply()
            val authUri = Uri.parse("https://bezpwrwxbfooujnzpnhc.supabase.co/auth/v1/authorize")
                .buildUpon()
                .appendQueryParameter("apikey", BETA_PUBLISHABLE_KEY)
                .appendQueryParameter("provider", "google")
                .appendQueryParameter("scopes", "openid email profile")
                .appendQueryParameter("redirect_to", "bombi://auth/callback")
                .appendQueryParameter("code_challenge", challenge)
                .appendQueryParameter("code_challenge_method", "S256").build()
            startActivity(Intent(Intent.ACTION_VIEW, authUri))
        } catch (_: Exception) {
            prefs.edit().remove("bombi_google_pkce_verifier").apply()
            Toast.makeText(this, "Não foi possível iniciar o Google Login.", Toast.LENGTH_LONG).show()
        }
    }

    private fun handleGoogleOAuthCallback(intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme != "bombi" || uri.host != "auth" || uri.path != "/callback") return
        val error = uri.getQueryParameter("error_description") ?: uri.getQueryParameter("error")
        val code = uri.getQueryParameter("code")
        val verifier = prefs.getString("bombi_google_pkce_verifier", null)
        prefs.edit().remove("bombi_google_pkce_verifier").apply()
        // Supabase validates OAuth state on its server. Its state value is not the app's state.
        if (!error.isNullOrBlank() || code.isNullOrBlank() || verifier.isNullOrBlank()) {
            Toast.makeText(this, error ?: "O Google não retornou um código válido.", Toast.LENGTH_LONG).show()
            return
        }
        if (loginBusy) return
        loginBusy = true
        screen = -1
        render()
        Thread {
            val result = try {
                val exchange = (URL("https://bezpwrwxbfooujnzpnhc.supabase.co/auth/v1/token?grant_type=pkce").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; connectTimeout = 15000; readTimeout = 20000; doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("apikey", BETA_PUBLISHABLE_KEY)
                }
                exchange.outputStream.use {
                    it.write(JSONObject().put("auth_code", code).put("code_verifier", verifier).toString().toByteArray(Charsets.UTF_8))
                }
                val exchangeStatus = exchange.responseCode
                val stream = if (exchangeStatus in 200..299) exchange.inputStream else exchange.errorStream
                val exchangeText = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                exchange.disconnect()
                val session = JSONObject(exchangeText.ifBlank { "{}" })
                if (exchangeStatus !in 200..299) throw IllegalStateException(
                    session.optString("msg", session.optString("error_description", "O Google recusou a autorização."))
                )
                val accessToken = session.optString("provider_token", "")
                if (accessToken.isBlank()) throw IllegalStateException("O Google não retornou o token de acesso.")
                betaRequest(JSONObject().put("action", "google_login")
                    .put("google_access_token", accessToken)
                    .put("existing_session_token", betaSessionToken.orEmpty())
                    .put("device_model", deviceModelForRegistration())
                    .put("device_name", readableDeviceName())
                    .put("android_version", Build.VERSION.RELEASE.orEmpty().ifBlank { "Android API ${Build.VERSION.SDK_INT}" })
                    .put("device_installation_id", deviceInstallationId()))
            } catch (e: Exception) {
                JSONObject().put("error", e.message ?: "Falha no Google Login.").put("_http_status", 500)
            }
            runOnUiThread {
                loginBusy = false
                val status = result.optInt("_http_status", 500)
                val token = result.optString("token", "")
                if (status in 200..299 && token.matches(Regex("[a-f0-9]{64}"))) {
                    betaSessionToken = token
                    prefs.edit().putString("bombi_auth_provider", "google").apply()
                    saveBetaSessionToken(token)
                    betaRole = result.optString("role", "beta")
                    startDeviceHeartbeat()
                    loginStatus = null
                    screen = if (prefs.getBoolean("intro_done", false)) 6 else 0
                    render(animate = true)
                } else {
                    screen = -1
                    render()
                    loginStatus?.text = result.optString("error", "Não foi possível entrar com Google.")
                    loginStatus?.setTextColor(GlassUi.warning)
                }
            }
        }.start()
    }

    private fun hasCurrentLegalConsent(): Boolean =
        prefs.getBoolean("legal_accepted", false) &&
            prefs.getString("legal_terms_version", null) == TERMS_VERSION &&
            prefs.getString("legal_privacy_version", null) == PRIVACY_VERSION

    private fun showLegalDocument(title: String, body: String) {
        val message = TextView(this).apply {
            text = body
            textSize = 14f
            setTextColor(GlassUi.ink)
            typeface = GlassUi.font(400)
            setPadding(dp(18), dp(14), dp(18), dp(14))
            setLineSpacing(dp(5).toFloat(), 1f)
        }
        val scroller = ScrollView(this).apply { addView(message) }
        android.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setView(scroller)
            .setPositiveButton("Fechar", null)
            .show()
    }

    private fun buildLegalGate(root: LinearLayout) {
        root.gravity = Gravity.CENTER_HORIZONTAL
        root.addView(chip("BOMBI • ANTES DE CONTINUAR", GlassUi.accent))
        root.addView(heading("Privacidade e transparência",
            "Leia os documentos antes de entrar na Beta. O login só será liberado depois do aceite.", 30f),
            lp(MATCH, WRAP, top = 18))
        root.addView(stage(listOf(R.drawable.bombi_scene), "Bombi independente", 164, "BOMBI CAT MOBILE"),
            lp(MATCH, WRAP, top = 18, bottom = 16))
        val documents = card(padding = 18)
        documents.addView(txt("DOCUMENTOS", 11.5f, GlassUi.accent, 700, 0.08f))
        documents.addView(listRow("📄", "Política de Privacidade", "Dados utilizados, armazenamento e permissões") {
            showLegalDocument("Política de Privacidade • v$PRIVACY_VERSION", PRIVACY_NOTICE)
        })
        documents.addView(divider(54))
        documents.addView(listRow("⚖️", "Termos de Uso", "Regras da beta, permissões, conteúdo e créditos") {
            showLegalDocument("Termos de Uso • v$TERMS_VERSION", TERMS_NOTICE)
        })
        root.addView(documents, lp(MATCH, WRAP, top = 8))
        val panel = card(padding = 18)
        panel.addView(txt("SEU ACEITE", 11.5f, GlassUi.accent, 700, 0.08f))
        val check = CheckBox(this).apply {
            text = "Li e aceito os Termos de Uso e a Política de Privacidade do Bombi Cat Mobile."
            textSize = 14f
            setTextColor(GlassUi.ink)
            typeface = GlassUi.font(500)
            setPadding(dp(4), dp(12), dp(4), dp(12))
            buttonTintList = android.content.res.ColorStateList.valueOf(GlassUi.accent)
        }
        panel.addView(check, lp(MATCH, WRAP, top = 8))
        val accept = btn("Aceitar e continuar →", Look.PRIMARY) {
            if (!check.isChecked) {
                Toast.makeText(this, "Marque a caixa para continuar.", Toast.LENGTH_SHORT).show()
            } else {
                val appVersion = try {
                    packageManager.getPackageInfo(packageName, 0).versionName ?: "desconhecida"
                } catch (_: Exception) { "desconhecida" }
                val timestamp = System.currentTimeMillis()
                val record = JSONObject()
                    .put("accepted", true)
                    .put("accepted_at_epoch_ms", timestamp)
                    .put("terms_version", TERMS_VERSION)
                    .put("privacy_version", PRIVACY_VERSION)
                    .put("app_version", appVersion)
                    .put("android_sdk", Build.VERSION.SDK_INT)
                val saved = prefs.edit()
                    .putBoolean("legal_accepted", true)
                    .putString("legal_terms_version", TERMS_VERSION)
                    .putString("legal_privacy_version", PRIVACY_VERSION)
                    .putLong("legal_accepted_at", timestamp)
                    .putString("legal_acceptance_record", record.toString())
                    .commit()
                if (saved) go(-1) else Toast.makeText(this, "Não foi possível salvar seu aceite. Tente novamente.", Toast.LENGTH_LONG).show()
            }
        }
        accept.alpha = 0.45f
        check.setOnCheckedChangeListener { _, checked -> accept.alpha = if (checked) 1f else 0.45f }
        panel.addView(accept, lp(MATCH, WRAP, top = 10))
        panel.addView(txt("O registro do aceite fica salvo localmente neste aparelho. Não é enviado ao servidor nesta versão e pode ser apagado ao limpar os dados do app.",
            11.5f, GlassUi.muted, 400, 0f, 3), lp(MATCH, WRAP, top = 10))
        root.addView(panel, lp(MATCH, WRAP, top = 16))
    }

    private val PRIVACY_NOTICE = """POLÍTICA DE PRIVACIDADE — BOMBI CAT MOBILE (BETA)
Versão 1.0 — 20/12/2026

1. DADOS TRATADOS
Login: a autenticação é feita pela página oficial do Google via OAuth, solicitando somente identidade básica e e-mail. O token temporário do provedor é validado no backend; o token de sessão Bombi é armazenado criptografado no Android Keystore.
Preferências: configurações, posição/tamanho da janela e URIs das imagens escolhidas são guardadas no armazenamento privado do Android.
Teclado: se ativado, o serviço de acessibilidade recebe eventos de teclas para animar o personagem e atalhos. O código atual não envia o texto digitado ou eventos de teclado ao servidor; as teclas continuam chegando ao app em primeiro plano.
Mouse: o monitoramento global é opcional e usa Shizuku para identificar e observar dispositivos de entrada. Movimentos e cliques são usados localmente para a animação.
Diagnóstico: um trecho de falha fatal pode ser salvo localmente. O código atual não envia esse diagnóstico automaticamente ao servidor.
Aceite: data/hora, versões dos documentos, versão do app e versão do Android são guardadas localmente. Não são enviadas ao servidor nesta versão.

2. FINALIDADES E COMPARTILHAMENTO
Os dados são usados para autenticar a beta, manter preferências, exibir imagens, animar o mascote e diagnosticar falhas localmente. As solicitações de login passam pela infraestrutura Supabase. Não foi identificado no código atual SDK de publicidade ou analytics que envie eventos de uso.

3. RETENÇÃO E CONTROLE
Os dados locais permanecem até serem alterados, apagados ou removidos ao limpar os dados/desinstalar o app. Você pode revogar permissões de acessibilidade, sobreposição e Shizuku nas Configurações do Android. A retenção de contas e sessões no servidor depende da configuração do backend.

4. SEGURANÇA E DIREITOS
O login usa HTTPS e OAuth do Google, mas nenhum sistema é totalmente livre de riscos. Não compartilhe códigos de autorização nem tokens de sessão. Para solicitar informações, correção ou exclusão de dados da conta beta, ou esclarecer dúvidas sobre esta política, escreva para suporte.bombicat@gmail.com. Se a legislação exigir autorização de responsável para uso ou tratamento de dados, obtenha-a antes de continuar.

5. ATUALIZAÇÕES
Mudanças nesta política podem exigir novo aceite antes do login."""

    private val TERMS_NOTICE = """TERMOS DE USO — BOMBI CAT MOBILE (BETA)
Versão 1.0 — 20/12/2026

1. PROJETO INDEPENDENTE
Bombi Cat Mobile é um aplicativo independente de mascote/overlay para Android. Não é produto oficial, afiliado, patrocinado ou endossado por Bongo Cat Mver, seus autores ou outros projetos de terceiros.

2. ACESSO BETA
O acesso beta é validado pelo Google e pela autorização da conta no sistema Bombi. A versão beta pode conter falhas, mudanças, indisponibilidades e perda de configurações. Contas podem ser suspensas ou encerradas durante os testes.

3. USO PERMITIDO
Use o app de forma lícita, respeite direitos de terceiros e não tente acessar contas/sistemas sem autorização. Não redistribua versões modificadas como oficiais. Não use imagens, sons, marcas ou materiais sem licença ou autorização adequada.

4. PERMISSÕES
A janela exige permissão de sobreposição. A animação de teclado usa serviço de acessibilidade para observar eventos. O acompanhamento global do mouse é opcional e depende do Shizuku. Revogue permissões nas Configurações do Android quando desejar.

5. CONTEÚDO E PROPRIEDADE INTELECTUAL
Você é responsável por possuir direitos ou permissões sobre imagens que selecionar. Alguns recursos gráficos podem ser de terceiros; preserve os créditos e licenças descritos em THIRD_PARTY_ASSETS.md. Uma licença de componente não concede direitos sobre marcas ou materiais não abrangidos por ela. O uso de ferramentas de programação ou IA não substitui a verificação de autoria, licenças e permissões.

6. DISPONIBILIDADE
O app é fornecido em caráter beta, como está, sem garantia de funcionamento ininterrupto ou ausência de erros. Nada nestes termos exclui direitos obrigatórios do consumidor ou responsabilidades que não possam ser afastadas por lei.

7. ATUALIZAÇÕES
Quando a versão dos termos mudar, o app solicitará nova aceitação antes do login.

8. CONTATO
Para dúvidas, solicitações sobre privacidade, pedidos relacionados à conta beta ou relatos de problemas, escreva para suporte.bombicat@gmail.com."""

    private fun buildBetaLogin(root: LinearLayout) {
        if (!hasCurrentLegalConsent()) {
            screen = -2
            render(animate = true)
            return
        }
        root.gravity = Gravity.CENTER_HORIZONTAL
        root.addView(chip("BOMBI  •  VERSÃO BETA", GlassUi.accent),
            LinearLayout.LayoutParams(WRAP, WRAP))
        root.addView(heading("Entre com Google", "Use sua conta Google para acessar o Bombi Cat Mobile.", 32f),
            lp(MATCH, WRAP, top = 18))
        root.addView(stage(listOf(R.drawable.bombi_scene), "Bombi Beta", 176, "BOMBI CAT MOBILE"),
            lp(MATCH, WRAP, top = 22, bottom = 18))

        val panel = card(padding = 20)
        panel.addView(txt("AUTENTICAÇÃO GOOGLE", 11.5f, GlassUi.accent, 700, 0.08f))
        panel.addView(txt("A autorização abre a página oficial do Google. O Bombi solicita apenas os dados básicos da conta para validar seu acesso.",
            13f, GlassUi.muted, 500, 0f, 4), lp(MATCH, WRAP, top = 10))
        val status = txt("Você continuará no app depois da autorização.", 12.5f, GlassUi.muted, 400, 0f, 3)
        loginStatus = status
        panel.addView(status, lp(MATCH, WRAP, top = 12))
        panel.addView(btn("Continuar com Google", Look.PRIMARY) {
            if (!loginBusy) {
                loginStatus?.text = "Abrindo o Google Login…"
                loginStatus?.setTextColor(GlassUi.muted)
                startGoogleOAuth()
            }
        }, lp(MATCH, WRAP, top = 16))
        root.addView(panel, lp(MATCH, WRAP, top = 8))
        root.addView(txt("Login Google • sessão protegida pelo Bombi.",
            11.5f, GlassUi.muted).apply { gravity = Gravity.CENTER },
            lp(MATCH, WRAP, top = 18))
    }

    private fun saveBetaSessionToken(token: String) {
        try {
            val alias = "bombi_beta_session_key"
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val key = (store.getKey(alias, null) as? javax.crypto.SecretKey) ?: run {
                val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
                generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true).build())
                generator.generateKey()
            }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val packed = cipher.iv + cipher.doFinal(token.toByteArray(Charsets.UTF_8))
            prefs.edit().putString("beta_session_token_enc", Base64.encodeToString(packed, Base64.NO_WRAP)).apply()
        } catch (_: Exception) {
            prefs.edit().remove("beta_session_token_enc").apply()
        }
    }

    private fun loadBetaSessionToken(): String? {
        return try {
            val packed = Base64.decode(prefs.getString("beta_session_token_enc", null), Base64.NO_WRAP)
            if (packed.size <= 12) null else {
                val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                val key = store.getKey("bombi_beta_session_key", null) as? javax.crypto.SecretKey
                if (key == null) null else {
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, packed.copyOfRange(0, 12)))
                    String(cipher.doFinal(packed.copyOfRange(12, packed.size)), Charsets.UTF_8)
                }
            }
        } catch (_: Exception) {
            prefs.edit().remove("beta_session_token_enc").apply()
            null
        }
    }

    /**
     * Mantém a presença do aparelho atualizada no Supabase enquanto o app está
     * em primeiro plano. Os dados ficam apenas no backend; nenhuma tela do app
     * consulta ou exibe a lista privada de dispositivos.
     */
    @Suppress("DEPRECATION")
    private fun appVersionForHeartbeat(): String {
        return try {
            packageManager.getPackageInfo(packageName, 0).versionName.orEmpty().ifBlank { "4.0.0" }
        } catch (_: Exception) {
            "4.0.0"
        }
    }

    private fun sendDeviceHeartbeat() {
        val token = betaSessionToken ?: return
        if (heartbeatInFlight) return
        heartbeatInFlight = true
        Thread {
            var rejected = false
            try {
                val result = betaRequest(JSONObject()
                    .put("action", "device-heartbeat")
                    .put("token", token)
                    .put("device_installation_id", deviceInstallationId())
                    .put("device_model", deviceModelForRegistration())
                    .put("device_name", readableDeviceName())
                    .put("android_version", Build.VERSION.RELEASE.orEmpty().ifBlank { "Android API ${Build.VERSION.SDK_INT}" })
                    .put("app_version", appVersionForHeartbeat()))
                val status = result.optInt("_http_status", 500)
                rejected = status == 401 || status == 403
            } catch (_: Exception) {
                // Falhas temporárias de rede não encerram a sessão.
            } finally {
                heartbeatInFlight = false
            }
            if (rejected) runOnUiThread {
                if (!isFinishing && !isDestroyed) validateBetaSession()
            }
        }.start()
    }

    private fun startDeviceHeartbeat() {
        heartbeatHandler.removeCallbacks(heartbeatRunnable)
        if (betaSessionToken.isNullOrBlank()) return
        sendDeviceHeartbeat()
        heartbeatHandler.postDelayed(heartbeatRunnable, 5 * 60 * 1000L)
    }

    private fun stopDeviceHeartbeat() {
        heartbeatHandler.removeCallbacks(heartbeatRunnable)
    }

    private fun validateBetaSession() {
        val token = betaSessionToken ?: return
        if (validatingSession) return
        validatingSession = true
        Thread {
            var rejectedByServer = false
            try {
                val result = betaRequest(JSONObject().put("action", "validate").put("token", token))
                val status = result.optInt("_http_status", 0)
                val valid = status in 200..299 && result.optBoolean("valid", false)
                rejectedByServer = (status in 200..299 && !valid) || status == 401 || status == 403
            } catch (_: Exception) {
                // Sem internet/timeout: manter a sessão local e tentar validar depois.
            }
            runOnUiThread {
                validatingSession = false
                if (rejectedByServer && !isFinishing && !isDestroyed) {
                    betaSessionToken = null
                    betaRole = "beta"
                    prefs.edit().remove("beta_session_token_enc").remove("bombi_auth_provider").apply()
                    stopService(Intent(this, OverlayService::class.java))
                    loginBusy = false
                    screen = -1
                    render(animate = true)
                    Toast.makeText(this, "Sua sessão foi encerrada pelo servidor. Entre novamente.", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    // ───────────────────────── Boas-vindas ─────────────────────────

    private fun featureRow(icon: String, title: String, detail: String): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(iconTile(icon), LinearLayout.LayoutParams(dp(42), dp(42)))
            val copy = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(txt(BombiIconDrawable.cleanLabel(title), 15.5f, GlassUi.ink, 600, 0f, 2))
                addView(txt(detail, 13f, GlassUi.muted, 400, 0f, 2), lp(MATCH, WRAP, top = 2))
            }
            addView(copy, lp(0, WRAP, start = 14).also { it.weight = 1f })
        }

    private fun buildWelcome(root: LinearLayout) {
        root.addView(chip("BEM-VINDO AO BOMBI", GlassUi.accent),
            LinearLayout.LayoutParams(WRAP, WRAP))
        root.addView(heading("Seu novo companheiro chegou! 🐾",
            "Um gatinho que acompanha você enquanto usa o celular. Vamos configurar tudo juntos?", 34f),
            lp(MATCH, WRAP, top = 16))
        root.addView(stage(listOf(R.drawable.bombi_scene), "Bombi, gatinho companheiro", 190),
            lp(MATCH, WRAP, top = 22, bottom = 18))

        val info = card()
        info.addView(txt("PREPARADO PARA COMEÇAR?", 11.5f, GlassUi.accent, 700, 0.08f))
        info.addView(txt("É só seguir as etapas.", 21f, GlassUi.ink, 700, -0.01f), lp(MATCH, WRAP, top = 6))
        info.addView(txt("Vamos mostrar para que serve cada permissão, como ativar o teclado, o mouse e o Shizuku. Você pode rever tudo depois em Configurar.", 14.5f, GlassUi.muted, 400, 0f, 4),
            lp(MATCH, WRAP, top = 8, bottom = 16))
        info.addView(divider())
        info.addView(featureRow("📱", "Exibir sobre outros apps", "Para o gatinho aparecer em qualquer tela"), lp(MATCH, WRAP, top = 14))
        info.addView(featureRow("🔔", "Notificações", "Mostram que o Bombi está ativo"), lp(MATCH, WRAP, top = 14))
        info.addView(featureRow("⌨️", "Teclado e patinhas", "Acessibilidade para animar as teclas"), lp(MATCH, WRAP, top = 14))
        info.addView(featureRow("🖱️", "Mouse avançado", "Opcional, com o Shizuku"), lp(MATCH, WRAP, top = 14))
        root.addView(info, lp(MATCH, WRAP, bottom = 18))

        root.addView(btn("Próximo  →", Look.PRIMARY) { go(1) }, lp(MATCH, WRAP))
    }

    // ───────────────────────── Tutorial ─────────────────────────

    private fun statusChip(status: Status): TextView? = when (status) {
        Status.DONE -> chip("✓  ATIVADO", GlassUi.success)
        Status.PENDING -> chip("PENDENTE", GlassUi.warning)
        Status.OPTIONAL -> chip("OPCIONAL", GlassUi.lavender)
        Status.NONE -> null
    }

    private fun tutorialCard(
        root: LinearLayout, number: String, title: String, body: String,
        status: Status, action: String, actionLook: Look, onAction: () -> Unit
    ) {
        val item = card()
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val badge = TextView(this).apply {
            text = number
            textSize = 19f
            typeface = GlassUi.font(800)
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GlassUi.accent(context, -1f)
            GlassUi.elevate(this, 6f, Color.rgb(255, 70, 130))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        top.addView(badge, LinearLayout.LayoutParams(dp(46), dp(46)))
        val heads = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        heads.addView(txt(title, 19f, GlassUi.ink, 700, -0.01f, 2))
        statusChip(status)?.let { heads.addView(it, lp(WRAP, WRAP, top = 7)) }
        top.addView(heads, lp(0, WRAP, start = 14).also { it.weight = 1f })
        item.addView(top)
        item.addView(txt(body, 14.5f, GlassUi.muted, 400, 0f, 4), lp(MATCH, WRAP, top = 14))
        item.addView(btn(action, actionLook, onAction), lp(MATCH, WRAP, top = 18))
        root.addView(item, lp(MATCH, WRAP, top = 16))
    }

    private fun isBombiAccessibilityEnabled(): Boolean {
        return try {
            val manager = getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager
            manager.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                .any { it.resolveInfo.serviceInfo.packageName == packageName &&
                    it.resolveInfo.serviceInfo.name.endsWith("KeyCaptureService") }
        } catch (_: Exception) { false }
    }

    /** Linha de resumo no estilo lista agrupada do iOS. */
    private fun statusItem(parent: LinearLayout, title: String, enabled: Boolean, detail: String, optional: Boolean = false) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val tone = when {
            enabled -> GlassUi.success
            optional -> GlassUi.muted
            else -> GlassUi.warning
        }
        val mark = TextView(this).apply {
            text = if (enabled) "✓" else "!"
            if (!enabled && optional) text = "–"
            textSize = 15f
            typeface = GlassUi.font(800)
            gravity = Gravity.CENTER
            setTextColor(if (enabled) Color.WHITE else tone)
            background = if (enabled) GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                colors = intArrayOf(Color.rgb(74, 205, 140), Color.rgb(28, 148, 94))
            } else GlassUi.tinted(context, tone)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        row.addView(mark, LinearLayout.LayoutParams(dp(30), dp(30)))
        val copy = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(txt(title, 15.5f, GlassUi.ink, 600, 0f, 2))
            addView(txt(detail, 12.5f, GlassUi.muted, 400, 0f, 2), lp(MATCH, WRAP, top = 2))
        }
        row.addView(copy, lp(0, WRAP, start = 14).also { it.weight = 1f })
        parent.addView(row, lp(MATCH, WRAP, top = 13, bottom = 13))
    }

    private fun addTutorialIllustration(root: LinearLayout, imageIds: List<Int>, description: String) {
        root.addView(stage(imageIds, description, 132), lp(MATCH, WRAP, top = 20, bottom = 4))
    }

    private fun addStepProgress(root: LinearLayout) {
        val progress = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val currentStep = when (screen) {
            16 -> 5
            5 -> 6
            else -> screen.coerceIn(1, 4)
        }
        for (step in 1..6) {
            val seg = FrameLayout(this).apply {
                background = GradientDrawable().apply {
                    setColor(Color.argb(40, 150, 104, 150))
                    cornerRadius = dp(4).toFloat()
                }
            }
            val fill = View(this).apply {
                background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    intArrayOf(GlassUi.accentLight, GlassUi.accentDeep)).apply { cornerRadius = dp(4).toFloat() }
                pivotX = 0f
                visibility = if (step <= currentStep) View.VISIBLE else View.INVISIBLE
            }
            seg.addView(fill, FrameLayout.LayoutParams(MATCH, MATCH))
            if (step == currentStep && animating) {
                fill.scaleX = 0f
                fill.animate().scaleX(1f).setStartDelay(260L).setDuration(620L)
                    .setInterpolator(android.view.animation.DecelerateInterpolator(2f)).start()
            }
            progress.addView(seg, LinearLayout.LayoutParams(0, dp(7), 1f).apply {
                setMargins(dp(3), 0, dp(3), 0)
            })
        }
        root.addView(progress, lp(MATCH, WRAP, top = 22, bottom = 2))
    }

    private fun backButton(onClick: () -> Unit): View = FrameLayout(this).apply {
        background = GlassUi.glass(context, -1f, strong = true)
        GlassUi.elevate(this, 5f)
        contentDescription = "Voltar"
        addView(ChevronView(context, true, GlassUi.ink), FrameLayout.LayoutParams(dp(11), dp(19), Gravity.CENTER).apply {
            rightMargin = dp(1)
        })
        GlassUi.asButton(this)
        GlassUi.pressable(this, onClick = onClick)
    }

    private fun nextButton(root: LinearLayout, label: String, to: Int, look: Look = Look.PRIMARY) {
        root.addView(btn(label, look) { go(to) }, lp(MATCH, WRAP, top = 14))
    }

    private fun buildTutorial(root: LinearLayout) {
        if (screen == 16) {
            buildPersonalizationTutorial(root, fromOnboarding = true)
            return
        }
        val titles = mapOf(
            1 to Triple("ETAPA 1 DE 6", "Deixe o Bombi aparecer ✨", "Ative a permissão de sobreposição para o gatinho ficar visível enquanto você usa outros aplicativos."),
            2 to Triple("ETAPA 2 DE 6", "Notificações 🔔", "Permita a notificação do serviço para o Android mostrar quando o Bombi estiver ativo."),
            3 to Triple("ETAPA 3 DE 6", "Teclado e patinhas ⌨️", "Ative o serviço de acessibilidade. Ele detecta as teclas sem bloquear a digitação nos outros aplicativos."),
            4 to Triple("ETAPA 4 DE 6", "Movimento do mouse 🖱️", "O modo avançado usa o Shizuku para acompanhar o ponteiro. É opcional e pode ser configurado depois."),
            16 to Triple("ETAPA 5 DE 6", "Personalize sua janela ✨", "Depois do Shizuku, aprenda a ajustar a janela do Bombi e usar overlays."),
            5 to Triple("ETAPA 6 DE 6", "Quase pronto! 🐾", "Confira as permissões e evite que o Android suspenda o Bombi em segundo plano.")
        )
        val copy = titles[screen] ?: titles.getValue(5)

        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        bar.addView(backButton { go(screen - 1) }, LinearLayout.LayoutParams(dp(44), dp(44)))
        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(chip(copy.first, GlassUi.accent))
        root.addView(bar, lp(MATCH, WRAP))
        root.addView(heading(copy.second, copy.third), lp(MATCH, WRAP, top = 20))
        addStepProgress(root)

        when (screen) {
            1 -> {
                val granted = Settings.canDrawOverlays(this)
                addTutorialIllustration(root, listOf(R.drawable.bombi_original_scene), "Bombi sobre os aplicativos")
                tutorialCard(root, "1", "Exibir sobre outros apps",
                    "Toque abaixo. Nas configurações do Android, encontre Bombi e permita “Exibir sobre outros apps”. Depois volte para continuar.",
                    if (granted) Status.DONE else Status.PENDING,
                    if (granted) "Permissão ativada ✓" else "Abrir permissão",
                    if (granted) Look.SUCCESS else Look.PRIMARY) {
                    if (!Settings.canDrawOverlays(this)) {
                        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                    } else Toast.makeText(this, "Essa permissão já está ativada!", Toast.LENGTH_SHORT).show()
                }
                nextButton(root, "Próxima etapa  →", 2, if (granted) Look.PRIMARY else Look.GLASS)
            }
            2 -> {
                val granted = Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                tutorialCard(root, "2", "Permitir notificações",
                    "No Android 13 ou superior, toque em permitir quando o sistema pedir. Isso mantém visível o aviso de que o Bombi está funcionando.",
                    if (granted) Status.DONE else Status.PENDING,
                    if (granted) "Notificações liberadas ✓" else "Ativar notificações",
                    if (granted) Look.SUCCESS else Look.PRIMARY) {
                    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_TUTORIAL_NOTIFICATIONS)
                    } else Toast.makeText(this, "Notificações já liberadas ou não exigidas.", Toast.LENGTH_SHORT).show()
                }
                nextButton(root, "Próxima etapa  →", 3, if (granted) Look.PRIMARY else Look.GLASS)
            }
            3 -> {
                val enabled = isBombiAccessibilityEnabled()
                tutorialCard(root, "3", "Ativar o serviço Bombi",
                    "Abra as configurações de acessibilidade, encontre Bombi e ligue o serviço. Leia o aviso do Android e confirme. O serviço só observa os eventos para animar o personagem; não consome as teclas.",
                    if (enabled) Status.DONE else Status.PENDING,
                    if (enabled) "Acessibilidade ativada ✓" else "Abrir acessibilidade",
                    if (enabled) Look.SUCCESS else Look.PRIMARY) {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                nextButton(root, "Próxima etapa  →", 4, if (enabled) Look.PRIMARY else Look.GLASS)
            }
            4 -> {
                tutorialCard(root, "4", "Configurar o mouse avançado",
                    "Para acompanhar o movimento global do mouse, instale e inicie o Shizuku e autorize o Bombi. Se não quiser usar agora, pule esta etapa: o restante do aplicativo continua disponível.",
                    Status.OPTIONAL, "Abrir Shizuku", Look.GLASS) { configureShizuku() }
                nextButton(root, "Próximo: Personalização  →", 16)
            }
            16 -> buildPersonalizationTutorial(root, fromOnboarding = true)
            5 -> {
                addTutorialIllustration(root, listOf(R.drawable.bombi_scene), "Bombi pronto para iniciar")
                val overlayOk = Settings.canDrawOverlays(this)
                val a11yOk = isBombiAccessibilityEnabled()
                val notificationsAllowed = Build.VERSION.SDK_INT < 33 ||
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                val shizukuInstalled = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api") != null

                val summary = card(padding = 18)
                summary.addView(txt("RESUMO DAS PERMISSÕES", 11.5f, GlassUi.accent, 700, 0.08f))
                statusItem(summary, "Exibir sobre outros apps", overlayOk,
                    if (overlayOk) "Permissão liberada" else "Volte à etapa 1 para liberar")
                summary.addView(divider(44))
                statusItem(summary, "Teclado e acessibilidade", a11yOk,
                    if (a11yOk) "Serviço Bombi ativado" else "Ative na etapa 3 para animar as teclas")
                summary.addView(divider(44))
                statusItem(summary, "Notificações", notificationsAllowed,
                    if (notificationsAllowed) "Liberadas ou não exigidas nesta versão do Android" else "Ative na etapa 2")
                summary.addView(divider(44))
                statusItem(summary, "Shizuku (opcional)", shizukuInstalled,
                    if (shizukuInstalled) "Aplicativo encontrado; inicie o serviço e autorize o Bombi" else "Não instalado — o modo avançado do mouse pode ser configurado depois",
                    optional = true)
                root.addView(summary, lp(MATCH, WRAP, top = 16))

                tutorialCard(root, "💡", "Evitar que o Android pause o Bombi",
                    "Se o gatinho sumir depois de algum tempo, abra as informações do Bombi, entre em Bateria e selecione “Sem restrições” ou a opção equivalente do seu aparelho.",
                    Status.NONE, "Abrir configurações do Bombi", Look.GLASS) { openAppDetails(packageName) }
                root.addView(btn("Verificar novamente", Look.GLASS) { refresh() }, lp(MATCH, WRAP, top = 14))
                root.addView(btn("Concluir  •  Abrir Bombi", Look.PRIMARY) {
                    prefs.edit().putBoolean("intro_done", true).apply()
                    go(6)
                }, lp(MATCH, WRAP, top = 12))
            }
        }
    }

    // ───────────────────────── Tela principal ─────────────────────────

    /** Linha de lista com ícone e seta, no estilo Ajustes do iOS. */
    private fun listRow(icon: String, title: String, detail: String, onClick: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
            addView(iconTile(icon, 40), LinearLayout.LayoutParams(dp(40), dp(40)))
            val copy = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(txt(title, 15.5f, GlassUi.ink, 600, 0f, 2))
                addView(txt(detail, 12.5f, GlassUi.muted, 400, 0f, 2), lp(MATCH, WRAP, top = 2))
            }
            addView(copy, lp(0, WRAP, start = 14).also { it.weight = 1f })
            addView(ChevronView(context, false, Color.argb(120, 90, 70, 100), 2.2f), LinearLayout.LayoutParams(dp(8), dp(14)))
            GlassUi.asButton(this)
            GlassUi.pressable(this, scale = 0.98f, onClick = onClick)
        }

    // ───────────────────────── Bombi AI ─────────────────────────

    private fun buildAiAssistant(root: LinearLayout) {
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(backButton { go(6) }, LinearLayout.LayoutParams(dp(44), dp(44)))
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(btn("＋ Nova conversa", Look.GLASS) {
            aiHistory.clear()
            prefs.edit().remove("ai_history_${betaSessionToken?.hashCode() ?: 0}").apply()
            go(7)
        }, lp(WRAP, WRAP, end = 6))
        top.addView(chip("ASSISTENTE", GlassUi.accent))
        root.addView(top, lp(MATCH, WRAP))
        val aiHeading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(iconTile("🤖", 48), LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(12) })
            addView(heading("Bombi AI", "Uma IA feita exclusivamente para o Bombi Cat Mobile."),
                LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        root.addView(aiHeading, lp(MATCH, WRAP, top = 18))
        val balance = aiProfile.optInt("messages", 0)
        val quota = card(padding = 16)
        quota.addView(txt("SEU SALDO", 11.5f, GlassUi.accent, 700, 0.08f))
        quota.addView(txt("$balance mensagens disponíveis", 18f, GlassUi.ink, 700), lp(MATCH, WRAP, top = 6))
        quota.addView(txt("Limite diário: 10 mensagens • renovação à meia-noite (horário de Brasília).", 11.5f, GlassUi.muted, 500), lp(MATCH, WRAP, top = 5))
        quota.addView(android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 10
            progress = balance.coerceIn(0, 10)
            progressTintList = android.content.res.ColorStateList.valueOf(GlassUi.accent)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(GlassUi.accentLight)
        }, lp(MATCH, dp(5), top = 10))
        val aiStatus = txt("Verificando conexão com a IA…", 12f, GlassUi.muted, 500)
        quota.addView(aiStatus, lp(MATCH, WRAP, top = 9))
        accountRequest("status") { result ->
            val configured = result.optBoolean("ai_configured", false)
            aiStatus.text = if (configured) "Serviço de IA configurado • OpenRouter" else "Serviço de IA sem chave configurada no servidor"
            aiStatus.setTextColor(if (configured) GlassUi.success else GlassUi.warning)
        }
        quota.addView(btn("Atualizar saldo", Look.GLASS) {
            loadBombiProfile { profile -> aiProfile = profile; refresh() }
        }, lp(MATCH, WRAP, top = 10))
        root.addView(quota, lp(MATCH, WRAP, top = 12))
        val intro = card()
        intro.addView(txt("O QUE EU POSSO FAZER", 11.5f, GlassUi.accent, 700, 0.08f))
        intro.addView(txt("Tirar dúvidas sobre teclado, mouse, skins, acessórios PNG e configurações do aplicativo.", 14.5f, GlassUi.muted, 400, 0f, 4), lp(MATCH, WRAP, top = 8))
        root.addView(intro, lp(MATCH, WRAP, top = 18))
        val chat = card()
        chat.addView(txt("CONVERSA", 11.5f, GlassUi.accent, 700, 0.08f))
        val transcript = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (aiHistory.isEmpty()) {
            val welcome = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.START
                val bubble = txt("🐾 Oi! Sou o Bombi AI. Pode perguntar como usar ou personalizar o aplicativo.", 14.5f, GlassUi.ink, 500, 0f, 4)
                bubble.setPadding(dp(14), dp(12), dp(14), dp(12))
                bubble.background = GlassUi.glass(this@MainActivity, 18f, strong = true)
                addView(bubble, LinearLayout.LayoutParams(0, WRAP, 0.9f))
            }
            transcript.addView(welcome, lp(MATCH, WRAP, top = 12))
        } else {
            aiHistory.forEach { item ->
                val role = item.optString("role")
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = if (role == "user") Gravity.END else Gravity.START
                }
                val bubble = txt(item.optString("content"), 14f,
                    if (role == "user") Color.WHITE else GlassUi.ink, 500, 0f, 4)
                bubble.setPadding(dp(14), dp(11), dp(14), dp(11))
                bubble.background = if (role == "user") GlassUi.accent(this@MainActivity, -1f) else GlassUi.glass(this@MainActivity, 18f, strong = true)
                row.addView(bubble, LinearLayout.LayoutParams(0, WRAP, 0.9f))
                transcript.addView(row, lp(MATCH, WRAP, top = 10))
            }
        }
        chat.addView(transcript, lp(MATCH, WRAP, top = 4, bottom = 14))
        val input = EditText(this).apply {
            hint = "Pergunte algo sobre o Bombi..."
            textSize = 15f
            setTextColor(GlassUi.ink)
            setHintTextColor(GlassUi.muted)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GlassUi.glass(context, 18f, strong = true)
            minHeight = dp(52)
            maxLines = 4
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        chat.addView(input, lp(MATCH, WRAP, top = 6))
        val send = btn("Enviar mensagem  ➜", Look.PRIMARY) {
            val message = input.text.toString().trim()
            if (message.isNotEmpty() && !aiBusy) {
                input.setText("")
                sendAiMessage(message) { reply ->
                    aiHistory.add(JSONObject().put("role", "user").put("content", message))
                    aiHistory.add(JSONObject().put("role", "assistant").put("content", reply))
                    while (aiHistory.size > 40) aiHistory.removeAt(0)
                    prefs.edit().putString("ai_history_${betaSessionToken?.hashCode() ?: 0}", org.json.JSONArray(aiHistory).toString()).apply()
                    go(7)
                }
            }
        }
        chat.addView(send, lp(MATCH, WRAP, top = 10))
        root.addView(chat, lp(MATCH, WRAP, top = 16))
        root.addView(txt("A IA precisa de conexão com a internet. Não envie senhas ou informações pessoais.", 12f, GlassUi.muted, 400, 0f, 3), lp(MATCH, WRAP, top = 12))
    }

    private fun accountRequest(action: String, extra: JSONObject = JSONObject(), callback: (JSONObject) -> Unit) {
        val token = betaSessionToken
        if (token.isNullOrBlank()) {
            Toast.makeText(this, "Entre na sua conta beta para continuar.", Toast.LENGTH_LONG).show()
            return
        }
        Thread {
            val result = try {
                val connection = (URL("https://bezpwrwxbfooujnzpnhc.supabase.co/functions/v1/bombi-ai").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; connectTimeout = 12000; readTimeout = 20000; doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("apikey", BETA_PUBLISHABLE_KEY)
                    setRequestProperty("Authorization", "Bearer $token")
                }
                val payload = JSONObject(extra.toString()).put("action", action)
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
                val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                connection.disconnect()
                JSONObject(response.ifBlank { "{}" })
            } catch (_: Exception) { JSONObject().put("error", "Sem conexão. Tente novamente.") }
            runOnUiThread { callback(result) }
        }.start()
    }

    private fun loadBombiProfile(callback: (JSONObject) -> Unit) {
        accountRequest("profile_get") { result ->
            val profile = result.optJSONObject("profile")
            if (profile != null) callback(profile)
            else {
                Toast.makeText(this, result.optString("error", "Não foi possível carregar o perfil."), Toast.LENGTH_SHORT).show()
                callback(aiProfile)
            }
        }
    }

    /** Abre a tela imediatamente e atualiza os dados quando a resposta remota chegar. */
    private fun openCommunityPage(target: Int) {
        go(target)
        loadBombiProfile { profile ->
            aiProfile = profile
            if (screen == target) refresh()
        }
    }

    private fun loadAvatarInto(target: ImageView, url: String?) {
        if (url.isNullOrBlank()) { target.setImageResource(android.R.drawable.sym_def_app_icon); return }
        Thread {
            try {
                val connection = URL(url).openConnection() as HttpURLConnection
                connection.connectTimeout = 10000; connection.readTimeout = 12000
                val bitmap = connection.inputStream.use { BitmapFactory.decodeStream(it) }
                connection.disconnect()
                if (bitmap != null) runOnUiThread { if (!isFinishing && !isDestroyed) target.setImageBitmap(bitmap) }
            } catch (_: Exception) { }
        }.start()
    }

    private fun chooseProfileAvatar() {
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "image/*"; addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        startActivityForResult(pick, PICK_AVATAR)
    }

    private fun uploadProfileAvatar(uri: Uri) {
        Thread {
            val result = try {
                val original = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: throw IllegalStateException("Imagem inválida.")
                val ratio = min(640f / original.width, 640f / original.height).coerceAtMost(1f)
                val scaled = if (ratio < 1f) Bitmap.createScaledBitmap(original, (original.width * ratio).toInt().coerceAtLeast(1), (original.height * ratio).toInt().coerceAtLeast(1), true) else original
                val output = java.io.ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 78, output)
                if (scaled !== original) scaled.recycle()
                original.recycle()
                val payload = JSONObject().put("action", "profile_avatar_save").put("mime_type", "image/jpeg").put("image_base64", Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP))
                val connection = (URL("https://bezpwrwxbfooujnzpnhc.supabase.co/functions/v1/bombi-ai").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; connectTimeout = 15000; readTimeout = 45000; doOutput = true
                    setRequestProperty("Content-Type", "application/json"); setRequestProperty("apikey", BETA_PUBLISHABLE_KEY); setRequestProperty("Authorization", "Bearer $betaSessionToken")
                }
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
                val response = JSONObject(stream?.bufferedReader()?.use { it.readText() }.orEmpty().ifBlank { "{}" })
                connection.disconnect()
                response
            } catch (e: Exception) { JSONObject().put("error", e.message ?: "Falha ao enviar a foto.") }
            runOnUiThread {
                val profile = result.optJSONObject("profile")
                if (profile != null) { aiProfile = profile; Toast.makeText(this, "Foto de perfil atualizada!", Toast.LENGTH_SHORT).show(); refresh() }
                else Toast.makeText(this, result.optString("error", "Não foi possível atualizar a foto."), Toast.LENGTH_LONG).show()
            }
        }.start()
    }
    private fun buildProfile(root: LinearLayout) {
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(backButton { go(6) })
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(chip("MEU PERFIL", GlassUi.accent))
        root.addView(top, lp(MATCH, WRAP))
        root.addView(heading("Seu perfil", "Seu espaço pessoal na comunidade Bombi."), lp(MATCH, WRAP, top = 18))
        val selectedFrame = prefs.getString("profile_frame", "") ?: ""
        val frameColor = when (selectedFrame) {
            "frame_blue" -> Color.rgb(65, 150, 255)
            "frame_stars" -> Color.rgb(174, 125, 255)
            "frame_rainbow" -> Color.rgb(255, 115, 170)
            else -> GlassUi.accent
        }
        val profilePreview = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(18))
            clipChildren = false
            clipToPadding = false
            background = GlassUi.glass(context, 26f, strong = true)
            GlassUi.elevate(this, 8f)
        }
        val profileHero = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }
        val profileBanner = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(GlassUi.accentDeep, GlassUi.accent, GlassUi.accentLight)
            ).apply { cornerRadius = dp(22).toFloat() }
            addView(txt("BOMBI COMMUNITY", 11f, Color.WHITE, 800, 0.14f),
                FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP or Gravity.START).apply {
                    leftMargin = dp(18); topMargin = dp(16)
                })
            addView(txt("Seu perfil, suas conquistas.", 13f, Color.WHITE, 600),
                FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM or Gravity.START).apply {
                    leftMargin = dp(18); bottomMargin = dp(17)
                })
        }
        profileHero.addView(profileBanner, FrameLayout.LayoutParams(MATCH, dp(148)))
        val avatar = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.WHITE)
                setStroke(dp(4), frameColor)
            }
            clipToOutline = true
            setImageResource(R.drawable.bombi_character)
        }
        loadAvatarInto(avatar, aiProfile.optString("avatar_url").takeIf { it.isNotBlank() })
        profileHero.addView(avatar, FrameLayout.LayoutParams(dp(108), dp(108), Gravity.BOTTOM or Gravity.START).apply {
            leftMargin = dp(18)
            bottomMargin = -dp(28)
        })
        profilePreview.addView(profileHero, lp(MATCH, dp(148)))
        val profileIdentity = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(48), dp(6), 0)
        }
        profileIdentity.addView(txt(
            aiProfile.optString("name", (prefs.getString("profile_name", "Bombi Lover") ?: "Bombi Lover")),
            21f, GlassUi.ink, 800
        ))
        profileIdentity.addView(txt("@${aiProfile.optString("username", "seu_usuario")}", 13f, GlassUi.accent, 700),
            lp(MATCH, WRAP, top = 3))
        val profileStats = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        fun addProfileStat(value: String, label: String) {
            val stat = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(10), dp(8), dp(10))
                background = GlassUi.tinted(context, GlassUi.accent, strong = true)
                addView(txt(value, 19f, GlassUi.ink, 800))
                addView(txt(label.uppercase(), 9.5f, GlassUi.muted, 700, 0.06f), lp(MATCH, WRAP, top = 2))
            }
            profileStats.addView(stat, LinearLayout.LayoutParams(0, WRAP, 1f).apply {
                marginEnd = dp(6)
            })
        }
        addProfileStat(aiProfile.optInt("posts_count", 0).toString(), "Publicações")
        addProfileStat(aiProfile.optInt("friends_count", 0).toString(), "Amigos")
        addProfileStat(BombiProgress.achievements(this, betaRole).count { it.unlocked }.toString(), "Conquistas")
        profileIdentity.addView(profileStats, lp(MATCH, WRAP, top = 12))
        profileIdentity.addView(txt(
            aiProfile.optString("bio", (prefs.getString("profile_bio", "Sua bio aparece aqui.") ?: "Sua bio aparece aqui.")),
            13.5f, GlassUi.inkSoft, 400, 0f, 4
        ), lp(MATCH, WRAP, top = 8))
        if (betaRole == "creator_admin") {
            profileIdentity.addView(chip("CREATOR • ADMIN", GlassUi.accent), lp(WRAP, WRAP, top = 10))
        }
        profilePreview.addView(profileIdentity, lp(MATCH, WRAP))
        if (prefs.getString("bombi_auth_provider", "") == "google") {
            val googleIdentity = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = GlassUi.tinted(context, GlassUi.accent, strong = true)
                addView(ImageView(this@MainActivity).apply {
                    setImageDrawable(BombiIconDrawable(resources.displayMetrics.density, "google", GlassUi.accent))
                    contentDescription = "Google"
                }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(9) })
                addView(txt("GOOGLE LOGIN CONFIRMADO", 10.5f, GlassUi.accent, 800, 0.08f))
            }
            profilePreview.addView(googleIdentity, lp(MATCH, WRAP, top = 12))
        } else {
            profilePreview.addView(txt(
                "Sua sessão atual ainda não está vinculada ao Google.",
                11.5f, GlassUi.warning, 600, 0f, 3
            ), lp(MATCH, WRAP, top = 12))
            profilePreview.addView(btn("Vincular esta conta ao Google", Look.PRIMARY) {
                startGoogleOAuth()
            }, lp(MATCH, WRAP, top = 8))
        }
        profilePreview.addView(btn("Alterar foto de perfil", Look.GLASS) { chooseProfileAvatar() },
            lp(MATCH, WRAP, top = 12))

        val profileCard = card()
        profileCard.addView(txt("NOME", 11.5f, GlassUi.accent, 700, 0.08f))
        val name = EditText(this).apply {
            setText(aiProfile.optString("name", prefs.getString("profile_name", "Bombi Lover")))
            hint = "Seu nome"; textSize = 16f; setTextColor(GlassUi.ink); setHintTextColor(GlassUi.muted)
            background = GlassUi.glass(context, 16f, strong = true); setPadding(dp(14), dp(12), dp(14), dp(12))
            filters = arrayOf(android.text.InputFilter.LengthFilter(24))
        }
        profileCard.addView(name, lp(MATCH, WRAP, top = 8))
        profileCard.addView(txt("BIOGRAFIA", 11.5f, GlassUi.accent, 700, 0.08f), lp(MATCH, WRAP, top = 16))
        val bio = EditText(this).apply {
            setText(aiProfile.optString("bio", (prefs.getString("profile_bio", "") ?: "")))
            hint = "Conte um pouquinho sobre você..."; textSize = 14f; setTextColor(GlassUi.ink); setHintTextColor(GlassUi.muted)
            background = GlassUi.glass(context, 16f, strong = true); setPadding(dp(14), dp(12), dp(14), dp(12))
            minLines = 2; maxLines = 3; filters = arrayOf(android.text.InputFilter.LengthFilter(100))
        }
        profileCard.addView(bio, lp(MATCH, WRAP, top = 8))
        profileCard.addView(btn("Salvar perfil", Look.PRIMARY) {
            val n = name.text.toString().trim(); val b = bio.text.toString().trim()
            if (n.isEmpty()) { name.error = "Escolha um nome"; return@btn }
            accountRequest("profile_save", JSONObject().put("name", n).put("bio", b)) { result ->
                val p = result.optJSONObject("profile")
                if (p != null) {
                    aiProfile = p
                    prefs.edit().putString("profile_name", n).putString("profile_bio", b).apply()
                    Toast.makeText(this, "Perfil salvo!", Toast.LENGTH_SHORT).show()
                    refresh()
                } else Toast.makeText(this, result.optString("error", "Não foi possível salvar."), Toast.LENGTH_LONG).show()
            }
        }, lp(MATCH, WRAP, top = 14))
        root.addView(profileCard, lp(MATCH, WRAP, top = 18))

        val cosmetics = aiProfile.optJSONArray("cosmetics") ?: org.json.JSONArray()
        val frames = card()
        frames.addView(txt("MOLDURA DO PERFIL", 11.5f, GlassUi.accent, 700, 0.08f))
        val frameNames = listOf("frame_blue" to "🔵 Moldura Azul", "frame_stars" to "✨ Moldura Estrelada", "frame_rainbow" to "🌈 Moldura Arco-íris")
        frameNames.forEach { (id, label) ->
            val unlocked = (0 until cosmetics.length()).any { cosmetics.optString(it) == id }
            frames.addView(listRow(if (unlocked) "🖼️" else "🔒", label, if (unlocked) "Desbloqueada" else "Bloqueada") {
                if (unlocked) {
                    prefs.edit().putString("profile_frame", id).apply()
                    Toast.makeText(this, "$label selecionada", Toast.LENGTH_SHORT).show()
                    refresh()
                } else Toast.makeText(this, "Essa moldura ainda está bloqueada.", Toast.LENGTH_SHORT).show()
            })
            if (id != "frame_rainbow") frames.addView(divider(54))
        }

        if (betaRole == "creator_admin") {
            creatorRequest(JSONObject().put("action", "catalog-list")) { result ->
                val items = result.optJSONArray("items") ?: return@creatorRequest
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    if (item.optString("kind") != "frame" || !item.optBoolean("is_published")) continue
                    val id = item.optString("slug")
                    if (frameNames.any { it.first == id }) continue
                    val label = "🖼️ " + item.optString("title")
                    frames.addView(divider(54))
                    frames.addView(listRow("🖼️", label, "Item do catálogo • Criador") {
                        prefs.edit().putString("profile_frame", id).apply()
                        Toast.makeText(this, label + " selecionada", Toast.LENGTH_SHORT).show()
                        refresh()
                    })
                }
            }
        }

        root.addView(frames, lp(MATCH, WRAP, top = 14))
        val communityLooks = card()
        communityLooks.addView(txt("FONTES E ACESSÓRIOS DA COMUNIDADE", 11.5f, GlassUi.accent, 700, 0.08f))
        communityLooks.addView(txt("Itens publicados pelo Creator Studio aparecem aqui.", 12.5f, GlassUi.muted), lp(MATCH, WRAP, top = 5))
        val lookList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        communityLooks.addView(lookList, lp(MATCH, WRAP, top = 8))
        publicCatalogRequest { items ->
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val kind = item.optString("kind")
                val title = item.optString("title")
                val asset = item.optString("asset_uri")
                if (kind == "font") {
                    lookList.addView(listRow("🔤", title, "Fonte de perfil") {
                        if (asset.startsWith("https://", ignoreCase = true)) {
                            downloadCommunityFont(item.optString("slug"), asset)
                        } else Toast.makeText(this, "A fonte precisa ter um arquivo HTTPS associado.", Toast.LENGTH_SHORT).show()
                    })
                } else if (kind == "accessory" && asset.isNotBlank()) {
                    lookList.addView(listRow("🎀", title, "Aplicar acessório ao Bombi") {
                        prefs.edit().putString("texture_accessory", asset).apply()
                        sendBroadcast(Intent(ACTION_TEXTURE_CHANGED).setPackage(packageName).putExtra(EXTRA_TEXTURE_KIND, "accessory").putExtra(EXTRA_TEXTURE_URI, asset))
                        Toast.makeText(this, "Acessório aplicado.", Toast.LENGTH_SHORT).show()
                    })
                }
            }
            if (lookList.childCount == 0) lookList.addView(txt("Ainda não há fontes ou acessórios publicados.", 12.5f, GlassUi.muted))
        }
        root.addView(communityLooks, lp(MATCH, WRAP, top = 14))


        val png = card()
        png.addView(txt("ACESSÓRIOS PNG", 11.5f, GlassUi.accent, 700, 0.08f))
        png.addView(txt("Adicione uma coroa ou outro PNG transparente por cima do Bombi.", 13f, GlassUi.muted), lp(MATCH, WRAP, top = 6))
        png.addView(listRow("👑", "Escolher acessório PNG", "Importar da galeria") { chooseAccessory() })
        png.addView(divider(54))
        png.addView(listRow("↕️", "Ajustar acessório", "Mudar posição e tamanho") { adjustAccessory() })
        png.addView(divider(54))
        png.addView(listRow("✕", "Remover acessório", "Retirar o PNG atual") {
            prefs.edit().remove("texture_accessory").apply()
            sendBroadcast(Intent(ACTION_TEXTURE_CHANGED).setPackage(packageName).putExtra(EXTRA_TEXTURE_KIND, "accessory").putExtra(EXTRA_TEXTURE_REMOVE, true))
            Toast.makeText(this, "Acessório removido", Toast.LENGTH_SHORT).show()
        })
        root.addView(png, lp(MATCH, WRAP, top = 14))

        if (betaRole == "creator_admin") {
            val admin = card()
            admin.addView(chip("ACESSO ESPECIAL", GlassUi.accent))
            admin.addView(txt("Bombi Creator Studio", 19f, GlassUi.ink, 700), lp(MATCH, WRAP, top = 10))
            admin.addView(txt("Gerencie molduras, fontes e acessórios do catálogo oficial.", 13f, GlassUi.muted), lp(MATCH, WRAP, top = 5))
            admin.addView(btn("Abrir painel de criação  →", Look.PRIMARY) { go(10) }, lp(MATCH, WRAP, top = 14))
            root.addView(admin, lp(MATCH, WRAP, top = 16))
        }
        buildSocialSection(root)
    }

    private fun creatorRequest(payload: JSONObject, done: (JSONObject) -> Unit) {
        val token = betaSessionToken ?: return
        Thread {
            val result = try { betaRequest(payload.put("token", token)) }
            catch (_: Exception) { JSONObject().put("error", "Sem conexão com o servidor.") }
            runOnUiThread { if (!isFinishing && !isDestroyed) done(result) }
        }.start()
    }

    private fun publicCatalogRequest(done: (org.json.JSONArray) -> Unit) {
        val token = betaSessionToken ?: return
        Thread {
            val result = try { betaRequest(JSONObject().put("action", "catalog-public-list").put("token", token)) }
            catch (_: Exception) { JSONObject() }
            runOnUiThread { if (!isFinishing && !isDestroyed) done(result.optJSONArray("items") ?: org.json.JSONArray()) }
        }.start()
    }

    private fun buildCreatorPanel(root: LinearLayout) {
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(backButton { go(8) })
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(chip("CREATOR ADMIN", GlassUi.accent))
        root.addView(top, lp(MATCH, WRAP))
        root.addView(heading("Bombi Creator Studio", "Crie e organize os itens oficiais do Bombi Cat."), lp(MATCH, WRAP, top = 18))
        root.addView(txt("Gerencie molduras, fontes e acessórios. Defina nome, descrição, arquivo, ordem e publicação.", 13f, GlassUi.muted), lp(MATCH, WRAP, top = 8))
        root.addView(btn("＋ Criar nova moldura", Look.PRIMARY) { showCatalogEditor("frame", null) }, lp(MATCH, WRAP, top = 18))
        root.addView(btn("＋ Criar nova fonte", Look.GLASS) { showCatalogEditor("font", null) }, lp(MATCH, WRAP, top = 8))
        root.addView(btn("＋ Cadastrar acessório", Look.GLASS) { showCatalogEditor("accessory", null) }, lp(MATCH, WRAP, top = 8))
        val listing = card()
        listing.addView(txt("CATÁLOGO OFICIAL", 11.5f, GlassUi.accent, 700, 0.08f))
        val status = txt("Carregando itens...", 13f, GlassUi.muted)
        listing.addView(status, lp(MATCH, WRAP, top = 10))
        root.addView(listing, lp(MATCH, WRAP, top = 18))
        creatorRequest(JSONObject().put("action", "catalog-list")) { result ->
            val items = result.optJSONArray("items")
            if (items == null) { status.text = result.optString("error", "Não foi possível carregar o catálogo."); return@creatorRequest }
            creatorCatalog = items
            listing.removeView(status)
            if (items.length() == 0) listing.addView(txt("Nenhum item cadastrado ainda. Use os botões acima para criar o primeiro.", 13f, GlassUi.muted), lp(MATCH, WRAP, top = 10))
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val id = item.optString("id"); val kind = item.optString("kind"); val title = item.optString("title")
                val published = item.optBoolean("is_published")
                listing.addView(divider(0), lp(MATCH, 1, top = 10, bottom = 10))
                val symbol = if (kind == "frame") "🖼️" else if (kind == "font") "🔤" else "👑"
                listing.addView(txt(symbol + "  " + title, 15f, GlassUi.ink, 700))
                val state = if (published) "PUBLICADO" else "RASCUNHO"
                listing.addView(txt(kind.uppercase() + " • " + state + " • ordem " + item.optInt("sort_order"), 11.5f, GlassUi.muted), lp(MATCH, WRAP, top = 4))
                val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                actions.addView(btn("Editar", Look.GLASS) { showCatalogEditor(kind, item) }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = dp(5) })
                actions.addView(btn("Excluir", Look.GLASS) {
                    android.app.AlertDialog.Builder(this@MainActivity).setTitle("Excluir item?").setMessage("O item " + title + " será removido do catálogo.")
                        .setNegativeButton("Cancelar", null).setPositiveButton("Excluir") { _, _ ->
                            creatorRequest(JSONObject().put("action", "catalog-delete").put("id", id)) { response ->
                                Toast.makeText(this@MainActivity, if (response.optBoolean("ok")) "Item excluído." else response.optString("error", "Falha ao excluir."), Toast.LENGTH_SHORT).show()
                                render(animate = false)
                            }
                        }.show()
                }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(5) })
                listing.addView(actions, lp(MATCH, WRAP, top = 8))
            }
        }
    }

    private fun showCatalogEditor(kind: String, existing: JSONObject?) {
        if (betaRole != "creator_admin") { Toast.makeText(this, "Acesso restrito ao Creator Admin.", Toast.LENGTH_SHORT).show(); return }
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(8), dp(18), dp(4)) }
        fun field(hintText: String, initial: String = "", multi: Boolean = false): EditText {
            val input = EditText(this).apply {
                hint = hintText; setText(initial); textSize = 14f; setTextColor(GlassUi.ink); setHintTextColor(GlassUi.muted)
                background = GlassUi.glass(context, 14f, strong = true); setPadding(dp(12), dp(10), dp(12), dp(10))
                if (multi) { minLines = 2; maxLines = 3 } else setSingleLine(true)
            }
            panel.addView(input, lp(MATCH, WRAP, top = 7)); return input
        }
        val slug = field("Identificador único (ex.: moldura_neon)", existing?.optString("slug") ?: "")
        val title = field("Nome que aparecerá no app", existing?.optString("title") ?: "")
        val description = field("Descrição", existing?.optString("description") ?: "", true)
        val asset = field("URI do arquivo/asset (opcional)", existing?.optString("asset_uri") ?: "")
        val order = field("Ordem de exibição", (existing?.optInt("sort_order") ?: 0).toString())
        val published = CheckBox(this).apply { text = "Publicar item"; setTextColor(GlassUi.ink); isChecked = existing?.optBoolean("is_published") ?: false }
        panel.addView(published, lp(MATCH, WRAP, top = 8))
        val typeLabel = when (kind) { "frame" -> "MOLDURA"; "font" -> "FONTE"; else -> "ACESSÓRIO" }
        val dialog = android.app.AlertDialog.Builder(this).setTitle(if (existing == null) "Criar " + typeLabel else "Editar " + typeLabel)
            .setView(panel).setNegativeButton("Cancelar", null).setPositiveButton("Salvar", null).create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val slugValue = slug.text.toString().trim().lowercase(); val titleValue = title.text.toString().trim()
                if (!slugValue.matches(Regex("[a-z0-9_-]{3,48}")) || titleValue.isBlank()) { Toast.makeText(this, "Preencha um identificador válido e um nome.", Toast.LENGTH_SHORT).show(); return@setOnClickListener }
                val payload = JSONObject().put("action", "catalog-save").put("kind", kind).put("slug", slugValue).put("title", titleValue)
                    .put("description", description.text.toString()).put("asset_uri", asset.text.toString())
                    .put("sort_order", order.text.toString().toIntOrNull() ?: 0).put("is_published", published.isChecked)
                creatorRequest(payload) { response ->
                    val ok = response.optJSONObject("item") != null
                    Toast.makeText(this, if (ok) "Item salvo no catálogo." else response.optString("error", "Não foi possível salvar."), Toast.LENGTH_LONG).show()
                    if (ok) { dialog.dismiss(); render(animate = false) }
                }
            }
        }
        dialog.show()
    }
    private fun loadCachedCommunityFont() {
        val slug = prefs.getString("profile_font", null) ?: return
        val file = java.io.File(filesDir, "bombi_font_${slug}.bin")
        if (file.isFile && file.length() in 1..5_242_880L) {
            profileTypeface = runCatching { android.graphics.Typeface.createFromFile(file) }.getOrNull()
        }
    }

    private fun downloadCommunityFont(slug: String, assetUrl: String) {
        if (!slug.matches(Regex("[a-zA-Z0-9_-]{1,48}"))) {
            Toast.makeText(this, "Identificador da fonte inválido.", Toast.LENGTH_SHORT).show()
            return
        }
        val parsed = runCatching { Uri.parse(assetUrl) }.getOrNull()
        if (parsed?.scheme != "https" || parsed.host.isNullOrBlank()) {
            Toast.makeText(this, "Endereço da fonte inválido.", Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(this, "Baixando fonte…", Toast.LENGTH_SHORT).show()
        Thread {
            val file = java.io.File(filesDir, "bombi_font_${slug}.bin")
            val loaded = try {
                val connection = (URL(assetUrl).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 12000
                    readTimeout = 20000
                }
                try {
                    if (connection.responseCode !in 200..299) throw IllegalStateException("Servidor da fonte respondeu ${connection.responseCode}.")
                    if (connection.contentLength > 5_242_880) throw IllegalStateException("O arquivo da fonte excede 5 MB.")
                    var total = 0L
                    connection.inputStream.use { input ->
                        java.io.FileOutputStream(file).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                total += count
                                if (total > 5_242_880L) throw IllegalStateException("O arquivo da fonte excede 5 MB.")
                                output.write(buffer, 0, count)
                            }
                        }
                    }
                    if (total == 0L) throw IllegalStateException("O arquivo da fonte está vazio.")
                    android.graphics.Typeface.createFromFile(file)
                } finally {
                    connection.disconnect()
                }
            } catch (error: Exception) {
                file.delete()
                throw error
            }
            runOnUiThread {
                profileTypeface = loaded
                prefs.edit().putString("profile_font", slug).putString("profile_font_uri", assetUrl).apply()
                Toast.makeText(this, "Fonte aplicada ao Bombi.", Toast.LENGTH_SHORT).show()
                refresh()
            }
        }.apply {
            uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, error ->
                runOnUiThread {
                    Toast.makeText(this@MainActivity, error.message ?: "Não foi possível carregar a fonte.", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun buildSocialSection(root: LinearLayout) {
        val panel = card()
        panel.addView(txt("COMUNIDADE BOMBI", 11.5f, GlassUi.accent, 700, 0.08f))
        panel.addView(txt("Seu espaço social: encontre pessoas, envie solicitações de amizade, compartilhe publicações e interaja com o feed.", 12.5f, GlassUi.muted, 400, 0f, 3), lp(MATCH, WRAP, top = 6))
        panel.addView(txt("DESCOBRIR PESSOAS", 11f, GlassUi.accent, 700), lp(MATCH, WRAP, top = 14))
        val username = EditText(this).apply { hint="Nome de usuário da pessoa"; setSingleLine(true); textSize=14f; setTextColor(GlassUi.ink); setHintTextColor(GlassUi.muted); background=GlassUi.glass(context,14f,strong=true); setPadding(dp(12),dp(10),dp(12),dp(10)) }
        panel.addView(username,lp(MATCH,WRAP,top=12))
        panel.addView(btn("Encontrar perfil", Look.PRIMARY) {
            val value = username.text.toString().trim().removePrefix("@")
            if (value.isBlank()) { username.error = "Digite um usuário"; return@btn }
            accountRequest("public_profile", JSONObject().put("username", value)) { result ->
                val profile = result.optJSONObject("profile")
                if (profile == null) Toast.makeText(this, result.optString("error", "Perfil não encontrado."), Toast.LENGTH_SHORT).show()
                else showPublicProfile(profile)
            }
        }, lp(MATCH, WRAP, top = 7))
        panel.addView(btn("Enviar solicitação de amizade",Look.GLASS){
            val value=username.text.toString().trim()
            if(value.isBlank()) username.error="Digite o usuário" else accountRequest("friend_add",JSONObject().put("username",value)){result->
                val status=result.optString("status")
                val message=when(status){"pending"->"Solicitação enviada.";"incoming"->"Essa pessoa já solicitou amizade.";"accepted"->"Vocês já são amigos.";else->result.optString("error","Não foi possível enviar.")}
                Toast.makeText(this,message,Toast.LENGTH_LONG).show()
            }
        },lp(MATCH,WRAP,top=8))
        val requestsBox=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        panel.addView(txt("SOLICITAÇÕES RECEBIDAS",11f,GlassUi.accent,700),lp(MATCH,WRAP,top=18))
        panel.addView(requestsBox,lp(MATCH,WRAP,top=6))
        accountRequest("friend_requests"){result->
            requestsBox.removeAllViews()
            val items=result.optJSONArray("requests") ?: org.json.JSONArray()
            if(items.length()==0) requestsBox.addView(txt("Nenhuma solicitação no momento.",12.5f,GlassUi.muted))
            for(i in 0 until items.length()){
                val item=items.optJSONObject(i) ?: continue
                requestsBox.addView(txt(item.optString("name")+"  @"+item.optString("username"),14f,GlassUi.ink,600))
                val actions=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
                actions.addView(btn("Aceitar",Look.SUCCESS){accountRequest("friend_respond",JSONObject().put("request_id",item.optString("id")).put("accept",true)){refresh()}},lp(0,WRAP,end=5).also{it.weight=1f})
                actions.addView(btn("Recusar",Look.GLASS){accountRequest("friend_respond",JSONObject().put("request_id",item.optString("id")).put("accept",false)){refresh()}},lp(0,WRAP,start=5).also{it.weight=1f})
                requestsBox.addView(actions,lp(MATCH,WRAP,top=6,bottom=8))
            }
        }
        val friendsBox=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        panel.addView(txt("SEUS AMIGOS",11f,GlassUi.accent,700),lp(MATCH,WRAP,top=18))
        panel.addView(friendsBox,lp(MATCH,WRAP,top=6))
        accountRequest("friends"){result->
            friendsBox.removeAllViews()
            val items=result.optJSONArray("friends") ?: org.json.JSONArray()
            if(items.length()==0) friendsBox.addView(txt("Você ainda não tem amigos.",12.5f,GlassUi.muted))
            for(i in 0 until items.length()){
                val item=items.optJSONObject(i) ?: continue
                val row=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
                row.addView(txt(item.optString("name")+"  @"+item.optString("username"),13.5f,GlassUi.ink,600),LinearLayout.LayoutParams(0,WRAP,1f))
                row.addView(btn("Bloquear",Look.GLASS){
                    android.app.AlertDialog.Builder(this).setTitle("Bloquear conta?").setMessage("A pessoa será removida dos amigos e não verá suas publicações.").setNegativeButton("Cancelar",null).setPositiveButton("Bloquear"){_,_->accountRequest("block_user",JSONObject().put("username",item.optString("username"))){refresh()}}.show()
                })
                friendsBox.addView(row,lp(MATCH,WRAP,top=8))
            }
        }
        val postInput=EditText(this).apply{hint="Compartilhe algo com seus amigos (até 500 caracteres)";textSize=14f;setTextColor(GlassUi.ink);setHintTextColor(GlassUi.muted);minLines=2;maxLines=4;background=GlassUi.glass(context,14f,strong=true);setPadding(dp(12),dp(10),dp(12),dp(10));filters=arrayOf(android.text.InputFilter.LengthFilter(500))}
        panel.addView(txt("NOVA PUBLICAÇÃO",11f,GlassUi.accent,700),lp(MATCH,WRAP,top=18))
        panel.addView(postInput,lp(MATCH,WRAP,top=6))
        panel.addView(btn("Publicar para meus amigos",Look.PRIMARY){
            val value=postInput.text.toString().trim()
            if(value.isBlank()) postInput.error="Escreva algo antes de publicar" else accountRequest("post_create",JSONObject().put("content",value)){result->
                if(result.has("post")){postInput.setText("");Toast.makeText(this,"Publicação criada.",Toast.LENGTH_SHORT).show();refresh()}else Toast.makeText(this,result.optString("error","Falha ao publicar."),Toast.LENGTH_LONG).show()
            }
        },lp(MATCH,WRAP,top=8))
        val feedBox=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        panel.addView(txt("PUBLICAÇÕES",11f,GlassUi.accent,700),lp(MATCH,WRAP,top=18))
        panel.addView(feedBox,lp(MATCH,WRAP,top=6))
        accountRequest("feed"){result->
            feedBox.removeAllViews()
            val items=result.optJSONArray("posts") ?: org.json.JSONArray()
            if(items.length()==0) feedBox.addView(txt("Ainda não há publicações. Adicione amigos para ver o feed.",12.5f,GlassUi.muted))
            for(i in 0 until items.length()){
                val post=items.optJSONObject(i) ?: continue
                val postCard=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(12),dp(12),dp(12),dp(12));background=GlassUi.glass(context,16f,strong=true)}
                postCard.addView(txt(post.optString("name")+"  @"+post.optString("username"),13f,GlassUi.ink,700))
                postCard.addView(txt(post.optString("content"),13.5f,GlassUi.ink,400,0f,4),lp(MATCH,WRAP,top=8))
                val socialActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                socialActions.addView(btn((if (post.optBoolean("liked")) "♥ Curtido" else "♡ Curtir") + "  " + post.optInt("likes"), Look.GLASS) {
                    accountRequest("post_like", JSONObject().put("post_id", post.optString("id"))) { result ->
                        if (result.has("liked")) refresh() else Toast.makeText(this, result.optString("error", "Não foi possível curtir."), Toast.LENGTH_SHORT).show()
                    }
                }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { rightMargin = dp(5) })
                socialActions.addView(btn("Comentários " + post.optInt("comments"), Look.GLASS) {
                    showPostComments(post)
                }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(5) })
                postCard.addView(socialActions, lp(MATCH, WRAP, top = 10))

                if(post.optString("username")!=aiProfile.optString("username")){
                    postCard.addView(btn("Denunciar conta",Look.GLASS){
                        val reason=EditText(this).apply{hint="Motivo da denúncia";setTextColor(GlassUi.ink)}
                        android.app.AlertDialog.Builder(this).setTitle("Denunciar conta").setView(reason).setNegativeButton("Cancelar",null).setPositiveButton("Enviar"){_,_->accountRequest("report_user",JSONObject().put("username",post.optString("username")).put("reason",reason.text.toString())){Toast.makeText(this,"Denúncia enviada para análise.",Toast.LENGTH_SHORT).show()}}.show()
                    },lp(MATCH,WRAP,top=8))
                }
                feedBox.addView(postCard,lp(MATCH,WRAP,top=8))
            }
        }
        root.addView(panel,lp(MATCH,WRAP,top=18))
    }
    private fun showPublicProfile(profile: JSONObject) {
        val username = profile.optString("username")
        val message = profile.optString("name") + "  @" + username + "\n\n" + profile.optString("bio") + "\n\n" + profile.optInt("post_count") + " publicações"
        val status = profile.optString("friend_status", "none")
        val dialog = android.app.AlertDialog.Builder(this).setTitle("Perfil Bombi").setMessage(message).setNegativeButton("Fechar", null)
        if (status == "none") dialog.setPositiveButton("Adicionar amigo") { _, _ ->
            accountRequest("friend_add", JSONObject().put("username", username)) { result ->
                Toast.makeText(this, result.optString("status", result.optString("error", "Solicitação enviada.")), Toast.LENGTH_LONG).show()
                refresh()
            }
        } else if (status == "pending") dialog.setPositiveButton("Solicitação enviada", null)
        else if (status == "accepted") dialog.setPositiveButton("Vocês são amigos", null)
        dialog.show()
    }

    private fun showPostComments(post: JSONObject) {
        val postId = post.optString("id")
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(4)) }
        val commentsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(commentsBox, lp(MATCH, WRAP))
        val input = EditText(this).apply {
            hint = "Escreva um comentário"
            textSize = 14f
            setTextColor(GlassUi.ink)
            minLines = 1
            maxLines = 3
            filters = arrayOf(android.text.InputFilter.LengthFilter(300))
        }
        panel.addView(input, lp(MATCH, WRAP, top = 10))
        fun loadComments() {
            accountRequest("post_comments", JSONObject().put("post_id", postId)) { result ->
                commentsBox.removeAllViews()
                val items = result.optJSONArray("comments") ?: org.json.JSONArray()
                if (items.length() == 0) commentsBox.addView(txt("Ainda não há comentários.", 12f, GlassUi.muted))
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    commentsBox.addView(txt(item.optString("name") + "  @" + item.optString("username"), 12f, GlassUi.accent, 700), lp(MATCH, WRAP, top = 8))
                    commentsBox.addView(txt(item.optString("content"), 13f, GlassUi.ink), lp(MATCH, WRAP, top = 2))
                }
            }
        }
        loadComments()
        val dialog = android.app.AlertDialog.Builder(this).setTitle("Comentários").setView(panel)
            .setNegativeButton("Fechar", null).setPositiveButton("Comentar", null).create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = input.text.toString().trim()
                if (value.isBlank()) { input.error = "Escreva um comentário"; return@setOnClickListener }
                accountRequest("post_comment", JSONObject().put("post_id", postId).put("content", value)) { result ->
                    if (result.optJSONObject("comment") != null) {
                        input.setText("")
                        loadComments()
                        Toast.makeText(this, "Comentário publicado.", Toast.LENGTH_SHORT).show()
                    } else Toast.makeText(this, result.optString("error", "Falha ao comentar."), Toast.LENGTH_SHORT).show()
                }
            }
        }
        dialog.show()
    }

    private fun buildDailyAllowance(root: LinearLayout) {
        root.addView(chip("SALDO DIÁRIO", GlassUi.accent))
        root.addView(heading("Seu saldo de mensagens", "Você recebe 10 mensagens por dia para conversar com a Bombi IA."),
            lp(MATCH, WRAP, top = 16))
        val balance = card(padding = 18)
        balance.addView(txt("MENSAGENS DISPONÍVEIS", 11.5f, GlassUi.accent, 800, 0.10f))
        balance.addView(txt("${aiProfile.optInt("messages", 0)}", 34f, GlassUi.ink, 800),
            lp(MATCH, WRAP, top = 8))
        balance.addView(txt("O limite é renovado automaticamente à meia-noite, no horário de Brasília. Mensagens não utilizadas não acumulam para o dia seguinte.",
            13f, GlassUi.muted, 500, 0f, 4), lp(MATCH, WRAP, top = 8))
        balance.addView(android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 10
            progress = aiProfile.optInt("messages", 0).coerceIn(0, 10)
            progressTintList = android.content.res.ColorStateList.valueOf(GlassUi.accent)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(GlassUi.accentLight)
        }, lp(MATCH, dp(6), top = 12))
        root.addView(balance, lp(MATCH, WRAP, top = 16))
        root.addView(btn("Atualizar saldo", Look.GLASS) {
            loadBombiProfile { profile -> aiProfile = profile; refresh() }
        }, lp(MATCH, WRAP, top = 12))
        root.addView(btn("Voltar à Bombi IA", Look.PRIMARY) { go(7) },
            lp(MATCH, WRAP, top = 8))
    }

    private fun sendAiMessage(message: String, onReply: (String) -> Unit) {
        if (betaSessionToken.isNullOrBlank()) {
            Toast.makeText(this, "Entre na sua conta beta para usar o Bombi AI.", Toast.LENGTH_LONG).show()
            return
        }
        aiBusy = true
        Thread {
            var reply = ""
            try {
                val connection = (URL("https://bezpwrwxbfooujnzpnhc.supabase.co/functions/v1/bombi-ai").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 60000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("apikey", BETA_PUBLISHABLE_KEY)
                    setRequestProperty("Authorization", "Bearer $betaSessionToken")
                }
                val history = org.json.JSONArray()
                aiHistory.takeLast(10).forEach { history.put(it) }
                val payload = JSONObject().put("message", message).put("history", history)
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                val statusCode = connection.responseCode
                val stream = if (statusCode in 200..299) connection.inputStream else connection.errorStream
                val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val result = JSONObject(response.ifBlank { "{}" })
                if (statusCode in 200..299) {
                    reply = result.optString("reply", "Não consegui montar uma resposta.")
                    if (result.has("messages")) aiProfile.put("messages", result.optInt("messages"))
                } else reply = result.optString("error", "Falha HTTP $statusCode ao conectar ao Bombi AI.")
                connection.disconnect()
            } catch (_: Exception) {
                reply = "Não consegui conectar agora. Confira sua internet e tente novamente."
            }
            runOnUiThread {
                aiBusy = false
                onReply(reply)
            }
        }.start()
    }

    private fun bindKeyboardHud(view: BombiKeyboardHudView) {
        keyboardHudView = view
        KeyCaptureService.additionalKeyStateListener = { code, down ->
            view.setKeyState(code, down)
        }
    }

    private fun buildHome(root: LinearLayout) {
        val hero = card(padding = 18, radius = 28f).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(GlassUi.accentDeep, GlassUi.accent, GlassUi.accentLight)
            ).apply { cornerRadius = dp(28).toFloat() }
            addView(txt("BOMBI • CHRISTMAS EDITION", 10.5f, Color.WHITE, 800, 0.14f))
            addView(txt("Seu espaço. Seu Bombi. Sua experiência.", 22f, Color.WHITE, 800, -0.02f, 3),
                lp(MATCH, WRAP, top = 8))
            addView(txt("Acesse seu companheiro, personalize a interface e acompanhe sua comunidade.", 13f,
                Color.argb(235, 255, 255, 255), 500, 0f, 4), lp(MATCH, WRAP, top = 7))
            addView(txt("Neve, detalhes festivos e identidade Glass.", 11.5f,
                Color.argb(215, 255, 255, 255), 600), lp(MATCH, WRAP, top = 12))
        }
        root.addView(hero, lp(MATCH, WRAP, top = 14))
        root.addView(stage(listOf(R.drawable.bombi_scene), "Bombi Cat", 188, "BOMBI CAT MOBILE"),
            lp(MATCH, WRAP, top = 14))

        val controls = card()
        controls.addView(txt("SEU COMPANHEIRO", 11.5f, GlassUi.accent, 800, 0.10f))
        controls.addView(btn("Ligar Bombi", Look.PRIMARY) { enableOverlayAndStart() },
            lp(MATCH, WRAP, top = 12))
        val controlRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        controlRow.addView(btn("Configurar", Look.GLASS) { go(0) },
            lp(0, WRAP, end = 5).also { it.weight = 1f })
        controlRow.addView(btn("Desligar Bombi", Look.GLASS) {
            stopService(Intent(this@MainActivity, OverlayService::class.java))
            Toast.makeText(this@MainActivity, "Bombi desligado", Toast.LENGTH_SHORT).show()
        }, lp(0, WRAP, start = 5).also { it.weight = 1f })
        controls.addView(controlRow, lp(MATCH, WRAP, top = 9))
        root.addView(controls, lp(MATCH, WRAP, top = 14))

        val keystrokes = card()
        keystrokes.addView(txt("KEYSTROKES", 11.5f, GlassUi.accent, 800, 0.10f))
        keystrokes.addView(txt("Teclas físicas destacadas em tempo real. O Bombi não consome seus comandos.",
            12.5f, GlassUi.muted, 500, 0f, 3), lp(MATCH, WRAP, top = 5))
        val keyboardHud = BombiKeyboardHudView(this)
        bindKeyboardHud(keyboardHud)
        keystrokes.addView(keyboardHud, lp(MATCH, dp(150), top = 12))
        root.addView(keystrokes, lp(MATCH, WRAP, top = 14))

        val shortcuts = card()
        shortcuts.addView(txt("EXPLORE O BOMBI", 11.5f, GlassUi.accent, 800, 0.10f))
        shortcuts.addView(btn("🤖 Bombi IA", Look.GLASS) { go(7) }, lp(MATCH, WRAP, top = 10))
        shortcuts.addView(btn("👤 Perfil e comunidade", Look.GLASS) {
            openCommunityPage(8)
        }, lp(MATCH, WRAP, top = 8))
        shortcuts.addView(btn("🛍 Loja de temas", Look.GLASS) { go(13) }, lp(MATCH, WRAP, top = 8))
        shortcuts.addView(btn("🏆 Minhas conquistas", Look.GLASS) { go(14) }, lp(MATCH, WRAP, top = 8))
        shortcuts.addView(btn("🎀 Tutorial da roupa do Bombi", Look.GLASS) { go(15) }, lp(MATCH, WRAP, top = 8))
        shortcuts.addView(btn(if (prefs.getBoolean("music_enabled", true)) "Desativar música" else "Ativar música", Look.GLASS) {
            val enabled = !prefs.getBoolean("music_enabled", true)
            prefs.edit().putBoolean("music_enabled", enabled).apply()
            bombiMusic.setEnabled(enabled)
            if (enabled) bombiMusic.playForScreen(screen)
            refresh()
        }, lp(MATCH, WRAP, top = 8))
        shortcuts.addView(txt("Trilhas lo-fi: Music by Purrple Cat • licença CC BY 4.0.",
            11f, GlassUi.muted, 500, 0f, 2), lp(MATCH, WRAP, top = 10))
        root.addView(shortcuts, lp(MATCH, WRAP, top = 14))
        root.addView(txt("Bombi Cat Mobile • projeto independente", 11.5f, GlassUi.muted).apply {
            gravity = Gravity.CENTER
        }, lp(MATCH, WRAP, top = 24, bottom = 12))
    }

    private fun buildDesktopHome(root: LinearLayout) {
        root.addView(chip("BOMBI CAT  •  DESKTOP WORKSPACE", GlassUi.accent), lp(WRAP, WRAP, top = 8))
        val hero = card(padding = 20, radius = 30f).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(GlassUi.accentDeep, GlassUi.accent, GlassUi.accentLight)
            ).apply { cornerRadius = dp(30).toFloat() }
            addView(txt("BOMBI CAT MOBILE", 11f, Color.WHITE, 800, 0.14f))
            addView(txt("Seu espaço de trabalho com o Bombi.", 25f, Color.WHITE, 800, -0.02f, 3), lp(MATCH, WRAP, top = 8))
            addView(txt("Interface ampla, atalhos rápidos e personalização em um só lugar.",
                13.5f, Color.argb(238,255,255,255), 500, 0f, 3), lp(MATCH, WRAP, top = 8))
        }
        root.addView(hero, lp(MATCH, WRAP, top = 14))

        val columns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
        }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val right = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        left.addView(stage(listOf(R.drawable.bombi_scene), "Bombi Cat", 210, "BOMBI CAT MOBILE"),
            lp(MATCH, WRAP, top = 12))
        val controls = card()
        controls.addView(txt("CONTROLE DO COMPANHEIRO", 11.5f, GlassUi.accent, 800, 0.10f))
        controls.addView(btn("Ligar Bombi", Look.PRIMARY) { enableOverlayAndStart() }, lp(MATCH, WRAP, top = 12))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(btn("Configurar", Look.GLASS) { go(0) }, lp(0, WRAP, end = 5).also { it.weight = 1f })
        row.addView(btn("Desligar", Look.GLASS) {
            stopService(Intent(this@MainActivity, OverlayService::class.java))
            Toast.makeText(this@MainActivity, "Bombi desligado", Toast.LENGTH_SHORT).show()
        }, lp(0, WRAP, start = 5).also { it.weight = 1f })
        controls.addView(row, lp(MATCH, WRAP, top = 8))
        left.addView(controls, lp(MATCH, WRAP, top = 12))

        val keystrokes = card()
        keystrokes.addView(txt("KEYSTROKES", 11.5f, GlassUi.accent, 800, 0.10f))
        keystrokes.addView(txt("Visualização das teclas físicas em tempo real.", 12.5f, GlassUi.muted, 500),
            lp(MATCH, WRAP, top = 5))
        val keyboardHud = BombiKeyboardHudView(this)
        bindKeyboardHud(keyboardHud)
        keystrokes.addView(keyboardHud, lp(MATCH, dp(166), top = 12))
        right.addView(keystrokes, lp(MATCH, WRAP, top = 12))

        val shortcuts = card()
        shortcuts.addView(txt("ACESSO RÁPIDO", 11.5f, GlassUi.accent, 800, 0.10f))
        shortcuts.addView(btn("Bombi IA", Look.GLASS) { openCommunityPage(7) }, lp(MATCH, WRAP, top = 10))
        shortcuts.addView(btn("Perfil e comunidade", Look.GLASS) {
            openCommunityPage(8)
        }, lp(MATCH, WRAP, top = 8))
        shortcuts.addView(btn("Loja de temas", Look.GLASS) { go(13) }, lp(MATCH, WRAP, top = 8))
        shortcuts.addView(btn("🏆 Conquistas", Look.GLASS) { go(14) }, lp(MATCH, WRAP, top = 8))
        shortcuts.addView(btn("Tutorial da roupa do Bombi", Look.GLASS) { go(15) }, lp(MATCH, WRAP, top = 8))
        shortcuts.addView(btn("Personalização", Look.GLASS) { go(12) }, lp(MATCH, WRAP, top = 8))
        shortcuts.addView(btn(if (prefs.getBoolean("music_enabled", true)) "♫ Música ativada" else "♫ Música desativada", Look.GLASS) {
            val enabled = !prefs.getBoolean("music_enabled", true)
            prefs.edit().putBoolean("music_enabled", enabled).apply()
            bombiMusic.setEnabled(enabled)
            if (enabled) bombiMusic.playForScreen(screen)
            refresh()
        }, lp(MATCH, WRAP, top = 8))
        right.addView(shortcuts, lp(MATCH, WRAP, top = 12))

        columns.addView(left, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = dp(8) })
        columns.addView(right, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginStart = dp(8) })
        root.addView(columns, lp(MATCH, WRAP, top = 6))
        root.addView(txt("Bombi Cat Mobile  •  Desktop Workspace", 11.5f, GlassUi.muted).apply {
            gravity = Gravity.CENTER
        }, lp(MATCH, WRAP, top = 22, bottom = 12))
    }

    private fun buildOutfitTutorial(root: LinearLayout) {
        root.addView(chip("GUIA DE PERSONALIZAÇÃO", GlassUi.accent))
        root.addView(heading("Como vestir o Bombi", "Um passo a passo para escolher, visualizar e aplicar os itens disponíveis."),
            lp(MATCH, WRAP, top = 16))
        root.addView(stage(listOf(R.drawable.bombi_character), "Bombi pronto para personalizar", 178, "A aparência do personagem é preservada."),
            lp(MATCH, WRAP, top = 18))

        val steps = listOf(
            Triple("01", "Abra Perfil e comunidade", "Entre no perfil e role até a área de personalização. O tutorial também pode ser aberto pelo atalho Tutorial da roupa no Desktop."),
            Triple("02", "Identifique o item correto", "Os itens de personagem identificados como XK01 em diante são referências do personagem, não acessórios. OV14 e OV15 são acessórios e devem ser tratados como camadas PNG independentes."),
            Triple("03", "Escolha um overlay", "Em Acessórios da comunidade, selecione um item publicado. Para um arquivo próprio, abra Acessórios PNG e escolha uma imagem PNG com transparência."),
            Triple("04", "Ajuste a camada", "Use Ajustar acessório para mudar posição e tamanho do overlay. A camada é aplicada separadamente e não substitui o personagem."),
            Triple("05", "Confira e remova quando quiser", "Verifique o resultado no Bombi. Use Remover acessório para retirar somente o overlay, mantendo os sprites, movimentos e animações originais.")
        )
        steps.forEachIndexed { index, (number, title, description) ->
            val item = card()
            val header = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val symbol = when (index) { 0 -> "◉"; 1 -> "◇"; 2 -> "＋"; 3 -> "↕"; else -> "✓" }
            header.addView(iconTile(symbol, 42), LinearLayout.LayoutParams(dp(42), dp(42)).apply {
                rightMargin = dp(12)
            })
            val titleBlock = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(txt("ETAPA $number", 10f, GlassUi.accent, 800, 0.10f))
                addView(txt(title, 16f, GlassUi.ink, 800), lp(MATCH, WRAP, top = 3))
            }
            header.addView(titleBlock, LinearLayout.LayoutParams(0, WRAP, 1f))
            item.addView(header)
            item.addView(txt(description, 13f, GlassUi.muted, 500, 0f, 4), lp(MATCH, WRAP, top = 10))
            root.addView(item, lp(MATCH, WRAP, top = 10))
        }
        val note = card()
        note.addView(txt("IMPORTANTE", 11f, GlassUi.accent, 800, 0.10f))
        note.addView(txt("Os overlays são camadas independentes: não alteram sprites, movimentos, animações, rastreamento do mouse nem captura do teclado.",
            13f, GlassUi.inkSoft, 500, 0f, 4), lp(MATCH, WRAP, top = 6))
        root.addView(note, lp(MATCH, WRAP, top = 12))

        val practice = card()
        practice.addView(txt("PRÁTICA GUIADA", 11.5f, GlassUi.accent, 800, 0.10f))
        practice.addView(txt("Faça a personalização sem sair do tutorial. As ações abaixo mexem somente na camada de acessório.",
            12.5f, GlassUi.muted, 500, 0f, 3), lp(MATCH, WRAP, top = 6))
        practice.addView(btn("＋ Escolher overlay PNG", Look.PRIMARY) { chooseAccessory() },
            lp(MATCH, WRAP, top = 12))
        practice.addView(btn("↕ Ajustar overlay atual", Look.GLASS) { adjustAccessory() },
            lp(MATCH, WRAP, top = 8))
        practice.addView(btn("✕ Remover somente o overlay", Look.GLASS) {
            prefs.edit().remove("texture_accessory").apply()
            sendBroadcast(Intent(ACTION_TEXTURE_CHANGED).setPackage(packageName)
                .putExtra(EXTRA_TEXTURE_KIND, "accessory"))
            Toast.makeText(this, "Overlay removido; personagem preservado.", Toast.LENGTH_SHORT).show()
        }, lp(MATCH, WRAP, top = 8))
        practice.addView(btn("Abrir perfil e catálogo", Look.GLASS) { openCommunityPage(8) },
            lp(MATCH, WRAP, top = 8))
        root.addView(practice, lp(MATCH, WRAP, top = 12))

        root.addView(txt("Dica: use PNG com fundo transparente. OV14 e OV15 são acessórios independentes; XK01 em diante identifica referências do personagem, não acessórios. A camada pode ser removida sem alterar os sprites originais.",
            12f, GlassUi.muted, 500, 0f, 4), lp(MATCH, WRAP, top = 10))
        root.addView(btn("Voltar ao início", Look.GLASS) { go(6) }, lp(MATCH, WRAP, top = 8))
    }

    /**
     * Tutorial guiado que vem logo depois do Shizuku e também pode ser revisto
     * pelo item Personalização no Desktop.
     */
    private fun buildPersonalizationTutorial(root: LinearLayout, fromOnboarding: Boolean) {
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(backButton { if (fromOnboarding) go(4) else go(6) },
            LinearLayout.LayoutParams(dp(44), dp(44)))
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        root.addView(top, lp(MATCH, WRAP))
        root.addView(chip(if (fromOnboarding) "ETAPA 5 DE 6 • PERSONALIZAÇÃO" else "GUIA DE PERSONALIZAÇÃO", GlassUi.accent),
            lp(WRAP, WRAP, top = 14))
        root.addView(heading("Aprenda a usar cada opção",
            "Veja como controlar a janela flutuante, ajustar o tamanho e personalizar o Bombi com overlays. Você pode voltar a este guia quando quiser."),
            lp(MATCH, WRAP, top = 14))
        if (fromOnboarding) addStepProgress(root)
        root.addView(stage(listOf(R.drawable.bombi_scene), "Bombi: janela e personalização", 150,
            "A aparência e os movimentos originais são preservados."), lp(MATCH, WRAP, top = 16))

        val window = card()
        window.addView(txt("01 • JANELA DO BOMBI", 11.5f, GlassUi.accent, 800, 0.10f))
        window.addView(txt("A barra flutuante aparece junto do personagem. Use os controles dela para organizar a janela sem sair do aplicativo que estiver usando.",
            13.5f, GlassUi.muted, 500, 0f, 4), lp(MATCH, WRAP, top = 8))
        window.addView(featureRow("↕", "Mover", "Toque em “Mover” e arraste a barra para reposicionar a janela."), lp(MATCH, WRAP, top = 12))
        window.addView(featureRow("＋", "Tamanho da janela", "Use − para diminuir e + para aumentar o tamanho do Bombi."), lp(MATCH, WRAP, top = 12))
        window.addView(featureRow("▣", "Compacto", "Recolha o painel para deixar os controles essenciais à mão."), lp(MATCH, WRAP, top = 12))
        window.addView(featureRow("☰", "Opções", "Abra o painel para encontrar as opções do personagem, acessórios e ajustes disponíveis."), lp(MATCH, WRAP, top = 12))
        root.addView(window, lp(MATCH, WRAP, top = 12))

        val overlays = card()
        overlays.addView(txt("02 • OVERLAYS E ACESSÓRIOS", 11.5f, GlassUi.accent, 800, 0.10f))
        overlays.addView(txt("Um overlay é uma camada visual independente por cima do personagem. Use uma imagem PNG com transparência para adicionar um acessório.",
            13.5f, GlassUi.muted, 500, 0f, 4), lp(MATCH, WRAP, top = 8))
        overlays.addView(featureRow("＋", "Escolher overlay PNG", "Importe uma imagem da galeria para usar como acessório."), lp(MATCH, WRAP, top = 12))
        overlays.addView(featureRow("↔", "Ajustar posição e tamanho", "Reposicione e redimensione somente a camada do acessório."), lp(MATCH, WRAP, top = 12))
        overlays.addView(featureRow("✕", "Remover overlay", "Retire o acessório sem remover nem substituir o personagem."), lp(MATCH, WRAP, top = 12))
        overlays.addView(btn("Escolher um overlay PNG", Look.PRIMARY) { chooseAccessory() }, lp(MATCH, WRAP, top = 14))
        overlays.addView(btn("Ajustar overlay atual", Look.GLASS) { adjustAccessory() }, lp(MATCH, WRAP, top = 8))
        root.addView(overlays, lp(MATCH, WRAP, top = 12))

        val note = card()
        note.addView(txt("O QUE NÃO MUDA", 11.5f, GlassUi.accent, 800, 0.10f))
        note.addView(txt("Esses ajustes não alteram os sprites, a aparência base, as animações, o movimento das patas, o rastreamento do mouse nem a captura do teclado.",
            13f, GlassUi.inkSoft, 500, 0f, 4), lp(MATCH, WRAP, top = 7))
        root.addView(note, lp(MATCH, WRAP, top = 12))

        if (fromOnboarding) {
            root.addView(btn("Continuar para a revisão final  →", Look.PRIMARY) { go(5) },
                lp(MATCH, WRAP, top = 14, bottom = 12))
        } else {
            root.addView(btn("Voltar ao início", Look.GLASS) { go(6) },
                lp(MATCH, WRAP, top = 14, bottom = 12))
        }
    }

    private fun buildDesktopSettingsPage(root: LinearLayout) {
        root.addView(chip("CONFIGURAÇÕES", GlassUi.accent))
        root.addView(heading("Configurações", "Controles gerais do aplicativo e do Bombi."), lp(MATCH, WRAP, top = 16))
        val service = card()
        service.addView(txt("CONTROLE DO BOMBI", 11.5f, GlassUi.accent, 700, 0.08f))
        service.addView(txt("Ligue ou desligue a janela do personagem sem alterar seus movimentos ou animações.", 13f, GlassUi.muted), lp(MATCH, WRAP, top = 8))
        service.addView(btn("🐾  Ligar Bombi", Look.PRIMARY) { enableOverlayAndStart() }, lp(MATCH, WRAP, top = 14))
        service.addView(btn("Desligar Bombi", Look.GLASS) {
            stopService(Intent(this, OverlayService::class.java))
            Toast.makeText(this, "Bombi desligado", Toast.LENGTH_SHORT).show()
        }, lp(MATCH, WRAP, top = 8))
        root.addView(service, lp(MATCH, WRAP, top = 18))
        val permissions = card()
        permissions.addView(txt("PERMISSÕES E SERVIÇOS", 11.5f, GlassUi.accent, 700, 0.08f))
        permissions.addView(txt("Abra a configuração do Shizuku pelo fluxo já existente no aplicativo.", 13f, GlassUi.muted), lp(MATCH, WRAP, top = 8))
        permissions.addView(btn("Configurar Shizuku", Look.GLASS) { configureShizuku() }, lp(MATCH, WRAP, top = 12))
        root.addView(permissions, lp(MATCH, WRAP, top = 14))
        val audio = card()
        audio.addView(txt("MÚSICA POR SEÇÃO", 11.5f, GlassUi.accent, 700, 0.08f))
        audio.addView(txt("Lo-fi de Purrple Cat, transmitido pela internet. As faixas mudam conforme a seção do aplicativo.", 13f, GlassUi.muted), lp(MATCH, WRAP, top = 7))
        val musicStatus = txt("Preparando reprodução…", 12f, GlassUi.muted, 600)
        musicStatusLabel = musicStatus
        audio.addView(musicStatus, lp(MATCH, WRAP, top = 8))
        if (::bombiMusic.isInitialized) {
            bombiMusic.onStatusChanged = { message ->
                runOnUiThread {
                    musicStatusLabel?.text = message
                    musicStatusLabel?.setTextColor(
                        if (message.startsWith("Tocando")) GlassUi.success
                        else if (message.startsWith("Não foi possível") || message.startsWith("Falha")) GlassUi.warning
                        else GlassUi.muted
                    )
                }
            }
            musicStatus.text = "Faixa: ${bombiMusic.currentTrackTitle}"
        }
        audio.addView(txt("Crédito: Music by Purrple Cat • CC BY 4.0.", 11.5f, GlassUi.muted), lp(MATCH, WRAP, top = 6))
        audio.addView(btn(if (prefs.getBoolean("music_enabled", true)) "♫ Música ativada" else "♫ Música desativada", Look.GLASS) {
            val enabled = !prefs.getBoolean("music_enabled", true)
            prefs.edit().putBoolean("music_enabled", enabled).apply()
            bombiMusic.setEnabled(enabled)
            if (enabled) bombiMusic.playForScreen(screen)
            refresh()
        }, lp(MATCH, WRAP, top = 10))
        root.addView(audio, lp(MATCH, WRAP, top = 14))
    }

    private fun applyBombiTheme() {
        val theme = prefs.getString("bombi_ui_theme", "aurora") ?: "aurora"
        val dark = theme == "midnight" || theme == "graphite"
        // Cada tema controla o fundo, tipografia, acentos, estados e superfícies Glass.
        val palette = when (theme) {
            "lavender" -> intArrayOf(
                Color.rgb(244,238,255), Color.rgb(224,214,255), Color.rgb(250,241,255),
                Color.rgb(51,37,75), Color.rgb(95,76,121), Color.rgb(139,122,157),
                Color.rgb(150,115,223), Color.rgb(196,168,255), Color.rgb(100,68,173),
                Color.rgb(66,155,130), Color.rgb(197,139,69), Color.rgb(170,136,230),
                Color.rgb(244,238,255), Color.rgb(252,249,255))
            "ocean" -> intArrayOf(
                Color.rgb(226,244,255), Color.rgb(205,230,250), Color.rgb(236,249,255),
                Color.rgb(24,59,84), Color.rgb(61,97,121), Color.rgb(109,138,158),
                Color.rgb(50,143,199), Color.rgb(142,211,242), Color.rgb(23,97,142),
                Color.rgb(39,156,136), Color.rgb(185,133,63), Color.rgb(120,142,207),
                Color.rgb(233,246,255), Color.rgb(244,251,255))
            "rose" -> intArrayOf(
                Color.rgb(255,239,246), Color.rgb(255,220,235), Color.rgb(255,247,250),
                Color.rgb(79,37,59), Color.rgb(117,69,91), Color.rgb(154,117,137),
                Color.rgb(219,91,145), Color.rgb(255,170,207), Color.rgb(157,45,97),
                Color.rgb(55,145,105), Color.rgb(191,127,61), Color.rgb(184,117,176),
                Color.rgb(255,242,248), Color.rgb(255,250,253))
            "midnight" -> intArrayOf(
                Color.rgb(25,28,44), Color.rgb(40,34,62), Color.rgb(27,38,55),
                Color.rgb(244,243,255), Color.rgb(198,197,220), Color.rgb(146,149,180),
                Color.rgb(167,139,250), Color.rgb(233,169,216), Color.rgb(107,83,184),
                Color.rgb(100,199,164), Color.rgb(227,181,107), Color.rgb(188,167,255),
                Color.rgb(25,28,44), Color.rgb(43,45,63))
            "mint" -> intArrayOf(
                Color.rgb(232,250,242), Color.rgb(205,239,222), Color.rgb(246,255,249),
                Color.rgb(30,68,53), Color.rgb(67,103,85), Color.rgb(111,142,125),
                Color.rgb(48,145,111), Color.rgb(147,218,184), Color.rgb(24,99,75),
                Color.rgb(38,145,101), Color.rgb(182,132,62), Color.rgb(108,157,137),
                Color.rgb(238,251,244), Color.rgb(249,255,251))
            "sunset" -> intArrayOf(
                Color.rgb(255,231,218), Color.rgb(255,213,206), Color.rgb(246,222,255),
                Color.rgb(84,48,50), Color.rgb(121,76,77), Color.rgb(156,117,118),
                Color.rgb(210,103,77), Color.rgb(255,190,130), Color.rgb(146,59,55),
                Color.rgb(62,142,108), Color.rgb(194,123,56), Color.rgb(164,105,171),
                Color.rgb(255,238,227), Color.rgb(255,249,245))
            "graphite" -> intArrayOf(
                Color.rgb(37,40,48), Color.rgb(57,61,72), Color.rgb(31,34,42),
                Color.rgb(243,244,248), Color.rgb(201,204,213), Color.rgb(148,153,166),
                Color.rgb(169,176,194), Color.rgb(226,185,141), Color.rgb(101,109,127),
                Color.rgb(107,196,162), Color.rgb(224,179,109), Color.rgb(166,162,200),
                Color.rgb(37,40,48), Color.rgb(55,59,70))
            else -> intArrayOf(
                Color.rgb(239,246,255), Color.rgb(236,231,255), Color.rgb(255,240,247),
                Color.rgb(31,42,68), Color.rgb(75,88,120), Color.rgb(123,132,157),
                Color.rgb(119,117,232), Color.rgb(169,163,255), Color.rgb(75,72,173),
                Color.rgb(58,155,120), Color.rgb(189,136,62), Color.rgb(156,136,217),
                Color.rgb(239,242,255), Color.rgb(248,247,255))
        }
        GlassUi.setPalette(
            palette[3], palette[4], palette[5], palette[6], palette[7], palette[8],
            palette[9], palette[10], palette[11], palette[12], palette[13], dark
        )
        auroraBackground?.applyCurrentPalette()
        rootFrame.setBackground(
            GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(palette[0], palette[1], palette[2]))
        )
        // As barras do sistema acompanham o tema selecionado, inclusive nos temas escuros.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            window.statusBarColor = palette[0]
            window.navigationBarColor = palette[0]
        }
        var systemFlags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        if (!dark) {
            systemFlags = systemFlags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                systemFlags = systemFlags or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            }
        }
        window.decorView.systemUiVisibility = systemFlags
    }

    private fun buildStorePage(root: LinearLayout) {
        prefs.edit().putBoolean("achievement_store_visited", true).apply()
        root.addView(chip("BOMBI STORE", GlassUi.accent))
        root.addView(heading("Loja de temas", "Escolha uma identidade visual para a interface do Bombi."), lp(MATCH, WRAP, top = 16))
        val themes = listOf(
            listOf("aurora", "Aurora", "Luzes suaves em tons de azul, violeta e rosa.", "sparkle"),
            listOf("lavender", "Lavanda", "Uma aparência lilás clara e delicada.", "ribbon"),
            listOf("ocean", "Oceano", "Tons frios de azul e céu.", "waves"),
            listOf("rose", "Rosa", "Uma paleta rosada e clara.", "heart"),
            listOf("midnight", "Meia-noite", "Uma interface escura em azul e violeta.", "moon"),
            listOf("mint", "Menta", "Tons suaves de verde e branco.", "paw"),
            listOf("sunset", "Pôr do sol", "Tons quentes de coral, âmbar e violeta.", "sun"),
            listOf("graphite", "Grafite", "Uma interface neutra em cinza e carvão.", "settings")
        )
        themes.forEach { theme ->
            val id = theme[0]
            val name = theme[1]
            val detail = theme[2]
            val icon = theme[3]
            val selected = prefs.getString("bombi_ui_theme", "aurora") == id
            val item = card(padding = 16, radius = 22f)
            val titleRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(ImageView(this@MainActivity).apply {
                    setImageDrawable(BombiIconDrawable(resources.displayMetrics.density, icon, GlassUi.accent))
                    contentDescription = "Tema $name"
                }, LinearLayout.LayoutParams(dp(30), dp(30)).apply { rightMargin = dp(12) })
                addView(txt(name + if (selected) "  ✓" else "", 17f, GlassUi.ink, 700),
                    LinearLayout.LayoutParams(0, WRAP, 1f))
            }
            item.addView(titleRow)
            item.addView(txt(detail, 13f, GlassUi.muted), lp(MATCH, WRAP, top = 5))
            item.addView(btn(if (selected) "Tema selecionado" else "Aplicar tema", if (selected) Look.SUCCESS else Look.GLASS) {
                prefs.edit().putString("bombi_ui_theme", id).apply()
                applyBombiTheme()
                refresh()
            }, lp(MATCH, WRAP, top = 10))
            root.addView(item, lp(MATCH, WRAP, top = 12))
        }
        root.addView(txt("Os temas alteram somente a interface do aplicativo. As artes, os sprites e os movimentos do Bombi permanecem intactos.", 12f, GlassUi.muted), lp(MATCH, WRAP, top = 16))
    }

    private fun buildAchievementsPage(root: LinearLayout) {
        root.addView(chip("CONQUISTAS", GlassUi.accent))
        root.addView(heading("Suas conquistas", "O progresso considera o tempo real de uso do aplicativo e da janela do Bombi."), lp(MATCH, WRAP, top = 16))
        val achievements = BombiProgress.achievements(this, betaRole)
        val unlocked = achievements.count { it.unlocked }
        val summary = card(padding = 16)
        summary.addView(txt("$unlocked / ${achievements.size} desbloqueadas", 21f, GlassUi.ink, 800))
        summary.addView(txt("Continue usando o Bombi para registrar seu progresso.", 12.5f, GlassUi.muted), lp(MATCH, WRAP, top = 5))
        root.addView(summary, lp(MATCH, WRAP, top = 14))
        achievements.forEach { achievement ->
            val item = card(padding = 16, radius = 20f)
            val header = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            header.addView(ImageView(this).apply {
                setImageDrawable(
                    BombiIconDrawable(
                        resources.displayMetrics.density,
                        achievement.icon,
                        if (achievement.unlocked) GlassUi.success else GlassUi.muted
                    )
                )
                contentDescription = "${achievement.title} • " + if (achievement.unlocked) "desbloqueada" else "bloqueada"
            }, LinearLayout.LayoutParams(dp(32), dp(32)).apply { rightMargin = dp(12) })
            header.addView(txt(achievement.title, 16f, if (achievement.unlocked) GlassUi.success else GlassUi.ink, 700),
                LinearLayout.LayoutParams(0, WRAP, 1f))
            item.addView(header)
            item.addView(txt(achievement.detail, 12.5f, GlassUi.muted), lp(MATCH, WRAP, top = 7))
            item.addView(txt(achievement.progress, 11.5f, GlassUi.accent, 700), lp(MATCH, WRAP, top = 8))
            root.addView(item, lp(MATCH, WRAP, top = 10))
        }
    }

    private fun buildDesktopCustomizationPage(root: LinearLayout) {
        root.addView(chip("PERSONALIZAÇÃO", GlassUi.accent))
        root.addView(heading("Personalização", "Escolha separadamente as imagens de cada acessório."), lp(MATCH, WRAP, top = 16))
        val keyboard = card()
        keyboard.addView(txt("TECLADO", 11.5f, GlassUi.accent, 700, 0.08f))
        keyboard.addView(txt("Imagem usada na área do teclado.", 13f, GlassUi.muted), lp(MATCH, WRAP, top = 6))
        keyboard.addView(btn("Escolher imagem do teclado", Look.GLASS) { chooseTexture("keyboard") }, lp(MATCH, WRAP, top = 10))
        root.addView(keyboard, lp(MATCH, WRAP, top = 18))
        val mouse = card()
        mouse.addView(txt("MOUSE", 11.5f, GlassUi.accent, 700, 0.08f))
        mouse.addView(txt("Imagem usada na área do mouse.", 13f, GlassUi.muted), lp(MATCH, WRAP, top = 6))
        mouse.addView(btn("Escolher imagem do mouse", Look.GLASS) { chooseTexture("mouse") }, lp(MATCH, WRAP, top = 10))
        root.addView(mouse, lp(MATCH, WRAP, top = 12))
        val pad = card()
        pad.addView(txt("MOUSEPAD", 11.5f, GlassUi.accent, 700, 0.08f))
        pad.addView(txt("Imagem usada na área do apoio do mouse.", 13f, GlassUi.muted), lp(MATCH, WRAP, top = 6))
        pad.addView(btn("Escolher imagem do mousepad", Look.GLASS) { chooseTexture("mousepad") }, lp(MATCH, WRAP, top = 10))
        root.addView(pad, lp(MATCH, WRAP, top = 12))
    }

    // ───────────────────────── Lógica (inalterada) ─────────────────────────

    private fun chooseAccessory() {
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/png"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(pick, PICK_ACCESSORY)
    }

    private fun adjustAccessory() {
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(4)) }
        fun control(label: String, key: String, min: Int, max: Int, initial: Int) {
            val value = txt("$label: $initial", 14f, GlassUi.ink, 600)
            panel.addView(value)
            panel.addView(android.widget.SeekBar(this).apply {
                this.max = max - min
                progress = (initial - min).coerceIn(0, this.max)
                setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                        val v = progress + min
                        value.text = "$label: $v"
                        prefs.edit().putInt(key, v).apply()
                    }
                    override fun onStartTrackingTouch(bar: android.widget.SeekBar?) {}
                    override fun onStopTrackingTouch(bar: android.widget.SeekBar?) {}
                })
            })
        }
        control("Horizontal", "accessory_x", -120, 120, prefs.getInt("accessory_x", 0))
        control("Vertical", "accessory_y", -100, 100, prefs.getInt("accessory_y", 0))
        control("Tamanho (%)", "accessory_size", 30, 180, prefs.getInt("accessory_size", 100))
        android.app.AlertDialog.Builder(this).setTitle("Posição do acessório").setView(panel)
            .setPositiveButton("Aplicar") { _, _ ->
                sendBroadcast(Intent(ACTION_TEXTURE_CHANGED).setPackage(packageName).putExtra(EXTRA_TEXTURE_KIND, "accessory"))
            }.setNegativeButton("Fechar", null).show()
    }

    private fun chooseTexture(kind: String) {
        pendingTextureKind = kind
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(pick, PICK_TEXTURE)
    }

    @Deprecated("Legacy activity result is retained for Android 8+")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PICK_AVATAR && resultCode == RESULT_OK) { data?.data?.let { uploadProfileAvatar(it) }; return }
        if ((requestCode == PICK_ACCESSORY || requestCode == PICK_TEXTURE) && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            if (requestCode == PICK_ACCESSORY) {
                try {
                    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: Exception) {
                    Toast.makeText(this, "Não foi possível manter acesso ao PNG. Escolha outro arquivo.", Toast.LENGTH_LONG).show()
                    return
                }
                prefs.edit().putString("texture_accessory", uri.toString()).apply()
                sendBroadcast(Intent(ACTION_TEXTURE_CHANGED).setPackage(packageName)
                    .putExtra(EXTRA_TEXTURE_KIND, "accessory").putExtra(EXTRA_TEXTURE_URI, uri.toString()))
                Toast.makeText(this, "Acessório PNG aplicado ao Bombi", Toast.LENGTH_SHORT).show()
                return
            }
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) {
                Toast.makeText(this, "O Android não liberou acesso permanente a essa imagem. Escolha outra imagem da galeria.", Toast.LENGTH_LONG).show()
                return
            }
            prefs.edit().putString("texture_$pendingTextureKind", uri.toString()).apply()
            // Não use Intent.data aqui: o receiver do serviço filtra apenas a ação,
            // e uma URI em data exige que o IntentFilter declare também o esquema.
            sendBroadcast(Intent(ACTION_TEXTURE_CHANGED).setPackage(packageName)
                .putExtra(EXTRA_TEXTURE_KIND, pendingTextureKind)
                .putExtra(EXTRA_TEXTURE_URI, uri.toString()))
            Toast.makeText(this, "Imagem aplicada: $pendingTextureKind", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Abrir a tela principal não deve desligar o mascote em segundo plano.
        // O usuário controla explicitamente o serviço pelo botão "Desligar Bombi".
        // O handler é global ao processo: instalá-lo a cada recriação da Activity
        // encadeava handlers e retinha Activities antigas na memória.
        if (!crashHandlerInstalled) {
            synchronized(MainActivity::class.java) {
                if (!crashHandlerInstalled) {
                    val appContext = applicationContext
                    val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
                    Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                        try {
                            val trace = java.io.StringWriter().also {
                                error.printStackTrace(java.io.PrintWriter(it))
                            }.toString()
                            appContext.getSharedPreferences("bongo_custom", MODE_PRIVATE)
                                .edit().putString("last_fatal_crash", trace.take(6000)).commit()
                        } catch (_: Exception) {}
                        previousHandler?.uncaughtException(thread, error)
                    }
                    crashHandlerInstalled = true
                }
            }
        }
        // Uma recriação de Activity (rotação/tema) não é uma nova abertura do app.
        // Recupera a sessão somente do estado não configuracional em memória.
        val retained = lastNonConfigurationInstance as? RetainedState
        betaSessionToken = retained?.betaToken ?: if (hasCurrentLegalConsent()) loadBetaSessionToken() else null
        betaRole = retained?.betaRole ?: "beta"
        desktopMode = retained?.desktopMode ?: prefs.getBoolean("desktop_mode", false)
        val savedHistory = retained?.aiHistoryJson ?: prefs.getString("ai_history_${betaSessionToken?.hashCode() ?: 0}", null)
        if (!savedHistory.isNullOrBlank()) try {
            val array = org.json.JSONArray(savedHistory)
            aiHistory.clear()
            for (i in 0 until array.length()) array.optJSONObject(i)?.let { aiHistory.add(it) }
        } catch (_: Exception) { aiHistory.clear() }
        if (desktopMode) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        screen = retained?.screen ?: when {
            !hasCurrentLegalConsent() -> -2
            betaSessionToken != null -> if (prefs.getBoolean("intro_done", false)) 6 else 0
            else -> -1
        }
        if (!hasCurrentLegalConsent() && screen != -2) screen = -2
        // setupWindow() cria rootFrame e aplica o tema antes de montar o splash.
        // Não chamar applyBombiTheme() antes da inicialização de rootFrame.
        setupWindow()
        loadCachedCommunityFont()
        bombiMusic = BombiMusic(applicationContext)
        bombiMusic.onStatusChanged = { message ->
            runOnUiThread {
                musicStatusLabel?.text = message
                musicStatusLabel?.setTextColor(
                    if (message.startsWith("Tocando")) GlassUi.success
                    else if (message.startsWith("Não foi possível") || message.startsWith("Falha")) GlassUi.warning
                    else GlassUi.muted
                )
            }
        }
        bombiMusic.setEnabled(prefs.getBoolean("music_enabled", true))
        skipResumeRefresh = true
        render(animate = true)
        handlePendingTexturePicker(intent)
        handleGoogleOAuthCallback(intent)
        val lastError = prefs.getString("overlay_start_error", null)
        val lastCrash = prefs.getString("last_fatal_crash", null)
        if (lastCrash != null) {
            android.app.AlertDialog.Builder(this)
                .setTitle("Diagnóstico da falha do Bombi")
                .setMessage(lastCrash.take(3500))
                .setPositiveButton("OK", null)
                .setNeutralButton("Limpar diagnóstico") { _, _ ->
                    prefs.edit().remove("last_fatal_crash").remove("overlay_start_error").apply()
                }.show()
        } else if (lastError != null) {
            Toast.makeText(this, "Última falha da janela: $lastError", Toast.LENGTH_LONG).show()
        }
    }

    override fun onRetainNonConfigurationInstance(): Any? {
        return RetainedState(screen, betaSessionToken, betaRole, desktopMode, org.json.JSONArray(aiHistory).toString())
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_SCREEN, screen)
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        when {
            screen == -2 -> super.onBackPressed()
            screen == -1 -> go(-2)
            screen == 10 -> go(8)
            screen == 16 -> go(4)
            screen == 8 || screen == 9 || screen == 7 || screen == 12 || screen == 13 || screen == 14 || screen == 15 -> go(6)
            screen in 1..5 -> go(screen - 1)
            screen == 0 && prefs.getBoolean("intro_done", false) -> go(6)
            else -> super.onBackPressed()
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handlePendingTexturePicker(intent)
        handleGoogleOAuthCallback(intent)
    }

    private fun handlePendingTexturePicker(intent: Intent?) {
        val kind = intent?.getStringExtra(EXTRA_PICK_TEXTURE_KIND) ?: return
        intent.removeExtra(EXTRA_PICK_TEXTURE_KIND)
        chooseTexture(kind)
    }

    override fun onResume() {
        super.onResume()
        BombiProgress.appForeground(this)
        if (::bombiMusic.isInitialized) bombiMusic.playForScreen(screen)
        keyboardHudView?.let { bindKeyboardHud(it) }
        if (skipResumeRefresh) { skipResumeRefresh = false; return }
        if (betaSessionToken != null) {
            validateBetaSession()
            startDeviceHeartbeat()
        }
        if (screen in 1..5) refresh()
    }

    override fun onPause() {
        stopDeviceHeartbeat()
        KeyCaptureService.additionalKeyStateListener = null
        keyboardHudView?.clearPressed()
        BombiProgress.appBackground(this)
        if (::bombiMusic.isInitialized) bombiMusic.stop()
        super.onPause()
    }

    override fun onDestroy() {
        if (::bombiMusic.isInitialized) bombiMusic.release()
        super.onDestroy()
    }

    private fun startBombiService(action: String? = null) {
        try {
            val serviceIntent = Intent(this, OverlayService::class.java).apply { if (action != null) this.action = action }
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(serviceIntent) else startService(serviceIntent)
            Toast.makeText(this, "Iniciando janela do Bombi...", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Não foi possível iniciar: ${e.javaClass.simpleName} — ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun enableOverlayAndStart() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            Toast.makeText(this, "Permita Exibir sobre outros apps e depois toque novamente.", Toast.LENGTH_LONG).show()
            return
        }
        // POST_NOTIFICATIONS não é requisito para iniciar um foreground service.
        // Se a permissão for negada, o Android ainda mantém o aviso do serviço
        // na interface de tarefas; não bloqueamos o mascote por causa disso.
        startBombiService()
    }

    private fun openAppDetails(packageNameToOpen: String) {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageNameToOpen")))
        } catch (_: Exception) {
            Toast.makeText(this, "Não foi possível abrir as informações desse aplicativo.", Toast.LENGTH_LONG).show()
        }
    }

    private fun configureShizuku() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Primeiro permita que o Bombi apareça sobre outros apps. Depois toque novamente.", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        // O OverlayService abre o Shizuku e solicita a autorização quando recebe
        // CONFIGURE_SHIZUKU. Abrir o app também aqui iniciava duas Activities em sequência.
        startBombiService("com.example.bongocat.CONFIGURE_SHIZUKU")
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            REQUEST_TUTORIAL_NOTIFICATIONS -> refresh()
        }
    }
}
