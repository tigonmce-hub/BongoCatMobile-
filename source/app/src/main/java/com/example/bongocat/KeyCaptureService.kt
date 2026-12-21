package com.example.bongocat

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.graphics.Rect
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Teclado físico: AccessibilityService.
 * Mouse físico: eventos REL/BTN lidos pelo Shizuku, sem consumir os eventos do jogo.
 */
class KeyCaptureService : AccessibilityService() {
    private val pressedKeyCodes = java.util.Collections.synchronizedSet(mutableSetOf<Int>())
    @Volatile private var shizukuProcess: Process? = null
    @Volatile private var shizukuThread: Thread? = null
    @Volatile private var shizukuMouseActive = false
    private var shizukuReceiver: BroadcastReceiver? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private val shizukuBinderReceivedListener = Shizuku.OnBinderReceivedListener {
        if (isShizukuEnabled()) startShizukuMouseReader()
    }
    private val shizukuBinderDeadListener = Shizuku.OnBinderDeadListener {
        stopShizukuMouseReader()
    }

    private fun isShizukuEnabled(): Boolean =
        getSharedPreferences("bongo_custom", MODE_PRIVATE).getString("mouse_mode", "shizuku") == "shizuku"

    override fun onServiceConnected() {
        serviceInfo = serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
            eventTypes = eventTypes or
                AccessibilityEvent.TYPE_VIEW_CLICKED or
                AccessibilityEvent.TYPE_VIEW_HOVER_ENTER
        }
        sendBroadcast(Intent(ACTION_SERVICE_READY).setPackage(packageName))

        shizukuReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    ACTION_SHIZUKU_START -> startShizukuMouseReader()
                    ACTION_SHIZUKU_STOP -> stopShizukuMouseReader()
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(ACTION_SHIZUKU_START)
            addAction(ACTION_SHIZUKU_STOP)
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            registerReceiver(shizukuReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(shizukuReceiver, filter)
        }
        try {
            Shizuku.addBinderReceivedListenerSticky(shizukuBinderReceivedListener)
            Shizuku.addBinderDeadListener(shizukuBinderDeadListener)
        } catch (e: Exception) {
            Log.w("BombiInput", "Não foi possível observar a conexão do Shizuku", e)
        }
        if (isShizukuEnabled()) startShizukuMouseReader()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // O movimento e os botões do mouse são lidos pelo Shizuku.
        // A Acessibilidade fica responsável pelas teclas físicas.
    }

    /**
     * Executa getevent com a identidade Shizuku. O AccessibilityService continua
     * responsável apenas pelo teclado; o Shizuku lê o dispositivo físico do mouse.
     */
    private fun shizukuProcess(command: Array<String>): Process {
        val method = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        ).apply { isAccessible = true }
        return method.invoke(null, command, null, null) as Process
    }

    /** Seleciona somente dispositivos que anunciam eixos relativos e botão de mouse. */
    private fun readMouseDevicePaths(): List<String> {
        var process: Process? = null
        return try {
            process = shizukuProcess(arrayOf("sh", "-c", "getevent -lp 2>&1"))
            val output = process.inputStream.bufferedReader().use { it.readText() }
            process.waitFor()
            output.split(Regex("(?=add device\\s+\\d+:)"))
                .mapNotNull { block ->
                    val devicePath = Regex("/dev/input/event\\d+").find(block)?.value
                        ?: return@mapNotNull null
                    // Alguns mouses expõem movimento e botões em nós event separados.
                    // Incluímos ambos os tipos para que getevent leia o conjunto completo.
                    val hasRelativeAxes = block.contains("REL_X") && block.contains("REL_Y")
                    val hasMouseButtons = listOf("BTN_LEFT", "BTN_RIGHT", "BTN_MIDDLE", "BTN_MOUSE")
                        .any { block.contains(it) }
                    if (hasRelativeAxes || hasMouseButtons) devicePath else null
                }.distinct()
        } catch (e: Exception) {
            Log.e("BombiInput", "Não foi possível localizar o mouse físico", e)
            emptyList()
        } finally {
            try { process?.destroy() } catch (_: Exception) {}
        }
    }

    private fun startShizukuMouseReader() {
        if (!isShizukuEnabled() || shizukuThread?.isAlive == true) return
        try {
            if (!Shizuku.pingBinder() ||
                Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED
            ) return
        } catch (e: Exception) {
            Log.w("BombiInput", "Shizuku ainda não está autorizado", e)
            return
        }

        shizukuThread = Thread({
            var child: Process? = null
            try {
                val mouseDevices = readMouseDevicePaths()
                if (mouseDevices.isEmpty()) {
                    Log.w("BombiInput", "Nenhum dispositivo de mouse com REL_X/REL_Y foi encontrado")
                    return@Thread
                }

                val command = arrayOf("getevent", "-lt", *mouseDevices.toTypedArray())
                child = shizukuProcess(command)
                shizukuProcess = child
                shizukuMouseActive = true

                val reader = BufferedReader(InputStreamReader(child.inputStream))
                var pointerX = 0f
                var pointerY = 0f
                var frameDx = 0f
                var frameDy = 0f

                while (!Thread.currentThread().isInterrupted) {
                    val line = reader.readLine() ?: break
                    when {
                        (line.contains("BTN_LEFT") || line.contains("BTN_MOUSE") ||
                            line.contains("BTN_RIGHT")) && line.contains("DOWN") -> {
                            sendBroadcast(
                                Intent(ACTION_MOUSE_BUTTON).setPackage(packageName)
                                    .putExtra(EXTRA_MOUSE_DOWN, true)
                            )
                        }
                        (line.contains("BTN_LEFT") || line.contains("BTN_MOUSE") ||
                            line.contains("BTN_RIGHT")) && line.contains("UP") -> {
                            sendBroadcast(
                                Intent(ACTION_MOUSE_BUTTON).setPackage(packageName)
                                    .putExtra(EXTRA_MOUSE_DOWN, false)
                            )
                        }
                        line.contains("REL_X") -> {
                            val raw = line.trim().substringAfterLast(' ')
                                .removePrefix("0x").toLongOrNull(16) ?: continue
                            val delta = if (raw > 0x7fffffffL) raw - 0x100000000L else raw
                            frameDx += delta.toFloat()
                        }
                        line.contains("REL_Y") -> {
                            val raw = line.trim().substringAfterLast(' ')
                                .removePrefix("0x").toLongOrNull(16) ?: continue
                            val delta = if (raw > 0x7fffffffL) raw - 0x100000000L else raw
                            frameDy += delta.toFloat()
                        }
                        line.contains("SYN_REPORT") -> {
                            if (frameDx != 0f || frameDy != 0f) {
                                pointerX += frameDx
                                pointerY += frameDy
                                val moveListener = mouseMoveListener
                                if (moveListener != null) {
                                    moveListener.invoke(pointerX, pointerY)
                                } else {
                                    sendBroadcast(
                                        Intent(ACTION_MOUSE_MOVE).setPackage(packageName)
                                            .putExtra(EXTRA_MOUSE_X, pointerX)
                                            .putExtra(EXTRA_MOUSE_Y, pointerY)
                                    )
                                }
                            }
                            frameDx = 0f
                            frameDy = 0f
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("BombiInput", "Falha ao ler movimento/cliques do mouse pelo Shizuku", e)
            } finally {
                shizukuMouseActive = false
                try { child?.destroy() } catch (_: Exception) {}
                if (shizukuProcess === child) shizukuProcess = null
                if (isShizukuEnabled() && !Thread.currentThread().isInterrupted) {
                    mainHandler.postDelayed({ startShizukuMouseReader() }, 100)
                }
            }
        }, "Bombi-Shizuku-Mouse").apply {
            isDaemon = true
            start()
        }
    }

    private fun stopShizukuMouseReader() {
        shizukuMouseActive = false
        try { shizukuThread?.interrupt() } catch (_: Exception) {}
        try { shizukuProcess?.destroy() } catch (_: Exception) {}
        shizukuThread = null
        shizukuProcess = null
    }

    private fun releaseCapturedKeys() {
        val keys = synchronized(pressedKeyCodes) {
            val snapshot = pressedKeyCodes.toList()
            pressedKeyCodes.clear()
            snapshot
        }
        keys.forEach { code ->
            val listener = keyStateListener
            if (listener != null) listener.invoke(code, false)
            else sendBroadcast(
                Intent(ACTION_KEY_STATE).setPackage(packageName)
                    .putExtra(EXTRA_KEY_CODE, code)
                    .putExtra(EXTRA_KEY_DOWN, false)
            )
        }
    }

    override fun onInterrupt() {
        releaseCapturedKeys()
        stopShizukuMouseReader()
        Log.i("BombiInput", "Acessibilidade interrompida; teclas liberadas")
    }

    override fun onDestroy() {
        releaseCapturedKeys()
        stopShizukuMouseReader()
        try { shizukuReceiver?.let { unregisterReceiver(it) } } catch (_: Exception) {}
        shizukuReceiver = null
        try { Shizuku.removeBinderReceivedListener(shizukuBinderReceivedListener) } catch (_: Exception) {}
        try { Shizuku.removeBinderDeadListener(shizukuBinderDeadListener) } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_NUMPAD_DIVIDE -> sendBroadcast(Intent(ACTION_SHORTCUT_TOGGLE).setPackage(packageName))
                KeyEvent.KEYCODE_NUMPAD_MULTIPLY -> sendBroadcast(Intent(ACTION_SHORTCUT_FIXED).setPackage(packageName))
                KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> sendBroadcast(Intent(ACTION_SHORTCUT_SMALLER).setPackage(packageName))
                KeyEvent.KEYCODE_NUMPAD_ADD -> sendBroadcast(Intent(ACTION_SHORTCUT_BIGGER).setPackage(packageName))
            }
        }
        if ((event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) ||
            event.action == KeyEvent.ACTION_UP
        ) {
            val down = event.action == KeyEvent.ACTION_DOWN
            if (down) pressedKeyCodes.add(event.keyCode) else pressedKeyCodes.remove(event.keyCode)
            val listener = keyStateListener
            if (listener != null) listener.invoke(event.keyCode, down)
            else sendBroadcast(
                Intent(ACTION_KEY_STATE).setPackage(packageName)
                    .putExtra(EXTRA_KEY_CODE, event.keyCode)
                    .putExtra(EXTRA_KEY_DOWN, down)
            )
        }
        // Never consume the physical key; the foreground app receives it normally.
        return false
    }

    companion object {
        @Volatile var keyStateListener: ((Int, Boolean) -> Unit)? = null
        @Volatile var mouseMoveListener: ((Float, Float) -> Unit)? = null
        const val ACTION_KEY_TAP = "com.example.bongocat.KEY_TAP"
        const val ACTION_KEY_STATE = "com.example.bongocat.KEY_STATE"
        const val EXTRA_KEY_DOWN = "key_down"
        const val ACTION_MOUSE_BUTTON = "com.example.bongocat.MOUSE_BUTTON"
        const val EXTRA_MOUSE_DOWN = "mouse_down"
        const val ACTION_MOUSE_MOVE = "com.example.bongocat.MOUSE_MOVE"
        const val ACTION_MOUSE_CLICK = "com.example.bongocat.MOUSE_CLICK"
        const val ACTION_SERVICE_READY = "com.example.bongocat.ACCESSIBILITY_READY"
        const val ACTION_SHORTCUT_TOGGLE = "com.example.bongocat.SHORTCUT_TOGGLE"
        const val ACTION_SHORTCUT_FIXED = "com.example.bongocat.SHORTCUT_FIXED"
        const val ACTION_SHORTCUT_SMALLER = "com.example.bongocat.SHORTCUT_SMALLER"
        const val ACTION_SHORTCUT_BIGGER = "com.example.bongocat.SHORTCUT_BIGGER"
        const val ACTION_SHIZUKU_START = "com.example.bongocat.SHIZUKU_START"
        const val ACTION_SHIZUKU_STOP = "com.example.bongocat.SHIZUKU_STOP"
        const val EXTRA_KEY_CODE = "key_code"
        const val EXTRA_MOUSE_X = "mouse_x"
        const val EXTRA_MOUSE_Y = "mouse_y"
    }
}
