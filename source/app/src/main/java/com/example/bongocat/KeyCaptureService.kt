package com.example.bongocat

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.Context
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Rect

/**
 * Observes physical keyboard events and accessibility hover/click events.
 * It deliberately does not request raw global mouse motion, which diverts input
 * away from the foreground application on Android.
 */
class KeyCaptureService : AccessibilityService() {
    override fun onServiceConnected() {
        serviceInfo = serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
            eventTypes = eventTypes or
                AccessibilityEvent.TYPE_VIEW_CLICKED or
                AccessibilityEvent.TYPE_VIEW_HOVER_ENTER or
                AccessibilityEvent.TYPE_VIEW_HOVER_EXIT or
                AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
        }
        sendBroadcast(Intent(ACTION_SERVICE_READY).setPackage(packageName))
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        // Shizuku mode reads relative pointer deltas directly; ignore coarse view-center hover events.
        if (getSharedPreferences("bongo_custom", MODE_PRIVATE).getString("mouse_mode", "safe") == "shizuku") return
        // Eventos de acessibilidade de foco/hover não representam a posição real do cursor.
        // Usá-los fazia o mouse saltar sozinho entre centros de componentes.
        // Movimento real é lido somente pelo monitor Shizuku; aqui ficam apenas cliques.
        if(event.eventType==AccessibilityEvent.TYPE_VIEW_CLICKED ||
            event.eventType==AccessibilityEvent.TYPE_VIEW_LONG_CLICKED) {
            sendBroadcast(Intent(ACTION_MOUSE_CLICK).setPackage(packageName))
        }
    }

    override fun onInterrupt() {
        // Accessibility can be temporarily interrupted by Android. Keep the
        // independent Shizuku reader alive across settings/app changes.
        android.util.Log.i("BombiInput", "Acessibilidade interrompida; mantendo captura")
    }

    override fun onDestroy() {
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
            sendBroadcast(Intent(ACTION_KEY_STATE).setPackage(packageName)
                .putExtra(EXTRA_KEY_CODE,event.keyCode)
                .putExtra(EXTRA_KEY_DOWN,event.action==KeyEvent.ACTION_DOWN))
        }
        // Never consume the physical key; the foreground app receives it normally.
        return false
    }

    companion object {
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
