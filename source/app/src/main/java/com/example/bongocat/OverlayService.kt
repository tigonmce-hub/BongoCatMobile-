package com.example.bongocat

import android.app.*
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.ScrollView
import android.widget.Toast

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private var root: LinearLayout? = null
    private var controls: LinearLayout? = null
    private var settings: LinearLayout? = null
    private var cat: CatOverlayView? = null
    private lateinit var params: WindowManager.LayoutParams
    private lateinit var catParams: WindowManager.LayoutParams
    private var catSize = 280
    private var compact = false
    private var opacity = 100
    private var stretchX = 1f
    private var stretchY = 1f
    private var mouseSensitivity = 100
    private var mouseSpeed = 155
    private var fixed = false
    private var mouseMode = "safe"
    private var settingsScroll: ScrollView? = null
    private var keyboardColor = Color.WHITE
        private var mouseColor = Color.rgb(205, 205, 208)
    private var mousepadColor = Color.rgb(150, 150, 153)
    private var mouseStyle = 0
    private var rgbEnabled = false
    private val inputReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                KeyCaptureService.ACTION_KEY_TAP -> cat?.keyTap(intent.getIntExtra(KeyCaptureService.EXTRA_KEY_CODE, android.view.KeyEvent.KEYCODE_A))
                KeyCaptureService.ACTION_MOUSE_MOVE -> cat?.globalMouseMove(
                    intent.getFloatExtra(KeyCaptureService.EXTRA_MOUSE_X, 0f),
                    intent.getFloatExtra(KeyCaptureService.EXTRA_MOUSE_Y, 0f)
                )
                KeyCaptureService.ACTION_MOUSE_CLICK -> cat?.mouseClick()
                KeyCaptureService.ACTION_SHORTCUT_TOGGLE -> cat?.visibility = if(cat?.visibility==View.VISIBLE) View.GONE else View.VISIBLE
                KeyCaptureService.ACTION_SHORTCUT_FIXED -> { fixed=!fixed; Toast.makeText(this@OverlayService,if(fixed)"Bombi fixado" else "Bombi livre",Toast.LENGTH_SHORT).show() }
                KeyCaptureService.ACTION_SHORTCUT_SMALLER -> resize(-20)
                KeyCaptureService.ACTION_SHORTCUT_BIGGER -> resize(20)
                MainActivity.ACTION_SKIN_CHANGED -> {
                    val skinId = intent.getStringExtra(MainActivity.EXTRA_SKIN_ID) ?: return
                    cat?.setSkin(skinId)
                }
                MainActivity.ACTION_TEXTURE_CHANGED -> {
                    val kind=intent.getStringExtra(MainActivity.EXTRA_TEXTURE_KIND) ?: return
                    val uri=intent.data
                    cat?.setTexture(kind,uri)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val filter = IntentFilter().apply {
            addAction(KeyCaptureService.ACTION_KEY_TAP)
            addAction(KeyCaptureService.ACTION_MOUSE_MOVE)
            addAction(KeyCaptureService.ACTION_MOUSE_CLICK)
            addAction(MainActivity.ACTION_TEXTURE_CHANGED)
            addAction(MainActivity.ACTION_SKIN_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(inputReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(inputReceiver, filter)
        }
        mouseMode=getSharedPreferences("bongo_custom",MODE_PRIVATE).getString("mouse_mode","safe")?:"safe"
        notification()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        buildOverlay()
    }

    private fun notification() {
        val id = "bongo_cat_overlay"
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(id, "Bombi flutuante", NotificationManager.IMPORTANCE_LOW))
        }
        val n = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, id) else Notification.Builder(this)
        startForeground(7, n.setContentTitle("Bombi está ativo")
            .setContentText("Seu mascote acompanha teclas físicas e eventos de clique acessíveis nos aplicativos.")
            .setSmallIcon(android.R.drawable.ic_menu_view).build())
    }

    private fun label(text: String, size: Float = 14f) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(Color.rgb(54, 48, 50))
        setPadding(10, 8, 10, 8)
    }

    private fun button(text: String, action: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 14f
        gravity = Gravity.CENTER
        setTextColor(Color.rgb(54, 48, 50))
        background = GradientDrawable().apply {
            setColor(Color.rgb(255, 235, 239))
            cornerRadius = 18f
            setStroke(1, Color.rgb(248, 211, 220))
        }
        setPadding(12, 9, 12, 9)
        setOnClickListener { action() }
    }

    private fun buildOverlay() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(8, 8, 8, 8)
            setBackgroundColor(Color.TRANSPARENT)
        }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            orientation = LinearLayout.HORIZONTAL
            setPadding(4, 3, 4, 3)
            background = GradientDrawable().apply { setColor(0xF7FFF7F8.toInt()); cornerRadius = 22f; setStroke(1, 0xFFE8DDE1.toInt()) }
        }
        bar.addView(button("🐾 Bombi") { toggleSettings() })
        bar.addView(button("☰ Opções") { toggleSettings() })
        bar.addView(button("−") { resize(-30) })
        bar.addView(button("+") { resize(30) })
        bar.addView(button("Compacto") { toggleCompact() })
        bar.addView(button("×") { stopSelf() })
        controls = bar

        val settingsPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(8, 6, 8, 6)
            setBackgroundColor(0xF7FFFFFF.toInt())
            visibility = View.GONE
        }
        settings = settingsPanel
        settingsPanel.addView(label("BOMBI  •  ESTÚDIO 3D", 12f))
        settingsPanel.addView(button("RGB dinâmico: ligar / desligar") { rgbEnabled=!rgbEnabled; cat?.setRgbEnabled(rgbEnabled) })
        settingsPanel.addView(label("Fotos personalizadas: escolha imagens na tela inicial do aplicativo."))
        settingsPanel.addView(label("Tamanho do gato"))
        settingsPanel.addView(button("Diminuir tamanho") { resize(-20) })
        settingsPanel.addView(button("Aumentar tamanho") { resize(20) })
        settingsPanel.addView(label("Cor do teclado"))
        val colors = LinearLayout(this)
        listOf(
            "Preto" to Color.rgb(35,35,39),
            "Rosa" to Color.rgb(245,145,165),
            "Azul" to Color.rgb(105,175,245),
            "Roxo" to Color.rgb(177,135,230),
            "Verde" to Color.rgb(110,195,145),
            "Branco" to Color.WHITE
        ).forEach { (name, color) ->
            colors.addView(button(name) { keyboardColor = color; cat?.setKeyboardColor(color) },
                LinearLayout.LayoutParams(0, -2, 1f))
        }
        settingsPanel.addView(colors)
        settingsPanel.addView(label("Cor do mouse"))
        val mouseColors = LinearLayout(this)
        listOf("Preto" to Color.rgb(35,35,39), "Branco" to Color.WHITE,
            "Rosa" to Color.rgb(242,145,164), "Azul" to Color.rgb(105,175,245)).forEach { (name,color) ->
            mouseColors.addView(button(name) { mouseColor=color; cat?.setMouseColor(color) },
                LinearLayout.LayoutParams(0,-2,1f))
        }
        settingsPanel.addView(mouseColors)
        settingsPanel.addView(label("Modelo do mouse"))
        val mouseStyles = LinearLayout(this)
        listOf("Clássico" to 0, "Branco" to 1, "Gamer" to 2).forEach { (name, style) ->
            mouseStyles.addView(button(name) { mouseStyle=style; cat?.setMouseStyle(style) },
                LinearLayout.LayoutParams(0,-2,1f))
        }
        settingsPanel.addView(mouseStyles)
        settingsPanel.addView(label("Cor do mousepad"))
        val padColors = LinearLayout(this)
        listOf("Preto" to Color.rgb(45,43,48), "Rosa" to Color.rgb(242,145,164),
            "Azul" to Color.rgb(105,175,245), "Cinza" to Color.rgb(145,145,150),
            "Verde" to Color.rgb(85,145,115)).forEach { (name,color) ->
            padColors.addView(button(name) { mousepadColor=color; cat?.setMousepadColor(color) },
                LinearLayout.LayoutParams(0,-2,1f))
        }
        settingsPanel.addView(padColors)
        settingsPanel.addView(label("SKINS DO BOMBI"))
        val skins = LinearLayout(this)
        listOf("Clássico" to "classic", "Noturno" to "midnight", "Morango" to "strawberry", "Menta" to "mint", "Baunilha" to "cream").forEach { (name, skinId) ->
            skins.addView(button(name) {
                getSharedPreferences("bongo_custom", MODE_PRIVATE).edit().putString("cat_skin", skinId).apply()
                cat?.setSkin(skinId)
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        settingsPanel.addView(skins)
        settingsPanel.addView(label("CHAPÉUS"))
        val hats=LinearLayout(this)
        listOf("Sem chapéu" to 0,"Boina" to 1,"Boné" to 2,"Coroa" to 3).forEach{(name,value)->
            hats.addView(button(name){getSharedPreferences("bongo_custom",MODE_PRIVATE).edit().putInt("hat_style",value).apply();cat?.setHatStyle(value)},LinearLayout.LayoutParams(0,-2,1f))
        }
        settingsPanel.addView(hats)
        settingsPanel.addView(label("ÓCULOS"))
        val glasses=LinearLayout(this)
        listOf("Sem óculos" to 0,"Pretos" to 1,"Rosa" to 2,"Azuis" to 3).forEach{(name,value)->
            glasses.addView(button(name){getSharedPreferences("bongo_custom",MODE_PRIVATE).edit().putInt("glasses_style",value).apply();cat?.setGlassesStyle(value)},LinearLayout.LayoutParams(0,-2,1f))
        }
        settingsPanel.addView(glasses)
        settingsPanel.addView(label("FUNDOS"))
        val backgrounds=LinearLayout(this)
        listOf("Transparente" to 0,"Rosa" to 1,"Azul" to 2,"Menta" to 3,"Noturno" to 4).forEach{(name,value)->
            backgrounds.addView(button(name){getSharedPreferences("bongo_custom",MODE_PRIVATE).edit().putInt("background_style",value).apply();cat?.setBackgroundStyle(value)},LinearLayout.LayoutParams(0,-2,1f))
        }
        settingsPanel.addView(backgrounds)
        settingsPanel.addView(label("MOVIMENTO DAS PATINHAS"))
        settingsPanel.addView(label("Ative o serviço Bombi em Configurações > Acessibilidade. As teclas físicas são observadas sem bloqueá-las; cliques, cliques longos e eventos de foco/hover são animados quando o aplicativo fornece esses eventos. O Android não oferece movimento global contínuo do mouse sem interceptar eventos, então o Bombi não bloqueia o ponteiro."))
        settingsPanel.addView(button("Abrir configurações de acessibilidade") {
            try {
                startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {}
        })
        settingsPanel.addView(label("Transparência da janela"))
        val alpha = SeekBar(this).apply {
            max = 100
            progress = opacity
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                    opacity = value.coerceAtLeast(20)
                    container.alpha = opacity / 100f
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        settingsPanel.addView(alpha)

        cat = CatOverlayView(this).apply {
            setKeyboardColor(keyboardColor)
            setMouseColor(mouseColor)
            setMousepadColor(mousepadColor)
            setMouseStyle(mouseStyle)
            setRgbEnabled(rgbEnabled)
            val prefs=getSharedPreferences("bongo_custom", MODE_PRIVATE)
            setHatStyle(prefs.getInt("hat_style",0))
            setGlassesStyle(prefs.getInt("glasses_style",0))
            setBackgroundStyle(0)
            setSkin(prefs.getString("cat_skin", "classic") ?: "classic")
            listOf("keyboard","mouse","mousepad").forEach { kind ->
                prefs.getString("texture_$kind", null)?.let { setTexture(kind, android.net.Uri.parse(it)) }
            }
        }
        container.addView(bar)
        container.addView(settingsPanel)
        root = container

        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                   else WindowManager.LayoutParams.TYPE_PHONE
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 55; y = 160 }
        catParams = WindowManager.LayoutParams(
            catSize, (catSize * .579f).toInt(), type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 55; y = 210; this.alpha = 1f }
        wm.addView(container, params)
        wm.addView(cat!!, catParams)
        syncCatWindow()
        makeDraggable(bar)
    }

    private fun makeDraggable(view: View) {
        view.setOnTouchListener(object : View.OnTouchListener {
            var x0 = 0f; var y0 = 0f; var startX = 0; var startY = 0
            var moved = false
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> {
                        x0 = e.rawX; y0 = e.rawY; startX = params.x; startY = params.y; moved = false
                        return false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (e.rawX - x0).toInt(); val dy = (e.rawY - y0).toInt()
                        if (kotlin.math.abs(dx) + kotlin.math.abs(dy) > 12) moved = true
                        if (moved) {
                            params.x = startX + dx; params.y = startY + dy
                            try { wm.updateViewLayout(root, params) } catch (_: Exception) {}
                            syncCatWindow()
                            return true
                        }
                    }
                }
                return false
            }
        })
    }

    private fun toggleSettings() {
        settings?.visibility = if (settings?.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        updateWindow()
    }

    private fun toggleCompact() {
        compact = !compact
        controls?.visibility = if (compact) View.GONE else View.VISIBLE
        settings?.visibility = View.GONE
        updateWindow()
    }

    private fun updateWindow() {
        root?.let { view ->
            view.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
            params.width = WindowManager.LayoutParams.WRAP_CONTENT
            params.height = WindowManager.LayoutParams.WRAP_CONTENT
            try { wm.updateViewLayout(view, params) } catch (_: Exception) {}
            syncCatWindow()
        }
    }

    private fun syncCatWindow() {
        val view = root ?: return
        view.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        catParams.x = params.x
        catParams.y = params.y + if (compact) 0 else view.measuredHeight
        catParams.width = catSize
        catParams.height = (catSize * .579f).toInt()
        try { cat?.let { wm.updateViewLayout(it, catParams) } } catch (_: Exception) {}
    }

    private fun resize(delta: Int) {
        catSize = (catSize + delta).coerceIn(160, 460)
        catParams.width = catSize
        catParams.height = (catSize * .579f).toInt()
        updateWindow()
    }

    override fun onDestroy() {
        try { unregisterReceiver(inputReceiver) } catch (_: Exception) {}
        root?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        cat?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        root = null
        cat = null
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
