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
    private val pressedKeyCodes = java.util.Collections.synchronizedSet(mutableSetOf<Int>())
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
        // GG Mouse Pro can inject virtual keyboard events that are invisible to getevent.
        // Keep Android's accessibility key observer enabled in every mode. onKeyEvent()
        // returns false, so the foreground game still receives every key.
        serviceInfo = serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        }
        android.util.Log.i("BombiInput", "Observador de teclas ativo; eventos não são consumidos")
    }

    override fun onServiceConnected() {
        serviceInfo = serviceInfo.apply {
            eventTypes = eventTypes or
                AccessibilityEvent.TYPE_VIEW_CLICKED or
                AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
        }
        applyKeyFilterMode()
        sendBroadcast(Intent(ACTION_SERVICE_READY).setPackage(packageName))
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        // Shizuku mode reads relative pointer deltas directly; ignore coarse view-center hover events.
        if (getSharedPreferences("bongo_custom", MODE_PRIVATE).getString("mouse_mode", "safe") in setOf("complete", "shizuku", "gg")) return
        // Eventos de acessibilidade de foco/hover não representam a posição real do cursor.
        // Usá-los fazia o mouse saltar sozinho entre centros de componentes.
        // Movimento real é lido somente pelo monitor Shizuku; aqui ficam apenas cliques.
        if(event.eventType==AccessibilityEvent.TYPE_VIEW_CLICKED ||
            event.eventType==AccessibilityEvent.TYPE_VIEW_LONG_CLICKED) {
            sendBroadcast(Intent(ACTION_MOUSE_CLICK).setPackage(packageName))
        }
    }

    private fun releaseCapturedKeys() {
        val keys = synchronized(pressedKeyCodes) {
            val snapshot = pressedKeyCodes.toList()
            pressedKeyCodes.clear()
            snapshot
        }
        keys.forEach { code -> sendAccessibilityKeyState(code, false) }
    }

    private fun sendAccessibilityKeyState(code: Int, down: Boolean) {
        sendBroadcast(Intent(ACTION_ACCESSIBILITY_KEY_STATE).setPackage(packageName)
            .putExtra(EXTRA_KEY_CODE, code)
            .putExtra(EXTRA_KEY_DOWN, down))
    }

    override fun onInterrupt() {
        releaseCapturedKeys()
        android.util.Log.i("BombiInput", "Acessibilidade interrompida; teclas liberadas")
    }

    override fun onDestroy() {
        releaseCapturedKeys()
        try { unregisterReceiver(inputModeReceiver) } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (pressedKeyCodes.add(event.keyCode)) sendAccessibilityKeyState(event.keyCode, true)
            }
            KeyEvent.ACTION_UP -> {
                if (pressedKeyCodes.remove(event.keyCode)) sendAccessibilityKeyState(event.keyCode, false)
            }
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            when(event.keyCode){
                KeyEvent.KEYCODE_NUMPAD_DIVIDE -> sendBroadcast(Intent(ACTION_SHORTCUT_TOGGLE).setPackage(packageName))
                KeyEvent.KEYCODE_NUMPAD_MULTIPLY -> sendBroadcast(Intent(ACTION_SHORTCUT_FIXED).setPackage(packageName))
                KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> sendBroadcast(Intent(ACTION_SHORTCUT_SMALLER).setPackage(packageName))
                KeyEvent.KEYCODE_NUMPAD_ADD -> sendBroadcast(Intent(ACTION_SHORTCUT_BIGGER).setPackage(packageName))
            }
        }
        // A animação das teclas é alimentada pelo monitor Shizuku, que observa
        // o teclado físico e o dispositivo virtual criado pelo GG Mouse Pro.
        // Este serviço trata apenas os atalhos e nunca consome a tecla.
        return false
    }

    companion object {
        const val ACTION_KEY_TAP = "com.example.bongocat.KEY_TAP"
        const val ACTION_KEY_STATE = "com.example.bongocat.KEY_STATE"
        const val ACTION_ACCESSIBILITY_KEY_STATE = "com.example.bongocat.ACCESSIBILITY_KEY_STATE"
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
