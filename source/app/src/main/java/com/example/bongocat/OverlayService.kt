package com.example.bongocat

import android.app.*
import android.app.Dialog
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Looper
import android.os.Handler
import android.content.ServiceConnection
import android.content.ComponentName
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
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.Toast
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku
import android.media.AudioManager
import android.media.ToneGenerator

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private var root: LinearLayout? = null
    private var controls: LinearLayout? = null
    private var compactToggleButton: TextView? = null
    private var closeOverlayButton: TextView? = null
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
    private var mouseSpeed = 65
    private var ffMode = false
    private val ffKeyCodes = setOf(android.view.KeyEvent.KEYCODE_W,android.view.KeyEvent.KEYCODE_A,android.view.KeyEvent.KEYCODE_S,android.view.KeyEvent.KEYCODE_D,android.view.KeyEvent.KEYCODE_E,android.view.KeyEvent.KEYCODE_Q,android.view.KeyEvent.KEYCODE_SHIFT_LEFT,android.view.KeyEvent.KEYCODE_SHIFT_RIGHT)
    private var fixed = false
    private var selectedSkinForOptions = "classic"
    @Volatile private var mouseMode = "safe"
    private var settingsScroll: ScrollView? = null
    private var soundEnabled = false
    private var soundVolume = 70
    private var toneGenerator: ToneGenerator? = null
    private var inputMonitor: IInputMonitor? = null
    private var inputMonitorBound = false
    private val inputMonitorHandler = Handler(Looper.getMainLooper())

    // Coalesce high-frequency mouse packets before dispatching them to the UI thread.
    // Posting every kernel event individually can flood the main queue and freeze
    // the character animation even while the physical pointer itself keeps moving.
    private val mouseMoveLock = Any()
    private var mouseMoveDispatchPending = false
    private var hasPendingMousePosition = false
    private var pendingMouseX = 0f
    private var pendingMouseY = 0f
    private val mouseMoveDispatch = Runnable {
        val position = synchronized(mouseMoveLock) {
            if (!hasPendingMousePosition) {
                mouseMoveDispatchPending = false
                null
            } else {
                val latest = pendingMouseX to pendingMouseY
                hasPendingMousePosition = false
                mouseMoveDispatchPending = false
                latest
            }
        }
        position?.let { cat?.globalMouseMove(it.first, it.second) }
    }

    private fun enqueueMouseMove(x: Float, y: Float) {
        val shouldPost = synchronized(mouseMoveLock) {
            pendingMouseX = x
            pendingMouseY = y
            hasPendingMousePosition = true
            if (mouseMoveDispatchPending) false else {
                mouseMoveDispatchPending = true
                true
            }
        }
        if (shouldPost) inputMonitorHandler.post(mouseMoveDispatch)
    }

    private val inputMonitorArgs by lazy {
        Shizuku.UserServiceArgs(ComponentName(packageName, ShizukuInputUserService::class.java.name))
            .tag("bombi-input-reader").version(1).daemon(false).processNameSuffix("bombi_input")
    }
    private val inputMonitorCallback = object : IInputMonitorCallback.Stub() {
        override fun onMouseMove(x: Float, y: Float) {
            if (isShizukuInputMode()) enqueueMouseMove(x, y)
        }
        override fun onMouseButton(down: Boolean) {
            if (!isShizukuInputMode()) return
            inputMonitorHandler.post {
                if (down) { cat?.mouseDown(); playTone(ToneGenerator.TONE_PROP_ACK) }
                else cat?.mouseUp()
            }
        }
        override fun onKeyEvent(keyCode: Int, down: Boolean) {
            // AccessibilityService é a única fonte de teclas em todos os modos.
            // Usar também os eventos do getevent duplicava cada pressionamento.
        }
        override fun onReaderStatus(status: String) {
            android.util.Log.i("BombiMouse", status)
            getSharedPreferences("bongo_custom", MODE_PRIVATE).edit()
                .putString("gg_input_diagnostic", status).apply()
        }
    }
    private val inputMonitorConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            inputMonitor = IInputMonitor.Stub.asInterface(service)
            inputMonitorBound = true
            try { inputMonitor?.start(inputMonitorCallback) }
            catch (e: Exception) {
                android.util.Log.e("BombiMouse", "Não foi possível iniciar o UserService", e)
                inputMonitor = null
                inputMonitorBound = false
                inputMonitorHandler.postDelayed({ startShizukuInputMonitor() }, 1500)
            }
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            inputMonitor = null
            inputMonitorBound = false
            synchronized(mouseMoveLock) {
                mouseMoveDispatchPending = false
                hasPendingMousePosition = false
            }
            // Evita deixar a pata presa caso o monitor caia durante um clique.
            inputMonitorHandler.post { cat?.mouseUp(); cat?.resetMouseTracking() }
            inputMonitorHandler.postDelayed({ startShizukuInputMonitor() }, 1500)
        }
    }
    private val shizukuBinderReceivedListener = Shizuku.OnBinderReceivedListener {
        startShizukuInputMonitor()
    }
    private val shizukuBinderDeadListener = Shizuku.OnBinderDeadListener {
        inputMonitor = null
        inputMonitorBound = false
        inputMonitorHandler.removeCallbacksAndMessages(null)
        // O callback de movimento pode ter sido removido junto com os retries.
        // Limpa a flag para permitir que o próximo pacote poste um novo callback.
        synchronized(mouseMoveLock) {
            mouseMoveDispatchPending = false
            hasPendingMousePosition = false
        }
        // ValueAnimator e View devem ser atualizados na thread principal.
        inputMonitorHandler.post {
            cat?.mouseUp()
            cat?.resetMouseTracking()
        }
        inputMonitorHandler.postDelayed({ startShizukuInputMonitor() }, 2000)
    }
    private val shizukuPermissionListener=Shizuku.OnRequestPermissionResultListener{requestCode,grantResult->
        if(requestCode==501){
            if(grantResult==PackageManager.PERMISSION_GRANTED){
                startShizukuInputMonitor()
                Toast.makeText(this,"Shizuku autorizado; iniciando captura persistente do mouse",Toast.LENGTH_SHORT).show()
            }else Toast.makeText(this,"Permissão Shizuku negada",Toast.LENGTH_SHORT).show()
        }
    }
    private var keyboardColor = Color.WHITE
    private var mouseColor = Color.WHITE
    private var mousepadColor = Color.WHITE
    private var mouseStyle = 0
    private var rgbEnabled = false
    private val inputReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                KeyCaptureService.ACTION_KEY_TAP -> { cat?.keyTap(intent.getIntExtra(KeyCaptureService.EXTRA_KEY_CODE, android.view.KeyEvent.KEYCODE_A)); playTone(ToneGenerator.TONE_PROP_BEEP) }
                KeyCaptureService.ACTION_KEY_STATE -> {
                    val code=intent.getIntExtra(KeyCaptureService.EXTRA_KEY_CODE,android.view.KeyEvent.KEYCODE_A)
                    val down=intent.getBooleanExtra(KeyCaptureService.EXTRA_KEY_DOWN,false)
                    if(down) { cat?.keyDown(code); playTone(ToneGenerator.TONE_PROP_BEEP) } else cat?.keyUp(code)
                }
                KeyCaptureService.ACTION_MOUSE_BUTTON -> if(intent.getBooleanExtra(KeyCaptureService.EXTRA_MOUSE_DOWN,false)) { cat?.mouseDown(); playTone(ToneGenerator.TONE_PROP_ACK) } else cat?.mouseUp()
                KeyCaptureService.ACTION_MOUSE_MOVE -> cat?.globalMouseMove(
                    intent.getFloatExtra(KeyCaptureService.EXTRA_MOUSE_X, 0f),
                    intent.getFloatExtra(KeyCaptureService.EXTRA_MOUSE_Y, 0f)
                )
                KeyCaptureService.ACTION_MOUSE_CLICK -> { cat?.mouseClick(); playTone(ToneGenerator.TONE_PROP_ACK) }
                KeyCaptureService.ACTION_SHORTCUT_TOGGLE -> cat?.visibility = if(cat?.visibility==View.VISIBLE) View.GONE else View.VISIBLE
                KeyCaptureService.ACTION_SHORTCUT_FIXED -> {
                    fixed=!fixed
                    getSharedPreferences("bongo_custom",MODE_PRIVATE).edit().putBoolean("window_fixed",fixed).apply()
                    Toast.makeText(this@OverlayService,if(fixed)"Bombi fixado" else "Bombi livre",Toast.LENGTH_SHORT).show()
                }
                KeyCaptureService.ACTION_SHORTCUT_SMALLER -> resize(-20)
                KeyCaptureService.ACTION_SHORTCUT_BIGGER -> resize(20)
                MainActivity.ACTION_SKIN_CHANGED -> {
                    val skinId = intent.getStringExtra(MainActivity.EXTRA_SKIN_ID) ?: return
                    cat?.setSkin(skinId)
                    cat?.setMverFace(getSharedPreferences("bongo_custom",MODE_PRIVATE).getInt("mver_face",0))
                }
                MainActivity.ACTION_TEXTURE_CHANGED -> {
                    val kind=intent.getStringExtra(MainActivity.EXTRA_TEXTURE_KIND) ?: return
                    val uri=intent.getStringExtra(MainActivity.EXTRA_TEXTURE_URI)?.let {
                        runCatching { android.net.Uri.parse(it) }.getOrNull()
                    } ?: intent.data
                    cat?.setTexture(kind,uri)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        try {
            val filter = IntentFilter().apply {
                addAction(KeyCaptureService.ACTION_KEY_TAP)
                addAction(KeyCaptureService.ACTION_KEY_STATE)
                addAction(KeyCaptureService.ACTION_MOUSE_BUTTON)
                addAction(KeyCaptureService.ACTION_MOUSE_MOVE)
                addAction(KeyCaptureService.ACTION_MOUSE_CLICK)
                addAction(KeyCaptureService.ACTION_SHORTCUT_TOGGLE)
                addAction(KeyCaptureService.ACTION_SHORTCUT_FIXED)
                addAction(KeyCaptureService.ACTION_SHORTCUT_SMALLER)
                addAction(KeyCaptureService.ACTION_SHORTCUT_BIGGER)
                addAction(MainActivity.ACTION_TEXTURE_CHANGED)
                addAction(MainActivity.ACTION_SKIN_CHANGED)
            }
            // Start foreground immediately; optional integrations must never prevent the overlay.
            notification()
            val saved=getSharedPreferences("bongo_custom",MODE_PRIVATE)
            mouseMode=(saved.getString("mouse_mode","safe") ?: "safe").takeIf { it in setOf("safe","complete","shizuku","gg") } ?: "safe"
            catSize=saved.getInt("cat_size",280).coerceIn(160,460)
            compact=saved.getBoolean("compact_mode",false)
            opacity=saved.getInt("window_opacity",100).coerceIn(20,100)
            stretchX=saved.getFloat("stretch_x",1f).coerceIn(0.5f,1.5f)
            stretchY=saved.getFloat("stretch_y",1f).coerceIn(0.5f,1.5f)
            fixed=saved.getBoolean("window_fixed",false)
            mouseSensitivity=saved.getInt("mouse_sensitivity",if(mouseMode=="complete")150 else 100).coerceIn(35,200)
            mouseSpeed=saved.getInt("mouse_speed",65).coerceIn(35,135)
            soundEnabled=saved.getBoolean("sound_enabled",false)
            soundVolume=saved.getInt("sound_volume",70).coerceIn(0,100)
            rgbEnabled=saved.getBoolean("rgb_enabled",false)
            wm = getSystemService(WINDOW_SERVICE) as WindowManager
            buildOverlay()
            KeyCaptureService.keyStateListener = { code, down ->
                val target = cat
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    if (down) { target?.keyDown(code); playTone(ToneGenerator.TONE_PROP_BEEP) }
                    else target?.keyUp(code)
                } else {
                    target?.let { view -> view.post {
                        if (down) { view.keyDown(code); playTone(ToneGenerator.TONE_PROP_BEEP) }
                        else view.keyUp(code)
                    } }
                }
            }
            getSharedPreferences("bongo_custom",MODE_PRIVATE).edit().remove("overlay_start_error").apply()
            try {
                if (Build.VERSION.SDK_INT >= 33) {
                    registerReceiver(inputReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    @Suppress("DEPRECATION")
                    registerReceiver(inputReceiver, filter)
                }
            } catch (e: Exception) {
                android.util.Log.e("BombiOverlay", "Falha ao registrar eventos; janela continuará ativa", e)
            }
            try { toneGenerator=ToneGenerator(AudioManager.STREAM_MUSIC,soundVolume.coerceAtLeast(1)) }
            catch (e: Exception) { android.util.Log.w("BombiOverlay","Áudio indisponível",e) }
            try { Shizuku.addRequestPermissionResultListener(shizukuPermissionListener) }
            catch (e: Exception) { android.util.Log.w("BombiOverlay","Shizuku indisponível",e) }
            try {
                Shizuku.addBinderReceivedListenerSticky(shizukuBinderReceivedListener)
                Shizuku.addBinderDeadListener(shizukuBinderDeadListener)
                if (isShizukuInputMode()) startShizukuInputMonitor()
            } catch (e: Exception) {
                android.util.Log.w("BombiOverlay", "Não foi possível observar o Shizuku", e)
            }
        } catch (e: Exception) {
            val detail="${e.javaClass.simpleName}: ${e.message ?: "sem detalhes"}"
            android.util.Log.e("BombiOverlay","Falha ao abrir a janela flutuante",e)
            getSharedPreferences("bongo_custom",MODE_PRIVATE).edit().putString("overlay_start_error",detail).apply()
            try { Toast.makeText(this,"Erro ao abrir Bombi: $detail",Toast.LENGTH_LONG).show() } catch (_: Exception) {}
            try { root?.let { wm.removeView(it) } } catch (_: Exception) {}
            try { cat?.let { wm.removeView(it) } } catch (_: Exception) {}
            root = null
            cat = null
            try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
            stopSelf()
        }
    }

    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
        if(intent?.action=="com.example.bongocat.CONFIGURE_SHIZUKU") {
            mouseMode="shizuku"
            getSharedPreferences("bongo_custom",MODE_PRIVATE).edit().putString("mouse_mode","shizuku").apply()
            openShizuku()
        }
        return START_STICKY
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

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun label(text: String, size: Float = 14f) = TextView(this).apply {
        this.text = text
        textSize = size
        setTextColor(Color.rgb(88, 76, 96))
        typeface = GlassUi.font(400)
        setLineSpacing(dp(2).toFloat(),1f)
        setPadding(dp(10), dp(7), dp(10), dp(7))
    }

    private fun sectionHeader(panel:LinearLayout,title:String){
        val heading=TextView(this).apply{
            text=title.uppercase()
            textSize=10.5f
            typeface=GlassUi.font(700)
            letterSpacing=0.09f
            setTextColor(GlassUi.accent)
            setPadding(dp(11),dp(5),dp(11),dp(5))
            background=GlassUi.tinted(context,GlassUi.accent)
        }
        panel.addView(heading,LinearLayout.LayoutParams(-2,-2).apply{
            topMargin=dp(16);bottomMargin=dp(6);leftMargin=dp(2)
        })
    }

    private fun button(text: String, compact: Boolean = false, action: () -> Unit) = TextView(this).apply {
        this.text = text
        textSize = 13f
        gravity = Gravity.CENTER
        minHeight=dp(42)
        setTextColor(Color.rgb(60, 46, 68))
        typeface=GlassUi.font(600)
        background = GlassUi.inset(
            if (compact) GlassUi.tinted(this@OverlayService, GlassUi.accent) else GlassUi.soft(this@OverlayService, 14f),
            if (compact) dp(1) else dp(2), dp(2)
        )
        setPadding(if (compact) dp(9) else dp(6), dp(9), if (compact) dp(9) else dp(6), dp(9))
        stateListAnimator=null
        GlassUi.asButton(this)
        GlassUi.pressable(this, haptic = false, scale = 0.95f, onClick = action)
    }


    private fun addSlider(panel:LinearLayout,title:String,maxValue:Int,initial:Int,onChange:(Int)->Unit):SeekBar{
        val heading=label("$title: " + initial.coerceIn(0,maxValue),12f).apply{
            typeface=GlassUi.font(600)
        }
        panel.addView(heading,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(4)})
        val bar=SeekBar(this).apply{
            max=maxValue
            progress=initial.coerceIn(0,maxValue)
            progressTintList=android.content.res.ColorStateList.valueOf(GlassUi.accentDeep)
            thumbTintList=android.content.res.ColorStateList.valueOf(GlassUi.accentDeep)
            progressBackgroundTintList=android.content.res.ColorStateList.valueOf(Color.argb(70,150,104,150))
            setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
                override fun onProgressChanged(seekBar:SeekBar?,value:Int,fromUser:Boolean){
                    heading.text="$title: $value"
                    if(fromUser) onChange(value)
                }
                override fun onStartTrackingTouch(seekBar:SeekBar?){}
                override fun onStopTrackingTouch(seekBar:SeekBar?){}
            })
        }
        panel.addView(bar,LinearLayout.LayoutParams(-1,-2).apply{
            leftMargin=dp(6);rightMargin=dp(6);bottomMargin=dp(5)
        })
        return bar
    }


    private fun showGgInputDiagnosticDialog() {
        val dialog = Dialog(this)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GlassUi.glass(this@OverlayService, 26f, strong = true)
        }
        panel.addView(TextView(this).apply {
            text = "DIAGNÓSTICO DO GG MOUSE PRO"
            textSize = 15f
            gravity = Gravity.CENTER
            letterSpacing = 0.04f
            setTextColor(GlassUi.accent)
            typeface = GlassUi.font(800)
        })
        panel.addView(label(
            "Deixe o GG Mouse Pro ativo e mova o cursor por alguns segundos. Depois toque em Atualizar diagnóstico. Este teste só lê os eventos; não injeta nem bloqueia o mouse.",
            12f
        ), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        val statusText = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.rgb(65, 57, 62))
            setPadding(dp(10), dp(10), dp(10), dp(10))
            text = "Aguardando dados do Shizuku…"
        }
        fun refreshStatus() {
            statusText.text = getSharedPreferences("bongo_custom", MODE_PRIVATE)
                .getString("gg_input_diagnostic", "Nenhum diagnóstico recebido. Confirme se o Shizuku está iniciado e autorizado.") 
                ?: "Nenhum diagnóstico recebido."
        }
        val scroll = ScrollView(this).apply {
            addView(statusText)
            background = GradientDrawable().apply {
                setColor(Color.rgb(251, 244, 249))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.argb(44, 150, 100, 140))
            }
        }
        panel.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(8) })
        panel.addView(button("Atualizar diagnóstico") { refreshStatus() },
            LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(8) })
        panel.addView(button("Fechar") { dialog.dismiss() },
            LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(6) })
        refreshStatus()
        dialog.setContentView(panel)
        dialog.window?.let { window ->
            window.setBackgroundDrawableResource(android.R.color.transparent)
            window.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            window.setLayout(dp(350).coerceAtMost(resources.displayMetrics.widthPixels-dp(24)), dp(440))
            window.setGravity(Gravity.CENTER)
        }
        dialog.show()
        dialog.window?.setLayout(dp(350).coerceAtMost(resources.displayMetrics.widthPixels-dp(24)), dp(440))
    }

    private fun isKeyboardAccessibilityEnabled(): Boolean {
        val enabled = android.provider.Settings.Secure.getString(
            contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        val expected = ComponentName(this, KeyCaptureService::class.java).flattenToString()
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    private fun showFingerTestDialog() {
        val dialog = Dialog(this)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GlassUi.glass(this@OverlayService, 26f, strong = true)
        }
        panel.addView(TextView(this).apply {
            text = "TESTE COM O DEDO"
            textSize = 16f
            gravity = Gravity.CENTER
            letterSpacing = 0.04f
            setTextColor(GlassUi.accent)
            typeface = GlassUi.font(800)
        })
        panel.addView(label("Este teste é independente do mouse físico. Deslize o dedo na área abaixo para movimentar o braço do Bombi.", 12f),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        var pointerX = 0.5f
        var pointerY = 0.5f
        val pad = object : View(this) {
            private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(245, 235, 250) }
            private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(204, 185, 220); strokeWidth = dp(1).toFloat() }
            private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = GlassUi.accent }
            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), dp(18).toFloat(), dp(18).toFloat(), fill)
                for (i in 1..3) {
                    val x = width * i / 4f
                    val y = height * i / 4f
                    canvas.drawLine(x, dp(10).toFloat(), x, height - dp(10).toFloat(), grid)
                    canvas.drawLine(dp(10).toFloat(), y, width - dp(10).toFloat(), y, grid)
                }
                canvas.drawCircle(pointerX * width, pointerY * height, dp(9).toFloat(), dot)
            }
        }.apply {
            isClickable = true
            setOnTouchListener { view, event ->
                val w = view.width.coerceAtLeast(1)
                val h = view.height.coerceAtLeast(1)
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        pointerX = (event.x / w).coerceIn(0f, 1f)
                        pointerY = (event.y / h).coerceIn(0f, 1f)
                        cat?.resetMouseTracking()
                        cat?.mouseDown()
                        cat?.globalMouseMove(event.x, event.y)
                        view.invalidate()
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        pointerX = (event.x / w).coerceIn(0f, 1f)
                        pointerY = (event.y / h).coerceIn(0f, 1f)
                        cat?.globalMouseMove(event.x, event.y)
                        view.invalidate()
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        cat?.mouseUp()
                        cat?.resetMouseTracking()
                        view.performClick()
                        true
                    }
                    else -> true
                }
            }
        }
        panel.addView(pad, LinearLayout.LayoutParams(-1, dp(210)).apply { topMargin = dp(10) })
        panel.addView(button("Testar clique") { cat?.mouseClick() },
            LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(8) })
        panel.addView(label("O ponto roxo mostra onde seu dedo está dentro da área de teste. Ele não é o cursor do Android.", 11f),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        panel.addView(button("Fechar teste") { dialog.dismiss() },
            LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(8) })
        dialog.setContentView(panel)
        dialog.window?.let { window ->
            window.setBackgroundDrawableResource(android.R.color.transparent)
            window.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            window.setGravity(Gravity.CENTER)
        }
        cat?.resetMouseTracking()
        dialog.setOnDismissListener { cat?.mouseUp(); cat?.resetMouseTracking() }
        dialog.show()
        dialog.window?.setLayout(dp(340).coerceAtMost(resources.displayMetrics.widthPixels - dp(24)), WindowManager.LayoutParams.WRAP_CONTENT)
    }

    private fun showInputStatusDialog() {
        val keyboardReady = isKeyboardAccessibilityEnabled()
        val shizukuReady = runCatching {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        val mouseModeText = when (mouseMode) {
            "safe" -> "Seguro: não captura movimento global contínuo do mouse."
            else -> if (shizukuReady && inputMonitorBound && inputMonitor != null)
                "Monitor Shizuku conectado. Conecte um mouse para testar movimento real."
            else "Modo $mouseMode selecionado, mas o monitor Shizuku não está pronto."
        }
        val dialog = Dialog(this)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(16))
            background = GlassUi.glass(this@OverlayService, 26f, strong = true)
        }
        panel.addView(TextView(this).apply {
            text = "ESTADO DOS DISPOSITIVOS"
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(GlassUi.accent)
            typeface = GlassUi.font(800)
        })
        panel.addView(label((if (keyboardReady) "✓" else "•") + " Teclado: " +
            if (keyboardReady) "serviço de acessibilidade ativado. A captura será confirmada ao pressionar uma tecla física."
            else "serviço de acessibilidade desativado. Ative-o para observar teclas físicas.", 12f),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        panel.addView(label((if (shizukuReady) "✓" else "•") + " Shizuku: " +
            if (shizukuReady) "autorizado." else "não conectado ou sem autorização.", 12f),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        panel.addView(label("Mouse: $mouseModeText", 12f),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        panel.addView(label("Este painel verifica permissões e conexão. Ele não consegue confirmar um movimento físico sem um mouse conectado.", 11f),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        panel.addView(button("Abrir configurações de acessibilidade") {
            startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(10) })
        panel.addView(button("Fechar") { dialog.dismiss() },
            LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(6) })
        dialog.setContentView(panel)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        dialog.show()
        dialog.window?.setLayout(dp(340).coerceAtMost(resources.displayMetrics.widthPixels - dp(24)), WindowManager.LayoutParams.WRAP_CONTENT)
    }

    private fun showInputTestDialog() {
        val dialog=Dialog(this)
        val panel=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(16),dp(14),dp(16),dp(14))
            background=GlassUi.glass(this@OverlayService, 26f, strong = true)
        }
        panel.addView(TextView(this).apply {
            text="TESTE DO MOUSE E TECLADO"
            textSize=15f; gravity=Gravity.CENTER
            letterSpacing=0.04f
            setTextColor(GlassUi.accent)
            typeface=GlassUi.font(800)
        })
        panel.addView(label("Arraste o ponto dentro do quadrado para movimentar o braço do mouse.",12f),
            LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(8)})
        var pointerX=0.5f
        var pointerY=0.5f
        val pad=object:View(this) {
            private val fill=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(255,239,244)}
            private val grid=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(231,196,208);strokeWidth=dp(1).toFloat()}
            private val dot=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(190,83,112)}
            override fun onDraw(canvas:Canvas) {
                super.onDraw(canvas)
                canvas.drawRoundRect(0f,0f,width.toFloat(),height.toFloat(),dp(18).toFloat(),dp(18).toFloat(),fill)
                for(i in 1..3) {
                    val x=width*i/4f; val y=height*i/4f
                    canvas.drawLine(x,dp(10).toFloat(),x,height-dp(10).toFloat(),grid)
                    canvas.drawLine(dp(10).toFloat(),y,width-dp(10).toFloat(),y,grid)
                }
                canvas.drawCircle(pointerX*width,pointerY*height,dp(9).toFloat(),dot)
            }
        }.apply {
            isClickable=true
            setOnTouchListener { v,event ->
                when(event.action) {
                    MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE -> {
                        pointerX=(event.x/v.width.coerceAtLeast(1)).coerceIn(0f,1f)
                        pointerY=(event.y/v.height.coerceAtLeast(1)).coerceIn(0f,1f)
                        cat?.globalMouseMove(event.x,event.y)
                        v.invalidate()
                        true
                    }
                    MotionEvent.ACTION_UP -> { v.performClick(); true }
                    else -> true
                }
            }
        }
        panel.addView(pad,LinearLayout.LayoutParams(-1,dp(190)).apply{topMargin=dp(10)})
        panel.addView(button("Clique do mouse") { cat?.mouseClick() },
            LinearLayout.LayoutParams(-1,dp(42)).apply{topMargin=dp(8)})
        panel.addView(label("Toque nas teclas para testar a animação:",12f),
            LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(12)})
        val rows=listOf(
            listOf("Q","W","E","R","T","Y","U","I","O","P"),
            listOf("A","S","D","F","G","H","J","K","L"),
            listOf("Z","X","C","V","B","N","M"),
            listOf("ESPAÇO")
        )
        val codes=mapOf(
            "Q" to android.view.KeyEvent.KEYCODE_Q,"W" to android.view.KeyEvent.KEYCODE_W,"E" to android.view.KeyEvent.KEYCODE_E,
            "R" to android.view.KeyEvent.KEYCODE_R,"T" to android.view.KeyEvent.KEYCODE_T,"Y" to android.view.KeyEvent.KEYCODE_Y,
            "U" to android.view.KeyEvent.KEYCODE_U,"I" to android.view.KeyEvent.KEYCODE_I,"O" to android.view.KeyEvent.KEYCODE_O,
            "P" to android.view.KeyEvent.KEYCODE_P,"A" to android.view.KeyEvent.KEYCODE_A,"S" to android.view.KeyEvent.KEYCODE_S,
            "D" to android.view.KeyEvent.KEYCODE_D,"F" to android.view.KeyEvent.KEYCODE_F,"G" to android.view.KeyEvent.KEYCODE_G,
            "H" to android.view.KeyEvent.KEYCODE_H,"J" to android.view.KeyEvent.KEYCODE_J,"K" to android.view.KeyEvent.KEYCODE_K,
            "L" to android.view.KeyEvent.KEYCODE_L,"Z" to android.view.KeyEvent.KEYCODE_Z,"X" to android.view.KeyEvent.KEYCODE_X,
            "C" to android.view.KeyEvent.KEYCODE_C,"V" to android.view.KeyEvent.KEYCODE_V,"B" to android.view.KeyEvent.KEYCODE_B,
            "N" to android.view.KeyEvent.KEYCODE_N,"M" to android.view.KeyEvent.KEYCODE_M,
            "ESPAÇO" to android.view.KeyEvent.KEYCODE_SPACE
        )
        rows.forEach { row ->
            val line=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER}
            row.forEach { key ->
                line.addView(button(if(key=="ESPAÇO") "␣" else key) {
                    cat?.keyTap(codes[key] ?: android.view.KeyEvent.KEYCODE_A)
                },LinearLayout.LayoutParams(0,dp(39),if(key=="ESPAÇO") 3f else 1f).apply{
                    setMargins(dp(2),dp(3),dp(2),dp(3))
                })
            }
            panel.addView(line,LinearLayout.LayoutParams(-1,-2))
        }
        panel.addView(button("Fechar teste") { dialog.dismiss() },
            LinearLayout.LayoutParams(-1,dp(44)).apply{topMargin=dp(8)})
        dialog.setContentView(panel)
        dialog.window?.let { window ->
            window.setBackgroundDrawableResource(android.R.color.transparent)
            window.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            window.setLayout(dp(330).coerceAtMost(resources.displayMetrics.widthPixels-dp(24)),WindowManager.LayoutParams.WRAP_CONTENT)
            window.setGravity(Gravity.CENTER)
        }
        cat?.resetMouseTracking()
        dialog.setOnDismissListener { cat?.resetMouseTracking() }
        dialog.show()
        dialog.window?.setLayout(dp(330).coerceAtMost(resources.displayMetrics.widthPixels-dp(24)),WindowManager.LayoutParams.WRAP_CONTENT)
    }

    private fun playTone(tone:Int){
        if(!soundEnabled)return
        try{toneGenerator?.startTone(tone,70)}catch(_:Exception){}
    }

    private fun isShizukuInputMode() = mouseMode == "complete" || mouseMode == "shizuku" || mouseMode == "gg"

    private fun startShizukuInputMonitor() {
        if (!isShizukuInputMode()) return
        if (inputMonitorBound || inputMonitor != null) return
        try {
            if (!Shizuku.pingBinder() || Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) return
            inputMonitorBound = true
            Shizuku.bindUserService(inputMonitorArgs, inputMonitorConnection)
            android.util.Log.i("BombiMouse", "Solicitada conexão com UserService")
        } catch (e: Exception) {
            inputMonitorBound = false
            inputMonitor = null
            android.util.Log.e("BombiMouse", "Falha ao conectar UserService do mouse", e)
            inputMonitorHandler.postDelayed({ startShizukuInputMonitor() }, 1500)
        }
    }

    private fun stopShizukuInputMonitor() {
        inputMonitorHandler.removeCallbacksAndMessages(null)
        synchronized(mouseMoveLock) {
            mouseMoveDispatchPending = false
            hasPendingMousePosition = false
        }
        cat?.mouseUp()
        cat?.resetMouseTracking()
        try { inputMonitor?.stop() } catch (_: Exception) {}
        try {
            if (inputMonitorBound) Shizuku.unbindUserService(inputMonitorArgs, inputMonitorConnection, true)
        } catch (e: Exception) {
            android.util.Log.w("BombiMouse", "Falha ao encerrar UserService", e)
        }
        inputMonitor = null
        inputMonitorBound = false
    }

    private fun openShizuku(){
        try{
            if(Shizuku.pingBinder()){
                if(Shizuku.checkSelfPermission()==PackageManager.PERMISSION_GRANTED){
                    startShizukuInputMonitor()
                    Toast.makeText(this,"Shizuku autorizado",Toast.LENGTH_SHORT).show()
                }else Shizuku.requestPermission(501)
                return
            }
        }catch(_:Exception){}
        val launch=packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
        if(launch!=null){
            try{launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);startActivity(launch)}
            catch(_:Exception){Toast.makeText(this,"Não foi possível abrir o Shizuku",Toast.LENGTH_SHORT).show()}
        }else{
            Toast.makeText(this,"Instale o Shizuku e inicie o serviço. Depois selecione Shizuku novamente.",Toast.LENGTH_LONG).show()
        }
    }

    private fun buildOverlay() {
        val overlayWidth=dp(560).coerceAtMost((resources.displayMetrics.widthPixels-dp(16)).coerceAtLeast(dp(240)))
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(8, 8, 8, 8)
            setBackgroundColor(Color.TRANSPARENT)
        }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            orientation = LinearLayout.HORIZONTAL
            setPadding(4, 3, 4, 3)
            background = GlassUi.glass(context, -1f, strong = true)
            elevation=dp(9).toFloat()
        }
        val moveHandle = button("↕ Mover", true) { }
        bar.addView(moveHandle)
        bar.addView(button("🐾 Bombi", true) { toggleSettings() })
        bar.addView(button("☰ Opções", true) { toggleSettings() })
        bar.addView(button("−", true) { resize(-30) })
        bar.addView(button("+", true) { resize(30) })
        compactToggleButton=button("Compacto", true) { toggleCompact() }
        bar.addView(compactToggleButton)
        closeOverlayButton=button("×", true) { stopSelf() }
        bar.addView(closeOverlayButton)
        controls = bar

        val settingsPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(14))
            visibility = View.VISIBLE
        }
        settings = settingsPanel
        settingsPanel.addView(label("BOMBI  •  PAINEL DE CONTROLE", 12f).apply{
            setTextColor(GlassUi.accent)
            typeface=GlassUi.font(800)
            letterSpacing=0.10f
            setPadding(dp(8),dp(8),dp(8),dp(4))
        })

        // Seletor visual compacto: os personagens aparecem como miniaturas
        // no canto superior do painel, sem precisar procurar uma lista longa.
        sectionHeader(settingsPanel,"PERSONAGENS • TOQUE PARA TROCAR")
        val skinScroller=HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled=false
            overScrollMode=View.OVER_SCROLL_NEVER
        }
        lateinit var faceSection: LinearLayout
        val skinRow=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL
            gravity=Gravity.CENTER_VERTICAL
            setPadding(dp(2),dp(3),dp(2),dp(5))
        }
        val prefs=getSharedPreferences("bongo_custom",MODE_PRIVATE)
        val storedSkin=prefs.getString("cat_skin","classic") ?: "classic"
        val selectedSkin=when(storedSkin) {
            "classic","mver","usagi","bongoreact" -> storedSkin
            "dekim_cat" -> "bongoreact"
            else -> "classic"
        }
        if(storedSkin!=selectedSkin) prefs.edit().putString("cat_skin",selectedSkin).apply()
        selectedSkinForOptions=selectedSkin
        val skinCards=mutableListOf<LinearLayout>()
        var skinScaleSlider:SeekBar?=null
        var skinYOffsetSlider:SeekBar?=null
        val skinOptions=listOf(
            Triple("Classic",R.drawable.bombi_character,"classic"),
            Triple("Mver",R.drawable.bombi_character,"mver"),
            Triple("Usagi",R.drawable.skin_usagi_idle,"usagi"),
            Triple("React",R.drawable.skin_bongoreact_base,"bongoreact")
        )
        skinOptions.forEach { (name,imageRes,skinId) ->
            val card=LinearLayout(this).apply {
                orientation=LinearLayout.VERTICAL
                gravity=Gravity.CENTER
                setPadding(dp(6),dp(5),dp(6),dp(5))
                tag=skinId
                background=GlassUi.selectable(this@OverlayService,14f,skinId==selectedSkin)
                setOnClickListener {
                    selectedSkinForOptions=skinId
                    getSharedPreferences("bongo_custom",MODE_PRIVATE).edit().putString("cat_skin",skinId).apply()
                    cat?.setSkin(skinId)
                    cat?.setMverFace(prefs.getInt("mver_face",0))
                    faceSection.visibility=if(skinId=="mver") View.VISIBLE else View.GONE
                    val selectedScale=prefs.getFloat("skin_scale_$skinId",1f)
                    val selectedYOffset=prefs.getFloat("skin_y_$skinId",0f)
                    cat?.setSkinScale(selectedScale)
                    cat?.setSkinYOffset(selectedYOffset)
                    // Atualiza os controles para a skin selecionada; antes, o valor
                    // visual continuava mostrando a skin anterior e gravava um salto.
                    skinScaleSlider?.progress=((selectedScale-0.75f)*100f).toInt().coerceIn(0,55)
                    skinYOffsetSlider?.progress=(selectedYOffset+42f).toInt().coerceIn(0,84)
                    skinCards.forEach { item ->
                        val active=item.tag==skinId
                        item.background=GlassUi.selectable(this@OverlayService,14f,active)
                    }
                }
            }
            val preview=ImageView(this).apply {
                if(skinId=="mver") {
                    runCatching {
                        assets.open("bongo_mver/img/morekeys/mousebg.png").use {
                            BitmapFactory.decodeStream(it)
                        }
                    }.getOrNull()?.let { setImageBitmap(it) } ?: setImageResource(imageRes)
                } else {
                    setImageResource(imageRes)
                }
                scaleType=ImageView.ScaleType.FIT_CENTER
                contentDescription="Prévia da skin $name"
            }
            card.addView(preview,LinearLayout.LayoutParams(dp(62),dp(43)))
            card.addView(TextView(this).apply {
                text=name
                textSize=10.5f
                gravity=Gravity.CENTER
                setTextColor(Color.rgb(70,56,78))
                typeface=GlassUi.font(600)
                setPadding(0,dp(3),0,0)
            },LinearLayout.LayoutParams(-1,-2))
            skinCards.add(card)
            skinRow.addView(card,LinearLayout.LayoutParams(dp(78),dp(76)).apply {
                rightMargin=dp(7)
            })
        }
        skinScroller.addView(skinRow)
        settingsPanel.addView(skinScroller,LinearLayout.LayoutParams(-1,dp(84)))
        faceSection=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            visibility=if(selectedSkin=="mver") View.VISIBLE else View.GONE
        }
        sectionHeader(faceSection,"EXPRESSÃO DO MVER • ESCOLHA MANUAL")
        val faceRow=LinearLayout(this).apply {
            orientation=LinearLayout.HORIZONTAL
            gravity=Gravity.CENTER_VERTICAL
        }
        val faceButtons=mutableListOf<TextView>()
        for(face in 0..3) {
            val faceButton=TextView(this).apply {
                text="Rosto ${face+1}"
                gravity=Gravity.CENTER
                textSize=12f
                typeface=GlassUi.font(600)
                setTextColor(Color.rgb(70,56,78))
                setPadding(dp(8),dp(10),dp(8),dp(10))
                background=GlassUi.selectable(this@OverlayService,12f,face==prefs.getInt("mver_face",0))
                setOnClickListener {
                    prefs.edit().putInt("mver_face",face).apply()
                    cat?.setMverFace(face)
                    faceButtons.forEachIndexed { index, view ->
                        view.background=GlassUi.selectable(this@OverlayService,12f,index==face)
                    }
                }
            }
            faceButtons.add(faceButton)
        }
        faceButtons.forEach { faceRow.addView(it,LinearLayout.LayoutParams(0,dp(42),1f).apply { leftMargin=dp(4) }) }
        faceSection.addView(faceRow,LinearLayout.LayoutParams(-1,-2))
        settingsPanel.addView(faceSection,LinearLayout.LayoutParams(-1,-2).apply { topMargin=dp(8) })
        sectionHeader(settingsPanel,"AJUSTES DO PERSONAGEM SELECIONADO")
        skinScaleSlider=addSlider(settingsPanel,"Tamanho da skin",55,((prefs.getFloat("skin_scale_$selectedSkin",1f)-0.75f)*100f).toInt().coerceIn(0,55)){ value ->
            val scale=0.75f+value/100f
            prefs.edit().putFloat("skin_scale_$selectedSkinForOptions",scale).apply()
            cat?.setSkinScale(scale)
        }
        skinYOffsetSlider=addSlider(settingsPanel,"Posição vertical da skin",84,(prefs.getFloat("skin_y_$selectedSkin",0f)+42f).toInt().coerceIn(0,84)){ value ->
            val offset=value-42f
            prefs.edit().putFloat("skin_y_$selectedSkinForOptions",offset).apply()
            cat?.setSkinYOffset(offset)
        }
        settingsPanel.addView(button("⌨️  Testar teclado na tela (simulação)") { showInputTestDialog() })
        sectionHeader(settingsPanel,"MODO DE JOGO")
        ffMode=prefs.getBoolean("ff_mode",false)
        settingsPanel.addView(button(if(ffMode) "Modo Free Fire: ligado ✓" else "Modo Free Fire: desligado") {
            ffMode=!ffMode
            prefs.edit().putBoolean("ff_mode",ffMode).apply()
            cat?.setFFMode(ffMode)
            Toast.makeText(this,if(ffMode) "Animação prioriza teclas de movimento" else "Todas as teclas animam o Bombi",Toast.LENGTH_SHORT).show()
        })
        sectionHeader(settingsPanel,"SMOKE • CLASSIC")
        var smokeOn=prefs.getBoolean("smoke_enabled",false)
        settingsPanel.addView(button(if(smokeOn) "Fumaça: ligada ✓" else "Fumaça: desligada") {
            smokeOn=!smokeOn
            prefs.edit().putBoolean("smoke_enabled",smokeOn).apply()
            cat?.setSmokeEnabled(smokeOn)
            Toast.makeText(this,if(smokeOn) "Efeito Smoke ativado" else "Efeito Smoke desativado",Toast.LENGTH_SHORT).show()
        })
        settingsPanel.addView(button(if(rgbEnabled) "RGB do teclado (Classic): ligado ✓" else "RGB do teclado (Classic): desligado") {
            rgbEnabled=!rgbEnabled
            prefs.edit().putBoolean("rgb_enabled",rgbEnabled).apply()
            cat?.setRgbEnabled(rgbEnabled)
            Toast.makeText(this,if(rgbEnabled) "RGB ativado" else "RGB desativado",Toast.LENGTH_SHORT).show()
        })

        sectionHeader(settingsPanel,"BOMBI • CONTROLES DA JANELA")
        settingsPanel.addView(button("Fixar / liberar movimento da janela") {
            fixed=!fixed
            prefs.edit().putBoolean("window_fixed",fixed).apply()
            Toast.makeText(this,if(fixed)"Janela fixada" else "Janela livre",Toast.LENGTH_SHORT).show()
        })
        val maxX=(resources.displayMetrics.widthPixels-overlayWidth).coerceAtLeast(0)
        val maxY=(resources.displayMetrics.heightPixels-dp(470)).coerceAtLeast(0)
        addSlider(settingsPanel,"Posição horizontal da janela",maxX,getSharedPreferences("bongo_custom",MODE_PRIVATE).getInt("window_x",55).coerceIn(0,maxX)){ value ->
            params.x=value
            prefs.edit().putInt("window_x",value).apply()
            updateWindow()
        }
        addSlider(settingsPanel,"Posição vertical da janela",maxY,getSharedPreferences("bongo_custom",MODE_PRIVATE).getInt("window_y",160).coerceIn(0,maxY)){ value ->
            params.y=value
            prefs.edit().putInt("window_y",value).apply()
            updateWindow()
        }
        settingsPanel.addView(button("Centralizar janela") {
            params.x=(resources.displayMetrics.widthPixels-dp(220))/2
            params.y=(resources.displayMetrics.heightPixels-dp(180))/3
            prefs.edit().putInt("window_x",params.x).putInt("window_y",params.y).apply()
            updateWindow()
        })
        addSlider(settingsPanel,"Tamanho do gato",300,catSize-160){ value ->
            catSize=160+value
            prefs.edit().putInt("cat_size",catSize).apply()
            updateWindow()
        }
        addSlider(settingsPanel,"Esticar na horizontal",100,((stretchX-0.5f)*100f).toInt().coerceIn(0,100)){ value ->
            stretchX=(50+value)/100f
            prefs.edit().putFloat("stretch_x",stretchX).apply()
            updateWindow()
        }
        addSlider(settingsPanel,"Esticar na vertical",100,((stretchY-0.5f)*100f).toInt().coerceIn(0,100)){ value ->
            stretchY=(50+value)/100f
            prefs.edit().putFloat("stretch_y",stretchY).apply()
            updateWindow()
        }
        sectionHeader(settingsPanel,"MOUSE E TECLADO")
        var mouseSensitivitySlider:SeekBar?=null
        val modes=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        listOf(
            listOf("Seguro" to "safe","Completo" to "complete"),
            listOf("Shizuku" to "shizuku","GG Mouse Pro" to "gg")
        ).forEach { rowOptions ->
            val row=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
            rowOptions.forEach{(name,id)->
                row.addView(button(name){
                    mouseMode=id
                    getSharedPreferences("bongo_custom",MODE_PRIVATE).edit().putString("mouse_mode",id).apply()
                    cat?.resetMouseTracking()
                    sendBroadcast(Intent(KeyCaptureService.ACTION_INPUT_MODE_CHANGED).setPackage(packageName))
                    when(id){
                        "safe" -> {
                            mouseSensitivity=100
                            prefs.edit().putInt("mouse_sensitivity",mouseSensitivity).apply()
                            cat?.setMouseSensitivity(1f)
                            mouseSensitivitySlider?.progress=mouseSensitivity-35
                            stopShizukuInputMonitor()
                            Toast.makeText(this,"Modo Seguro selecionado",Toast.LENGTH_SHORT).show()
                        }
                        "complete" -> {
                            mouseSensitivity=150
                            prefs.edit().putInt("mouse_sensitivity",mouseSensitivity).apply()
                            cat?.setMouseSensitivity(1.5f)
                            mouseSensitivitySlider?.progress=mouseSensitivity-35
                            openShizuku()
                            Toast.makeText(this,"Modo Completo selecionado",Toast.LENGTH_SHORT).show()
                        }
                        "shizuku" -> openShizuku()
                        "gg" -> {
                            Toast.makeText(this,"Compatibilidade GG ativada: leitura Shizuku sem filtrar o teclado",Toast.LENGTH_LONG).show()
                            openShizuku()
                        }
                    }
                },LinearLayout.LayoutParams(0,-2,1f).apply{setMargins(dp(2),dp(2),dp(2),dp(2))})
            }
            modes.addView(row,LinearLayout.LayoutParams(-1,-2))
        }
        settingsPanel.addView(modes)
        settingsPanel.addView(button("🧪  Ver diagnóstico do GG Mouse Pro") { showGgInputDiagnosticDialog() })
        settingsPanel.addView(button("👆  Teste com dedo (sem mouse físico)") { showFingerTestDialog() })
        settingsPanel.addView(button("📋  Ver estado do teclado e mouse físicos") { showInputStatusDialog() })
        settingsPanel.addView(label("Completo, Shizuku e GG Mouse Pro usam o monitor de ponteiro do Shizuku; é necessário iniciar e autorizar o Shizuku. O teclado continua sendo observado pelo serviço de acessibilidade sem consumir os comandos do jogo.",12f))
        mouseSensitivitySlider=addSlider(settingsPanel,"Sensibilidade",165,mouseSensitivity-35){ value ->
            mouseSensitivity=35+value
            prefs.edit().putInt("mouse_sensitivity",mouseSensitivity).apply()
            cat?.setMouseSensitivity(mouseSensitivity/100f)
        }
        addSlider(settingsPanel,"Velocidade do mouse",100,mouseSpeed-35){ value ->
            mouseSpeed=35+value
            prefs.edit().putInt("mouse_speed",mouseSpeed).apply()
            cat?.setMouseSpeed(mouseSpeed/100f)
        }
        sectionHeader(settingsPanel,"ATALHOS DE TECLADO FÍSICO")


        settingsPanel.addView(label("Numpad ÷: mostrar/ocultar • ×: fixar • −: diminuir • +: aumentar",12f))

        settingsPanel.addView(label("Compatibilidade das texturas: teclado e mousepad no Classic e Mver; teclado no React. Usagi e React mantêm alguns elementos da arte original; a textura do mouse não altera skins que não desenham um mouse separado.",11.5f))
        settingsPanel.addView(label("Tamanho do gato"))
        settingsPanel.addView(button("Diminuir tamanho") { resize(-20) })
        settingsPanel.addView(button("Aumentar tamanho") { resize(20) })
        sectionHeader(settingsPanel,"FUNDOS")
        val backgrounds=LinearLayout(this)
        listOf("Original" to 0,"Rosa" to 1,"Azul" to 2,"Menta" to 3,"Noturno" to 4).forEach{(name,value)->
            backgrounds.addView(button(name){getSharedPreferences("bongo_custom",MODE_PRIVATE).edit().putInt("background_style",value).apply();cat?.setBackgroundStyle(value)},LinearLayout.LayoutParams(0,-2,1f))
        }
        settingsPanel.addView(backgrounds)
        sectionHeader(settingsPanel,"FUNDO PERSONALIZADO")
        settingsPanel.addView(label("Escolha uma imagem para o fundo do Classic, Mver, React e Usagi. A imagem é carregada em segundo plano para não travar a animação.",12f))
        settingsPanel.addView(button("Escolher imagem atrás do gato") {
            try {
                startActivity(Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(MainActivity.EXTRA_PICK_TEXTURE_KIND, "background"))
            } catch (e: Exception) {
                Toast.makeText(this, "Não foi possível abrir a galeria: ${e.message}", Toast.LENGTH_LONG).show()
            }
        })
        settingsPanel.addView(button("Remover imagem de fundo") {
            getSharedPreferences("bongo_custom",MODE_PRIVATE).edit().remove("texture_background").apply()
            cat?.setTexture("background",null)
            Toast.makeText(this,"Imagem de fundo removida",Toast.LENGTH_SHORT).show()
        })
        sectionHeader(settingsPanel,"MOVIMENTO DAS PATINHAS")
        settingsPanel.addView(label("Ative o serviço Bombi em Configurações > Acessibilidade. As teclas físicas são observadas sem bloqueá-las; cliques e cliques longos são animados quando o aplicativo fornece esses eventos. O Android não oferece movimento global contínuo do mouse sem interceptar eventos, então o Bombi não bloqueia o ponteiro."))
        settingsPanel.addView(button("Abrir configurações de acessibilidade") {
            try {
                startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {}
        })
        sectionHeader(settingsPanel,"ÁUDIO E RESPOSTAS")
        settingsPanel.addView(button(if(soundEnabled) "Sons: ligados ✓" else "Sons: desligados") {
            soundEnabled=!soundEnabled
            prefs.edit().putBoolean("sound_enabled",soundEnabled).apply()
            Toast.makeText(this,if(soundEnabled) "Sons ativados" else "Sons desativados",Toast.LENGTH_SHORT).show()
        })
        addSlider(settingsPanel,"Volume dos sons",100,soundVolume){ value ->
            soundVolume=value
            prefs.edit().putInt("sound_volume",soundVolume).apply()
            try {
                toneGenerator?.release()
                toneGenerator=ToneGenerator(AudioManager.STREAM_MUSIC,soundVolume.coerceAtLeast(1))
            } catch (e: Exception) {
                toneGenerator=null
                android.util.Log.w("BombiOverlay","Não foi possível atualizar o volume",e)
            }
        }

        sectionHeader(settingsPanel,"Transparência da janela")
        val alpha = SeekBar(this).apply {
            max = 100
            progress = opacity
            progressTintList = android.content.res.ColorStateList.valueOf(GlassUi.accentDeep)
            thumbTintList = android.content.res.ColorStateList.valueOf(GlassUi.accentDeep)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.argb(70, 150, 104, 150))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                    opacity = value.coerceIn(20,100)
                    if (seekBar?.progress != opacity) seekBar?.progress=opacity
                    prefs.edit().putInt("window_opacity",opacity).apply()
                    container.alpha = opacity / 100f
                    cat?.alpha = opacity / 100f
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        settingsPanel.addView(alpha)

        cat = CatOverlayView(this).apply {
            this.alpha=opacity/100f
            setKeyboardColor(keyboardColor)
            setMouseColor(mouseColor)
            setMousepadColor(mousepadColor)
            setMouseStyle(mouseStyle)
            setRgbEnabled(rgbEnabled)
            setMouseSensitivity(mouseSensitivity/100f)
            setMouseSpeed(mouseSpeed/100f)
            val prefs=getSharedPreferences("bongo_custom", MODE_PRIVATE)
            ffMode=prefs.getBoolean("ff_mode",false)
            setFFMode(ffMode)
            setHatStyle(prefs.getInt("hat_style",0))
            setGlassesStyle(0)
            setSmokeEnabled(prefs.getBoolean("smoke_enabled",false))
            setBackgroundStyle(prefs.getInt("background_style",0))
            val currentSkin=prefs.getString("cat_skin", "classic") ?: "classic"
            setSkin(currentSkin)
            setMverFace(prefs.getInt("mver_face",0))
            setSkinScale(prefs.getFloat("skin_scale_$currentSkin",1f))
            setSkinYOffset(prefs.getFloat("skin_y_$currentSkin",0f))
            listOf("keyboard","mouse","mousepad","background").forEach { kind ->
                prefs.getString("texture_$kind", null)?.let { setTexture(kind, android.net.Uri.parse(it)) }
            }
        }
        // A barra tem mais controles do que cabem em celulares estreitos.
        // Mantém todos acessíveis com rolagem horizontal em vez de cortar o botão Fechar.
        val barScroller=HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled=false
            overScrollMode=View.OVER_SCROLL_NEVER
            addView(bar,android.view.ViewGroup.LayoutParams(-2,-2))
        }
        container.addView(barScroller,LinearLayout.LayoutParams(overlayWidth,-2))
        container.alpha=opacity/100f
        controls?.visibility=View.VISIBLE
        val panelWidth=dp(340).coerceAtMost((resources.displayMetrics.widthPixels-dp(24)).coerceAtLeast(dp(240)))
        val settingsScrollView=ScrollView(this).apply{
            isFillViewport=false
            addView(settingsPanel)
            visibility=View.GONE
            background=GlassUi.glass(this@OverlayService, 26f, strong = true)
            outlineProvider=android.view.ViewOutlineProvider.BACKGROUND
            clipToOutline=true
            elevation=dp(10).toFloat()
            layoutParams=LinearLayout.LayoutParams(panelWidth,dp(380)).apply{topMargin=dp(6)}
        }
        settingsScroll=settingsScrollView
        container.addView(settingsScrollView)
        root = container
        applyCompactUi()

        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                   else WindowManager.LayoutParams.TYPE_PHONE
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val positionPrefs=getSharedPreferences("bongo_custom",MODE_PRIVATE)
            x=positionPrefs.getInt("window_x",55).coerceIn(0,(resources.displayMetrics.widthPixels-overlayWidth).coerceAtLeast(0)); y=positionPrefs.getInt("window_y",160).coerceIn(0,(resources.displayMetrics.heightPixels-dp(470)).coerceAtLeast(0))
        }
        catParams = WindowManager.LayoutParams(
            catSize, (catSize * .579f).toInt(), type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = params.x; y = params.y + dp(90); this.alpha = 1f }
        wm.addView(container, params)
        wm.addView(cat!!, catParams)
        syncCatWindow()
        makeDraggable(moveHandle)
    }

    private fun makeDraggable(view: View) {
        view.setOnTouchListener(object : View.OnTouchListener {
            var x0 = 0f; var y0 = 0f; var startX = 0; var startY = 0
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                if(fixed) return false
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        x0=e.rawX; y0=e.rawY; startX=params.x; startY=params.y
                        v.isPressed=true
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx=(e.rawX-x0).toInt(); val dy=(e.rawY-y0).toInt()
                        val maxX=(resources.displayMetrics.widthPixels-(root?.measuredWidth ?: dp(100))).coerceAtLeast(0)
                        val maxY=(resources.displayMetrics.heightPixels-(root?.measuredHeight ?: dp(470))).coerceAtLeast(0)
                        params.x=(startX+dx).coerceIn(0,maxX)
                        params.y=(startY+dy).coerceIn(0,maxY)
                        try { root?.let { wm.updateViewLayout(it,params) } } catch (_: Exception) {}
                        syncCatWindow()
                        return true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.isPressed=false
                        getSharedPreferences("bongo_custom",MODE_PRIVATE).edit()
                            .putInt("window_x",params.x).putInt("window_y",params.y).apply()
                        return true
                    }
                }
                return true
            }
        })
    }

    private fun toggleSettings() {
        settingsScroll?.visibility = if (settingsScroll?.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        updateWindow()
    }

    private fun applyCompactUi() {
        val bar=controls ?: return
        compactToggleButton?.text=if(compact) "Expandir" else "Compacto"
        for(index in 0 until bar.childCount) {
            val child=bar.getChildAt(index)
            child.visibility=if(!compact || child===compactToggleButton || child===closeOverlayButton) View.VISIBLE else View.GONE
        }
        if(compact) settingsScroll?.visibility=View.GONE
    }

    private fun toggleCompact() {
        compact = !compact
        getSharedPreferences("bongo_custom",MODE_PRIVATE).edit().putBoolean("compact_mode",compact).apply()
        applyCompactUi()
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
        val screenWidth=resources.displayMetrics.widthPixels
        val screenHeight=resources.displayMetrics.heightPixels
        catParams.width=(catSize*stretchX).toInt().coerceAtMost((screenWidth-dp(16)).coerceAtLeast(dp(120)))
        catParams.height=(catSize*.579f*stretchY).toInt().coerceAtLeast(dp(80))
        catParams.x=params.x.coerceIn(0,(screenWidth-catParams.width).coerceAtLeast(0))
        val desiredY=params.y+view.measuredHeight
        catParams.y=desiredY.coerceIn(0,(screenHeight-catParams.height-dp(16)).coerceAtLeast(0))
        try { cat?.let { wm.updateViewLayout(it, catParams) } } catch (e: Exception) {
            android.util.Log.w("BombiOverlay","Não foi possível reposicionar o personagem",e)
        }
    }

    private fun resize(delta: Int) {
        catSize = (catSize + delta).coerceIn(160, 460)
        getSharedPreferences("bongo_custom",MODE_PRIVATE).edit().putInt("cat_size",catSize).apply()
        catParams.width = (catSize*stretchX).toInt()
        catParams.height = (catSize * .579f*stretchY).toInt()
        updateWindow()
    }

    override fun onDestroy() {
        KeyCaptureService.keyStateListener = null
        try { unregisterReceiver(inputReceiver) } catch (_: Exception) {}
        try { Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener) } catch (_: Exception) {}
        try { Shizuku.removeBinderReceivedListener(shizukuBinderReceivedListener) } catch (_: Exception) {}
        try { Shizuku.removeBinderDeadListener(shizukuBinderDeadListener) } catch (_: Exception) {}
        stopShizukuInputMonitor()
        try { toneGenerator?.release() } catch (_: Exception) {}
        root?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        cat?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        root = null
        cat = null
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null
}
