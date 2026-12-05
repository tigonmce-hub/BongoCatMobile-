package com.example.bongocat

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Rect

/**
 * Observes keyboard and accessibility-level mouse hover/click activity without consuming input.
 * Raw global mouse motion capture is intentionally avoided because Android diverts those events.
 */
class KeyCaptureService : AccessibilityService() {
    override fun onServiceConnected() {
        // Reassert key filtering at runtime; returning false keeps keys flowing to the app.
        serviceInfo = serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
            eventTypes = eventTypes or AccessibilityEvent.TYPE_VIEW_CLICKED or AccessibilityEvent.TYPE_VIEW_HOVER_ENTER
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val source = event.source
        val bounds = Rect()
        try { source?.getBoundsInScreen(bounds) } catch (_: Exception) {}
        if (bounds.isEmpty) return
        val x = bounds.exactCenterX()
        val y = bounds.exactCenterY()
        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_HOVER_ENTER -> {
                sendBroadcast(Intent(ACTION_MOUSE_MOVE).setPackage(packageName)
                    .putExtra(EXTRA_MOUSE_X, x).putExtra(EXTRA_MOUSE_Y, y))
            }
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                sendBroadcast(Intent(ACTION_MOUSE_MOVE).setPackage(packageName)
                    .putExtra(EXTRA_MOUSE_X, x).putExtra(EXTRA_MOUSE_Y, y))
                sendBroadcast(Intent(ACTION_MOUSE_CLICK).setPackage(packageName))
            }
        }
    }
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
