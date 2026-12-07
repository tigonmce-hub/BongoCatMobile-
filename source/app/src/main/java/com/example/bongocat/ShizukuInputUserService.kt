package com.example.bongocat

import android.os.RemoteException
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
                    while (running && !Thread.currentThread().isInterrupted) {
                        val line = reader.readLine() ?: break
                        when {
                            line.contains("BTN_LEFT") && line.contains("DOWN") ->
                                notifyButton(true)
                            line.contains("BTN_LEFT") && line.contains("UP") ->
                                notifyButton(false)
                            line.contains("REL_X") || line.contains("REL_Y") -> {
                                val raw = line.trim().substringAfterLast(' ')
                                    .removePrefix("0x").toLongOrNull(16) ?: continue
                                val delta = if (raw > 0x7fffffffL) raw - 0x100000000L else raw
                                if (line.contains("REL_X")) frameDx += delta.toFloat()
                                else frameDy += delta.toFloat()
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

    private fun notifyStatus(status: String) {
        try { listener?.onReaderStatus(status) } catch (_: RemoteException) {}
    }
}