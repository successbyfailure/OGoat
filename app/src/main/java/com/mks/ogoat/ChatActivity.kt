package com.mks.ogoat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.util.Locale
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
            text = String.format(Locale.US, "Chat con: %s", modelName)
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
            requestFocus()
        }
        inputLayout.addView(inputField)

        sendButton = Button(this).apply {
            text = "Enviar"
            setOnClickListener { sendMessage() }
        }
        inputLayout.addView(sendButton)
        root.addView(inputLayout)

        setContentView(root)
        
        inputField.post {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showSoftInput(inputField, InputMethodManager.SHOW_IMPLICIT)
        }
        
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

        val statusMsgView = addMessage("Ogoat", "Pensando...")

        lifecycleScope.launch {
            var response: String
            val timeMs = measureTimeMillis {
                response = modelManager.generateResponse(text)
            }

            val estimatedTokens = response.length / 4.0
            val seconds = timeMs / 1000.0
            val tokensPerSec = if (seconds > 0) estimatedTokens / seconds else 0.0

            val stats = String.format(Locale.US, "\n\n[Métricas: %.1fs | Est. %.1f t/s]", seconds, tokensPerSec)
            
            statusMsgView.text = String.format(Locale.US, "Ogoat: %s%s", response, stats)
            scrollChat.post { scrollChat.fullScroll(View.FOCUS_DOWN) }
            
            // Lógica de copiado automático
            val prefs = getSharedPreferences("ogoat_prefs", Context.MODE_PRIVATE)
            if (prefs.getBoolean("auto_copy_clipboard", false)) {
                copyToClipboard(response)
            }

            sendButton.isEnabled = true
        }
    }

    private fun copyToClipboard(text: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("Ogoat Response", text)
        clipboard.setPrimaryClip(clip)
        Toast.makeText(this, "Respuesta copiada", Toast.LENGTH_SHORT).show()
    }

    private fun addMessage(sender: String, message: String): TextView {
        val msgView = TextView(this).apply {
            text = String.format(Locale.US, "%s: %s", sender, message)
            setPadding(0, 8, 0, 8)
            textSize = 16f
            setTextColor(getThemeColor(android.R.attr.textColorPrimary))
            // Permitir copiar manualmente al mantener pulsado
            setTextIsSelectable(true)
        }
        chatLayout.addView(msgView)
        scrollChat.post { scrollChat.fullScroll(View.FOCUS_DOWN) }
        return msgView
    }
}
