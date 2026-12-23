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
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.UUID

class MainActivity : Activity() {
    // Mantém a sessão apenas em memória durante recriações de configuração
    // (por exemplo, rotação); não grava o token em SharedPreferences.
    private data class RetainedState(val screen: Int, val betaToken: String?, val betaRole: String, val desktopMode: Boolean, val aiHistoryJson: String)

    private var pendingTextureKind = "keyboard"
    private val PICK_ACCESSORY = 402
    private var screen = -2
    private var betaSessionToken: String? = null
    private var betaRole: String = "beta"
    private var creatorCatalog = org.json.JSONArray()
    private var loginBusy = false
    private var aiBusy = false
    private val aiHistory = mutableListOf<JSONObject>()
    private var aiProfile = JSONObject()
    @Volatile private var validatingSession = false
    private var loginStatus: TextView? = null
    private var animating = false
    private var skipResumeRefresh = false
    private val prefs by lazy { getSharedPreferences("bongo_custom", MODE_PRIVATE) }

    private lateinit var rootFrame: FrameLayout
    private var scroll: ScrollView? = null
    private var pageContainer: View? = null
    private var desktopMode = false
    private var content: LinearLayout? = null
    private var insetTop = 0
    private var insetBottom = 0

    companion object {
        const val ACTION_TEXTURE_CHANGED = "com.example.bongocat.TEXTURE_CHANGED"
        const val EXTRA_TEXTURE_KIND = "texture_kind"
        const val EXTRA_TEXTURE_URI = "texture_uri"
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
        private const val TERMS_VERSION = "1.0"
        private const val PRIVACY_VERSION = "1.0"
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
        typeface = GlassUi.font(weight)
        letterSpacing = spacing
        setLineSpacing(dp(extra).toFloat(), 1f)
    }

    /** Pastilha pequena em caixa-alta (etiqueta de seção / etapa). */
    private fun chip(value: String, color: Int): TextView = TextView(this).apply {
        text = value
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
            text = title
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
                    GlassUi.elevate(this, 10f, Color.rgb(255, 70, 130))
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
            addView(txt(title, titleSize, GlassUi.ink, 800, -0.025f, 2))
            addView(txt(subtitle, 15.5f, GlassUi.muted, 400, 0f, 4), lp(MATCH, WRAP, top = 10))
        }

    private fun sectionTitle(root: LinearLayout, text: String) {
        root.addView(txt(text.uppercase(), 11.5f, GlassUi.accent, 700, 0.08f),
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
        card.addView(GlassUi.glow(this, Color.argb(120, 255, 132, 176), 300f),
            FrameLayout.LayoutParams(dp(300), dp(300), Gravity.CENTER))
        card.addView(GlassUi.glow(this, Color.argb(96, 168, 140, 255), 210f),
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
            column.addView(txt(caption, 19f, GlassUi.ink, 700).apply { gravity = Gravity.CENTER },
                lp(MATCH, WRAP, top = 12))
        }
        card.addView(column, FrameLayout.LayoutParams(MATCH, WRAP))
        return card
    }

    private fun iconTile(symbol: String, sizeDp: Int = 42, color: Int = GlassUi.accent): TextView = TextView(this).apply {
        text = symbol
        textSize = 19f
        gravity = Gravity.CENTER
        background = GlassUi.tinted(context, color)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        minWidth = dp(sizeDp); minHeight = dp(sizeDp)
    }

    private inner class RewardWheelView : View(this@MainActivity) {
        private val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        private val label = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = android.graphics.Paint.Align.CENTER
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
            textSize = dp(13).toFloat()
        }
        private val colors = intArrayOf(
            Color.rgb(72, 132, 255), Color.rgb(139, 92, 246),
            Color.rgb(236, 72, 153), Color.rgb(245, 158, 11),
            Color.rgb(16, 185, 129), Color.rgb(59, 130, 246),
            Color.rgb(168, 85, 247), Color.rgb(14, 165, 233)
        )
        private val prizes = arrayOf("10", "15", "20", "30", "50", "15", "10", "MOLDURA")

        init {
            contentDescription = "Roleta com prêmios de 10, 15, 20, 30 e 50 mensagens e moldura"
        }

        override fun onDraw(canvas: android.graphics.Canvas) {
            super.onDraw(canvas)
            val side = min(width, height).toFloat()
            val inset = dp(7).toFloat()
            val bounds = android.graphics.RectF(
                (width - side) / 2f + inset, (height - side) / 2f + inset,
                (width + side) / 2f - inset, (height + side) / 2f - inset
            )
            canvas.save()
            canvas.rotate(-90f, width / 2f, height / 2f)
            for (i in prizes.indices) {
                fill.color = colors[i]
                canvas.drawArc(bounds, i * 45f, 45.5f, true, fill)
                val angle = Math.toRadians(i * 45.0 + 22.5)
                val radius = side * 0.31f
                val x = width / 2f + kotlin.math.cos(angle).toFloat() * radius
                val y = height / 2f + kotlin.math.sin(angle).toFloat() * radius
                canvas.save()
                canvas.rotate(i * 45f + 22.5f, x, y)
                canvas.drawText(prizes[i], x, y + dp(4), label)
                canvas.restore()
            }
            fill.color = Color.WHITE
            fill.setShadowLayer(dp(5).toFloat(), 0f, dp(2).toFloat(), Color.argb(100, 0, 0, 0))
            canvas.drawCircle(width / 2f, height / 2f, side * 0.105f, fill)
            fill.clearShadowLayer()
            fill.color = Color.rgb(75, 91, 210)
            canvas.drawCircle(width / 2f, height / 2f, side * 0.065f, fill)
            canvas.restore()
            fill.color = Color.WHITE
            val cx = width / 2f
            val top = (height - side) / 2f
            val pointer = android.graphics.Path().apply {
                moveTo(cx, top - dp(1).toFloat())
                lineTo(cx - dp(12), top + dp(20).toFloat())
                lineTo(cx + dp(12), top + dp(20).toFloat())
                close()
            }
            fill.setShadowLayer(dp(4).toFloat(), 0f, dp(2).toFloat(), Color.DKGRAY)
            canvas.drawPath(pointer, fill)
            fill.clearShadowLayer()
        }
    }

