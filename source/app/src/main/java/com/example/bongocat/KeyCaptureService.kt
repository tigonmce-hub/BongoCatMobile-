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
    private var shizukuListenersRegistered = false
    @Volatile private var shizukuMouseActive = false

    private val shizukuBinderReceivedListener = Shizuku.OnBinderReceivedListener {
        if (getSharedPreferences("bongo_custom", MODE_PRIVATE).getString("mouse_mode", "safe") == "shizuku") {
            startShizukuMouseMonitor()
        }
    }
    private val shizukuBinderDeadListener = Shizuku.OnBinderDeadListener {
        try { shizukuProcess?.destroy() } catch (_: Exception) {}
    }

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
        shizukuReceiver?.let { try { unregisterReceiver(it) } catch (_: Exception) {} }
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
        if (!shizukuListenersRegistered) {
            try {
                Shizuku.addBinderReceivedListenerSticky(shizukuBinderReceivedListener)
                Shizuku.addBinderDeadListener(shizukuBinderDeadListener)
                shizukuListenersRegistered = true
            } catch (e: Exception) {
                android.util.Log.w("BombiMouse", "Não foi possível observar a conexão do Shizuku", e)
            }
        }
        if(getSharedPreferences("bongo_custom",MODE_PRIVATE).getString("mouse_mode","safe")=="shizuku") startShizukuMouseMonitor()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        // Shizuku mode reads relative pointer deltas directly; ignore coarse view-center hover events.
        if(getSharedPreferences("bongo_custom",MODE_PRIVATE).getString("mouse_mode","safe")=="shizuku" && shizukuMouseActive) return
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
        stopShizukuMouseMonitor()
        shizukuReceiver?.let { try { unregisterReceiver(it) } catch (_: Exception) {} }
        shizukuReceiver = null
        if (shizukuListenersRegistered) {
            try { Shizuku.removeBinderReceivedListener(shizukuBinderReceivedListener) } catch (_: Exception) {}
            try { Shizuku.removeBinderDeadListener(shizukuBinderDeadListener) } catch (_: Exception) {}
            shizukuListenersRegistered = false
        }
        super.onDestroy()
    }

    private fun startShizukuMouseMonitor(){
        if(shizukuThread?.isAlive==true) return
        try{
            if(!Shizuku.pingBinder() || Shizuku.checkSelfPermission()!=PackageManager.PERMISSION_GRANTED) return
        }catch(_:Exception){return}
        shizukuThread=Thread{
            // Keep the reader alive across getevent EOF/process exits. Some devices
            // terminate long-running shell processes after a period of inactivity.
            while(!Thread.currentThread().isInterrupted){
                var process:Process?=null
                try{
                    if(!Shizuku.pingBinder() || Shizuku.checkSelfPermission()!=PackageManager.PERMISSION_GRANTED){
                        shizukuMouseActive=false
                        Thread.sleep(1500)
                        continue
                    }
                    val method=Shizuku::class.java.getDeclaredMethod("newProcess",Array<String>::class.java,Array<String>::class.java,String::class.java).apply{isAccessible=true}
                    process=method.invoke(null,arrayOf("sh","-c","getevent -lt 2>&1"),null,null) as Process
                    shizukuProcess=process
                    shizukuMouseActive=true
                    android.util.Log.i("BombiMouse","Leitor getevent iniciado")
                    BufferedReader(InputStreamReader(process.inputStream)).use{reader->
                        var px=0f; var py=0f
                        var frameDx=0f; var frameDy=0f
                        while(!Thread.currentThread().isInterrupted){
                            val line=reader.readLine()?:break
                            when {
                                line.contains("BTN_LEFT") && line.contains("DOWN") -> sendBroadcast(Intent(ACTION_MOUSE_BUTTON).setPackage(packageName).putExtra(EXTRA_MOUSE_DOWN,true))
                                line.contains("BTN_LEFT") && line.contains("UP") -> sendBroadcast(Intent(ACTION_MOUSE_BUTTON).setPackage(packageName).putExtra(EXTRA_MOUSE_DOWN,false))
                                line.contains("REL_X") || line.contains("REL_Y") -> {
                                    val raw=line.trim().substringAfterLast(' ').removePrefix("0x").toLongOrNull(16) ?: continue
                                    val delta=if(raw>0x7fffffffL) raw-0x100000000L else raw
                                    if(line.contains("REL_X")) frameDx+=delta.toFloat() else frameDy+=delta.toFloat()
                                }
                                line.contains("SYN_REPORT") -> {
                                    if(frameDx!=0f || frameDy!=0f) {
                                        px+=frameDx; py+=frameDy
                                        sendBroadcast(Intent(ACTION_MOUSE_MOVE).setPackage(packageName)
                                            .putExtra(EXTRA_MOUSE_X,px).putExtra(EXTRA_MOUSE_Y,py))
                                        frameDx=0f; frameDy=0f
                                    }
                                }
                            }
                        }
                    }
                }catch(e:InterruptedException){
                    Thread.currentThread().interrupt()
                }catch(e:Exception){
                    android.util.Log.w("BombiMouse","Leitor getevent caiu; tentando reconectar",e)
                }finally{
                    shizukuMouseActive=false
                    try{process?.destroy()}catch(_:Exception){}
                    if(shizukuProcess===process) shizukuProcess=null
                }
                if(!Thread.currentThread().isInterrupted){
                    try{Thread.sleep(1000)}catch(_:InterruptedException){Thread.currentThread().interrupt()}
                }
            }
            shizukuMouseActive=false
            shizukuProcess=null
        }.apply{name="Bombi-Shizuku-Mouse";isDaemon=true;start()}
    }

    private fun stopShizukuMouseMonitor(){
        val thread=shizukuThread
        shizukuThread=null
        shizukuMouseActive=false
        try{thread?.interrupt()}catch(_:Exception){}
        try{shizukuProcess?.destroy()}catch(_:Exception){}
        shizukuProcess=null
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
        const val ACTION_SHIZUKU_START = "com.example.bongocat.SHIZUKU_START"
        const val ACTION_SHIZUKU_STOP = "com.example.bongocat.SHIZUKU_STOP"
        const val EXTRA_KEY_CODE = "key_code"
        const val EXTRA_MOUSE_X = "mouse_x"
        const val EXTRA_MOUSE_Y = "mouse_y"
    }
}
