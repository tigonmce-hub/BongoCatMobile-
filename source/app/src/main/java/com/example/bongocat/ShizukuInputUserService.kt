package com.example.bongocat

import android.os.RemoteException
import android.view.KeyEvent
import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * Read-only diagnostic of kernel input devices from the Shizuku process.
 * It never injects, grabs, or consumes input events.
 * GG Mouse Pro compatibility: monitor relative and mapped absolute pointer devices.
 */
class ShizukuInputUserService : IInputMonitor.Stub() {
    @Volatile private var running = false
    @Volatile private var readerThread: Thread? = null
    @Volatile private var process: Process? = null
    @Volatile private var listener: IInputMonitorCallback? = null

    override fun start(callback: IInputMonitorCallback) {
        listener = callback
        if (readerThread?.isAlive == true) {
            notifyStatus("Diagnóstico já está ativo.")
            return
        }
        running = true
        readerThread = Thread({ readLoop() }, "Bombi-Shizuku-Diagnostic").apply {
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

    private fun readCapabilities(): String {
        var child: Process? = null
        return try {
            child = Runtime.getRuntime().exec(arrayOf("sh", "-c", "getevent -lp 2>&1"))
            val output = StringBuilder()
            BufferedReader(InputStreamReader(child.inputStream)).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    if (output.length < 12000) output.append(line).append('\n')
                }
            }
            child.waitFor()
            val raw = output.toString().trim()
            if (raw.isBlank()) {
                "getevent -lp não retornou dispositivos (código ${child.exitValue()})."
            } else {
                val devices = raw.split(Regex("(?=/dev/input/event\\d+:?)"))
                    .map { it.trim() }.filter { it.isNotBlank() }
                val summary = devices.map { block ->
                    val path = Regex("/dev/input/event\\d+").find(block)?.value ?: "dispositivo"
                    val name = Regex("name:\\s*\"([^\"]+)\"").find(block)?.groupValues?.getOrNull(1)
                        ?: block.lineSequence().firstOrNull()?.take(100) ?: "sem nome"
                    val axes = listOf("REL_X", "REL_Y", "ABS_X", "ABS_Y", "ABS_MT_POSITION_X", "ABS_MT_POSITION_Y", "BTN_LEFT", "BTN_MOUSE", "BTN_TOUCH", "BTN_TOOL_FINGER")
                        .filter { block.contains(it) }
                    "$path — $name" + if (axes.isEmpty()) " [sem eixos de mouse óbvios]" else " [${axes.joinToString(", ")}]"
                }
                if (summary.isEmpty()) raw.take(1800) else summary.joinToString("\n").take(2200)
            }
        } catch (e: Exception) {
            "Falha ao listar dispositivos: ${e.javaClass.simpleName}: ${e.message}"
        } finally {
            try { child?.destroy() } catch (_: Exception) {}
        }
    }

