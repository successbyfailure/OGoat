package com.mks.ogoat

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import io.ktor.client.*
import io.ktor.client.engine.okhttp.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.serialization.kotlinx.json.*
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
    private val client = HttpClient(OkHttp) {
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true })
        }
    }

    suspend fun checkForUpdates(currentVersion: String): GitHubRelease? = withContext(Dispatchers.IO) {
        try {
            val response = client.get(repoUrl)
            val release = response.bodyAsText().let { Json { ignoreUnknownKeys = true }.decodeFromString<GitHubRelease>(it) }
            
            // Compara v0.1.1 con v0.2.0 por ejemplo
            if (isNewer(release.tag_name, currentVersion)) {
                return@withContext release
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        null
    }

    private fun isNewer(latest: String, current: String): Boolean {
        val l = latest.replace("v", "").split(".").map { it.toIntOrNull() ?: 0 }
        val c = current.replace("v", "").split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until minOf(l.size, c.size)) {
            if (l[i] > c[i]) return true
            if (l[i] < c[i]) return false
        }
        return l.size > c.size
    }

    suspend fun downloadAndInstall(release: GitHubRelease, onProgress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        val asset = release.assets.find { it.name.endsWith(".apk") } ?: return@withContext
        val destFile = File(context.cacheDir, "update.apk")
        
        val response = client.get(asset.browser_download_url)
        val body = response.bodyAsChannel()
        val contentLength = response.contentLength() ?: 0L
        
        var bytesRead = 0L
        FileOutputStream(destFile).use { output ->
            while (!body.isClosedForRead) {
                val packet = body.readRemaining(128 * 1024)
                while (!packet.isEmpty) {
                    val bytes = packet.readBytes()
                    output.write(bytes)
                    bytesRead += bytes.size
                    if (contentLength > 0) onProgress((bytesRead * 100 / contentLength).toInt())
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
