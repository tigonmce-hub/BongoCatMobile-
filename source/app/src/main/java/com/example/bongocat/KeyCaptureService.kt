package com.example.bongocat

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.accessibilityservice.AccessibilityServiceInfo
import android.graphics.Rect
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Observes physical keyboard events and accessibility hover/click events.
 * It deliberately does not request raw global mouse motion, which diverts input
 * away from the foreground application on Android.
 */
class KeyCaptureService : AccessibilityService() {
    private var shizukuProcess: Process? = null
    private var shizukuThread: Thread? = null
    private var shizukuReceiver: BroadcastReceiver? = null
    @Volatile private var shizukuMouseActive = false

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
        shizukuReceiver=object:BroadcastReceiver(){
            override fun onReceive(context:Context?,intent:Intent?){
                when(intent?.action){
                    ACTION_SHIZUKU_START -> startShizukuMouseMonitor()
                    ACTION_SHIZUKU_STOP -> stopShizukuMouseMonitor()
                }
            }
        }
        val filter=IntentFilter().apply{addAction(ACTION_SHIZUKU_START);addAction(ACTION_SHIZUKU_STOP)}
        if(android.os.Build.VERSION.SDK_INT>=33) {
            registerReceiver(shizukuReceiver,filter,Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(shizukuReceiver,filter)
        }
        if(getSharedPreferences("bongo_custom",MODE_PRIVATE).getString("mouse_mode","safe")=="shizuku") startShizukuMouseMonitor()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        // Shizuku mode reads relative pointer deltas directly; ignore coarse view-center hover events.
        if(getSharedPreferences("bongo_custom",MODE_PRIVATE).getString("mouse_mode","safe")=="shizuku" && shizukuMouseActive) return
        // Do not require a source for every event: some accessibility events have none.
        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_HOVER_ENTER,
            AccessibilityEvent.TYPE_VIEW_HOVER_MOVE,
            AccessibilityEvent.TYPE_VIEW_HOVER_EXIT,
            AccessibilityEvent.TYPE_VIEW_CLICKED,
            AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> {
                val bounds = Rect()
                val source = event.source
                try {
                    source?.getBoundsInScreen(bounds)
                } catch (_: Exception) {
                } finally {
                    source?.recycle()
                }
                if (!bounds.isEmpty) {
                    sendBroadcast(
                        Intent(ACTION_MOUSE_MOVE).setPackage(packageName)
                            .putExtra(EXTRA_MOUSE_X, bounds.exactCenterX())
                            .putExtra(EXTRA_MOUSE_Y, bounds.exactCenterY())
                    )
                }
                if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
                    event.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED) {
                    sendBroadcast(Intent(ACTION_MOUSE_CLICK).setPackage(packageName))
                }
            }
        }
    }

    override fun onInterrupt() { stopShizukuMouseMonitor() }

    private fun startShizukuMouseMonitor(){
        if(shizukuThread?.isAlive==true) return
        try{
            if(!Shizuku.pingBinder() || Shizuku.checkSelfPermission()!=PackageManager.PERMISSION_GRANTED) return
        }catch(_:Exception){return}
        shizukuThread=Thread{
            try{
                val method=Shizuku::class.java.getDeclaredMethod("newProcess",Array<String>::class.java,Array<String>::class.java,String::class.java).apply{isAccessible=true}
                val process=method.invoke(null,arrayOf("sh","-c","getevent -lt 2>&1"),null,null) as Process
                shizukuProcess=process
                shizukuMouseActive=true
                val reader=BufferedReader(InputStreamReader(process.inputStream))
                var px=0f; var py=0f
                while(!Thread.currentThread().isInterrupted){
                    val line=reader.readLine()?:break
                    when {
                        line.contains("BTN_LEFT") && line.contains("DOWN") -> sendBroadcast(Intent(ACTION_MOUSE_BUTTON).setPackage(packageName).putExtra(EXTRA_MOUSE_DOWN,true))
                        line.contains("BTN_LEFT") && line.contains("UP") -> sendBroadcast(Intent(ACTION_MOUSE_BUTTON).setPackage(packageName).putExtra(EXTRA_MOUSE_DOWN,false))
                        line.contains("REL_X") || line.contains("REL_Y") -> {
                            val raw=line.trim().substringAfterLast(' ').removePrefix("0x").toLongOrNull(16) ?: continue
                            val delta=if(raw>0x7fffffffL) raw-0x100000000L else raw
                            if(line.contains("REL_X")) px+=delta.toFloat() else py+=delta.toFloat()
                            sendBroadcast(Intent(ACTION_MOUSE_MOVE).setPackage(packageName).putExtra(EXTRA_MOUSE_X,px).putExtra(EXTRA_MOUSE_Y,py))
                        }
                    }
                }
            }catch(_:Exception){}
            finally{shizukuMouseActive=false;try{shizukuProcess?.destroy()}catch(_:Exception){};shizukuProcess=null}
        }.apply{name="Bombi-Shizuku-Mouse";isDaemon=true;start()}
    }

    private fun stopShizukuMouseMonitor(){
        try{shizukuThread?.interrupt();shizukuProcess?.destroy()}catch(_:Exception){}
        shizukuMouseActive=false
        shizukuThread=null;shizukuProcess=null
    }

    override fun onDestroy(){
        stopShizukuMouseMonitor()
        try{shizukuReceiver?.let{unregisterReceiver(it)}}catch(_:Exception){}
        shizukuReceiver=null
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
        if(event.action==KeyEvent.ACTION_DOWN || event.action==KeyEvent.ACTION_UP) {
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
        const val ACTION_SHIZUKU_START = "com.example.bongocat.SHIZUKU_START"
        const val ACTION_SHIZUKU_STOP = "com.example.bongocat.SHIZUKU_STOP"
        const val EXTRA_KEY_CODE = "key_code"
        const val EXTRA_MOUSE_X = "mouse_x"
        const val EXTRA_MOUSE_Y = "mouse_y"
    }
}