    private fun readMouseDevicePaths(): List<String> {
        var child: Process? = null
        return try {
            child = Runtime.getRuntime().exec(arrayOf("sh", "-c", "getevent -lp 2>&1"))
            val raw = child.inputStream.bufferedReader().use { it.readText() }
            child.waitFor()
            raw.split(Regex("(?=add device\\s+\\d+:)"))
                .mapNotNull { block ->
                    val path = Regex("/dev/input/event\\d+").find(block)?.value ?: return@mapNotNull null
                    val name = Regex("name:\\s*\"([^\"]+)\"").find(block)
                        ?.groupValues?.getOrNull(1).orEmpty()
                    val hasRelativeAxes = block.contains("REL_X") && block.contains("REL_Y")
                    val hasRelativeButton = block.contains("BTN_LEFT") || block.contains("BTN_MOUSE")
                    // Alguns touchpads/mouses expõem os eixos REL sem declarar BTN_LEFT no bloco.
                    // O movimento deve ser capturado mesmo quando o botão não aparece nas capabilities.
                    // Alguns mapeadores publicam o cursor como tela virtual via uinput:
                    // nesses casos o fluxo é ABS_MT + BTN_TOUCH, não REL_X/REL_Y.
                    // Não incluímos a tela física comum para evitar que toques do usuário
                    // movimentem o mascote enquanto o modo GG estiver ativo.
                    val lowerName = name.lowercase()
                    // Do not confuse the tablet's built-in digitizer with the mapper.
                    // GG versions may publish an absolute pointer under a generic device
                    // name, so accept ABS/ABS_MT devices unless their name clearly identifies
                    // the physical touchscreen. Unknown names are kept only when they look
                    // like a virtual/mapped device; this avoids tracking ordinary finger taps.
                    val physicalTouchscreen = listOf(
                        "touchscreen", "touch screen", "goodix", "focaltech",
                        "synaptics", "fts_ts", "sec_touch", "ilitek", "novatek"
                    ).any { lowerName.contains(it) }
                    val hasAbsoluteAxes = (
                        (block.contains("ABS_X") && block.contains("ABS_Y")) ||
                        (block.contains("ABS_MT_POSITION_X") && block.contains("ABS_MT_POSITION_Y"))
                    )
                    val hasPointerButton = listOf("BTN_TOUCH", "BTN_TOOL_FINGER", "BTN_LEFT", "BTN_MOUSE")
                        .any { block.contains(it) }
                    val mappedPointer = hasAbsoluteAxes && hasPointerButton && !physicalTouchscreen
                    // GG Mouse Pro pode criar um dispositivo uinput separado para o teclado.
                    // Exigimos teclas alfanuméricas ou de navegação para identificá-lo.
                    val hasKeyboardKeys = Regex(
                        "\\bKEY_(?:[A-Z]|[0-9]|ENTER|SPACE|TAB|ESC|BACKSPACE|LEFTSHIFT|RIGHTSHIFT|LEFTCTRL|RIGHTCTRL|LEFTALT|RIGHTALT|CAPSLOCK|BACK|UP|DOWN|LEFT|RIGHT)\\b"
                    ).containsMatchIn(block)
                    if (hasRelativeAxes || mappedPointer || hasKeyboardKeys) path else null
                }.distinct()
        } catch (e: Exception) {
            notifyStatus("Não foi possível identificar o mouse/mapeador: ${e.javaClass.simpleName}: ${e.message}")
            emptyList()
        } finally {
            try { child?.destroy() } catch (_: Exception) {}
        }
    }

