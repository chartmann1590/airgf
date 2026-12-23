package com.airgf.app.llm

import android.content.Context
import com.airgf.app.domain.model.Message as DomainMessage
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import android.util.Log
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@Singleton
class LlmEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val imageDescriptionService: ImageDescriptionService,
) {
    @Volatile
    private var engine: Engine? = null

    // Chat, calls and the proactive-message worker can all ask for the
    // engine at once. Without this, a second initialize() released the
    // engine the first had just made Ready, and the next createSession()
    // crashed with "Engine not initialized".
    private val initMutex = Mutex()
    private val engineLock = Any()

    private val _state = MutableStateFlow<LlmState>(LlmState.Uninitialized)
    val state: StateFlow<LlmState> = _state.asStateFlow()

    sealed class LlmState {
        data object Uninitialized : LlmState()
        data object Loading : LlmState()
        data object Ready : LlmState()
        data class Error(val message: String) : LlmState()
    }

    suspend fun initialize(modelPath: String) = initMutex.withLock {
        if (_state.value is LlmState.Ready && engine != null) return@withLock

        _state.value = LlmState.Loading
        withContext(Dispatchers.IO) {
            releaseInternal()
            clearCachesIfRuntimeChanged()
            // First pass as-is, then one automatic recovery pass with the
            // compiled-model caches cleared. A stale or incompatible cache
            // used to poison every later attempt because nothing ever
            // invalidated it.
            if (tryBackends(modelPath)) return@withContext
            clearCompiledCaches()
            if (tryBackends(modelPath)) return@withContext
            _state.value = LlmState.Error(
                "The AI model couldn't start on this device. " +
                    "Downloading it again fixes a damaged model file; if that " +
                    "doesn't help, this device may not be able to run the model.",
            )
        }
    }

    private fun tryBackends(modelPath: String): Boolean {
        // Each backend gets its own cache directory so one backend's
        // compiled output can't poison the other.
        val backends = listOf("cpu" to Backend.CPU(), "gpu" to Backend.GPU())
        for ((name, backend) in backends) {
            try {
                val cacheDir = File(context.cacheDir, "litert-$name").apply { mkdirs() }
                val startedAt = System.currentTimeMillis()
                // Text-only on purpose: photos go through ML Kit image
                // description and enter the chat as text, so loading the
                // Gemma vision/audio encoders would only add failure
                // surface. CPU first for reliability (Mali odml.rope is
                // unproven); GPU stays as the fallback attempt.
                val newEngine = Engine(
                    EngineConfig(
                        modelPath = modelPath,
                        backend = backend,
                        maxNumTokens = 4096,
                        cacheDir = cacheDir.path,
                    ),
                )
                newEngine.initialize()
                synchronized(engineLock) { engine = newEngine }
                _state.value = LlmState.Ready
                Log.i(
                    "LlmEngine",
                    "Engine Ready on $name backend in " +
                        "${System.currentTimeMillis() - startedAt} ms " +
                        "(LiteRT-LM $RUNTIME_VERSION, model=${File(modelPath).name})",
                )
                return true
            } catch (e: Throwable) {
                // Raw native errors belong in the log, never on screen.
                Log.w("LlmEngine", "Engine creation failed on $name backend", e)
            }
        }
        return false
    }

    private fun clearCachesIfRuntimeChanged() {
        val prefs = context.getSharedPreferences("litert-runtime", Context.MODE_PRIVATE)
        if (prefs.getString("version", null) != RUNTIME_VERSION) {
            // Compiled-program caches from another runtime can poison
            // engine creation across an upgrade; start clean.
            clearCompiledCaches()
            prefs.edit().putString("version", RUNTIME_VERSION).apply()
        }
    }

    fun clearCompiledCaches() {
        listOf("litert-cpu", "litert-gpu").forEach {
            File(context.cacheDir, it).deleteRecursively()
        }
    }

    private val activeSessions = ConcurrentHashMap<String, LlmSession>()

    // Native conversation setup can take seconds, so it never runs on the
    // main thread (that was an ANR source).
    suspend fun createSession(systemPrompt: String, history: List<DomainMessage>): LlmSession =
        withContext(Dispatchers.IO) { createSessionInternal(systemPrompt, history) }

    private fun createSessionInternal(systemPrompt: String, history: List<DomainMessage>): LlmSession {
        if (_state.value !is LlmState.Ready) {
            throw IllegalStateException("Engine is not ready")
        }
        val activeEngine = engine ?: throw IllegalStateException("Engine not initialized")

        val initialMessages = history.map { message ->
            val content = when {
                message.imagePath != null && message.isUser -> {
                    val desc = message.imageDescription ?: "a photo"
                    val text = message.content.ifBlank { "" }
                    "[shared an image: $desc]${if (text.isNotBlank()) "\n$text" else ""}"
                }
                message.imagePath != null && !message.isUser && message.imageDescription != null -> {
                    "${message.content}\n(sent an image: ${message.imageDescription})"
                }
                else -> message.content
            }
            if (message.isUser) {
                Message.user(content)
            } else {
                Message.model(content)
            }
        }

        val conversation = synchronized(engineLock) {
            if (engine !== activeEngine) {
                throw IllegalStateException("Engine was released")
            }
            activeEngine.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(systemPrompt),
                    initialMessages = initialMessages,
                    samplerConfig = SamplerConfig(
                        topK = 40,
                        topP = 0.95,
                        temperature = 0.85,
                    ),
                ),
            )
        }
        val sessionId = UUID.randomUUID().toString()
        val session = LlmSession(conversation, imageDescriptionService) { activeSessions.remove(sessionId) }
        activeSessions[sessionId] = session
        return session
    }

    fun release() {
        releaseInternal()
        _state.value = LlmState.Uninitialized
    }

    private fun releaseInternal() {
        activeSessions.values.toList().forEach { it.close() }
        activeSessions.clear()
        synchronized(engineLock) {
            engine?.close()
            engine = null
        }
    }
    companion object {
        // Keep in sync with litertlm-android in gradle/libs.versions.toml.
        const val RUNTIME_VERSION = "0.21.0"
    }
}
