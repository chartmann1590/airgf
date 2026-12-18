package com.airgf.app.presentation.chat

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.airgf.app.ads.ConsentManager
import com.airgf.app.core.util.ImageStorageUtil
import com.airgf.app.data.model.DownloadState
import com.airgf.app.data.repository.AiReportRepository
import com.airgf.app.domain.model.GfProfile
import com.airgf.app.domain.model.Message
import com.airgf.app.domain.model.UserProfile
import com.airgf.app.domain.repository.ChatRepository
import com.airgf.app.domain.repository.GfConfigRepository
import com.airgf.app.domain.repository.ModelRepository
import com.airgf.app.domain.repository.SubscriptionRepository
import com.airgf.app.domain.repository.UserRepository
import com.airgf.app.animation.CharacterAnimationController
import com.airgf.app.domain.model.EmotionState
import com.airgf.app.domain.usecase.BuildSystemPromptUseCase
import com.airgf.app.domain.usecase.GetEffectiveSpicyModeUseCase
import com.airgf.app.domain.usecase.SendMessageEvent
import com.airgf.app.domain.usecase.SendMessageUseCase
import com.airgf.app.domain.usecase.RetrieveMemoriesUseCase
import com.airgf.app.llm.LlmEngine
import com.airgf.app.llm.LlmSession
import com.airgf.app.tts.LipSyncBridge
import com.airgf.app.speech.SpeechRecognizerManager
import com.airgf.app.speech.mergeVoiceTranscript
import com.airgf.app.speech.voiceInputPrefix
import com.airgf.app.tts.TtsManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class VoiceInputPhase { Idle, Listening, Processing }

/** A voice problem worth keeping on screen until the user deals with it. */
data class VoiceNotice(
    val message: String,
    val offerAppSettings: Boolean = false,
)

data class ChatUiState(
    val messages: List<Message> = emptyList(),
    val streamingText: String = "",
    val isGenerating: Boolean = false,
    val isGeneratingImage: Boolean = false,
    val inputText: String = "",
    val gfProfile: GfProfile? = null,
    val userProfile: UserProfile? = null,
    val llmState: LlmEngine.LlmState = LlmEngine.LlmState.Uninitialized,
    val isInitializing: Boolean = false,
    val error: String? = null,
    val ttsEnabled: Boolean = true,
    val isSpeaking: Boolean = false,
    val pendingImageUri: Uri? = null,
    val pendingImageBitmap: Bitmap? = null,
    val pendingImagePath: String? = null,
    val showAttachmentOptions: Boolean = false,
    val spicyModeActive: Boolean = false,
    val isSubscribed: Boolean = false,
    val modelMissing: Boolean = false,
    val modelDownloadPercent: Int? = null,
    val voicePhase: VoiceInputPhase = VoiceInputPhase.Idle,
    /** Live transcript while the mic is open; also mirrored into [inputText]. */
    val voicePartial: String = "",
    /** Microphone level in dB, for the listening indicator. */
    val voiceLevel: Float = 0f,
    val voiceNotice: VoiceNotice? = null,
)

