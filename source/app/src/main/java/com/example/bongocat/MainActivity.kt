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
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private var pendingTextureKind = "keyboard"
    private var screen = 0
    private var refreshingTutorial = false
    private val prefs by lazy { getSharedPreferences("bongo_custom", MODE_PRIVATE) }

    companion object {
        const val ACTION_TEXTURE_CHANGED = "com.example.bongocat.TEXTURE_CHANGED"
        const val EXTRA_TEXTURE_KIND = "texture_kind"
        const val EXTRA_PICK_TEXTURE_KIND = "pick_texture_kind"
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
            typeface = Typeface.create("sans-serif-rounded", if (bold) Typeface.BOLD else Typeface.NORMAL)
            setLineSpacing(dp(3).toFloat(), 1.02f)
        }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(17), dp(18), dp(17))
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xF8FFFFFF.toInt(), 0xEFFFFFFF.toInt())).apply {
            cornerRadius = dp(24).toFloat()
            setStroke(dp(1), 0xBFFFFFFF.toInt())
        }
        elevation = dp(4).toFloat()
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
            in 1..5 -> buildTutorial(content)
            else -> buildHome(content)
        }
        return ScrollView(this).apply { isFillViewport = true; addView(content) }
    }

    private fun buildWelcome(root: LinearLayout) {
        root.addView(heading("BEM-VINDO AO BOMBI", "Seu novo companheiro chegou! 🐾",
            "Um gatinho que acompanha você enquanto usa o celular. Vamos configurar tudo juntos?"))
        addHero(root)
        val info = card()
        info.addView(label("PREPARADO PARA COMEÇAR?", 11f, pink, true))
        info.addView(label("É só seguir as etapas.", 20f, ink, true),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        info.addView(label("Vamos mostrar para que serve cada permissão, como ativar o teclado, o mouse e o Shizuku. Você pode rever tudo depois em Configurar.", 14f, muted),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(7) })
        root.addView(info, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
        root.addView(button("Próximo  →", true) { screen = 1; render() },
            LinearLayout.LayoutParams(-1, dp(54)))
    }

    private fun tutorialCard(root: LinearLayout, number: String, title: String, body: String, action: String, onAction: () -> Unit) {
        val item = card()
        item.orientation = LinearLayout.VERTICAL
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val badge = TextView(this).apply {
            text = number
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = rounded(pink, 18)
        }
        top.addView(badge, LinearLayout.LayoutParams(dp(42), dp(42)))
        top.addView(label(title, 18f, ink, true), LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(12) })
        item.addView(top)
        item.addView(label(body, 14f, muted), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        item.addView(button(action, true, onAction), LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(14) })
        root.addView(item, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
    }

    private fun isBombiAccessibilityEnabled(): Boolean {
        return try {
            val manager = getSystemService(ACCESSIBILITY_SERVICE) as AccessibilityManager
            manager.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                .any { it.resolveInfo.serviceInfo.packageName == packageName &&
                    it.resolveInfo.serviceInfo.name.endsWith("KeyCaptureService") }
        } catch (_: Exception) { false }
    }

    private fun statusRow(root: LinearLayout, title: String, enabled: Boolean, detail: String) {
        val row = card()
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val mark = label(if (enabled) "✓" else "○", 23f, if (enabled) Color.rgb(55, 160, 112) else pink, true)
        row.addView(mark, LinearLayout.LayoutParams(dp(34), -2))
        val copy = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(label(title, 15f, ink, true))
            addView(label(detail, 12f, muted), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3) })
        }
        row.addView(copy, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(9) })
    }

    private fun addTutorialIllustration(root: LinearLayout, imageIds: List<Int>, description: String) {
        val frame = card().apply {
            gravity = Gravity.CENTER
            background = rounded(Color.WHITE, 24, Color.rgb(250, 224, 235))
            setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        imageIds.forEach { imageId ->
            val art = ImageView(this).apply {
                setImageResource(imageId)
                scaleType = ImageView.ScaleType.FIT_CENTER
                contentDescription = description
            }
            row.addView(art, LinearLayout.LayoutParams(0, dp(124), 1f).apply {
                setMargins(dp(4), dp(2), dp(4), dp(2))
            })
        }
        frame.addView(row, LinearLayout.LayoutParams(-1, dp(128)))
        root.addView(frame, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(16)
            bottomMargin = dp(4)
        })
    }

    private fun addStepProgress(root: LinearLayout) {
        val progress = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        for (step in 1..5) {
            val segment = View(this).apply {
                background = rounded(
                    if (step <= screen) pink else Color.rgb(239, 220, 229),
                    8
                )
            }
            progress.addView(segment, LinearLayout.LayoutParams(0, dp(5), 1f).apply {
                setMargins(dp(3), dp(2), dp(3), dp(2))
            })
        }
        root.addView(progress, LinearLayout.LayoutParams(-1, dp(10)).apply {
            topMargin = dp(12)
        })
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
        root.addView(heading(copy.first, copy.second, copy.third))
        addStepProgress(root)

        when (screen) {
            1 -> {
                addTutorialIllustration(root, listOf(R.drawable.bombi_original_scene), "Bombi sobre os aplicativos")
                tutorialCard(root, "1", "Exibir sobre outros apps",
                    "Toque abaixo. Nas configurações do Android, encontre Bombi e permita “Exibir sobre outros apps”. Depois volte para continuar.",
                    if (Settings.canDrawOverlays(this)) "Permissão ativada ✓" else "Abrir permissão") {
                    if (!Settings.canDrawOverlays(this)) {
                        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                    } else Toast.makeText(this, "Essa permissão já está ativada!", Toast.LENGTH_SHORT).show()
                }
                root.addView(button("Próxima etapa  →", true) { screen = 2; render() },
                    LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(16) })
            }
            2 -> {
                addTutorialIllustration(root, listOf(R.drawable.bombi_character), "Bombi e notificações")
                tutorialCard(root, "2", "Permitir notificações",
                    "No Android 13 ou superior, toque em permitir quando o sistema pedir. Isso mantém visível o aviso de que o Bombi está funcionando.",
                    if (Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) "Notificações liberadas ✓" else "Ativar notificações") {
                    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 100)
                    } else Toast.makeText(this, "Notificações já liberadas ou não exigidas.", Toast.LENGTH_SHORT).show()
                }
                root.addView(button("Próxima etapa  →", true) { screen = 3; render() },
                    LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(16) })
            }
            3 -> {
                addTutorialIllustration(root, listOf(R.drawable.bombi_paw_right, R.drawable.bombi_character), "Patinha do Bombi e personagem")
                tutorialCard(root, "3", "Ativar o serviço Bombi",
                    "Abra as configurações de acessibilidade, encontre Bombi e ligue o serviço. Leia o aviso do Android e confirme. O serviço só observa os eventos para animar o personagem; não consome as teclas.",
                    if (isBombiAccessibilityEnabled()) "Acessibilidade ativada ✓" else "Abrir acessibilidade") {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                root.addView(button("Próxima etapa  →", true) { screen = 4; render() },
                    LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(16) })
            }
            4 -> {
                addTutorialIllustration(root, listOf(R.drawable.bombi_mouse, R.drawable.bombi_paw_left), "Mouse e braço do Bombi")
                tutorialCard(root, "4", "Configurar o mouse avançado",
                    "Para acompanhar o movimento global do mouse, instale e inicie o Shizuku e autorize o Bombi. Se não quiser usar agora, pule esta etapa: o restante do aplicativo continua disponível.",
                    "Abrir Shizuku") { configureShizuku() }
                root.addView(button("Pular Shizuku e continuar  →", true) { screen = 5; render() },
                    LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(10) })
            }
            5 -> {
                addTutorialIllustration(root, listOf(R.drawable.bombi_scene), "Bombi pronto para iniciar")
                statusRow(root, "Exibir sobre outros apps", Settings.canDrawOverlays(this),
                    if (Settings.canDrawOverlays(this)) "Permissão liberada" else "Volte à etapa 1 para liberar")
                statusRow(root, "Teclado e acessibilidade", isBombiAccessibilityEnabled(),
                    if (isBombiAccessibilityEnabled()) "Serviço Bombi ativado" else "Ative na etapa 3 para animar as teclas")
                val notificationsAllowed = Build.VERSION.SDK_INT < 33 ||
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                statusRow(root, "Notificações", notificationsAllowed,
                    if (notificationsAllowed) "Liberadas ou não exigidas nesta versão do Android" else "Ative na etapa 2")
                val shizukuInstalled = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api") != null
                statusRow(root, "Shizuku (opcional)", shizukuInstalled,
                    if (shizukuInstalled) "Aplicativo encontrado; inicie o serviço e autorize o Bombi" else "Não instalado — o modo avançado do mouse pode ser configurado depois")
                tutorialCard(root, "DICA", "Evitar que o Android pause o Bombi",
                    "Se o gatinho sumir depois de algum tempo, abra as informações do Bombi, entre em Bateria e selecione “Sem restrições” ou a opção equivalente do seu aparelho.",
                    "Abrir configurações do Bombi") { openAppDetails(packageName) }
                root.addView(button("Verificar novamente", false) { render() },
                    LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(12) })
                root.addView(button("Concluir  •  Abrir Bombi", true) {
                    prefs.edit().putBoolean("intro_done", true).apply()
                    screen = 6
                    render()
                }, LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(9) })
            }
        }
        if (screen > 1) {
            root.addView(button("← Voltar", false) { screen -= 1; render() },
                LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(10) })
        }
    }

    private fun sectionTitle(root: LinearLayout, text: String) {
        root.addView(label(text.uppercase(), 11f, pink, true),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18); bottomMargin = dp(8); leftMargin = dp(3) })
    }

    private fun buildHome(root: LinearLayout) {
        root.addView(heading("BOMBI  •  SEU GATINHO", "TELA PRINCIPAL", "Seu companheiro está pronto para brincar."))
        val hero = card()
        val art = ImageView(this).apply {
            setImageResource(R.drawable.bombi_scene)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Bongo Cat e Bombi"
        }
        hero.addView(art, LinearLayout.LayoutParams(-1, dp(205)))
        hero.addView(label("BOMBI 🐾", 19f, ink, true).apply { gravity = Gravity.CENTER })
        root.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })

        val controls = card()
        controls.addView(label("SEU COMPANHEIRO", 11f, pink, true))
        controls.addView(button("🐾  Ligar Bombi", true) { enableOverlayAndStart() },
            LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(10) })
        controls.addView(button("⚙  Configurar", false) {
            screen = 0
            render()
        }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(9) })
        controls.addView(button("Desligar Bombi", false) {
            stopService(Intent(this, OverlayService::class.java))
            Toast.makeText(this, "Bombi desligado", Toast.LENGTH_SHORT).show()
        }, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(8) })
        root.addView(controls, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        sectionTitle(root, "Bongo Cat • aparência")
        val looks = card()
        val previews = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        listOf(R.drawable.bombi_character, R.drawable.bombi_mouse, R.drawable.bombi_paw_left).forEach { imageId ->
            val image = ImageView(this).apply { setImageResource(imageId); scaleType = ImageView.ScaleType.FIT_CENTER }
            previews.addView(image, LinearLayout.LayoutParams(0, dp(84), 1f).apply { setMargins(dp(3), dp(4), dp(3), dp(4)) })
        }
        looks.addView(previews)
        looks.addView(label("Personalize as imagens usadas pelo teclado e pelo mouse.", 13f, muted))
        looks.addView(button("Escolher imagem do teclado", false) { chooseTexture("keyboard") },
            LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(9) })
        looks.addView(button("Escolher imagem do mouse", false) { chooseTexture("mouse") },
            LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(8) })
        root.addView(looks, LinearLayout.LayoutParams(-1, -2))
        root.addView(label("Bombi • feito com carinho.", 12f, muted).apply { gravity = Gravity.CENTER },
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })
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
        screen = if (prefs.getBoolean("intro_done", false)) 6 else 0
        render()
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
        if (screen in 1..5) render()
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

    private fun openAppDetails(packageNameToOpen: String) {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageNameToOpen")))
        } catch (_: Exception) {
            Toast.makeText(this, "Não foi possível abrir as informações desse aplicativo.", Toast.LENGTH_LONG).show()
        }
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
        if (requestCode == 100) { if (screen in 1..5) render() else startBombiService() }
    }
}
