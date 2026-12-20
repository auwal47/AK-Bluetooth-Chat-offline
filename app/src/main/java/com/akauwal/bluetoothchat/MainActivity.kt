package com.akauwal.bluetoothchat

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 28, 28, 28)
            setBackgroundColor(Color.rgb(17, 27, 33))
        }

        val logo = TextView(this).apply {
            text = "AK"
            textSize = 42f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(18, 140, 126))
            setPadding(35, 25, 35, 25)
        }

        val title = TextView(this).apply {
            text = "AK BLUETOOTH CHAT"
            textSize = 25f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(0, 25, 0, 12)
        }

        val subtitle = TextView(this).apply {
            text = "Connect Nearby. Chat Freely."
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.LTGRAY)
        }

        val status = TextView(this).apply {
            text = "Offline Bluetooth Messenger"
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(37, 211, 102))
            setPadding(0, 35, 0, 0)
        }

        val developer = TextView(this).apply {
            text = "Developed by Ak Auwal"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.LTGRAY)
            setPadding(0, 45, 0, 0)
        }

        root.addView(logo)
        root.addView(title)
        root.addView(subtitle)
        root.addView(status)
        root.addView(developer)

        setContentView(root)
    }
}
