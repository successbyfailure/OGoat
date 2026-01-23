package com.mks.ogoat

import android.util.Log
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.engine.okhttp.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

@Serializable
data class HFCollection(
    val items: List<HFCollectionItem> = emptyList()
)

@Serializable
data class HFCollectionItem(
    val type: String? = null,
    val item: JsonElement? = null,
    val id: String? = null
)

@Serializable
data class HFModel(
    val id: String,
    val siblings: List<HFSibling>? = null,
    val gated: JsonElement? = null
)

@Serializable
data class HFSibling(val rfilename: String)

class HFDownloader {
    var hfToken: String = ""

    private val json = Json { 
        ignoreUnknownKeys = true 
        coerceInputValues = true
    }

    private val ktorClient = HttpClient(OkHttp) {
        install(ContentNegotiation) {
            json(json)
        }
    }

    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(60, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun searchLiteRTModels(): List<HFModel> = withContext(Dispatchers.IO) {
        try {
            Log.d("Ogoat", "Cargando colección Android...")
            val urlColl = "https://huggingface.co/api/collections/litert-community/android-models"
            val responseColl = ktorClient.get(urlColl) {
                if (hfToken.isNotEmpty()) header("Authorization", "Bearer $hfToken")
            }

            if (responseColl.status == HttpStatusCode.OK) {
                val rawBody = responseColl.bodyAsText()
                val collection = json.decodeFromString<HFCollection>(rawBody)
                
                val modelIds = collection.items
                    .filter { it.type == "model" }
                    .mapNotNull { entry ->
                        entry.item?.jsonObject?.get("id")?.jsonPrimitive?.content
                            ?: entry.item?.jsonObject?.get("modelId")?.jsonPrimitive?.content
                    }
                
                if (modelIds.isNotEmpty()) {
                    return@withContext modelIds.map { id ->
                        async { fetchModelDetails(id) }
                    }.awaitAll().filterNotNull()
                }
            }
            
            val authorModels = searchLiteRTModelsByAuthor()
            if (authorModels.isNotEmpty()) return@withContext authorModels

            return@withContext searchGeneralLiteRTModels()

        } catch (e: Exception) {
            Log.e("Ogoat", "Error en búsqueda: ${e.message}")
            searchLiteRTModelsByAuthor()
        }
    }

    private suspend fun fetchModelDetails(modelId: String): HFModel? = try {
        val url = "https://huggingface.co/api/models/$modelId"
        val response = ktorClient.get(url) {
            if (hfToken.isNotEmpty()) header("Authorization", "Bearer $hfToken")
        }
        if (response.status == HttpStatusCode.OK) {
            val raw = response.bodyAsText()
            json.decodeFromString<HFModel>(raw)
        } else null
    } catch (e: Exception) {
        null
    }

    private suspend fun searchLiteRTModelsByAuthor(): List<HFModel> = withContext(Dispatchers.IO) {
        try {
            val url = "https://huggingface.co/api/models?author=litert-community&full=true"
            val response = ktorClient.get(url) {
                if (hfToken.isNotEmpty()) header("Authorization", "Bearer $hfToken")
            }
            if (response.status == HttpStatusCode.OK) {
                val jsonString = response.bodyAsText()
                json.decodeFromString<List<HFModel>>(jsonString)
            } else emptyList()
        } catch (e: Exception) {
            Log.e("Ogoat", "Error en búsqueda por autor: ${e.message}")
            emptyList()
        }
    }

    private suspend fun searchGeneralLiteRTModels(): List<HFModel> = withContext(Dispatchers.IO) {
        try {
            val url = "https://huggingface.co/api/models?search=litert&full=true&limit=20"
            val response = ktorClient.get(url) {
                if (hfToken.isNotEmpty()) header("Authorization", "Bearer $hfToken")
            }
            if (response.status == HttpStatusCode.OK) {
                val jsonString = response.bodyAsText()
                json.decodeFromString<List<HFModel>>(jsonString)
            } else emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    suspend fun downloadModel(modelId: String, fileName: String, destFile: File, onProgress: (Long, Long) -> Unit) = withContext(Dispatchers.IO) {
        // Usamos la URL de descarga directa (LFS)
        val url = "https://huggingface.co/$modelId/resolve/main/$fileName?download=true"
        val requestBuilder = Request.Builder().url(url).header("User-Agent", "Ogoat-Android")
        if (hfToken.isNotEmpty()) requestBuilder.header("Authorization", "Bearer $hfToken")

        try {
            okHttpClient.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    val errorBody = response.body?.string() ?: ""
                    throw Exception("Error HTTP ${response.code}: $errorBody")
                }
                
                val body = response.body ?: throw Exception("Cuerpo de respuesta vacío")
                val contentLength = body.contentLength()
                
                // Si el archivo es muy pequeño (pocos bytes), probablemente es un puntero LFS
                if (contentLength > 0 && contentLength < 1000) {
                   Log.w("Ogoat", "Posible puntero LFS detectado por tamaño ($contentLength bytes)")
                }

                val source = body.source()
                destFile.parentFile?.mkdirs()
                
                var bytesReadTotal = 0L
                val buffer = ByteArray(128 * 1024) // Buffer más grande para mejorar velocidad
                
                FileOutputStream(destFile).use { output ->
                    while (true) {
                        val read = source.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        bytesReadTotal += read
                        if (contentLength > 0) onProgress(bytesReadTotal, contentLength)
                    }
                    output.flush()
                }

                // Verificación de integridad básica
                if (contentLength > 0 && bytesReadTotal != contentLength) {
                    destFile.delete()
                    throw Exception("Descarga incompleta: se recibieron $bytesReadTotal de $contentLength bytes")
                }
                
                // Si el archivo termina en .task, MediaPipe espera un ZIP válido
                if (fileName.endsWith(".task") && !isValidZip(destFile)) {
                    destFile.delete()
                    throw Exception("El archivo .task no es un ZIP válido (descarga corrupta)")
                }
            }
        } catch (e: Exception) {
            if (destFile.exists()) destFile.delete()
            throw e
        }
    }

    private fun isValidZip(file: File): Boolean {
        return try {
            java.util.zip.ZipFile(file).use { true }
        } catch (e: Exception) {
            false
        }
    }
}
