package com.mks.ogoat

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class ChatActivity : AppCompatActivity() {
    private lateinit var modelManager: ModelManager
    private lateinit var chatLayout: LinearLayout
    private lateinit var inputField: EditText
    private lateinit var sendButton: Button
    private lateinit var scrollChat: ScrollView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        modelManager = ModelManager.getInstance(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 16, 16, 16)
        }

        val header = TextView(this).apply {
            val modelName = modelManager.getCurrentModelName() ?: "Ningún modelo cargado"
            text = "Chat con: $modelName"
            textSize = 18f
            setPadding(0, 0, 0, 16)
        }
        root.addView(header)

        scrollChat = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        chatLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scrollChat.addView(chatLayout)
        root.addView(scrollChat)

        val inputLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        inputField = EditText(this).apply {
            hint = "Escribe un mensaje..."
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        inputLayout.addView(inputField)

        sendButton = Button(this).apply {
            text = "Enviar"
            setOnClickListener { sendMessage() }
        }
        inputLayout.addView(sendButton)
        root.addView(inputLayout)

        setContentView(root)
        
        if (!modelManager.isModelLoaded()) {
            addMessage("Sistema", "Error: Debes cargar un modelo desde la pantalla principal.")
            sendButton.isEnabled = false
        }
    }

    private fun sendMessage() {
        val text = inputField.text.toString().trim()
        if (text.isEmpty()) return

        addMessage("Usuario", text)
        inputField.setText("")
        sendButton.isEnabled = false

        lifecycleScope.launch {
            val response = modelManager.generateResponse(text)
            addMessage("Ogoat", response)
            sendButton.isEnabled = true
        }
    }

    private fun addMessage(sender: String, message: String) {
        val msgView = TextView(this).apply {
            text = "$sender: $message"
            setPadding(0, 8, 0, 8)
            textSize = 16f
        }
        chatLayout.addView(msgView)
        scrollChat.post { scrollChat.fullScroll(View.FOCUS_DOWN) }
    }
}
