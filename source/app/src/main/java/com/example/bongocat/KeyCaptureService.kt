package com.example.bongocat

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.os.Build
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.accessibilityservice.AccessibilityServiceInfo

/**
 * Captures physical keyboard events without consuming them.
 * Global mouse motion is handled separately by the Shizuku UserService.
 */
class KeyCaptureService : AccessibilityService() {
    private val inputModeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ACTION_INPUT_MODE_CHANGED) applyKeyFilterMode()
        }
    }

    override fun onCreate() {
        super.onCreate()
        val filter = IntentFilter(ACTION_INPUT_MODE_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(inputModeReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(inputModeReceiver, filter)
        }
    }

    private fun applyKeyFilterMode() {
        val ggCompatibility = getSharedPreferences("bongo_custom", MODE_PRIVATE)
            .getString("mouse_mode", "safe") == "gg"
        serviceInfo = serviceInfo.apply {
            flags = if (ggCompatibility) {
                flags and AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS.inv()
            } else {
                flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
            }
        }
        android.util.Log.i("BombiInput", if (ggCompatibility)
            "Filtro de teclas desativado para coexistir com GG Mouse Pro"
        else "Filtro de teclas do Bombi ativado")
    }

    override fun onServiceConnected() {
        serviceInfo = serviceInfo.apply {
            eventTypes = eventTypes or
                AccessibilityEvent.TYPE_VIEW_CLICKED or
                AccessibilityEvent.TYPE_VIEW_HOVER_ENTER or
                AccessibilityEvent.TYPE_VIEW_HOVER_EXIT or
                AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
        }
        applyKeyFilterMode()
        sendBroadcast(Intent(ACTION_SERVICE_READY).setPackage(packageName))
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        // Shizuku mode reads relative pointer deltas directly; ignore coarse view-center hover events.
        if (getSharedPreferences("bongo_custom", MODE_PRIVATE).getString("mouse_mode", "safe") in setOf("shizuku", "gg")) return
        // Eventos de acessibilidade de foco/hover não representam a posição real do cursor.
        // Usá-los fazia o mouse saltar sozinho entre centros de componentes.
        // Movimento real é lido somente pelo monitor Shizuku; aqui ficam apenas cliques.
        if(event.eventType==AccessibilityEvent.TYPE_VIEW_CLICKED ||
            event.eventType==AccessibilityEvent.TYPE_VIEW_LONG_CLICKED) {
            sendBroadcast(Intent(ACTION_MOUSE_CLICK).setPackage(packageName))
        }
    }

    override fun onInterrupt() {
        // Android may interrupt accessibility feedback temporarily. The system
        // owns this service lifecycle; do not tear down any input state here.
        android.util.Log.i("BombiInput", "Acessibilidade interrompida temporariamente")
    }

    override fun onDestroy() {
        try { unregisterReceiver(inputModeReceiver) } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            when(event.keyCode){
                KeyEvent.KEYCODE_NUMPAD_DIVIDE -> sendBroadcast(Intent(ACTION_SHORTCUT_TOGGLE).setPackage(packageName))
                KeyEvent.KEYCODE_NUMPAD_MULTIPLY -> sendBroadcast(Intent(ACTION_SHORTCUT_FIXED).setPackage(packageName))
                KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> sendBroadcast(Intent(ACTION_SHORTCUT_SMALLER).setPackage(packageName))
                KeyEvent.KEYCODE_NUMPAD_ADD -> sendBroadcast(Intent(ACTION_SHORTCUT_BIGGER).setPackage(packageName))
            }
        }
        // Só transmite o primeiro DOWN e o UP real; repetições de tecla não
        // devem enfileirar broadcasts nem atrasar o desenho da pata.
        if((event.action==KeyEvent.ACTION_DOWN && event.repeatCount==0) || event.action==KeyEvent.ACTION_UP) {
            val down = event.action == KeyEvent.ACTION_DOWN
            // Caminho direto dentro do processo: evita fila/latência de BroadcastReceiver
            // para cada tecla. O broadcast fica apenas como fallback se o overlay ainda não iniciou.
            val listener = keyStateListener
            if (listener != null) listener.invoke(event.keyCode, down)
            else sendBroadcast(Intent(ACTION_KEY_STATE).setPackage(packageName)
                .putExtra(EXTRA_KEY_CODE,event.keyCode)
                .putExtra(EXTRA_KEY_DOWN,down))
        }
        // Never consume the physical key; the foreground app receives it normally.
        return false
    }

    companion object {
        @Volatile var keyStateListener: ((Int, Boolean) -> Unit)? = null
        const val ACTION_KEY_TAP = "com.example.bongocat.KEY_TAP"
        const val ACTION_KEY_STATE = "com.example.bongocat.KEY_STATE"
        const val EXTRA_KEY_DOWN = "key_down"
        const val ACTION_MOUSE_BUTTON = "com.example.bongocat.MOUSE_BUTTON"
        const val EXTRA_MOUSE_DOWN = "mouse_down"
        const val ACTION_MOUSE_MOVE = "com.example.bongocat.MOUSE_MOVE"
        const val ACTION_MOUSE_CLICK = "com.example.bongocat.MOUSE_CLICK"
        const val ACTION_SERVICE_READY = "com.example.bongocat.ACCESSIBILITY_READY"
        const val ACTION_INPUT_MODE_CHANGED = "com.example.bongocat.INPUT_MODE_CHANGED"
        const val ACTION_SHORTCUT_TOGGLE = "com.example.bongocat.SHORTCUT_TOGGLE"
        const val ACTION_SHORTCUT_FIXED = "com.example.bongocat.SHORTCUT_FIXED"
        const val ACTION_SHORTCUT_SMALLER = "com.example.bongocat.SHORTCUT_SMALLER"
        const val ACTION_SHORTCUT_BIGGER = "com.example.bongocat.SHORTCUT_BIGGER"
        const val EXTRA_KEY_CODE = "key_code"
        const val EXTRA_MOUSE_X = "mouse_x"
        const val EXTRA_MOUSE_Y = "mouse_y"
    }
}
