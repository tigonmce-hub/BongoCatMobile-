package com.example.bongocat

import android.os.RemoteException
import android.view.KeyEvent
import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Runs inside Shizuku's shell-privileged UserService process.
 * It owns getevent independently from the app's AccessibilityService.
 */
class ShizukuInputUserService : IInputMonitor.Stub() {
    @Volatile private var running = false
    @Volatile private var readerThread: Thread? = null
    @Volatile private var process: Process? = null
    @Volatile private var listener: IInputMonitorCallback? = null

    override fun start(callback: IInputMonitorCallback) {
        listener = callback
        if (readerThread?.isAlive == true) {
            notifyStatus("Leitor do mouse já está ativo")
            return
        }
        running = true
        readerThread = Thread({ readLoop() }, "Bombi-Shizuku-UserService").apply {
            isDaemon = true
            start()
        }
    }

    override fun stop() {
        running = false
        try { readerThread?.interrupt() } catch (_: Exception) {}
        try { process?.destroy() } catch (_: Exception) {}
        process = null
        readerThread = null
    }

    override fun destroy() {
        stop()
        System.exit(0)
    }

    private fun readLoop() {
        while (running && !Thread.currentThread().isInterrupted) {
            var child: Process? = null
            try {
                child = Runtime.getRuntime().exec(arrayOf("sh", "-c", "exec getevent -lt 2>&1"))
                process = child
                notifyStatus("Leitor getevent conectado")
                BufferedReader(InputStreamReader(child.inputStream)).use { reader ->
                    var frameDx = 0f
                    var frameDy = 0f
                    var pointerX = 0f
                    var pointerY = 0f
                    var lastAbsX: Long? = null
                    var lastAbsY: Long? = null
                    while (running && !Thread.currentThread().isInterrupted) {
                        val line = reader.readLine() ?: break
                        when {
                            (line.contains("BTN_LEFT") || line.contains("BTN_TOUCH")) && line.contains("DOWN") ->
                                notifyButton(true)
                            (line.contains("BTN_LEFT") || line.contains("BTN_TOUCH")) && line.contains("UP") ->
                                notifyButton(false)
                            line.contains("EV_KEY") -> {
                                val keyName = line.substringAfter("EV_KEY").trim().substringBefore(" ").trim()
                                val state = line.trim().substringAfterLast(" ")
                                val keyCode = androidKeyCode(keyName)
                                if (keyCode != KeyEvent.KEYCODE_UNKNOWN) {
                                    when (state) {
                                        "DOWN" -> notifyKey(keyCode, true)
                                        "UP" -> notifyKey(keyCode, false)
                                    }
                                }
                            }
                            line.contains("REL_X") || line.contains("REL_Y") -> {
                                val raw = line.trim().substringAfterLast(' ')
                                    .removePrefix("0x").toLongOrNull(16) ?: continue
                                val delta = if (raw > 0x7fffffffL) raw - 0x100000000L else raw
                                if (line.contains("REL_X")) frameDx += delta.toFloat()
                                else frameDy += delta.toFloat()
                            }
                            // GG Mouse Pro and some Android mouse bridges expose pointer
                            // motion as absolute touchscreen axes instead of REL_X/REL_Y.
                            line.contains("EV_ABS") && (line.contains("ABS_X") || line.contains("ABS_MT_POSITION_X")) -> {
                                val raw = line.trim().substringAfterLast(' ').removePrefix("0x").toLongOrNull(16) ?: continue
                                val value = if (raw > 0x7fffffffL) raw - 0x100000000L else raw
                                lastAbsX?.let { frameDx += (value - it).toFloat() / 16f }
                                lastAbsX = value
                            }
                            line.contains("EV_ABS") && (line.contains("ABS_Y") || line.contains("ABS_MT_POSITION_Y")) -> {
                                val raw = line.trim().substringAfterLast(' ').removePrefix("0x").toLongOrNull(16) ?: continue
                                val value = if (raw > 0x7fffffffL) raw - 0x100000000L else raw
                                lastAbsY?.let { frameDy += (value - it).toFloat() / 16f }
                                lastAbsY = value
                            }
                            line.contains("SYN_REPORT") -> {
                                if (frameDx != 0f || frameDy != 0f) {
                                    pointerX += frameDx
                                    pointerY += frameDy
                                    notifyMove(pointerX, pointerY)
                                    frameDx = 0f
                                    frameDy = 0f
                                }
                            }
                        }
                    }
                }
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (e: Exception) {
                Log.w("BombiInputUser", "Leitor getevent caiu; reconectando", e)
                notifyStatus("Leitor interrompido; reconectando")
            } finally {
                try { child?.destroy() } catch (_: Exception) {}
                if (process === child) process = null
            }
            if (running && !Thread.currentThread().isInterrupted) {
                try { Thread.sleep(900) } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
        }
        notifyStatus("Leitor do mouse parado")
    }

    private fun notifyMove(x: Float, y: Float) {
        try { listener?.onMouseMove(x, y) } catch (_: RemoteException) {}
    }

    private fun notifyButton(down: Boolean) {
        try { listener?.onMouseButton(down) } catch (_: RemoteException) {}
    }

    private fun notifyKey(keyCode: Int, down: Boolean) {
        try { listener?.onKeyEvent(keyCode, down) } catch (_: RemoteException) {}
    }

    private fun androidKeyCode(linuxName: String): Int {
        if (!linuxName.startsWith("KEY_")) return KeyEvent.KEYCODE_UNKNOWN
        val suffix = when (linuxName) {
            "KEY_LEFTSHIFT" -> "SHIFT_LEFT"
            "KEY_RIGHTSHIFT" -> "SHIFT_RIGHT"
            "KEY_LEFTCTRL" -> "CTRL_LEFT"
            "KEY_RIGHTCTRL" -> "CTRL_RIGHT"
            "KEY_LEFTALT" -> "ALT_LEFT"
            "KEY_RIGHTALT" -> "ALT_RIGHT"
            "KEY_ESC" -> "ESCAPE"
            "KEY_BACKSPACE" -> "DEL"
            "KEY_CAPSLOCK" -> "CAPS_LOCK"
            "KEY_PAGEUP" -> "PAGE_UP"
            "KEY_PAGEDOWN" -> "PAGE_DOWN"
            "KEY_KPENTER" -> "NUMPAD_ENTER"
            "KEY_KPSLASH" -> "NUMPAD_DIVIDE"
            "KEY_KPASTERISK" -> "NUMPAD_MULTIPLY"
            "KEY_KPMINUS" -> "NUMPAD_SUBTRACT"
            "KEY_KPPLUS" -> "NUMPAD_ADD"
            "KEY_KPDOT" -> "NUMPAD_DOT"
            else -> linuxName.removePrefix("KEY_")
        }
        return KeyEvent.keyCodeFromString("KEYCODE_" + suffix)
            .takeIf { it != KeyEvent.KEYCODE_UNKNOWN } ?: KeyEvent.KEYCODE_UNKNOWN
    }

    private fun notifyStatus(status: String) {
        try { listener?.onReaderStatus(status) } catch (_: RemoteException) {}
    }
}