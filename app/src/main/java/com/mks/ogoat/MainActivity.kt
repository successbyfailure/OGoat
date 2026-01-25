package com.mks.ogoat

import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.StatFs
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.graphics.toColorInt
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.tabs.TabLayout
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.launch
import java.io.File
import java.net.NetworkInterface
import java.util.Locale
import java.util.UUID

class MainActivity : AppCompatActivity() {
    private val downloader = HFDownloader()
    private lateinit var modelManager: ModelManager
    private lateinit var statusText: TextView
    private lateinit var tabContainer: FrameLayout
    private lateinit var tabs: TabLayout
    
    private var filterBin = true
    private var filterTask = true
    private var filterTflite = false
    private var allModels: List<HFModel> = emptyList()
    private var geminiNanoAvailable: Boolean = false

    private val PREFS_NAME = "ogoat_prefs"
    private val KEY_HF_TOKEN = "hf_token"
    private val KEY_API_KEY = "server_api_key"
    private val KEY_AUTO_COPY = "auto_copy_clipboard"

    private fun getThemeColor(attr: Int): Int {
        val typedValue = TypedValue()
        if (theme.resolveAttribute(attr, typedValue, true)) {
            return if (typedValue.resourceId != 0) {
                ContextCompat.getColor(this, typedValue.resourceId)
            } else {
                typedValue.data
            }
        }
        return Color.GRAY
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        supportActionBar?.hide()
        
        modelManager = ModelManager.getInstance(this)
        
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        downloader.hfToken = prefs.getString(KEY_HF_TOKEN, "") ?: ""

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getThemeColor(android.R.attr.windowBackground))
        }

        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(48, 48, 48, 24)
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(-1, -2)
        }
        
        toolbar.addView(ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher)
            layoutParams = LinearLayout.LayoutParams(96, 96).apply {
                marginEnd = 24
            }
        })

        toolbar.addView(TextView(this).apply {
            text = "OGoat"
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setTextColor(getThemeColor(android.R.attr.textColorPrimary))
        })
        root.addView(toolbar)

        tabs = TabLayout(this).apply {
            addTab(newTab().setText("Modelos"))
            addTab(newTab().setText("Buscar"))
            addTab(newTab().setText("Config"))
            val surface = getThemeColor(com.google.android.material.R.attr.colorSurface)
            val primary = getThemeColor(com.google.android.material.R.attr.colorPrimary)
            setBackgroundColor(surface)
            setSelectedTabIndicatorColor(primary)
            setTabTextColors(Color.GRAY, primary)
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
        
        // Detect Gemini Nano
        lifecycleScope.launch {
            val status = modelManager.initializeGeminiNano()
            geminiNanoAvailable = status.isAvailable
            showLocalModelsTab()
        }

        checkAppUpdates(manual = false)
    }

    private fun checkAppUpdates(manual: Boolean = false) {
        val updateManager = UpdateManager(this)
        val currentVersion = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "0.3.0"
        } catch (e: Exception) { "0.3.0" }
        
        lifecycleScope.launch {
            if (manual) Toast.makeText(this@MainActivity, "Buscando actualizaciones...", Toast.LENGTH_SHORT).show()
            val release = updateManager.checkForUpdates(currentVersion)
            if (release != null) {
                val isDebug = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
                val message = "Versión instalada: $currentVersion\n" +
                              "Nueva versión: ${release.tag_name}\n\n" +
                              (if (isDebug) "⚠️ Estás en modo desarrollo. Para actualizar, es probable que debas desinstalar la versión actual debido al cambio de firma." 
                               else "¿Quieres descargar e instalar la nueva versión?")

                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Nueva versión disponible")
                    .setMessage(message)
                    .setPositiveButton("Descargar") { _, _ ->
                        startUpdateDownload(release)
                    }
                    .setNegativeButton("Más tarde", null)
                    .show()
            } else if (manual) {
                Toast.makeText(this@MainActivity, "Ya tienes la última versión ($currentVersion)", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun startUpdateDownload(release: GitHubRelease) {
        val dialog = AlertDialog.Builder(this)
            .setTitle("Descargando actualización")
            .setMessage("0%")
            .setCancelable(false)
            .show()

        lifecycleScope.launch {
            try {
                UpdateManager(this@MainActivity).downloadAndInstall(release) { progress ->
                    runOnUiThread { dialog.setMessage("$progress%") }
                }
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, "Error al actualizar: ${e.message}", Toast.LENGTH_LONG).show()
                dialog.dismiss()
            }
        }
    }

    private fun showLocalModelsTab() {
        tabContainer.removeAllViews()
        val scroll = ScrollView(this).apply { isFillViewport = true }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }

        val statusCard = createCard()
        val statusContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }

        val primaryColor = getThemeColor(com.google.android.material.R.attr.colorPrimary)

        val mi = ActivityManager.MemoryInfo()
        (getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        val availMem = mi.availMem / (1024 * 1024)
        val totalMem = mi.totalMem / (1024 * 1024)
        val usedMem = totalMem - availMem
        val memPercent = (usedMem * 100 / totalMem).toInt()

        statusContent.addView(TextView(this).apply {
            text = String.format(Locale.US, "Memoria RAM: %d MB / %d MB (%d%%)", usedMem, totalMem, memPercent)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(getThemeColor(android.R.attr.textColorPrimary))
        })
        statusContent.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = memPercent
            progressTintList = ColorStateList.valueOf(primaryColor)
            layoutParams = LinearLayout.LayoutParams(-1, 24).apply { setMargins(0, 8, 0, 16) }
        })

        val stat = StatFs(filesDir.path)
        val blockSize = stat.blockSizeLong
        val totalBlocks = stat.blockCountLong
        val availBlocks = stat.availableBlocksLong
        val totalDisk = (totalBlocks * blockSize) / (1024 * 1024)
        val availDisk = (availBlocks * blockSize) / (1024 * 1024)
        val usedDisk = totalDisk - availDisk
        val diskPercent = if (totalDisk > 0) (usedDisk * 100 / totalDisk).toInt() else 0

        statusContent.addView(TextView(this).apply {
            text = String.format(Locale.US, "Espacio Disco: %d MB / %d MB (%d%%)", usedDisk, totalDisk, diskPercent)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(getThemeColor(android.R.attr.textColorPrimary))
        })
        statusContent.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = diskPercent
            progressTintList = ColorStateList.valueOf(primaryColor)
            layoutParams = LinearLayout.LayoutParams(-1, 24).apply { setMargins(0, 8, 0, 16) }
        })

        if (modelManager.isModelLoaded()) {
            val loadedRow = LinearLayout(this).apply { 
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 16, 0, 16)
            }
            loadedRow.addView(TextView(this).apply {
                text = String.format(Locale.US, "Cargado: %s", modelManager.getCurrentModelName())
                textSize = 12f
                setTextColor("#4CAF50".toColorInt())
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            })
            loadedRow.addView(MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
                text = "Descargar"
                setTextColor("#E91E63".toColorInt())
                textSize = 10f
                setOnClickListener {
                    modelManager.unloadAll()
                    showLocalModelsTab()
                }
            })
            statusContent.addView(loadedRow)
        }

        val chatBtn = MaterialButton(this).apply {
            text = "Abrir Chat"
            isEnabled = modelManager.isModelLoaded()
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 16, 0, 0) }
            setOnClickListener {
                startActivity(Intent(this@MainActivity, ChatActivity::class.java))
            }
        }
        statusContent.addView(chatBtn)

        statusCard.addView(statusContent)
        layout.addView(statusCard)
        
        // Gemini Nano Section if available
        if (geminiNanoAvailable) {
            layout.addView(TextView(this).apply {
                text = "Modelos del Sistema (NPU)"
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setPadding(8, 24, 0, 16)
                setTextColor(getThemeColor(android.R.attr.textColorPrimary))
            })
            
            val card = createCard()
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(32, 32, 32, 32)
            }
            container.addView(TextView(this).apply {
                text = "Gemini Nano"
                textSize = 16f
                setTypeface(null, Typeface.BOLD)
                setTextColor(getThemeColor(android.R.attr.textColorPrimary))
            })
            container.addView(TextView(this).apply {
                text = "Privado • Procesado localmente en NPU"
                textSize = 12f
                setPadding(0, 4, 0, 16)
                setTextColor("#4CAF50".toColorInt())
            })
            
            val isUsingNano = modelManager.isUsingNano()
            container.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = if (isUsingNano) "Activo" else "Usar Gemini Nano"
                textSize = 11f
                isEnabled = !isUsingNano
                layoutParams = LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT)
                setOnClickListener {
                    lifecycleScope.launch {
                        modelManager.initializeGeminiNano()
                        showLocalModelsTab()
                        Toast.makeText(this@MainActivity, "Gemini Nano Activado", Toast.LENGTH_SHORT).show()
                    }
                }
            })
            card.addView(container)
            layout.addView(card)
        }

        val localFiles = modelManager.getAvailableModelsDir().listFiles()?.filter { 
            it.name.endsWith(".bin") || it.name.endsWith(".task") || it.name.endsWith(".tflite")
        } ?: emptyList()

        layout.addView(TextView(this).apply {
            text = "Modelos locales (GPU)"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setPadding(8, 24, 0, 16)
            setTextColor(getThemeColor(android.R.attr.textColorPrimary))
        })

        if (localFiles.isEmpty()) {
            layout.addView(TextView(this).apply {
                text = "No hay modelos descargados."
                gravity = Gravity.CENTER
                setPadding(0, 50, 0, 50)
                setTextColor(getThemeColor(android.R.attr.textColorSecondary))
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
                    setTextColor(getThemeColor(android.R.attr.textColorPrimary))
                })
                container.addView(TextView(this).apply {
                    text = String.format(Locale.US, "Tamaño: %s", formatSize(file.length()))
                    textSize = 12f
                    setPadding(0, 4, 0, 16)
                    setTextColor(getThemeColor(android.R.attr.textColorSecondary))
                })

                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                val isLoaded = modelManager.getCurrentModelName() == file.name && !modelManager.isUsingNano()
                row.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                    text = if (isLoaded) "Recargar" else "Cargar"
                    textSize = 11f
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    setOnClickListener {
                        lifecycleScope.launch {
                            try {
                                Toast.makeText(this@MainActivity, "Cargando...", Toast.LENGTH_SHORT).show()
                                modelManager.loadModel(file.absolutePath)
                                showLocalModelsTab()
                            } catch (e: Exception) {
                                Toast.makeText(this@MainActivity, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                })
                row.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(16, 1) })
                row.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                    text = "Borrar"
                    setTextColor(Color.RED)
                    textSize = 11f
                    setOnClickListener { 
                        if (isLoaded) modelManager.unloadAll()
                        file.delete()
                        showLocalModelsTab() 
                    }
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

        val refreshBtn = MaterialButton(this).apply {
            text = "Buscar en Hugging Face"
            setOnClickListener {
                lifecycleScope.launch {
                    val resultsLayout = layout.findViewWithTag<LinearLayout>("results")
                    resultsLayout?.removeAllViews()
                    resultsLayout?.addView(ProgressBar(this@MainActivity).apply { 
                        layoutParams = LinearLayout.LayoutParams(100, 100).apply { gravity = Gravity.CENTER; setMargins(0, 50, 0, 0) }
                    })
                    allModels = downloader.searchLiteRTModels()
                    updateSearchList(resultsLayout!!)
                }
            }
        }
        layout.addView(refreshBtn)

        val filterCard = createCard()
        val fContent = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(16, 8, 16, 8) }
        val cbBin = CheckBox(this).apply { text = ".bin"; isChecked = filterBin; setOnCheckedChangeListener { _, isChecked -> filterBin = isChecked; updateSearchList(layout.findViewWithTag("results")!!) } }
        val cbTask = CheckBox(this).apply { text = ".task"; isChecked = filterTask; setOnCheckedChangeListener { _, isChecked -> filterTask = isChecked; updateSearchList(layout.findViewWithTag("results")!!) } }
        val cbTflite = CheckBox(this).apply { text = ".tflite"; isChecked = filterTflite; setOnCheckedChangeListener { _, isChecked -> filterTflite = isChecked; updateSearchList(layout.findViewWithTag("results")!!) } }
        fContent.addView(cbBin); fContent.addView(cbTask); fContent.addView(cbTflite)
        filterCard.addView(fContent)
        layout.addView(filterCard)

        val resultsLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; tag = "results" }
        layout.addView(resultsLayout)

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
                content.addView(TextView(this).apply { 
                    text = model.id.split("/").last()
                    textSize = 16f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(getThemeColor(android.R.attr.textColorPrimary))
                })

                if (model.gated != null) {
                    val gatedRow = LinearLayout(this).apply { 
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    gatedRow.addView(TextView(this).apply { 
                        text = "GATED - REQUIERE TOKEN"
                        textSize = 10f
                        setTextColor("#FF9800".toColorInt()) 
                    })
                    gatedRow.addView(MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
                        text = "Aceptar Términos"
                        textSize = 9f
                        setPadding(16, 0, 0, 0)
                        setIconResource(android.R.drawable.ic_menu_send)
                        iconGravity = MaterialButton.ICON_GRAVITY_TEXT_END
                        iconSize = 32
                        setOnClickListener {
                            startActivity(Intent(Intent.ACTION_VIEW, "https://huggingface.co/${model.id}".toUri()))
                        }
                    })
                    content.addView(gatedRow)
                }
                
                files.forEach { s ->
                    val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 8, 0, 8) }
                    row.addView(TextView(this).apply { 
                        text = s.rfilename
                        textSize = 12f
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                        setTextColor(getThemeColor(android.R.attr.textColorPrimary))
                    })
                    
                    val localFile = File(modelManager.getAvailableModelsDir(), s.rfilename)
                    if (localFile.exists()) {
                        row.addView(TextView(this).apply { text = "✓"; setTextColor(Color.GREEN); textSize = 18f })
                    } else {
                        row.addView(MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
                            text = "Bajar"
                            textSize = 10f
                            setOnClickListener {
                                isEnabled = false
                                lifecycleScope.launch {
                                    try {
                                        downloader.downloadModel(model.id, s.rfilename, localFile) { r, t ->
                                            runOnUiThread { text = String.format(Locale.US, "%d%%", if(t>0) r*100/t else 0) }
                                        }
                                        updateSearchList(container)
                                    } catch (e: Exception) {
                                        Toast.makeText(this@MainActivity, e.message, Toast.LENGTH_LONG).show()
                                        text = "Error"
                                        isEnabled = true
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

        val infoCard = createCard()
        val iContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32) }
        
        val versionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "0.3.0"
        } catch (e: Exception) { "0.3.0" }

        iContent.addView(TextView(this).apply {
            text = "Versión instalada: $versionName"
            setPadding(0, 0, 0, 16)
            setTextColor(getThemeColor(android.R.attr.textColorPrimary))
            setTypeface(null, Typeface.BOLD)
        })

        iContent.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Buscar actualizaciones"
            setOnClickListener {
                checkAppUpdates(manual = true)
            }
        })
        infoCard.addView(iContent)
        layout.addView(infoCard)

        // Gemini Nano Status Card
        val nanoCard = createCard()
        val nContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32) }
        
        nContent.addView(TextView(this).apply {
            text = "AICore / Gemini Nano"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(getThemeColor(android.R.attr.textColorPrimary))
            setPadding(0, 0, 0, 16)
        })

        val nanoStatusText = TextView(this).apply {
            text = "Verificando estado..."
            textSize = 13f
            setPadding(0, 0, 0, 16)
            setTextColor(getThemeColor(android.R.attr.textColorSecondary))
        }
        nContent.addView(nanoStatusText)

        val refreshNanoBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Actualizar Estado"
            textSize = 11f
            setOnClickListener {
                lifecycleScope.launch {
                    text = "Verificando..."
                    isEnabled = false
                    val status = modelManager.initializeGeminiNano()
                    nanoStatusText.text = status.message
                    nanoStatusText.setTextColor(if (status.isAvailable) Color.GREEN else Color.GRAY)
                    text = "Actualizar Estado"
                    isEnabled = true
                    geminiNanoAvailable = status.isAvailable
                }
            }
        }
        nContent.addView(refreshNanoBtn)
        
        lifecycleScope.launch {
            val status = modelManager.initializeGeminiNano()
            nanoStatusText.text = status.message
            nanoStatusText.setTextColor(if (status.isAvailable) Color.GREEN else Color.GRAY)
            geminiNanoAvailable = status.isAvailable
        }

        nanoCard.addView(nContent)
        layout.addView(nanoCard)

        val serverCard = createCard()
        val sContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32) }
        statusText = TextView(this).apply { 
            text = "Servidor: Detenido"
            setPadding(0, 0, 0, 16)
            setTextColor(getThemeColor(android.R.attr.textColorPrimary))
        }
        sContent.addView(statusText)
        
        val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btns.addView(MaterialButton(this).apply {
            text = "Iniciar"
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            setOnClickListener { 
                startForegroundService(Intent(this@MainActivity, OgoatService::class.java))
                val ip = getLocalIpAddress() ?: "127.0.0.1"
                statusText.text = String.format(Locale.US, "Activo: %s:8080", ip)
                statusText.setTextColor(Color.GREEN) 
            }
        })
        btns.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(16, 1) })
        btns.addView(MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Parar"
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            setOnClickListener { 
                stopService(Intent(this@MainActivity, OgoatService::class.java))
                statusText.text = "Detenido"
                statusText.setTextColor(Color.GRAY) 
            }
        })
        sContent.addView(btns)
        serverCard.addView(sContent)
        layout.addView(serverCard)

        // API Key Configuration Card
        val apiKeyCard = createCard()
        val akContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32) }
        
        akContent.addView(TextView(this).apply {
            text = "Seguridad del Servidor"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(getThemeColor(android.R.attr.textColorPrimary))
            setPadding(0, 0, 0, 16)
        })

        val currentApiKey = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_API_KEY, "") ?: ""
        
        val tilApi = TextInputLayout(this, null, com.google.android.material.R.attr.textInputFilledStyle).apply { 
            hint = "API Key Local (Opcional)"
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_FILLED
            helperText = "Si se deja vacío, no se requerirá autenticación."
        }
        val etApi = TextInputEditText(this).apply { 
            setText(currentApiKey)
            inputType = 129 // Password
            setPadding(paddingLeft, 64, paddingRight, paddingBottom)
        }
        tilApi.addView(etApi)
        akContent.addView(tilApi)

        val apiBtnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 16, 0, 0) }
        
        apiBtnRow.addView(MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
            text = "Guardar"
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            setOnClickListener {
                val key = etApi.text.toString().trim()
                getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putString(KEY_API_KEY, key)
                }
                Toast.makeText(this@MainActivity, "API Key guardada", Toast.LENGTH_SHORT).show()
            }
        })

        apiBtnRow.addView(MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
            text = "Generar"
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            setOnClickListener {
                val newKey = "sk-" + UUID.randomUUID().toString().substring(0, 20)
                etApi.setText(newKey)
            }
        })

        apiBtnRow.addView(MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
            text = "Copiar"
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            setOnClickListener {
                val key = etApi.text.toString()
                if (key.isNotEmpty()) {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = ClipData.newPlainText("Local API Key", key)
                    clipboard.setPrimaryClip(clip)
                    Toast.makeText(this@MainActivity, "Copiado al portapapeles", Toast.LENGTH_SHORT).show()
                }
            }
        })
        
        akContent.addView(apiBtnRow)
        apiKeyCard.addView(akContent)
        layout.addView(apiKeyCard)

        // Clipboard & Automation Card
        val automationCard = createCard()
        val autoContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32) }
        
        autoContent.addView(TextView(this).apply {
            text = "Automatización"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(getThemeColor(android.R.attr.textColorPrimary))
            setPadding(0, 0, 0, 16)
        })

        val currentAutoCopy = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_AUTO_COPY, false)
        val swAutoCopy = Switch(this).apply {
            text = "Copiar respuesta al portapapeles"
            isChecked = currentAutoCopy
            setPadding(0, 16, 0, 16)
            setTextColor(getThemeColor(android.R.attr.textColorPrimary))
            setOnCheckedChangeListener { _, isChecked ->
                getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putBoolean(KEY_AUTO_COPY, isChecked)
                }
                Toast.makeText(this@MainActivity, if (isChecked) "Auto-copiar activado" else "Auto-copiar desactivado", Toast.LENGTH_SHORT).show()
            }
        }
        autoContent.addView(swAutoCopy)

        automationCard.addView(autoContent)
        layout.addView(automationCard)

        val tokenCard = createCard()
        val tContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 32, 32, 32) }
        
        tContent.addView(TextView(this).apply {
            text = "Hugging Face"
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setTextColor(getThemeColor(android.R.attr.textColorPrimary))
            setPadding(0, 0, 0, 16)
        })

        val til = TextInputLayout(this, null, com.google.android.material.R.attr.textInputFilledStyle).apply { 
            hint = "Hugging Face Token"
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_FILLED
        }
        val et = TextInputEditText(this).apply { 
            setText(downloader.hfToken)
            inputType = 129
            setPadding(paddingLeft, 64, paddingRight, paddingBottom)
        }
        til.addView(et)
        tContent.addView(til)

        tContent.addView(MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle).apply {
            text = "Guardar Token"
            setOnClickListener {
                val t = et.text.toString().trim()
                downloader.hfToken = t
                getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
                    putString(KEY_HF_TOKEN, t)
                }
                Toast.makeText(this@MainActivity, "Guardado", Toast.LENGTH_SHORT).show()
            }
        })
        tokenCard.addView(tContent)
        layout.addView(tokenCard)

        scroll.addView(layout)
        tabContainer.addView(scroll)
    }

    private fun getLocalIpAddress(): String? {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val networkInterface = interfaces.nextElement()
                val addresses = networkInterface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val address = addresses.nextElement()
                    val host = address.hostAddress
                    if (!address.isLoopbackAddress && host != null && host.contains(".")) {
                        return host
                    }
                }
            }
        } catch (ignore: Exception) {}
        return null
    }

    private fun createCard() = MaterialCardView(this).apply {
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, 0, 0, 24) }
        radius = 24f; cardElevation = 4f
        setCardBackgroundColor(getThemeColor(com.google.android.material.R.attr.colorSurface))
    }

    private fun formatSize(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB")
        val i = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt().coerceIn(0, 3)
        return String.format(Locale.US, "%.1f %s", bytes / Math.pow(1024.0, i.toDouble()), units[i])
    }
}
