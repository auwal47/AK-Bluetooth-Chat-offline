package com.akauwal.bluetoothchat

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private val bg = Color.rgb(17, 27, 33)
    private val green = Color.rgb(18, 140, 126)
    private val white = Color.WHITE
    private val grey = Color.LTGRAY

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(22, 25, 22, 20)
            setBackgroundColor(green)
        }

        header.addView(label("AK BLUETOOTH CHAT", 24f, white))
        header.addView(label("Connect Nearby. Chat Freely.", 14f, white))

        root.addView(header)

        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 22, 20, 25)
        }

        content.addView(label("Welcome to AK Chat!", 23f, white))
        content.addView(label(
            "Your private offline messaging space.",
            15f, grey
        ))

        val status = label(
            "● Bluetooth: Not connected",
            15f, Color.rgb(255, 193, 7)
        )
        status.setPadding(0, 25, 0, 20)
        content.addView(status)

        content.addView(sectionTitle("MESSAGING"))

        addMenu(content, "💬  Chats", "Open your conversations")
        addMenu(content, "🔵  Connect Bluetooth", "Find and connect nearby devices")
        addMenu(content, "👥  Groups", "Create or join a group (up to 10 people)")

        content.addView(sectionTitle("MORE"))

        addMenu(content, "👤  My Profile", "Your name and profile")
        addMenu(content, "ℹ️  About AK", "Developed by Ak Auwal")

        val note = label(
            "Messages will work without internet after Bluetooth connection is implemented.",
            13f, grey
        )
        note.setPadding(5, 25, 5, 20)
        content.addView(note)

        scroll.addView(content)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        )

        val footer = label("Developed by Ak Auwal", 13f, grey)
        footer.gravity = Gravity.CENTER
        footer.setPadding(10, 14, 10, 14)
        root.addView(footer)

        setContentView(root)
    }

    private fun label(
        textValue: String,
        size: Float,
        color: Int
    ): TextView {
        return TextView(this).apply {
            text = textValue
            textSize = size
            setTextColor(color)
        }
    }

    private fun sectionTitle(textValue: String): TextView {
        return label(textValue, 13f, Color.rgb(37, 211, 102)).apply {
            setPadding(5, 25, 5, 12)
        }
    }

    private fun addMenu(
        parent: LinearLayout,
        title: String,
        description: String
    ) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 16, 18, 16)
            setBackgroundColor(Color.rgb(32, 45, 52))
        }

        card.addView(label(title, 18f, white))
        val detail = label(description, 13f, grey)
        detail.setPadding(0, 6, 0, 0)
        card.addView(detail)

        card.setOnClickListener {
            val message = when {
                title.contains("Connect Bluetooth") ->
                    "Bluetooth connection will be added in the next step."
                title.contains("Chats") ->
                    "Chat screen will be added next."
                title.contains("Groups") ->
                    "Group chat will be added next."
                title.contains("Profile") ->
                    "Profile screen will be added next."
                else ->
                    "AK Bluetooth Chat - Developed by Ak Auwal."
            }

            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }

        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        params.bottomMargin = 12
        parent.addView(card, params)
    }
}
