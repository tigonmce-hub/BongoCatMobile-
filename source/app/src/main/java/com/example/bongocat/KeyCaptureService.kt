package com.example.bongocat

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.KeyEvent
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.accessibilityservice.AccessibilityServiceInfo

/**
 * Captures physical keyboard events without consuming them.
 * Global mouse motion is handled separately by the Shizuku UserService.
 */
class KeyCaptureService : AccessibilityService() {
    private val pressedKeyCodes = java.util.Collections.synchronizedSet(mutableSetOf<Int>())
    override fun onServiceConnected() {
        serviceInfo = serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
            eventTypes = eventTypes or
                AccessibilityEvent.TYPE_VIEW_CLICKED or
                AccessibilityEvent.TYPE_VIEW_LONG_CLICKED or
                AccessibilityEvent.TYPE_VIEW_HOVER_ENTER
        }
        sendBroadcast(Intent(ACTION_SERVICE_READY).setPackage(packageName))
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        // Implementação original: acompanha os eventos de hover da Acessibilidade.
        // Usa os limites do elemento sob o ponteiro, sem capturar nem consumir o mouse.
        val source = event.source
        val bounds = Rect()
        try { source?.getBoundsInScreen(bounds) } catch (_: Exception) {}
        if (!bounds.isEmpty) {
            val x = bounds.exactCenterX()
            val y = bounds.exactCenterY()
            when (event.eventType) {
                AccessibilityEvent.TYPE_VIEW_HOVER_ENTER -> {
                    sendBroadcast(Intent(ACTION_MOUSE_MOVE).setPackage(packageName)
                        .putExtra(EXTRA_MOUSE_X, x).putExtra(EXTRA_MOUSE_Y, y))
                }
                AccessibilityEvent.TYPE_VIEW_CLICKED,
                AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> {
                    sendBroadcast(Intent(ACTION_MOUSE_MOVE).setPackage(packageName)
                        .putExtra(EXTRA_MOUSE_X, x).putExtra(EXTRA_MOUSE_Y, y))
                    sendBroadcast(Intent(ACTION_MOUSE_CLICK).setPackage(packageName))
                }
            }
        }
    }

    private fun releaseCapturedKeys() {
        val keys= synchronized(pressedKeyCodes) {
            val snapshot=pressedKeyCodes.toList()
            pressedKeyCodes.clear()
            snapshot
        }
        keys.forEach { code ->
            val listener=keyStateListener
            if(listener!=null) listener.invoke(code,false)
            else sendBroadcast(Intent(ACTION_KEY_STATE).setPackage(packageName)
                .putExtra(EXTRA_KEY_CODE,code).putExtra(EXTRA_KEY_DOWN,false))
        }
    }

    override fun onInterrupt() {
        releaseCapturedKeys()
        android.util.Log.i("BombiInput", "Acessibilidade interrompida; teclas liberadas")
    }

    override fun onDestroy() {
        releaseCapturedKeys()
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
            if(down) pressedKeyCodes.add(event.keyCode) else pressedKeyCodes.remove(event.keyCode)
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
        const val ACTION_SHORTCUT_TOGGLE = "com.example.bongocat.SHORTCUT_TOGGLE"
        const val ACTION_SHORTCUT_FIXED = "com.example.bongocat.SHORTCUT_FIXED"
        const val ACTION_SHORTCUT_SMALLER = "com.example.bongocat.SHORTCUT_SMALLER"
        const val ACTION_SHORTCUT_BIGGER = "com.example.bongocat.SHORTCUT_BIGGER"
        const val EXTRA_KEY_CODE = "key_code"
        const val EXTRA_MOUSE_X = "mouse_x"
        const val EXTRA_MOUSE_Y = "mouse_y"
    }
}
