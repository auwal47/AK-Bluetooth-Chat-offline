package com.akauwal.bluetoothchat

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.os.Handler
import android.os.Looper
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.UUID
import kotlin.concurrent.thread

class BluetoothChatService(
    private val adapter: BluetoothAdapter,
    private val listener: Listener
) {
    interface Listener {
        fun onStatus(message: String)
        fun onMessage(message: String)
        fun onConnected(deviceName: String, deviceAddress: String)
        fun onDisconnected()
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    private fun notifyStatus(message: String) { mainHandler.post { listener.onStatus(message) } }
    private fun notifyMessage(message: String) { mainHandler.post { listener.onMessage(message) } }
    private fun notifyConnected(name: String, address: String) { mainHandler.post { listener.onConnected(name, address) } }
    private fun notifyDisconnected() { mainHandler.post { listener.onDisconnected() } }

    companion object {
        private const val SERVICE_NAME = "AK_BLUETOOTH_CHAT"

        private val APP_UUID: UUID =
            UUID.fromString("7b2e8c10-4f31-4c65-9a20-8d7a6b5c4e30")
    }

    @Volatile
    private var serverSocket: BluetoothServerSocket? = null

    @Volatile
    private var connectedSocket: BluetoothSocket? = null

    @Volatile
    private var output: OutputStream? = null

    @Volatile
    private var running = false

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

                serverSocket?.close()
                serverSocket = null

                if (running) {
                    manageConnection(socket)
                } else {
                    socket.close()
                }

            } catch (e: Exception) {
                val wasRunning = running
                running = false
                try {
                    serverSocket?.close()
                } catch (_: Exception) {
                }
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
                try {
                    socket?.close()
                } catch (_: Exception) {
                }

                running = false
                notifyStatus("Could not connect: ${e.message ?: "Try again"}")
            }
        }
    }

    private fun manageConnection(socket: BluetoothSocket) {
        connectedSocket = socket
        output = socket.outputStream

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
            val reader = BufferedReader(
                InputStreamReader(socket.inputStream, Charsets.UTF_8)
            )

            while (running) {
                val message = reader.readLine() ?: break
                notifyMessage(message)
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

                synchronized(stream) {
                    stream.write((message + "\n").toByteArray(Charsets.UTF_8))
                    stream.flush()
                }
                true
            } catch (e: Exception) {
                notifyStatus("Message failed to send.")
                false
            }

            mainHandler.post {
                onResult(success)
            }
        }
    }

    private fun closeConnection() {
        running = false

        try {
            output?.close()
        } catch (_: Exception) {
        }

        try {
            connectedSocket?.close()
        } catch (_: Exception) {
        }

        output = null
        connectedSocket = null

        notifyDisconnected()
    }

    fun stop() {
        running = false

        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }

        try {
            connectedSocket?.close()
        } catch (_: Exception) {
        }

        serverSocket = null
        connectedSocket = null
        output = null
    }
}
