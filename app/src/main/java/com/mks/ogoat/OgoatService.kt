package com.mks.ogoat

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.cors.routing.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.utils.io.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class ChatMessage(val role: String, val content: String)

@Serializable
data class ChatCompletionRequest(
    val model: String,
    val messages: List<ChatMessage>,
    val stream: Boolean = false
)

@Serializable
data class ChatCompletionResponse(
    val id: String,
    val `object`: String = "chat.completion",
    val created: Long,
    val model: String,
    val choices: List<Choice>
)

@Serializable
data class Choice(
    val index: Int,
    val message: ChatMessage? = null,
    val delta: ChatMessage? = null,
    val finish_reason: String? = "stop"
)

class OgoatService : Service() {

    private val job = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.IO + job)
    private var server: NettyApplicationEngine? = null
    private lateinit var modelManager: ModelManager

    override fun onCreate() {
        super.onCreate()
        modelManager = ModelManager.getInstance(this)
        createNotificationChannel()
        startForeground(1, createNotification())
        startServer()
    }

    private fun startServer() {
        val prefs = getSharedPreferences("ogoat_prefs", Context.MODE_PRIVATE)
        
        server = embeddedServer(Netty, port = 8080) {
            install(ContentNegotiation) {
                json(Json {
                    prettyPrint = true
                    isLenient = true
                    ignoreUnknownKeys = true
                })
            }
            install(CORS) {
                anyHost()
                allowHeader(HttpHeaders.Authorization)
                allowHeader(HttpHeaders.ContentType)
            }
            
            routing {
                // Middleware de autenticación simple para compatibilidad con OpenAI
                intercept(ApplicationCallPipeline.Call) {
                    val apiKey = prefs.getString("server_api_key", "") ?: ""
                    if (apiKey.isNotEmpty() && call.request.uri.startsWith("/v1/")) {
                        val authHeader = call.request.headers[HttpHeaders.Authorization]
                        if (authHeader == null || !authHeader.startsWith("Bearer ") || authHeader.removePrefix("Bearer ") != apiKey) {
                            call.respond(HttpStatusCode.Unauthorized, mapOf("error" to "Invalid or missing API Key"))
                            return@intercept finish()
                        }
                    }
                }

                get("/") {
                    call.respondText("Ogoat Server is running")
                }
                
                get("/v1/models") {
                    val modelsDir = modelManager.getAvailableModelsDir()
                    val localModels = modelsDir.listFiles()?.map { it.name } ?: emptyList()
                    val allModels = mutableListOf<String>()
                    allModels.addAll(localModels)
                    if (modelManager.isUsingNano()) {
                        allModels.add("gemini-nano")
                    }
                    call.respond(mapOf("data" to allModels.map { mapOf("id" to it, "object" to "model") }))
                }

                post("/v1/chat/completions") {
                    val request = call.receive<ChatCompletionRequest>()
                    
                    // Manejar carga de modelo (Local o Gemini Nano)
                    if (request.model == "gemini-nano") {
                        if (!modelManager.isUsingNano()) {
                            val status = modelManager.initializeGeminiNano()
                            if (!status.isAvailable) {
                                call.respond(HttpStatusCode.ServiceUnavailable, mapOf("error" to status.message))
                                return@post
                            }
                        }
                    } else {
                        val modelFile = File(modelManager.getAvailableModelsDir(), request.model)
                        if (!modelFile.exists()) {
                            call.respond(HttpStatusCode.NotFound, mapOf("error" to "Model ${request.model} not found"))
                            return@post
                        }
                        modelManager.loadModel(modelFile.absolutePath)
                    }

                    // Formatear prompt (Plantilla simple para modelos instruct)
                    val prompt = request.messages.joinToString("\n") { 
                        if (it.role == "user") "User: ${it.content}" else "Assistant: ${it.content}"
                    } + "\nAssistant: "

                    if (request.stream) {
                        call.respondBytesWriter(contentType = ContentType.Text.EventStream) {
                            modelManager.generateResponseStreaming(prompt).collect { chunk ->
                                val data = ChatCompletionResponse(
                                    id = "chatcmpl-" + System.currentTimeMillis(),
                                    created = System.currentTimeMillis() / 1000,
                                    model = request.model,
                                    choices = listOf(Choice(0, delta = ChatMessage("assistant", chunk), finish_reason = null))
                                )
                                writeStringUtf8("data: ${Json.encodeToString(data)}\n\n")
                                flush()
                            }
                            writeStringUtf8("data: [DONE]\n\n")
                            flush()
                        }
                    } else {
                        val responseText = modelManager.generateResponse(prompt)
                        call.respond(ChatCompletionResponse(
                            id = "chatcmpl-" + System.currentTimeMillis(),
                            created = System.currentTimeMillis() / 1000,
                            model = request.model,
                            choices = listOf(Choice(0, message = ChatMessage("assistant", responseText)))
                        ))
                    }
                }
            }
        }.start(wait = false)
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            "ogoat_channel",
            "Ogoat Service Channel",
            NotificationManager.IMPORTANCE_LOW
        )
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
    }

    private fun createNotification(): Notification {
        return NotificationCompat.Builder(this, "ogoat_channel")
            .setContentTitle("Ogoat Server")
            .setContentText("Servidor OpenAI compatible en el puerto 8080")
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setOngoing(true)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        server?.stop(1000, 2000)
        job.cancel()
        super.onDestroy()
    }
}
