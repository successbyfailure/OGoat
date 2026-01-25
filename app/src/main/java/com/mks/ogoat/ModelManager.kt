package com.mks.ogoat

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

class ModelManager private constructor(private val context: Context) {

    private var llmInference: LlmInference? = null
    private var geminiModel: GenerativeModel? = null
    private var currentModelPath: String? = null
    private var isUsingGeminiNano: Boolean = false

    var maxTokens: Int = 1024

    companion object {
        private const val TAG = "ModelManager"

        // Valores de FeatureStatus según la API de ML Kit
        private const val FEATURE_STATUS_AVAILABLE = 0
        private const val FEATURE_STATUS_DOWNLOADABLE = 1
        private const val FEATURE_STATUS_DOWNLOADING = 2
        private const val FEATURE_STATUS_UNAVAILABLE = 3

        @Volatile
        private var INSTANCE: ModelManager? = null

        fun getInstance(context: Context): ModelManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: ModelManager(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    /**
     * Resultado de la inicialización de Gemini Nano
     */
    data class GeminiNanoStatus(
        val isAvailable: Boolean,
        val statusCode: Int,
        val message: String
    )

    /**
     * Inicializa Gemini Nano verificando el estado de AICore.
     * Devuelve un objeto con información detallada del estado.
     */
    suspend fun initializeGeminiNano(): GeminiNanoStatus = withContext(Dispatchers.IO) {
        try {
            Log.d(TAG, "Intentando inicializar Gemini Nano...")

            // Obtener el cliente de Gemini Nano
            val model = Generation.getClient()

            // CRÍTICO: Verificar el estado antes de usar el modelo
            val status = model.checkStatus()
            Log.d(TAG, "Estado de Gemini Nano: $status")

            when (status) {
                FEATURE_STATUS_AVAILABLE -> {
                    // Gemini Nano está descargado y listo para usar
                    geminiModel = model
                    isUsingGeminiNano = true
                    unloadMediaPipeModel()
                    Log.d(TAG, "Gemini Nano disponible y listo")
                    GeminiNanoStatus(
                        isAvailable = true,
                        statusCode = status,
                        message = "Gemini Nano listo para usar"
                    )
                }

                FEATURE_STATUS_DOWNLOADABLE -> {
                    // Gemini Nano puede descargarse pero no está descargado aún
                    isUsingGeminiNano = false
                    geminiModel = null
                    Log.d(TAG, "Gemini Nano no descargado, necesita descarga")
                    GeminiNanoStatus(
                        isAvailable = false,
                        statusCode = status,
                        message = "Gemini Nano necesita descargarse. Esto puede tardar varios minutos. La descarga ocurre automáticamente en segundo plano cuando el dispositivo está conectado a WiFi y cargando."
                    )
                }

                FEATURE_STATUS_DOWNLOADING -> {
                    // Gemini Nano se está descargando actualmente
                    isUsingGeminiNano = false
                    geminiModel = null
                    Log.d(TAG, "Gemini Nano descargándose...")
                    GeminiNanoStatus(
                        isAvailable = false,
                        statusCode = status,
                        message = "Gemini Nano se está descargando en segundo plano. Esto puede tardar varios minutos. Intenta de nuevo más tarde."
                    )
                }

                FEATURE_STATUS_UNAVAILABLE -> {
                    // Gemini Nano no está disponible en este dispositivo
                    // O AICore aún no ha descargado las configuraciones necesarias
                    isUsingGeminiNano = false
                    geminiModel = null
                    Log.d(TAG, "Gemini Nano no disponible")
                    GeminiNanoStatus(
                        isAvailable = false,
                        statusCode = status,
                        message = "Gemini Nano no disponible. Posibles causas:\n" +
                                "1. El dispositivo no es compatible (requiere Pixel 8 Pro o superior con Android 14+)\n" +
                                "2. AICore no está instalado (instálalo desde Play Store)\n" +
                                "3. AICore se instaló recientemente y aún está descargando configuraciones (espera unos minutos y conecta a WiFi)"
                    )
                }

                else -> {
                    isUsingGeminiNano = false
                    geminiModel = null
                    GeminiNanoStatus(
                        isAvailable = false,
                        statusCode = status,
                        message = "Estado desconocido de Gemini Nano: $status"
                    )
                }
            }
        } catch (e: Exception) {
            // Error al verificar o inicializar
            isUsingGeminiNano = false
            geminiModel = null
            Log.e(TAG, "Error al inicializar Gemini Nano", e)

            val errorMessage = when {
                e.message?.contains("errorcode:606") == true ||
                e.message?.contains("FEATURE_NOT_FOUND") == true ->
                    "AICore aún no ha terminado de configurarse.\n" +
                    "Solución: Espera 5-10 minutos con el dispositivo conectado a WiFi. " +
                    "AICore necesita descargar configuraciones en segundo plano."

                e.message?.contains("-101") == true ||
                e.message?.contains("AICore") == true ->
                    "AICore no está instalado o es una versión muy antigua.\n" +
                    "Solución: Instala o actualiza 'Android System Intelligence' desde Play Store."

                else ->
                    "Error al inicializar Gemini Nano: ${e.message}\n" +
                    "Intenta de nuevo más tarde o usa un modelo local de MediaPipe."
            }

            GeminiNanoStatus(
                isAvailable = false,
                statusCode = -1,
                message = errorMessage
            )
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

            llmInference = LlmInference.createFromOptions(context, options)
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
                Log.d(TAG, "Generando respuesta con Gemini Nano...")
                val result = geminiModel!!.generateContent(promptText)
                val text = result.candidates.firstOrNull()?.text

                if (text.isNullOrBlank()) {
                    Log.w(TAG, "Gemini Nano devolvió respuesta vacía")
                    "Error: Gemini Nano no generó respuesta"
                } else {
                    Log.d(TAG, "Respuesta generada exitosamente")
                    text
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error generando respuesta con Gemini Nano", e)

                val errorMsg = when {
                    e.message?.contains("errorcode:606") == true ||
                    e.message?.contains("FEATURE_NOT_FOUND") == true ->
                        "Error: AICore aún no está listo. Espera unos minutos conectado a WiFi e intenta de nuevo."

                    e.message?.contains("-101") == true ->
                        "Error: AICore no instalado. Instala 'Android System Intelligence' desde Play Store."

                    e.message?.contains("PREPARATION_ERROR") == true ->
                        "Error: Gemini Nano está preparándose. Espera unos minutos e intenta de nuevo."

                    else ->
                        "Error en Gemini Nano: ${e.message}"
                }
                errorMsg
            }
        } else {
            val inference = llmInference ?: return@withContext "Error: No hay modelo cargado. Carga un modelo local o verifica que Gemini Nano esté disponible."
            try {
                inference.generateResponse(promptText)
            } catch (e: Exception) {
                Log.e(TAG, "Error con MediaPipe", e)
                "Error MediaPipe: ${e.message}"
            }
        }
    }

    fun generateResponseStreaming(promptText: String): Flow<String> = callbackFlow {
        if (isUsingGeminiNano && geminiModel != null) {
            try {
                Log.d(TAG, "Generando respuesta streaming con Gemini Nano...")
                // generateContentStream devuelve Flow<GenerateContentResponse>
                geminiModel!!.generateContentStream(promptText).collect { response ->
                    response.candidates.firstOrNull()?.text?.let { text ->
                        if (text.isNotBlank()) {
                            trySend(text)
                        }
                    }
                }
                Log.d(TAG, "Streaming completado")
            } catch (e: Exception) {
                Log.e(TAG, "Error en streaming con Gemini Nano", e)

                val errorMsg = when {
                    e.message?.contains("errorcode:606") == true ||
                    e.message?.contains("FEATURE_NOT_FOUND") == true ->
                        "Error: AICore aún no está listo. Espera unos minutos conectado a WiFi."

                    e.message?.contains("-101") == true ->
                        "Error: AICore no instalado. Instala 'Android System Intelligence' desde Play Store."

                    e.message?.contains("PREPARATION_ERROR") == true ->
                        "Error: Gemini Nano preparándose. Espera unos minutos."

                    else ->
                        "Error Gemini Nano: ${e.message}"
                }
                trySend(errorMsg)
            } finally {
                close()
            }
        } else {
            val inference = llmInference
            if (inference == null) {
                trySend("Error: No hay modelo cargado. Carga un modelo local o verifica Gemini Nano.")
                close()
                return@callbackFlow
            }
            try {
                val result = inference.generateResponse(promptText)
                trySend(result)
            } catch (e: Exception) {
                Log.e(TAG, "Error MediaPipe streaming", e)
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
    fun getAvailableModelsDir(): File = File(context.filesDir, "models").apply { if (!exists()) mkdirs() }
}
