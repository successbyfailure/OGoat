package com.mks.ogoat

import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlin.system.measureTimeMillis

class ChatActivity : AppCompatActivity() {
    private lateinit var modelManager: ModelManager
    private lateinit var chatLayout: LinearLayout
    private lateinit var inputField: EditText
    private lateinit var sendButton: Button
    private lateinit var scrollChat: ScrollView

    private fun getThemeColor(attr: Int): Int {
        val typedValue = TypedValue()
        if (theme.resolveAttribute(attr, typedValue, true)) {
            return if (typedValue.resourceId != 0) {
                ContextCompat.getColor(this, typedValue.resourceId)
            } else {
                typedValue.data
            }
        }
        return android.graphics.Color.GRAY
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        modelManager = ModelManager.getInstance(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getThemeColor(android.R.attr.windowBackground))
        }

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val density = resources.displayMetrics.density
            val margin = (16 * density).toInt()
            val bottomInset = if (ime.bottom > 0) ime.bottom else systemBars.bottom

            v.setPadding(
                systemBars.left + margin,
                systemBars.top + margin,
                systemBars.right + margin,
                bottomInset + margin
            )
            insets
        }

        val header = TextView(this).apply {
            val modelName = modelManager.getCurrentModelName() ?: "Ningún modelo cargado"
            text = "Chat con: $modelName"
            textSize = 18f
            setPadding(0, 0, 0, 16)
            setTextColor(getThemeColor(android.R.attr.textColorPrimary))
        }
        root.addView(header)

        scrollChat = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            isFillViewport = true
        }
        chatLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, 16)
        }
        scrollChat.addView(chatLayout)
        root.addView(scrollChat)

        val inputLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 8, 0, 0)
        }

        inputField = EditText(this).apply {
            hint = "Escribe un mensaje..."
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setTextColor(getThemeColor(android.R.attr.textColorPrimary))
            setHintTextColor(getThemeColor(android.R.attr.textColorHint))
            backgroundTintList = android.content.res.ColorStateList.valueOf(getThemeColor(android.R.attr.textColorSecondary))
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

        // Crear un mensaje de estado temporal
        val statusMsgView = addMessage("Ogoat", "Pensando...")

        lifecycleScope.launch {
            var response: String
            val timeMs = measureTimeMillis {
                response = modelManager.generateResponse(text)
            }

            // Estimación de tokens (aprox 1 token cada 4 caracteres)
            val estimatedTokens = response.length / 4.0
            val seconds = timeMs / 1000.0
            val tokensPerSec = if (seconds > 0) estimatedTokens / seconds else 0.0

            val stats = "\n\n[Métricas: ${String.format("%.1f", seconds)}s | Est. ${String.format("%.1f", tokensPerSec)} t/s]"
            
            statusMsgView.text = "Ogoat: $response$stats"
            scrollChat.post { scrollChat.fullScroll(View.FOCUS_DOWN) }
            
            sendButton.isEnabled = true
        }
    }

    private fun addMessage(sender: String, message: String): TextView {
        val msgView = TextView(this).apply {
            text = "$sender: $message"
            setPadding(0, 8, 0, 8)
            textSize = 16f
            setTextColor(getThemeColor(android.R.attr.textColorPrimary))
        }
        chatLayout.addView(msgView)
        scrollChat.post { scrollChat.fullScroll(View.FOCUS_DOWN) }
        return msgView
    }
}
