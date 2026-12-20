package com.akauwal.bluetoothchat

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Button
import android.widget.Toast

class MainActivity : Activity() {

    private val bg = Color.rgb(17, 27, 33)
    private val green = Color.rgb(18, 140, 126)
    private val white = Color.WHITE
    private val grey = Color.LTGRAY

    private lateinit var content: LinearLayout
    private lateinit var status: TextView
    private var adapter: BluetoothAdapter? = null
    private val devices = linkedMapOf<String, BluetoothDevice>()
    private var receiverRegistered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_FOUND -> {
                    val device = if (Build.VERSION.SDK_INT >= 33) {
                        intent.getParcelableExtra(
                            BluetoothDevice.EXTRA_DEVICE,
                            BluetoothDevice::class.java
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra<BluetoothDevice>(
                            BluetoothDevice.EXTRA_DEVICE
                        )
                    }

                    device?.let {
                        try {
                            devices[it.address] = it
                            showDevices()
                        } catch (_: SecurityException) {
                            showStatus("Bluetooth permission missing.")
                        }
                    }
                }

                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    showStatus("Search finished: ${devices.size} device(s).")
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val manager = getSystemService(
            Context.BLUETOOTH_SERVICE
        ) as BluetoothManager
        adapter = manager.adapter
        showHome()
    }

    private fun label(
        value: String,
        size: Float,
        color: Int
    ) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
    }

    private fun showHome() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 25, 20, 20)
            setBackgroundColor(bg)
        }

        root.addView(label("AK BLUETOOTH CHAT", 24f, white))
        root.addView(label("Connect Nearby. Chat Freely.", 15f, grey))

        val scroll = ScrollView(this)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 25, 0, 10)
        }

        content.addView(label("Welcome to AK Chat!", 23f, white))
        content.addView(label("Offline Bluetooth Messenger", 15f, grey))

        addMenu("Chats", "Your conversations") {
            toast("Chat will be added after connection.")
        }

        addMenu("Connect Bluetooth", "Find nearby devices") {
            showBluetoothScreen()
        }

        addMenu("Groups", "Create or join a group") {
            toast("Group chat will be added next.")
        }

        addMenu("My Profile", "Your profile") {
            toast("Profile will be added next.")
        }

        addMenu("About AK", "Developed by Ak Auwal") {
            toast("AK Bluetooth Chat")
        }

        scroll.addView(content)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(-1, 0, 1f)
        )
        root.addView(label("Developed by Ak Auwal", 13f, grey))
        setContentView(root)
    }

    private fun addMenu(
        title: String,
        description: String,
        action: () -> Unit
    ) {
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 18, 18, 18)
            setBackgroundColor(Color.rgb(32, 45, 52))
            addView(label(title, 18f, white))
            addView(label(description, 13f, grey))
            setOnClickListener { action() }
        }

        val params = LinearLayout.LayoutParams(-1, -2)
        params.bottomMargin = 12
        content.addView(item, params)
    }

    private fun showBluetoothScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 20, 18, 15)
            setBackgroundColor(bg)
        }

        root.addView(label("Bluetooth Devices", 24f, white))
        root.addView(label("Find nearby phones", 14f, grey))

        val scan = Button(this).apply {
            text = "SCAN FOR DEVICES"
            setOnClickListener { checkPermissionsAndScan() }
        }
        root.addView(scan)

        val back = Button(this).apply {
            text = "BACK TO HOME"
            setOnClickListener { showHome() }
        }
        root.addView(back)

        status = label("Ready to search.", 15f, Color.YELLOW)
        status.setPadding(0, 15, 0, 15)
        root.addView(status)

        val scroll = ScrollView(this)
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(content)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(-1, 0, 1f)
        )

        setContentView(root)
        showDevices()
    }

    private fun checkPermissionsAndScan() {
        val required = if (Build.VERSION.SDK_INT >= 31) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

        val missing = required.filter {
            checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }

        if (missing.isNotEmpty()) {
            requestPermissions(missing.toTypedArray(), 100)
        } else {
            startScan()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(
            requestCode, permissions, grantResults
        )

        if (requestCode == 100) {
            if (grantResults.isNotEmpty() &&
                grantResults.all {
                    it == PackageManager.PERMISSION_GRANTED
                }
            ) {
                startScan()
            } else {
                showStatus("Bluetooth permission denied.")
            }
        }
    }

    private fun startScan() {
        val bluetooth = adapter

        if (bluetooth == null) {
            showStatus("Bluetooth is not supported.")
            return
        }

        try {
            if (!bluetooth.isEnabled) {
                showStatus("Please turn on Bluetooth.")
                return
            }

            if (!receiverRegistered) {
                val filter = IntentFilter().apply {
                    addAction(BluetoothDevice.ACTION_FOUND)
                    addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
                }

                if (Build.VERSION.SDK_INT >= 33) {
                    registerReceiver(
                        receiver,
                        filter,
                        Context.RECEIVER_NOT_EXPORTED
                    )
                } else {
                    @Suppress("DEPRECATION")
                    registerReceiver(receiver, filter)
                }

                receiverRegistered = true
            }

            devices.clear()

            for (device in bluetooth.bondedDevices) {
                devices[device.address] = device
            }

            showDevices()
            showStatus("Searching for nearby devices...")

            if (bluetooth.isDiscovering) {
                bluetooth.cancelDiscovery()
            }

            if (!bluetooth.startDiscovery()) {
                showStatus("Could not start search. Try again.")
            }

        } catch (_: SecurityException) {
            showStatus("Bluetooth permission is missing.")
        }
    }

    private fun showDevices() {
        content.removeAllViews()

        content.addView(
            label("AVAILABLE DEVICES", 14f, 0xFF25D366.toInt())
        )

        if (devices.isEmpty()) {
            content.addView(
                label("No devices found yet.", 14f, grey)
            )
            return
        }

        for (device in devices.values) {
            val name = try {
                device.name ?: "Unknown device"
            } catch (_: SecurityException) {
                "Bluetooth device"
            }

            val item = TextView(this).apply {
                text = "$name\n${device.address}"
                textSize = 16f
                setTextColor(white)
                setPadding(16, 18, 16, 18)
                setBackgroundColor(Color.rgb(32, 45, 52))
            }

            val params = LinearLayout.LayoutParams(-1, -2)
            params.bottomMargin = 10
            content.addView(item, params)
        }
    }

    private fun showStatus(message: String) {
        if (::status.isInitialized) {
            status.text = message
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    override fun onDestroy() {
        try {
            adapter?.cancelDiscovery()

            if (receiverRegistered) {
                unregisterReceiver(receiver)
                receiverRegistered = false
            }
        } catch (_: Exception) {
        }

        super.onDestroy()
    }
}
