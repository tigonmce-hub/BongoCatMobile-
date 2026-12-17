package com.example.bongocat

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.os.Build
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Experimental global input observer.
 * Keyboard events are observed and returned as false so Android can pass them on.
 * Mouse motion observation is available on Android 14+ through AccessibilityService.
 */
class KeyCaptureService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        if (Build.VERSION.SDK_INT >= 34) {
            val info = serviceInfo
            info.setMotionEventSources(
                InputDevice.SOURCE_MOUSE or
                InputDevice.SOURCE_MOUSE_RELATIVE
            )
            serviceInfo = info
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            sendBroadcast(Intent(ACTION_KEY_TAP).setPackage(packageName).putExtra(EXTRA_KEY_CODE, event.keyCode))
        }
        // false = do not consume the key; Android should deliver it to the foreground app.
        return false
    }

    override fun onMotionEvent(event: MotionEvent) {
        if (Build.VERSION.SDK_INT < 34) return
        val isMouse = (event.source and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE ||
            (event.source and InputDevice.SOURCE_MOUSE_RELATIVE) == InputDevice.SOURCE_MOUSE_RELATIVE
        if (!isMouse) return

        val action = when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_MOVE -> ACTION_MOUSE_MOVE
            MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.ACTION_DOWN -> ACTION_MOUSE_CLICK
            else -> null
        } ?: return

        sendBroadcast(Intent(action).apply {
            setPackage(packageName)
            putExtra(EXTRA_MOUSE_X, event.rawX)
            putExtra(EXTRA_MOUSE_Y, event.rawY)
        })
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
