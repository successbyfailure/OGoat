package com.mks.ogoat

import android.util.Log
import io.ktor.client.*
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
            searchLiteRTModelsByAuthor()
        } catch (e: Exception) {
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
    } catch (ignore: Exception) {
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
            emptyList()
        }
    }

    suspend fun downloadModel(modelId: String, fileName: String, destFile: File, onProgress: (Long, Long) -> Unit) = withContext(Dispatchers.IO) {
        val url = "https://huggingface.co/$modelId/resolve/main/$fileName?download=true"
        val requestBuilder = Request.Builder().url(url).header("User-Agent", "Ogoat-Android")
        if (hfToken.isNotEmpty()) requestBuilder.header("Authorization", "Bearer $hfToken")

        try {
            okHttpClient.newCall(requestBuilder.build()).execute().use { response ->
                if (response.code == 401 || response.code == 403) {
                    throw Exception("Acceso denegado. Acepta los términos en la web de HF.")
                }
                
                if (!response.isSuccessful) {
                    throw Exception("Error de descarga: ${response.code}")
                }
                
                val body = response.body ?: throw Exception("Sin datos")
                val contentLength = body.contentLength()
                
                // Si es sospechosamente pequeño, revisamos si es un puntero LFS
                if (contentLength in 1..1000) {
                    val bytes = body.bytes() // Leemos todo el cuerpo ya que es pequeño
                    val content = String(bytes)
                    if (content.contains("version https://git-lfs.github.com")) {
                        throw Exception("Error: El archivo es un puntero LFS (no es el modelo real).")
                    }
                    // Si no es LFS pero es pequeño, lo guardamos
                    destFile.parentFile?.mkdirs()
                    FileOutputStream(destFile).use { it.write(bytes) }
                } else {
                    // Descarga normal para archivos grandes
                    val source = body.source()
                    destFile.parentFile?.mkdirs()
                    
                    var bytesReadTotal = 0L
                    val buffer = ByteArray(256 * 1024)
                    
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
                }
                
                // Ya NO validamos si es un ZIP. Si el tamaño coincide, es válido.
                if (contentLength > 0 && destFile.length() < contentLength) {
                   destFile.delete()
                   throw Exception("Descarga incompleta.")
                }
            }
        } catch (e: Exception) {
            if (destFile.exists()) destFile.delete()
            throw e
        }
    }
}