    private fun readLoop() {
        val devices = readCapabilities()
        notifyStatus("DISPOSITIVOS DE ENTRADA:\n$devices\n\nProcurando mouse físico…")
        while (running && !Thread.currentThread().isInterrupted) {
            var child: Process? = null
            var hotplugWatcher: Thread? = null
            // Keep the pressed-key map outside try so finally can always release it.
            val pressedKeysByDevice = mutableMapOf<String, MutableSet<Int>>()
            val pressedButtonsByDevice = mutableMapOf<String, MutableSet<String>>()
            try {
                val mouseDevices = readMouseDevicePaths()
                if (mouseDevices.isEmpty()) {
                    notifyStatus("Nenhum mouse relativo identificado. Toques da tela serão ignorados.\n\nDISPOSITIVOS:\n$devices")
                    Thread.sleep(1200)
                    continue
                }
                val quotedPaths = mouseDevices.joinToString(" ") { "'${it.replace("'", "'\\''")}'" }
                // Redireciona stderr para stdout: erros de permissão também precisam aparecer
                // no diagnóstico, em vez de encerrarem a leitura silenciosamente.
                val command = arrayOf("sh", "-c", "getevent -lt $quotedPaths 2>&1")
                val monitoredProcess = Runtime.getRuntime().exec(command)
                child = monitoredProcess
                process = monitoredProcess
                val watchedDevices = mouseDevices.toSet()
                // GG Mouse Pro may create its uinput nodes after Bombi is already open.
                // Restart getevent when the selected device set changes so hot-plugged
                // virtual keyboards/mice are included without restarting the overlay.
                hotplugWatcher = Thread({
                    while (running && monitoredProcess.isAlive && !Thread.currentThread().isInterrupted) {
                        try { Thread.sleep(1800L) } catch (_: InterruptedException) {
                            Thread.currentThread().interrupt()
                            break
                        }
                        val currentDevices = readMouseDevicePaths().toSet()
                        if (currentDevices != watchedDevices) {
                            notifyStatus("Dispositivo de entrada alterado; atualizando captura…")
                            try { monitoredProcess.destroy() } catch (_: Exception) {}
                            break
                        }
                    }
                }, "Bombi-Input-Hotplug").apply {
                    isDaemon = true
                    start()
                }
                var pointerX = 0f
                var pointerY = 0f
                // Keep each device's frame and ABS baseline separate because getevent interleaves devices.
                val frameDeltas = mutableMapOf<String, Pair<Float, Float>>()
                val lastAbsXByDevice = mutableMapOf<String, Long>()
                val lastAbsYByDevice = mutableMapOf<String, Long>()
                var relXCount = 0
                var relYCount = 0
                var absXCount = 0
                var absYCount = 0
                var keyCount = 0
                var otherCount = 0
                var lastDevice = "ainda nenhum"
                var lastStatusAt = System.nanoTime()
                BufferedReader(InputStreamReader(child.inputStream)).use { reader ->
                    while (running && !Thread.currentThread().isInterrupted) {
                        val line = reader.readLine() ?: break
                        val eventDevice = Regex("/dev/input/event\\d+").find(line)?.value ?: lastDevice
                        Regex("/dev/input/event\\d+").find(line)?.value?.let { lastDevice = it }
                        when {
                            line.contains("Permission denied", ignoreCase = true) ||
                                line.contains("could not open", ignoreCase = true) ||
                                line.contains("scan dir failed", ignoreCase = true) -> {
                                notifyStatus("ERRO DE ACESSO AO INPUT: ${line.take(240)}\n\nDISPOSITIVOS:\n$devices")
                            }
                            (line.contains("BTN_LEFT") || line.contains("BTN_RIGHT") ||
                                line.contains("BTN_TOUCH") || line.contains("BTN_TOOL_FINGER")) && line.contains("DOWN") -> {
                                otherCount++
                                val button = when {
                                    line.contains("BTN_LEFT") -> "BTN_LEFT"
                                    line.contains("BTN_RIGHT") -> "BTN_RIGHT"
                                    line.contains("BTN_TOOL_FINGER") -> "BTN_TOOL_FINGER"
                                    else -> "BTN_TOUCH"
                                }
                                val wasPressed = pressedButtonsByDevice.values.any { it.isNotEmpty() }
                                val deviceButtons = pressedButtonsByDevice.getOrPut(eventDevice) { mutableSetOf() }
                                if (deviceButtons.add(button) && !wasPressed) notifyButton(true)
                            }
                            (line.contains("BTN_LEFT") || line.contains("BTN_RIGHT") ||
                                line.contains("BTN_TOUCH") || line.contains("BTN_TOOL_FINGER")) && line.contains("UP") -> {
                                otherCount++
                                val button = when {
                                    line.contains("BTN_LEFT") -> "BTN_LEFT"
                                    line.contains("BTN_RIGHT") -> "BTN_RIGHT"
                                    line.contains("BTN_TOOL_FINGER") -> "BTN_TOOL_FINGER"
                                    else -> "BTN_TOUCH"
                                }
                                val deviceButtons = pressedButtonsByDevice[eventDevice]
                                if (deviceButtons?.remove(button) == true &&
                                    pressedButtonsByDevice.values.none { it.isNotEmpty() }) notifyButton(false)
                                if (deviceButtons?.isEmpty() == true) pressedButtonsByDevice.remove(eventDevice)
                            }
                            line.contains("ABS_MT_TRACKING_ID") && line.trim().endsWith("ffffffff", ignoreCase = true) -> {
                                otherCount++
                                val deviceButtons = pressedButtonsByDevice[eventDevice]
                                if (deviceButtons?.remove("ABS_MT_TRACKING_ID") == true &&
                                    pressedButtonsByDevice.values.none { it.isNotEmpty() }) notifyButton(false)
                                if (deviceButtons?.isEmpty() == true) pressedButtonsByDevice.remove(eventDevice)
                            }
                            line.contains("ABS_MT_TRACKING_ID") && !line.trim().endsWith("ffffffff", ignoreCase = true) -> {
                                otherCount++
                                val wasPressed = pressedButtonsByDevice.values.any { it.isNotEmpty() }
                                val deviceButtons = pressedButtonsByDevice.getOrPut(eventDevice) { mutableSetOf() }
                                if (deviceButtons.add("ABS_MT_TRACKING_ID") && !wasPressed) notifyButton(true)
                            }
                            line.contains("EV_KEY") -> {
                                keyCount++
                                val keyName = line.substringAfter("EV_KEY").trim().substringBefore(" ").trim()
                                val state = line.trim().substringAfterLast(" ")
                                val keyCode = androidKeyCode(keyName)
                                if (keyCode != KeyEvent.KEYCODE_UNKNOWN) {
                                    val deviceKeys = pressedKeysByDevice.getOrPut(eventDevice) { mutableSetOf() }
                                    when (state) {
                                        "DOWN" -> {
                                            val wasAlreadyDown = pressedKeysByDevice.values.any { keyCode in it }
                                            if (deviceKeys.add(keyCode) && !wasAlreadyDown) notifyKey(keyCode, true)
                                        }
                                        "UP" -> {
                                            if (deviceKeys.remove(keyCode) && pressedKeysByDevice.values.none { keyCode in it }) {
                                                notifyKey(keyCode, false)
                                            }
                                            if (deviceKeys.isEmpty()) pressedKeysByDevice.remove(eventDevice)
                                        }
                                    }
                                }
                            }
                            line.contains("EV_REL") && line.contains("REL_X") -> {
                                relXCount++
                                val raw = line.trim().substringAfterLast(' ').removePrefix("0x").toLongOrNull(16) ?: continue
                                val delta = if (raw > 0x7fffffffL) raw - 0x100000000L else raw
                                val frame = frameDeltas[eventDevice] ?: (0f to 0f)
                                frameDeltas[eventDevice] = (frame.first + delta.toFloat()) to frame.second
                            }
                            line.contains("EV_REL") && line.contains("REL_Y") -> {
                                relYCount++
                                val raw = line.trim().substringAfterLast(' ').removePrefix("0x").toLongOrNull(16) ?: continue
                                val delta = if (raw > 0x7fffffffL) raw - 0x100000000L else raw
                                val frame = frameDeltas[eventDevice] ?: (0f to 0f)
                                frameDeltas[eventDevice] = frame.first to (frame.second + delta.toFloat())
                            }
                            line.contains("EV_ABS") && (line.contains("ABS_X") || line.contains("ABS_MT_POSITION_X")) -> {
                                absXCount++
                                val raw = line.trim().substringAfterLast(' ').removePrefix("0x").toLongOrNull(16) ?: continue
                                val value = if (raw > 0x7fffffffL) raw - 0x100000000L else raw
                                lastAbsXByDevice.put(eventDevice, value)?.let { previous ->
                                    val frame = frameDeltas[eventDevice] ?: (0f to 0f)
                                    frameDeltas[eventDevice] = (frame.first + (value - previous).toFloat() / 16f) to frame.second
                                }
                            }
                            line.contains("EV_ABS") && (line.contains("ABS_Y") || line.contains("ABS_MT_POSITION_Y")) -> {
                                absYCount++
                                val raw = line.trim().substringAfterLast(' ').removePrefix("0x").toLongOrNull(16) ?: continue
                                val value = if (raw > 0x7fffffffL) raw - 0x100000000L else raw
                                lastAbsYByDevice.put(eventDevice, value)?.let { previous ->
                                    val frame = frameDeltas[eventDevice] ?: (0f to 0f)
                                    frameDeltas[eventDevice] = frame.first to (frame.second + (value - previous).toFloat() / 16f)
                                }
                            }
                            line.contains("SYN_REPORT") -> {
                                val frame = frameDeltas.remove(eventDevice) ?: (0f to 0f)
                                if (frame.first != 0f || frame.second != 0f) {
                                    pointerX += frame.first
                                    pointerY += frame.second
                                    notifyMove(pointerX, pointerY)
                                }
                            }
                            else -> if (line.contains("EV_")) otherCount++
                        }
                        val now = System.nanoTime()
                        if (now - lastStatusAt >= 2_000_000_000L) {
                            notifyStatus(
                                "MONITORAMENTO ATIVO\n" +
                                "Dispositivo com evento mais recente: $lastDevice\n" +
                                "Movimento relativo: X=$relXCount, Y=$relYCount\n" +
                                "Movimento absoluto: X=$absXCount, Y=$absYCount\n" +
                                "Teclas: $keyCount • Outros eventos: $otherCount\n\n" +
                                "DISPOSITIVOS:\n$devices"
                            )
                            lastStatusAt = now
                        }
                    }
                }
                if (running) notifyStatus("O fluxo getevent terminou. Tentando reconectar…\n\nDISPOSITIVOS:\n$devices")
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (e: Exception) {
                Log.w("BombiInputUser", "Falha no diagnóstico getevent", e)
                notifyStatus("FALHA NO MONITOR: ${e.javaClass.simpleName}: ${e.message}\n\nDISPOSITIVOS:\n$devices")
            } finally {
                try { hotplugWatcher?.interrupt() } catch (_: Exception) {}
                // Also release on exceptions, permission loss, or process termination.
                pressedKeysByDevice.values.flatMap { it.toList() }.distinct().forEach { notifyKey(it, false) }
                pressedKeysByDevice.clear()
                if (pressedButtonsByDevice.values.any { it.isNotEmpty() }) notifyButton(false)
                pressedButtonsByDevice.clear()
                try { child?.destroy() } catch (_: Exception) {}
                if (process === child) process = null
            }
            if (running && !Thread.currentThread().isInterrupted) {
                try { Thread.sleep(1200) } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
        }
        notifyStatus("Diagnóstico do mouse parado.")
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
