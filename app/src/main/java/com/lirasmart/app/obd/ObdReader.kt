package com.lirasmart.app.obd

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class VehicleReadings(
    val speedKmh: Int? = null,
    val rpm: Int? = null,
    val coolantTemperatureC: Int? = null,
    val controlModuleVoltage: Double? = null,
    val ambientTemperatureC: Int? = null,
    val engineOilTemperatureC: Int? = null
)

class ObdReader(
    private val onStatus: (String) -> Unit,
    private val onReadings: (VehicleReadings) -> Unit
) : AutoCloseable {
    private val executor = Executors.newSingleThreadExecutor()
    private val stopped = AtomicBoolean(false)
    @Volatile
    private var socket: BluetoothSocket? = null

    fun connect(device: BluetoothDevice) {
        executor.execute {
            var terminalStatus = "Adaptador OBD-II desconectado"
            try {
                onStatus("Conectando ao adaptador OBD-II")
                val connection = device.createRfcommSocketToServiceRecord(SPP_UUID)
                socket = connection
                connection.connect()
                val input = connection.inputStream
                val output = connection.outputStream

                sendCommand(input, output, "ATZ")
                sendCommand(input, output, "ATE0")
                sendCommand(input, output, "ATL0")
                sendCommand(input, output, "ATS0")
                sendCommand(input, output, "ATH0")
                sendCommand(input, output, "ATSP0")
                sendCommand(input, output, "0100")
                onStatus("OBD-II conectado · lendo PIDs padrão")

                while (!stopped.get() && connection.isConnected) {
                    val speed = readPid(input, output, 0x0D)?.getOrNull(0)
                    val rpmBytes = readPid(input, output, 0x0C)
                    val rpm = if (rpmBytes != null && rpmBytes.size >= 2) {
                        ((rpmBytes[0] shl 8) or rpmBytes[1]) / 4
                    } else {
                        null
                    }
                    val coolant = readPid(input, output, 0x05)?.getOrNull(0)?.minus(40)
                    val voltageBytes = readPid(input, output, 0x42)
                    val voltage = if (voltageBytes != null && voltageBytes.size >= 2) {
                        ((voltageBytes[0] shl 8) or voltageBytes[1]) / 1000.0
                    } else {
                        null
                    }
                    val ambient = readPid(input, output, 0x46)?.getOrNull(0)?.minus(40)
                    val oilTemperature = readPid(input, output, 0x5C)?.getOrNull(0)?.minus(40)
                    onReadings(
                        VehicleReadings(
                            speedKmh = speed,
                            rpm = rpm,
                            coolantTemperatureC = coolant,
                            controlModuleVoltage = voltage,
                            ambientTemperatureC = ambient,
                            engineOilTemperatureC = oilTemperature
                        )
                    )
                    Thread.sleep(POLL_INTERVAL_MS)
                }
            } catch (exception: SecurityException) {
                terminalStatus = "Permissão Bluetooth necessária"
            } catch (exception: IOException) {
                terminalStatus = "Falha na conexão OBD-II: ${exception.localizedMessage ?: "sem resposta"}"
            } catch (exception: InterruptedException) {
                Thread.currentThread().interrupt()
            } finally {
                try {
                    socket?.close()
                } catch (_: IOException) {
                    // Closing a failed or already-closed Bluetooth socket is harmless.
                }
                socket = null
                if (!stopped.get()) onStatus(terminalStatus)
            }
        }
    }

    private fun readPid(input: InputStream, output: OutputStream, pid: Int): List<Int>? {
        val response = sendCommand(input, output, "01%02X".format(java.util.Locale.US, pid))
        return parsePidResponse(response, pid)
    }

    private fun sendCommand(input: InputStream, output: OutputStream, command: String): String {
        output.write("$command\r".toByteArray(StandardCharsets.US_ASCII))
        output.flush()
        val response = StringBuilder()
        val deadline = System.currentTimeMillis() + COMMAND_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline && !stopped.get()) {
            if (input.available() > 0) {
                val character = input.read()
                if (character < 0) throw IOException("Adaptador encerrou a conexão")
                if (character.toChar() == '>') return response.toString()
                response.append(character.toChar())
            } else {
                Thread.sleep(20)
            }
        }
        if (stopped.get()) throw InterruptedException()
        throw IOException("Tempo esgotado aguardando resposta ao comando $command")
    }

    override fun close() {
        stopped.set(true)
        try {
            socket?.close()
        } catch (_: IOException) {
            // The socket may already have been closed by the reader thread.
        }
        executor.shutdownNow()
    }

    private companion object {
        val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        const val COMMAND_TIMEOUT_MS = 4_000L
        const val POLL_INTERVAL_MS = 1_000L
    }
}

internal fun parsePidResponse(response: String, pid: Int): List<Int>? {
    val bytes = Regex("(?i)[0-9a-f]{2}").findAll(response).map { it.value.toInt(16) }.toList()
    val start = bytes.indices.firstOrNull {
        bytes[it] == 0x41 && bytes.getOrNull(it + 1) == pid
    } ?: return null
    val byteCount = if (pid == 0x0C || pid == 0x42) 2 else 1
    return bytes.drop(start + 2).take(byteCount).takeIf { it.size == byteCount }
}
