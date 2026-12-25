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
import android.widget.EditText
import android.widget.Toast
import java.io.File
import org.json.JSONArray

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
    private var chatService: BluetoothChatService? = null
    private var chatConnected = false
    private lateinit var voiceManager: VoiceMessageManager
    private lateinit var voiceButton: Button
    private var isRecordingVoice = false
    private var recordingPeerId: String? = null
    private var pendingVoiceAction: (() -> Unit)? = null
    private val chatMessages = mutableListOf<String>()
    private var currentChatId: String? = null
    private var connectedPeerId: String? = null
    private var currentContactName = "Bluetooth device"

    private fun saveChatHistory() {
        val chatId = currentChatId ?: return
        val array = JSONArray()
        chatMessages.forEach { array.put(it) }

        getSharedPreferences("ak_chat_history_$chatId", MODE_PRIVATE)
            .edit()
            .putString("messages", array.toString())
            .apply()
    }

    private fun loadChatHistory(chatId: String) {
        currentChatId = chatId
        chatMessages.clear()

        val saved = getSharedPreferences(
            "ak_chat_history_$chatId", MODE_PRIVATE
        ).getString("messages", null) ?: return

        try {
            val array = JSONArray(saved)
            for (i in 0 until array.length()) {
                chatMessages.add(array.getString(i))
            }
        } catch (_: Exception) {
            chatMessages.clear()
        }
    }

    private fun appendMessageForPeer(peerId: String, message: String) {
        val prefs = getSharedPreferences(
            "ak_chat_history_$peerId", MODE_PRIVATE
        )

        val array = try {
            JSONArray(prefs.getString("messages", "[]"))
        } catch (_: Exception) {
            JSONArray()
        }

        array.put(message)

        prefs.edit()
            .putString("messages", array.toString())
            .apply()

        if (currentChatId == peerId) {
            chatMessages.add(message)
            if (::chatInput.isInitialized) showChatScreen()
        }
    }

    private fun saveChatContact(address: String, name: String) {
        val prefs = getSharedPreferences("ak_chat_contacts", MODE_PRIVATE)
        val contacts = try {
            JSONArray(prefs.getString("contacts", "[]"))
        } catch (_: Exception) {
            JSONArray()
        }

        var found = false
        for (i in 0 until contacts.length()) {
            val contact = contacts.optJSONObject(i) ?: continue
            if (contact.optString("address") == address) {
                contact.put("name", name)
                found = true
                break
            }
        }

        if (!found) {
            val contact = org.json.JSONObject()
            contact.put("address", address)
            contact.put("name", name)
            contacts.put(contact)
        }

        prefs.edit().putString("contacts", contacts.toString()).apply()
    }

    private lateinit var chatInput: EditText
    private var pendingBluetoothAction: (() -> Unit)? = null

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
        voiceManager = VoiceMessageManager(this)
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

    private fun prepareChatService(): BluetoothChatService? {
        val bluetooth = adapter ?: return null
        if (chatService != null) return chatService

        chatService = BluetoothChatService(
            bluetooth,
            File(filesDir, "voice_messages"),
            object : BluetoothChatService.Listener {
                override fun onStatus(message: String) {
                    showStatus(message)
                    toast(message)
                }

                override fun onMessage(message: String) {
                    val peerId = connectedPeerId ?: return
                    appendMessageForPeer(peerId, "Other: $message")
                }

                override fun onVoiceMessage(file: File) {
                    val peerId = connectedPeerId ?: return
                    appendMessageForPeer(
                        peerId,
                        "VOICE_REMOTE:${file.absolutePath}"
                    )
                    toast("Voice message received. Tap PLAY to listen.")
                }

                override fun onConnected(deviceName: String, deviceAddress: String) {
                    chatConnected = true
                    connectedPeerId = deviceAddress
                    currentContactName = deviceName
                    loadChatHistory(deviceAddress)
                    saveChatContact(deviceAddress, deviceName)
                    chatMessages.add("Connected to $deviceName")
                    saveChatHistory()
                    showChatScreen()
                    toast("Connected to $deviceName")
                }

                override fun onDisconnected() {
                    val peerId = connectedPeerId
                    chatConnected = false
                    connectedPeerId = null

                    if (peerId != null) {
                        appendMessageForPeer(peerId, "Disconnected")
                    }

                    if (::chatInput.isInitialized) showChatScreen()
                }
            }
        )
        return chatService
    }

    private fun startHosting() {
        runWithBluetoothPermissions {
            try {
                val service = prepareChatService()
                if (service == null) {
                    showStatus("Bluetooth is unavailable.")
                    return@runWithBluetoothPermissions
                }
                service.startServer()
                showStatus("Waiting for another phone...")
                toast("Your phone is waiting for a connection.")
            } catch (_: SecurityException) {
                showStatus("Bluetooth permission is missing.")
            }
        }
    }

    private fun connectToDevice(device: BluetoothDevice) {
        runWithBluetoothPermissions {
            try {
                val service = prepareChatService()
                if (service == null) {
                    showStatus("Bluetooth is unavailable.")
                    return@runWithBluetoothPermissions
                }
                service.connect(device)
                showStatus("Connecting to ${device.name ?: "phone"}...")
            } catch (_: SecurityException) {
                showStatus("Bluetooth permission is missing.")
            }
        }
    }

    private fun showChatScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 20, 16, 15)
            setBackgroundColor(bg)
        }

        root.addView(label("AK BLUETOOTH CHAT", 22f, white))
        root.addView(
            label(
                if (chatConnected) "Connected" else "Disconnected",
                14f,
                if (chatConnected) Color.GREEN else Color.YELLOW
            )
        )

        val scroll = ScrollView(this)
        val messages = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 15, 0, 15)
        }

        if (chatMessages.isEmpty()) {
            messages.addView(label("No messages yet.", 15f, grey))
        } else {
            for (message in chatMessages) {
                if (message.startsWith("VOICE_LOCAL:") ||
                    message.startsWith("VOICE_REMOTE:")) {
                    val filePath = message.substringAfter(":")
                    val file = File(filePath)
                    if (file.exists()) {
                        val play = Button(this).apply {
                            text = "▶ PLAY VOICE MESSAGE"
                            setOnClickListener {
                                try {
                                    voiceManager.play(file) {
                                        toast("Voice message finished.")
                                    }
                                } catch (e: Exception) {
                                    toast("Could not play voice message.")
                                }
                            }
                        }
                        messages.addView(play)
                    } else {
                        messages.addView(label("Voice message unavailable.", 14f, grey))
                    }
                } else {
                    messages.addView(label(message, 16f, white))
                }
                messages.addView(label(" ", 5f, grey))
            }
        }

        scroll.addView(messages)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        chatInput = EditText(this).apply {
            hint = "Type a message..."
            setTextColor(white)
            setHintTextColor(grey)
            setSingleLine(true)
        }

        inputRow.addView(chatInput, LinearLayout.LayoutParams(0, -2, 1f))

        val send = Button(this).apply {
            text = "SEND"
            setOnClickListener { sendChatMessage() }
        }
        inputRow.addView(send)

        voiceButton = Button(this).apply {
            text = if (isRecordingVoice) "STOP & SAVE" else "🎙 VOICE"
            setOnClickListener {
                if (isRecordingVoice) stopVoiceRecording() else requestVoiceRecording()
            }
        }
        inputRow.addView(voiceButton)
        root.addView(inputRow)

        val back = Button(this).apply {
            text = "BACK TO DEVICES"
            setOnClickListener { showBluetoothScreen() }
        }
        root.addView(back)

        setContentView(root)
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun requestVoiceRecording() {
        if (!chatConnected || connectedPeerId == null || currentChatId != connectedPeerId) {
            toast("Connect to this contact before recording.")
            return
        }

        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startVoiceRecording()
        } else {
            pendingVoiceAction = { startVoiceRecording() }
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 200)
        }
    }

    private fun startVoiceRecording() {
        if (!chatConnected || connectedPeerId == null || currentChatId != connectedPeerId) {
            toast("Connect to this contact before recording.")
            return
        }

        try {
            voiceManager.startRecording()
            recordingPeerId = connectedPeerId
            isRecordingVoice = true
            if (::voiceButton.isInitialized) voiceButton.text = "STOP & SAVE"
            toast("Recording voice message...")
        } catch (e: Exception) {
            isRecordingVoice = false
            toast("Could not start recording: ${e.message}")
        }
    }

    private fun stopVoiceRecording() {
        val file = voiceManager.stopRecording()
        val peerId = recordingPeerId
        recordingPeerId = null
        isRecordingVoice = false

        if (::voiceButton.isInitialized) voiceButton.text = "🎙 VOICE"

        if (file != null) {
            if (peerId != null) {
                appendMessageForPeer(
                    peerId,
                    "VOICE_LOCAL:${file.absolutePath}"
                )
            }

            if (peerId != null && chatConnected &&
                connectedPeerId == peerId && chatService != null
            ) {
                toast("Voice message saved. Sending...")
                chatService?.sendVoiceFile(file) { success ->
                    if (success) {
                        toast("Voice message sent successfully.")
                    } else {
                        toast("Sending failed. Your voice message is saved locally.")
                    }
                }
            } else {
                toast("Voice message saved locally. Connect to send it.")
            }

            if (currentChatId == peerId) showChatScreen()
        } else {
            toast("Recording was too short or failed.")
        }
    }

    private fun sendChatMessage() {
        val message = chatInput.text.toString().trim()
        if (message.isEmpty()) return

        val peerId = connectedPeerId

        if (!chatConnected || peerId == null) {
            toast("Connect to another phone first.")
            return
        }

        if (currentChatId != peerId) {
            toast("Open the conversation with the connected phone first.")
            return
        }

        chatInput.text.clear()

        chatService?.sendMessage(message) { success ->
            if (success && connectedPeerId == peerId && currentChatId == peerId) {
                chatMessages.add("You: $message")
                saveChatHistory()
                showChatScreen()
            } else if (!success) {
                toast("Message was not sent. Please try again.")
            }
        }
    }

    private fun showChatsScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 25, 20, 20)
            setBackgroundColor(bg)
        }

        root.addView(label("MY CHATS", 24f, white))

        val prefs = getSharedPreferences("ak_chat_contacts", MODE_PRIVATE)
        val contacts = try {
            JSONArray(prefs.getString("contacts", "[]"))
        } catch (_: Exception) {
            JSONArray()
        }

        if (contacts.length() == 0) {
            root.addView(label("No conversations yet. Connect to another phone to start chatting.", 16f, grey))
        } else {
            for (i in 0 until contacts.length()) {
                val contact = contacts.optJSONObject(i) ?: continue
                val address = contact.optString("address")
                val name = contact.optString("name", "Bluetooth device")

                val item = Button(this).apply {
                    text = "$name\n$address"
                    setTextColor(white)
                    setBackgroundColor(green)
                    setOnClickListener {
                        currentContactName = name
                        chatConnected = connectedPeerId == address
                        loadChatHistory(address)
                        showChatScreen()
                    }
                }

                root.addView(item)
            }
        }

        val back = Button(this).apply {
            text = "BACK"
            setOnClickListener { showHome() }
        }
        root.addView(back)
        setContentView(root)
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
            showChatsScreen()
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

        val host = Button(this).apply {
            text = "START WAITING"
            setOnClickListener { startHosting() }
        }
        root.addView(host)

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
        runWithBluetoothPermissions { startScan() }
    }

    private fun runWithBluetoothPermissions(action: () -> Unit) {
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
            pendingBluetoothAction = action
            requestPermissions(missing.toTypedArray(), 100)
        } else {
            action()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)

        if (requestCode == 200) {
            val action = pendingVoiceAction
            pendingVoiceAction = null
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                action?.invoke()
            } else {
                toast("Microphone permission denied.")
            }
            return
        }

        if (requestCode == 100) {
            if (grantResults.isNotEmpty() &&
                grantResults.all { it == PackageManager.PERMISSION_GRANTED }
            ) {
                val action = pendingBluetoothAction
                pendingBluetoothAction = null
                action?.invoke()
            } else {
                pendingBluetoothAction = null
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
            item.setOnClickListener { connectToDevice(device) }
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

        voiceManager.release()
        chatService?.stop()
        super.onDestroy()
    }
}
