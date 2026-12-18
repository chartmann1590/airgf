package com.airgf.app.speech

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class SpeechRecognitionError(
    val message: String,
    val recoverable: Boolean = true,
    /** Raw [SpeechRecognizer] error code, when the failure came from it. */
    val code: Int? = null,
)

/**
 * Single speech-to-text door for the app: voice calls and chat dictation both
 * come through here.
 *
 * Prefers the on-device recognizer (API 31+) so speech stays on the phone,
 * and falls back to the standard recognizer when the device has no on-device
 * service, or when the on-device service doesn't have the language pack.
 * Partial transcripts and microphone level are reported as they arrive;
 * callers that only want the final text can ignore them.
 */
@Singleton
class SpeechRecognizerManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null

    // Incremented on every start/cancel so a late callback from a recognizer
    // we already tore down (cancel often reports ERROR_CLIENT) can't clobber
    // the state of the session that replaced it.
    private var sessionId = 0
    private var sessionFinished = true

    fun isAvailable(): Boolean =
        SpeechRecognizer.isRecognitionAvailable(context) || onDeviceAvailable()

    fun startListening(
        onReady: () -> Unit,
        onBeginning: () -> Unit,
        onEnd: () -> Unit,
        onResult: (String) -> Unit,
        onError: (SpeechRecognitionError) -> Unit,
        onPartial: (String) -> Unit = {},
        onLevel: (Float) -> Unit = {},
    ) {
        mainHandler.post {
            val session = ++sessionId
            sessionFinished = false
            startSession(
                session = session,
                preferOnDevice = true,
                callbacks = Callbacks(onReady, onBeginning, onEnd, onResult, onError, onPartial, onLevel),
            )
        }
    }

    /**
     * Asks the recognizer to finish with what it has heard so far. The final
     * result (or an error) still arrives through the session callbacks; if
     * the service never answers, a watchdog ends the session with an error
     * instead of leaving the caller waiting forever.
     */
    fun stopListening() {
        mainHandler.post {
            val session = sessionId
            val active = recognizer ?: return@post
            active.stopListening()
            scheduleWatchdog(session)
        }
    }

    fun cancelListening() {
        mainHandler.post {
            sessionId++
            sessionFinished = true
            pendingCallbacks = null
            destroyRecognizer()
        }
    }

    private data class Callbacks(
        val onReady: () -> Unit,
        val onBeginning: () -> Unit,
        val onEnd: () -> Unit,
        val onResult: (String) -> Unit,
        val onError: (SpeechRecognitionError) -> Unit,
        val onPartial: (String) -> Unit,
        val onLevel: (Float) -> Unit,
    )

    private var pendingCallbacks: Callbacks? = null

    private fun startSession(session: Int, preferOnDevice: Boolean, callbacks: Callbacks) {
        destroyRecognizer()
        pendingCallbacks = callbacks
        val useOnDevice = preferOnDevice && onDeviceAvailable()
        if (!useOnDevice && !SpeechRecognizer.isRecognitionAvailable(context)) {
            finishWithError(
                session,
                callbacks,
                SpeechRecognitionError(
                    message = "Speech recognition isn't available on this device, so the mic can't work here. " +
                        "You can still type.",
                    recoverable = false,
                ),
            )
            return
        }

        val created = runCatching {
            if (useOnDevice) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } else {
                SpeechRecognizer.createSpeechRecognizer(context)
            }
        }.getOrNull()
        if (created == null) {
            if (useOnDevice) {
                Log.w(TAG, "On-device recognizer would not start; falling back to standard")
                startSession(session, preferOnDevice = false, callbacks = callbacks)
            } else {
                finishWithError(
                    session,
                    callbacks,
                    SpeechRecognitionError(
                        message = "Speech recognition couldn't start on this device. You can still type.",
                        recoverable = false,
                    ),
                )
            }
            return
        }

        Log.i(TAG, "Listening session $session via ${if (useOnDevice) "on-device" else "standard"} recognizer")
        recognizer = created.apply {
            setRecognitionListener(
                object : RecognitionListener {
                    private fun live() = session == sessionId && !sessionFinished

                    override fun onReadyForSpeech(params: Bundle?) {
                        if (!live()) return
                        Log.i(TAG, "Ready for speech (session $session)")
                        callbacks.onReady()
                    }

                    override fun onBeginningOfSpeech() {
                        if (!live()) return
                        Log.i(TAG, "Speech began (session $session)")
                        callbacks.onBeginning()
                    }

                    override fun onRmsChanged(rmsdB: Float) {
                        if (live()) callbacks.onLevel(rmsdB)
                    }

                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEvent(eventType: Int, params: Bundle?) = Unit

                    override fun onEndOfSpeech() {
                        if (!live()) return
                        Log.i(TAG, "Speech ended (session $session)")
                        scheduleWatchdog(session)
                        callbacks.onEnd()
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        if (!live()) return
                        val text = partialResults.transcript()
                        if (text.isNotBlank()) callbacks.onPartial(text)
                    }

                    override fun onError(error: Int) {
                        if (!live()) return
                        Log.w(TAG, "Recognition error $error (session $session, onDevice=$useOnDevice)")
                        // The on-device service exists but doesn't have this
                        // language downloaded. The standard recognizer can
                        // still do the job, so switch instead of failing.
                        if (useOnDevice && error in LANGUAGE_ERRORS) {
                            startSession(session, preferOnDevice = false, callbacks = callbacks)
                            return
                        }
                        finishWithError(session, callbacks, error.toRecognitionError())
                    }

                    override fun onResults(results: Bundle?) {
                        if (!live()) return
                        val text = results.transcript()
                        // Length only — the transcript itself never goes to logcat.
                        Log.i(TAG, "Final transcript: ${text.length} chars (session $session)")
                        if (text.isBlank()) {
                            finishWithError(
                                session,
                                callbacks,
                                SpeechRecognitionError("I didn't catch that. Tap the mic and try again."),
                            )
                        } else {
                            sessionFinished = true
                            pendingCallbacks = null
                            destroyRecognizer()
                            callbacks.onResult(text)
                        }
                    }
                },
            )
            runCatching { startListening(recognitionIntent()) }
                .onFailure { failure ->
                    Log.w(TAG, "startListening threw", failure)
                    if (useOnDevice) {
                        startSession(session, preferOnDevice = false, callbacks = callbacks)
                    } else {
                        finishWithError(
                            session,
                            callbacks,
                            SpeechRecognitionError("The microphone couldn't start. Try again in a moment."),
                        )
                    }
                }
        }
    }

    private fun scheduleWatchdog(session: Int) {
        mainHandler.postDelayed(
            {
                if (session == sessionId && !sessionFinished) {
                    Log.w(TAG, "No final result; ending session $session")
                    pendingCallbacks?.let { callbacks ->
                        finishWithError(
                            session,
                            callbacks,
                            SpeechRecognitionError("I didn't catch that. Tap the mic and try again."),
                        )
                    }
                }
            },
            STOP_WATCHDOG_MILLIS,
        )
    }

    private fun finishWithError(session: Int, callbacks: Callbacks, error: SpeechRecognitionError) {
        if (session != sessionId || sessionFinished) return
        sessionFinished = true
        pendingCallbacks = null
        destroyRecognizer()
        callbacks.onError(error)
    }

    private fun onDeviceAvailable(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)

    private fun Bundle?.transcript(): String =
        this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()
            .orEmpty()
            .trim()

    private fun recognitionIntent(): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.US.toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1000L)
        }

    private fun destroyRecognizer() {
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    private fun Int.toRecognitionError(): SpeechRecognitionError =
        when (this) {
            SpeechRecognizer.ERROR_AUDIO -> SpeechRecognitionError(
                "The microphone didn't deliver any audio. Check nothing else is using it, then try again.",
                code = this,
            )
            SpeechRecognizer.ERROR_CLIENT -> SpeechRecognitionError("Voice input stopped.", code = this)
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> SpeechRecognitionError(
                "Microphone permission is off, so voice input can't listen.",
                recoverable = false,
                code = this,
            )
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
            -> SpeechRecognitionError(
                "Speech recognition needs a connection on this device and couldn't reach one. Try again when you're back online.",
                code = this,
            )
            SpeechRecognizer.ERROR_NO_MATCH,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
            -> SpeechRecognitionError("I didn't catch that. Tap the mic and try again.", code = this)
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> SpeechRecognitionError(
                "Speech recognition is busy right now. Give it a second and try again.",
                code = this,
            )
            ERROR_TOO_MANY_REQUESTS -> SpeechRecognitionError(
                "Speech recognition has had too many requests. Wait a moment and try again.",
                code = this,
            )
            ERROR_SERVER_DISCONNECTED -> SpeechRecognitionError(
                "Speech recognition disconnected. Try again.",
                code = this,
            )
            ERROR_LANGUAGE_NOT_SUPPORTED,
            ERROR_LANGUAGE_UNAVAILABLE,
            -> SpeechRecognitionError(
                "Speech recognition doesn't have US English ready on this device. " +
                    "Download it in Android's voice input settings, or keep typing.",
                recoverable = false,
                code = this,
            )
            SpeechRecognizer.ERROR_SERVER -> SpeechRecognitionError(
                "Speech recognition hit a service error. Try again.",
                code = this,
            )
            else -> SpeechRecognitionError("Voice input failed. Try again.", code = this)
        }

    private companion object {
        const val TAG = "AirGfSpeech"
        const val STOP_WATCHDOG_MILLIS = 6_000L

        // SpeechRecognizer codes added in API 33; spelled out so older
        // devices don't need the constants to exist.
        const val ERROR_TOO_MANY_REQUESTS = 10
        const val ERROR_SERVER_DISCONNECTED = 11
        const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
        const val ERROR_LANGUAGE_UNAVAILABLE = 13
        val LANGUAGE_ERRORS = setOf(ERROR_LANGUAGE_NOT_SUPPORTED, ERROR_LANGUAGE_UNAVAILABLE)
    }
}
