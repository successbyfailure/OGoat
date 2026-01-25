package com.mks.ogoat

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.Generation
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext

class ModelManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private var llmInference: LlmInference? = null
    private var geminiModel: GenerativeModel? = null
    private var currentModelPath: String? = null
    private var isUsingGeminiNano: Boolean = false

    var maxTokens: Int = 1024

    companion object {
        private const val TAG = "ModelManager"

        private const val FEATURE_STATUS_AVAILABLE = 0
        private const val FEATURE_STATUS_DOWNLOADABLE = 1
        private const val FEATURE_STATUS_DOWNLOADING = 2
        private const val FEATURE_STATUS_UNAVAILABLE = 3

        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var INSTANCE: ModelManager? = null

        fun getInstance(context: Context): ModelManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: ModelManager(context).also { INSTANCE = it }
            }
        }
    }

    data class GeminiNanoStatus(
        val isAvailable: Boolean,
        val statusCode: Int,
        val message: String
    )

    suspend fun initializeGeminiNano(): GeminiNanoStatus = withContext(Dispatchers.IO) {
        try {
            val model = Generation.getClient()
            val status = model.checkStatus()

            when (status) {
                FEATURE_STATUS_AVAILABLE -> {
                    geminiModel = model
                    isUsingGeminiNano = true
                    unloadMediaPipeModel()
                    GeminiNanoStatus(true, status, "Gemini Nano listo para usar")
                }
                FEATURE_STATUS_DOWNLOADABLE -> {
                    isUsingGeminiNano = false
                    geminiModel = null
                    GeminiNanoStatus(false, status, "Gemini Nano necesita descargarse.")
                }
                FEATURE_STATUS_DOWNLOADING -> {
                    isUsingGeminiNano = false
                    geminiModel = null
                    GeminiNanoStatus(false, status, "Gemini Nano descargándose...")
                }
                else -> {
                    isUsingGeminiNano = false
                    geminiModel = null
                    GeminiNanoStatus(false, status, "Gemini Nano no disponible en este dispositivo.")
                }
            }
        } catch (e: Exception) {
            isUsingGeminiNano = false
            geminiModel = null
            GeminiNanoStatus(false, -1, "Error al inicializar: ${e.message}")
        }
    }

    fun loadModel(modelPath: String) {
        try {
            if (currentModelPath == modelPath && llmInference != null) return
            unloadMediaPipeModel()
            isUsingGeminiNano = false

            val file = File(modelPath)
            if (!file.exists()) throw Exception("Model file missing")

            val options = LlmInference.LlmInferenceOptions.builder()
                .setModelPath(modelPath)
                .setMaxTokens(maxTokens)
                .build()

            llmInference = LlmInference.createFromOptions(appContext, options)
            currentModelPath = modelPath
        } catch (e: Exception) {
            currentModelPath = null
            llmInference = null
            throw e
        }
    }

    private fun unloadMediaPipeModel() {
        llmInference?.close()
        llmInference = null
        currentModelPath = null
    }

    fun unloadAll() {
        unloadMediaPipeModel()
        geminiModel = null
        isUsingGeminiNano = false
        System.gc()
    }

    suspend fun generateResponse(promptText: String): String = withContext(Dispatchers.Default) {
        if (isUsingGeminiNano && geminiModel != null) {
            try {
                val result = geminiModel!!.generateContent(promptText)
                result.candidates.firstOrNull()?.text ?: "Error: Respuesta vacía"
            } catch (e: Exception) {
                "Error Gemini Nano: ${e.message}"
            }
        } else {
            val inference = llmInference ?: return@withContext "Error: No hay modelo cargado."
            try {
                inference.generateResponse(promptText)
            } catch (e: Exception) {
                "Error MediaPipe: ${e.message}"
            }
        }
    }

    fun generateResponseStreaming(promptText: String): Flow<String> = callbackFlow {
        if (isUsingGeminiNano && geminiModel != null) {
            try {
                geminiModel!!.generateContentStream(promptText).collect { response ->
                    response.candidates.firstOrNull()?.text?.let { text ->
                        if (text.isNotBlank()) trySend(text)
                    }
                }
            } catch (e: Exception) {
                trySend("Error Gemini Nano: ${e.message}")
            } finally {
                close()
            }
        } else {
            val inference = llmInference
            if (inference == null) {
                trySend("Error: No hay modelo cargado.")
                close()
                return@callbackFlow
            }
            try {
                trySend(inference.generateResponse(promptText))
            } catch (e: Exception) {
                trySend("Error MediaPipe: ${e.message}")
            } finally {
                close()
            }
        }
        awaitClose { }
    }

    fun isModelLoaded(): Boolean = llmInference != null || isUsingGeminiNano
    fun isUsingNano(): Boolean = isUsingGeminiNano
    fun getCurrentModelName(): String? = if (isUsingGeminiNano) "Gemini Nano (Sistema)" else currentModelPath?.let { File(it).name }
    fun getAvailableModelsDir(): File = File(appContext.filesDir, "models").apply { if (!exists()) mkdirs() }
}
