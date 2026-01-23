package com.mks.ogoat

import android.content.Context
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext

class ModelManager private constructor(private val context: Context) {

    private var llmInference: LlmInference? = null
    private var currentModelPath: String? = null
    
    // Configurable parameters
    var maxTokens: Int = 1024

    companion object {
        @Volatile
        private var INSTANCE: ModelManager? = null

        fun getInstance(context: Context): ModelManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: ModelManager(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    fun loadModel(modelPath: String) {
        try {
            if (currentModelPath == modelPath && llmInference != null) return

            // Close previous inference if any
            unloadModel()

            val file = File(modelPath)
            if (!file.exists()) {
                throw Exception("El archivo del modelo no existe en: $modelPath")
            }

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

    fun unloadModel() {
        llmInference?.close()
        llmInference = null
        currentModelPath = null
        System.gc() // Suggest GC to reclaim memory
    }

    suspend fun generateResponse(prompt: String): String = withContext(Dispatchers.Default) {
        val inference = llmInference ?: return@withContext "Error: Modelo no cargado o error al cargar"
        try {
            inference.generateResponse(prompt)
        } catch (e: Exception) {
            "Error en la inferencia: ${e.message}"
        }
    }

    fun generateResponseStreaming(prompt: String): Flow<String> = callbackFlow {
        val inference = llmInference
        if (inference == null) {
            trySend("Error: Modelo no cargado")
            close()
            return@callbackFlow
        }
        
        try {
            val result = inference.generateResponse(prompt)
            trySend(result)
        } catch (e: Exception) {
            trySend("Error: ${e.message}")
        } finally {
            close()
        }
        
        awaitClose { }
    }

    fun isModelLoaded(): Boolean = llmInference != null
    fun getCurrentModelName(): String? = currentModelPath?.let { File(it).name }

    fun getAvailableModelsDir(): File {
        val dir = File(context.filesDir, "models")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }
}