@HiltViewModel
class ChatViewModel @Inject constructor(
    private val chatRepository: ChatRepository,
    private val gfConfigRepository: GfConfigRepository,
    private val userRepository: UserRepository,
    private val modelRepository: ModelRepository,
    private val llmEngine: LlmEngine,
    private val buildSystemPromptUseCase: BuildSystemPromptUseCase,
    private val sendMessageUseCase: SendMessageUseCase,
    private val ttsManager: TtsManager,
    private val lipSyncBridge: LipSyncBridge,
    private val animationController: CharacterAnimationController,
    private val imageStorageUtil: ImageStorageUtil,
    private val retrieveMemoriesUseCase: RetrieveMemoriesUseCase,
    private val aiReportRepository: AiReportRepository,
    private val subscriptionRepository: SubscriptionRepository,
    private val getEffectiveSpicyModeUseCase: GetEffectiveSpicyModeUseCase,
    private val consentManager: ConsentManager,
    private val speechRecognizerManager: SpeechRecognizerManager,
) : ViewModel() {

    val canRequestAds: Boolean get() = consentManager.canRequestAds

    private val _state = MutableStateFlow(ChatUiState())
    val state: StateFlow<ChatUiState> = _state.asStateFlow()

    private var conversationId: Long = 0
    private var session: LlmSession? = null
    private var sendJob: Job? = null
    private var visemeJob: Job? = null
    private var hasObservedProfileState = false
    // Text already in the composer when the mic opened. Dictation appends
    // to it, and cancelling puts exactly this back.
    private var voicePrefix = ""

    init {
        viewModelScope.launch {
            _state.update { it.copy(isInitializing = true) }
            try {
                conversationId = chatRepository.getOrCreateConversation()

                launch {
                    chatRepository.getMessagesFlow(conversationId).collect { messages ->
                        _state.update { current -> current.copy(messages = messages) }
                    }
                }

                launch {
                    getEffectiveSpicyModeUseCase.flow().collect { active ->
                        _state.update { current -> current.copy(spicyModeActive = active) }
                    }
                }

                launch {
                    subscriptionRepository.isSubscribedFlow().collect { subscribed ->
                        _state.update { current -> current.copy(isSubscribed = subscribed) }
                    }
                }

                launch {
                    combine(
                        gfConfigRepository.getProfileFlow(),
                        userRepository.getProfileFlow(),
                    ) { gfProfile, userProfile ->
                        gfProfile to userProfile
                    }.collect { (gfProfile, userProfile) ->
                        val previous = _state.value
                        _state.update {
                            it.copy(
                                gfProfile = gfProfile,
                                userProfile = userProfile,
                            )
                        }
                        gfProfile?.let { profile ->
                            ttsManager.setPresentation(profile.presentation)
                            ttsManager.setAvatar(profile.visualTemplate)
                            ttsManager.setVoice(profile.voiceOption)
                        }
                        val shouldRefreshSession = hasObservedProfileState &&
                            (previous.gfProfile != gfProfile || previous.userProfile != userProfile)
                        hasObservedProfileState = true
                        if (shouldRefreshSession) {
                            sendJob?.cancel()
                            recreateSession()
                        }
                    }
                }

                launch {
                    llmEngine.state.collect { llmState ->
                        _state.update { it.copy(llmState = llmState) }
                    }
                }

                launch {
                    userRepository.ttsEnabledFlow().collect { enabled ->
                        _state.update { it.copy(ttsEnabled = enabled) }
                    }
                }

                launch {
                    userRepository.speechSpeedFlow().collect { speed ->
                        ttsManager.setSpeechSpeed(speed)
                    }
                }

                launch {
                    ttsManager.isSpeaking.collect { speaking ->
                        _state.update { it.copy(isSpeaking = speaking) }
                    }
                }

                ttsManager.ensureInitialized()
                initializeLlm()
            } catch (e: Throwable) {
                _state.update {
                    it.copy(
                        error = e.message ?: "Failed to load chat",
                        isInitializing = false,
                    )
                }
            }
        }
    }

    fun onInputChange(text: String) {
        _state.update { it.copy(inputText = text) }
    }

    fun onImagePicked(uri: Uri) {
        viewModelScope.launch {
            val saved = imageStorageUtil.savePickedImageFromUri(uri) ?: return@launch
            val bitmap = imageStorageUtil.loadImageBitmap(saved.path)
            _state.update {
                it.copy(
                    pendingImageUri = uri,
                    pendingImageBitmap = bitmap,
                    pendingImagePath = saved.path,
                    showAttachmentOptions = false,
                )
            }
        }
    }

    fun onCameraCaptured(uri: Uri) {
        viewModelScope.launch {
            val saved = imageStorageUtil.savePickedImageFromUri(uri) ?: return@launch
            val bitmap = imageStorageUtil.loadImageBitmap(saved.path)
            _state.update {
                it.copy(
                    pendingImageUri = uri,
                    pendingImageBitmap = bitmap,
                    pendingImagePath = saved.path,
                    showAttachmentOptions = false,
                )
            }
        }
    }

    fun clearPendingImage() {
        _state.update {
            it.copy(pendingImageUri = null, pendingImageBitmap = null, pendingImagePath = null)
        }
    }

    fun toggleAttachmentOptions() {
        _state.update { it.copy(showAttachmentOptions = !it.showAttachmentOptions) }
    }

    fun dismissAttachmentOptions() {
        _state.update { it.copy(showAttachmentOptions = false) }
    }

    fun sendMessage() {
        sendMessage(textOverride = null)
    }

    private fun sendMessage(textOverride: String?) {
        val current = _state.value
        val text = textOverride?.trim() ?: current.inputText.trim()
        if ((text.isEmpty() && current.pendingImageUri == null) || current.isGenerating) return
        if (current.llmState !is LlmEngine.LlmState.Ready) {
            // The banner above the chat already explains the state and
            // offers the fix; don't loop a toast on every tap.
            return
        }

        val pendingBitmap = current.pendingImageBitmap
        val pendingPath = current.pendingImagePath

        _state.update {
            it.copy(
                inputText = "",
                isGenerating = true,
                streamingText = "",
                error = null,
                pendingImageUri = null,
                pendingImageBitmap = null,
                pendingImagePath = null,
                voicePhase = VoiceInputPhase.Idle,
                voicePartial = "",
                voiceLevel = 0f,
            )
        }

        ttsManager.stop()
        speechRecognizerManager.cancelListening()

        sendJob?.cancel()
        sendJob = viewModelScope.launch {
            recreateSession(text)
            val activeSession = session ?: run {
                _state.update { it.copy(error = "Chat session not ready", isGenerating = false) }
                return@launch
            }
            val messageText = if (text.isEmpty() && pendingPath != null) "Look at this" else text
            sendMessageUseCase(
                session = activeSession,
                conversationId = conversationId,
                text = messageText,
                imagePath = pendingPath,
                imageBitmap = pendingBitmap,
            ).collect { event ->
                when (event) {
                    is SendMessageEvent.Streaming -> {
                        _state.update { it.copy(streamingText = event.text) }
                    }
                    is SendMessageEvent.GeneratingImage -> {
                        _state.update { it.copy(isGeneratingImage = true, streamingText = event.textSoFar) }
                    }
                    is SendMessageEvent.Complete -> {
                        animationController.setEmotion(
                            event.message.emotion ?: EmotionState.NEUTRAL,
                        )
                        _state.update {
                            it.copy(isGenerating = false, isGeneratingImage = false, streamingText = "")
                        }
                        if (_state.value.ttsEnabled) {
                            speakMessage(event.message.content)
                        }
                    }
                    is SendMessageEvent.Error -> {
                        _state.update {
                            it.copy(
                                isGenerating = false,
                                isGeneratingImage = false,
                                streamingText = "",
                                error = event.message,
                            )
                        }
                    }
                }
            }
        }
    }

    fun requestImage() {
        val current = _state.value
        if (current.isGenerating) return
        sendMessage(textOverride = "Send me a picture of yourself")
    }

    fun toggleSpicyMode() {
        val gf = _state.value.gfProfile ?: return
        val enabling = !gf.spicyModeEnabled && com.airgf.app.core.FeatureFlags.ROMANCE_MODE_ENABLED
        viewModelScope.launch {
            if (enabling && !subscriptionRepository.isSubscribed()) {
                return@launch
                return@launch
            }
            val updated = gf.copy(spicyModeEnabled = enabling)
            gfConfigRepository.saveProfile(updated)
            _state.update { it.copy(gfProfile = updated) }
            recreateSession()
        }
    }

    fun toggleTtsEnabled() {
        viewModelScope.launch {
            val enabled = !_state.value.ttsEnabled
            userRepository.setTtsEnabled(enabled)
            if (!enabled) {
                ttsManager.stop()
                animationController.setMouthShape(LipSyncBridge.MouthShape.CLOSED)
            }
        }
    }

    fun stopSpeaking() {
        ttsManager.stop()
        animationController.setMouthShape(LipSyncBridge.MouthShape.CLOSED)
    }

    fun retryLlmInit() {
        viewModelScope.launch { initializeLlm(force = true) }
    }

    /** Deletes the model, downloads a verified copy, then starts the engine. */
    fun redownloadModel() {
        if (_state.value.modelDownloadPercent != null) return
        viewModelScope.launch {
            if (!modelRepository.isNetworkAvailable()) {
                _state.update { it.copy(error = "No connection. Connect to Wi-Fi and try the download again.") }
                return@launch
            }
            llmEngine.release()
            llmEngine.clearCompiledCaches()
            modelRepository.clearModel()
            _state.update { it.copy(modelDownloadPercent = 0, modelMissing = false, error = null) }
            var completed = false
            modelRepository.downloadModel().collect { download ->
                when (download) {
                    is DownloadState.Progress -> _state.update {
                        it.copy(modelDownloadPercent = (download.percent * 100f).toInt().coerceIn(0, 100))
                    }
                    is DownloadState.Complete -> completed = true
                    is DownloadState.Error -> _state.update {
                        it.copy(modelDownloadPercent = null, modelMissing = true, error = download.message)
                    }
                    is DownloadState.Idle -> Unit
                }
            }
            if (completed) {
                _state.update { it.copy(modelDownloadPercent = null) }
                initializeLlm(force = true)
            }
        }
    }


    // ---------------------------------------------------------------- voice

    /**
     * Opens the mic for dictation. The caller has already secured
     * RECORD_AUDIO; everything after that — recognizer choice, partials,
     * errors — lives here and in [SpeechRecognizerManager].
     *
     * The transcript lands in the composer as it arrives and stays there to
     * edit. Nothing sends itself.
     */
    fun startVoiceInput() {
        if (_state.value.voicePhase != VoiceInputPhase.Idle) return
        if (!speechRecognizerManager.isAvailable()) {
            _state.update {
                it.copy(
                    voiceNotice = VoiceNotice(
                        "Speech recognition isn't available on this device, so the mic can't work here. " +
                            "You can still type, and replies can still be read aloud.",
                    ),
                )
            }
            return
        }
        // She shouldn't talk over the user, and the mic shouldn't transcribe her.
        stopSpeaking()
        voicePrefix = voiceInputPrefix(_state.value.inputText)
        _state.update {
            it.copy(
                voicePhase = VoiceInputPhase.Listening,
                voicePartial = "",
                voiceLevel = 0f,
                voiceNotice = null,
                error = null,
            )
        }
        speechRecognizerManager.startListening(
            onReady = {},
            onBeginning = {},
            onEnd = {
                _state.update {
                    if (it.voicePhase == VoiceInputPhase.Listening) {
                        it.copy(voicePhase = VoiceInputPhase.Processing, voiceLevel = 0f)
                    } else {
                        it
                    }
                }
            },
            onResult = { transcript ->
                _state.update {
                    it.copy(
                        voicePhase = VoiceInputPhase.Idle,
                        voicePartial = "",
                        voiceLevel = 0f,
                        inputText = mergeVoiceTranscript(voicePrefix, transcript),
                    )
                }
            },
            onError = { error ->
                val partial = _state.value.voicePartial
                _state.update {
                    it.copy(
                        voicePhase = VoiceInputPhase.Idle,
                        voicePartial = "",
                        voiceLevel = 0f,
                        // Words the recognizer did hear are worth more than a
                        // clean error. Keep them in the composer to edit.
                        inputText = if (partial.isBlank()) it.inputText else mergeVoiceTranscript(voicePrefix, partial),
                        error = if (partial.isNotBlank() || !error.recoverable) null else error.message,
                        voiceNotice = if (error.recoverable) {
                            null
                        } else {
                            VoiceNotice(
                                message = error.message,
                                offerAppSettings = error.code == android.speech.SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
                            )
                        },
                    )
                }
            },
            onPartial = { partial ->
                _state.update {
                    if (it.voicePhase == VoiceInputPhase.Idle) {
                        it
                    } else {
                        it.copy(
                            voicePartial = partial,
                            inputText = mergeVoiceTranscript(voicePrefix, partial),
                        )
                    }
                }
            },
            onLevel = { level ->
                _state.update {
                    if (it.voicePhase == VoiceInputPhase.Listening) it.copy(voiceLevel = level) else it
                }
            },
        )
    }

    /** Done talking: finish with what's been heard and keep the transcript. */
    fun finishVoiceInput() {
        if (_state.value.voicePhase != VoiceInputPhase.Listening) return
        _state.update { it.copy(voicePhase = VoiceInputPhase.Processing, voiceLevel = 0f) }
        speechRecognizerManager.stopListening()
    }

    /** Throws the dictation away and restores the composer as it was. */
    fun cancelVoiceInput() {
        if (_state.value.voicePhase == VoiceInputPhase.Idle) return
        speechRecognizerManager.cancelListening()
        _state.update {
            it.copy(
                voicePhase = VoiceInputPhase.Idle,
                voicePartial = "",
                voiceLevel = 0f,
                inputText = voicePrefix.trimEnd(),
            )
        }
    }

    fun onVoicePermissionDenied() {
        _state.update {
            it.copy(
                voicePhase = VoiceInputPhase.Idle,
                voiceNotice = VoiceNotice(
                    message = "The microphone is off for Amoura, so voice input can't listen. " +
                        "Turn it on in Android settings, or keep typing.",
                    offerAppSettings = true,
                ),
            )
        }
    }

    fun dismissVoiceNotice() {
        _state.update { it.copy(voiceNotice = null) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    fun reportMessage(message: Message, reason: String = "Offensive or unsafe") {
        if (message.isUser) return
        viewModelScope.launch {
            val context = _state.value.messages
                .takeWhile { it.id != message.id }
                .takeLast(2)
                .joinToString("\n") { if (it.isUser) "User: ${it.content}" else "AI: ${it.content}" }
            val delivered = aiReportRepository.report(message, reason, context.ifBlank { null })
            _state.update {
                it.copy(error = if (delivered) "Report sent. Thank you." else "Report saved and will remain on this device until reporting is configured.")
            }
        }
    }

    private suspend fun initializeLlm(force: Boolean = false) {
        val llmState = llmEngine.state.value
        if (!force && (llmState is LlmEngine.LlmState.Ready || llmState is LlmEngine.LlmState.Loading)) {
            if (llmState is LlmEngine.LlmState.Ready && session == null) {
                recreateSession()
            }
            _state.update { it.copy(isInitializing = false) }
            return
        }

        val modelPath = modelRepository.getModelPath()
        if (modelPath == null) {
            // Missing or damaged (failed size validation). The banner
            // offers the download right here; no dead end.
            _state.update { it.copy(isInitializing = false, modelMissing = true) }
            return
        }
        _state.update { it.copy(modelMissing = false) }

        _state.update { it.copy(isInitializing = true, error = null) }
        llmEngine.initialize(modelPath)
        _state.update { it.copy(isInitializing = false) }

        if (llmEngine.state.value is LlmEngine.LlmState.Ready) {
            recreateSession()
        }
    }

    private suspend fun recreateSession(memoryQuery: String = "") {
        runCatching { session?.close() }
        session = null

        if (llmEngine.state.value !is LlmEngine.LlmState.Ready) return

        try {
            val memories = retrieveMemoriesUseCase(memoryQuery)
            val systemPrompt = buildSystemPromptUseCase(memories)
            val history = chatRepository.getRecentMessages(HISTORY_LIMIT)
                .sortedBy { it.timestamp }
            session = llmEngine.createSession(systemPrompt, history)
        } catch (e: Exception) {
            _state.update { it.copy(error = e.message ?: "Failed to create chat session") }
        }
    }

    override fun onCleared() {
        sendJob?.cancel()
        visemeJob?.cancel()
        speechRecognizerManager.cancelListening()
        ttsManager.stop()
        runCatching { session?.close() }
        session = null
        super.onCleared()
    }

    private fun speakMessage(text: String) {
        ttsManager.speak(
            text = text,
            onWordStart = { word ->
                visemeJob?.cancel()
                visemeJob = viewModelScope.launch {
                    lipSyncBridge.animateWord(word, animationController::setMouthShape)
                }
            },
            onDone = {
                animationController.setMouthShape(LipSyncBridge.MouthShape.CLOSED)
            },
        )
    }

    companion object {
        private const val HISTORY_LIMIT = 20
    }
}
