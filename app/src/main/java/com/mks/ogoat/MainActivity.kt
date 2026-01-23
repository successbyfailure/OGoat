package com.mks.ogoat

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.tabs.TabLayout
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private val downloader = HFDownloader()
    private lateinit var modelManager: ModelManager
    private lateinit var statusText: TextView
    private lateinit var tabContainer: FrameLayout
    
    private var filterBin = true
    private var filterTask = true
    private var filterTflite = false
    private var allModels: List<HFModel> = emptyList()

    private val PREFS_NAME = "ogoat_prefs"
    private val KEY_TOKEN = "hf_token"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        modelManager = ModelManager.getInstance(this)
        
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        downloader.hfToken = prefs.getString(KEY_TOKEN, "") ?: ""

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F5F5F5"))
        }

        // Toolbar / Title
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(48, 48, 48, 24)
            gravity = Gravity.CENTER_VERTICAL
        }
        toolbar.addView(TextView(this).apply {
            text = "OGoat"
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.BLACK)
        })
        root.addView(toolbar)

        // Tabs
        val tabs = TabLayout(this).apply {
            addTab(newTab().setText("Modelos"))
            addTab(newTab().setText("Buscar"))
            addTab(newTab().setText("Config"))
            setBackgroundColor(Color.WHITE)
            setSelectedTabIndicatorColor(Color.BLACK)
            setTabTextColors(Color.GRAY, Color.BLACK)
        }
        root.addView(tabs)

        tabContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        root.addView(tabContainer)

        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) {
                when(tab?.position) {
                    0 -> showLocalModelsTab()
                    1 -> showSearchTab()
                    2 -> showSettingsTab()
                }
            }
            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {}
        })

        setContentView(root)
        showLocalModelsTab() // Initial tab
    }

    private fun showLocalModelsTab() {
        tabContainer.removeAllViews()
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }
        
        val localFiles = modelManager.getAvailableModelsDir().listFiles()?.filter { 
            it.name.endsWith(".bin") || it.name.endsWith(".task") || it.name.endsWith(".tflite")
        } ?: emptyList()

        if (localFiles.isEmpty()) {
            layout.addView(TextView(this).apply {
                text = "No hay modelos descargados.\nVe a la pestaña 'Buscar' para añadir uno."
                gravity = Gravity.CENTER
                setPadding(0, 100, 0, 0)
            })
        } else {
            localFiles.forEach { file ->
                val card = createCard()
                val container = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(32, 32, 32, 32)
                }
                container.addView(TextView(this).apply {
                    text = file.name
                    textSize = 16f
                    setTypeface(null, Typeface.BOLD)
                })
                container.addView(TextView(this).apply {
                    text = "Tamaño: ${formatSize(file.length())}"
                    textSize = 12f
                    setPadding(0, 4, 0, 16)
                })

                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                row.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                    text = "Cargar en RAM"
                    textSize = 11f
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    setOnClickListener {
                        try {
                            modelManager.loadModel(file.absolutePath)
                            Toast.makeText(this@MainActivity, "Modelo Cargado", Toast.LENGTH_SHORT).show()
                        } catch (e: Exception) {
                            Toast.makeText(this@MainActivity, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                })
                row.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(16, 1) })
                row.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                    text = "Borrar"
                    setTextColor(Color.RED)
                    textSize = 11f
                    setOnClickListener { file.delete(); showLocalModelsTab() }
                })
                container.addView(row)
                card.addView(container)
                layout.addView(card)
            }
        }
        
        scroll.addView(layout)
        tabContainer.addView(scroll)
    }

    private fun showSearchTab() {
        tabContainer.removeAllViews()
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }

        // Filtros
        val filterCard = createCard()
        val fContent = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(16, 8, 16, 8) }
        val cbBin = CheckBox(this).apply { text = ".bin"; isChecked = filterBin; setOnCheckedChangeListener { _, isChecked -> filterBin = isChecked; updateSearchList(layout) } }
        val cbTask = CheckBox(this).apply { text = ".task"; isChecked = filterTask; setOnCheckedChangeListener { _, isChecked -> filterTask = isChecked; updateSearchList(layout) } }
        val cbTflite = CheckBox(this).apply { text = ".tflite"; isChecked = filterTflite; setOnCheckedChangeListener { _, isChecked -> filterTflite = isChecked; updateSearchList(layout) } }
        fContent.addView(cbBin); fContent.addView(cbTask); fContent.addView(cbTflite)
        filterCard.addView(fContent)
        layout.addView(filterCard)

        val resultsLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        layout.addView(resultsLayout)

        val refreshBtn = MaterialButton(this).apply {
            text = "Buscar en Hugging Face"
            setOnClickListener {
                lifecycleScope.launch {
                    resultsLayout.removeAllViews()
                    resultsLayout.addView(ProgressBar(this@MainActivity).apply { 
                        layoutParams = LinearLayout.LayoutParams(100, 100).apply { gravity = Gravity.CENTER; setMargins(0, 50, 0, 0) }
                    })
                    allModels = downloader.searchLiteRTModels()
                    updateSearchList(resultsLayout)
                }
            }
        }
        layout.addView(refreshBtn, 0)

        scroll.addView(layout)
        tabContainer.addView(scroll)
        if (allModels.isNotEmpty()) updateSearchList(resultsLayout)
    }

    private fun updateSearchList(container: LinearLayout) {
        container.removeAllViews()
        allModels.forEach { model ->
            val files = model.siblings?.filter { s ->
                (filterBin && s.rfilename.endsWith(".bin")) ||
                (filterTask && s.rfilename.contains(".task")) ||
                (filterTflite && s.rfilename.endsWith(".tflite"))
            } ?: emptyList()

            if (files.isNotEmpty()) {
                val card = createCard()
                val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32) }
                content.addView(TextView(this).apply { text = model.id.split("/").last(); textSize = 16f; setTypeface(null, Typeface.BOLD) })
                
                if (model.gated != null) {
                    content.addView(TextView(this).apply { text = "GATED - REQUIERE TOKEN"; textSize = 10f; setTextColor(Color.parseColor("#FF9800")) })
                }

                files.forEach { s ->
                    val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 8, 0, 8) }
                    row.addView(TextView(this).apply { text = s.rfilename; textSize = 12f; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) })
                    
                    val localFile = File(modelManager.getAvailableModelsDir(), s.rfilename)
                    if (localFile.exists()) {
                        row.addView(TextView(this).apply { text = "✓"; setTextColor(Color.GREEN) })
                    } else {
                        row.addView(MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
                            text = "Bajar"
                            textSize = 10f
                            setOnClickListener {
                                isEnabled = false
                                lifecycleScope.launch {
                                    try {
                                        downloader.downloadModel(model.id, s.rfilename, localFile) { r, t ->
                                            runOnUiThread { text = "${if(t>0) r*100/t else 0}%" }
                                        }
                                        updateSearchList(container)
                                    } catch (e: Exception) {
                                        Toast.makeText(this@MainActivity, e.message, Toast.LENGTH_LONG).show()
                                        text = "Error"; isEnabled = true
                                    }
                                }
                            }
                        })
                    }
                    content.addView(row)
                }
                card.addView(content)
                container.addView(card)
            }
        }
    }

    private fun showSettingsTab() {
        tabContainer.removeAllViews()
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }

        // Server Card
        val serverCard = createCard()
        val sContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32) }
        statusText = TextView(this).apply { text = "Servidor: Detenido"; setPadding(0, 0, 0, 16) }
        sContent.addView(statusText)
        
        val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btns.addView(MaterialButton(this).apply {
            text = "Iniciar"
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            setOnClickListener { startForegroundService(Intent(this@MainActivity, OgoatService::class.java)); statusText.text = "Activo: 8080"; statusText.setTextColor(Color.GREEN) }
        })
        btns.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(16, 1) })
        btns.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Parar"
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            setOnClickListener { stopService(Intent(this@MainActivity, OgoatService::class.java)); statusText.text = "Detenido"; statusText.setTextColor(Color.GRAY) }
        })
        sContent.addView(btns)
        
        sContent.addView(MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
            text = "Abrir Chat de Prueba"
            setOnClickListener {
                if (modelManager.isModelLoaded()) startActivity(Intent(this@MainActivity, ChatActivity::class.java))
                else Toast.makeText(this@MainActivity, "Carga un modelo primero", Toast.LENGTH_SHORT).show()
            }
        })
        serverCard.addView(sContent)
        layout.addView(serverCard)

        // Token Card
        val tokenCard = createCard()
        val tContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32) }
        val til = TextInputLayout(this).apply { hint = "Hugging Face Token" }
        val et = TextInputEditText(this).apply { setText(downloader.hfToken); inputType = 129 }
        til.addView(et)
        tContent.addView(til)
        tContent.addView(MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
            text = "Guardar Token"
            setOnClickListener {
                val t = et.text.toString().trim()
                downloader.hfToken = t
                getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().putString(KEY_TOKEN, t).apply()
                Toast.makeText(this@MainActivity, "Guardado", Toast.LENGTH_SHORT).show()
            }
        })
        tokenCard.addView(tContent)
        layout.addView(tokenCard)

        scroll.addView(layout)
        tabContainer.addView(scroll)
    }

    private fun createCard() = MaterialCardView(this).apply {
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, 24) }
        radius = 24f; cardElevation = 4f; setCardBackgroundColor(Color.WHITE)
    }

    private fun formatSize(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB")
        val i = if (bytes > 0) (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt() else 0
        return String.format(Locale.US, "%.1f %s", bytes / Math.pow(1024.0, i.toDouble()), units[i])
    }
}
