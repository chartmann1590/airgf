package com.airgf.app.tts

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.util.Log
import com.airgf.app.domain.model.CompanionPresentation
import com.airgf.app.domain.model.VisualTemplate
import com.airgf.app.domain.model.VoiceOption
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TtsManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private var tts: TextToSpeech? = null
    private var initStarted = false
    // A reply asked for while the engine is still starting. It used to be
    // dropped on the floor — and onDone never fired, which left a call
    // stuck on "Speaking..." forever.
    private var pendingSpeak: (() -> Unit)? = null
    private var pendingSpeakOnDone: (() -> Unit)? = null
    private var pendingVoiceOption: VoiceOption? = null
    private var currentVoiceOption: VoiceOption = VoiceOption.SOFT
    private var presentation: CompanionPresentation = CompanionPresentation.FEMININE
    private var preferredLocaleTags: List<String> = listOf(Locale.US.toLanguageTag())
    private var speechSpeed = 1.0f

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    fun ensureInitialized() {
        if (initStarted) return
        initStarted = true

        tts = TextToSpeech(context) { status ->
            if (status != TextToSpeech.SUCCESS) {
                Log.w(TAG, "Text-to-speech engine failed to start (status $status)")
                _isReady.value = false
                // Let the next request try a fresh engine instead of
                // remembering one failure for the whole session.
                initStarted = false
                tts = null
                pendingSpeak = null
                pendingSpeakOnDone?.invoke()
                pendingSpeakOnDone = null
                return@TextToSpeech
            }
            tts?.language = Locale.US
            _isReady.value = true
            Log.i(TAG, "Text-to-speech ready, engine=${tts?.defaultEngine}")
            pendingVoiceOption?.let { option ->
                applyVoice(option)
                pendingVoiceOption = null
            }
            val queued = pendingSpeak
            pendingSpeak = null
            pendingSpeakOnDone = null
            queued?.invoke()
        }
    }

    fun setVoice(voiceOption: VoiceOption) {
        currentVoiceOption = voiceOption
        if (!_isReady.value) {
            pendingVoiceOption = voiceOption
            return
        }
        applyVoice(voiceOption)
    }

    fun setPresentation(value: CompanionPresentation) {
        presentation = value
        if (_isReady.value) applyVoice(currentVoiceOption)
    }

    fun setAvatar(template: VisualTemplate) {
        preferredLocaleTags = template.preferredVoiceLocaleTags
        if (_isReady.value) applyVoice(currentVoiceOption)
    }

    fun setSpeechSpeed(speed: Float) {
        speechSpeed = speed.coerceIn(MIN_SPEECH_RATE, MAX_SPEECH_RATE)
        tts?.setSpeechRate(speechSpeed)
    }

    /**
     * Speaks [text], queueing it if the engine is still starting.
     *
     * [onDone] always fires exactly once — when speech finishes, and also
     * when it can't happen at all (no engine, empty text, the engine
     * rejecting the request). Callers drive real state off it, so a silent
     * return here is a stuck screen there. The one exception is [stop]:
     * whoever interrupted already decided what happens next.
     */
    fun speak(
        text: String,
        onWordStart: (word: String) -> Unit,
        onDone: () -> Unit = {},
    ) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            onDone()
            return
        }
        ensureInitialized()
        if (!_isReady.value) {
            if (tts == null) {
                onDone()
                return
            }
            // Only the newest reply matters; release the one it replaces.
            pendingSpeakOnDone?.invoke()
            pendingSpeak = { speakNow(trimmed, onWordStart, onDone) }
            pendingSpeakOnDone = onDone
            return
        }
        speakNow(trimmed, onWordStart, onDone)
    }

    private fun speakNow(text: String, onWordStart: (String) -> Unit, onDone: () -> Unit) {
        val engine = tts
        if (engine == null || !_isReady.value) {
            onDone()
            return
        }
        val chunks = chunkForSpeech(text, TextToSpeech.getMaxSpeechInputLength())
        if (chunks.isEmpty()) {
            onDone()
            return
        }
        val chunksById = chunks.associateBy { UUID.randomUUID().toString() }
        // associateBy keeps insertion order, so the last key is the last chunk.
        val lastId = chunksById.keys.last()
        engine.setOnUtteranceProgressListener(
            TtsTimingListener(
                chunksByUtteranceId = chunksById,
                lastUtteranceId = lastId,
                onStart = {
                    _isSpeaking.value = true
                    Log.i(TAG, "Speaking ${text.length} chars in ${chunks.size} chunk(s)")
                },
                onWordStart = onWordStart,
                onDone = {
                    _isSpeaking.value = false
                    Log.i(TAG, "Finished speaking")
                    onDone()
                },
                onError = {
                    _isSpeaking.value = false
                    Log.w(TAG, "Speech failed partway through")
                    onDone()
                },
                onStopped = { _isSpeaking.value = false },
            ),
        )

        var accepted = false
        chunksById.entries.forEachIndexed { index, (utteranceId, chunk) ->
            val params = Bundle().apply {
                putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
            }
            val result = engine.speak(
                chunk,
                if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD,
                params,
                utteranceId,
            )
            if (result == TextToSpeech.SUCCESS) accepted = true
        }
        if (!accepted) {
            Log.w(TAG, "Engine rejected the speech request")
            _isSpeaking.value = false
            onDone()
        }
    }

    fun previewVoice(voiceOption: VoiceOption, sampleText: String = PREVIEW_TEXT) {
        setVoice(voiceOption)
        speak(text = sampleText, onWordStart = {})
    }

    fun stop() {
        // A reply still waiting on engine startup counts as interrupted too.
        pendingSpeak = null
        pendingSpeakOnDone = null
        tts?.stop()
        _isSpeaking.value = false
    }

    fun shutdown() {
        tts?.shutdown()
        tts = null
        initStarted = false
        _isReady.value = false
        _isSpeaking.value = false
        pendingVoiceOption = null
        pendingSpeak = null
        pendingSpeakOnDone = null
    }

    private fun applyVoice(voiceOption: VoiceOption) {
        val engine = tts ?: return
        val voices = engine.voices
            ?.filter { voice -> !voice.isNetworkConnectionRequired }
            .orEmpty()

        val selected = selectVoice(voices, voiceOption)
            ?: voices.firstOrNull { it.locale.language == Locale.US.language }
            ?: voices.firstOrNull()
        selected?.let {
            engine.language = it.locale
            engine.voice = it
            Log.i(
                TAG,
                "Selected offline voice=${it.name} locale=${it.locale.toLanguageTag()} quality=${it.quality}",
            )
        }

        val presentationPitch = when (presentation) {
            CompanionPresentation.FEMININE -> 1.03f
            CompanionPresentation.MASCULINE -> 0.96f
            CompanionPresentation.NEUTRAL -> 1.0f
        }
        val stylePitch = when (voiceOption) {
            VoiceOption.SOFT -> 1.01f
            VoiceOption.ENERGETIC -> 1.04f
            VoiceOption.MATURE -> 0.98f
            VoiceOption.BREATHY -> 0.99f
        }
        engine.setPitch((presentationPitch * stylePitch).coerceIn(0.9f, 1.1f))
        engine.setSpeechRate(speechSpeed)
    }

    private fun selectVoice(voices: List<Voice>, option: VoiceOption): Voice? {
        if (voices.isEmpty()) return null

        return voices.maxByOrNull { voice -> scoreVoice(voice, option) }
    }

    private fun scoreVoice(voice: Voice, option: VoiceOption): Int {
        val name = buildString {
            append(voice.name.lowercase())
            append(' ')
            append(voice.features.joinToString(" ").lowercase())
        }
        var score = voice.quality * 2

        val localeIndex = preferredLocaleTags.indexOfFirst { preferred ->
            voice.locale.toLanguageTag().equals(preferred, ignoreCase = true)
        }
        score += when (localeIndex) {
            0 -> 1_000
            1 -> 700
            else -> if (voice.locale.language == "en") 250 else -500
        }
        score += (500 - voice.latency).coerceAtLeast(0)

        val soundsFeminine = name.contains("female") || name.contains("-f") || name.endsWith("f")
        val soundsMasculine = name.contains("male") || name.contains("-m") || name.endsWith("m")
        score += when (presentation) {
            CompanionPresentation.FEMININE -> if (soundsFeminine) 40 else if (soundsMasculine) -40 else 0
            CompanionPresentation.MASCULINE -> if (soundsMasculine) 40 else if (soundsFeminine) -40 else 0
            CompanionPresentation.NEUTRAL -> 0
        }

        when (option) {
            VoiceOption.SOFT -> {
                if (soundsFeminine) score += 20
                if (name.contains("soft") || name.contains("gentle")) score += 15
            }
            VoiceOption.ENERGETIC -> {
                if (name.contains("bright") || name.contains("b")) score += 15
            }
            VoiceOption.MATURE -> {
                if (name.contains("warm") || name.contains("d") || name.contains("m")) score += 15
                if (soundsMasculine) score += 10
            }
            VoiceOption.BREATHY -> {
                if (name.contains("soft") || name.contains("calm")) score += 15
            }
        }

        return score
    }

    companion object {
        private const val TAG = "AirGfTts"
        private const val PREVIEW_TEXT = "Hi, I'm so happy to meet you!"
        const val MIN_SPEECH_RATE = 0.7f
        const val MAX_SPEECH_RATE = 1.3f
    }
}