    /** Roleta desenhada de verdade: setores, prêmios e ponteiro, sem emoji estático. */
    // ───────────────────────── Página ─────────────────────────

    private fun buildPage(): ScrollView {
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content = c
        when (screen) {
            -2 -> buildLegalGate(c)
            -1 -> buildBetaLogin(c)
            0 -> buildWelcome(c)
            in 1..5 -> buildTutorial(c)
            7 -> buildAiAssistant(c)
            8 -> buildProfile(c)
            9 -> buildDailyRoulette(c)
            10 -> buildCreatorPanel(c)
            else -> buildHome(c)
        }
        if (screen >= 6) c.addView(buildAppTopBar(), 0, lp(MATCH, WRAP, bottom = 14))
        val contentWidth = if (desktopMode && screen >= 6) MATCH else min(resources.displayMetrics.widthPixels, dp(560))
        return ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(c, FrameLayout.LayoutParams(contentWidth, WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL })
        }
    }

    private fun buildAppTopBar(): View = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        val title = when (screen) { 7 -> "Bombi IA"; 8 -> "Perfil"; 9 -> "Roleta"; 10 -> "Criador"; else -> "Bombi Cat" }
        addView(txt(title, 26f, GlassUi.ink, 800), LinearLayout.LayoutParams(0, WRAP, 1f))
        addView(btn(if (desktopMode) "Modo mobile" else "Modo desktop") { toggleInterfaceMode() }, lp(WRAP, WRAP))
    }

    private var bottomNav: View? = null
    private var profileLoading = false
    private val deviceHeartbeatHandler = Handler(Looper.getMainLooper())
    @Volatile private var deviceHeartbeatActive = false
    private val deviceHeartbeatTask = object : Runnable {
        override fun run() {
            if (!deviceHeartbeatActive) return
            sendDeviceHeartbeat()
            deviceHeartbeatHandler.postDelayed(this, 45_000L)
        }
    }

    private fun deviceInstallationId(): String {
        val existing = prefs.getString("device_installation_id", null)
        if (!existing.isNullOrBlank()) return existing
        val created = UUID.randomUUID().toString()
        prefs.edit().putString("device_installation_id", created).apply()
        return created
    }

    private fun currentDeviceName(): String {
        val model = Build.MODEL?.trim().orEmpty()
        val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
        return if (manufacturer.isNotBlank() && !model.startsWith(manufacturer, ignoreCase = true))
            (manufacturer + " " + model).take(100) else model.ifBlank { "Dispositivo Android" }
    }

    private fun currentAppVersion(): String = try {
        if (Build.VERSION.SDK_INT >= 33) packageManager.getPackageInfo(packageName, android.content.pm.PackageManager.PackageInfoFlags.of(0)).versionName ?: "Desconhecida"
        else packageManager.getPackageInfo(packageName, 0).versionName ?: "Desconhecida"
    } catch (_: Exception) { "Desconhecida" }

    private fun sendDeviceHeartbeat() {
        val token = betaSessionToken ?: return
        val payload = JSONObject()
            .put("action", "device-heartbeat")
            .put("token", token)
            .put("device_installation_id", deviceInstallationId())
            .put("device_model", Build.MODEL ?: "Desconhecido")
            .put("device_name", currentDeviceName())
            .put("android_version", "Android " + (Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT.toString()))
            .put("app_version", currentAppVersion())
        Thread {
            try { betaRequest(payload) } catch (_: Exception) { /* próxima batida tenta novamente */ }
        }.start()
    }

    private fun startDeviceHeartbeat() {
        if (betaSessionToken == null) return
        deviceHeartbeatActive = true
        deviceHeartbeatHandler.removeCallbacks(deviceHeartbeatTask)
        sendDeviceHeartbeat()
        deviceHeartbeatHandler.postDelayed(deviceHeartbeatTask, 45_000L)
    }

    private fun stopDeviceHeartbeat() {
        deviceHeartbeatActive = false
        deviceHeartbeatHandler.removeCallbacks(deviceHeartbeatTask)
    }

    private fun formatDeviceTimestamp(value: String): String {
        if (value.isBlank() || value == "null") return "Sem registro"
        return try {
            val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
            val date = parser.parse(value.substringBefore('.').removeSuffix("Z")) ?: return value
            SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR")).format(date)
        } catch (_: Exception) { value }
    }

    private fun loadCreatorDeviceManagement(root: LinearLayout) {
        val panel = card()
        panel.addView(txt("DISPOSITIVOS E SESSÕES", 11.5f, GlassUi.accent, 700, 0.08f))
        panel.addView(txt("Veja em quais aparelhos cada conta autorizada entrou, quantas vezes acessou e se ainda está ativa.", 13f, GlassUi.muted), lp(MATCH, WRAP, top = 6))
        val status = txt("Carregando dispositivos...", 13f, GlassUi.muted)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(status, lp(MATCH, WRAP, top = 12))
        panel.addView(list, lp(MATCH, WRAP, top = 8))
        panel.addView(btn("↻ Atualizar dispositivos", Look.GLASS) {
            loadCreatorDeviceUsage(status, list)
        }, lp(MATCH, WRAP, top = 10))
        root.addView(panel, lp(MATCH, WRAP, top = 18))
        loadCreatorDeviceUsage(status, list)
    }

    private fun loadCreatorDeviceUsage(status: TextView, list: LinearLayout) {
        status.text = "Atualizando dados do Supabase..."
        list.removeAllViews()
        creatorRequest(JSONObject().put("action", "creator-device-usage")) { result ->
            val accounts = result.optJSONArray("accounts")
            if (accounts == null) {
                status.text = result.optString("error", "Não foi possível carregar os dispositivos.")
                return@creatorRequest
            }
            list.removeAllViews()
            var deviceTotal = 0
            var onlineTotal = 0
            for (i in 0 until accounts.length()) {
                val account = accounts.optJSONObject(i) ?: continue
                val devices = account.optJSONArray("devices") ?: org.json.JSONArray()
                deviceTotal += devices.length()
                val accountCard = card(padding = 14, radius = 20f)
                accountCard.addView(txt("@" + account.optString("username", "conta"), 16f, GlassUi.ink, 800))
                accountCard.addView(txt(account.optInt("login_count").toString() + " acessos registrados • Último acesso: " + formatDeviceTimestamp(account.optString("last_access_at")), 11.5f, GlassUi.muted), lp(MATCH, WRAP, top = 4))
                if (devices.length() == 0) {
                    accountCard.addView(txt("Nenhum dispositivo registrado.", 12.5f, GlassUi.muted), lp(MATCH, WRAP, top = 10))
                }
                for (j in 0 until devices.length()) {
                    val device = devices.optJSONObject(j) ?: continue
                    val online = device.optBoolean("is_online")
                    if (online) onlineTotal++
                    accountCard.addView(divider(), lp(MATCH, 1, top = 12, bottom = 10))
                    accountCard.addView(chip(if (online) "● ONLINE" else "○ OFFLINE", if (online) GlassUi.success else GlassUi.muted), lp(WRAP, WRAP))
                    accountCard.addView(txt(device.optString("device_name", "Dispositivo"), 14.5f, GlassUi.ink, 700), lp(MATCH, WRAP, top = 7))
                    accountCard.addView(txt("Modelo: " + device.optString("device_model", "Desconhecido") + " • " + device.optString("android_version", "Android desconhecido"), 12f, GlassUi.muted), lp(MATCH, WRAP, top = 3))
                    accountCard.addView(txt("Logins neste aparelho: " + device.optInt("login_count") + " • App: " + device.optString("app_version", "—"), 11.5f, GlassUi.muted), lp(MATCH, WRAP, top = 3))
                    accountCard.addView(txt("Último login: " + formatDeviceTimestamp(device.optString("last_access_at")), 11.5f, GlassUi.muted), lp(MATCH, WRAP, top = 3))
                    if (device.has("last_seen_at")) accountCard.addView(txt("Última presença: " + formatDeviceTimestamp(device.optString("last_seen_at")), 11.5f, GlassUi.muted), lp(MATCH, WRAP, top = 3))
                }
                list.addView(accountCard, lp(MATCH, WRAP, top = 8))
            }
            status.text = if (accounts.length() == 0) "Nenhuma conta ou dispositivo registrado ainda."
                else accounts.length().toString() + " contas • " + deviceTotal + " dispositivos • " + onlineTotal + " online agora"
        }
    }

    private fun openTab(target: Int) {
        if (screen == target) return
        if (target == 6) go(6) else loadBombiProfile { p -> aiProfile = p; go(target) }
    }

    private fun buildBottomNav(): View = LinearLayout(this).apply {
        setPadding(dp(6), dp(6), dp(6), dp(6))
        background = GlassUi.glass(context, 28f, strong = true)
        GlassUi.elevate(this, 14f)
        listOf(Triple("home", "Início", 6), Triple("spark", "Bombi IA", 7), Triple("user", "Perfil", 8), Triple("wheel", "Roleta", 9)).forEach { (icon, label, target) ->
            val on = screen == target
            addView(txt(label, 11.5f, if (on) Color.WHITE else GlassUi.muted, 600).apply {
                setPadding(0, dp(7), 0, dp(5))
                setCompoundDrawablesWithIntrinsicBounds(null, LineIcon(icon, if (on) Color.WHITE else GlassUi.muted, dp(22)), null, null)
                gravity = Gravity.CENTER
                minHeight = dp(52)
                if (on) background = GlassUi.accent(context, 22f)
                isSelected = on
                GlassUi.asButton(this)
                GlassUi.pressable(this, onClick = { openTab(target) })
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
    }

    private fun creatorCard(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(20), dp(20), dp(20))
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.rgb(18, 18, 24), Color.rgb(42, 24, 40))).apply { cornerRadius = dp(28).toFloat(); setStroke(dp(1), Color.argb(70, 255, 255, 255)) }
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val logo = FrameLayout(context)
        listOf(Triple(Color.rgb(37, 244, 238), -2, -1), Triple(Color.rgb(254, 44, 85), 2, 1), Triple(Color.WHITE, 0, 0)).forEach { (color, x, y) ->
            logo.addView(txt("♪", 32f, color, 800).apply { gravity = Gravity.CENTER; translationX = dp(x).toFloat(); translationY = dp(y).toFloat() }, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        logo.contentDescription = "TikTok"
        row.addView(logo, lp(dp(52), dp(52), end = 12))
        val names = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        names.addView(txt("@dotihh", 21f, Color.WHITE, 800))
        names.addView(txt("Criador no TikTok", 13f, Color.rgb(200, 195, 210), 500))
        row.addView(names, LinearLayout.LayoutParams(0, WRAP, 1f))
        addView(row)
        addView(txt("Acompanhe quem está por trás do Bombi Cat Mobile 🐾", 14f, Color.rgb(230, 225, 235), 500), lp(MATCH, WRAP, top = 12))
        addView(btn("Abrir perfil no TikTok") {
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.tiktok.com/@dotihh"))) }
            catch (_: android.content.ActivityNotFoundException) { Toast.makeText(context, "Nenhum app para abrir o link. Acesse tiktok.com/@dotihh", Toast.LENGTH_LONG).show() }
        }, lp(MATCH, WRAP, top = 16))
    }

    private fun toggleInterfaceMode() {
        desktopMode = !desktopMode
        prefs.edit().putBoolean("desktop_mode", desktopMode).apply()
        requestedOrientation = if (desktopMode) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        Toast.makeText(this, if (desktopMode) "Modo Desktop ativado" else "Modo Mobile ativado", Toast.LENGTH_SHORT).show()
    }

    private fun buildDesktopRail(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(10), dp(16), dp(10), dp(16))
        background = GlassUi.glass(context, 22f, strong = true)
        addView(txt("BOMBI CAT", 16f, GlassUi.ink, 800), lp(MATCH, WRAP, bottom = 5))
        addView(txt("DESKTOP", 10f, GlassUi.accent, 700, 0.12f), lp(MATCH, WRAP, bottom = 18))
        fun item(label: String, target: Int) {
            addView(btn(label, if (screen == target) Look.PRIMARY else Look.GLASS) {
                if (target == 7 || target == 8 || target == 9) loadBombiProfile { p -> aiProfile = p; go(target) } else go(target)
            }, lp(MATCH, WRAP, bottom = 7))
        }
        item("⌂  Início", 6)
        item("✦  Bombi IA", 7)
        item("◉  Perfil e comunidade", 8)
        item("❂  Roleta", 9)
        item("⚙  Configurações", 0)
        addView(View(this@MainActivity), LinearLayout.LayoutParams(1, 0, 1f))
        addView(btn("↩  Voltar ao Mobile", Look.GLASS) { toggleInterfaceMode() }, lp(MATCH, WRAP, top = 12))
    }

    private fun buildDesktopContextPanel(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(16), dp(12), dp(16))
        background = GlassUi.glass(context, 22f, strong = true)
        addView(txt("SUA CONTA", 10.5f, GlassUi.accent, 700, 0.1f))
        addView(txt(aiProfile.optString("name", "Bombi Lover"), 16f, GlassUi.ink, 700), lp(MATCH, WRAP, top = 8))
        addView(txt("@" + aiProfile.optString("username", "seu_usuario"), 12f, GlassUi.muted), lp(MATCH, WRAP, top = 2))
        addView(divider(), lp(MATCH, 1, top = 14, bottom = 14))
        addView(txt("ATALHOS", 10.5f, GlassUi.accent, 700, 0.1f))
        addView(btn("Nova conversa", Look.GLASS) { loadBombiProfile { p -> aiProfile = p; go(7) } }, lp(MATCH, WRAP, top = 8))
        addView(btn("Abrir perfil", Look.GLASS) { loadBombiProfile { p -> aiProfile = p; go(8) } }, lp(MATCH, WRAP, top = 8))
        addView(btn("Roleta diária", Look.GLASS) { loadBombiProfile { p -> aiProfile = p; go(9) } }, lp(MATCH, WRAP, top = 8))
        addView(View(this@MainActivity), LinearLayout.LayoutParams(1, 0, 1f))
        addView(txt("Bombi Cat Mobile 4.0", 11f, GlassUi.muted, 600))
    }

    private fun applyInsets() {
        content?.setPadding(dp(20), dp(18) + insetTop, dp(20), dp(36) + insetBottom)
        (bottomNav?.layoutParams as? LinearLayout.LayoutParams)?.let { it.bottomMargin = insetBottom + dp(8); bottomNav?.requestLayout() }
    }

    private fun render(animate: Boolean = false, forward: Boolean = true) {
        animating = animate
        pageContainer?.let { rootFrame.removeView(it) }
        val sv = buildPage()
        scroll = sv
        val container: View = if (desktopMode && screen >= 6) {
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(10), dp(10), dp(10), dp(10))
                addView(buildDesktopRail(), LinearLayout.LayoutParams(dp(166), MATCH).apply { rightMargin = dp(10) })
                addView(sv, LinearLayout.LayoutParams(0, MATCH, 1f).apply { rightMargin = dp(10) })
                addView(buildDesktopContextPanel(), LinearLayout.LayoutParams(dp(210), MATCH))
            }
        } else if (screen >= 6) {
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(sv, LinearLayout.LayoutParams(MATCH, 0, 1f))
                addView(buildBottomNav().also { bottomNav = it }, LinearLayout.LayoutParams(min(resources.displayMetrics.widthPixels - dp(24), dp(536)), WRAP).apply { gravity = Gravity.CENTER_HORIZONTAL })
            }
        } else sv
        pageContainer = container
        rootFrame.addView(container, FrameLayout.LayoutParams(MATCH, MATCH))

        applyInsets()
        if (animate) {
            val c = content ?: return
            val views = (0 until c.childCount).map { c.getChildAt(it) }
            val inTutorial = screen in 1..5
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
        val forward = to >= screen
        screen = to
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

        rootFrame = FrameLayout(this).apply {
            setBackgroundColor(GlassUi.pageBase)
            addView(AuroraBackground(context), FrameLayout.LayoutParams(MATCH, MATCH))
            setOnApplyWindowInsetsListener { _, insets ->
                insetTop = insets.systemWindowInsetTop
                insetBottom = insets.systemWindowInsetBottom
                applyInsets()
                insets
            }
        }
        setContentView(rootFrame)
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
Login: usuário e senha são enviados por HTTPS à função de autenticação do projeto no Supabase. O backend verifica a conta e documenta o armazenamento da senha em hash bcrypt. O token de sessão fica apenas em memória no app.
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
O login usa HTTPS, mas nenhum sistema é totalmente livre de riscos. Use senha exclusiva e não compartilhe suas credenciais. Para solicitar informações, correção ou exclusão de dados da conta beta, ou esclarecer dúvidas sobre esta política, escreva para suporte.bombicat@gmail.com. Se a legislação exigir autorização de responsável para uso ou tratamento de dados, obtenha-a antes de continuar.

5. ATUALIZAÇÕES
Mudanças nesta política podem exigir novo aceite antes do login."""

    private val TERMS_NOTICE = """TERMOS DE USO — BOMBI CAT MOBILE (BETA)
Versão 1.0 — 20/12/2026

1. PROJETO INDEPENDENTE
Bombi Cat Mobile é um aplicativo independente de mascote/overlay para Android. Não é produto oficial, afiliado, patrocinado ou endossado por Bongo Cat Mver, seus autores ou outros projetos de terceiros.

2. ACESSO BETA
O acesso é privado e depende de credenciais fornecidas pelo responsável. A versão beta pode conter falhas, mudanças, indisponibilidades e perda de configurações. Contas podem ser suspensas ou encerradas durante os testes.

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
        root.addView(chip("BOMBI  •  VERSÃO BETA ANTECIPADA", GlassUi.accent),
            LinearLayout.LayoutParams(WRAP, WRAP))
        root.addView(heading("Acesso exclusivo", "Coloque seu usuário e senha autorizados para continuar.", 32f),
            lp(MATCH, WRAP, top = 18))
        root.addView(stage(listOf(R.drawable.bombi_scene), "Bombi Beta", 176, "BOMBI BETA 🐾"),
            lp(MATCH, WRAP, top = 22, bottom = 18))

        val panel = card(padding = 20)
        panel.addView(txt("ENTRAR NA BETA", 11.5f, GlassUi.accent, 700, 0.08f))
        panel.addView(txt("Usuário", 13.5f, GlassUi.muted, 600), lp(MATCH, WRAP, top = 16, bottom = 6))
        val username = EditText(this).apply {
            hint = "Seu nome de usuário"
            textSize = 16f
            setSingleLine(true)
            setTextColor(GlassUi.ink)
            setHintTextColor(GlassUi.muted)
            typeface = GlassUi.font(500)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GlassUi.glass(context, 16f, strong = true)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_NEXT
        }
        panel.addView(username, lp(MATCH, WRAP))
        panel.addView(txt("Senha", 13.5f, GlassUi.muted, 600), lp(MATCH, WRAP, top = 14, bottom = 6))
        val password = EditText(this).apply {
            hint = "Sua senha"
            textSize = 16f
            setSingleLine(true)
            setTextColor(GlassUi.ink)
            setHintTextColor(GlassUi.muted)
            typeface = GlassUi.font(500)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GlassUi.glass(context, 16f, strong = true)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        }
        panel.addView(password, lp(MATCH, WRAP))
        loginStatus = txt("Acesso restrito a participantes autorizados.", 12.5f, GlassUi.muted, 400, 0f, 3)
        panel.addView(loginStatus!!, lp(MATCH, WRAP, top = 12))
        panel.addView(btn("Entrar na Beta  →", Look.PRIMARY) {
            val userValue = username.text.toString().trim()
            val passValue = password.text.toString()
            if (userValue.length !in 3..32 || passValue.length < 8) {
                loginStatus?.text = "Confira o usuário e a senha."
                loginStatus?.setTextColor(GlassUi.warning)
            } else if (!loginBusy) {
                loginBusy = true
                loginStatus?.text = "Verificando acesso..."
                loginStatus?.setTextColor(GlassUi.muted)
                Thread {
                    try {
                        val result = betaRequest(JSONObject()
                            .put("action", "login")
                            .put("username", userValue)
                            .put("password", passValue)
                            .put("device_model", Build.MODEL ?: "Desconhecido")
                            .put("device_name", currentDeviceName())
                            .put("android_version", "Android " + (Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT.toString()))
                            .put("device_installation_id", deviceInstallationId()))
                        val status = result.optInt("_http_status", 500)
                        val token = result.optString("token", "")
                        runOnUiThread {
                            loginBusy = false
                            if (status in 200..299 && token.matches(Regex("[a-f0-9]{64}"))) {
                                betaSessionToken = token
                                saveBetaSessionToken(token)
                                betaRole = result.optString("role", "beta")
                                startDeviceHeartbeat()
                                password.text?.clear()
                                loginStatus = null
                                screen = if (prefs.getBoolean("intro_done", false)) 6 else 0
                                render(animate = true)
                            } else {
                                loginStatus?.text = result.optString("error", "Não foi possível validar o acesso.")
                                loginStatus?.setTextColor(GlassUi.warning)
                            }
                        }
                    } catch (_: Exception) {
                        runOnUiThread {
                            loginBusy = false
                            loginStatus?.text = "Sem conexão. Verifique a internet e tente novamente."
                            loginStatus?.setTextColor(GlassUi.warning)
                        }
                    }
                }.start()
            }
        }, lp(MATCH, WRAP, top = 16))
        root.addView(panel, lp(MATCH, WRAP, top = 8))
        root.addView(txt("Beta privada • sem cadastro público", 12f, GlassUi.muted).apply {
            gravity = Gravity.CENTER
        }, lp(MATCH, WRAP, top = 18))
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
                    prefs.edit().remove("beta_session_token_enc").apply()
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
                addView(txt(title, 15.5f, GlassUi.ink, 600, 0f, 2))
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
        for (step in 1..5) {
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
                visibility = if (step <= screen) View.VISIBLE else View.INVISIBLE
            }
            seg.addView(fill, FrameLayout.LayoutParams(MATCH, MATCH))
            if (step == screen && animating) {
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
        val titles = mapOf(
            1 to Triple("ETAPA 1 DE 5", "Deixe o Bombi aparecer ✨", "Ative a permissão de sobreposição para o gatinho ficar visível enquanto você usa outros aplicativos."),
            2 to Triple("ETAPA 2 DE 5", "Notificações 🔔", "Permita a notificação do serviço para o Android mostrar quando o Bombi estiver ativo."),
            3 to Triple("ETAPA 3 DE 5", "Teclado e patinhas ⌨️", "Ative o serviço de acessibilidade. Ele detecta as teclas sem bloquear a digitação nos outros aplicativos."),
            4 to Triple("ETAPA 4 DE 5", "Movimento do mouse 🖱️", "O modo avançado usa o Shizuku para acompanhar o ponteiro. É opcional e pode ser configurado depois."),
            5 to Triple("ETAPA 5 DE 5", "Quase pronto! 🐾", "Confira as permissões e evite que o Android suspenda o Bombi em segundo plano.")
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
                nextButton(root, "Pular Shizuku e continuar  →", 5)
            }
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
            val line = mapOf("🤖" to "spark", "🎡" to "wheel", "👤" to "user", "⌨️" to "keyboard", "🖱️" to "mouse", "▰" to "pad")[icon]
            addView(if (line == null) iconTile(icon, 40) else ImageView(context).apply {
                setImageDrawable(LineIcon(line, GlassUi.accent, dp(22)))
                scaleType = ImageView.ScaleType.CENTER
                background = GlassUi.tinted(context, GlassUi.accent)
            }, LinearLayout.LayoutParams(dp(40), dp(40)))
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
        root.addView(heading("Bombi AI 🤖", "Uma IA feita exclusivamente para o Bombi Cat Mobile."), lp(MATCH, WRAP, top = 18))
        val balance = aiProfile.optInt("messages", 0)
        val quota = card(padding = 16)
        quota.addView(txt("SEU SALDO", 11.5f, GlassUi.accent, 700, 0.08f))
        quota.addView(txt("$balance mensagens disponíveis", 19f, GlassUi.ink, 700), lp(MATCH, WRAP, top = 6))
        quota.addView(btn("Girar roleta diária", Look.GLASS) { loadBombiProfile { p -> aiProfile = p; go(9) } }, lp(MATCH, WRAP, top = 10))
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
        if (profileLoading) return
        if (!betaSessionToken.isNullOrBlank()) {
            profileLoading = true
            Toast.makeText(this, "Carregando…", Toast.LENGTH_SHORT).show()
        }
        accountRequest("profile_get") { result ->
            profileLoading = false
            val profile = result.optJSONObject("profile")
            if (profile != null) callback(profile)
            else {
                Toast.makeText(this, result.optString("error", "Não foi possível carregar o perfil."), Toast.LENGTH_SHORT).show()
                callback(aiProfile)
            }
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
        root.addView(heading("Seu perfil 🐾", "Escolha como você aparece na comunidade Bombi."), lp(MATCH, WRAP, top = 18))
        val selectedFrame = prefs.getString("profile_frame", "") ?: ""
        val frameColor = when (selectedFrame) {
            "frame_blue" -> Color.rgb(65, 150, 255)
            "frame_stars" -> Color.rgb(174, 125, 255)
            "frame_rainbow" -> Color.rgb(255, 115, 170)
            else -> GlassUi.accent
        }
        val profilePreview = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(16))
            background = GradientDrawable().apply {
                setColor(Color.argb(35, 255, 255, 255))
                cornerRadius = dp(24).toFloat()
                setStroke(dp(if (selectedFrame.isEmpty()) 1 else 3), frameColor)
            }
        }
        val profileBanner = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(31, 76, 150), Color.rgb(92, 76, 190), Color.rgb(35, 145, 190))).apply { cornerRadius = dp(18).toFloat() }
            addView(txt("BOMBI COMMUNITY  ✦", 11f, Color.WHITE, 800, 0.12f),
                FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM or Gravity.START).apply { leftMargin = dp(14); bottomMargin = dp(12) })
        }
        profilePreview.addView(profileBanner, lp(MATCH, dp(88), bottom = 14))
        val avatar = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE); setStroke(dp(3), frameColor) }
            clipToOutline = true
            setImageResource(android.R.drawable.sym_def_app_icon)
        }
        loadAvatarInto(avatar, aiProfile.optString("avatar_url").takeIf { it.isNotBlank() })
        profilePreview.addView(avatar, lp(dp(92), dp(92), bottom = 10))
        profilePreview.addView(btn("Alterar foto de perfil", Look.GLASS) { chooseProfileAvatar() }, lp(MATCH, WRAP, bottom = 10))
        profilePreview.addView(txt("${aiProfile.optString("name", prefs.getString("profile_name", "Bombi Lover"))}", 18f, GlassUi.ink, 700))
        profilePreview.addView(txt("@${aiProfile.optString("username", "seu_usuario")}", 12f, GlassUi.accent, 600), lp(MATCH, WRAP, top = 3))
        profilePreview.addView(txt("${aiProfile.optInt("posts_count", 0)} publicações  •  ${aiProfile.optInt("friends_count", 0)} amigos", 11.5f, GlassUi.muted), lp(MATCH, WRAP, top = 5))
        profilePreview.addView(txt(aiProfile.optString("bio", prefs.getString("profile_bio", "Sua bio aparece aqui.")), 13f, GlassUi.muted), lp(MATCH, WRAP, top = 6))
        root.addView(profilePreview, lp(MATCH, WRAP, top = 14))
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
            setText(aiProfile.optString("bio", prefs.getString("profile_bio", "")))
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
                        if (asset.startsWith("http")) {
                            prefs.edit().putString("profile_font", item.optString("slug")).apply()
                            Toast.makeText(this, "Fonte selecionada. A aplicação visual completa depende da integração do arquivo ao tema.", Toast.LENGTH_LONG).show()
                            refresh()
                        } else Toast.makeText(this, "Esta fonte ainda não tem arquivo associado.", Toast.LENGTH_SHORT).show()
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
            sendBroadcast(Intent(ACTION_TEXTURE_CHANGED).setPackage(packageName).putExtra(EXTRA_TEXTURE_KIND, "accessory"))
            Toast.makeText(this, "Acessório removido", Toast.LENGTH_SHORT).show()
        })
        root.addView(png, lp(MATCH, WRAP, top = 14))

        if (betaRole == "creator_admin" && packageName.endsWith(".creator")) {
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
        if (betaRole != "creator_admin" || !packageName.endsWith(".creator")) {
            root.addView(txt("Este painel está disponível somente no aplicativo Creator com uma conta Creator Admin.", 13f, GlassUi.warning))
            return
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(backButton { go(8) })
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(chip("CREATOR ADMIN", GlassUi.accent))
        root.addView(top, lp(MATCH, WRAP))
        root.addView(heading("Bombi Creator Studio", "Crie e organize os itens oficiais do Bombi Cat."), lp(MATCH, WRAP, top = 18))
        root.addView(txt("Gerencie molduras, fontes e acessórios. Defina nome, descrição, arquivo, ordem e publicação.", 13f, GlassUi.muted), lp(MATCH, WRAP, top = 8))
        loadCreatorDeviceManagement(root)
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

    private fun buildDailyRoulette(root: LinearLayout) {
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(backButton { go(6) })
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        top.addView(chip("RECOMPENSA DIÁRIA", GlassUi.accent))
        root.addView(top, lp(MATCH, WRAP))
        root.addView(heading("Roleta diária", "Uma tentativa por dia. Os prêmios são adicionados automaticamente."), lp(MATCH, WRAP, top = 18))
        val balance = card(padding = 16)
        balance.addView(txt("SALDO ATUAL", 11.5f, GlassUi.accent, 700, 0.08f))
        balance.addView(txt("${aiProfile.optInt("messages", 0)} mensagens", 20f, GlassUi.ink, 700), lp(MATCH, WRAP, top = 6))
        root.addView(balance, lp(MATCH, WRAP, top = 14))
        val wheel = RewardWheelView()
        val wheelCard = card()
        wheelCard.gravity = Gravity.CENTER
        wheelCard.addView(wheel, lp(dp(190), dp(190)))
        wheelCard.addView(txt("10 • 15 • 20 • 30 • 50 mensagens\nMolduras especiais raras", 14f, GlassUi.muted, 500).apply { gravity = Gravity.CENTER },
            lp(MATCH, WRAP, top = 14))
        val canRoll = aiProfile.optBoolean("can_roll", true)
        wheelCard.addView(btn(if (canRoll) "GIRAR AGORA" else "VOLTE AMANHÃ", Look.PRIMARY) {
            if (!aiProfile.optBoolean("can_roll", true)) {
                Toast.makeText(this, "Você já girou hoje. Volte amanhã!", Toast.LENGTH_SHORT).show()
                return@btn
            }
            val animator = android.animation.ObjectAnimator.ofFloat(wheel, View.ROTATION, 0f, 1440f)
            animator.duration = 2400
            animator.start()
            accountRequest("roulette") { result ->
                val claimed = result.optBoolean("claimed", false)
                val prize = result.optString("reward", result.optString("error", "Não foi possível girar."))
                val p = result.optJSONObject("profile")
                if (p != null) aiProfile = p
                Toast.makeText(this, if (claimed) "🎉 Você ganhou: $prize!" else prize, Toast.LENGTH_LONG).show()
                refresh()
            }
        }, lp(MATCH, WRAP, top = 18))
        root.addView(wheelCard, lp(MATCH, WRAP, top = 14))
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

    private fun rounded(radius: Int, vararg colors: Int) = GradientDrawable(GradientDrawable.Orientation.TL_BR, colors)
        .apply { cornerRadius = dp(radius).toFloat(); setStroke(dp(1), Color.argb(55, 232, 190, 94)) }

    private fun quickTile(icon: String, label: String, color: Int, target: Int): View = txt(label, 13f, GlassUi.ink, 600).apply {
        gravity = Gravity.CENTER
        setPadding(dp(6), dp(18), dp(6), dp(16))
        background = GlassUi.glass(context, 24f, strong = true)
        setCompoundDrawablesWithIntrinsicBounds(null, LineIcon(icon, color, dp(30)), null, null)
        compoundDrawablePadding = dp(10)
        GlassUi.elevate(this, 5f)
        GlassUi.asButton(this)
        GlassUi.pressable(this, onClick = { openTab(target) })
    }

    private fun buildHome(root: LinearLayout) {
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            background = rounded(32, Color.rgb(33, 82, 60), Color.rgb(12, 34, 27))
            GlassUi.elevate(this, 14f)
        }
        hero.addView(txt("❄  Edição de Natal", 12.5f, GlassUi.accentLight, 600))
        hero.addView(txt("Um Natal cheio de magia para o Bombi.", 25f, Color.WHITE, 700, -0.02f), lp(MATCH, WRAP, top = 8))
        hero.addView(txt("Neve caindo, luzes festivas e o gorro especial do seu gatinho.", 13.5f, Color.rgb(190, 214, 201)), lp(MATCH, WRAP, top = 6))
        val picture = tile(R.drawable.bombi_scene, "Bongo Cat e Bombi")
        hero.addView(picture, lp(MATCH, dp(210), top = 14))
        GlassUi.floatLoop(picture, 4f, 2600L, 0L)
        hero.addView(btn("Ligar Bombi", Look.PRIMARY) { enableOverlayAndStart() }, lp(MATCH, WRAP, top = 16))
        val pair = LinearLayout(this)
        pair.addView(btn("Configurar") { go(0) }, lp(0, WRAP, end = 5).also { it.weight = 1f })
        pair.addView(btn("Desligar") {
            stopService(Intent(this, OverlayService::class.java))
            Toast.makeText(this, "Bombi desligado", Toast.LENGTH_SHORT).show()
        }, lp(0, WRAP, start = 5).also { it.weight = 1f })
        hero.addView(pair, lp(MATCH, WRAP, top = 10))
        root.addView(hero, lp(MATCH, WRAP))

        val tiles = LinearLayout(this)
        tiles.addView(quickTile("spark", "Bombi IA", GlassUi.accent, 7), lp(0, WRAP, end = 5).also { it.weight = 1f })
        tiles.addView(quickTile("wheel", "Roleta diária", GlassUi.warning, 9), lp(0, WRAP, start = 5, end = 5).also { it.weight = 1f })
        tiles.addView(quickTile("user", "Comunidade", GlassUi.success, 8), lp(0, WRAP, start = 5).also { it.weight = 1f })
        root.addView(tiles, lp(MATCH, WRAP, top = 14))

        root.addView(txt("Aparência", 20f, GlassUi.ink, 700, -0.01f), lp(MATCH, WRAP, top = 26, bottom = 10))
        val looks = card(padding = 16, radius = 26f)
        looks.addView(listRow("⌨️", "Imagem do teclado", "Escolha uma foto da galeria") { chooseTexture("keyboard") })
        looks.addView(divider(54))
        looks.addView(listRow("🖱️", "Imagem do mouse", "Escolha uma foto da galeria") { chooseTexture("mouse") })
        looks.addView(divider(54))
        looks.addView(listRow("▰", "Imagem do mousepad", "Personalize o apoio do mouse") { chooseTexture("mousepad") })
        root.addView(looks, lp(MATCH, WRAP))
        root.addView(creatorCard(), lp(MATCH, WRAP, top = 20))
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
        GlassUi.assets = applicationContext.assets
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
        setupWindow()
        skipResumeRefresh = true
        render(animate = true)
        handlePendingTexturePicker(intent)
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
            screen == 8 || screen == 9 || screen == 7 -> go(6)
            screen in 1..5 -> go(screen - 1)
            screen == 0 && prefs.getBoolean("intro_done", false) -> go(6)
            else -> super.onBackPressed()
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handlePendingTexturePicker(intent)
    }

    private fun handlePendingTexturePicker(intent: Intent?) {
        val kind = intent?.getStringExtra(EXTRA_PICK_TEXTURE_KIND) ?: return
        intent.removeExtra(EXTRA_PICK_TEXTURE_KIND)
        chooseTexture(kind)
    }

    override fun onResume() {
        super.onResume()
        if (skipResumeRefresh) {
            skipResumeRefresh = false
            if (betaSessionToken != null) startDeviceHeartbeat()
            return
        }
        if (betaSessionToken != null) {
            validateBetaSession()
            startDeviceHeartbeat()
        }
        if (screen in 1..5) refresh()
    }

    override fun onPause() {
        stopDeviceHeartbeat()
        super.onPause()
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
