package com.example.bongocat

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Observes keyboard keys without consuming them. Mouse capture is intentionally disabled
 * because Android routes requested mouse motion events away from foreground apps.
 * Keyboard events are observed and returned as false so Android can pass them on.
 */
class KeyCaptureService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            sendBroadcast(Intent(ACTION_KEY_TAP).setPackage(packageName).putExtra(EXTRA_KEY_CODE, event.keyCode))
        }
        // false = do not consume the key; Android should deliver it to the foreground app.
        return false
    }

    companion object {
        const val ACTION_KEY_TAP = "com.example.bongocat.KEY_TAP"
        const val ACTION_MOUSE_MOVE = "com.example.bongocat.MOUSE_MOVE"
        const val ACTION_MOUSE_CLICK = "com.example.bongocat.MOUSE_CLICK"
        const val EXTRA_KEY_CODE = "key_code"
        const val EXTRA_MOUSE_X = "mouse_x"
        const val EXTRA_MOUSE_Y = "mouse_y"
    }
}
