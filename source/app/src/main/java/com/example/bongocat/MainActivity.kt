package com.example.bongocat

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private var pendingTextureKind = "keyboard"
    private var screen = 0
    private val prefs by lazy { getSharedPreferences("bongo_custom", MODE_PRIVATE) }

    companion object {
        const val ACTION_TEXTURE_CHANGED = "com.example.bongocat.TEXTURE_CHANGED"
        const val EXTRA_TEXTURE_KIND = "texture_kind"
        const val ACTION_SKIN_CHANGED = "com.example.bongocat.SKIN_CHANGED"
        const val EXTRA_SKIN_ID = "skin_id"
        private const val PICK_TEXTURE = 401
    }

    private val ink = Color.rgb(55, 43, 52)
    private val muted = Color.rgb(132, 112, 125)
    private val pink = Color.rgb(232, 119, 157)
    private val pale = Color.rgb(255, 239, 246)
    private val pageBg = Color.rgb(255, 247, 251)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun rounded(color: Int, radius: Int = 22, stroke: Int = Color.TRANSPARENT) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
        }

    private fun label(value: String, size: Float, color: Int = ink, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif-rounded", Typeface.BOLD)
            setLineSpacing(dp(3).toFloat(), 1.02f)
        }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(17), dp(18), dp(17))
        background = rounded(Color.WHITE, 24, Color.rgb(250, 224, 235))
        elevation = dp(3).toFloat()
    }

    private fun button(title: String, primary: Boolean = false, onClick: () -> Unit) =
        Button(this).apply {
            text = title
            textSize = 14f
            isAllCaps = false
            typeface = Typeface.create("sans-serif-rounded", Typeface.BOLD)
            setTextColor(if (primary) Color.WHITE else ink)
            background = rounded(if (primary) pink else pale, 17, if (primary) pink else Color.rgb(248, 220, 232))
            setPadding(dp(12), dp(9), dp(12), dp(9))
            setOnClickListener { onClick() }
        }

    private fun heading(kicker: String, title: String, subtitle: String): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(kicker.uppercase(), 11f, pink, true))
            addView(label(title, 29f, ink, true), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(7) })
            addView(label(subtitle, 14f, muted), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(7) })
        }

    private fun addHero(parent: LinearLayout, original: Boolean = false) {
        val frame = card().apply {
            gravity = Gravity.CENTER
            background = rounded(Color.WHITE, 26, Color.rgb(250, 224, 235))
        }
        val art = ImageView(this).apply {
            setImageResource(if (original) R.drawable.bombi_original_scene else R.drawable.bombi_scene)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Bombi, gatinho companheiro"
        }
        frame.addView(art, LinearLayout.LayoutParams(-1, dp(if (original) 190 else 205)))
        parent.addView(frame, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18); bottomMargin = dp(16) })
    }

    private fun buildPage(): ScrollView {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(30))
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(255, 245, 250), Color.rgb(250, 239, 255), Color.rgb(255, 249, 251)))
        }
        when (screen) {
            0 -> buildWelcome(content)
            1 -> buildTutorial(content)
            else -> buildHome(content)
        }
        return ScrollView(this).apply { isFillViewport = true; addView(content) }
    }

    private fun buildWelcome(root: LinearLayout) {
        root.addView(heading("BEM-VINDO AO SEU NOVO COMPANHEIRO", "Oi! Eu sou o Bombi. 🐾",
            "Um gatinho que fica pertinho do seu celular e reage ao teclado e ao mouse."))
        addHero(root)
        val info = card()
        info.addView(label("UM CANTINHO FEITO PARA VOCÊ", 11f, pink, true))
        info.addView(label("Seu setup, agora com mais fofura.", 20f, ink, true),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        info.addView(label("Prepare o Bombi, escolha como ele aparece e aprenda a ativar as animações. Você pode mudar as opções depois.", 14f, muted),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(7) })
        root.addView(info, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
        root.addView(button("Aceitar opções  •  Continuar", true) { screen = 1; render() },
            LinearLayout.LayoutParams(-1, dp(54)))
        root.addView(label("Você pode alterar tudo nas configurações depois.", 12f, muted).apply { gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
    }

    private fun tutorialStep(root: LinearLayout, number: String, title: String, body: String) {
        val item = card()
        item.orientation = LinearLayout.HORIZONTAL
        val badge = TextView(this).apply {
            text = number
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = rounded(pink, 18)
        }
        item.addView(badge, LinearLayout.LayoutParams(dp(44), dp(44)))
        val copy = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(title, 17f, ink, true))
            addView(label(body, 13f, muted), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) })
        }
        item.addView(copy, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(13) })
        root.addView(item, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
    }

    private fun buildTutorial(root: LinearLayout) {
        root.addView(heading("GUIA RÁPIDO  •  3 PASSOS", "Tudo certo? ✨",
            "É rapidinho! Veja como deixar o Bombi funcionando."))
        addHero(root, true)
        tutorialStep(root, "1", "Permitir sobre outros apps",
            "Toque em Ligar Bombi. Se o Android pedir, permita que ele apareça por cima dos aplicativos e volte ao Bombi.")
        tutorialStep(root, "2", "Ativar teclado e mouse",
            "Abra as configurações de acessibilidade e habilite o serviço do Bombi para receber os eventos que o Android disponibiliza.")
        tutorialStep(root, "3", "Personalizar seu gatinho",
            "Na janela flutuante, abra Opções para ajustar tamanho, modo compacto, cores e comportamento. O modo avançado de mouse pode usar Shizuku.")
        root.addView(button("Tudo certo?  •  Entrar no Bombi", true) {
            prefs.edit().putBoolean("intro_done", true).apply()
            screen = 2
            render()
        }, LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(18) })
        root.addView(button("Pular tutorial", false) {
            prefs.edit().putBoolean("intro_done", true).apply()
            screen = 2
            render()
        }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(8) })
    }

    private fun sectionTitle(root: LinearLayout, text: String) {
        root.addView(label(text.uppercase(), 11f, pink, true),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18); bottomMargin = dp(8); leftMargin = dp(3) })
    }

    private fun buildHome(root: LinearLayout) {
        root.addView(heading("BOMBI  •  CAT COMPANION", "TELA PRINCIPAL", "Seu mascote está a um toque de distância."))
        val hero = card()
        hero.addView(label("SEU COMPANHEIRO", 11f, pink, true))
        val art = ImageView(this).apply {
            setImageResource(R.drawable.bombi_scene)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        hero.addView(art, LinearLayout.LayoutParams(-1, dp(180)).apply { topMargin = dp(8) })
        hero.addView(label("Pequeno no tamanho. Gigante na fofura. 🐾", 15f, ink, true).apply { gravity = Gravity.CENTER })
        root.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })

        val start = card()
        start.addView(label("PRONTO PARA COMEÇAR?", 11f, pink, true))
        start.addView(label("Ligar Bombi", 21f, ink, true), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) })
        start.addView(label("Mostre o gatinho por cima dos seus aplicativos.", 13f, muted),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) })
        start.addView(button("🐾  Ligar Bombi", true) { enableOverlayAndStart() },
            LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(13) })
        start.addView(button("Desligar Bombi", false) {
            stopService(Intent(this, OverlayService::class.java))
            Toast.makeText(this, "Bombi desligado", Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(8) })
        root.addView(start, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        sectionTitle(root, "Personalizar")
        val skins = card()
        skins.addView(label("SKINS E APARÊNCIA", 16f, ink, true))
        skins.addView(label("Veja as artes do Bombi e escolha imagens próprias para o teclado e o mouse.", 13f, muted),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) })
        val previews = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        listOf(R.drawable.bombi_character, R.drawable.bombi_mouse).forEach { imageId ->
            val image = ImageView(this).apply { setImageResource(imageId); scaleType = ImageView.ScaleType.FIT_CENTER }
            previews.addView(image, LinearLayout.LayoutParams(0, dp(88), 1f).apply { setMargins(dp(4), dp(8), dp(4), dp(8)) })
        }
        skins.addView(previews)
        skins.addView(button("Escolher imagem do teclado", false) { chooseTexture("keyboard") },
            LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(8) })
        skins.addView(button("Escolher imagem do mouse", false) { chooseTexture("mouse") },
            LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(8) })
        root.addView(skins, LinearLayout.LayoutParams(-1, -2))

        sectionTitle(root, "Janela e fundo")
        val windowCard = card()
        windowCard.addView(label("TIPO DE JANELA", 16f, ink, true))
        windowCard.addView(label("Abra o painel flutuante para alternar entre o modo normal e compacto, mover o Bombi e ajustar o tamanho.", 13f, muted),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) })
        windowCard.addView(button("Abrir opções da janela", true) { startBombiService() },
            LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(10) })
        windowCard.addView(label("FUNDO E TEXTURAS", 16f, ink, true),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(15) })
        windowCard.addView(label("Use suas próprias imagens para personalizar os elementos compatíveis.", 13f, muted))
        root.addView(windowCard, LinearLayout.LayoutParams(-1, -2))

        sectionTitle(root, "Configurações")
        val settings = card()
        settings.addView(label("TECLADO E ACESSIBILIDADE", 16f, ink, true))
        settings.addView(label("Ative o serviço de acessibilidade do Bombi para animar as teclas e receber eventos de ponteiro disponíveis no Android.", 13f, muted),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(5) })
        settings.addView(button("Configurar teclado e mouse", false) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(10) })
        settings.addView(label("MOUSE AVANÇADO  •  SHIZUKU", 15f, ink, true),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(15) })
        settings.addView(label("O modo Shizuku exige o app instalado, serviço iniciado e autorização concedida.", 13f, muted))
        settings.addView(button("Ativar e autorizar Shizuku", true) { configureShizuku() },
            LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(9) })
        settings.addView(button("Abrir configurações do Shizuku", false) {
            val launch = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
            if (launch != null) startActivity(launch)
            else Toast.makeText(this, "Shizuku não encontrado no aparelho.", Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(8) })
        root.addView(settings, LinearLayout.LayoutParams(-1, -2))

        root.addView(label("Bombi • feito para deixar seu celular mais fofo.", 12f, muted).apply { gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(22) })
    }

    private fun render() {
        window.statusBarColor = pageBg
        window.navigationBarColor = pageBg
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        setContentView(buildPage())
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
        if (requestCode == PICK_TEXTURE && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            prefs.edit().putString("texture_$pendingTextureKind", uri.toString()).apply()
            sendBroadcast(Intent(ACTION_TEXTURE_CHANGED).setPackage(packageName).setData(uri).putExtra(EXTRA_TEXTURE_KIND, pendingTextureKind))
            Toast.makeText(this, "Imagem aplicada: $pendingTextureKind", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val trace = java.io.StringWriter().also { error.printStackTrace(java.io.PrintWriter(it)) }.toString()
                prefs.edit().putString("last_fatal_crash", trace.take(6000)).commit()
            } catch (_: Exception) {}
            previousHandler?.uncaughtException(thread, error)
        }
        screen = if (prefs.getBoolean("intro_done", false)) 2 else 0
        render()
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
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
            return
        }
        startBombiService()
    }

    private fun configureShizuku() {
        prefs.edit().putString("mouse_mode", "shizuku").apply()
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Primeiro permita que o Bombi apareça sobre outros apps. Depois toque novamente.", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        startBombiService("com.example.bongocat.CONFIGURE_SHIZUKU")
        val launch = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
        if (launch != null) {
            try { startActivity(launch) } catch (e: Exception) {
                Toast.makeText(this, "Não foi possível abrir Shizuku: ${e.message}", Toast.LENGTH_LONG).show()
            }
        } else Toast.makeText(this, "Instale o Shizuku, inicie o serviço dele e toque novamente para autorizar o Bombi.", Toast.LENGTH_LONG).show()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 100) startBombiService()
    }
}
