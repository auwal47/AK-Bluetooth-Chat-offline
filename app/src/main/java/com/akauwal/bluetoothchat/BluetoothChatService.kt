package com.akauwal.bluetoothchat

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.os.Handler
import android.os.Looper
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.UUID
import kotlin.concurrent.thread

class BluetoothChatService(
    private val adapter: BluetoothAdapter,
    private val voiceFolder: File,
    private val listener: Listener
) {
    interface Listener {
        fun onStatus(message: String)
        fun onMessage(message: String)
        fun onVoiceMessage(file: File)
        fun onConnected(deviceName: String, deviceAddress: String)
        fun onDisconnected()
    }

    companion object {
        private const val SERVICE_NAME = "AK_BLUETOOTH_CHAT"
        private const val MAGIC = 0x414B4348
        private const val TYPE_TEXT = 1
        private const val TYPE_VOICE = 2
        private const val MAX_TEXT_SIZE = 64 * 1024
        private const val MAX_VOICE_SIZE = 20 * 1024 * 1024

        private val APP_UUID: UUID =
            UUID.fromString("7b2e8c10-4f31-4c65-9a20-8d7a6b5c4e30")
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var serverSocket: BluetoothServerSocket? = null

    @Volatile
    private var connectedSocket: BluetoothSocket? = null

    @Volatile
    private var output: DataOutputStream? = null

    @Volatile
    private var running = false

    private fun notifyStatus(message: String) {
        mainHandler.post { listener.onStatus(message) }
    }

    private fun notifyMessage(message: String) {
        mainHandler.post { listener.onMessage(message) }
    }

    private fun notifyVoiceMessage(file: File) {
        mainHandler.post { listener.onVoiceMessage(file) }
    }

    private fun notifyConnected(name: String, address: String) {
        mainHandler.post { listener.onConnected(name, address) }
    }

    private fun notifyDisconnected() {
        mainHandler.post { listener.onDisconnected() }
    }

    fun startServer() {
        if (running) return
        running = true

        thread(name = "AK-Bluetooth-Server") {
            try {
                serverSocket = adapter.listenUsingRfcommWithServiceRecord(
                    SERVICE_NAME,
                    APP_UUID
                )

                notifyStatus("Waiting for another phone...")

                val socket = serverSocket?.accept()
                    ?: throw IllegalStateException("Server socket unavailable")

                try { serverSocket?.close() } catch (_: Exception) {}
                serverSocket = null

                if (running) {
                    manageConnection(socket)
                } else {
                    socket.close()
                }
            } catch (e: Exception) {
                val wasRunning = running
                running = false
                try { serverSocket?.close() } catch (_: Exception) {}
                serverSocket = null

                if (wasRunning) {
                    notifyStatus("Connection error: ${e.message ?: "Unknown error"}")
                }
            }
        }
    }

    fun connect(device: BluetoothDevice) {
        if (running) return
        running = true

        thread(name = "AK-Bluetooth-Client") {
            var socket: BluetoothSocket? = null
            try {
                adapter.cancelDiscovery()
                socket = device.createRfcommSocketToServiceRecord(APP_UUID)
                socket.connect()

                if (running) {
                    manageConnection(socket)
                } else {
                    socket.close()
                }
            } catch (e: Exception) {
                try { socket?.close() } catch (_: Exception) {}
                running = false
                notifyStatus("Could not connect: ${e.message ?: "Try again"}")
            }
        }
    }

    private fun manageConnection(socket: BluetoothSocket) {
        connectedSocket = socket
        val stream = DataOutputStream(socket.outputStream)
        output = stream

        val remoteDevice = socket.remoteDevice

        val name = try {
            remoteDevice.name ?: "Bluetooth device"
        } catch (_: Exception) {
            "Bluetooth device"
        }

        val address = try {
            remoteDevice.address
        } catch (_: Exception) {
            ""
        }

        if (address.isBlank()) {
            notifyStatus("Could not identify the connected phone.")
            closeConnection()
            return
        }

        notifyConnected(name, address)

        try {
            val input = DataInputStream(socket.inputStream)

            while (running) {
                val magic = input.readInt()
                if (magic != MAGIC) {
                    throw IllegalStateException("Invalid message format")
                }

                val type = input.readUnsignedByte()
                val length = input.readInt()

                when (type) {
                    TYPE_TEXT -> {
                        if (length < 0 || length > MAX_TEXT_SIZE) {
                            throw IllegalStateException("Invalid text message size")
                        }

                        val bytes = ByteArray(length)
                        input.readFully(bytes)
                        notifyMessage(String(bytes, Charsets.UTF_8))
                    }

                    TYPE_VOICE -> {
                        if (length <= 0 || length > MAX_VOICE_SIZE) {
                            throw IllegalStateException("Voice message is too large or empty")
                        }

                        if (!voiceFolder.exists()) voiceFolder.mkdirs()

                        val file = File(
                            voiceFolder,
                            "RECEIVED_VOICE_${System.currentTimeMillis()}_${UUID.randomUUID()}.m4a"
                        )

                        try {
                            FileOutputStream(file).use { fileOutput ->
                                val buffer = ByteArray(8192)
                                var remaining = length

                                while (remaining > 0) {
                                    val count = input.read(
                                        buffer,
                                        0,
                                        minOf(buffer.size, remaining)
                                    )

                                    if (count == -1) {
                                        throw IllegalStateException("Voice transfer ended early")
                                    }

                                    fileOutput.write(buffer, 0, count)
                                    remaining -= count
                                }
                                fileOutput.flush()
                            }

                            if (file.exists() && file.length() == length.toLong()) {
                                notifyVoiceMessage(file)
                            } else {
                                file.delete()
                                throw IllegalStateException("Voice file was not saved correctly")
                            }
                        } catch (e: Exception) {
                            file.delete()
                            throw e
                        }
                    }

                    else -> throw IllegalStateException("Unknown message type")
                }
            }
        } catch (e: Exception) {
            if (running) {
                notifyStatus("Connection interrupted.")
            }
        } finally {
            closeConnection()
        }
    }

    fun sendMessage(message: String, onResult: (Boolean) -> Unit) {
        thread(name = "AK-Bluetooth-Send") {
            val success = try {
                val stream = output
                    ?: throw IllegalStateException("Not connected")

                val bytes = message.toByteArray(Charsets.UTF_8)
                if (bytes.size > MAX_TEXT_SIZE) {
                    throw IllegalArgumentException("Message is too long")
                }

                synchronized(stream) {
                    stream.writeInt(MAGIC)
                    stream.writeByte(TYPE_TEXT)
                    stream.writeInt(bytes.size)
                    stream.write(bytes)
                    stream.flush()
                }
                true
            } catch (e: Exception) {
                notifyStatus("Message failed to send.")
                false
            }

            mainHandler.post { onResult(success) }
        }
    }

    fun sendVoiceFile(file: File, onResult: (Boolean) -> Unit) {
        thread(name = "AK-Bluetooth-Voice-Send") {
            val success = try {
                if (!file.exists() || file.length() <= 0L ||
                    file.length() > MAX_VOICE_SIZE
                ) {
                    throw IllegalArgumentException("Voice file is unavailable or too large")
                }

                val stream = output
                    ?: throw IllegalStateException("Not connected")

                val length = file.length().toInt()

                synchronized(stream) {
                    stream.writeInt(MAGIC)
                    stream.writeByte(TYPE_VOICE)
                    stream.writeInt(length)

                    file.inputStream().use { input ->
                        val buffer = ByteArray(8192)
                        var remaining = length

                        while (remaining > 0) {
                            val count = input.read(
                                buffer,
                                0,
                                minOf(buffer.size, remaining)
                            )

                            if (count == -1) {
                                throw IllegalStateException("Could not read complete voice file")
                            }

                            stream.write(buffer, 0, count)
                            remaining -= count
                        }
                    }

                    stream.flush()
                }
                true
            } catch (e: Exception) {
                notifyStatus("Voice message failed to send.")
                false
            }

            mainHandler.post { onResult(success) }
        }
    }

    private fun closeConnection() {
        running = false
        try { output?.close() } catch (_: Exception) {}
        try { connectedSocket?.close() } catch (_: Exception) {}
        output = null
        connectedSocket = null
        notifyDisconnected()
    }

    fun stop() {
        running = false
        try { serverSocket?.close() } catch (_: Exception) {}
        try { connectedSocket?.close() } catch (_: Exception) {}
        serverSocket = null
        connectedSocket = null
        output = null
    }
}
