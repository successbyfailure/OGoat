package com.mks.ogoat

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.engine.okhttp.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.utils.io.*
import io.ktor.utils.io.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

@Serializable
data class GitHubRelease(
    val tag_name: String,
    val assets: List<GitHubAsset>
)

@Serializable
data class GitHubAsset(
    val name: String,
    val browser_download_url: String
)

class UpdateManager(private val context: Context) {
    private val repoUrl = "https://api.github.com/repos/successbyfailure/ogoat/releases/latest"
    
    private val json = Json { 
        ignoreUnknownKeys = true 
    }

    private val client = HttpClient(OkHttp) {
        install(ContentNegotiation) {
            json(json)
        }
    }

    suspend fun checkForUpdates(currentVersion: String): GitHubRelease? = withContext(Dispatchers.IO) {
        try {
            val response = client.get(repoUrl)
            if (response.status == HttpStatusCode.OK) {
                val release = response.body<GitHubRelease>()
                if (isNewer(release.tag_name, currentVersion)) {
                    return@withContext release
                }
            }
        } catch (ignore: Exception) {
        }
        null
    }

    private fun isNewer(latest: String, current: String): Boolean {
        // Limpiar versiones de 'v' u otros caracteres y separar por puntos
        val l = latest.replace(Regex("[^0-9.]"), "").split(".").map { it.toIntOrNull() ?: 0 }
        val c = current.replace(Regex("[^0-9.]"), "").split(".").map { it.toIntOrNull() ?: 0 }
        
        val maxLen = maxOf(l.size, c.size)
        for (i in 0 until maxLen) {
            val lVal = l.getOrElse(i) { 0 }
            val cVal = c.getOrElse(i) { 0 }
            if (lVal > cVal) return true
            if (lVal < cVal) return false
        }
        return false
    }

    suspend fun downloadAndInstall(release: GitHubRelease, onProgress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        val asset = release.assets.find { it.name.endsWith(".apk") } ?: return@withContext
        val destFile = File(context.cacheDir, "update.apk")
        
        client.prepareGet(asset.browser_download_url).execute { response ->
            val channel = response.bodyAsChannel()
            val contentLength = response.contentLength() ?: 0L
            
            var bytesRead = 0L
            FileOutputStream(destFile).use { output ->
                val buffer = ByteArray(64 * 1024)
                while (!channel.isClosedForRead) {
                    val read = channel.readAvailable(buffer)
                    if (read == -1) break
                    output.write(buffer, 0, read)
                    bytesRead += read
                    if (contentLength > 0) {
                        onProgress((bytesRead * 100 / contentLength).toInt())
                    }
                }
            }
        }
        
        installApk(destFile)
    }

    private fun installApk(file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
