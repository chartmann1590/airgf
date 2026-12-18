package com.airgf.app.tts

import android.speech.tts.UtteranceProgressListener

/**
 * Tracks one spoken reply, which may have been queued as several utterances
 * when the text was longer than the engine accepts in one go. [onDone] and
 * [onError] fire once, for the reply as a whole.
 *
 * [onStopped] is separate on purpose: when the user interrupts, the caller
 * already decided what happens next, so a stop must not also look like a
 * natural finish.
 */
class TtsTimingListener(
    private val chunksByUtteranceId: Map<String, String>,
    private val lastUtteranceId: String,
    private val onStart: () -> Unit,
    private val onWordStart: (word: String) -> Unit,
    private val onDone: () -> Unit,
    private val onError: () -> Unit,
    private val onStopped: () -> Unit = {},
) : UtteranceProgressListener() {

    private var finished = false

    override fun onStart(id: String?) {
        if (id !in chunksByUtteranceId) return
        onStart()
    }

    override fun onDone(id: String?) {
        if (id != lastUtteranceId || finished) return
        finished = true
        onDone()
    }

    @Deprecated("Deprecated in Java")
    override fun onError(id: String?) = handleError(id)

    override fun onError(id: String?, errorCode: Int) = handleError(id)

    override fun onStop(id: String?, interrupted: Boolean) {
        if (id !in chunksByUtteranceId || finished) return
        finished = true
        onStopped()
    }

    override fun onRangeStart(id: String?, start: Int, end: Int, frame: Int) {
        val text = chunksByUtteranceId[id] ?: return
        if (start < 0 || end > text.length || start >= end) return
        onWordStart(text.substring(start, end))
    }

    private fun handleError(id: String?) {
        if (id !in chunksByUtteranceId || finished) return
        finished = true
        onError()
    }
}

/** Splits text the engine would reject into sentence-sized pieces it accepts. */
fun chunkForSpeech(text: String, maxLength: Int): List<String> {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return emptyList()
    val limit = maxLength.coerceAtLeast(1)
    if (trimmed.length <= limit) return listOf(trimmed)

    val chunks = mutableListOf<String>()
    var rest = trimmed
    while (rest.length > limit) {
        val window = rest.take(limit)
        val cut = listOf(
            window.lastIndexOf(". "),
            window.lastIndexOf("! "),
            window.lastIndexOf("? "),
            window.lastIndexOf('\n'),
            window.lastIndexOf(' '),
        ).filter { it > limit / 3 }.maxOrNull()
        val end = if (cut == null) limit else cut + 1
        chunks += rest.take(end).trim()
        rest = rest.drop(end).trim()
    }
    if (rest.isNotEmpty()) chunks += rest
    return chunks.filter { it.isNotEmpty() }
}
